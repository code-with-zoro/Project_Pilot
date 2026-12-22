# Project Pilot and Ppilot V2 final audit

**Decision — hold production approval.** The functional checks support continued educational testing with non-confidential data. Outstanding dependency findings require remediation or a documented applicability decision. Neither Marketplace publication nor a production deployment was performed.

## What was tested

Windows, JDK 21.0.9, Maven 3.9.11, VS Code isolated profile, Edge, Docker Desktop. Local working trees based on fb062fa (Project Pilot) and 3e16f43 (extension). These commits alone do not reproduce uncommitted changes. The VSIX SHA-256 is 9ee83ad4ee464aa5b1eb8d83e9c51ab8555d9ab64e6462cae9e8ac4f551a8f4e. Fresh candidate JAR SHA-256 is B11A566C9F7E94AA93D173BEEBDC4A9822129ECEDB4536841BE2600815B179C0.

| Check | Result | Evidence |
|---|---|---|
| Java | 26 unit and 34 integration passed, zero skipped | final-java.log, Maven offline verify, including intake, hosted adapters, document reader, guardrails, hardening and intelligence |
| Workbench | 14 component tests passed, TypeScript and Vite production build succeeded | target/final-ui.log and target/final-build.log |
| Browser | Both scenarios passed together in 40.8 s (target/final-browser/combined.log) | Session history, project isolation, reload and credential omission used intercepted responses. The live scenario covered providers, review summary, impact, opening line 2 on revision 1, chat, theme, resizing, panel controls, comparison, document priority, PDF ingestion, project switching, revocation and erasure. |
| Extension source | 16 tests passed | final-tests.log in extension folder. Socket tests include disabled sync, queue, cancellation, filtering and retries. Some editor events are simulated. |
| VSIX | Installed and activated | Fresh VS Code profile. Two roots, rule edit and removal, preview launch, disabled manual sync, real Git deleted-line canary blocked and allowed HTTP control delivered. No drift in compared packaged files. Light and dark webview checks used a simulated message bridge. |
| Extension client and server | Passed | Real V2 client and disposable server. Handshake, heartbeat, re-pair, two accepted updates with stable ID and prior revision, graph, two completed reviews, Java rename, TS sync, Node save, Python manual and deletion. |
| API | Passed | target/final-browser/contract.log. 72 documented operations inventoried, anonymous access checks, concurrent accounts and ownership, review delivery, chat history, streaming, citations, large files and paged revision recovery. Inventory count does not imply 72 complete business workflows. |

Initial browser automation expected visible content under two collapsed reviews and a retired evidence control. The updated frontend/tests/workbench.pw.ts opens both summaries, verifies the selected file, revision and line, and restores Explorer and Chat after the focus change. No product logic was changed. Maven clean stopped at target/benchmark. Maven verify passed without clean. The deployed test JAR was built separately from a new source copy with only the fresh UI assets. Flyway reached version 16. This was a disposable four-service deployment with local candidate base images, not a rebuild of the all-in-one distribution.

## Dependency and privacy findings

See FINAL-AUDIT-FINDINGS.csv for package-level rows. Trivy 0.77.0 used the local December 13, 2026 database. Counts are scanner findings, not proven reachable defects. Scanning covered candidate images and both npm lockfiles. Repeat with refreshed databases and exact release artifacts before distribution.

| Target | Critical | High | Medium | Low | Unknown |
|---|---:|---:|---:|---:|---:|
| Backend including JAR | 2 | 0 | 1 | 0 | 0 |
| PostgreSQL/pgvector | 1 | 65 | 107 | 148 | 25 |
| RabbitMQ and Redis OS packages | 0 | 0 | 0 | 0 | 0 |
| Frontend npm | 0 | 0 | 0 | 0 | 0 |
| Extension npm including development | 0 | 0 | 1 | 0 | 0 |

1. Review Spring 6.2.19 first. Trivy flagged [CVE-2026-47884](https://spring.io/security/cve-2026-47884/), [CVE-2026-47890](https://spring.io/security/cve-2026-47890/) and [CVE-2026-59281](https://spring.io/security/cve-2026-59281/). The first two involve XSLT view rendering and streamed view fragments. The reviewed code uses structured SSE data and no explicit XsltView or FragmentsRendering use was found. Preserve the findings until applicability is confirmed. Update through a compatible supported Spring Boot dependency set and repeat the API and streaming tests.
2. PostgreSQL has 346 package matches across 145 identifiers, including [libxml2 CVE-2026-6653](https://security-tracker.debian.org/tracker/CVE-2026-6653). The cached report listed no fixed package versions. Check vendor backports, test an updated pgvector base and rehearse restore before replacing a database image.
3. Extension semver 7.8.5 is dev-only. The VSIX inventory contained no semver module. Update the lockfile to a compatible patched version and rerun npm audit and packaging. [Advisory](https://github.com/advisories/GHSA-rfgr-cjwv-66j6).
4. The browser stores a refresh token in sessionStorage, readable by same-origin scripts. Keep strict script controls and evaluate an HttpOnly cookie design with corresponding CSRF protection. The test confirmed provider key omission from restored form drafts.
5. Exclusions cannot retract prior transfers. Secret detection and reference matching remain heuristic. The extension's inventory is bounded and historical data requires separate retention handling. Local receivers can forward allowed content to selected hosted providers.

## Coverage limits

Synthetic providers exercised model integration without billing or sending project data to a hosted model. The live client and installed extension were tested separately. Manual pairing dialogs, all requested connection entry points, upgrade of a real profile, cross-platform operation, full graph UI interaction, disaster recovery and sustained load were not certified. There was no penetration test. No dependency upgrades were applied.

