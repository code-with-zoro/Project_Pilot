package com.projectpilot.controllers;

import com.projectpilot.dtos.request.*;
import com.projectpilot.dtos.response.Tokens;
import com.projectpilot.services.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public record AuthController(AuthService auth) {
    @PostMapping("/register")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Tokens register(@Valid @RequestBody Credentials input) { return auth.register(input); }

    @PostMapping("/login")
    public Tokens login(@Valid @RequestBody Credentials input) { return auth.login(input); }

    @PostMapping("/refresh")
    public Tokens refresh(@Valid @RequestBody Refresh input) { return auth.refresh(input.refreshToken()); }
}
