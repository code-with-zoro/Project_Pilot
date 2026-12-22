package com.projectpilot.dtos.request;

import jakarta.validation.constraints.*;

public record ProjectInput(@NotBlank @Size(max = 120) String name) {}
