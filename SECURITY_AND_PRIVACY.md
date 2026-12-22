# Privacy and security boundaries

Use GET and PUT /api/v1/projects/{id}/ai-policy with the owner JWT. Use a body such as `{"mode":"OFFLINE"}`. If supplying localOnly too, the values must agree.

| Mode | Model destinations | External documentation |
|---|---|---|
| OFFLINE | Loopback models only | Blocked |
| LOCAL_WITH_DOCS | Loopback models only | Approved HTTPS hosts |
| HOSTED | Selected local or supported hosted provider | Approved HTTPS hosts |

Older localOnly=true maps to OFFLINE and false enables HOSTED. Switching back deselects hosted providers. API keys are encrypted with the deployment key. Keep the key separate from database backups. Rotate integration tokens before the 30-day expiry and revoke discarded pairings. Never send account credentials to the intake URL. Do not put secrets in prompts, URLs or filenames.

Local means an approved loopback address, mapped to host.docker.internal from Compose. A local proxy can forward traffic. Deployed network isolation requires independent egress controls, trusted infrastructure and a trusted local runtime. The policy cannot cancel bytes already handed to a network stack. Review the host allowlist and DNS controls before enabling remote documentation. Application checks alone cannot certify air-gapped operation.

Source and metadata are screened for selected secret patterns. PILOT_REDACT accepts comma-separated exact literals for model text inputs and outputs, including embeddings on input. When set, stream text is emitted after assembly to catch matches across fragments. It does not rewrite stored source, remove all encoded variants or sanitize every possible model response. Keep model output untrusted, render it as text and never auto-execute suggestions. Exact documentation quotes prove membership only. Avoid logging request bodies, provider headers, generated content and raw exceptions. Rate limits with messaging enabled are 30 authentication and 1200 other API requests per remote address per minute. Redis failure can deny access.

## Lifecycle

Configure an owner retention policy to enable hourly cleanup. Defaults for manual cleanup are 365 days per class and 512 MiB for counted uploads. History controls old source events, historical snapshots, reviews, dependency indexes, impact reports and linked risks. The latest snapshot is retained. Document retention includes payload, chunks and embeddings. Conversation age uses last activity and memory age applies to saved decisions. Sweeps invalidate generated summaries. Document removal invalidates matching stored reviews and reports by document ID. Project deletion is the broadest application-level erasure operation.

The quota covers stored upload payloads, source bodies and event metadata. It excludes vectors, indexes, generated outputs, conversations, logs and backups. Separate retention periods can leave derived excerpts in later conversations, summaries, frozen context and manual decisions. Deletion cannot retract third-party data. Do not promise complete erasure until lineage, backup expiry, in-flight work and restore handling have been tested.

### Phase 10 control changes

See policy minimum and [lineage](DATA_LINEAGE_AND_ERASURE.md). The current gateway buffers all text streams before delivery, including when no literal redactions are configured. Document removal invalidates generated project-wide outputs even without a citation match. Content erasure requires a separate exact confirmation. Ordinary age cleanup still preserves latest source. The release assessment supersedes previous readiness decisions.
