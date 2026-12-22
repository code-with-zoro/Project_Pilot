# Project structure

[Home](README.md) · [API inventory](API_INVENTORY.md)

```mermaid
flowchart LR
  Editor[VS Code companion] -->|Approved saved revisions| API
  Browser[Browser] --> UI
  subgraph Docker[Project Pilot release container]
    UI[React workbench] <-->|REST and event streams| API[Spring Boot]
    API --> DB[(PostgreSQL + pgvector)]
    API --> Queue[RabbitMQ]
    Queue --> Review[Review processing]
    Review --> DB
    API --> Cache[(Redis)]
    API --> Docs[Knowledge retrieval]
    Docs --> DB
  end
  Review --> Model[Selected model service]
  API -->|Chat| Model
  Docs -->|Embeddings| Model
```

| Path | Responsibility |
|---|---|
| frontend/src/ | React panels, source viewer, graph, chat, settings and guide |
| src/main/java/com/projectpilot/controllers/ | Request handling and streaming responses |
| src/main/java/com/projectpilot/services/ | Reviews, dependencies, model coordination and knowledge retrieval |
| src/main/resources/db/migration/ | Versioned Flyway schema changes |
| src/test/ and frontend/tests/ | Java integration tests, UI and browser scenarios |
| all-in-one/ | Service startup and container health checks |
| compose.release.yaml | Published image, private runtime configuration and persistent volumes |
| tools/ | Development checks and historical qualification scripts, some requiring separate local test images |

The [VS Code extension](https://github.com/code-with-zoro/ProjectPilot_extenion) runs in the editor. The selected model service runs separately. The release container serves both the workbench and API on the port you configure.
