package com.projectpilot.dtos.request;

import jakarta.validation.constraints.*;
import java.util.*;
import java.time.OffsetDateTime;
import com.fasterxml.jackson.databind.JsonNode;

public final class Analysis {
    public enum Mode { QUICK_REVIEW, DEEP_REVIEW, SECURITY_REVIEW, PERFORMANCE_REVIEW,
        ARCHITECTURE_REVIEW, IMPACT_ANALYSIS, CODE_EXPLANATION }
    public record Request(@NotNull UUID fileId, @NotNull Mode mode) {}
    public enum Priority { HIGH, NORMAL, LOW, DISABLED }
    public record PriorityChange(@NotNull Priority priority) {}
    public record Preview(@NotBlank @Size(max=4000) String query) {}
    public record Pages(@NotEmpty @Size(max=10) List<@NotBlank @Size(max=2048) String> urls,
                        @Size(max=100) String framework, @Size(max=80) String version,@Size(max=60) String language,Priority priority) {}
    public record Document(UUID id, UUID projectId, String name, String url, String framework,
        String frameworkVersion, String state, int generation, String contentHash, int chunkCount,
        OffsetDateTime indexedAt, String failure,String language,Integer activeGeneration, String priority) {}
    public record Chunk(String section, String body, float[] vector) {}
    public record Citation(UUID chunkId, UUID documentId, String name, String url, String framework,
        String frameworkVersion, String section, int ordinal, String contentHash, String body,
        String language,int generation,OffsetDateTime indexedAt,String freshness,String priority) {}
    public record Review(UUID id, UUID fileId, UUID snapshotId, long requestedRevision, String reviewMode,
        String state, int attempts, String failure, OffsetDateTime createdAt, JsonNode result) {}
    public record Event(long seq, String kind, UUID resourceId, OffsetDateTime occurred) {}
    public record Work(UUID id, UUID owner, UUID project, UUID lease) {}
    public record Source(String path, String sourceText, String previousText, Mode mode) {}
}
