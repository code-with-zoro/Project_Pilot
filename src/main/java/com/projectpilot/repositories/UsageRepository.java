package com.projectpilot.repositories;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpilot.dtos.request.Usage.*;
import com.projectpilot.entities.AiProviderConfigEntity;
import com.projectpilot.exceptions.custom.ApiException;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;
import static org.springframework.http.HttpStatus.*;

@Repository
public class UsageRepository {
    private final JdbcClient db;
    private final ObjectMapper json;
    public UsageRepository(JdbcClient db,ObjectMapper json) { this.db=db; this.json=json; }

    public void authorize(UUID account,UUID project) {
        if(project!=null && db.sql("select id from projects where owner_id=? and id=?")
            .params(account,project).query(UUID.class).optional().isEmpty()) throw new ApiException(NOT_FOUND);
    }

    private void lock(UUID account) {
        db.sql("select id from accounts where id=? for update").param(account).query(UUID.class).single();
    }

    private Limits limits(UUID account,UUID project) {
        String value=db.sql("select config from ai_limits where scope_id=? and account_id=?")
            .params(project==null?account:project,account).query(String.class).optional().orElse(null);
        try { return value==null ? Limits.defaults() : json.readValue(value,Limits.class); }
        catch(Exception e) { throw new IllegalStateException(e); }
    }

    @Transactional
    public Limits set(UUID account,UUID project,Limits limits) {
        lock(account);
        authorize(account,project);
        UUID scope=project==null?account:project;
        db.sql("delete from ai_limits where scope_id=? and account_id=?").params(scope,account).update();
        db.sql("insert into ai_limits(scope_id,account_id,project_id,config) values(?,?,?,?)")
            .params(scope,account).param(project).param(json.valueToTree(limits).toString()).update();
        return limits;
    }

    @Transactional
    public Price price(UUID account,Price price) {
        lock(account);
        db.sql("delete from ai_prices where account_id=? and provider=? and model=?")
            .params(account,price.provider().name(),price.model()).update();
        db.sql("insert into ai_prices values(?,?,?,?,?,?)").params(account,price.provider().name(),
            price.model(),price.inputRate(),price.outputRate(),price.contextTokens()).update();
        return price;
    }

    public Price price(UUID account,AiProviderConfigEntity a) {
        return db.sql("select provider,model,input_rate,output_rate,context_tokens from ai_prices where account_id=? and provider=? and model=?")
            .params(account,a.provider.name(),a.model).query(Price.class).optional().orElse(null);
    }

    public List<Map<String,Object>> history(UUID account,UUID project,int page) {
        authorize(account,project);
        if(page<0 || page>1000000) throw new ApiException(BAD_REQUEST);
        return db.sql("select * from ai_usage where account_id=? "+(project==null?"":"and project_id=? ")+
            "order by started desc,id limit 50 offset ?").params(project==null?List.of(account,page*50):List.of(account,project,page*50))
            .query().listOfRows();
    }

    private BigDecimal remaining(BigDecimal cap,BigDecimal used) {
        return cap==null || used==null ? null : cap.subtract(used);
    }

    public Summary summary(UUID account,UUID project) {
        authorize(account,project);
        Limits limits=limits(account,project);
        var now=OffsetDateTime.now(ZoneOffset.UTC);
        var day=now.toLocalDate().atStartOfDay().atOffset(ZoneOffset.UTC);
        var month=day.withDayOfMonth(1);
        return db.sql("""
            select count(case when started>=? then 1 end),
            coalesce(sum(case when started>=? then charged_tokens else 0 end),0),
            coalesce(sum(case when started>=? then charged_tokens else 0 end),0),
            count(case when status='RESERVED' then 1 end),
            count(case when started>=? then 1 end),
            count(case when started>=? and embedding=true then 1 end),
            sum(case when started>=? then charged_usd end),sum(case when started>=? then charged_usd end),
            sum(case when started>=? then estimated end),
            count(case when started>=? and charged_usd is null then 1 end),
            count(case when started>=? and total_tokens is null then 1 end),
            count(case when started>=? and charged_usd is null then 1 end)
            from ai_usage where account_id=? and (started>=? or status='RESERVED')
            """+(project==null?"":" and project_id=?"))
            .params(day,day,month,now.minusMinutes(1),day,day,month,month,month,month,day,account,
                month.isBefore(now.minusMinutes(1))?month:now.minusMinutes(1))
            .params(project==null?List.of():List.of(project)).query((r,n)->{
                BigDecimal today=r.getLong(12)>0?null:Objects.requireNonNullElse(r.getBigDecimal(7),BigDecimal.ZERO);
                BigDecimal monthly=r.getLong(10)>0?null:Objects.requireNonNullElse(r.getBigDecimal(8),BigDecimal.ZERO);
                return new Summary(limits,r.getLong(1),r.getLong(2),r.getLong(3),limits.dailyTokens()-r.getLong(2),
                    limits.monthlyTokens()-r.getLong(3),r.getLong(4),r.getLong(5),r.getLong(6),today,monthly,
                    remaining(limits.dailyUsd(),today),remaining(limits.monthlyUsd(),monthly),
                    r.getBigDecimal(9),r.getLong(10),r.getLong(11));
            }).single();
    }

