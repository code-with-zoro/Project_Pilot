package com.projectpilot.repositories;

import com.projectpilot.exceptions.custom.ApiException;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Repository
public class LifecycleRepository {
    public record Retention(@Min(1) int historyDays,@Min(1) int documentDays,@Min(1) int chatDays,
                            @Min(1) int memoryDays,@Min(1024) long quotaBytes) {}
    private final JdbcClient db;
    private final UsageRepository usage;

    public LifecycleRepository(JdbcClient db,UsageRepository usage) { this.db=db; this.usage=usage; }

    public Retention get(UUID owner,UUID project) {
        usage.authorize(owner,project);
        return policy(project);
    }
    private Retention policy(UUID project) {
        return db.sql("select history_days,document_days,chat_days,memory_days,quota_bytes from retention where project_id=?")
            .param(project).query(Retention.class).optional().orElse(new Retention(365,365,365,365,536870912L));
    }

    @Transactional
    public Retention set(UUID owner,UUID project,Retention value) {
        usage.authorize(owner,project);
        db.sql("delete from retention where project_id=?").param(project).update();
        db.sql("insert into retention values(?,?,?,?,?,?)").params(project,value.historyDays(),value.documentDays(),
            value.chatDays(),value.memoryDays(),value.quotaBytes()).update();
        return value;
    }

    public void checkUpload(UUID project,long bytes) {
        db.sql("select id from projects where id=? for update").param(project).query(UUID.class).single();
        long used=db.sql("""
            select (select coalesce(sum(octet_length(payload)),0) from documents where project_id=?)
            +(select coalesce(sum(octet_length(s.source_text)),0) from snapshots s join source_files f on f.id=s.file_id
            join integrations i on i.id=f.integration_id where i.project_id=?)
            +(select coalesce(sum(octet_length(e.metadata)),0) from code_events e join integrations i on i.id=e.integration_id where i.project_id=?)
            """).params(project,project,project).query(Long.class).single();
        if(used+bytes>policy(project).quotaBytes()) throw new ApiException(PAYLOAD_TOO_LARGE);
    }

    public void allowUrl(UUID project) {
        if(db.sql("select network_mode from projects where id=?").param(project).query(String.class)
            .optional().orElse("OFFLINE").equals("OFFLINE")) throw new ApiException(FORBIDDEN);
    }

    // A citation is not a complete dependency list. Invalidate project-wide generated text.
    // Preserve user-authored messages and decisions until explicit content erasure.
    @Transactional
    public void forgetDocument(UUID project,UUID id) {
        db.sql("select id from projects where id=? for update").param(project).query(UUID.class).single();
        db.sql("update conversations set summary=null,lease=null,expires_at=null where project_id=?")
            .param(project).update();
        db.sql("""
            delete from chat_messages where lower(speaker)='assistant' and conversation_id in
            (select id from conversations where project_id=?)
            """).param(project).update();
        // Invalidate unquoted results and leases too.
        db.sql("""
            update review_jobs set result=null,lease=null,state='CANCELLED',failure='EVIDENCE_REMOVED'
            where file_id in (select f.id from source_files f join integrations i on i.id=f.integration_id
            where i.project_id=?)
            """).param(project).update();
        db.sql("delete from impact_reports where project_id=?").param(project).update();
        db.sql("update project_summaries set result=null,lease=null,state='PENDING' where id=?").param(project).update();
    }

    @Transactional
    public void eraseContent(UUID owner,UUID project) {
        usage.authorize(owner,project);
        db.sql("select id from projects where id=? for update").param(project).query(UUID.class).single();
        // Removing integration roots revokes tokens and cascades through snapshots, jobs and edges.
        for(String table:List.of("integrations","documents","conversations","project_memory",
                "impact_reports","project_events","work_history"))
            db.sql("delete from "+table+" where project_id=?").param(project).update();
        db.sql("update project_summaries set result=null,lease=null,state='PENDING',failure=null,attempts=0 where id=?")
            .param(project).update();
    }

    @Transactional
    public void purge(UUID owner,UUID project) {
        usage.authorize(owner,project);
        sweep(project);
    }

    @Scheduled(fixedDelay=3600000,initialDelay=60000)
    @Transactional
    public void scheduled() {
        for(UUID id:db.sql("select project_id from retention").query(UUID.class).list()) sweep(id);
    }

    private void sweep(UUID id) {
        var policy=policy(id);
        var now=OffsetDateTime.now();
        var cutoff=now.minusDays(policy.historyDays());
        for(UUID doc:db.sql("select id from documents where project_id=? and created_at<?")
                .params(id,now.minusDays(policy.documentDays())).query(UUID.class).list()) {
            forgetDocument(id,doc);
            db.sql("delete from documents where id=?").param(doc).update();
        }
        db.sql("delete from conversations where project_id=? and updated_at<?")
            .params(id,now.minusDays(policy.chatDays())).update();
        db.sql("delete from project_memory where project_id=? and updated_at<?")
            .params(id,now.minusDays(policy.memoryDays())).update();
        db.sql("delete from impact_reports where project_id=? and created_at<?").params(id,cutoff).update();
        db.sql("delete from project_events where project_id=? and occurred<?").params(id,cutoff).update();
        db.sql("""
            delete from review_jobs where created_at<? and file_id in (
                select f.id from source_files f join integrations i on i.id=f.integration_id where i.project_id=?)
            """).params(cutoff,id).update();
        db.sql("""
            delete from symbol_index where event_id in (select e.id from code_events e join integrations i
            on i.id=e.integration_id where i.project_id=? and e.received<?)
            """).params(id,cutoff).update();
        db.sql("""
            delete from code_events where integration_id in (select id from integrations where project_id=?)
            and received<? and not exists(select 1 from snapshots s where s.event_id=code_events.id
              and not exists(select 1 from snapshots newer where newer.file_id=s.file_id and newer.revision>s.revision))
            """).params(id,cutoff).update();
        db.sql("update project_summaries set result=null,state='PENDING',lease=null where id=?").param(id).update();
    }
}
