package com.projectpilot.controllers;

import com.projectpilot.dtos.request.ProjectInput;
import com.projectpilot.dtos.response.Project;
import com.projectpilot.services.ProjectService;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@SecurityScheme(name = "bearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SecurityRequirement(name = "bearer")
@RequestMapping("/api/v1/projects")
public record ProjectController(ProjectService projects) {
    @PostMapping
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Project create(Principal user, @Valid @RequestBody ProjectInput input) {
        return projects.create(UUID.fromString(user.getName()), input.name());
    }

    @GetMapping
    public List<Project> list(Principal user) { return projects.list(UUID.fromString(user.getName())); }

    @GetMapping("/{id}")
    public Project get(Principal user, @PathVariable UUID id) {
        return projects.get(UUID.fromString(user.getName()), id);
    }

    @PatchMapping("/{id}")
    public Project rename(Principal user, @PathVariable UUID id, @Valid @RequestBody ProjectInput input) {
        return projects.rename(UUID.fromString(user.getName()), id, input.name());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(Principal user, @PathVariable UUID id) {
        projects.delete(UUID.fromString(user.getName()), id);
    }
}
