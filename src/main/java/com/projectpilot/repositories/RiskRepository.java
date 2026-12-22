package com.projectpilot.repositories;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.projectpilot.exceptions.custom.ApiException;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import static org.springframework.http.HttpStatus.*;

@Repository
public class RiskRepository {
    private final JdbcClient db;
    private final ObjectMapper json;
    private final UsageRepository access;
    public RiskRepository(JdbcClient db,ObjectMapper json,UsageRepository access) {
        this.db=db; this.json=json; this.access=access;
    }
    public void store(UUID project,UUID impact,JsonNode findings) {
        for(var f:findings) db.sql("""
            insert into risk_findings(id,project_id,impact_id,file_id,revision,identity_key,category,severity,symbol,report)
            values(?,?,?,?,?,?,?,?,?,?)
            """).params(UUID.fromString(f.get("riskId").asText()),project,impact,UUID.fromString(f.get("fileId").asText()),
                f.get("revision").asLong(),UUID.fromString(f.get("identity").asText()),f.get("category").asText(),
                f.get("severity").asText(),f.get("symbol").asText(),f.toString()).update();
    }

    public List<JsonNode> list(UUID owner,UUID project,UUID file,String symbol,Long revision,String category,String severity,int page) {
        access.authorize(owner,project);
        if(page<0 || page>1000000) throw new ApiException(BAD_REQUEST);
        String sql="select f.report,r.revision from risk_findings f left join risk_resolutions r on r.risk_id=f.id where f.project_id=?";
        var params=new ArrayList<Object>();
        params.add(project);
        if(file!=null){sql+=" and f.file_id=?";params.add(file);}
        if(symbol!=null){sql+=" and f.symbol=?";params.add(symbol);}
        if(revision!=null){sql+=" and f.revision=?";params.add(revision);}
        if(category!=null){sql+=" and f.category=?";params.add(category);}
        if(severity!=null){sql+=" and f.severity=?";params.add(severity);}
        params.add(page*50);
        return db.sql(sql+" order by f.created_at desc,f.id limit 50 offset ?").params(params).<JsonNode>query((rs,n)->{
            try {
                var row=(ObjectNode)json.readTree(rs.getString(1));
                if(rs.getObject(2)!=null) row.put("resolvedAtRevision",rs.getLong(2));
                return row;
            } catch(java.io.IOException e){throw new IllegalStateException(e);}
        }).list();
    }

    public List<Map<String,Object>> summary(UUID owner,UUID project) {
        access.authorize(owner,project);
        return db.sql("""
            select category,severity,count(*) as reports,count(distinct identity_key) as identities,
            count(r.risk_id) as developer_resolutions from risk_findings f
            left join risk_resolutions r on f.id=r.risk_id where project_id=?
            group by category,severity order by category,severity
            """).param(project).query().listOfRows();
    }

    @Transactional
    public void resolve(UUID owner,UUID project,UUID id,long revision) {
        access.authorize(owner,project);
        if(db.sql("""
            insert into risk_resolutions(risk_id,snapshot_id,revision)
            select f.id,s.event_id,s.revision from risk_findings f join snapshots s on f.file_id=s.file_id
            where f.project_id=? and f.id=? and s.revision=? and s.revision>f.revision
            and not exists(select 1 from risk_resolutions where risk_id=f.id)
            """).params(project,id,revision).update()!=1) throw new ApiException(CONFLICT);
    }

    public List<Map<String,Object>> compare(UUID owner,UUID project,UUID file,String symbol,long from,long to) {
        access.authorize(owner,project);
        if(from>=to) throw new ApiException(BAD_REQUEST);
        if(db.sql("""
            select count(*) from snapshots s join source_files f on f.id=s.file_id join integrations i on i.id=f.integration_id
            where i.project_id=? and s.file_id=? and s.revision in (?,?)
            """).params(project,file,from,to).query(Integer.class).single()!=2) throw new ApiException(NOT_FOUND);
        return db.sql("""
            with history as (
              select f.identity_key,f.category,f.symbol,min(f.revision) as first_seen,
                max(case when f.revision<=? then f.revision end) as prior_seen,
                max(f.revision) as last_seen,max(case when r.revision<=? then r.revision end) as resolved
              from risk_findings f left join risk_resolutions r on f.id=r.risk_id
              where f.project_id=? and f.file_id=? and f.revision<=?
            """+(symbol==null?"":" and f.symbol=? ")+"""
              group by f.identity_key,f.category,f.symbol
            )
            select *,case
              when last_seen=? and resolved is not null and resolved<last_seen and prior_seen<resolved then 'REINTRODUCED'
              when last_seen=? and prior_seen=? then 'STILL_PRESENT'
              when last_seen=? and first_seen=? then 'NEWLY_INTRODUCED'
              when last_seen=? then 'PREVIOUSLY_EXISTING'
              when resolved>last_seen then 'RESOLVED'
              else 'NO_LONGER_ASSESSABLE' end as evolution
            from history order by identity_key
            """).params(from,to,project,file,to).params(symbol==null?List.of():List.of(symbol))
            .params(to,to,from,to,to,to).query().listOfRows();
    }
}
