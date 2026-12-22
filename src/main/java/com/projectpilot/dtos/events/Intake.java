package com.projectpilot.dtos.events;

import java.time.OffsetDateTime;
import java.util.UUID;
import jakarta.validation.constraints.*;

public final class Intake {
    public record CodeEvent(@NotBlank String eventId, @NotNull Type eventType, @NotNull UUID projectId,
                            @NotBlank String workspaceId, @NotNull java.time.Instant timestamp,
                            String filePath, String previousFilePath, Long fileVersion, String language,
                            String content, String contentHash, String previousContentHash, String diff,
                            java.util.List<Object> changedSymbols, java.util.List<Reference> references,
                            java.util.List<Object> relatedFiles, String referenceCoverage,String inventoryMode) {}
    public record Reference(String symbol, String symbolId, String caller, String filePath, int startLine, int endLine,
                            String referenceType, String snippet) {}
    public enum Type { WORKSPACE_CONNECTED, HEARTBEAT, WORKSPACE_SYNC, FILE_CREATED,
        FILE_SAVED, FILE_RENAMED, FILE_DELETED, MANUAL_REVIEW_REQUESTED }

    public record Workspace(@NotBlank @Size(max=128) String workspaceId) {}
    public record Pair(@NotNull UUID projectId, @NotBlank @Size(max=128) String workspaceId) {}
    public record Link(UUID id, UUID projectId, String workspaceId, boolean paired,
                       OffsetDateTime heartbeat, OffsetDateTime received, String lastError,OffsetDateTime expiresAt,boolean revoked) {}
    public record Status(UUID integrationId, UUID projectId, String workspaceId, String webhookUrl,
                         String connectionStatus, OffsetDateTime lastHeartbeat,
                         OffsetDateTime lastReceivedEvent, String lastConnectionError, String networkMode, String policyVersion,OffsetDateTime expiresAt,boolean revoked) {}
    public record Issued(Status connection, String token) {}
    public record FileRow(UUID id, UUID integrationId, String path, long revision, String digest, boolean deleted) {}
    public record Snapshot(UUID eventId, long revision, String path, String digest, String sourceText) {}
    public record Ack(String eventId, UUID receipt, String outcome) {}
    public record Progress(UUID receipt, String outcome, String dispatch, String review) {}
}
