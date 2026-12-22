package com.projectpilot;

import com.projectpilot.repositories.ProviderRepository;
import com.projectpilot.services.AiService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProviderTest extends FoundationTest {
    static final String API = "/api/v1/providers";
    @Autowired ProviderRepository repository;
    @Autowired AiService ai;
    @Autowired JwtDecoder decoder;
    String auth, project;
    UUID owner;

    @BeforeEach void setupProvider() throws Exception {
        auth = register(UUID.randomUUID().toString());
        project = field(post(PROJECTS).header("Authorization", auth).content(NAME), 201, "id");
        owner = UUID.fromString(decoder.decode(auth.substring(7)).getSubject());
    }

    String create(String provider, String purpose, String settings) throws Exception {
        var input = json.createObjectNode().put("projectId",project).put("provider",provider).put("purpose",purpose);
        input.set("settings",json.readTree(settings));
        var result = mvc.perform(post(API).header("Authorization",auth).contentType("application/json")
            .content(input.toString())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        assertFalse(result.contains("secret-demo"));
        return json.readTree(result).get("id").asText();
    }

    void select(String id) throws Exception {
        mvc.perform(put(PROJECTS+"/"+project+"/provider").header("Authorization",auth)
            .contentType("application/json").content("{\"providerId\":\""+id+"\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.selected").value(true));
    }

    @Test void privacy() throws Exception {
        String cloud = create("OPENAI","CHAT","{\"apiKey\":\"secret-demo\",\"model\":\"demo\"}");
        String embedding = create("GEMINI","EMBEDDING","{\"apiKey\":\"secret-demo\",\"model\":\"demo\"}");
        var saved = repository.findById(UUID.fromString(cloud)).orElseThrow();
        assertFalse(saved.encryptedKey.contains("secret-demo"));
        for (var id : java.util.List.of(cloud,embedding)) {
            mvc.perform(post(API+"/"+id+"/test").header("Authorization",auth)).andExpect(status().isForbidden());
        }
        mvc.perform(delete(API+"/"+cloud).header("Authorization",register(UUID.randomUUID().toString())))
            .andExpect(status().isNotFound());
        mvc.perform(put(PROJECTS+"/"+project+"/ai-policy").header("Authorization",auth)
            .contentType("application/json").content("{\"localOnly\":false}")).andExpect(status().isOk());
        select(cloud);
        select(embedding);
        mvc.perform(put(PROJECTS+"/"+project+"/ai-policy").header("Authorization",auth)
            .contentType("application/json").content("{\"localOnly\":true}")).andExpect(status().isOk());
        assertTrue(repository.findByProjectId(UUID.fromString(project)).stream().noneMatch(a -> a.selected));
    }

    @Test void switchModelsAndRetry() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var attempts = new AtomicInteger();
        var header = new AtomicReference<String>();
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            var input = json.readTree(exchange.getRequestBody());
            header.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String output = switch(path) {
                case "/api/embed" -> "{\"embeddings\":[[1,2]]}";
                case "/api/chat" -> "{\"message\":{\"content\":\"ollama\"}}";
                case "/v1/chat/completions" -> "{\"choices\":[{\"message\":{\"content\":\""+input.get("model").asText()+"\"}}]}";
                default -> "{}";
            };
            byte[] bytes = output.getBytes();
            exchange.sendResponseHeaders(attempts.incrementAndGet()==1 ? 503 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://localhost:"+server.getAddress().getPort();
            String local = "{\"model\":\"demo\",\"baseUrl\":\""+base+"\"}";
            String ollama = create("OLLAMA","CHAT",local);
            String embed = create("OLLAMA","EMBEDDING",local);
            String custom = create("LOCAL_OPENAI","CHAT",
                "{\"model\":\"first\",\"baseUrl\":\""+base+"/v1\",\"apiKey\":\"secret-demo\"}");
            select(ollama);
            select(embed);
            UUID pid = UUID.fromString(project);
            assertEquals("ollama", ai.chat(owner,pid,"hello"));
            assertEquals(2, attempts.get());
            select(custom);
            assertEquals("first", ai.chat(owner,pid,"hello"));
            assertEquals("Bearer secret-demo", header.get());
            mvc.perform(patch(API+"/"+custom).header("Authorization",auth).contentType("application/json")
                .content("{\"model\":\"second\"}")).andExpect(status().isOk());
            assertEquals("second", ai.chat(owner,pid,"hello"));
            assertArrayEquals(new float[]{1,2},ai.embed(owner,pid,"hello"));
            mvc.perform(post(API+"/"+embed+"/test").header("Authorization",auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dimensions").value(2));
            mvc.perform(patch(API+"/"+ollama).header("Authorization",auth).contentType("application/json")
                .content("{\"baseUrl\":\"http://example.org:1234\"}")).andExpect(status().isBadRequest());
        } finally {
            server.stop(0);
        }
    }
}
