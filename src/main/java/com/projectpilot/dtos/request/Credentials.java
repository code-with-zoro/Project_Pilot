package com.projectpilot.dtos.request;

import jakarta.validation.constraints.*;

public record Credentials(
    @Email @NotBlank @Size(max = 254) String email,
    @NotBlank @Size(min = 12, max = 128) String password
) {}
