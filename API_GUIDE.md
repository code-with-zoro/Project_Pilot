# Project Pilot API

[All operations](API_INVENTORY.md) · [OpenAPI JSON](openapi.json) · Integration contract

The local service exposes /swagger-ui/index.html and /v3/api-docs. The exported specification replaces the actual webhook path with a template. Use the full handshake URL. JSON is the default body type. Use the account bearer token except for registration, login, refresh and the three integration-token operations. IDs are UUIDs unless otherwise marked. Treat response bodies as private and model text as untrusted.

## Phase 8 and 9 controls

- GET or PUT /projects/{id}/ai-policy accepts mode OFFLINE, LOCAL_WITH_DOCS or HOSTED. GET or PUT /projects/{id}/retention configures lifecycle. An example PUT body is `{"historyDays":90,"documentDays":180,"chatDays":30,"memoryDays":365,"quotaBytes":536870912}`. All days must be positive and quota at least 1024 bytes. POST /projects/{id}/retention/purge applies deletion immediately. [Network and retention effects](SECURITY_AND_PRIVACY.md).
- GET /usage and /usage/summary accept optional projectId. PUT /usage/limits replaces the selected scope. PUT /usage/prices sets account model prices. [Examples and unknown values](PROVIDER_USAGE_AND_BUDGETS.md).
- GET /work/{kind}/{id} returns recent outcomes. POST /cancel, /recover or /replay-intake beneath the job URL changes state. [Eligibility and backoff](RECOVERY_AND_OPERATIONS.md).
- POST /projects/{id}/impact-analysis accepts maxEdges from 1 to 500 and optional aiReasoning. GET /projects/{project}/risks, /risks/summary and /risks/compare expose findings. PUT /risks/{id}/resolution?revision=… records a later decision. [Response example, filters and evolution](RISK_ANALYSIS_ENGINE.md).

For asynchronous resources, 202 acknowledges storage. Poll state or follow the project event stream. PENDING, PROCESSING and RETRY_WAIT are transient. COMPLETED, FAILED, CANCELLED and SUPERSEDED end an execution. A queued review may need a selected provider. Reconnect project SSE with Last-Event-ID set to the last persisted event sequence. Conversation streams do not support replay. Read saved messages after disconnect. The error event carries a reason code.

Common errors include 400 for invalid input, 401 for credentials, 403 for policy, 404 for unavailable owned rows, 409 for conflicts, 413 for size, 422 for invalid evidence, 429 for admission limits, 502 for upstream errors, 503 for unavailable dependencies and 504 for timeouts. Error bodies can be empty. The generated contract lists common responses conservatively. Do not depend on every route emitting each code.

## Phase 1 API

Use JSON under /api/v1. Swagger UI is available at /swagger-ui/index.html and the schema at /v3/api-docs.

| Method | Path | Body | Success |
|---|---|---|---|
| POST | /auth/register | email, password | 201 tokens |
| POST | /auth/login | email, password | 200 tokens |
| POST | /auth/refresh | refreshToken | 200 replacement tokens |
| POST | /projects | name | 201 project |
| GET | /projects | none | 200 owned projects |
| GET | /projects/{id} | none | 200 project |
| PATCH | /projects/{id} | name | 200 renamed project |
| DELETE | /projects/{id} | none | 204 empty |

Use a valid email and a password of 12–128 characters. Responses contain accessToken, refreshToken and expiresIn in seconds. Send Authorization with the Bearer scheme and accessToken on project requests. Access lasts 15 minutes. Login and refresh each replace the account's single seven-day refresh token.

Projects contain id and name. Names must be nonblank and at most 120 characters. Invalid bodies return 400, missing or invalid credentials 401, missing or inaccessible projects 404, and duplicate accounts or conflicting writes 409.

## Phase 2 providers

All routes below use the same bearer token and /api/v1 prefix. Each project starts in local-only mode. Select one configuration per purpose. Changing chat leaves the embedding selection intact.

