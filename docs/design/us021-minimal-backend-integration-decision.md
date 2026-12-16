# US-021 minimal backend integration decision — proposed, 16/12/2026

**Verdict: BLOCKED for Sprint 2 production implementation/release.** The SQL
compatibility defect is reproducible and fixed in TEST prototype code. A minimum
integration design is now explicit, but no architecture/deployment approval is
recorded here. This document neither changes AC/WBS nor authorizes implementation.

Inputs: #78 `35215fdbd2cda8d68b0ec5f778884598700e3749`, #82
`1bea0a8a21bbb52a151455a30916b5245a6d0e25`, #81 proposed baseline
`edc92e47a1076f5c5dc757d4c41253234d5978b1` (still not CONFIRMED).
See [compatibility evidence](../verification/us021-mysql-compatibility.md).

## Process and credentials decision required

Proposed topology:

```text
JavaFX workstation (untrusted, holds opaque login/preview tokens only)
  -- authenticated HTTPS --> dedicated export backend process
       -- scoped JDBC --> private managed-export schema + read-only catalog source
       -- trusted auth authority --> login generation, role, expiry, revocation
       -- cleanup/reconciliation worker --> same ledger/locking protocol
Provisioning identity (separate, offline): migrations/grants, no desktop distribution
```

The **backend OS service process** alone holds artifact DB credentials, loaded
from the deployment secret store under a service identity that workstation users
cannot read/debug. A separate Java process under the same desktop OS user does
not provide this guarantee. Backend restart preserves server-issued login identity;
it must not reconstruct a trusted login from JavaFX Account/SessionContext or a
process-local nonce. Backend credentials and source-reader credentials must not
appear in JavaFX package, config, environment, diagnostic response, or logs.

Dedicated schema excludes all desktop grants/roles. No desktop FILE, privileged
routine, grant delegation or administrative bypass; network reachability to this
schema is backend-only. Keep managed audit append-only and inaccessible directly
to desktop. Existing legacy DB grants need a real deployment inventory; preventing
access to this schema alone does not secure legacy tables.

Evidence: #82's unmodified scoped/broad-grant counterexample is rerun on both
versions in this PR. Scoped desktop account receives 1142 for payload, audit,
ledger and sessions; broad SELECT permits a direct payload/SUCCESS read without
gateway authorization. This proves the database privilege mechanism, not the
absence of deployed desktop credentials. Deployed SHOW GRANTS, host identity,
secret ACL and network test remain mandatory before closing TF-01.

## Minimum gateway contract (proposal, no production routes implemented)

| API | Required behavior |
|---|---|
| `POST /catalog/previews` | Authenticated ADMIN/ACCOUNTANT; server-owned snapshot/opaque preview token bound to original login; bounded source and stale detection. Client sends filter only. |
| `POST /exports` | Client supplies stable request UUID, preview token, selected codes and validated metadata. Server derives owner/login/role, reserves quota, verifies fingerprint, returns committed receipt only after payload + SUCCESS commit. Pending/UNKNOWN returns pending status and same UUID. |
| `GET /exports/{uuid}` | Metadata-only durable reconciliation. Authenticate owner; return committed/pending/expired/failed/conflict without bytes or secrets. New login may reconcile metadata only, subject to #81 final policy. Absence after a nonblocking read is not terminal failure. |
| `GET /exports/{uuid}/content` | Original owner **and original login**, current RBAC/session, committed payload, matching SUCCESS/digest, unexpired TTL, DOWNLOAD_STARTED committed before first byte; bounded transfer and per-chunk revocation. UUID alone conveys no authority. |
| `DELETE /exports/{uuid}` / admin revoke command | Needed for proposed ME-T10: owner delete/admin revoke, audited transaction, stop future chunks, preserve ledger and creation/download audit. Final route/permission policy requires baseline approval. |
| logout/revoke integration | Trusted auth authority invalidates original login server-side, independent of JavaFX closing a window or clearing a local object. |

