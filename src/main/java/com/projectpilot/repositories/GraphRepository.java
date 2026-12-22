package com.projectpilot.repositories;

import com.fasterxml.jackson.databind.*;
import com.projectpilot.dtos.events.Intake.FileRow;
import com.projectpilot.dtos.request.Analysis.Work;
import com.projectpilot.dtos.request.Intelligence.*;
import com.projectpilot.exceptions.custom.ApiException;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Repository
public class GraphRepository {
    private final JdbcClient db;
    private final ObjectMapper json;
    private final AnalysisRepository jobs;

    private final RiskRepository risks;

    public GraphRepository(JdbcClient db,ObjectMapper json,AnalysisRepository jobs,RiskRepository risks) {
        this.risks=risks;
        this.db=db;
        this.json=json;
        this.jobs=jobs;
    }

    private static final String FILE="""
        select f.id,i.project_id,i.id as integration_id,f.path,f.revision,f.deleted,
        coalesce(x.complete,false) as complete from source_files f join integrations i on i.id=f.integration_id
        join projects p on p.id=i.project_id left join symbol_index x on x.file_id=f.id
        """;

    public FileInfo file(UUID owner,UUID id) {
        return db.sql(FILE+" where p.owner_id=? and f.id=?").params(owner,id).query(FileInfo.class)
            .optional().orElseThrow(()->new ApiException(NOT_FOUND));
    }

    public Optional<FileInfo> dependent(UUID integration,String path) {
        return db.sql(FILE+" where i.id=? and f.path=? and not f.deleted").params(integration,path)
            .query(FileInfo.class).optional();
    }

    public void invalidate(UUID integration,String path) {
        db.sql("""
            update symbol_index set complete=false where file_id in
            (select d.file_id from code_dependencies d join source_files f on d.file_id=f.id
             where f.integration_id=? and d.dependent_path=?)
            """).params(integration,path).update();
        db.sql("""
            delete from code_dependencies where dependent_path=? and file_id in
            (select id from source_files where integration_id=?)
            """).params(path,integration).update();
    }

    public void rename(UUID integration,String before,String after) {
        db.sql("""
            update code_dependencies set dependent_path=? where dependent_path=? and file_id in
            (select id from source_files where integration_id=?)
            """).params(after,before,integration).update();
    }

    public void replace(FileRow file,UUID event,boolean complete,Collection<Symbol> symbols,List<Reference> refs,String mode) {
        var prior=references(file.id()).stream().map(Reference::dependentPath).distinct().limit(100).toList();
        db.sql("delete from symbol_index where file_id=?").param(file.id()).update();
        db.sql("insert into symbol_index(file_id,event_id,complete,prior_paths,inventory_mode) values(?,?,?,?,?)")
            .params(file.id(),event,complete,String.join("\n",prior),mode).update();
        for(var s:symbols) db.sql("insert into code_symbols(file_id,symbol_id,kind,signature,change_type) values(?,?,?,?,?)")
            .params(file.id(),s.symbolId()).param(s.kind()).param(s.signature()).param(s.changeType()).update();
        for(var r:refs) db.sql("""
            insert into code_dependencies(id,file_id,symbol_id,dependent_path,caller,reference_type,start_line,end_line,snippet,evidence_revision,evidence_event)
            values(?,?,?,?,?,?,?,?,?,?,?)
            """).params(UUID.randomUUID(),file.id(),r.symbolId(),r.dependentPath()).param(r.caller())
            .params(r.referenceType(),r.startLine(),r.endLine()).param(r.snippet()).param(r.evidenceRevision()).param(r.evidenceEvent()).update();
    }

    public List<String> priorPaths(UUID file) {
        return db.sql("select prior_paths from symbol_index where file_id=?").param(file)
            .query(String.class).optional().orElse("").lines().toList();
    }

    public List<Symbol> symbols(UUID file) {
        return db.sql("select symbol_id,kind,signature,change_type from code_symbols where file_id=? order by symbol_id")
            .param(file).query(Symbol.class).list();
    }

