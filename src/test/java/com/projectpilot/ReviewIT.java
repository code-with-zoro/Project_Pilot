package com.projectpilot;

import com.projectpilot.repositories.*;
import com.projectpilot.repositories.AnalysisRepository.Kind;
import com.projectpilot.services.analysis.ReviewService;
import com.projectpilot.services.documentation.DocumentationService;
import com.projectpilot.exceptions.custom.ApiException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReviewIT extends PostgresIT {
    @Autowired AnalysisRepository jobs;
    @Autowired DocumentRepository docs;
    @Autowired DocumentationService documents;
    @Autowired ReviewService reviews;
    @Autowired com.projectpilot.services.impact.ImpactService impacts;
    @Autowired com.projectpilot.services.impact.RiskEngine engine;

    @Test void upgradePhaseSeven() throws Exception {
        String url=db.getJdbcUrl();
        try(var link=java.sql.DriverManager.getConnection(url,db.getUsername(),db.getPassword());
            var sql=link.createStatement()) { sql.execute("create database pilot_upgrade"); }
        String upgrade=url.replace("/"+db.getDatabaseName(),"/pilot_upgrade");
        assertNotEquals(url,upgrade);
        var config=org.flywaydb.core.Flyway.configure().dataSource(upgrade,db.getUsername(),db.getPassword())
            .locations("classpath:db/migration","classpath:db/postgresql");
        assertEquals(8,config.target("8").load().migrate().migrationsExecuted);
        try(var link=java.sql.DriverManager.getConnection(upgrade,db.getUsername(),db.getPassword());
            var sql=link.createStatement()) {
            sql.execute("insert into accounts(id,email,password_hash) values(gen_random_uuid(),'upgrade@example.invalid','fake')");
            sql.execute("insert into projects(id,owner_id,name,version,updated_at,local_only) select gen_random_uuid(),id,'kept',0,now(),false from accounts");
            var upgraded=config.target("latest").load();
            assertEquals(8,upgraded.migrate().migrationsExecuted);
            upgraded.validate();
            try(var rows=sql.executeQuery("select name,network_mode from projects")) {
                assertTrue(rows.next());
                assertEquals("kept",rows.getString(1));
                assertEquals("HOSTED",rows.getString(2));
            }
        }
    }

    @Test void stopBetweenEmbeddingRequests() throws Exception {
        var started=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/embed",exchange->{
            calls.incrementAndGet();
            started.countDown();
            try {release.await(15,java.util.concurrent.TimeUnit.SECONDS);}
            catch(InterruptedException ex){Thread.currentThread().interrupt();}
            byte[] body="{\"embeddings\":[[1,2,3]]}".getBytes();
            exchange.sendResponseHeaders(200,body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            select(create("OLLAMA","EMBEDDING","{\"model\":\"test\",\"baseUrl\":\"http://localhost:"+server.getAddress().getPort()+"\"}"));
            var doc=documents.upload(owner,UUID.fromString(project),"large.txt","Synthetic paragraph.\n".repeat(4000).getBytes(),null,null);
            var work=jobs.claim(Kind.DOCUMENT,doc.id()).orElseThrow();
            var future=pool.submit(()->{
                try(var guard=new com.projectpilot.services.ExecutionGuard(jobs,Kind.DOCUMENT,work)){
                    documents.index(work);
                }
                return true;
            });
            assertTrue(started.await(15,java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(jobs.claim(Kind.DOCUMENT,doc.id()).isEmpty());
            jobs.control(owner,Kind.DOCUMENT,doc.id(),false);
            release.countDown();
            var failure=assertThrows(java.util.concurrent.ExecutionException.class,()->future.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertInstanceOf(ApiException.class,failure.getCause());
            assertEquals(1,calls.get());
            assertEquals("CANCELLED",docs.get(owner,doc.id()).state());
        } finally {release.countDown();server.stop(0);}
    }

    @Test void reviewWithCitedEvidence() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/", exchange -> {
            String reply;
            if(exchange.getRequestURI().getPath().equals("/api/embed")) {
                reply="{\"embeddings\":[[1,2,3]]}";
            } else {
                String prompt=json.readTree(exchange.getRequestBody()).at("/messages/1/content").asText();
                var context=json.readTree(prompt.substring(prompt.indexOf("{\"mode\"")));
                String chunk=context.at("/documentation/0/chunkId").asText();
                String report="""
                    {"summary":"Example","observations":"Return value","inferredIntent":"Example",
                    "changes":"Initial","alternatives":"Example","findings":[{"severity":"LOW","confidence":0.8,
                    "category":"Style","symbol":"a","startLine":1,"endLine":1,"evidence":"int a",
                    "problem":"name","consequences":"unclear","explanation":"short","solution":"rename",
                    "citations":[{"chunkId":"%s","quote":"Use descriptive names"}]}]}
                    """.formatted(chunk);
                var wrapper=json.createObjectNode();
                wrapper.putObject("message").put("content",report);
                reply=wrapper.toString();
            }
            byte[] data=reply.getBytes();
            exchange.sendResponseHeaders(200,data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
        server.start();
        try {
            String config="{\"model\":\"test\",\"baseUrl\":\"http://localhost:"+server.getAddress().getPort()+"\"}";
            select(create("OLLAMA","CHAT",config));
            select(create("OLLAMA","EMBEDDING",config));
            UUID pid=UUID.fromString(project);
            var file=new MockMultipartFile("file","Guide.md","text/plain","Use descriptive names".getBytes());
            String path=PROJECTS+"/"+project+"/documents/upload";
            var upload=mvc.perform(multipart(path).file(file).header("Authorization",auth))
                .andExpect(status().isAccepted()).andReturn();
            UUID doc=UUID.fromString(json.readTree(upload.getResponse().getContentAsString()).get("id").asText());
            assertEquals(doc,documents.upload(owner,pid,"Guide.md",file.getBytes(),null,null).id());
            assertThrows(ApiException.class,()->docs.get(UUID.randomUUID(),doc));
            documents.index(jobs.claim(Kind.DOCUMENT,doc).orElseThrow());
            assertEquals(1,docs.get(owner,doc).chunkCount());
            var competing=documents.upload(owner,pid,"Second.md","Second guide".getBytes(),null,null).id();
            documents.index(jobs.claim(Kind.DOCUMENT,competing).orElseThrow());
            var probe=new com.projectpilot.dtos.request.Analysis.Work(UUID.randomUUID(),owner,pid,null);
            var high=com.projectpilot.dtos.request.Analysis.Priority.HIGH;
            var disabled=com.projectpilot.dtos.request.Analysis.Priority.DISABLED;
            assertThrows(ApiException.class,()->docs.priority(UUID.randomUUID(),competing,high));
            assertEquals("NORMAL",docs.get(owner,competing).priority());
            docs.priority(owner,competing,high);
            assertEquals(competing,documents.retrieve(probe,"guide").getFirst().documentId());
            docs.priority(owner,competing,disabled);
            assertEquals(List.of(doc),documents.retrieve(probe,"guide").stream().map(c->c.documentId()).toList());
            assertEquals(1,docs.get(owner,competing).generation());
            docs.delete(owner,competing);
            send(LINKS+"handshake",pair).andExpect(status().isOk());
            UUID initial=accept(save(1,"int a;"),"QUEUED");
            UUID manual=accept(save(2,"int a;").put("eventType","MANUAL_REVIEW_REQUESTED"),"QUEUED");
            outbox.deliver(manual);
            assertEquals(initial,reviews.get(owner,manual).snapshotId());
            assertEquals(2,reviews.get(owner,manual).requestedRevision());
            assertThrows(ApiException.class,()->reviews.get(UUID.randomUUID(),manual));
            reviews.run(jobs.claim(Kind.REVIEW,manual).orElseThrow());
            var result=reviews.get(owner,manual).result();
            var request=new com.projectpilot.dtos.request.Intelligence.Impact(reviews.get(owner,manual).fileId(),2);
            var report=impacts.request(owner,pid,request);
            assertEquals(manual.toString(),report.evidence().path("reviewId").asText());
            var match=engine.validateCitations(result.at("/findings/0"),json.valueToTree(documents.retrieve(
                new com.projectpilot.dtos.request.Analysis.Work(manual,owner,pid,null),"Guide.md")));
            assertFalse(match.get(0).has("body"));
            assertThrows(IllegalArgumentException.class,()->engine.validateCitations(result.at("/findings/0"),json.createArrayNode()));
            assertEquals(doc.toString(),result.at("/findings/0/citations/0/documentId").asText());
            assertEquals("UNVERIFIED",result.at("/findings/0/verificationStatus").asText());
            mvc.perform(put("/api/v1/reviews/"+manual+"/findings/"+result.at("/findings/0/id").asText()+"/resolution")
                .param("resolved","true").header("Authorization",auth)).andExpect(status().isNoContent());
            assertEquals("RESOLVED",reviews.get(owner,manual).result().at("/findings/0/resolution").asText());
            assertThrows(ApiException.class,()->reviews.validate(result.toString(),jobs.source(manual),List.of()));
            UUID next=accept(save(3,"int b;"),"QUEUED");
            outbox.deliver(next);
            var work=jobs.claim(Kind.REVIEW,next).orElseThrow();
            assertEquals("int a;",jobs.source(next).previousText());
            accept(save(4,"int c;"),"QUEUED");
            jobs.complete(work,"{}");
            assertEquals("SUPERSEDED",reviews.get(owner,next).state());
            assertTrue(jobs.feed(pid,owner,0).stream().anyMatch(event->event.kind().equals("REVIEW_COMPLETED")));
            docs.reindex(owner,doc);
            var pending=jobs.claim(Kind.DOCUMENT,doc).orElseThrow();
            jobs.fail(Kind.DOCUMENT,pending,"INVALID_DOCUMENT");
            var fallback=documents.retrieve(pending,"Guide.md");
            assertEquals("PREVIOUS_GENERATION",fallback.getFirst().freshness());
            assertEquals(doc,fallback.getFirst().documentId());
            docs.delete(owner,doc);
            assertTrue(documents.list(owner,pid).isEmpty());
        } finally { server.stop(0); }
    }

    @Test void rejectPrivateMetadata() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        var request=save(1,"int x;");
        request.putArray("references").addObject().put("snippet","PRIVATE KEY-----");
        send(hook,request).andExpect(status().isForbidden());
        send(hook,save(1,"int x;").put("extra","test")).andExpect(status().isBadRequest());
    }

    @Test void explicitReviewRetryAndHistory() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        UUID event=accept(save(1,"int value;"),"QUEUED");
        var file=reviews.get(owner,event).fileId();
        var input=json.createObjectNode().put("fileId",file.toString()).put("mode","DEEP_REVIEW");
        UUID id=UUID.fromString(field(post(PROJECTS+"/"+project+"/reviews").header("Authorization",auth)
            .content(input.toString()),202,"id"));
        outbox.deliver(id);
        var work=jobs.claim(Kind.REVIEW,id).orElseThrow();
        jobs.fail(Kind.REVIEW,work,"SIMULATED_FAILURE");
        mvc.perform(post("/api/v1/reviews/"+id+"/retry").header("Authorization",auth))
            .andExpect(status().isAccepted()).andExpect(jsonPath("$.state").value("PENDING"));
        mvc.perform(get(PROJECTS+"/"+project+"/reviews").header("Authorization",auth))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].reviewMode").value("DEEP_REVIEW"));
    }
}
