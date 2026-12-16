# US-021 production managed export — implementation handoff

Baseline: main `645d695be62802da323564b2f9d83a6cbe21b7fc` (#81 merged), architecture #83 `9cd6e3d1cda814e310da3ccb2558b7546f8705cf`. Owner remains Dev-2, WBS 2.4.5.2.1/.2.2/.2.3. This is an implementation review, not independent acceptance or permission to enable navigation. Historical old AC03 rejection remains FAIL. No older PR is merged by this branch.

## Deployment and credentials

JavaFX -> verified HTTPS -> **separate trusted server OS identity/process** (`com.bluemoon.export.backend.ExportServerMain`) -> private MySQL InnoDB schema. MySQL and backend are cohosted on a trusted host; provisioned identities are restricted to `127.0.0.1`. Desktop must not run under that OS identity, read its environment/secrets, or connect as an administrator. No cloud/server is provisioned by this change.

Backend keeps five independent credentials: runtime artifact writer, cleanup worker, auth-session writer, authoritative account reader/lockout updater, catalog source reader. Migration/admin credentials are used only by the provisioning operator and never the service. Desktop catalog identity has SELECT on source fee tables only, no managed-schema grant. Actual SHOW GRANTS and denied SELECT/INSERT/UPDATE/DELETE are recorded per MySQL run. Runtime cannot UPDATE/DELETE audit; worker cannot delete audit or requests. Append-only audit triggers defend against accidental mutation through other scoped identities; a DB administrator remains trusted.

Existing desktop credentials are environment/local config (`DatabaseConfig`), not hardcoded. Their installed values/grants cannot be certified by a TEST fixture. Before deployment, inventory and revoke/replace **every** old broad desktop grant, role and root credential; shipping the new identity alone does not remove an old bypass. Preserve grants needed by other accepted modules through separately reviewed table grants, never grant `*.*` or the managed schema. This is a deployment release gate.

`database/managed-export/schema.sql` creates only the new private store. `tools/managed-export/provision.py` creates new schema/users; it never drops an existing database or silently changes existing grants. Run as an authorized DB operator with `ME_ADMIN_USER`/`ME_ADMIN_PASSWORD`, explicit source/store names and a new `--secrets` path in an administrator-only directory outside Git. Production source must already have users and US005/US006 fee tables. `--test-fixture` is only for synthetic `_test` schemas. Do not copy the generated JSON or TEST certificates into the client/package/repository.

Backend environment: `ME_RUNTIME`, `ME_WORKER`, `ME_AUTH_STORE`, `ME_ACCOUNTS`, `ME_SOURCE`, each suffixed `_URL`, `_USER`, `_PASSWORD`; `ME_FINGERPRINT_KEY` (stable random >=32-byte Base64 secret), `ME_TLS_KEYSTORE` (PKCS12), `ME_TLS_PASSWORD`, optional `ME_BIND`/`ME_PORT` (default loopback:8443). Production URLs require `sslMode=VERIFY_IDENTITY`, trusted MySQL certificate/hostname and `useServerPrepStmts=true&useStreamLengthsInPrepStmts=true`. `ME_MYSQL_TEST=1` is an explicit isolated TEST-only bypass; do not set it in deployment. HTTPS uses TLS1.2/1.3 and client hostname/certificate verification; never use trust-all. Launch the separate main with the compiled application dependency classpath and JDK17, with secrets supplied by the server service manager. The JavaFX manual integration entry is `ManagedCatalogLogin`; it is deliberately absent from `ProductionModules`.

## Authentication and API

Backend verifies BCrypt against authoritative users, account status/lockout and ADMIN/ACCOUNTANT role. It issues a random 256-bit bearer, stores only its SHA256, and binds it to original login UUID, current credential stamp, server boot epoch and 8h server expiry. New login invalidates previous login. Every request checks current authoritative role/status/hash; commit and each chunk hold account/session read locks during the protected action. Logout/relogin, password/role change, expiry or process restart deny old payload. New login may resolve own redacted metadata, never adopt the old creator session. ADMIN can revoke foreign artifacts but cannot download them. UUID/fingerprint alone is never authority. A connection-owned backend lock prevents two service epochs from running simultaneously.

The client adapter publishes only the identity returned by HTTPS login; local session replacement immediately clears the bearer and schedules server revocation off FX. View close invalidates preview, not the account login. All network/source/encoding work is off FX; UI generation checks discard stale callbacks.

Protocol: `application/vnd.bluemoon.export-v1`, version 1, integer count followed by length-delimited UTF8 key/value fields (`ExportWire`); strict bounds, no Java object deserialization. Bearer in Authorization, never URL. Responses contain `outcome` plus allowlisted metadata. No actor/owner/role supplied by client is trusted.

| Method/path | Body/result |
|---|---|
| POST /session | username,password -> bearer + safe identity |
| DELETE /session | revoke bearer |
| POST /catalog/previews | date,kind,status -> preview token + bounded nine-column rows |
| DELETE /catalog/previews | invalidate current login preview |
| POST /exports | id,preview,codes,recipient,purpose,fingerprint -> receipt or UNKNOWN |
| GET /exports | last100 own request IDs/states |
| POST /exports/{uuid} | fingerprint (blank for authorized metadata lookup) -> durable state |
| GET /exports/{uuid}/content | authorized CSV with declared size, SHA256, transfer UUID |
| POST /exports/{uuid}/delivery | lease -> durable response-completion proof |
| DELETE /exports/{uuid} | confirmed=true -> audited delete |

Outcomes: SUCCESS, DENIED, VALIDATION_ERROR, NOT_FOUND, STALE_PREVIEW, BUSY, CAPACITY, UNKNOWN, CONFLICT, EXPIRED, SYSTEM_ERROR. HTTP maps respectively to 200,403,400,404,409,429,429,202,409,410,503. Safe generic error envelopes contain no SQL, credentials or payload. Creation SUCCESS means committed artifact, never “saved locally”. No static/public payload route, filesystem publisher or server-side caller path exists.

## Transactions, limits and recovery

One physical MySQL connection holds the named request lock from intent through commit. Persistent INTENT + STARTED reserves a create slot before source work. Source query is read-only repeatable-read, ORDER BY with LIMIT1001; >1000 rejects, no truncation. A canonical raw-cell snapshot digest avoids CSV-protection collisions. Count and encoding replay the same immutable bounded source rows; no later DB reread changes the export.

Exact measured bytes are atomically reserved under a global capacity-row lock, including pending reservations and committed payload still stored: <=4MiB/artifact, <=16MiB/actor, <=256MiB/store; 1 active create/actor, 8 globally. It does not reserve a worst-case4MiB for a smaller artifact. UTF8 encoder uses a 4KiB writer buffer; inserts and downloads use <=64KiB chunks. At most1000 validated rows are held, not an unbounded source result. No whole CSV buffer or public staging file is used. Eight full artifacts are32MiB of stored payload, not a claim about total heap.

Chunks + unique FEE_CATALOG_EXPORT/SUCCESS + COMMITTED + UTC committed/expiry are one InnoDB transaction. Before any bytes, gateway verifies owner/original-login, role, expiry, committed SUCCESS linkage and streamed digest/length. Failed/unknown insert or audit never publishes staging bytes. Download STARTED is durable before headers, account/session rechecked before each unsent chunk. Network buffers already sent cannot be revoked. Completion audit and OS save are separate; the client stages privately, checks size/digest and completion proof, then moves to an explicitly chosen nonexisting local file. Cancel/disconnect/audit-completion failure never claims local save.

Client fsyncs UUID + fingerprint + endpoint in a private local journal **before** create HTTP; no bearer/password/recipient/purpose/CSV is journalled. Server HMACs the request fingerprint with a stable backend-only key. Retry same UUID/fingerprint returns one receipt; different fingerprint conflicts. Ambiguous commit remains UNKNOWN. Resolver first acquires the same connection-owned request lock: an active writer cannot be called FAILED from a read miss. After physical connection end it resolves durable commit or fails abandoned work; an absent request is fenced by an atomic FAILED tombstone before terminal response, preventing a delayed create from republishing. Restart changes boot epoch; recovery never reauthorizes old bytes.

TTL is 24h from server UTC commit, denied by SQL independently of cleanup. Server-owned scheduler runs startup recovery/cleanup then on a fixed15min cadence without overlapping runs; cleanup batches32 expired requests, respects live one-minute download leases, deletes chunks and writes audit atomically. Audit and request ledger are never purged. Cleanup failure rolls back/retries; expiry alone does not free quota for bytes still stored. No dependency on a JavaFX window staying open.

JDBC connect5s/socket10s; HTTP request15s/response30s, bounded executor24 threads/32 queued requests, 8 download slots/2 concurrent login verifications. JDK17 internal HTTP timer properties are seconds in the tested runtime (`ServerImpl.getTimeMillis` multiplies by1000); reverify on a JDK change. MySQL tests use max_allowed_packet16MiB; every payload packet is <=64KiB plus SQL overhead. InnoDB transaction payload <=4MiB (plus chunk/audit/ledger overhead), no256MiB transaction. Physical indexes/redo/binlog/undo/expired data/audit growth exceed logical quota: deployment must monitor disk, retention and backup separately; no automatic audit retention policy is invented here.

## Reproduction and evidence

JDK17, Maven3.9.9, Connector/J from repository pom, PyMySQL1.1.2 provisioning, MySQL8.0.46 and8.4.0 in independent TEST datadirs/ports. `python tools/managed-export/run_tests.py --port <TEST-port> --label <new-label> --tools <local-tool-root> --scratch <new-private-directory>` provisions fresh random source/store and scoped users, TEST TLS, runs production classes, exports sanitized Surefire reports and SHOW GRANTS, then locks fixture users. Admin TEST connection is loopback; never point this harness at production. Credentials/env/certificates remain outside Git. Historical failed attempts are retained and are not acceptance PASS.

The old #82 Python packet-sequence failure was instrumented on a fresh TEST schema, not silently ignored: underlying MySQL ERR1159 / ER_NET_READ_INTERRUPTED during authentication, packet sequence1 versus expected2. Original scenario under tracemalloc failed at default connect_timeout10; changing only that TEST timeout to60 passed eight real4MiB commits; restoring10 and disabling only tracemalloc also passed. Diagnostic deliberately stops after that case, not a full-suite PASS. This supports handshake starvation under concurrent Python tracing/whole-payload processing; it does not prove an unrecorded historical stack. TEST timeout restored10. Java production concurrency tests use the unchanged default10. [MySQL error reference](https://dev.mysql.com/doc/mysql-errors/8.0/en/server-error-reference.html), [connect_timeout](https://dev.mysql.com/doc/refman/8.0/en/server-system-variables.html#sysvar_connect_timeout).

Final tested commit/tree, per-case mapping, counts and remaining release gates are recorded in the companion results report after the final integration run. Independent QA/PO must execute ME-T01..13 against this implementation and an installed OS/TLS/grant boundary. No navigation enablement, merge or US-021 DONE is authorized by developer tests.


## Manual QA launch

Build with JDK17 (`mvn test-compile`); supply the compiled application/dependency classpath. Launch backend as `com.bluemoon.export.backend.ExportServerMain` with only server environment/secrets. Launch the **separate** explicit acceptance application `com.bluemoon.views.ManagedExportAcceptanceMain` using OpenJFX17.0.18 platform modules (`--module-path <OpenJFX-module-directory> --add-modules javafx.controls,javafx.fxml`) and the application/dependency classpath. This does not modify the main app menu. Client environment is only `ME_API_ENDPOINT=https://<verified-host>:<port>` and `ME_CLIENT_JOURNAL=<private-user-directory>`; use the standard JVM truststore (or an explicitly trusted `javax.net.ssl.trustStore`) for the backend certificate. Client never receives server database environment or key material.

QA can login as ADMIN/ACCOUNTANT, preview filters, select rows, enter recipient/purpose, create, resolve, explicitly choose a nonexisting local download target, and delete. Relogin must show only old request metadata and deny old bytes. Canceling FileChooser does not delete the committed artifact or create another export. Closing the view invalidates preview; application logout/close revokes its session. For faults/capacity/crash reproduction use the isolated integration harness, not public fault endpoints; production API has none.

TTL boundary tests freeze the MySQL connection's own TEST `timestamp`, not the host/global clock, and extend only a synthetic session to isolate the24h payload boundary from the normal8h authentication expiry. Storage/delivery tests do not claim a normal session lives24h. Earlier fixture schemas and closed binlogs were removed after an observed TEST disk-full event; sanitized reports remain. Final run schemas are retained with generated identities locked. Logical256MiB store quota is not a bound on physical MySQL disk usage.
