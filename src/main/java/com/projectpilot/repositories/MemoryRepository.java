package com.projectpilot.repositories;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpilot.dtos.request.Analysis.Work;
import com.projectpilot.dtos.request.Intelligence.*;
import com.projectpilot.exceptions.custom.ApiException;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Repository
public class MemoryRepository implements ChatMemory {
    private final JdbcClient db;
    private final AnalysisRepository jobs;
    private final ObjectMapper json;

    public MemoryRepository(JdbcClient db,AnalysisRepository jobs,ObjectMapper json) {
        this.db=db;
        this.jobs=jobs;
        this.json=json;
    }

    public void init(UUID project) {
        db.sql("insert into project_summaries(id,project_id,state) values(?,?,'PENDING')")
            .params(project,project).update();
    }

    public void schedule(UUID project) {
        db.sql("update project_summaries set state='PENDING',lease=null,failure=null,due=? where id=?")
            .params(OffsetDateTime.now().plusSeconds(2),project).update();
    }

    public Knowledge knowledge(UUID project) {
        return db.sql("""
            select coalesce(m.decisions,'') as decisions,coalesce(s.result,'') as summary,s.state as summary_state
            from project_summaries s left join project_memory m on m.project_id=s.id where s.id=?
            """).param(project).query(Knowledge.class).single();
    }

    @Transactional
    public void decisions(UUID project,String decisions) {
        db.sql("select id from projects where id=? for update").param(project).query(UUID.class).single();
        db.sql("delete from project_memory where project_id=?").param(project).update();
        db.sql("insert into project_memory(project_id,decisions) values(?,?)").params(project,decisions).update();
    }

    public List<String> reviews(UUID project,UUID file) {
        return db.sql("""
            select s.path,s.revision,j.result from review_jobs j join intake_outbox o on o.event_id=j.event_id
            join snapshots s on s.event_id=o.snapshot_id join source_files f on f.id=s.file_id
            join integrations i on i.id=f.integration_id where i.project_id=? and j.state='COMPLETED'
            """+(file==null ? "" : " and f.id=?")+" order by j.created_at desc limit 4")
            .params(file==null ? List.of(project) : List.of(project,file)).query((rs,n)->{
                try {
                    var report=json.readTree(rs.getString(3));
                    StringBuilder line=new StringBuilder(rs.getString(1)+" revision "+rs.getLong(2)+" "
                        +report.path("summary").asText());
                    for(var finding:report.path("findings")) {
                        line.append(" | ").append(finding.path("resolution").asText("OPEN")).append(" ")
                            .append(finding.path("severity").asText()).append(" unverified ")
                            .append(finding.path("problem").asText()).append(" -> ").append(finding.path("solution").asText());
                        if(line.length()>900) break;
                    }
                    return line.substring(0,Math.min(1000,line.length()));
                } catch(java.io.IOException e) { throw new IllegalStateException(e); }
            }).list();
    }

    @Transactional
    public void resolve(UUID owner,UUID review,UUID finding,boolean resolved) {
        UUID project=db.sql("""
            select i.project_id from review_jobs j join source_files f on f.id=j.file_id
            join integrations i on i.id=f.integration_id join projects p on p.id=i.project_id
            where p.owner_id=? and j.event_id=? and j.state='COMPLETED' for update
            """).params(owner,review).query(UUID.class).optional().orElseThrow(()->new ApiException(NOT_FOUND));
        var result=jobs.reviews(owner,null,review).getFirst().result();
        for(var item:result.path("findings")) {
            if(!finding.toString().equals(item.path("id").asText())) continue;
            ((com.fasterxml.jackson.databind.node.ObjectNode)item).put("resolution",resolved?"RESOLVED":"OPEN");
            db.sql("update review_jobs set result=? where event_id=?").params(result.toString(),review).update();
            schedule(project);
            jobs.event(project,"FINDING_UPDATED",review);
            return;
        }
        throw new ApiException(NOT_FOUND);
    }

