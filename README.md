# Project Pilot

**Follow a saved change from VS Code to its review, dependencies and discussion.**

Project Pilot is a local code review workbench for developers learning or maintaining a codebase. Pair a folder, share selected saves and explore the results in your browser. The backend keeps revisions together so you can revisit the code behind an earlier finding.

[Install locally](SETUP.md) · [First review](USAGE.md) · [Architecture graph](STRUCTURE.md) · [Pitch](PITCH.md) · [MIT license](LICENSE)

## Why use it?

- **Understand an unfamiliar project.** Explore file relationships and ask questions about a particular revision.
- **Check the impact of an edit.** Follow related files, inspect findings at the reported line and compare versions.
- **Bring your own references.** Index selected documentation and inspect citations alongside an answer.
- **Control what leaves the editor.** Pairing and sharing are separate choices. Local and hosted model settings are configurable per project.

## Start here

Use the [Docker Hub image](https://hub.docker.com/r/garvsingh2703/project_pilot) with the included release Compose file. It runs the web UI, Spring Boot, PostgreSQL with pgvector, RabbitMQ and Redis together. Install the VS Code companion separately.

**Educational preview for non-confidential projects.** Review the [audit](FINAL-AUDIT.md) and [dependency register](FINAL-AUDIT-FINDINGS.csv) before deployment. Critical dependency matches remain open. Hosted models may receive shared source. Treat model findings as suggestions and verify them against the code.

## Reference

[Full user manual](PROJECT_PILOT_USER_GUIDE.md) · [API guide](API_GUIDE.md) · [API inventory](API_INVENTORY.md) · [OpenAPI](openapi.json)

For development, use Java 21, Maven, Node.js and Docker. Run `mvn verify` with Docker available. In `frontend/`, run `npm ci --legacy-peer-deps`, `npm test` and `npm run build`. Use `docker compose up -d --build --wait` for a separate multi-service source build after configuring the environment. The all-in-one build recipe references local candidate images. Use the release instructions below for a prebuilt installation.

[Get started with the published image →](SETUP.md)
