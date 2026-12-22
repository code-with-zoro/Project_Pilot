# Change risk reports

An owner requests analysis with POST /api/v1/projects/{id}/impact-analysis. The server freezes the file revision, latest two stored snapshots, project knowledge, recent reviews and extension edges under repeatable read. The optional reviewId points to a completed review for this exact snapshot if one existed at capture. The impact queue runs independently of automatic code review. Selected embeddings may be used for document retrieval. Chat reasoning requires explicit opt-in.

```json
{"fileId":"00000000-0000-4000-8000-000000000001","maxDepth":3,"maxEdges":100,"aiReasoning":false}
```

Poll GET /api/v1/impact-analysis/{id}. Check state, evidence.partial, evidence.limitations, result.reasoningStatus and result.rejected before presenting findings. A successful static pass can coexist with unavailable AI or documentation. The server never compiles or executes uploaded code.

## Worked example

The riskEvolution test starts with `class A { public void pay() {} }` in src/Hello.java. The next revision contains `class A {}`. The following excerpt illustrates the static result with generated identifiers and other fields omitted.

```json
{
  "revision":2,
  "changedFile":"src/Hello.java",
  "symbol":"A.pay()",
  "title":"Previous callable is absent",
  "category":"BREAKING_API",
  "severity":"HIGH",
  "confidence":"MODERATE",
  "evidenceClassification":"EVIDENCE_SUPPORTED",
  "evidence":{"side":"before","revision":1,"line":1,"excerpt":"public void pay()"},
  "affected":[],
  "triggeringConditions":"Existing code still uses the previous contract",
  "potentialConsequences":"Dependent code may fail to compile or link.",
  "mitigation":"Preserve an adapter or migrate affected callers together.",
  "verificationStatus":"UNVERIFIED"
}
```

JavaParser compares declarations by enclosing type, method name and argument types. An overload can disappear independently of its neighbors. Declarations are normalized by the parser. The second rule checks for disappearing @Transactional text in a bounded diff. It can miss qualified annotations, detect comments or overlook an enclosing transaction. A missing method can have a compatible replacement. Neither rule proves a regression.

Incoming edges carry an origin symbol, source event and revision when available. Traversal stops at missing caller identity, unsynchronized files, cycles or budgets. A finding includes at most 25 exact-origin paths. Depth one is direct. Larger depths are indirect. A controller, repository, consumer, implementation, configuration or test relationship depends on supplied metadata. For example, a client could report a CALL edge from A.pay() to Order.java with caller Order.submit() and a TEST edge from Order.submit() to OrderTest.java. This would support the path A.java → Order.java → OrderTest.java. It would say nothing about whether the test fails. No compiler, Spring wiring resolver or independent inventory attestation is present.

## Classification and evidence

Static declaration changes use HIGH for public declarations and MEDIUM for other included declarations. Transaction changes use HIGH with LOW confidence. Scope-sensitive severity still needs evaluation. AI may propose CRITICAL, HIGH, MEDIUM, LOW or INFORMATIONAL with LOW confidence. No confidence value is calibrated. VERIFIED is reserved for independent checks. No current rule emits it. EVIDENCE_SUPPORTED links a structural observation, POTENTIAL marks a hypothesis and UNVERIFIED indicates missing proof.

The model categories are LOGIC, RUNTIME_EXCEPTION, COMPILATION, BREAKING_API, DATA_INCONSISTENCY, TRANSACTION, AUTHENTICATION, AUTHORIZATION, DATA_EXPOSURE, CONCURRENCY, RACE_CONDITION, DEADLOCK, RESOURCE_LEAK, PERFORMANCE, DEPENDENCY_INCOMPATIBILITY, EVENT_CONSISTENCY, BACKWARD_COMPATIBILITY, CONFIGURATION and TEST_REGRESSION. Enum coverage is separate from detection quality. Model output must include a unique exact excerpt from the supplied diff and an eligible changed symbol or <file>. A citation must match a supplied chunk and quotation. QUOTE_ONLY_UNVERIFIED leaves relevance undecided.

## Evolution

Use the following routes under /api/v1/projects/{project}/risks with the account JWT.

| Operation | Interpretation |
|---|---|
| GET ?fileId=…&symbol=A.pay()&revision=2&severity=HIGH&category=BREAKING_API&page=0 | Optional filters. Newest 50 records per page |
| GET /summary | Historical reports, distinct identities and decisions grouped by category and severity |
| GET /compare?fileId=…&from=2&to=3 | Two retained snapshot revisions of one file. Optional symbol filter |
| PUT /{riskId}/resolution?revision=3 | Explicit developer decision referencing a later retained snapshot. Returns 204 |

Identity combines file ID, symbol, category and the rule anchor or trimmed AI excerpt. Editing a quote, changing symbol IDs or deleting history can break continuity. The first observed occurrence is NEWLY_INTRODUCED. A match at both endpoints is STILL_PRESENT. Earlier history can yield PREVIOUSLY_EXISTING. A missing finding remains NO_LONGER_ASSESSABLE. In the example, restoring pay at revision 3 required an explicit developer decision for RESOLVED. Removing it again at revision 4 produced REINTRODUCED. Decisions express developer judgment. A count across reports is not a security score.
