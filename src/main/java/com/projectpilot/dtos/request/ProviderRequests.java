package com.projectpilot.dtos.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.projectpilot.enums.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.UUID;

public class ProviderRequests {
    public record Create(@NotNull UUID projectId, @NotNull Provider provider,
                         @NotNull Purpose purpose, @NotNull @Valid Settings settings) {}

    public record Settings(
        @Size(max=160) String model,
        @Size(max=512) String baseUrl,
        @JsonProperty(access=JsonProperty.Access.WRITE_ONLY) @Size(max=4096) String apiKey,
        @DecimalMin("0") @DecimalMax("2") Double temperature,
        Boolean clearTemperature,
        @Min(1) @Max(131072) Integer maxTokens,
        @Min(1) @Max(120) Integer timeoutSeconds
    ) {
        @Override public String toString() { return "Settings[redacted]"; }
    }

    public record Selection(@NotNull UUID providerId) {}
    public enum Mode { OFFLINE, LOCAL_WITH_DOCS, HOSTED }
    public record Policy(Boolean localOnly,Mode mode) {}
}
