package com.projectpilot.config;

import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.*;
import java.util.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.*;

@Configuration
public class ApiContract {
    @Bean OpenApiCustomizer contract() {
        return api->{
            api.getComponents().addSecuritySchemes("integration",new SecurityScheme()
                .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-Integration-Token"));
            api.getPaths().forEach((path,item)->item.readOperations().forEach(op->{
                String id=op.getOperationId().replaceFirst("_\\d+$","");
                if(Set.of("receive","handshake","heartbeat").contains(id)) {
                    op.setSecurity(List.of(new SecurityRequirement().addList("integration")));
                    if(op.getParameters()!=null) op.getParameters().removeIf(p->"X-Integration-Token".equalsIgnoreCase(p.getName()));
                } else if(!path.contains("/auth/") && op.getSecurity()==null)
                    op.addSecurityItem(new SecurityRequirement().addList("bearer"));
                String subject=op.getTags()==null?"":op.getTags().getFirst().replace("-controller","").replace('-',' ');
                op.setSummary(subject+" / "+id.replaceAll("([A-Z])"," $1").toLowerCase(Locale.ROOT));
                String details="Use the parameter constraints and body schema below. IDs must belong to the authenticated account.";
                if(path.endsWith("/history") || path.endsWith("/usage") || path.endsWith("/risks"))
                    details+=" Zero-based pages of up to 50 rows.";
                if(path.endsWith("/stream")) details+=" SSE, see API_GUIDE.md for event names and reconnect semantics.";
                if(op.getResponses().containsKey("202") || id.equals("receive"))
                    details+=" Acceptance does not imply completion. Poll the resource or follow project events.";
                op.setDescription(details);
                Map.of("400","Invalid input","401","Missing or invalid authentication","403","Policy denied",
                    "404","Resource unavailable","409","State conflict","413","Size or context limit",
                    "422","Invalid evidence or output","429","Rate or usage limit","502","Provider error",
                    "503","Service unavailable").forEach((code,label)->op.getResponses().putIfAbsent(code,new ApiResponse().description(label)));
            }));
        };
    }
}
