package com.projectpilot.entities;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "projects")
public class ProjectEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    public UUID id;
    public UUID ownerId;
    public String name;
    public boolean localOnly = true;
    public String networkMode = "OFFLINE";
    @Version public long version;
    public Instant updatedAt;
}
