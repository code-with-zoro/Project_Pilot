package com.projectpilot;

import com.projectpilot.dtos.request.Intelligence.*;
import com.projectpilot.repositories.*;
import com.projectpilot.repositories.AnalysisRepository.Kind;
import com.projectpilot.services.impact.*;
import com.projectpilot.services.memory.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IntelligenceIT extends ReviewIT {
    @Autowired GraphRepository graph;
    @Autowired ImpactService impact;
    @Autowired ConversationService chats;
    @Autowired MemoryRepository memory;
    @Autowired RiskRepository risks;
    @Autowired UsageRepository usage;

    @Test void riskEvidenceAndSpendingFence() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        UUID pid=UUID.fromString(project);
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/api/chat",exchange->{
            calls.incrementAndGet();
            var valid=json.createObjectNode().put("title","Potential nullable return").put("category","RUNTIME_EXCEPTION")
                .put("severity","HIGH").put("symbol","A.load()").put("cause","Return value changed")
                .put("trigger","Caller dereferences result").put("consequence","Caller may throw")
                .put("mitigation","Check caller contract").put("test","Exercise absent value")
                .put("side","after").put("quote","return null;").put("verificationStatus","VERIFIED");
            var out=json.createObjectNode();
            out.putArray("findings").add(valid).add(valid.deepCopy().put("quote","fabricated evidence"))
                .add(valid.deepCopy().put("documentationGrounded",true)).add(valid.deepCopy().put("symbol","A.other()"));
            var wrapper=json.createObjectNode().put("prompt_eval_count",11).put("eval_count",7);
            wrapper.putObject("message").put("content",out.toString());
            byte[] bytes=json.writeValueAsBytes(wrapper);
            exchange.sendResponseHeaders(200,bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            select(create("OLLAMA","CHAT","{\"model\":\"test\",\"baseUrl\":\"http://localhost:"+server.getAddress().getPort()+"\"}"));
            var initial=save(1,"class A { String load(){return \"ok\";} }");
            UUID file=reviews.get(owner,accept(initial,"QUEUED")).fileId();
            var changed=save(2,"class A { String load(){return null;} }");
            changed.putArray("changedSymbols").add("A.load()");
            changed.putArray("references").addObject().put("symbol","A.load()").put("filePath","Consumer.java").put("startLine",2);
            accept(changed,"QUEUED");
            var request=new Impact(file,3,10,true);
            var report=impact.request(owner,pid,request);
            impact.analyze(jobs.claim(Kind.IMPACT,report.id()).orElseThrow());
            var output=graph.report(owner,report.id()).result();
            assertEquals(3,output.get("rejected").asInt());
            assertEquals(1,output.get("findings").size());
            var finding=output.at("/findings/0");
            assertEquals("UNVERIFIED",finding.path("verificationStatus").asText());
            assertEquals("POTENTIAL",finding.path("evidenceClassification").asText());
            assertEquals("Consumer.java",finding.at("/affected/0/file").asText());
            assertEquals("NEWLY_INTRODUCED",risks.compare(owner,pid,file,null,1,2).getFirst().get("evolution"));
            assertEquals(18,usage.summary(owner,pid).chargedToday());
            usage.set(owner,pid,new com.projectpilot.dtos.request.Usage.Limits(18,18,null,null,16384,1,5,3));
            var next=impact.request(owner,pid,request);
            impact.analyze(jobs.claim(Kind.IMPACT,next.id()).orElseThrow());
            assertEquals("TOO_MANY_REQUESTS",graph.report(owner,next.id()).result().path("reasoningStatus").asText());
            assertEquals(1,calls.get());
        } finally {server.stop(0);}
    }

    UUID index(String path,String symbol,String callerPath,String caller) throws Exception {
        var event=save(1,"public int "+symbol+"();").put("filePath",path).put("referenceCoverage","COMPLETE");
        event.putArray("changedSymbols").add(symbol);
        var refs=event.putArray("references");
        if(callerPath!=null) refs.addObject().put("filePath",callerPath).put("symbolId",symbol)
            .put("caller",caller).put("startLine",1).put("endLine",1).put("snippet",symbol+"()");
        return reviews.get(owner,accept(event,"QUEUED")).fileId();
    }

    @Test void followsReferencesAndUpdatesRenames() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        UUID pid=UUID.fromString(project);
        index("Ctest.java","test",null,null);
        index("B.java","run","Ctest.java","test");
        UUID root=index("A.java","load","B.java","run");
        var report=impact.request(owner,pid,new Impact(root,3));
        assertEquals("B.java",report.evidence().at("/directFiles/0").asText());
        assertEquals("Ctest.java",report.evidence().at("/indirectFiles/0").asText());
        assertTrue(report.evidence().path("partial").asBoolean());
        impact.analyze(jobs.claim(Kind.IMPACT,report.id()).orElseThrow());
        assertEquals("Ctest.java",graph.report(owner,report.id()).result().at("/dependentTests/0").asText());
        assertThrows(ApiException.class,()->graph.report(UUID.randomUUID(),report.id()));
        assertThrows(ApiException.class,()->impact.request(owner,UUID.randomUUID(),new Impact(root,3)));
        accept(save(2,"public int run();").put("eventType","FILE_RENAMED")
            .put("previousFilePath","B.java").put("filePath","Moved.java"),"QUEUED");
        assertEquals("Moved.java",graph.references(root).getFirst().dependentPath());
        accept(save(3,"").put("eventType","FILE_DELETED").put("filePath","Moved.java"),"DELETED");
        assertTrue(graph.references(root).isEmpty());
        assertFalse(graph.file(owner,root).complete());
        assertEquals("B.java",graph.report(owner,report.id()).evidence().at("/directFiles/0").asText());
    }

    @Test void durableHistoryAndStreaming() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var captured=new AtomicReference<String>();
        server.createContext("/api/chat",exchange->{
            var body=json.readTree(exchange.getRequestBody());
            captured.set(body.at("/messages/1/content").asText());
            String output=body.path("stream").asBoolean() ?
                "{\"message\":{\"content\":\"one\"}}\n{\"message\":{\"content\":\" two\"},\"done\":true}\n" :
                "{\"message\":{\"content\":\"reply\"}}";
            exchange.sendResponseHeaders(200,output.length());
            exchange.getResponseBody().write(output.getBytes());
            exchange.close();
        });
        server.start();
        try {
            select(create("OLLAMA","CHAT","{\"model\":\"test\",\"baseUrl\":\"http://localhost:"+server.getAddress().getPort()+"\"}"));
            UUID pid=UUID.fromString(project);
            var chat=chats.create(owner,pid,new CreateChat("First"));
            var second=chats.create(owner,pid,new CreateChat("Other"));
            chats.decisions(owner,pid,new Decisions("Use explicit contracts"));
            send(LINKS+"handshake",pair).andExpect(status().isOk());
            UUID file=index("Example.java","example",null,null);
            assertEquals("reply",chats.answer(owner,chat.id(),new Ask("Question 1",file),null));
            assertTrue(captured.get().contains("Example.java"));
            assertTrue(captured.get().contains("Use explicit contracts"));
            var parts=new ArrayList<String>();
            assertEquals("one two",chats.answer(owner,chat.id(),new Ask("Question 2",null),parts::add));
            assertEquals(List.of("one"," two"),parts);
            assertTrue(captured.get().contains("Question 1"));
            assertEquals(4,chats.messages(owner,chat.id(),0).size());
            assertThrows(ApiException.class,()->chats.messages(UUID.randomUUID(),chat.id(),0));
            chats.answer(owner,second.id(),new Ask("Independent",null),null);
            assertFalse(captured.get().contains("Question 1"));
            assertThrows(ApiException.class,()->chats.answer(owner,chat.id(),new Ask("Unknown",UUID.randomUUID()),null));
            assertEquals(4,chats.messages(owner,chat.id(),0).size());
            var lease=memory.acquire(chat.id());
            assertThrows(ApiException.class,()->chats.answer(owner,chat.id(),new Ask("Concurrent",null),null));
            memory.release(chat.id(),lease);
            for(int i=0;i<5;i++) memory.finish(chat.id(),memory.acquire(chat.id()),"next","answer");
            assertTrue(memory.earlier(chat.id()).contains("Question 1"));
            assertEquals(12,memory.get(chat.id().toString()).size());
            memory.summarize(jobs.claim(Kind.SUMMARY,pid).orElseThrow());
            assertTrue(memory.knowledge(pid).summary().contains("Example.java"));
            chats.delete(owner,chat.id());
            assertTrue(memory.history(chat.id(),0).isEmpty());
            assertEquals(1,chats.list(owner,pid).size());
        } finally { server.stop(0); }
    }
}
