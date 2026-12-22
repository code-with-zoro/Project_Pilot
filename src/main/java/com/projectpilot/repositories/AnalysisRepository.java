package com.projectpilot.repositories;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpilot.dtos.request.Analysis.*;
import com.projectpilot.dtos.events.Intake.*;
import com.projectpilot.exceptions.custom.ApiException;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Repository
public class AnalysisRepository {
    private final JdbcClient db;
    private final IntakeRepository intake;
    private final ObjectMapper json;

    public AnalysisRepository(JdbcClient db, IntakeRepository intake, ObjectMapper json) {
        this.db=db;
        this.intake=intake;
        this.json=json;
    }

    public void event(UUID project, String kind, UUID resource) {
        db.sql("insert into project_events(project_id,kind,resource_id) values(?,?,?)")
            .params(project,kind,resource).update();
    }

    public List<Event> feed(UUID project, UUID owner, long after) {
        return db.sql("""
            select seq,kind,resource_id,occurred from project_events e join projects p on p.id=e.project_id
            where p.id=? and p.owner_id=? and seq>? order by seq limit 100
            """).params(project,owner,after).query(Event.class).list();
    }

    @Transactional
    public UUID request(UUID owner, UUID project, Request input) {
        var file=db.sql("""
            select f.* from source_files f join integrations i on i.id=f.integration_id
            join projects p on p.id=i.project_id where p.owner_id=? and p.id=? and f.id=? and not f.deleted
            for update
            """).params(owner,project,input.fileId()).query(FileRow.class).optional()
            .orElseThrow(() -> new ApiException(NOT_FOUND));
        UUID id=UUID.randomUUID();
        intake.record(file.integrationId(),new Ack(id.toString(),id,"QUEUED"),Type.MANUAL_REVIEW_REQUESTED,
            file.digest(),"{}",file.id());
        intake.enqueue(id,file);
        db.sql("update intake_outbox set review_mode=? where event_id=?").params(input.mode().name(),id).update();
        return id;
    }

