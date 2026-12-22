package com.projectpilot.controllers;

import com.projectpilot.repositories.LifecycleRepository;
import com.projectpilot.repositories.LifecycleRepository.Retention;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/projects/{id}/retention")
@SecurityRequirement(name="bearer")
public record RetentionController(LifecycleRepository lifecycle) {
    @GetMapping public Retention get(Principal p,@PathVariable UUID id) {
        return lifecycle.get(UUID.fromString(p.getName()),id);
    }
    @PutMapping public Retention set(Principal p,@PathVariable UUID id,@Valid @RequestBody Retention value) {
        return lifecycle.set(UUID.fromString(p.getName()),id,value);
    }
    @PostMapping("/purge") public void purge(Principal p,@PathVariable UUID id,
            @RequestHeader(value="X-Erase-Project-Content",required=false) String confirmation) {
        UUID owner=UUID.fromString(p.getName());
        if(confirmation==null) lifecycle.purge(owner,id);
        else if(confirmation.equals("ERASE "+id)) lifecycle.eraseContent(owner,id);
        else throw new com.projectpilot.exceptions.custom.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST);
    }
}
