# US-021 AC03 — Lead-authorized managed export prototype

**Direction approved by Lead in this task; prototype for technical review only.**
Lead selected Service-controlled artifact storage/gateway, with artifact/state/
SUCCESS in one DB transaction. Lead also explicitly required identifying changes
to confirmed business behavior before changing production contract. Accordingly
this executable implementation lives in `src/test/java` only, uses a TEST-only
table and is not wired to the existing Service/controller/navigation. The live
#78 filesystem implementation still fails AC03. SRS/AC/RTM are unchanged.

See [the original failure and two-resource counterexamples](us021-ac03-publication-decision.md)
and [new evidence](../verification/us021-managed-export-prototype-evidence.md).

## Transaction boundary and publication meaning

Prototype publication means **a committed, immutable CSV artifact is available
through the guarded gateway**, not that a user-selected local file was saved.
An existing SUCCESS is not reused to claim a later download/local save succeeded.

```mermaid
flowchart LR
  P[Preview token / confirmed selection] --> V[RBAC + session + source revalidation]
  V --> I[Durable STARTED intent]
  I --> T[InnoDB transaction: artifact bytes + COMMITTED state + SUCCESS]
  T -->|rollback / crash before commit| N[No downloadable artifact / no SUCCESS]
  T -->|single DB commit| C[Artifact and SUCCESS visible together]
  C --> G[Gateway: role + original login + COMMITTED + SUCCESS + digest]
  G --> B[Return bounded CSV bytes]
```

`STARTED` is a separately durable, redacted intent. The artifact insert and
`AuditLogDAO.insert(SUCCESS, phase=COMMITTED)` use the **same JDBC connection and
InnoDB transaction**. The COMMITTED value is invisible to read-committed clients
until that transaction commits. No filesystem API, path or temporary CSV is
used by the prototype. Existing audit tables/triggers remain unchanged.

Immediately before commit the original session/token is checked under the same
local session monitor used by logout. A separate gateway connection explicitly
uses READ_COMMITTED, requires COMMITTED plus the corresponding SUCCESS row, and
checks the session again immediately before returning any data. Download checks
the stored digest/byte count and returns defensive byte-array copies.

There is no joint DB/filesystem transaction claim: this design removes filesystem
publication from the transactional boundary instead of pretending to enlist it.

## Executable API

Implementation: `ManagedFeeCatalogExportPrototype` (test source, not shipped).

| Operation | Input | Output / guarantees |
|---|---|---|
| preview | Existing confirmed Filter | Opaque UUID + immutable snapshot, bound to the current staff login; newer preview invalidates older responses |
| export | request UUID, preview UUID, explicit codes, validated recipient/purpose | Receipt only after commit acknowledged. No target path. Snapshot revalidated once; same exact CSV serializer/columns/price rules |
| resolve | Known request UUID | Reads actual committed state after request lock. Receipt only for original session and committed artifact+SUCCESS. Unknown/in-progress intent is SYSTEM_ERROR, not a claim of rollback |
| download | Known request UUID | CSV bytes only for original actor/login, COMMITTED state and matching SUCCESS/digest. No data on DENIED/NOT_FOUND/SYSTEM_ERROR |

ADMIN/ACCOUNTANT only, before JDBC/repository access. RESIDENT/no session denied.
Request UUIDs are idempotency keys, not authorization. The session key includes a
random process nonce plus the login generation, so restarted processes cannot
accidentally reuse a prior process's numeric session id. Recipient/purpose remain
confirmation-only and are not persisted in artifact/audit.

No HTTP endpoint is implemented. A future adapter could return an attachment
response with UTF-8 CSV bytes and a generic filename; routing, download confirmation
and local-save UX need the business decision below. Current FileChooser is untouched.

## Failure, uncertainty and recovery rules

| Boundary | Durable state | Gateway/result |
|---|---|---|
| Audit SUCCESS insert or artifact insert fails | Main transaction rolls back both | SYSTEM_ERROR; no artifact/SUCCESS; FAILED attempted only after known rollback |
| Exception/timeout before commit | No committed artifact/SUCCESS | No bytes; durable STARTED may remain unresolved if terminal audit cannot be written |
| Process halts after STARTED or during artifact/SUCCESS transaction | MySQL connection loss rolls back uncommitted work | STARTED only; no public bytes/SUCCESS |
| Commit refused or reply lost | Caller cannot infer the outcome | Export returns SYSTEM_ERROR. Resolve actual state; never fabricate SUCCESS or FAILED |
| Commit actually completed before reply loss/crash | Artifact and SUCCESS durable together | Same-session gateway can read only after checking committed state; a new process/login cannot inherit the old capability |
| Download/read fault or session revocation before data return | Previously committed artifact remains valid | No response bytes, no delivery SUCCESS. Artifact SUCCESS remains truthful about artifact commit |

