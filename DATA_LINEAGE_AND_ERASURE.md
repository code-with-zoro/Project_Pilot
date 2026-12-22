# Data lifecycle and erasure

Ordinary retention remains opt-in and preserves the latest snapshot. Document deletion conservatively invalidates project-wide review results, impact reports and their linked risk records, assistant messages, generated summaries and leases. This can remove unrelated generated work from the same project. Manually authored content remains until separately deleted. Avoid treating a missing citation as evidence that no derived text exists.

**Explicit owner content erasure is destructive.** POST to the existing project retention purge operation without the confirmation header retains normal age-based behavior. To deliberately erase all project content, the owner supplies X-Erase-Project-Content with the exact value `ERASE <project UUID>`. An incorrect confirmation fails. No extension action invokes this operation automatically.

| Lineage root | Effect of confirmed content erasure |
|---|---|
| Integrations | Revoke pairing by removal. Cascades to files, path fences, event metadata and diffs, snapshots including latest, outbox, reviews, graph evidence and linked findings. |
| Documents | Remove source payloads, generations, chunks and embeddings. |
| Conversations, memory, impact and project text | Remove messages, frozen evidence and decisions. Clear generated summary and revoke lease. |
| Processing | Remove project events and work history. Prior job IDs cannot complete removed rows. Broker messages can survive until consumed. |
| Preserved | Project and account, provider configuration, billing and retention settings. External services, local Git, logs and existing backup media are outside the transaction. |

**Restore policy.** Keep the deployment key separate. The rehearsal snapshot has a seven-day expiry label. A label does not implement automatic deletion. Operators must retire it by its expiry and record disposal. Keep a separate authorized deletion ledger with project IDs and timestamps. Quarantine a restored pre-deletion copy, replay authorized erasures and validate counts before reconnecting queues or users. No automatic tombstone replay is implemented. A post-deletion restore cannot establish safety for pre-deletion copies. Worker memory, third-party retention, backup lifecycle and concurrent new submissions still require separate review.

### Rehearsal evidence

The first candidate drill restored two snapshots and two chat messages, then generated a new response with a restored synthetic provider credential. A mismatched confirmation failed before erasure. Correctly confirmed content erasure produced empty source and conversation APIs and zero combined rows in snapshots, code_events, review_jobs, chat_messages, integrations, project_memory and impact_reports. Those checks repeated after restart and after restoring a backup made after deletion. The test covers populated sources, events, reviews and conversations. Empty auxiliary tables do not establish deletion of every possible data shape.

An initial shared test log locked during teardown after assertions passed. The specific synthetic stack was identified by its Compose label and removed separately. The revised recovery tool uses per-project logs and does not redirect cleanup through the startup log.

The final image a50f74812b28 repeated the same checks successfully, including restart, restoration of the post-deletion backup and complete teardown of its disposable Compose stack. The archived test evidence identifies this image.
