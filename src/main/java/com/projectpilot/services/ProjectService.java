package com.projectpilot.services;

import com.projectpilot.dtos.response.Project;
import com.projectpilot.entities.ProjectEntity;
import com.projectpilot.exceptions.custom.ApiException;
import com.projectpilot.repositories.ProjectRepository;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ProjectService {
    private final ProjectRepository projects;

    private final com.projectpilot.repositories.MemoryRepository memory;
    public ProjectService(ProjectRepository projects,com.projectpilot.repositories.MemoryRepository memory) {
        this.projects = projects;
        this.memory = memory;
    }

    public Project create(UUID owner, String name) {
        var project = new ProjectEntity();
        project.ownerId = owner;
        var created=save(project,name);
        projects.flush();
        memory.init(created.id());
        return created;
    }

    public List<Project> list(UUID owner) {
        return projects.findByOwnerIdOrderByName(owner).stream().map(this::view).toList();
    }

    public Project get(UUID owner, UUID id) { return view(owned(owner, id)); }

    public Project rename(UUID owner, UUID id, String name) { return save(owned(owner, id), name); }

    public void delete(UUID owner, UUID id) { projects.delete(owned(owner, id)); }

    private ProjectEntity owned(UUID owner, UUID id) {
        return projects.findByIdAndOwnerId(id, owner)
            .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND));
    }

    private Project save(ProjectEntity entity, String name) {
        entity.name = name.strip();
        entity.updatedAt = Instant.now();
        return view(projects.save(entity));
    }

    private Project view(ProjectEntity entity) { return new Project(entity.id, entity.name); }
}
