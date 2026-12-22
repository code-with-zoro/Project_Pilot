package com.projectpilot.entities;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class UserEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    public UUID id;
    public String email;
    public String passwordHash;
    public String refreshHash;
    public Instant refreshUntil;
}