    @Transactional
    public void summarize(Work w) {
        var files=db.sql("""
            select f.path from source_files f join integrations i on i.id=f.integration_id
            where i.project_id=? and not f.deleted order by f.path limit 40
            """).param(w.project()).query(String.class).list();
        String paths=String.join(", ",files);
        String summary="File sample: "+paths.substring(0,Math.min(1800,paths.length()))
            +"\nRecent model review notes: "+String.join("\n",reviews(w.project(),null));
        if(db.sql("update project_summaries set result=?,state='COMPLETED',lease=null where id=? and lease=? and due>current_timestamp")
            .params(summary,w.id(),w.lease()).update()==1) {
            jobs.record(AnalysisRepository.Kind.SUMMARY,w,"COMPLETED");
            jobs.event(w.project(),"SUMMARY_COMPLETED",w.id());
        }
    }

    private static final String CHATS="""
        select c.id,c.project_id,c.title,c.created_at,c.updated_at from conversations c
        join projects p on p.id=c.project_id where p.owner_id=? and
        """;

    public Conversation conversation(UUID owner,UUID id) {
        return db.sql(CHATS+" c.id=?").params(owner,id).query(Conversation.class).optional()
            .orElseThrow(()->new ApiException(NOT_FOUND));
    }

    public List<Conversation> list(UUID owner,UUID project) {
        return db.sql(CHATS+" p.id=? order by c.updated_at desc").params(owner,project).query(Conversation.class).list();
    }

    @Transactional
    public Conversation create(UUID owner,UUID project,String title) {
        UUID id=UUID.randomUUID();
        db.sql("insert into conversations(id,project_id,title) values(?,?,?)").params(id,project,title).update();
        return conversation(owner,id);
    }

    public void delete(UUID id) {
        db.sql("delete from conversations where id=?").param(id).update();
    }

    public List<ChatLine> history(UUID id,long after) {
        return db.sql("""
            select seq,speaker,body,created_at from chat_messages where conversation_id=? and seq>?
            order by seq limit 100
            """).params(id,after).query(ChatLine.class).list();
    }

    public UUID acquire(UUID id) {
        UUID lease=UUID.randomUUID();
        var now=OffsetDateTime.now();
        if(db.sql("update conversations set lease=?,expires_at=? where id=? and (lease is null or expires_at<?)")
            .params(lease,now.plusMinutes(10),id,now).update()!=1) throw new ApiException(CONFLICT);
        return lease;
    }

    public void release(UUID id,UUID lease) {
        db.sql("update conversations set lease=null where id=? and lease=?").params(id,lease).update();
    }

    public String earlier(UUID id) {
        return db.sql("select coalesce(summary,'') from conversations where id=?").param(id)
            .query(String.class).optional().orElse("");
    }

    @Transactional
    public void finish(UUID id,UUID lease,String question,String answer) {
        if(db.sql("update conversations set updated_at=current_timestamp,lease=null where id=? and lease=?")
            .params(id,lease).update()!=1) throw new ApiException(CONFLICT);
        add(id.toString(),List.of(new UserMessage(question),new AssistantMessage(answer)));
        var older=db.sql("""
            select speaker,body from chat_messages where conversation_id=? order by seq desc limit 2 offset 12
            """).param(id).query((rs,n)->rs.getString(1)+": "+rs.getString(2).substring(0,Math.min(240,rs.getString(2).length()))).list();
        if(!older.isEmpty()) {
            String notes=earlier(id)+"\n"+String.join("\n",older.reversed());
            db.sql("update conversations set summary=? where id=?")
                .params(notes.substring(Math.max(0,notes.length()-2500)),id).update();
        }
    }

    @Override public void add(String id,List<Message> messages) {
        for(Message message:messages) db.sql("insert into chat_messages(conversation_id,speaker,body) values(?,?,?)")
            .params(UUID.fromString(id),message.getMessageType().getValue(),message.getText()).update();
    }

    @Override public List<Message> get(String id) {
        return db.sql("select speaker,body from chat_messages where conversation_id=? order by seq desc limit 12")
            .param(UUID.fromString(id)).<Message>query((rs,n)->"user".equals(rs.getString(1))
                ? new UserMessage(rs.getString(2)) : new AssistantMessage(rs.getString(2))).list().reversed();
    }

    @Override @Transactional public void clear(String id) {
        db.sql("delete from chat_messages where conversation_id=?").param(UUID.fromString(id)).update();
        db.sql("update conversations set summary=null where id=?").param(UUID.fromString(id)).update();
    }
}