    public record Ticket(UUID id,UUID owner,Price price,long started,long tokens,BigDecimal money) {}

    private static BigDecimal estimate(Price p,long in,long out) {
        return p==null?null:p.inputRate().multiply(BigDecimal.valueOf(in)).add(p.outputRate()
            .multiply(BigDecimal.valueOf(out))).movePointLeft(6).setScale(10,RoundingMode.CEILING);
    }

    private boolean blocked(BigDecimal limit,BigDecimal remaining,BigDecimal cost) {
        return limit!=null && (cost==null || remaining==null || cost.compareTo(remaining)>0);
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public Ticket reserve(AiProviderConfigEntity a,String operation,int attempt,int bytes,boolean embedding) {
        UUID account=db.sql("select owner_id from projects where id=?").param(a.projectId).query(UUID.class)
            .optional().orElseThrow(()->new ApiException(NOT_FOUND));
        lock(account);
        var current=db.sql("""
            select (p.local_only or p.network_mode <> 'HOSTED') from projects p join ai_providers a on a.project_id=p.id
            where a.id=? and a.version=? and p.id=? and (a.selected or ?)
            """).params(a.id,a.version,a.projectId,operation.equals("PROBE")).query(Boolean.class)
            .optional().orElseThrow(()->new ApiException(CONFLICT));
        if(current && !a.provider.local()) throw new ApiException(FORBIDDEN);
        var now=OffsetDateTime.now(ZoneOffset.UTC);
        db.sql("update ai_usage set status='UNKNOWN' where account_id=? and status='RESERVED' and started<?")
            .params(account,now.minusMinutes(15)).update();
        Price price=price(account,a);
        long input=bytes+128L,output=embedding?0:a.maxTokens;
        long tokens=input+output;
        BigDecimal cost=estimate(price,input,output);
        if(price!=null && tokens>price.contextTokens()) throw new ApiException(PAYLOAD_TOO_LARGE);
        for(var s:List.of(summary(account,null),summary(account,a.projectId))) {
            var l=s.limits();
            if(tokens>l.maxTokens() || tokens>s.remainingToday() || tokens>s.remainingMonth()
                || s.active()>=l.concurrent() || s.lastMinute()>=l.requestsPerMinute()
                || embedding && s.embeddingsToday()>=l.dailyEmbeddings()
                || blocked(l.dailyUsd(),s.remainingUsdToday(),cost) || blocked(l.monthlyUsd(),s.remainingUsdMonth(),cost))
                throw new ApiException(TOO_MANY_REQUESTS);
        }
        com.projectpilot.services.ExecutionGuard.check();
        UUID id=UUID.randomUUID();
        db.sql("""
            insert into ai_usage(id,account_id,project_id,provider,model,operation,embedding,attempt,started,status,charged_tokens,charged_usd)
            values(?,?,?,?,?,?,?,?,?,'RESERVED',?,?)
            """).params(id,account,a.projectId,a.provider.name(),a.model,operation,embedding,attempt,now,tokens)
            .param(cost).update();
        return new Ticket(id,account,price,System.nanoTime(),tokens,cost);
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void finish(Ticket t,String status,Long in,Long out,Long total,BigDecimal actual,boolean embedding) {
        lock(t.owner());
        if(total==null && in!=null && (out!=null || embedding)) total=in+(out==null?0:out);
        BigDecimal estimate=in!=null && (out!=null || embedding)?estimate(t.price(),in,out==null?0:out):null;
        db.sql("""
            update ai_usage set status=?,input_tokens=?,output_tokens=?,total_tokens=?,estimated=?,reported=?,
            latency_ms=?,charged_tokens=?,charged_usd=? where id=? and status='RESERVED'
            """).param(status).param(in).param(out).param(total).param(estimate).param(actual)
            .params((System.nanoTime()-t.started())/1000000,total==null?t.tokens():total)
            .param(actual!=null?actual:estimate!=null?estimate:t.money()).param(t.id()).update();
    }
}
