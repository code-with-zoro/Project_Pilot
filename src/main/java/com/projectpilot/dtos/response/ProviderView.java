package com.projectpilot.dtos.response;

import com.projectpilot.enums.*;
import java.util.UUID;

public record ProviderView(UUID id, UUID projectId, Provider provider, Purpose purpose,
                           String model, String baseUrl, boolean hasKey, Double temperature,
                           Integer maxTokens, int timeoutSeconds, boolean selected,
                           boolean external, boolean supportsEmbeddings) {}