    public record FileLink(UUID dependency, String callerPath, long occurrences) {}

    public List<FileLink> fileLinks(UUID owner, UUID project) {
        if(!db.sql("select exists(select 1 from projects where id=? and owner_id=?)")
                .params(project,owner).query(Boolean.class).single()) throw new ApiException(NOT_FOUND);
        return db.sql("""
            select f.id, d.dependent_path, count(*)
            from code_dependencies d join source_files f on f.id=d.file_id
            join integrations i on i.id=f.integration_id join projects p on p.id=i.project_id
            where p.id=? and p.owner_id=? and not f.deleted
            group by f.id,d.dependent_path order by f.id,d.dependent_path
            """).params(project,owner).query((rs,n)->new FileLink(
                rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3))).list();
    }

    public List<String> referencedPaths(FileInfo file) {
        return db.sql("""
            select distinct f.path from source_files f join code_dependencies d on d.file_id=f.id
            where f.integration_id=? and d.dependent_path=? and f.id<>? and not f.deleted
            order by f.path limit 100
            """).params(file.integrationId(),file.path(),file.id()).query(String.class).list();
    }

    public List<Reference> references(UUID file) {
        return db.sql("""
            select symbol_id,dependent_path,caller,reference_type,start_line,end_line,snippet,evidence_revision,evidence_event
            from code_dependencies where file_id=? order by dependent_path,start_line,symbol_id
            """).param(file).query(Reference.class).list();
    }

    public Optional<UUID> completedReview(UUID file,UUID snapshot) {
        return db.sql("""
            select j.event_id from review_jobs j join intake_outbox o on o.event_id=j.event_id
            where j.file_id=? and o.snapshot_id=? and j.state='COMPLETED' and j.result is not null
            order by j.created_at desc,j.event_id limit 1
            """).params(file,snapshot).query(UUID.class).optional();
    }

    public List<Version> versions(UUID file) {
        return db.sql("select event_id,revision,path,source_text from snapshots where file_id=? order by revision desc limit 2")
            .param(file).query(Version.class).list();
    }

    public UUID store(UUID project,UUID file,UUID snapshot,JsonNode evidence) {
        UUID id=UUID.randomUUID();
        db.sql("insert into impact_reports(id,project_id,file_id,snapshot_id,state,evidence) values(?,?,?,?,'PENDING',?)")
            .params(id,project,file,snapshot,evidence.toString()).update();
        jobs.event(project,"IMPACT_PENDING",id);
        return id;
    }

    public Report report(UUID owner,UUID id) {
        return db.sql("""
            select r.* from impact_reports r join projects p on r.project_id=p.id
            where p.owner_id=? and r.id=?
            """).params(owner,id).query((rs,n)->{
                try {
                    return new Report(id,rs.getObject("project_id",UUID.class),rs.getObject("file_id",UUID.class),
                        rs.getObject("snapshot_id",UUID.class),rs.getString("state"),json.readTree(rs.getString("evidence")),
                        rs.getString("result")==null ? null : json.readTree(rs.getString("result")),rs.getString("failure"),
                        rs.getObject("created_at",java.time.OffsetDateTime.class));
                } catch(java.io.IOException e) { throw new IllegalStateException(e); }
            }).optional().orElseThrow(()->new ApiException(NOT_FOUND));
    }

    @Transactional
    public void complete(Work w,JsonNode result) {
        int n=db.sql("update impact_reports set result=?,state='COMPLETED',lease=null where id=? and lease=? and due>current_timestamp")
            .params(result.toString(),w.id(),w.lease()).update();
        if(n==1) {
            risks.store(w.project(),w.id(),result.path("findings"));
            jobs.record(AnalysisRepository.Kind.IMPACT,w,"COMPLETED");
            jobs.event(w.project(),"IMPACT_COMPLETED",w.id());
        }
    }
}