    public List<Review> reviews(UUID owner, UUID project, UUID id) {
        String sql="""
            select o.event_id,o.file_id,o.snapshot_id,o.requested_revision,o.review_mode,
            coalesce(j.state,o.state) as job_state,coalesce(j.attempts,0) as attempts,j.failure,e.received,j.result
            from intake_outbox o join code_events e on e.id=o.event_id
            join integrations i on i.id=e.integration_id join projects p on p.id=i.project_id
            left join review_jobs j on j.event_id=o.event_id where p.owner_id=? and
            """;
        return db.sql(sql+(id==null ? "p.id=?" : "o.event_id=?")+" order by e.received desc limit 100")
            .params(owner,id==null ? project : id).query((rs,n) -> {
                try {
                    return new Review(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),
                        rs.getObject(3,UUID.class),rs.getLong(4),rs.getString(5),rs.getString(6),
                        rs.getInt(7),rs.getString(8),rs.getObject(9,OffsetDateTime.class),
                        rs.getString(10)==null ? null : json.readTree(rs.getString(10)));
                } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
            }).list();
    }

    public Map<String,Long> progress(UUID owner, UUID project) {
        return db.sql("""
            select count(*), count(distinct o.file_id)
            from intake_outbox o join code_events e on e.id=o.event_id
            join integrations i on i.id=e.integration_id join projects p on p.id=i.project_id
            left join review_jobs j on j.event_id=o.event_id
            where p.owner_id=? and p.id=? and coalesce(j.state,o.state) in ('PENDING','PROCESSING','RETRY_WAIT')
            """).params(owner,project).query((rs,n) ->
                Map.of("pending",rs.getLong(1),"files",rs.getLong(2))).single();
    }

    public void retry(UUID id) {
        int count=db.sql("""
            update review_jobs set state='PENDING',failure=null,due=current_timestamp
            where event_id=? and state='FAILED' and exists (
                select 1 from intake_outbox o join snapshots s on s.event_id=o.snapshot_id
                join source_files f on f.id=o.file_id where o.event_id=? and f.digest=s.digest
                and not f.deleted and f.path=s.path and not exists (
                    select 1 from snapshots newer where newer.file_id=f.id and newer.revision>s.revision))
            """).params(id,id).update();
        if(count!=1) throw new ApiException(CONFLICT);
    }

    public Source source(UUID id) {
        return db.sql("""
            select s.path,s.source_text,(select prev.source_text from snapshots prev
            where prev.file_id=s.file_id and prev.revision<s.revision order by prev.revision desc limit 1)
            as previous_text,o.review_mode as mode from intake_outbox o join snapshots s on o.snapshot_id=s.event_id
            where o.event_id=?
            """).param(id).query(Source.class).single();
    }

    @Transactional
    public void complete(Work w, String result) {
        int count=db.sql("""
            update review_jobs set state='COMPLETED',result=?,lease=null
            where event_id=? and state='PROCESSING' and lease=? and due>current_timestamp
            """).params(result,w.id(),w.lease()).update();
        if(count==1) {
            record(Kind.REVIEW,w,"COMPLETED");
            event(w.project(),"REVIEW_COMPLETED",w.id());
            db.sql("update project_summaries set state='PENDING',lease=null,due=? where id=?")
                .params(OffsetDateTime.now().plusSeconds(2),w.project()).update();
        }
    }

    public enum Kind {
        REVIEW("review_jobs","event_id","CHAT"), DOCUMENT("documents","id","EMBEDDING"),
        IMPACT("impact_reports","id",""), SUMMARY("project_summaries","id","");
        final String table,key,purpose;
        Kind(String table,String key,String purpose) { this.table=table; this.key=key; this.purpose=purpose; }
        String join() {
            return " from "+table+" w "+(this==REVIEW ?
                "join code_events e on e.id=w.event_id join integrations i on i.id=e.integration_id join projects p on p.id=i.project_id " :
                "join projects p on p.id=w.project_id ");
        }
    }

    public void record(Kind kind,Work w,String outcome) {
        db.sql("insert into work_history(project_id,kind,job_id,attempt_id,outcome) values(?,?,?,?,?)")
            .params(w.project(),kind.name(),w.id()).param(w.lease()).param(outcome).update();
    }

    private UUID owned(UUID owner,Kind kind,UUID id) {
        return db.sql("select p.id"+kind.join()+"where p.owner_id=? and w."+kind.key+"=?")
            .params(owner,id).query(UUID.class).optional().orElseThrow(()->new ApiException(NOT_FOUND));
    }

    public List<Map<String,Object>> history(UUID owner,Kind kind,UUID id) {
        return db.sql("select seq,attempt_id,outcome,occurred from work_history where project_id=? and kind=? and job_id=? order by seq desc limit 100")
            .params(owned(owner,kind,id),kind.name(),id).query().listOfRows();
    }

    @Transactional
    public void control(UUID owner,Kind kind,UUID id,boolean recover) {
        UUID project=owned(owner,kind,id);
        if(recover && kind==Kind.REVIEW) retry(id);
        else {
            String condition=recover?"state='FAILED'":"state in ('PENDING','PROCESSING','RETRY_WAIT')";
            int n=db.sql("update "+kind.table+" set lease=null,state=?,failure=null,due=? where "+kind.key+"=? and "+condition)
                .params(recover?"PENDING":"CANCELLED",OffsetDateTime.now(),id).update();
            if(n!=1) throw new ApiException(CONFLICT);
        }
        record(kind,new Work(id,owner,project,null),recover?"RECOVERED":"CANCELLED");
        event(project,kind+(recover?"_PENDING":"_CANCELLED"),id);
    }

    public boolean owns(Kind kind,Work w) {
        return db.sql("select count(*) from "+kind.table+" where "+kind.key+"=? and lease=? and state='PROCESSING' and due>?")
            .params(w.id(),w.lease(),OffsetDateTime.now()).query(Long.class).single()==1;
    }

    public boolean renew(Kind kind,Work w) {
        var now=OffsetDateTime.now();
        return db.sql("update "+kind.table+" set due=? where "+kind.key+"=? and lease=? and state='PROCESSING' and due>?")
            .params(now.plusSeconds(90),w.id(),w.lease(),now).update()==1;
    }

    @Transactional
    public List<UUID> due(Kind kind) {
        var now=OffsetDateTime.now();
        var ids=db.sql("select w."+kind.key+kind.join()+"""
            where w.state in ('PENDING','PROCESSING','RETRY_WAIT') and w.due<=?
            and (w.state='PROCESSING' or ?='' or exists(select 1 from ai_providers a where a.project_id=p.id and a.selected and a.purpose=?))
            order by w.due limit 8
            """).params(now,kind.purpose,kind.purpose).query(UUID.class).list();
        var ready=new ArrayList<UUID>();
        for(UUID id:ids) {
            var lease=db.sql("select lease from "+kind.table+" where "+kind.key+"=? and state='PROCESSING' and due<=? for update")
                .params(id,now).query(UUID.class).optional();
            if(lease.isPresent()) {
                fail(kind,work(kind,id,lease.get()),"LEASE_EXPIRED");
                continue;
            }
            if(db.sql("update "+kind.table+" set state='PENDING',lease=null,due=? where "+kind.key+
                "=? and state in ('PENDING','RETRY_WAIT') and due<=?")
                .params(now.plusSeconds(30),id,now).update()==1) ready.add(id);
        }
        return ready;
    }

    private Work work(Kind kind,UUID id,UUID lease) {
        return db.sql("select p.id,p.owner_id"+kind.join()+"where w."+kind.key+"=?").param(id)
            .query((rs,row)->new Work(id,rs.getObject(2,UUID.class),rs.getObject(1,UUID.class),lease)).single();
    }

    @Transactional
    public Optional<Work> claim(Kind kind,UUID id) {
        UUID lease=UUID.randomUUID();
        int n=db.sql("update "+kind.table+" set state='PROCESSING',attempts=attempts+1,lease=?,failure=null,due=? where "+
            kind.key+"=? and state='PENDING'").params(lease,OffsetDateTime.now().plusSeconds(90),id).update();
        if(n==0) return Optional.empty();
        Work work=work(kind,id,lease);
        record(kind,work,"STARTED");
        event(work.project(),kind+"_STARTED",id);
        return Optional.of(work);
    }

    @Transactional
    public void fail(Kind kind,Work w,String reason) {
        var attempt=db.sql("select attempts from "+kind.table+" where "+kind.key+"=? and lease=?")
            .params(w.id(),w.lease()).query(Integer.class).optional();
        if(attempt.isEmpty()) return;
        boolean again=attempt.get()<3 && Set.of("LEASE_EXPIRED","BAD_GATEWAY","GATEWAY_TIMEOUT","SERVICE_UNAVAILABLE").contains(reason);
        String state=again?"RETRY_WAIT":"FAILED";
        if(db.sql("update "+kind.table+" set state=?,failure=?,lease=null,due=? where "+kind.key+
            "=? and state='PROCESSING' and lease=?").params(state,reason,OffsetDateTime.now()
                .plusSeconds(again?5L<<attempt.get():0),w.id(),w.lease()).update()==1) {
            record(kind,w,state+"_"+reason);
            event(w.project(),kind+"_"+state,w.id());
        }
    }
}
