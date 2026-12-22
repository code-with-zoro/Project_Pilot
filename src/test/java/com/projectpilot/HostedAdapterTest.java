package com.projectpilot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpilot.config.ai.CredentialVault;
import com.projectpilot.entities.AiProviderConfigEntity;
import com.projectpilot.enums.Provider;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.integration.providers.ProviderGateway;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

class HostedAdapterTest {
    private final CredentialVault vault = new CredentialVault("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
    private final ObjectMapper json = new ObjectMapper();
    private final ProviderGateway gateway = new ProviderGateway(vault, json, false,
        org.mockito.Mockito.mock(com.projectpilot.repositories.UsageRepository.class));
    private HttpServer server;
    private AiProviderConfigEntity config;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        config = new AiProviderConfigEntity();
        config.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        config.projectId = UUID.randomUUID();
        config.model = "demo";
        config.maxTokens = 50;
        config.timeoutSeconds = 5;
    }

    @Test void fragmentedCredentialNeverReachesConsumer() {
        config.provider=Provider.OPENAI;
        server.createContext("/",exchange->{
            exchange.getRequestBody().readAllBytes();
            String text="data: {\"choices\":[{\"delta\":{\"content\":\"DB_PASS\"}}]}\n\n"
                +"data: {\"choices\":[{\"delta\":{\"content\":\"WORD=synthetic\"}}]}\n\ndata: [DONE]\n\n";
            exchange.sendResponseHeaders(200,text.length());
            exchange.getResponseBody().write(text.getBytes());
            exchange.close();
        });
        var output=new StringBuilder();
        assertThrows(ApiException.class,()->gateway.stream(config,"system","question",output::append));
        assertTrue(output.isEmpty());
    }

    @AfterEach void stop() { server.stop(0); }

    @ParameterizedTest
    @EnumSource(Provider.class)
    void streamingFramesAndInterruptedReply(Provider provider) {
        config.provider=provider;
        var calls=new AtomicInteger();
        server.createContext("/",exchange->{
            var request=json.readTree(exchange.getRequestBody());
            boolean complete=calls.incrementAndGet()==1 && request.path("stream").asBoolean();
            String text=switch(provider) {
                case OLLAMA -> "{\"message\":{\"content\":\"ok\"},\"done\":"+complete+"}\n";
                case CLAUDE -> "event: content_block_delta\ndata: {\"delta\":{\"text\":\"ok\"}}\n\n"
                    +(complete?"data: {\"type\":\"message_stop\"}\n\n":"");
                default -> "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}]}\n\n"
                    +(complete?"data: [DONE]\n\n":"");
            };
            exchange.sendResponseHeaders(200,text.length());
            exchange.getResponseBody().write(text.getBytes());
            exchange.close();
        });
        server.start();
        var output=new StringBuilder();
        assertEquals("ok",gateway.stream(config,"system","question",output::append));
        assertEquals("ok",output.toString());
        assertThrows(ApiException.class,()->gateway.stream(config,"system","question",output::append));
    }

    @ParameterizedTest
    @EnumSource(value=Provider.class,names={"OPENAI","GEMINI","CLAUDE","GROQ"})
    void hostedFormats(Provider provider) {
        config.provider = provider;
        config.encryptedKey = vault.encrypt("demo",config.projectId+"|"+provider+"|"+config.baseUrl);
        boolean claude = provider == Provider.CLAUDE;
        var header = new AtomicReference<String>();
        var limit = new AtomicInteger();
        server.createContext(claude ? "/messages" : "/chat/completions", exchange -> {
            header.set(exchange.getRequestHeaders().getFirst(claude ? "x-api-key" : "Authorization"));
            var request = json.readTree(exchange.getRequestBody());
            limit.set(request.path(provider == Provider.OPENAI ? "max_completion_tokens" : "max_tokens").asInt());
            String body = claude ? "{\"content\":[{\"text\":\"OK\"}]}" :
                "{\"choices\":[{\"message\":{\"content\":\"OK\"}}]}";
            exchange.sendResponseHeaders(200,body.length());
            exchange.getResponseBody().write(body.getBytes());
            exchange.close();
        });
        server.createContext("/embeddings", exchange -> {
            String response = "{\"data\":[{\"embedding\":[1,2]}]}";
            exchange.sendResponseHeaders(200,response.length());
            exchange.getResponseBody().write(response.getBytes());
            exchange.close();
        });
        server.start();
        assertEquals("OK",gateway.client(config).prompt().user("test").call().content());
        assertEquals(claude ? "demo" : "Bearer demo",header.get());
        assertEquals(50,limit.get());
        if (provider.embeddings) assertArrayEquals(new float[]{1,2},gateway.embed(config,"test"));
    }

    @Test void rejectsRedirectsAndDoesNotRetryUnauthorized() {
        config.provider = Provider.LOCAL_OPENAI;
        var count = new AtomicInteger();
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Location",config.baseUrl+"/other");
            exchange.sendResponseHeaders(count.incrementAndGet()==1 ? 302 : 401,-1);
            exchange.close();
        });
        server.start();
        assertEquals(502, assertThrows(ApiException.class, () -> gateway.embed(config,"test")).status.value());
        assertEquals(422, assertThrows(ApiException.class, () -> gateway.embed(config,"test")).status.value());
        assertEquals(2,count.get());
    }
}
