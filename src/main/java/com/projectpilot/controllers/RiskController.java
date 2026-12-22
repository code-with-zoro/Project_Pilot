package com.projectpilot.controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.projectpilot.repositories.RiskRepository;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/projects/{project}/risks")
@SecurityRequirement(name="bearer")
public record RiskController(RiskRepository risks) {
    @GetMapping
    public List<JsonNode> riskHistory(Principal p,@PathVariable UUID project,@RequestParam(required=false) UUID fileId,
            @RequestParam(required=false) String symbol,@RequestParam(required=false) Long revision,
            @RequestParam(required=false) String category,@RequestParam(required=false) String severity,
            @RequestParam(defaultValue="0") int page) {
        return risks.list(UUID.fromString(p.getName()),project,fileId,symbol,revision,category,severity,page);
    }
    @GetMapping("/summary")
    public List<Map<String,Object>> riskSummary(Principal p,@PathVariable UUID project) {
        return risks.summary(UUID.fromString(p.getName()),project);
    }
    @GetMapping("/compare")
    public List<Map<String,Object>> compareRisks(Principal p,@PathVariable UUID project,@RequestParam UUID fileId,
        @RequestParam(required=false) String symbol,@RequestParam long from,@RequestParam long to) {
        return risks.compare(UUID.fromString(p.getName()),project,fileId,symbol,from,to);
    }
    @PutMapping("/{id}/resolution")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void resolveRisk(Principal p,@PathVariable UUID project,@PathVariable UUID id,@RequestParam long revision) {
        risks.resolve(UUID.fromString(p.getName()),project,id,revision);
    }
}
