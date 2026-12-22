package com.projectpilot.services;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.projectpilot.dtos.events.Intake.*;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.IntakeRepository;
import com.projectpilot.validators.EventValidator;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.projectpilot.dtos.events.Intake.Type.*;
import static com.projectpilot.services.IntegrationService.digest;
import static org.springframework.http.HttpStatus.*;

@Service
public class IngestionService {
    private final IntegrationService integrations;
    private final IntakeRepository repo;
    private final EventValidator validator;
    private final com.projectpilot.services.impact.DependencyService dependencies;

    public IngestionService(IntegrationService integrations, IntakeRepository repo, EventValidator validator,
                            com.projectpilot.services.impact.DependencyService dependencies) {
        this.dependencies = dependencies;
        this.integrations = integrations;
        this.repo = repo;
        this.validator = validator;
    }

    @Transactional
    public Ack receive(String token, byte[] payload) {
        Link link = integrations.authenticate(token);
        ObjectNode input = validator.parse(payload);
        String key = validator.required(input,"eventId",128);
        Type type;
        try {
            type = Type.valueOf(validator.required(input,"eventType",40));
        } catch (IllegalArgumentException ex) {
            throw new ApiException(BAD_REQUEST);
        }
        integrations.check(link,validator.required(input,"projectId",36),
            validator.required(input,"workspaceId",128),type != WORKSPACE_CONNECTED);
        if (type != WORKSPACE_CONNECTED && type != HEARTBEAT &&
                link.heartbeat().isBefore(java.time.OffsetDateTime.now().minusSeconds(90)))
            throw new ApiException(CONFLICT);
        var previous = repo.previous(link.id(),key);
        String fingerprint = digest(canonical(input).toString());
        if (previous.isPresent()) {
            var existing = previous.get();
            if (!existing.fingerprint().equals(fingerprint) && !existing.fingerprint().equals(digest(input.toString())))
                throw new ApiException(CONFLICT);
            return new Ack(key,existing.id(),"DUPLICATE");
        }
        repo.quota(link.projectId(),payload.length);
        if (type == HEARTBEAT || type == WORKSPACE_CONNECTED ||
                (type == WORKSPACE_SYNC && !input.has("filePath"))) {
            if (input.has("content") || input.has("files")) throw new ApiException(BAD_REQUEST);
            if (type != WORKSPACE_SYNC) repo.heartbeat(link.id());
            var ack = new Ack(key,UUID.randomUUID(),"RECORDED");
            repo.record(link.id(),ack,type,fingerprint,input.toString(),null);
            return ack;
        }
        return file(link,input,key,type,fingerprint);
    }

    private com.fasterxml.jackson.databind.JsonNode canonical(com.fasterxml.jackson.databind.JsonNode node) {
        if(node.isObject()) {
            var sorted=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            var keys=new TreeSet<String>();
            node.fieldNames().forEachRemaining(keys::add);
            keys.forEach(k->sorted.set(k,canonical(node.get(k))));
            return sorted;
        }
        if(node.isArray()) {
            var values=com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
            node.forEach(v->values.add(canonical(v)));
            return values;
        }
        return node;
    }

    private Ack file(Link link, ObjectNode input, String key, Type type, String fingerprint) {
        String path = validator.path(validator.required(input,"filePath",1024));
        String old = type == FILE_RENAMED ?
            validator.path(validator.required(input,"previousFilePath",1024)) : path;
        var current = repo.file(link.id(),old).orElse(null);
        if(type==FILE_RENAMED && (current==null || current.deleted() || old.equals(path))) throw new ApiException(CONFLICT);
        var version = input.path("fileVersion");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 1)
            throw new ApiException(BAD_REQUEST);
        long revision = version.longValue();
        if(revision<=repo.fence(link.id(),path)) {
            var stale=new Ack(key,UUID.randomUUID(),"STALE");
            repo.record(link.id(),stale,type,fingerprint,input.toString(),null);
            return stale;
        }
        if(type==FILE_RENAMED && !repo.releaseMarker(link.id(),path,revision)) throw new ApiException(CONFLICT);
        boolean deleted = type == FILE_DELETED;
        String content = input.path("content").textValue();
        input.remove("content");
        if (!deleted && (content == null || content.indexOf(0) >= 0 || content.contains("PRIVATE KEY-----")))
            throw new ApiException(BAD_REQUEST);
        String hash = deleted ? null : digest(content);
        if (!deleted && input.has("contentHash") && !hash.equalsIgnoreCase(input.path("contentHash").asText()))
            throw new ApiException(BAD_REQUEST);
        var file = new FileRow(current == null ? UUID.randomUUID() : current.id(),
            link.id(),path,revision,hash,deleted);
        boolean same = current != null && Objects.equals(current.digest(),hash) && old.equals(path);
        String outcome;
        if (current != null && revision < current.revision()) {
            outcome = "STALE";
        } else if (current != null && revision == current.revision() && !same) {
            throw new ApiException(CONFLICT);
        } else if (same && type != MANUAL_REVIEW_REQUESTED) {
            outcome = "UNCHANGED";
            repo.save(file,false);
        } else {
            if (current != null && input.hasNonNull("previousContentHash") && !same &&
                    !input.get("previousContentHash").asText().equalsIgnoreCase(current.digest()))
                throw new ApiException(CONFLICT);
            outcome = deleted ? "DELETED" : "QUEUED";
            repo.save(file,current == null);
            // Retain a version fence so delayed saves cannot resurrect the old name.
            if (type == FILE_RENAMED)
                repo.fence(link.id(),old,revision);
        }
        var ack = new Ack(key,UUID.randomUUID(),outcome);
        repo.record(link.id(),ack,type,fingerprint,input.toString(),file.id());
        if (!outcome.equals("STALE")) dependencies.index(link.projectId(),file,current,ack.receipt(),input,same);
        if (outcome.equals("QUEUED") || outcome.equals("DELETED")) {
            if (same) repo.enqueue(ack.receipt(),file);
            else repo.snapshot(ack.receipt(),file,deleted ? null : content);
        }
        return ack;
    }
}
