package com.projectpilot.dtos.request;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.*;

public final class Intelligence {
    public record Impact(@NotNull UUID fileId,@Min(1) @Max(8) Integer maxDepth,@Min(1) @Max(500) Integer maxEdges,boolean aiReasoning) {
        public Impact(UUID fileId,Integer maxDepth) {this(fileId,maxDepth,null,false);}
    }
    public record Report(UUID id,UUID projectId,UUID fileId,UUID snapshotId,String state,
                         JsonNode evidence,JsonNode result,String failure,OffsetDateTime createdAt) {}
    public record FileInfo(UUID id,UUID projectId,UUID integrationId,String path,long revision,
                           boolean deleted,boolean complete) {}
    public record Reference(String symbolId,String dependentPath,String caller,String referenceType,
                            int startLine,int endLine,String snippet,Long evidenceRevision,UUID evidenceEvent) {}
    public record Version(UUID eventId,long revision,String path,String sourceText) {}
    public record Symbol(String symbolId,String kind,String signature,String changeType) {}
    public record CreateChat(@NotBlank @Size(max=160) String title) {}
    public record Ask(@NotBlank @Size(max=6000) String message,UUID fileId) {}
    public record Decisions(@NotNull @Size(max=4000) String decisions) {}
    public record Conversation(UUID id,UUID projectId,String title,OffsetDateTime createdAt,OffsetDateTime updatedAt) {}
    public record ChatLine(long seq,String speaker,String body,OffsetDateTime createdAt) {}
    public record Knowledge(String decisions,String summary,String summaryState) {}
}
