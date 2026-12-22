package com.projectpilot.controllers;

import com.projectpilot.services.*;
import com.projectpilot.dtos.request.ProviderRequests.*;
import com.projectpilot.dtos.response.ProviderView;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearer")
public record ProviderController(ProviderService providers, AiService ai) {
    private UUID owner(Principal user) { return UUID.fromString(user.getName()); }

    @PostMapping("/providers")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public ProviderView create(Principal user, @Valid @RequestBody Create input) {
        return providers.create(owner(user), input);
    }

    @GetMapping("/providers")
    public List<ProviderView> list(Principal user, @RequestParam UUID projectId) {
        return providers.list(owner(user), projectId);
    }

    @PatchMapping("/providers/{id}")
    public ProviderView update(Principal user, @PathVariable UUID id, @Valid @RequestBody Settings input) {
        return providers.update(owner(user), id, input);
    }

    @DeleteMapping("/providers/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(Principal user, @PathVariable UUID id) {
        providers.delete(owner(user), id);
    }

    @PostMapping("/providers/{id}/test")
    public AiService.Probe test(Principal user, @PathVariable UUID id) {
        return ai.test(owner(user), id);
    }

    @PutMapping("/projects/{id}/provider")
    public ProviderView select(Principal user, @PathVariable UUID id, @Valid @RequestBody Selection input) {
        return providers.select(owner(user), id, input.providerId());
    }

    @GetMapping("/projects/{id}/ai-policy")
    public Policy policy(Principal user, @PathVariable UUID id) {
        return providers.policy(owner(user), id);
    }

    @PutMapping("/projects/{id}/ai-policy")
    public Policy policy(Principal user, @PathVariable UUID id, @Valid @RequestBody Policy input) {
        return providers.policy(owner(user), id, input);
    }
}