1. Register or log in, then use the access token in Swagger's Authorize dialog. Create a project and copy its id.
2. POST /providers using the example below. Substitute your project ID, installed model name and model server port.
3. POST /providers/{id}/test with the returned provider id. This sends a fixed short prompt or embedding input. It never sends project code. A hosted test may incur charges.
4. PUT /projects/{id}/provider with {"providerId":"<provider UUID>"} using the project id in the path. Repeat with purpose EMBEDDING and an installed embedding model if needed.

```json
{
  "projectId": "<project UUID>",
  "provider": "OLLAMA",
  "purpose": "CHAT",
  "settings": {
    "model": "<installed model>",
    "baseUrl": "http://localhost:<model port>",
    "timeoutSeconds": 30
  }
}
```

| Provider | Chat | Embeddings | Connection |
|---|---|---|---|
| OLLAMA | Yes | Yes | Local server root |
| LOCAL_OPENAI | Yes | Yes | Local API base including version path |
| OPENAI | Yes | Yes | Hosted |
| GEMINI | Yes | Yes | Hosted compatibility API |
| CLAUDE | Yes | No | Hosted Messages API |
| GROQ | Yes | No | Hosted compatibility API |

Local URLs accept localhost or 127.0.0.1 with an explicit port. Compose maps the host to host.docker.internal. The model server must accept connections from Docker Desktop. Keep model access restricted to the machine. Native Maven runs connect to loopback directly.

For hosted configurations omit baseUrl and include settings.apiKey. Hosted URLs are fixed to prevent credential forwarding. GET /projects/{id}/ai-policy reads the current policy. PUT the same path with {"localOnly":false} to allow hosted requests. Future analysis requests can transmit relevant source and documentation to the selected provider. Setting localOnly back to true clears hosted selections and blocks new hosted requests. It cannot recall data already sent.

GET /providers?projectId={id} lists settings and hasKey. PATCH /providers/{id} accepts the settings object directly. Omitted fields remain unchanged. Changing a keyed local URL requires resubmitting the key or clearing it with an empty string. DELETE /providers/{id} removes the configuration. Selection is required again after deleting a selected provider.

Timeout ranges from 1 to 120 seconds per attempt. Chat accepts maxTokens from 1 to 131072 and optional temperature from 0 to 2, capped at 1 for Claude. Use clearTemperature to omit it. Actual model limits may be lower.

Tests return connected and latencyMs, plus dimensions for embeddings. Errors include 400 for invalid settings, 403 for local-only restrictions, 404 for inaccessible resources, 422 for upstream configuration or authentication rejection, 429 for throttling, 502 for failed or malformed responses and 504 for timeouts. Raw provider errors are withheld.

## Phase 3 ingestion

All paths in this table are relative to /api/v1. Use the account bearer token except where indicated. See the extension guide for payloads, limits and retry behavior.

| Method | Path | Result |
|---|---|---|
| POST | /projects/{id}/integrations | 201 integration and one-time token |
| POST | /integrations/handshake | Pair with X-Integration-Token |
| POST | /integrations/heartbeat | Refresh with X-Integration-Token |
| GET | /integrations/{id}/status | Connection state, URL, timestamps and last pairing error |
| POST | /integrations/{id}/rotate-token | New token, old token revoked |
| DELETE | /integrations/{id} | 204 revoke access and preserve history |
| GET | /projects/{id}/files | File IDs, versions, hashes and deletion flags |
| GET | /files/{id} | Latest changed snapshot |
| GET | /files/{id}/history?page=0 | Up to 50 metadata rows, newest first, no source bodies |
| GET | /files/{id}/history/{revision} | One retained snapshot with source |
| GET | /code-events/{receipt} | Intake outcome, delivery and review state |

Send POST to the complete webhookUrl returned by pairing. It accepts JSON with X-Integration-Token and returns HTTP 202 after storage. Its path is configured independently of the API prefix.

