# Provider usage and budgets

All paths below are relative to /api/v1 and require the account JWT. Each HTTP attempt has a separate ai_usage row. This includes probes, embeddings for indexing and retrieval, reviews and explanations, chat, streaming and optional risk analysis. Project summaries currently aggregate database records locally and make no model call.

1. PUT /usage/prices defines account-specific USD per million input and output tokens and the model context size. Verify published prices yourself before enabling a paid provider. Use zero rates only when the model is genuinely free.
2. PUT /usage/limits replaces account limits. Repeat with ?projectId=<uuid> for an additional project ceiling. Both scopes apply to each call. Defaults are 5M daily and 50M monthly tokens, 131072 per call, four concurrent attempts, 120 attempts per minute, 2000 embeddings per day and no money cap. Local models use the same limits.
3. GET /usage/summary returns the effective settings for the requested scope, charged balances including reservations, remaining amounts, activity and unknown counts. GET /usage?page=0 returns 50 recent attempts. Both accept projectId. Check both scopes before starting a batch.

Example request bodies in order

```json
{"provider":"OLLAMA","model":"local-example","inputRate":0,"outputRate":0,"contextTokens":8192}
```

```json
{"dailyTokens":50000,"monthlyTokens":200000,"dailyUsd":1,"monthlyUsd":4,"maxTokens":8192,"concurrent":1,"requestsPerMinute":10,"dailyEmbeddings":100}
```

Reservations serialize on the owner account and commit before dispatch. Each attempt rechecks the selected configuration version, network policy and execution guard. The input proxy is serialized UTF-8 bytes plus 128, with the configured output maximum added for generation. A configured monetary ceiling rejects missing prices or unknown spend in its period. Day and month start at midnight UTC. Reservations older than 15 minutes are classified UNKNOWN on a later successful reservation. Unknown reported values stay null. A missing total retains the token hold, and a missing price or incomplete counts can leave expenditure unknown. A partial estimated sum excludes unpriced rows. Inspect the individual rows before trusting it.

Reconciliation prefers reported cost, then configured estimates, then the money hold. Provider tokenization, additional charges, changed prices, unsupported usage fields and external retries can differ from reservations. This is a local admission control. Use provider-side spending limits for a financial guarantee. Deleting a project retains account charges with a null project link. Attempt status describes HTTP handling. A valid HTTP response can still fail downstream evidence validation.
