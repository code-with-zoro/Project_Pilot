package com.projectpilot.controllers;

import com.projectpilot.repositories.AnalysisRepository;
import com.projectpilot.repositories.AnalysisRepository.Kind;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/work/{kind}/{id}")
@SecurityRequirement(name="bearer")
public record WorkController(AnalysisRepository jobs,com.projectpilot.repositories.OutboxRepository outbox) {
    @PostMapping("/replay-intake")
    public void replayIntake(Principal p,@PathVariable Kind kind,@PathVariable UUID id) {
        if(kind!=Kind.REVIEW) throw new com.projectpilot.exceptions.custom.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST);
        outbox.replay(UUID.fromString(p.getName()),id);
    }
    @GetMapping
    public List<Map<String,Object>> history(Principal p,@PathVariable Kind kind,@PathVariable UUID id) {
        return jobs.history(UUID.fromString(p.getName()),kind,id);
    }
    @PostMapping("/cancel")
    public void cancel(Principal p,@PathVariable Kind kind,@PathVariable UUID id) {
        jobs.control(UUID.fromString(p.getName()),kind,id,false);
    }
    @PostMapping("/recover")
    public void recover(Principal p,@PathVariable Kind kind,@PathVariable UUID id) {
        jobs.control(UUID.fromString(p.getName()),kind,id,true);
    }
}
