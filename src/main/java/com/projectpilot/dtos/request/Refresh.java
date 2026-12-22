package com.projectpilot.dtos.request;

import jakarta.validation.constraints.*;

public record Refresh(@NotBlank @Size(max = 128) String refreshToken) {}
