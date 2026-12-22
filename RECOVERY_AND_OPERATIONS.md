# Local recovery runbook

1. Copy .env.example to .env only on a fresh checkout. Supply unique random credentials, encryption key, JWT signing secret, a free PILOT_PORT and a nonpublic configurable WEBHOOK_PATH. See README for encoding. Run `docker compose config --quiet`, then `docker compose up -d --build --wait --wait-timeout 300`. Inspect `docker compose ps` and the configured origin's /actuator/health.
2. Before upgrades quiesce writers, record the exact image and migration versions and run pg_dump -Fc against the pilot database. Use a protected backup destination. Back up PROVIDER_ENCRYPTION_KEY separately in a secret store. Include infrastructure settings and any required JWT signing material in the recovery plan. Never print them in diagnostics.
3. Test restores in an isolated stack with compatible pgvector. Create an empty database, run pg_restore -e into it and point the isolated backend at it with the original encryption key. Keep egress restricted. Verify migration history, encrypted synthetic credential use, snapshot revisions, chat history and pending work. Rotate credentials if compromise is suspected. Do not blindly replay RabbitMQ data against an older database.
4. Review queue depths, attempt history, RESERVED usage and job due times before restoring writers. Reconcile uncertain provider requests against billing records. An interrupted external call can already have incurred cost.

## Worker recovery

The database owns work state. RabbitMQ carries IDs. Four analysis kinds use 90-second leases with 15-second renewal. A stale lease cannot commit a result. Expiration and selected transient errors retry after 10 and 20 seconds, up to three automatic attempts per cycle. Cancellation fences further dispatch. Work already in flight can still return. Request history at GET /api/v1/work/{kind}/{id} (last 100), POST the /cancel or /recover suffix with a bearer token. Kinds are REVIEW, DOCUMENT, IMPACT and SUMMARY. Recovery is an explicit new attempt on failed work. Review retry checks snapshot currency.

Intake attempts are spaced by 30 seconds. After eight missed dispatches the outbox moves to DEAD. Verify the broker and current revision, then POST /api/v1/work/REVIEW/{eventId}/replay-intake. Duplicate delivery of a processed ID does not create a second job. This is database-controlled recovery. Inspect and quarantine malformed broker dead letters separately. No blanket broker redrive is provided. Monitor undelivered messages and publisher backlog. The dispatch batch sizes of 32 and 8 do not cap total queue growth.

## Repeatable drill

Run `docker compose build project-pilot-backend` and then `pwsh -File tools/recovery.ps1` from the repository root with Docker Desktop and Node 24. The script allocates a random project, secrets, loopback port and disposable volumes. It deliberately kills only the temporary application, restarts dependencies, takes a logical dump, switches to a restored database and tests the synthetic credential. Temporary volumes are removed in finally. This is a local drill. It does not test recovery from a lost host or secret store.

For offline image inspection populate the pilot_advisory_cache Docker volume with the Trivy vulnerability and Java databases using image --download-db-only and image --download-java-db-only, then use tools/scan.ps1. It saves local images to temporary archives and runs the scanner without network access. Scan logs stay local. Review advisory-inventory.csv and repeat after every image or library change.

### Isolated security qualification

Use the candidate guide for the isolated images. tools/recovery.ps1 -Candidate replays a synthetic restore and verifies explicitly confirmed erasure. The separate -Restricted run checks an internal bridge. The [deletion policy](DATA_LINEAGE_AND_ERASURE.md) applies to old backups before they can be connected to users or queues.
