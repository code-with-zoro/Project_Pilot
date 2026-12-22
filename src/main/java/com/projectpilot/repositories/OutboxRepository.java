package com.projectpilot.repositories;

import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class OutboxRepository {
    private final JdbcClient db;

    public OutboxRepository(JdbcClient db) { this.db = db; }

    @Transactional
    public List<UUID> claim() {
        var now = OffsetDateTime.now();
        db.sql("update intake_outbox set state='DEAD' where attempts>=8 and state='PENDING' and due<=?").param(now).update();
        var ids = db.sql("""
            select event_id from intake_outbox where state='PENDING' and due<=?
            order by due limit 32 for update skip locked
            """).param(now).query(UUID.class).list();
        for (var id : ids) {
            db.sql("""
                update intake_outbox set attempts=attempts+1,due=? where event_id=?
                """).params(now.plusSeconds(30),id).update();
        }
        return ids;
    }

    @Transactional
    public void replay(UUID owner,UUID id) {
        if(db.sql("""
            update intake_outbox set attempts=0,state='PENDING',due=current_timestamp where event_id=?
            and state='DEAD' and exists(select 1 from source_files f join integrations i on i.id=f.integration_id
            join projects p on p.id=i.project_id where f.id=intake_outbox.file_id and p.owner_id=?
            and f.revision=intake_outbox.requested_revision and f.deleted=false)
            """).params(id,owner).update()!=1) throw new com.projectpilot.exceptions.custom.ApiException(org.springframework.http.HttpStatus.CONFLICT);
    }

    @Transactional
    public void deliver(UUID id) {
        // Serialize against the save transaction before checking supersession.
        var file = db.sql("""
            select id from source_files where id=(select file_id from intake_outbox where event_id=?)
            for update
            """).param(id).query(UUID.class).optional();
        if (file.isEmpty()) return;
        int changed = db.sql("""
            update intake_outbox set state='DELIVERED' where event_id=? and state='PENDING'
            """).param(id).update();
        if (changed == 1) {
            db.sql("insert into review_jobs(event_id,file_id,state) values(?,?,'PENDING')")
                .params(id,file.get()).update();
        }
    }
}
