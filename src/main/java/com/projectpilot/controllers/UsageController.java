package com.projectpilot.controllers;

import com.projectpilot.dtos.request.Usage.*;
import com.projectpilot.repositories.UsageRepository;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/usage")
@SecurityRequirement(name="bearer")
public record UsageController(UsageRepository usage) {
    @GetMapping
    public List<Map<String,Object>> history(Principal user,@RequestParam(required=false) UUID projectId,
                                            @RequestParam(defaultValue="0") int page) {
        return usage.history(UUID.fromString(user.getName()),projectId,page);
    }
    @GetMapping("/summary")
    public Summary summary(Principal user,@RequestParam(required=false) UUID projectId) {
        return usage.summary(UUID.fromString(user.getName()),projectId);
    }
    @PutMapping("/limits")
    public Limits limits(Principal user,@RequestParam(required=false) UUID projectId,@Valid @RequestBody Limits limits) {
        return usage.set(UUID.fromString(user.getName()),projectId,limits);
    }
    @PutMapping("/prices")
    public Price prices(Principal user,@Valid @RequestBody Price price) {
        return usage.price(UUID.fromString(user.getName()),price);
    }
}
