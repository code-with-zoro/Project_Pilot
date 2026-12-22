package com.projectpilot;

import java.util.*;
import java.util.concurrent.*;
import java.time.OffsetDateTime;
import com.projectpilot.dtos.request.Usage.*;
import com.projectpilot.repositories.*;
import com.projectpilot.repositories.AnalysisRepository.Kind;
import com.projectpilot.services.*;
import com.projectpilot.enums.Purpose;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.services.impact.JavaAnalyzer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HardeningIT extends IntakeTest {
    @Autowired UsageRepository ledger;
    @Autowired ProviderService providers;
    @Autowired AnalysisRepository jobs;
    @Autowired GraphRepository graph;
    @Autowired LifecycleRepository retention;
    @Autowired org.springframework.jdbc.core.simple.JdbcClient database;
    @Autowired MemoryRepository memory;
    @Autowired RiskRepository risks;
    @Autowired com.projectpilot.services.impact.ImpactService impact;
    @Autowired ContextBudget context;

    private void analyze(UUID projectId,UUID file) {
        var report=impact.request(owner,projectId,new com.projectpilot.dtos.request.Intelligence.Impact(file,3));
        impact.analyze(jobs.claim(Kind.IMPACT,report.id()).orElseThrow());
    }

    @Test void eraseFencesLeasedWorkAndRemovesLatest() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        UUID pid=UUID.fromString(project);
        UUID review=accept(save(1,"class Erstwhile {}"),"QUEUED");
        outbox.deliver(review);
        var lease=jobs.claim(Kind.REVIEW,review).orElseThrow();
        assertThrows(ApiException.class,()->retention.eraseContent(UUID.randomUUID(),pid));
        assertEquals("class Erstwhile {}",jobs.source(review).sourceText());
        retention.eraseContent(owner,pid);
        jobs.complete(lease,"obsolete");
        assertTrue(jobs.reviews(owner,null,review).isEmpty());
        assertEquals(0,database.sql("select count(*) from integrations where project_id=?").param(pid).query(Integer.class).single());
        assertEquals(0,database.sql("select count(*) from snapshots where source_text='class Erstwhile {}'").query(Integer.class).single());
        assertEquals(0,database.sql("select count(*) from project_events where project_id=?").param(pid).query(Integer.class).single());
    }

    @Test void riskEvolution() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        UUID pid=UUID.fromString(project);
        String previous="class A { public void pay() {} }";
        UUID file=jobs.reviews(owner,null,accept(save(1,previous),"QUEUED")).getFirst().fileId();
        accept(save(2,"class A {}"),"QUEUED");
        analyze(pid,file);
        var row=risks.list(owner,pid,file,"A.pay()",2L,"BREAKING_API","HIGH",0).getFirst();
        assertEquals("UNVERIFIED",row.get("verificationStatus").asText());
        assertEquals("NEWLY_INTRODUCED",risks.compare(owner,pid,file,null,1,2).getFirst().get("evolution"));
        assertThrows(ApiException.class,()->risks.summary(UUID.randomUUID(),pid));
        accept(save(3,previous),"QUEUED");
        analyze(pid,file);
        assertEquals("NO_LONGER_ASSESSABLE",risks.compare(owner,pid,file,null,2,3).getFirst().get("evolution"));
        risks.resolve(owner,pid,UUID.fromString(row.path("riskId").asText()),3);
        assertEquals("RESOLVED",risks.compare(owner,pid,file,null,2,3).getFirst().get("evolution"));
        accept(save(4,"class A {}"),"QUEUED");
        analyze(pid,file);
        assertEquals("REINTRODUCED",risks.compare(owner,pid,file,"A.pay()",3,4).getFirst().get("evolution"));
        assertEquals(2,context.history(owner,pid,file).size());
    }

    @Test void contextOmissions() throws Exception {
        UUID pid=UUID.fromString(project);
        select(create("OLLAMA","CHAT","{\"model\":\"test\",\"baseUrl\":\"http://localhost:11773\"}"));
        var model=providers.selected(owner,pid,Purpose.CHAT);
        ledger.price(owner,new Price(model.provider,model.model,java.math.BigDecimal.ZERO,java.math.BigDecimal.ZERO,2200));
        var data=json.createObjectNode().put("previous","x".repeat(2000)).put("current","new");
        context.fit(owner,model,"review",data);
        assertEquals("previous",data.at("/omitted/0").asText());
        assertEquals("new",data.path("current").asText());
    }

    @Test void expiredLease() {
        UUID pid=UUID.fromString(project);
        var work=jobs.claim(Kind.SUMMARY,pid).orElseThrow();
        database.sql("update project_summaries set due=? where id=?").params(OffsetDateTime.now().minusMinutes(2),pid).update();
        assertFalse(jobs.renew(Kind.SUMMARY,work));
        memory.summarize(work);
        assertEquals("PROCESSING",memory.knowledge(pid).summaryState());
        jobs.due(Kind.SUMMARY);
        assertEquals("RETRY_WAIT",memory.knowledge(pid).summaryState());
    }

    @Test void policySwitchBlocksDispatch() throws Exception {
        UUID pid=UUID.fromString(project);
        var hosted=new com.projectpilot.dtos.request.ProviderRequests.Policy(false,
            com.projectpilot.dtos.request.ProviderRequests.Mode.HOSTED);
        providers.policy(owner,pid,hosted);
        select(create("OPENAI","CHAT","{\"model\":\"test\",\"apiKey\":\"synthetic\"}"));
        var config=providers.selected(owner,pid,Purpose.CHAT);
        var work=jobs.claim(Kind.SUMMARY,pid).orElseThrow();
        try(var guard=new ExecutionGuard(jobs,Kind.SUMMARY,work)) {
            providers.policy(owner,pid,new com.projectpilot.dtos.request.ProviderRequests.Policy(true,null));
            assertThrows(ApiException.class,()->ledger.reserve(config,"REVIEW",1,64,false));
            assertEquals(0,ledger.summary(owner,pid).requestsToday());
        }
    }

    @Test void concurrentReservations() throws Exception {
        UUID pid=UUID.fromString(project);
        select(create("OLLAMA","CHAT","{\"model\":\"test\",\"baseUrl\":\"http://localhost:11773\"}"));
        var config=providers.selected(owner,pid,Purpose.CHAT);
        ledger.set(owner,null,new Limits(2000,2000,null,null,2000,10,20,1));
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var barrier=new CyclicBarrier(6);
            List<Future<UsageRepository.Ticket>> futures=new ArrayList<>();
            for(int i=0;i<6;i++) futures.add(pool.submit(()->{
                barrier.await();
                try { return ledger.reserve(config,"CHAT",1,100,false); }
                catch(ApiException ex) { assertEquals(429,ex.status.value()); return null; }
            }));
            int count=0;
            for(var future:futures) if(future.get()!=null) count++;
            assertEquals(1,count);
            var usage=ledger.summary(owner,pid);
            assertEquals(1,usage.unknownTokensMonth());
            assertNull(usage.estimatedMonth());
            assertNull(usage.chargedUsdToday());
            for(var future:futures) if(future.get()!=null) ledger.finish(future.get(),"SUCCESS",10L,4L,14L,null,false);
            assertEquals(14,ledger.summary(owner,pid).chargedToday());
        }
    }

    @Test void replayRenameAndMetadata() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        var first=save(1,"class A {}");
        UUID id=accept(first,"QUEUED");
        var reordered=json.createObjectNode();
        var names=new ArrayList<String>();
        first.fieldNames().forEachRemaining(names::add);
        for(var name:names.reversed()) reordered.set(name,first.get(name));
        assertEquals(id,accept(reordered,"DUPLICATE"));
        accept(save(2,"class A {}").put("eventType","FILE_RENAMED").put("previousFilePath","src/Hello.java").put("filePath","B.java"),"QUEUED");
        accept(save(3,"class A {}").put("eventType","FILE_RENAMED").put("previousFilePath","B.java"),"QUEUED");
        accept(save(2,"class B {}").put("filePath","B.java"),"STALE");
    }

    @Test void cancellationFencesWork() throws Exception {
        UUID pid=UUID.fromString(project);
        var w=jobs.claim(Kind.SUMMARY,pid).orElseThrow();
        assertTrue(jobs.claim(Kind.SUMMARY,pid).isEmpty());
        assertTrue(jobs.renew(Kind.SUMMARY,w));
        try(var guard=new ExecutionGuard(jobs,Kind.SUMMARY,w)) {
            ExecutionGuard.check();
            jobs.control(owner,Kind.SUMMARY,pid,false);
            assertThrows(ApiException.class,ExecutionGuard::check);
        }
        assertFalse(jobs.owns(Kind.SUMMARY,w));
        assertEquals(2,jobs.history(owner,Kind.SUMMARY,pid).size());
    }

    @Test void documentOfflineAndQuota() {
        UUID pid=UUID.fromString(project);
        assertThrows(ApiException.class,()->retention.allowUrl(pid));
        retention.set(owner,pid,new LifecycleRepository.Retention(1,1,1,1,1024));
        assertThrows(ApiException.class,()->retention.checkUpload(pid,1025));
        retention.purge(owner,pid);
    }

    @Test void deltaAndOverloads() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        var a=save(1,"class A {void a(){} void b(){}}").put("inventoryMode","FULL");
        a.putArray("changedSymbols").add("a").add("b");
        var edges=a.putArray("references");
        for(var s:List.of("a","b")) edges.addObject().put("symbol",s).put("startLine",1).put("filePath",s+".java");
        UUID file=jobs.reviews(owner,null,accept(a,"QUEUED")).getFirst().fileId();
        var second=save(2,"class A {void b(){}}");
        second.putArray("changedSymbols").addObject().put("symbol","a").put("changeType","REMOVED");
        accept(second,"QUEUED");
        assertEquals("b",graph.references(file).getFirst().symbolId());
        assertEquals(1L,graph.references(file).getFirst().evidenceRevision());
        var diff=new JavaAnalyzer().compare("A.java","class A {void a(int x){} void a(){}}","class A {void a(){}}");
        assertEquals(1,diff.changes().size());
        assertEquals("REMOVED",diff.changes().getFirst().change());
    }
}
