package com.projectpilot;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.projectpilot.repositories.OutboxRepository;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IntakeTest extends ProviderTest {
    @Autowired OutboxRepository outbox;
    @Autowired JdbcClient db;
    String token, hook, integration;
    ObjectNode pair;
    static final String LINKS = "/api/v1/integrations/";
    static final String TOKEN = "X-Integration-Token";

    @BeforeEach void createLink() throws Exception {
        var result = mvc.perform(post(PROJECTS+"/"+project+"/integrations").header("Authorization",auth)
            .contentType("application/json").content("{\"workspaceId\":\"workspace\"}"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.connection.connectionStatus").value("DISCONNECTED"));
        var issued = json.readTree(result.andReturn().getResponse().getContentAsString());
        token = issued.get("token").asText();
        hook = URI.create(issued.at("/connection/webhookUrl").asText()).getPath();
        integration = issued.at("/connection/integrationId").asText();
        pair = json.createObjectNode().put("workspaceId","workspace").put("projectId",project);
    }

    ResultActions send(String path, ObjectNode input) throws Exception {
        return mvc.perform(post(path).header(TOKEN,token).contentType("application/json").content(input.toString()));
    }

    ObjectNode save(int version, String content) {
        return pair.deepCopy().put("eventId",UUID.randomUUID().toString()).put("eventType","FILE_SAVED")
            .put("filePath","src/Hello.java").put("fileVersion",version)
            .put("timestamp",Instant.now().toString()).put("content",content);
    }

    UUID accept(ObjectNode event, String outcome) throws Exception {
        var result = send(hook,event).andExpect(status().isAccepted()).andExpect(jsonPath("$.outcome").value(outcome));
        return UUID.fromString(json.readTree(result.andReturn().getResponse().getContentAsString()).get("receipt").asText());
    }

    @Test void pairingAndRevocation() throws Exception {
        send(hook,save(1,"x")).andExpect(status().isConflict());
        send(LINKS+"handshake",pair.deepCopy().put("workspaceId","unknown")).andExpect(status().isForbidden());
        send(LINKS+"handshake",pair).andExpect(status().isOk()).andExpect(jsonPath("$.connectionStatus").value("ACTIVE"));
        send(LINKS+"heartbeat",pair).andExpect(status().isOk());
        send(hook,save(1,"x").put("filePath",".env")).andExpect(status().isForbidden());
        send(hook,save(1,"x".repeat(5000))).andExpect(status().isPayloadTooLarge());
        String next = field(post(LINKS+integration+"/rotate-token").header("Authorization",auth),200,"token");
        send(LINKS+"heartbeat",pair).andExpect(status().isUnauthorized());
        token = next;
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        mvc.perform(delete(LINKS+integration).header("Authorization",auth)).andExpect(status().isNoContent());
        send(hook,save(1,"x")).andExpect(status().isUnauthorized());
    }

    @Test void reissueRevokedWorkspaceWithoutReplacingActiveToken() throws Exception {
        String path=PROJECTS+"/"+project+"/integrations";
        String body="{\"workspaceId\":\"workspace\"}";
        mvc.perform(post(path).header("Authorization",auth).contentType("application/json").content(body))
            .andExpect(status().isConflict());
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        mvc.perform(delete(LINKS+integration).header("Authorization",auth)).andExpect(status().isNoContent());
        var response=mvc.perform(post(path).header("Authorization",auth).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.connection.integrationId").value(integration))
            .andExpect(jsonPath("$.connection.revoked").value(false)).andReturn().getResponse();
        send(LINKS+"handshake",pair).andExpect(status().isUnauthorized());
        token=json.readTree(response.getContentAsString()).get("token").asText();
        send(LINKS+"handshake",pair).andExpect(status().isOk());
    }

    @Test void syncAndManualReviewAfterExpiry() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        db.sql("update integrations set heartbeat=? where id=?")
            .params(java.time.OffsetDateTime.now().minusMinutes(3),UUID.fromString(integration)).update();
        send(hook,save(1,"x")).andExpect(status().isConflict());
        send(LINKS+"heartbeat",pair).andExpect(status().isOk());
        accept(save(1,"x").put("eventType","WORKSPACE_SYNC"),"QUEUED");
        accept(save(1,"x").put("eventType","MANUAL_REVIEW_REQUESTED"),"QUEUED");
        send(hook,save(2,"x").put("contentHash","invalid")).andExpect(status().isBadRequest());
    }

    @Test void snapshotsAndRecovery() throws Exception {
        send(LINKS+"handshake",pair).andExpect(status().isOk());
        ObjectNode first = save(1,"one");
        var original = accept(first,"QUEUED");
        assertEquals(original,accept(first,"DUPLICATE"));
        send(hook,first.put("content","other")).andExpect(status().isConflict());
        accept(save(2,"one"),"UNCHANGED");
        var latest = accept(save(4,"four"),"QUEUED");
        accept(save(3,"three"),"STALE");
        // Expire the lease using the application clock, independent of container clock skew.
        var expired = java.time.OffsetDateTime.now().minusMinutes(1);
        db.sql("update intake_outbox set due=? where event_id=?").params(expired,latest).update();
        assertTrue(outbox.claim().contains(latest));
        assertFalse(outbox.claim().contains(latest));
        db.sql("update intake_outbox set due=? where event_id=?").params(expired,latest).update();
        assertTrue(outbox.claim().contains(latest));
        outbox.deliver(original);
        outbox.deliver(latest);
        outbox.deliver(latest);
        mvc.perform(get("/api/v1/code-events/"+latest).header("Authorization",auth))
            .andExpect(jsonPath("$.review").value("PENDING"));
        mvc.perform(get("/api/v1/code-events/"+original).header("Authorization",auth))
            .andExpect(jsonPath("$.dispatch").value("SUPERSEDED"));
        var result = mvc.perform(get(PROJECTS+"/"+project+"/files").header("Authorization",auth))
            .andExpect(status().isOk()).andReturn();
        String id = json.readTree(result.getResponse().getContentAsString()).at("/0/id").asText();
        String url = "/api/v1/files/"+id;
        mvc.perform(get(url+"/history").header("Authorization",auth)).andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].sourceText").doesNotExist());
        mvc.perform(get(url+"/history/4").header("Authorization",auth)).andExpect(jsonPath("$.sourceText").value("four"));
        mvc.perform(get(url).header("Authorization",register(UUID.randomUUID().toString())))
            .andExpect(status().isNotFound());
        accept(save(5,"four").put("eventType","FILE_RENAMED")
            .put("previousFilePath","src/Hello.java").put("filePath","New.java"),"QUEUED");
        accept(save(6,"").put("eventType","FILE_DELETED").put("filePath","New.java"),"DELETED");
        mvc.perform(get(url).header("Authorization",auth)).andExpect(jsonPath("$.sourceText").doesNotExist());
    }
}