Suggested response mapping: 201 committed creation receipt, 202 pending, 409 UUID
fingerprint conflict/stale preview, 413 row/byte excess, 429 admission busy, 401/403
authentication/role denial. Owner-scoped 404/410 policy must avoid foreign-existence
disclosure. No response claims successful local saving. Request fingerprint covers
normalized filter, codes, selected snapshot/digest and business-significant metadata;
payload digest alone from #82 is insufficient for final business idempotency.

## Bounded memory proposal

Use immutable **64KiB DB chunks**, at most 64 chunks/4MiB, plus a committed
descriptor. This is new code/schema, not an implemented feature. Query at most
1001 source rows (1001 means reject), with bounded field lengths and forward-only
cursor. Do not first construct an unbounded List/String/byte array. Apply existing
nine-column CSV rules/formula protection incrementally, update SHA-256, reject the
1001st row or byte 4194305 before SUCCESS; never truncate.

Admission reserves a conservative 4MiB and one slot atomically. One create
transaction locks its ledger row, inserts bounded chunks and descriptor, settles
reservation to actual size, and appends SUCCESS on the **same JDBC connection**.
On rollback no chunks/descriptor/SUCCESS are visible. Global lock must remain a
short admission/settlement lock, not be held during source encoding. Choose one
consistent locking order for admission, settlement, delete and cleanup. The
prototype's serialized capacity-row approach needs adaptation and deadlock tests
before using it with this new transaction design.

Before any download bytes, stream-validate committed chunk count, total length
and digest under a consistent read, then append DOWNLOAD_STARTED. Serve immutable
chunks using a bounded query/cursor and fixed buffer, checking auth/revocation and
expiry immediately before each chunk. Never use getBytes on a 4MiB row, automatic
unbounded HTTP queues, full-response caching or defensive full-payload clones.
Bound active downloads separately from 8 creates (proposed 8 downloads, requires
Lead capacity approval); apply socket deadlines/backpressure/cancel. A short
DB-backed download lease pins payload against cleanup during validation/transfer;
leases do not override TTL or session denial. Revocation stops unsent application
chunks; bytes already sent or queued in transport cannot be reclaimed.

At most 8*64KiB = 512KiB application chunk storage per phase if one chunk per
worker, plus encoder, JDBC/HTTP/TLS buffers and source rows. This is a design
budget, **not measured heap**. Test RSS/heap under eight independent encoders and
downloads, cancellation and slow consumers; choose a hard process memory budget
with Lead. #82 measured ~132MiB Python allocations for eight buffered commits;
it does not qualify this Java streaming design or imply that 32MiB raw payload is
the service's total memory.

## Reuse versus mandatory new work

| Existing evidence/code | Reuse decision and gap |
|---|---|
| #78 catalog DTO/query/CSV behavior and stale tests | Reuse rules and regression fixtures after dependency gates; current list/byte-array serialization must gain bounded streaming. Existing production filesystem exporter remains disabled. |
| #78 transaction/fault checkpoints/UUID reconciliation tests | Reuse protocol assertions and crash harness; backend auth replaces static SessionContext/process nonce; common JDBC transaction must include chunk schema and canonical request fingerprint. |
| #82 capacity row, durable RESERVED ledger, actor/global counters | Reuse algorithm/invariants and race scenarios; Python is TEST code, not a drop-in Java module. Need transactional Java implementation, chunk-settlement lock ordering, crash fencing and reconciliation tests. |
| #82 TTL/cleanup | Reuse server UTC expiry predicate and preserve-audit/ledger rule. Need download pinning, deletion audit, failure/retry tests and bounded batches. No existing scheduler to reuse. |
| #82 UNKNOWN | Durable reservations avoid false release. Need worker identity/fencing and operator workflow; do not reclaim on lease timeout/read-miss alone. |
| Existing JVM session/RBAC | No trusted remote auth boundary to reuse. Need server-issued login/revocation authority and desktop token adapter. Legacy local authorization may remain UI feedback only. |

