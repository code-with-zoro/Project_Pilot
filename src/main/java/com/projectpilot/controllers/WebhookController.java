package com.projectpilot.controllers;

import com.projectpilot.dtos.events.Intake.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.services.*;
import jakarta.validation.Valid;
import java.io.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.*;

@RestController
public record WebhookController(IntegrationService integrations, IngestionService ingestion,
                                @Value("${pilot.max-bytes}") int maxBytes) {
    @PostMapping("/api/v1/integrations/handshake")
    public Status handshake(@RequestHeader(value="X-Integration-Token",required=false) String token,
                            @Valid @RequestBody Pair body) {
        return integrations.connect(token,body,false);
    }

    @PostMapping("/api/v1/integrations/heartbeat")
    public Status heartbeat(@RequestHeader(value="X-Integration-Token",required=false) String token,
                            @Valid @RequestBody Pair body) {
        return integrations.connect(token,body,true);
    }

    @PostMapping(value="${pilot.webhook-path}",consumes="application/json")
    @io.swagger.v3.oas.annotations.Operation(requestBody=@io.swagger.v3.oas.annotations.parameters.RequestBody(
        required=true, content=@io.swagger.v3.oas.annotations.media.Content(mediaType="application/json",
            schema=@io.swagger.v3.oas.annotations.media.Schema(implementation=CodeEvent.class))))
    @ResponseStatus(ACCEPTED)
    public Ack receive(@RequestHeader(value="X-Integration-Token",required=false) String token,
                       InputStream body) throws IOException {
        byte[] bytes = body.readNBytes(maxBytes+1);
        if (bytes.length > maxBytes) throw new ApiException(PAYLOAD_TOO_LARGE);
        return ingestion.receive(token,bytes);
    }
}
