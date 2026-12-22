package com.projectpilot.validators;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.projectpilot.exceptions.custom.ApiException;
import java.io.IOException;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static org.springframework.http.HttpStatus.*;

@Component
public class EventValidator {
    private static final Set<String> FIELDS = Set.of("eventId","eventType","projectId","workspaceId",
        "timestamp","filePath","previousFilePath","fileVersion","language","content","contentHash",
        "previousContentHash","diff","changedSymbols","references","relatedFiles","referenceCoverage","inventoryMode");
    private static final Set<String> DETAILS = Set.of("symbol","symbolId","name","kind","type","filePath",
        "startLine","endLine","referenceType","snippet","signature","language","caller","changeType");
    private static final java.util.regex.Pattern SENSITIVE = java.util.regex.Pattern.compile(
        "(?i)PRIVATE KEY-----|\\b(?:sk-[a-z0-9_-]{20,}|AKIA[A-Z0-9]{16}|ghp_[a-z0-9]{25,})|"
        + "(?:password|api[_-]?key|access[_-]?token|secret)[\"']?\\s*[:=]\\s*[\"'][^\"'\\r\\n]{6,}");

    public static void safe(String value) {
        if (Guardrails.sensitive(value) || SENSITIVE.matcher(value).find()) throw new ApiException(FORBIDDEN);
    }

    private void fields(JsonNode node, Set<String> allowed) {
        node.fields().forEachRemaining(entry -> {
            String key = entry.getKey();
            JsonNode value = entry.getValue();
            if (!allowed.contains(key)) throw new ApiException(BAD_REQUEST);
            if (value.isArray() && Set.of("references","relatedFiles","changedSymbols").contains(key)) return;
            if (value.isNull()) return;
            if (value.isIntegralNumber() && Set.of("fileVersion","startLine","endLine").contains(key)) return;
            if (!value.isTextual()) throw new ApiException(BAD_REQUEST);
            safe(value.asText());
            if (key.endsWith("FilePath") || key.equals("filePath")) path(value.asText());
        });
    }
    private final ObjectMapper json;
    private final List<String> exclusions;

    public EventValidator(ObjectMapper json, @Value("${pilot.exclusions:}") String exclusions) {
        this.json = json;
        this.exclusions = Arrays.stream(exclusions.toLowerCase(Locale.ROOT).split(","))
            .map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    public ObjectNode parse(byte[] bytes) {
        try {
            JsonNode node = json.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(bytes);
            if (!(node instanceof ObjectNode obj)) throw new ApiException(BAD_REQUEST);
            fields(obj,FIELDS);
            Instant.parse(required(obj,"timestamp",64));
            for (String key : List.of("references","relatedFiles","changedSymbols")) {
                if (!obj.has(key)) continue;
                if (!obj.get(key).isArray()) throw new ApiException(BAD_REQUEST);
                for (var item : obj.get(key)) {
                    if (item.isObject()) fields(item,DETAILS);
                    else if (item.isTextual()) {
                        safe(item.asText());
                        if (key.equals("relatedFiles")) path(item.asText());
                    } else throw new ApiException(BAD_REQUEST);
                }
            }
            return obj;
        } catch (IOException | DateTimeException ex) {
            throw new ApiException(BAD_REQUEST);
        }
    }

    public String required(JsonNode node, String key, int max) {
        String value = node.path(key).textValue();
        if (value == null || value.isBlank() || value.length() > max || value.indexOf(0) >= 0)
            throw new ApiException(BAD_REQUEST);
        return value;
    }

    public String path(String name) {
        String path = name.toLowerCase(Locale.ROOT);
        if (path.isEmpty() || path.contains(":") || path.contains("\\") ||
            path.chars().anyMatch(Character::isISOControl)) throw new ApiException(BAD_REQUEST);
        for (var part : path.split("/",-1)) {
            if (part.isBlank() || part.equals(".") || part.equals("..") || !part.equals(part.strip()))
                throw new ApiException(BAD_REQUEST);
            if (part.matches("\\.env.*|\\.git|node_modules|target|dist|build|vendor|generated|\\.venv|id_rsa.*|id_ed25519.*|.*(credential|secret).*|.*\\.(pem|key|p12|pfx|jks|class|jar|exe|dll|bin|png|jpg|zip|pdf)"))
                throw new ApiException(FORBIDDEN);
        }
        if (Guardrails.classify(name)!=Guardrails.Decision.ALLOW) throw new ApiException(FORBIDDEN);
        if (exclusions.stream().anyMatch(path::contains)) throw new ApiException(FORBIDDEN);
        return name;
    }
}