UNKNOWN recovery must reconnect with the original UUID, acquire the request's
serialization lock/ledger row (or return pending while another transaction holds
it), and verify descriptor + exact SUCCESS + digest before committed resolution.
For RESERVED, establish that the previous transaction/worker cannot still commit;
then resume using a fenced worker generation or mark known rollback/FAILED and
release reservations in an audited transaction. Preserve all request fingerprints.
No automatic new UUID, public CSV, audit deletion or retry of an unresolved key
as a fresh creation. Provision a reconciliation command/status and alert for stuck
reservations; crashing a backend must not strand capacity silently.

Cleanup runs **every 15 minutes**, worker-owned and monitored, using server UTC,
small ordered batches and the same state/lease protocol. Payload expiry denies
download at 24h even if scheduler is late or broken. Cleanup physically frees
payload quota only after delete commits; it retains audit/ledger. Timer ownership,
multi-instance job exclusion, stuck-job alerts, cleanup audit and ledger/audit
retention remain decisions/new implementation.

## Estimated scope / WBS ownership (proposal only)

Counts describe logical files; no backend implementation is added by this PR.
US-021 ownership remains Dev-2, including DAO/UI/integration; do not assign a new
backend server task to Dev-3 or silently expand WBS.

| Module | Proposed files | Owner / dependency |
|---|---:|---|
| Standalone backend bootstrap/config, HTTP routes/DTO codec/errors | 5 new Java + 1 module POM | Dev-2 integration `2.4.5.2.3`, conditional on Lead approving this deployment scope; HTTP/JSON/TLS component choice unapproved. |
| Trusted session/RBAC/revocation adapter | 2 new Java | Dev-2 `.2.3`; requires approved server auth authority/API. No such adapter is currently proven. |
| Managed ledger/chunk store, admission, transfer, reconciliation, cleanup/scheduling | 7 new Java | Dev-2 `.2.3`; builds on prototype invariants, new shared-transaction/worker tests required. |
| Managed schema + least-privilege provisioning | 2 SQL | Dev-2 DAO `.2.1` / integration `.2.3`; separate migration identity, approved audit contract. |
| Bounded catalog/CSV and desktop HTTP gateway/UI | 4 modified Java | Dev-2 DAO `.2.1`, UI `.2.2`, integration `.2.3`; #75/#78 dependencies and final baseline. |
| Deployment config/service identity, secrets/network/TLS/job runbook | 3 config/runbook files | Lead must approve topology and operator ownership; unassigned infrastructure dependency, not a WBS change. |
| Security/streaming/quota/recovery/cleanup + UI/CSV tests | 8 test/harness files | Dev-2 implementation evidence `.2.3`; independent QA `2.4.5.3.1`, fixes Dev-1 `.3.2`, PO `2.4.5.4.1`. |

Estimate: **21 implementation/build/schema files (17 new, 4 modified), 3 deployment
files, 8 test/harness files = about 32 files** across backend, persistence,
desktop and deployment/test modules. HTTP/auth library choice may change count;
no deadline or architecture approval is implied. Existing JDK17/Connector-J are
available; HTTP/JSON/TLS/auth dependencies, packaging and credentials distribution
are new integration decisions. No production backend is built in this PR.

## Lead decision

Compatibility alone no longer justifies a MySQL-8.0-specific blocker after this
fix. Production remains BLOCKED until Lead approves architecture/resource/operator
scope and official baseline, trusted auth and transport are available, deployed
grants/identity isolation are demonstrated, and the listed code is implemented
and passes independent QA/PO ME-T01..13 plus affected catalog regressions on exact
HEAD. If those prerequisites cannot be approved within Sprint 2 scope, keep
US-021 BLOCKED. Do not merge #81/#75/#78, enable navigation, or mark DONE based on
these prototype runs.
