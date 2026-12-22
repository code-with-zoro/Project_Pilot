package com.projectpilot.controllers;

import com.projectpilot.dtos.events.Intake.*;
import com.projectpilot.services.IntegrationService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name="bearer")
public record IntegrationController(IntegrationService integrations) {
    private UUID owner(Principal user) { return UUID.fromString(user.getName()); }

    @GetMapping("/projects/{id}/integrations")
    public List<Status> list(Principal user,@PathVariable UUID id) {
        return integrations.list(owner(user),id);
    }

    @PostMapping("/projects/{id}/integrations")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Issued create(Principal user, @PathVariable UUID id, @Valid @RequestBody Workspace body) {
        return integrations.create(owner(user),id,body.workspaceId());
    }

    @GetMapping("/integrations/{id}/status")
    public Status status(Principal user, @PathVariable UUID id) {
        return integrations.status(owner(user),id);
    }

    @PostMapping("/integrations/{id}/rotate-token")
    public Issued rotate(Principal user, @PathVariable UUID id) {
        return integrations.rotate(owner(user),id);
    }

    @DeleteMapping("/integrations/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void revoke(Principal user, @PathVariable UUID id) {
        integrations.revoke(owner(user),id);
    }

    @GetMapping("/projects/{id}/files")
    public List<FileRow> files(Principal user, @PathVariable UUID id) {
        return integrations.files(owner(user),id);
    }

    @GetMapping("/files/{id}")
    public Snapshot latest(Principal user, @PathVariable UUID id) {
        return integrations.history(owner(user),id,true).getFirst();
    }

    @GetMapping("/files/{id}/history")
    public List<Snapshot> history(Principal user,@PathVariable UUID id,@RequestParam(defaultValue="0") int page) {
        return integrations.page(owner(user),id,page);
    }

    @GetMapping("/files/{id}/history/{revision}")
    public Snapshot version(Principal user,@PathVariable UUID id,@PathVariable long revision) {
        return integrations.version(owner(user),id,revision);
    }

    @GetMapping("/code-events/{id}")
    public Progress progress(Principal user, @PathVariable UUID id) {
        return integrations.progress(owner(user),id);
    }
}
