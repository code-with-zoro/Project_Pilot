# API inventory

70 operations from the disposable backend. See [OpenAPI](openapi.json) for schemas and [API guide](API_GUIDE.md) for constraints and examples. The intake row is a placeholder for the handshake URL. A question mark marks an optional parameter. Bearer uses the account JWT and integration uses X-Integration-Token.

| Route | Auth | Purpose | Body and parameters | Success |
|---|---|---|---|---|
| POST /api/v1/auth/login | public | auth / login | Credentials | 200 Tokens |
| POST /api/v1/auth/refresh | public | auth / refresh | Refresh | 200 Tokens |
| POST /api/v1/auth/register | public | auth / register | Credentials | 201 Tokens |
| GET /api/v1/code-events/{id} | bearer | integration / progress | — | 200 Progress |
| DELETE /api/v1/conversations/{id} | bearer | intelligence / delete | — | 204 — |
| GET /api/v1/conversations/{id}/messages | bearer | intelligence / history | — after? | 200 array of ChatLine |
| POST /api/v1/conversations/{id}/messages | bearer | intelligence / ask | Ask | 200 object |
| POST /api/v1/conversations/{id}/stream | bearer | intelligence / stream | Ask | 200 SSE |
| DELETE /api/v1/documents/{id} | bearer | analysis / delete | — | 204 — |
| PUT /api/v1/documents/{id}/priority | bearer | analysis / update priority | PriorityChange | 200 Document |
| POST /api/v1/documents/{id}/reindex | bearer | analysis / reindex | — | 202 Document |
| GET /api/v1/documents/{id}/status | bearer | analysis / status | — | 200 Document |
| GET /api/v1/files/{id} | bearer | integration / latest | — | 200 Snapshot |
| GET /api/v1/files/{id}/dependencies | bearer | intelligence / dependencies | — | 200 object |
| GET /api/v1/files/{id}/history | bearer | integration / history | — page? | 200 array of Snapshot |
| GET /api/v1/files/{id}/history/{revision} | bearer | integration / version | — | 200 Snapshot |
| GET /api/v1/impact-analysis/{id} | bearer | intelligence / report | — | 200 Report |
| POST /api/v1/integrations/handshake | integration | webhook / handshake | Pair | 200 Status |
| POST /api/v1/integrations/heartbeat | integration | webhook / heartbeat | Pair | 200 Status |
| DELETE /api/v1/integrations/{id} | bearer | integration / revoke | — | 204 — |
| POST /api/v1/integrations/{id}/rotate-token | bearer | integration / rotate | — | 200 Issued |
| GET /api/v1/integrations/{id}/status | bearer | integration / status | — | 200 Status |
| GET /api/v1/projects | bearer | project / list | — | 200 array of Project |
| POST /api/v1/projects | bearer | project / create | ProjectInput | 201 Project |
| GET /api/v1/projects/{id} | bearer | project / get | — | 200 Project |
| DELETE /api/v1/projects/{id} | bearer | project / delete | — | 204 — |
| PATCH /api/v1/projects/{id} | bearer | project / rename | ProjectInput | 200 Project |
| GET /api/v1/projects/{id}/ai-policy | bearer | provider / policy | — | 200 Policy |
| PUT /api/v1/projects/{id}/ai-policy | bearer | provider / policy | Policy | 200 Policy |
| GET /api/v1/projects/{id}/conversations | bearer | intelligence / list | — | 200 array of Conversation |
| POST /api/v1/projects/{id}/conversations | bearer | intelligence / create | CreateChat | 201 Conversation |
| GET /api/v1/projects/{id}/documents | bearer | analysis / documents | — | 200 array of Document |
| POST /api/v1/projects/{id}/documents/preview | bearer | analysis / preview | Preview | 200 array of Citation |
| POST /api/v1/projects/{id}/documents/upload | bearer | analysis / upload | object framework? version? language? priority? | 202 Document |
| POST /api/v1/projects/{id}/documents/url | bearer | analysis / pages | Pages | 202 array of Document |
| GET /api/v1/projects/{id}/events/stream | bearer | analysis / stream | — Last-Event-ID? | 200 SSE |
| GET /api/v1/projects/{id}/files | bearer | integration / files | — | 200 array of FileRow |
| POST /api/v1/projects/{id}/impact-analysis | bearer | intelligence / impact | Impact | 202 Report |
| GET /api/v1/projects/{id}/integrations | bearer | integration / list | — | 200 array of Status |
| POST /api/v1/projects/{id}/integrations | bearer | integration / create | Workspace | 201 Issued |
| GET /api/v1/projects/{id}/memory | bearer | intelligence / knowledge | — | 200 Knowledge |
| PUT /api/v1/projects/{id}/memory | bearer | intelligence / update | Decisions | 200 Knowledge |
| PUT /api/v1/projects/{id}/provider | bearer | provider / select | Selection | 200 ProviderView |
| GET /api/v1/projects/{id}/retention | bearer | retention / get | — | 200 Retention |
| PUT /api/v1/projects/{id}/retention | bearer | retention / set | Retention | 200 Retention |
| POST /api/v1/projects/{id}/retention/purge | bearer | retention / purge | — X-Erase-Project-Content? | 200 — |
| GET /api/v1/projects/{id}/reviews | bearer | analysis / reviews | — | 200 array of Review |
| POST /api/v1/projects/{id}/reviews | bearer | analysis / request | Request | 202 Review |
| GET /api/v1/projects/{project}/risks | bearer | risk / risk history | — fileId? symbol? revision? category? severity? page? | 200 array of JsonNode |
| GET /api/v1/projects/{project}/risks/compare | bearer | risk / compare risks | — fileId symbol? from to | 200 array of object |
| GET /api/v1/projects/{project}/risks/summary | bearer | risk / risk summary | — | 200 array of object |
| PUT /api/v1/projects/{project}/risks/{id}/resolution | bearer | risk / resolve risk | — revision | 204 — |
| GET /api/v1/providers | bearer | provider / list | — projectId | 200 array of ProviderView |
| POST /api/v1/providers | bearer | provider / create | Create | 201 ProviderView |
| DELETE /api/v1/providers/{id} | bearer | provider / delete | — | 204 — |
| PATCH /api/v1/providers/{id} | bearer | provider / update | Settings | 200 ProviderView |
| POST /api/v1/providers/{id}/test | bearer | provider / test | — | 200 Probe |
| GET /api/v1/reviews/{id} | bearer | analysis / review | — | 200 Review |
| GET /api/v1/reviews/{id}/findings | bearer | analysis / findings | — | 200 JsonNode |
| PUT /api/v1/reviews/{id}/findings/{finding}/resolution | bearer | intelligence / resolve | — resolved | 204 — |
| POST /api/v1/reviews/{id}/retry | bearer | analysis / retry | — | 202 Review |
| GET /api/v1/usage | bearer | usage / history | — projectId? page? | 200 array of object |
| PUT /api/v1/usage/limits | bearer | usage / limits | Limits projectId? | 200 Limits |
| PUT /api/v1/usage/prices | bearer | usage / prices | Price | 200 Price |
| GET /api/v1/usage/summary | bearer | usage / summary | — projectId? | 200 Summary |
| GET /api/v1/work/{kind}/{id} | bearer | work / history | — | 200 array of object |
| POST /api/v1/work/{kind}/{id}/cancel | bearer | work / cancel | — | 200 — |
| POST /api/v1/work/{kind}/{id}/recover | bearer | work / recover | — | 200 — |
| POST /api/v1/work/{kind}/{id}/replay-intake | bearer | work / replay intake | — | 200 — |
| POST /{webhookPath} | integration | webhook / receive | CodeEvent | 202 Ack |