Tests halt real child JVMs at AFTER_STARTED, AFTER_ARTIFACT, AFTER_SUCCESS,
BEFORE_COMMIT and AFTER_COMMIT. Recovery in a new process observes durable state;
it does not publish an orphan file or blindly retry. Download under the new
process session is denied/not found. Re-authenticated access to old artifacts is
intentionally not invented; it requires a defined PO policy.

The prototype does not automatically convert unresolved STARTED to FAILED, infer
rollback from a missing immediate read, erase an audit row or adopt that request
id as a fresh attempt. Known FAILED ids are rejected; unresolved ids require
diagnosis. A lost response after a confirmed commit can be resolved and retried
idempotently without creating a second artifact/SUCCESS. Two concurrent instances
are serialized using a per-request MySQL advisory lock and a unique request id.
Payload fingerprint mismatches are rejected. Lock wait2s is a prototype setting,
not a confirmed business SLA.

## Limits, cleanup and deployment assessment

- Prototype parameter:4 MiB artifact cap in tests; constructor refuses above
  16,000,000 bytes because the TEST store uses MEDIUMBLOB. This is not an approved
  product limit. Oversize returns validation error before artifact/SUCCESS.
- Serialization/download currently buffer in memory; defensive copies and JDBC
  buffers multiply memory use. Row counts/source DAO buffering are not globally
  bounded by the byte cap before serialization. Production needs agreed row/byte
  limits, bounded encoding/read streaming, concurrency/backpressure and DB quota.
- Large artifact and SUCCESS are one transaction, increasing redo/binlog and
  commit latency. Validate max_allowed_packet, packet/LOB/transaction size and
  connection timeouts on deployment; physical disk exhaustion/power loss and
  large-volume throughput are not certified by these tests.
- No retention duration, automatic purge or artifact retry policy is invented.
  TEST rows remain for inspection. Production needs ownership, quota, TTL/expiry,
  deletion authorization and audit of cleanup; append-only audit must survive
  artifact expiry and accurately describe historical creation, not perpetual
  availability. The prototype implements no cleanup/purge API.
- Downloads are bounded byte responses, not resumable streams. Disconnect during
  a future HTTP transfer cannot be called a successful local save; delivery audit
  requires separate, honest semantics. Bytes already returned cannot be revoked.
- Test JDBC credentials can directly inspect the store. Real gateway-only access
  needs a backend/service identity with DB credentials unavailable to desktop
  users and no raw table/file access. A same-process Java class and owner-only
  folder are not a security boundary against the same OS account/admin.

## AC01–AC04 mapping and decisions still needed

| AC | Preserved technical behavior | Production decision |
|---|---|---|
| AC01 | Same DAO snapshot, selection, exact9 CSV columns, BigDecimal/date/marker rules and bytes; business tables unchanged | Does "export CSV" mean creating a downloadable artifact, and is optional local saving a separate delivery? |
| AC02 | Existing validation plus stale/token/selection checks; immutable request id/fingerprint and idempotency | Confirm capacity errors/limits and user-facing resolve/retry UX |
| AC03 | Artifact/state/SUCCESS commit together; gateway role/session/status/digest; no FS path/public copy; strict no bytes on audit failure | Confirm artifact-availability audit semantics and actual backend isolation/access/expiry model |
| AC04 | API rejects direct FX JDBC calls and has explicit error/empty results; existing UI tests unchanged | Existing confirmed "choose a local save location" UX is not implemented by this gateway; needs PO/Lead choice before replacing controller contract |

The SRS explicitly says local destination selection. Lead approved evaluating the
new direction, not editing that requirement. Therefore do not promote this
prototype or claim full AC03/US-021 acceptance yet. PO/Lead must decide the export
boundary, local save behavior, audit meaning, session/relogin access, capacity and
retention. QA can independently retest the prototype transaction/security paths
now; PO retests the product AC after those decisions and real integration.
