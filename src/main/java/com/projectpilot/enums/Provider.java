package com.projectpilot.enums;

public enum Provider {
    OPENAI("https://api.openai.com/v1", true),
    GEMINI("https://generativelanguage.googleapis.com/v1beta/openai", true),
    CLAUDE("https://api.anthropic.com/v1", false),
    GROQ("https://api.groq.com/openai/v1", false),
    OLLAMA(null, true),
    LOCAL_OPENAI(null, true);

    public final String endpoint;
    public final boolean embeddings;

    Provider(String endpoint, boolean embeddings) {
        this.endpoint = endpoint;
        this.embeddings = embeddings;
    }

    public boolean local() { return endpoint == null; }
}
