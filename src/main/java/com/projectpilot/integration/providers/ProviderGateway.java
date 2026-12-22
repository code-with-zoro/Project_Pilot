package com.projectpilot.integration.providers;

import com.fasterxml.jackson.databind.*;
import com.projectpilot.config.ai.CredentialVault;
import com.projectpilot.entities.AiProviderConfigEntity;
import com.projectpilot.enums.Provider;
import com.projectpilot.exceptions.custom.ApiException;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import com.projectpilot.repositories.UsageRepository;
import com.projectpilot.enums.Purpose;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static org.springframework.http.HttpStatus.*;

@Component
public class ProviderGateway {
    private final CredentialVault vault;
    private final UsageRepository usage;

    private final class Meter implements AutoCloseable {
        private final UsageRepository.Ticket ticket;
        private final boolean embedding;
        private Long in,out,total;
        private java.math.BigDecimal cost;
        private String status="FAILED";
        Meter(AiProviderConfigEntity a,JsonNode body,int attempt,String operation) {
            embedding=a.purpose==Purpose.EMBEDDING;
            com.projectpilot.validators.EventValidator.safe(body.toString());
            ticket=usage.reserve(a,a.operation==null?operation:a.operation,attempt,
                body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length,embedding);
        }
        private Long count(JsonNode value,Long previous) {
            return value.isIntegralNumber() && value.canConvertToLong() && value.asLong()>=0?Long.valueOf(value.asLong()):previous;
        }
        void read(JsonNode node) {
            var u=node.path("usage");
            if(u.isMissingNode()) u=node.at("/message/usage");
            in=count(u.path("prompt_tokens"),count(u.path("input_tokens"),count(node.path("prompt_eval_count"),in)));
            out=count(u.path("completion_tokens"),count(u.path("output_tokens"),count(node.path("eval_count"),out)));
            total=count(u.path("total_tokens"),total);
            if(u.path("cost").isNumber() && u.path("cost").asDouble()>=0) cost=u.path("cost").decimalValue();
        }
        public void close() { usage.finish(ticket,status,in,out,total,cost,embedding); }
    }
    private final ObjectMapper json;
    private final boolean container;
    @Value("${PILOT_REDACT:}") private String literals="";
    private String redact(String text) {
        for(String value:literals.split(",")) if(!value.isBlank()) text=text.replace(value,"[REDACTED]");
        com.projectpilot.validators.EventValidator.safe(text);
        return text;
    }
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
        .followRedirects(HttpClient.Redirect.NEVER).build();

    public ProviderGateway(CredentialVault vault, ObjectMapper json,
                           @Value("${pilot.container:false}") boolean container,UsageRepository usage) {
        this.usage=usage;
        this.vault = vault;
        this.json = json;
        this.container = container;
    }

    public ChatClient client(AiProviderConfigEntity config) {
        ChatModel model = prompt -> {
            var messages = prompt.getInstructions().stream().map(message ->
                Map.of("role", message.getMessageType().getValue(), "content", message.getText())).toList();
            String text = complete(config, messages);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
        };
        return ChatClient.create(model);
    }

    private com.fasterxml.jackson.databind.node.ObjectNode chatBody(AiProviderConfigEntity a, List<Map<String,String>> messages) {
        messages=messages.stream().map(m->Map.of("role",m.get("role"),"content",redact(m.get("content")))).toList();
        var body = json.createObjectNode().put("model", a.model);
        if (a.provider == Provider.CLAUDE && "system".equals(messages.getFirst().get("role"))) {
            body.put("system", messages.getFirst().get("content"));
            messages = messages.subList(1, messages.size());
        }
        body.set("messages", json.valueToTree(messages));
        boolean ollama = a.provider == Provider.OLLAMA;
        var options = ollama ? body.putObject("options") : body;
        if (ollama) body.put("stream", false);
        if (a.temperature != null) options.put("temperature", a.temperature);
        options.put(switch (a.provider) {
            case OLLAMA -> "num_predict";
            case OPENAI -> "max_completion_tokens";
            default -> "max_tokens";
        }, a.maxTokens);
        return body;
    }

