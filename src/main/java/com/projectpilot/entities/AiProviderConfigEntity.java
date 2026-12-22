package com.projectpilot.entities;

import com.projectpilot.enums.*;
import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "ai_providers")
public class AiProviderConfigEntity {
    @Id @GeneratedValue(strategy = GenerationType.UUID)
    public UUID id;
    public UUID projectId;
    @Transient public String operation;
    public AiProviderConfigEntity operation(String value) { operation=value; return this; }
    @Enumerated(EnumType.STRING) public Provider provider;
    @Enumerated(EnumType.STRING) public Purpose purpose;
    public String model;
    public String baseUrl;
    public String encryptedKey;
    public Double temperature;
    public int maxTokens;
    public int timeoutSeconds;
    public boolean selected;
    @Version public long version;
}
