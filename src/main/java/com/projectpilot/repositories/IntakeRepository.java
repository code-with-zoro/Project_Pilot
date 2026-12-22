package com.projectpilot.repositories;

import com.projectpilot.dtos.events.Intake.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class IntakeRepository {
    private final JdbcClient db;

    public String networkMode(UUID project) {
        return db.sql("select network_mode from projects where id=?").param(project).query(String.class).single();
    }
    private static final String LINK = """
        select i.id,i.project_id,i.workspace_id,i.paired,i.heartbeat,i.received,i.last_error,i.expires_at,(i.token_hash is null) as revoked
        from integrations i
        """;

    private final LifecycleRepository lifecycle;
    public IntakeRepository(JdbcClient db,LifecycleRepository lifecycle) { this.db = db; this.lifecycle=lifecycle; }
    public void quota(UUID project,long bytes) { lifecycle.checkUpload(project,bytes); }

    public void create(UUID id, UUID project, String workspace, String hash) {
        db.sql("insert into integrations(id,project_id,workspace_id,token_hash,expires_at) values(?,?,?,?,?)")
            .params(id,project,workspace,hash,OffsetDateTime.now().plusDays(30)).update();
    }

    public Optional<Link> workspace(UUID owner, UUID project, String workspace) {
        return db.sql(LINK + " join projects p on p.id=i.project_id where p.owner_id=? and p.id=? and i.workspace_id=? for update")
            .params(owner,project,workspace).query(Link.class).optional();
    }

    public List<Link> links(UUID owner,UUID project) {
        return db.sql(LINK+" join projects p on p.id=i.project_id where p.owner_id=? and p.id=? order by i.workspace_id")
            .params(owner,project).query(Link.class).list();
    }

    public Optional<Link> owned(UUID owner, UUID id) {
        return db.sql(LINK + " join projects p on p.id=i.project_id where i.id=? and p.owner_id=? for update")
            .params(id,owner).query(Link.class).optional();
    }

    public Optional<Link> authenticate(String hash) {
        return db.sql(LINK + " where i.token_hash=? and i.expires_at>? for update").params(hash,OffsetDateTime.now()).query(Link.class).optional();
    }

    public void reset(UUID id, String hash) {
        db.sql("update integrations set token_hash=?,paired=false,heartbeat=null,last_error=null,expires_at=? where id=?")
            .param(hash).param(OffsetDateTime.now().plusDays(30)).param(id).update();
    }

    public void error(UUID id, String reason) {
        db.sql("update integrations set last_error=? where id=?").params(reason,id).update();
    }

    public void heartbeat(UUID id) {
        db.sql("update integrations set paired=true,heartbeat=?,last_error=null where id=?")
            .params(OffsetDateTime.now(),id).update();
    }

    public record Previous(UUID id, String fingerprint) {}

    public Optional<Previous> previous(UUID integration, String key) {
        return db.sql("select id,fingerprint from code_events where integration_id=? and event_key=?")
            .params(integration,key).query(Previous.class).optional();
    }

    public Optional<FileRow> file(UUID integration, String path) {
        return db.sql("select * from source_files where integration_id=? and path=?")
            .params(integration,path).query(FileRow.class).optional();
    }

    public void save(FileRow f, boolean fresh) {
        if (fresh) {
            db.sql("insert into source_files(id,integration_id,path,revision,digest,deleted) values(?,?,?,?,?,?)")
                .param(f.id()).param(f.integrationId()).param(f.path()).param(f.revision())
                .param(f.digest()).param(f.deleted()).update();
        } else {
            db.sql("update source_files set path=?,revision=?,digest=?,deleted=? where id=?")
                .param(f.path()).param(f.revision()).param(f.digest()).param(f.deleted()).param(f.id()).update();
        }
    }

    public void record(UUID integration, Ack ack, Type type, String fingerprint, String metadata, UUID file) {
        var now = OffsetDateTime.now();
        db.sql("""
            insert into code_events(id,integration_id,event_key,event_type,fingerprint,metadata,file_id,outcome,received)
            values(?,?,?,?,?,?,?,?,?)
            """).params(ack.receipt(),integration,ack.eventId(),type.name(),fingerprint,metadata)
            .param(file).params(ack.outcome(),now).update();
        db.sql("update integrations set received=?,last_error=null where id=?").params(now,integration).update();
        if (file != null) db.sql("insert into project_events(project_id,kind,resource_id) select project_id,'CODE_RECEIVED',? from integrations where id=?")
            .params(ack.receipt(),integration).update();
    }

    public void snapshot(UUID event, FileRow file, String text) {
        db.sql("insert into snapshots(event_id,file_id,revision,path,digest,source_text) values(?,?,?,?,?,?)")
            .params(event,file.id(),file.revision(),file.path()).param(file.digest()).param(text).update();
        enqueue(event,file);
    }

    public void enqueue(UUID event, FileRow file) {
        db.sql("update intake_outbox set state='SUPERSEDED' where file_id=? and state='PENDING'")
            .param(file.id()).update();
        db.sql("update review_jobs set state='SUPERSEDED',lease=null where file_id=? and state in ('PENDING','PROCESSING','RETRY_WAIT')")
            .param(file.id()).update();
        if (!file.deleted()) {
            UUID snapshot = db.sql("select event_id from snapshots where file_id=? and digest=? and revision<=? order by revision desc limit 1")
                .params(file.id(),file.digest(),file.revision()).query(UUID.class).single();
            db.sql("insert into intake_outbox(event_id,file_id,state,due,snapshot_id,requested_revision) values(?,?,'PENDING',?,?,?)")
                .params(event,file.id(),OffsetDateTime.now().plusSeconds(1),snapshot,file.revision()).update();
        }
    }

    public List<FileRow> files(UUID project) {
        return db.sql("""
            select f.* from source_files f join integrations i on f.integration_id=i.id
            where i.project_id=? and exists(select 1 from snapshots s where s.file_id=f.id)
            order by f.path
            """).param(project).query(FileRow.class).list();
    }

    public List<Snapshot> history(UUID owner, UUID file, boolean latest) {
        return db.sql("""
            select s.event_id,s.revision,s.path,s.digest,s.source_text from snapshots s
            join source_files f on f.id=s.file_id join integrations i on i.id=f.integration_id
            join projects p on p.id=i.project_id where p.owner_id=? and f.id=?
            order by s.revision desc
            """ + (latest ? " limit 1" : "")).params(owner,file).query(Snapshot.class).list();
    }

    public List<Snapshot> snapshots(UUID owner,UUID file,int page,Long revision) {
        String columns=revision==null?"null as source_text":"s.source_text";
        return db.sql("select s.event_id,s.revision,s.path,s.digest,"+columns+" "+"""
             from snapshots s join source_files f on f.id=s.file_id join integrations i on i.id=f.integration_id
             join projects p on p.id=i.project_id where p.owner_id=? and f.id=?
             """+(revision==null?" order by s.revision desc limit 50 offset ?":" and s.revision=?"))
             .params(owner,file,revision==null?page*50L:revision).query(Snapshot.class).list();
    }
    public long fence(UUID integration,String path) {
        return db.sql("select revision from path_fences where integration_id=? and path=?")
            .params(integration,path).query(Long.class).optional().orElse(0L);
    }
    public void fence(UUID integration,String path,long version) {
        db.sql("delete from path_fences where integration_id=? and path=?").params(integration,path).update();
        db.sql("insert into path_fences values(?,?,?)").params(integration,path,version).update();
    }
    public boolean releaseMarker(UUID integration,String path,long revision) {
        var marker=file(integration,path);
        if(marker.isEmpty()) return true;
        var row=marker.get();
        if(!row.deleted() || row.revision()>=revision) return false;
        return db.sql("update source_files set path=? where id=? and not exists(select 1 from snapshots where file_id=?)")
            .params(":archived:"+row.id(),row.id(),row.id()).update()==1;
    }

    public Optional<Progress> progress(UUID owner, UUID event) {
        return db.sql("""
            select e.id as receipt,e.outcome,o.state as dispatch,j.state as review
            from code_events e join integrations i on e.integration_id=i.id
            join projects p on p.id=i.project_id left join intake_outbox o on o.event_id=e.id
            left join review_jobs j on j.event_id=e.id where p.owner_id=? and e.id=?
            """).params(owner,event).query(Progress.class).optional();
    }
}
