package com.projectpilot.services;

import com.fasterxml.jackson.databind.node.*;
import com.projectpilot.entities.AiProviderConfigEntity;
import com.projectpilot.repositories.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.springframework.stereotype.Service;

@Service
public record ContextBudget(UsageRepository usage,RiskRepository risks) {
    public ArrayNode history(UUID owner,UUID project,UUID file) {
        var items=JsonNodeFactory.instance.arrayNode();
        for(var r:risks.list(owner,project,file,null,null,null,null,0)) {
            var row=items.addObject();
            for(String key:List.of("title","category","symbol","revision","changedFile","resolvedAtRevision","verificationStatus"))
                if(r.has(key)) row.set(key,r.get(key));
            if(items.size()==5) break;
        }
        return items;
    }

    public void fit(UUID owner,AiProviderConfigEntity model,String instructions,ObjectNode input) {
        var price=usage.price(owner,model);
        int available=(price==null?131072:price.contextTokens())-model.maxTokens-instructions.getBytes(UTF_8).length-640;
        var omissions=input.putArray("omitted");
        for(String key:List.of("earlierExcerpts","historicalDependents","previousReviews","priorRisks","symbols",
                "priorCode","previous","recent","documentation","references","knowledge","projectMemory","structure")) {
            if(input.toString().getBytes(UTF_8).length<=available) break;
            if(input.remove(key)!=null) omissions.add(key);
        }
        for(String key:List.of("current","currentCode")) {
            while(input.hasNonNull(key) && input.path(key).asText().length()>256 && input.toString().getBytes(UTF_8).length>available) {
                var source=input.path(key).asText();
                input.put(key,source.substring(0,source.length()/2));
                if(!input.path("truncatedByBudget").asBoolean()) omissions.add(key+" tail");
                input.put("truncatedByBudget",true);
            }
        }
        if(!omissions.isEmpty()) input.put("partial",true);
        if(input.toString().getBytes(UTF_8).length>available)
            throw new com.projectpilot.exceptions.custom.ApiException(org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE);
    }
}
