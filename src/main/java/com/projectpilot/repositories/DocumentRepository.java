package com.projectpilot.repositories;

import com.projectpilot.dtos.request.Analysis.*;
import com.projectpilot.exceptions.custom.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@Repository
public class DocumentRepository {
    private final JdbcClient db;
    private final AnalysisRepository events;
    private static final String SELECT="""
        select d.id,d.project_id,d.name,d.url,d.framework,d.framework_version,d.state,d.generation,
        d.content_hash,d.chunk_count,d.indexed_at,d.failure,d.language,d.active_generation,d.priority from documents d
        join projects p on p.id=d.project_id where p.owner_id=? and
        """;
    private final LifecycleRepository lifecycle;
    public void allowUrl(UUID project) { lifecycle.allowUrl(project); }
    public DocumentRepository(JdbcClient db,AnalysisRepository events,LifecycleRepository lifecycle) {
        this.lifecycle=lifecycle;
        this.db=db;
        this.events=events;
    }

    public List<Document> list(UUID owner, UUID project) {
        return db.sql(SELECT+" d.project_id=? order by d.name").params(owner,project).query(Document.class).list();
    }

    public Document get(UUID owner, UUID id) {
        return db.sql(SELECT+" d.id=?").params(owner,id).query(Document.class).optional()
            .orElseThrow(()->new ApiException(NOT_FOUND));
    }

    @Transactional
    public Document priority(UUID owner,UUID id,Priority priority) {
        var doc=get(owner,id);
        if(db.sql("update documents set priority=? where id=? and project_id=?")
            .params(priority.name(),id,doc.projectId()).update()!=1) throw new ApiException(NOT_FOUND);
        events.event(doc.projectId(),"DOCUMENT_PRIORITY_"+priority.name(),id);
        return get(owner,id);
    }

    public String payload(UUID id) {
        return db.sql("select payload from documents where id=?").param(id).query(String.class).single();
    }

    @Transactional
    public Document add(UUID owner, UUID project, String name, String url, String framework, String version,
                        String hash, String payload,String language,Priority priority) {
        var existing=db.sql("select id from documents where project_id=? and fingerprint=?")
            .params(project,hash).query(UUID.class).optional();
        if(existing.isPresent()) return get(owner,existing.get());
        lifecycle.checkUpload(project,payload==null?0:payload.length());
        UUID id=UUID.randomUUID();
        db.sql("""
            insert into documents(id,project_id,name,url,framework,framework_version,fingerprint,payload,language,state,priority)
            values(?,?,?,?,?,?,?,?,?,'PENDING',?)
            """).params(id,project,name).param(url).param(framework).param(version).param(hash).param(payload).param(language).param(priority==null?"NORMAL":priority.name()).update();
        events.event(project,"DOCUMENT_PENDING",id);
        return get(owner,id);
    }

    @Transactional
    public Document reindex(UUID owner,UUID id) {
        Document doc=get(owner,id);
        db.sql("""
            update documents set state='PENDING',lease=null,generation=generation+1,attempts=0,
            failure=null,due=current_timestamp where id=?
            """).param(id).update();
        events.event(doc.projectId(),"DOCUMENT_PENDING",id);
        return get(owner,id);
    }

    @Transactional
    public void delete(UUID owner,UUID id) {
        Document doc=get(owner,id);
        lifecycle.forgetDocument(doc.projectId(),id);
        db.sql("delete from documents where id=?").param(id).update();
        events.event(doc.projectId(),"DOCUMENT_DELETED",id);
    }

    @Transactional
    public void index(Work w, Document doc, List<Chunk> chunks,String hash,String key) {
        if(db.sql("""
            update documents set state='COMPLETED',lease=null,content_hash=?,embedding_key=?,
            indexed_at=current_timestamp,active_generation=generation,chunk_count=? where id=? and lease=? and generation=? and due>current_timestamp
            """).params(hash,key,chunks.size(),w.id(),w.lease(),doc.generation()).update()!=1) return;
        db.sql("delete from document_chunks where document_id=?").param(w.id()).update();
        int ordinal=0;
        for(Chunk chunk:chunks) {
            db.sql("""
                insert into document_chunks(id,document_id,generation,ordinal,section,body,dimensions,embedding)
                values(?,?,?,?,?,?,?,cast(? as vector))
                """).params(UUID.randomUUID(),w.id(),doc.generation(),ordinal++,chunk.section(),chunk.body(),
                    chunk.vector().length,Arrays.toString(chunk.vector())).update();
        }
        events.record(AnalysisRepository.Kind.DOCUMENT,w,"COMPLETED");
        events.event(w.project(),"DOCUMENT_COMPLETED",w.id());
    }

    public boolean available(UUID project,String key) {
        return db.sql("select count(*) from documents where project_id=? and embedding_key=? and priority<>'DISABLED' and active_generation is not null")
            .params(project,key).query(Long.class).single()>0;
    }

    public List<Citation> search(UUID project,String key,float[] vector,String language,String framework,String version) {
        String query=Arrays.toString(vector);
        return db.sql("""
            with candidates as materialized (
                select c.id as chunk_id,d.id as document_id,d.name,d.url,d.framework,d.framework_version,
                c.section,c.ordinal,d.content_hash,c.body,c.embedding,d.language,c.generation,d.indexed_at,d.priority,
                case when d.active_generation<>d.generation then 'PREVIOUS_GENERATION'
                     when d.framework_version is not null and ?<>'' and d.framework_version<>? then 'VERSION_MISMATCH'
                     when d.indexed_at<? then 'OLDER_THAN_90_DAYS'
                     when d.framework_version is not null and ?='' then 'VERSION_UNKNOWN' else 'CURRENT_INDEX' end freshness
                from document_chunks c join documents d on d.id=c.document_id
                where d.project_id=? and d.embedding_key=? and d.priority<>'DISABLED' and c.generation=d.active_generation and c.dimensions=?
                and (?='' or d.language is null or lower(d.language)=?)
                and (?='' or d.framework is null or lower(d.framework)=?)
            )
            select chunk_id,document_id,name,url,framework,framework_version,section,ordinal,content_hash,body,language,generation,indexed_at,freshness,priority
            from candidates where (embedding <=> cast(? as vector)) < 0.7
            order by case when framework_version=? then 0 when framework_version is null then 1 else 2 end,
            case when freshness='PREVIOUS_GENERATION' then 1 else 0 end,
            (embedding <=> cast(? as vector)) + case priority when 'HIGH' then -0.025 when 'LOW' then 0.025 else 0 end,
            document_id,ordinal limit 4
            """).params(version,version,java.time.OffsetDateTime.now().minusDays(90),version,
                project,key,vector.length,language,language,framework,framework,query,version,query).query(Citation.class).list();
    }
}
