package com.projectpilot.services;

import com.projectpilot.enums.Purpose;
import com.projectpilot.integration.providers.ProviderGateway;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public record AiService(ProviderService providers, ProviderGateway gateway) {
    public record Probe(boolean connected, long latencyMs, Integer dimensions) {}

    public Probe test(UUID owner, UUID id) {
        var config = providers.forTest(owner, id).operation("PROBE");
        long start = System.nanoTime();
        Integer dimensions = null;
        if (config.purpose == Purpose.CHAT) {
            gateway.client(config).prompt().user("Reply with OK").call().content();
        } else {
            dimensions = gateway.embed(config, "Connectivity test").length;
        }
        return new Probe(true, (System.nanoTime() - start) / 1_000_000, dimensions);
    }

    public String chat(UUID owner, UUID projectId, String input) {
        return gateway.client(providers.selected(owner, projectId, Purpose.CHAT))
            .prompt().messages(new org.springframework.ai.chat.messages.UserMessage(input)).call().content();
    }

    public String review(UUID owner, UUID projectId, String instructions, String context) {
        return generate(owner,projectId,"CHAT",instructions,context);
    }

    public String generate(UUID owner,UUID projectId,String operation,String instructions,String context) {
        return gateway.client(providers.selected(owner, projectId, Purpose.CHAT).operation(operation))
            .prompt().messages(new org.springframework.ai.chat.messages.SystemMessage(instructions),
                new org.springframework.ai.chat.messages.UserMessage(context)).call().content();
    }

    public float[] embed(UUID owner, UUID projectId, String input) {
        return gateway.embed(providers.selected(owner, projectId, Purpose.EMBEDDING), input);
    }
}
