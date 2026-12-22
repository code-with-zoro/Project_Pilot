package com.projectpilot.validators;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projectpilot.exceptions.custom.ApiException;
import java.util.*;
import java.util.regex.Pattern;
import static org.springframework.http.HttpStatus.FORBIDDEN;

/** Shared minimum. Project rules can only narrow the permitted set. */
public final class Guardrails {
    private Guardrails() {}
    public enum Decision { ALLOW, ALLOW_SANITIZED, METADATA_ONLY, SKIP, BLOCK, REQUIRE_APPROVAL }
    private record Policy(String version,List<String> block,List<String> skip,List<String> metadata,List<String> sensitive) {}
    private static Policy load() {
        try(var stream=Guardrails.class.getResourceAsStream("/guardrails.json")) {
            return new ObjectMapper().readValue(stream,Policy.class);
        } catch(Exception ex) { throw new ExceptionInInitializerError(ex); }
    }
    private static final Policy POLICY=load();
    public static final String VERSION=POLICY.version();
    private static Pattern compile(List<String> rules) {
        return Pattern.compile(String.join("|",rules),Pattern.CASE_INSENSITIVE);
    }
    private static final Pattern BLOCK=compile(POLICY.block()), SKIP=compile(POLICY.skip()),
        META=compile(POLICY.metadata()), SECRET=compile(POLICY.sensitive());
    public static boolean sensitive(String text) { return SECRET.matcher(text).find(); }
    public static Decision classify(String path) {
        if(path.isEmpty() || path.length()>1024 || path.contains(":") || path.contains("\\")
            || path.chars().anyMatch(Character::isISOControl) || sensitive(path)) return Decision.BLOCK;
        Decision result=Decision.ALLOW;
        for(String part:path.split("/",-1)) {
            if(part.isBlank() || !part.equals(part.strip()) || part.endsWith(".") || BLOCK.matcher(part).matches())
                return Decision.BLOCK;
            if(SKIP.matcher(part).matches()) result=Decision.SKIP;
            else if(result==Decision.ALLOW && META.matcher(part).matches()) result=Decision.METADATA_ONLY;
        }
        return result;
    }
    public static void document(String name) {
        // PDF is a permitted document format only through the bounded document parser.
        String path=name.replaceFirst("(?i)\\.pdf$",".txt");
        if(classify(path)!=Decision.ALLOW) throw new ApiException(FORBIDDEN);
    }
}