## Phase 4 reviews

Use bearer authorization and the /api/v1 prefix. Select a chat provider before processing. A save schedules QUICK_REVIEW automatically. A pending job waits for a chat provider. Review IDs match the webhook receipt for scheduled saves.

| Method | Route | Behavior |
|---|---|---|
| POST | /projects/{id}/reviews | 202 with the requested review. Send fileId and mode as JSON. |
| GET | /projects/{id}/reviews | Up to 100 most recent requests |
| GET | /reviews/{id} | State, snapshotId, requestedRevision, mode, failure and result |
| GET | /reviews/{id}/findings | Finding array. Check state before interpreting an empty array. |
| POST | /reviews/{id}/retry | 202 retry a failed request on current source, 409 if not eligible |
| GET | /projects/{id}/events/stream | Server-sent events. Reconnect with Last-Event-ID after the stream closes. |

Modes are QUICK_REVIEW, DEEP_REVIEW, SECURITY_REVIEW, PERFORMANCE_REVIEW, ARCHITECTURE_REVIEW, IMPACT_ANALYSIS and CODE_EXPLANATION. Impact mode remains a partial model assessment. Request a Phase 6 impact report for dependency evidence. A newer change or competing request supersedes pending or processing work for the same file. Completed results stay in history. Context uses up to 24,000 characters of current code and 8,000 of previous code. Truncation is flagged. The model must supply JSON with a summary, observations, inferredIntent, changes, alternatives and findings. Findings have an evidence span, confidence, severity, explanation, solution and optional citations. UNVERIFIED means no deterministic check established the claim. A failed validation stores a failure code. Increase the configured output token budget if the model truncates JSON.

## Phase 5 documentation

Select an embedding provider independently. Uploaded sources wait until one is selected. An external embedding service receives extracted text and a code search query. An external chat service receives selected excerpts and code. Keep localOnly enabled to limit model calls to local servers.

| Method | Route | Behavior |
|---|---|---|
| POST | /projects/{id}/documents/upload | 202 multipart file, optional framework and version fields |
| POST | /projects/{id}/documents/url | 202 JSON with urls array and optional framework and version |
| GET | /projects/{id}/documents | Source metadata and state |
| GET | /documents/{id}/status | Generation, state, indexed time, chunk count, hash and failure |
| POST | /documents/{id}/reindex | 202 start a new generation, including retry after failure |
| DELETE | /documents/{id} | 204 remove source and indexed chunks |

Uploads accept PDF with selectable text, DOCX body text, UTF-8 TXT, Markdown or HTML. Limit each input to 5 MiB, 200,000 extracted characters, 250 PDF pages and 128 chunks. Only upload material you trust and are allowed to process. Detection of sensitive strings is heuristic. Raw uploads remain in the project database until deletion. Deduplication includes framework, version and language. Supply optional language with uploads or URLs. Reindex after changing embedding configuration. A compatible previous generation remains searchable during failed replacement. Check freshness for previous generations, age, unknown versions and mismatches. Deletion invalidates matching reviews and reports.

URL intake is opt-in. Set DOCUMENTATION_HOSTS to comma-separated exact host names approved for automated retrieval, then recreate the backend. Supply up to ten explicit HTTPS pages per request. Public IPv4 only, standard port, no credentials, query strings, fragments, redirects or link crawling. This is a separate web request even with local-only model settings. Hosts outside the list return 403. Inaccessible and unsupported pages fail indexing. No authenticated pages, OCR or JavaScript rendering.

The stream reports CODE_RECEIVED, REVIEW_STARTED, REVIEW_COMPLETED, REVIEW_FAILED, DOCUMENT_PENDING, DOCUMENT_STARTED, DOCUMENT_COMPLETED, DOCUMENT_FAILED and DOCUMENT_DELETED with a resourceId. Use the detail endpoints for authoritative state.