    private String chatPath(AiProviderConfigEntity a) {
        return switch (a.provider) {
            case OLLAMA -> "/api/chat";
            case CLAUDE -> "/messages";
            default -> "/chat/completions";
        };
    }

    private String complete(AiProviderConfigEntity a, List<Map<String,String>> messages) {
        var body = chatBody(a,messages);
        if (a.provider == Provider.GEMINI && a.operation != null &&
                java.util.Set.of("QUICK_REVIEW","DEEP_REVIEW","SECURITY_REVIEW","PERFORMANCE_REVIEW",
                    "ARCHITECTURE_REVIEW","IMPACT_ANALYSIS","CODE_EXPLANATION").contains(a.operation)) {
            body.putObject("response_format").put("type","json_object");
        }
        var result = send(a, chatPath(a), body);
        JsonNode content = result.at(switch (a.provider) {
            case OLLAMA -> "/message/content";
            case CLAUDE -> "/content/0/text";
            default -> "/choices/0/message/content";
        });
        if (!content.isTextual() || content.asText().isBlank()) throw new ApiException(BAD_GATEWAY);
        String screened=redact(content.asText());
        com.projectpilot.validators.EventValidator.safe(screened);
        return screened;
    }

    public float[] embed(AiProviderConfigEntity a, String text) {
        var body = json.createObjectNode().put("model", a.model).put("input", redact(text));
        boolean ollama = a.provider == Provider.OLLAMA;
        var response = send(a, ollama ? "/api/embed" : "/embeddings", body);
        var vector = response.at(ollama ? "/embeddings/0" : "/data/0/embedding");
        if (!vector.isArray() || vector.isEmpty()) throw new ApiException(BAD_GATEWAY);
        float[] values = new float[vector.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = vector.get(i).floatValue();
            if (!vector.get(i).isNumber() || !Float.isFinite(values[i])) throw new ApiException(BAD_GATEWAY);
        }
        return values;
    }

    private HttpRequest request(AiProviderConfigEntity a, String path, JsonNode body) {
        String base = a.baseUrl;
        if (a.provider.local()) {
            String host = container ? "host.docker.internal" : "127.0.0.1";
            base = base.replaceFirst("://[^:]+:", "://" + host + ":");
        }
        var request = HttpRequest.newBuilder(URI.create(base + path))
            .timeout(Duration.ofSeconds(a.timeoutSeconds)).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (a.encryptedKey != null) {
            String key = vault.decrypt(a.encryptedKey, a.projectId + "|" + a.provider + "|" + a.baseUrl);
            if (a.provider == Provider.CLAUDE) {
                request.header("x-api-key", key).header("anthropic-version", "2023-06-01");
            } else request.header("Authorization", "Bearer " + key);
        }
        return request.build();
    }

    public String stream(AiProviderConfigEntity a,String system,String context,java.util.function.Consumer<String> output) {
        var body=chatBody(a,List.of(Map.of("role","system","content",system),Map.of("role","user","content",context)));
        body.put("stream",true);
        try(var meter=new Meter(a,body,1,"CHAT_STREAM")) {
            com.projectpilot.services.ExecutionGuard.check();
            var response=http.send(request(a,chatPath(a),body),HttpResponse.BodyHandlers.ofInputStream());
            try(var input=response.body()) {
                if(response.statusCode()!=200)
                    throw new ApiException(response.statusCode()==429 ? TOO_MANY_REQUESTS : BAD_GATEWAY);
                Thread timer=Thread.startVirtualThread(()->{
                    try {
                        Thread.sleep(Duration.ofSeconds(a.timeoutSeconds));
                        input.close();
                    } catch(IOException | InterruptedException ignored) { }
                });
                try {
                    var answer=readStream(a.provider,new java.io.BufferedInputStream(input),output,meter);
                    meter.status="SUCCESS";
                    return answer;
                } finally { timer.interrupt(); }
            }
        } catch(HttpTimeoutException ex) {
            throw new ApiException(GATEWAY_TIMEOUT);
        } catch(IOException ex) {
            throw new ApiException(BAD_GATEWAY);
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(SERVICE_UNAVAILABLE);
        }
    }

