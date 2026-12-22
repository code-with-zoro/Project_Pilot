package com.projectpilot.repositories;

import com.projectpilot.entities.AiProviderConfigEntity;
import com.projectpilot.enums.Purpose;
import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface ProviderRepository extends JpaRepository<AiProviderConfigEntity, UUID> {
    List<AiProviderConfigEntity> findByProjectId(UUID projectId);
    Optional<AiProviderConfigEntity> findByProjectIdAndPurposeAndSelectedTrue(UUID projectId, Purpose purpose);

    @Query("select a from AiProviderConfigEntity a, ProjectEntity p where a.projectId=p.id and p.ownerId=:owner and a.id=:id")
    Optional<AiProviderConfigEntity> owned(UUID owner, UUID id);
}