## Phase 6 impact analysis

Use the account bearer token and /api/v1. A file ID comes from the project files endpoint. The extension supplies inbound references as described in VSCODE_INTEGRATION.md. Resync legacy files to populate the index.

| Method | Path | Result |
|---|---|---|
| GET | /files/{id}/dependencies | File, symbols and direct inbound references |
| POST | /projects/{id}/impact-analysis | 202 report ID and frozen evidence. Send {"fileId":"<UUID>","maxDepth":3}. Depth is optional, range 1–8. |
| GET | /impact-analysis/{id} | Report state, evidence, result and safe failure code |

The worker runs without chat credentials. Read evidence.partial and evidence.limitations before interpreting any result. The graph walks 100 edges by default in the file's integration. A first snapshot lacks a comparison baseline. Previous and current span counts describe the region between a common prefix and suffix. Each excerpt is capped at 3,000 characters. Historical dependents reflect the preceding index and may no longer refer to the current code.

Potential impacts use deterministic change heuristics. Related documentation uses the selected embedding provider if an index exists. Regression suggestions are not executed. verifiedFailures stays empty until evidence from an independent test source is available. Watch IMPACT_PENDING, IMPACT_STARTED, IMPACT_COMPLETED and IMPACT_FAILED on the project stream. A new analysis takes a new snapshot of the evidence.

## Phase 7 memory and chat

All paths below use the account bearer token and /api/v1 prefix. Select a chat provider for answering questions. Local-only settings apply to chat and document retrieval. An external provider can receive questions, recent conversation, decisions, source, snippets, review notes and document excerpts.

| Method | Path | Behavior |
|---|---|---|
| GET | /projects/{id}/memory | Current project decisions, summary and summaryState |
| PUT | /projects/{id}/memory | Replace decisions with {"decisions":"Use immutable DTOs"} or an empty string to clear. Maximum 4,000 characters. |
| PUT | /reviews/{id}/findings/{finding}/resolution?resolved=true | 204 mark resolved. Set false to reopen. Verification status is independent. |
| POST | /projects/{id}/conversations | 201 with conversation ID. Send {"title":"Review discussion"}. |
| GET | /projects/{id}/conversations | Most recently updated first |
| GET | /conversations/{id}/messages?after=0 | Up to 100 messages in ascending sequence order. Use the last seq as the next cursor. |
| POST | /conversations/{id}/messages | Return {"answer":"..."} after saving the turn |
| POST | /conversations/{id}/stream | Live server-sent events over POST |
| DELETE | /conversations/{id} | 204 deletes conversation, summary excerpts and messages |

For either POST message operation, send {"message":"Which tests depend on this method?","fileId":"<UUID>"}. Maximum message length is 6,000 characters. Omit fileId for a general project discussion. Use a streaming HTTP client that accepts text/event-stream. Each delta carries a JSON text field. A done event with saved=true confirms the complete pair was committed. Discard a partial response on error. If connection status is uncertain, check saved history before resubmitting.

A missing conversation or a file outside the project returns 404. Missing model selection or a simultaneous turn can return 409. Stream errors after opening use the error event with a reason code. Treat generated answers as unverified. The assistant does not apply code changes.

### Phase 10 confirmations and status

Integration handshake, heartbeat and status now include networkMode and policyVersion. A policy-aware client validates the returned webhookUrl on its confirmed origin before sending and requires fresh consent after a change. Intake continues to use the configured route. The extension has no fixed receiver.

POST /api/v1/projects/{id}/retention/purge with owner authentication performs ordinary age-based cleanup by default. A separate explicit confirmation header X-Erase-Project-Content with the exact value `ERASE <project UUID>` activates destructive content erasure including the latest source, project decisions, conversations, documents and integrations. Invalid confirmations return 400. See [effects and exceptions](DATA_LINEAGE_AND_ERASURE.md). Completed reviews can include contextManifest metadata.