    private String readStream(Provider provider,java.io.InputStream input,java.util.function.Consumer<String> output,Meter meter)
            throws IOException {
        var answer=new StringBuilder();
        var frames=new java.util.ArrayList<String>();
        var line=new java.io.ByteArrayOutputStream();
        boolean done=false;
        for(int remaining=2*1024*1024;remaining>0;remaining--) {
            int b=input.read();
            if(b!=-1 && b!='\n') { line.write(b); continue; }
            String data=line.toString(java.nio.charset.StandardCharsets.UTF_8).strip();
            line.reset();
            if(b==-1 && data.isEmpty()) break;
            if(provider!=Provider.OLLAMA && !data.startsWith("data:")) continue;
            if(data.startsWith("data:")) data=data.substring(5).strip();
            if(data.isBlank()) continue;
            if(data.equals("[DONE]")) { done=true; break; }
            JsonNode node=json.readTree(data);
            meter.read(node);
            if(node.hasNonNull("error")) throw new ApiException(BAD_GATEWAY);
            String delta=node.at(switch(provider) {
                case OLLAMA -> "/message/content";
                case CLAUDE -> "/delta/text";
                default -> "/choices/0/delta/content";
            }).asText("");
            if(!delta.isEmpty()) {
                if(answer.length()+delta.length()>64000) throw new ApiException(BAD_GATEWAY);
                answer.append(delta);
                if(!delta.isEmpty()) frames.add(delta);
                // Keep fragments private until the complete reply passes screening.
            }
            if(node.path("done").asBoolean() || "message_stop".equals(node.path("type").asText())) {
                done=true;
                break;
            }
        }
        if(!done || answer.toString().isBlank()) throw new ApiException(BAD_GATEWAY);
        String clean=redact(answer.toString());
        com.projectpilot.validators.EventValidator.safe(clean);
        if(clean.equals(answer.toString())) frames.forEach(output);
        else output.accept(clean);
        return clean;
    }

    private JsonNode send(AiProviderConfigEntity a, String path, JsonNode body) {
        try {
            var call = request(a,path,body);
            for (int attempt = 0; attempt < 2; attempt++) {
                int status;
                try(var meter=new Meter(a,body,attempt+1,a.purpose==Purpose.EMBEDDING?"EMBEDDING":"CHAT")) {
                    com.projectpilot.services.ExecutionGuard.check();
                    var response=http.send(call,info->new LimitedBody());
                    status=response.statusCode();
                    meter.status="HTTP_"+status;
                    if(status==200) {
                        var result=json.readTree(response.body());
                        meter.read(result);
                        meter.status="SUCCESS";
                        return result;
                    }
                }
                if (attempt == 0 && (status == 502 || status == 503 || status == 504)) {
                    Thread.sleep(250);
                    continue;
                }
                throw new ApiException(switch (status) {
                    case 400, 401, 403, 404 -> UNPROCESSABLE_ENTITY;
                    case 429 -> TOO_MANY_REQUESTS;
                    case 504 -> GATEWAY_TIMEOUT;
                    default -> BAD_GATEWAY;
                });
            }
        } catch (HttpTimeoutException ex) {
            throw new ApiException(GATEWAY_TIMEOUT);
        } catch (IOException ex) {
            throw new ApiException(BAD_GATEWAY);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(SERVICE_UNAVAILABLE);
        }
        throw new ApiException(BAD_GATEWAY);
    }
}
