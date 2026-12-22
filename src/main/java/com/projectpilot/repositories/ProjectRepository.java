package com.projectpilot.repositories;

import com.projectpilot.entities.ProjectEntity;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectRepository extends JpaRepository<ProjectEntity, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<ProjectEntity> getByIdAndOwnerId(UUID id, UUID owner);
    List<ProjectEntity> findByOwnerIdOrderByName(UUID owner);
    Optional<ProjectEntity> findByIdAndOwnerId(UUID id, UUID owner);
}
