# US-010 UI handoff — Dev-2 WBS 2.2.1.2.2

Main `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8`; DAO PR #62 `59707daadfbd3acd63e482601e03bcc3b25e9976`. Code `fac209455cadab062ed6c8794f3caf54c97ddf16`. UI branch is stacked on that exact DAO head; PR base is `feature/us010-dao-implementation` so the UI diff excludes Dev-1 code. No DAO/test/schema changes. Retarget main only after #62 merge and recheck diff/dependencies.

[Dev-2 DTO ACK](https://github.com/ngocdg103/it3180-SE02/pull/62#issuecomment-7555923254); [proposed Service contract and exact signatures](us010-ui-service-contract.md). Dev-3 Service ACK/implementation still **PENDING**, not presumed. New Service files are interface/result contract only; no Service implementation or production registration.

## Scope / AC component coverage

| AC | UI component evidence | Remaining integration/acceptance |
|---|---|---|
| 01 | Create campaign; record contribution; campaign/contribution lists; ACCOUNTANT writes, ADMIN reads; async requests and committed-result display | Real Service/DAO read-back, atomic audit and no compulsory debt; PO independent verification |
| 02 | UUID + payload frozen before dispatch; same-key retry after unknown outcome; later definite failure cannot release an earlier unknown operation; replay upsert/list dedup; new legitimate payment gets new key after confirmed success; pending survives close/reopen same process | Real uncertain-commit/idempotency replay through Service/DAO and shared session guards |
| 03 | Preserved case code, whole positive VND/storage overflow, campaign/payment dates, name/payer/note Unicode bounds, optional null-vs-empty note; no edit/cancel | Authoritative Service mapping, FK/stale/date races and database behavior |
| 04 | Role action visibility/no-session UI guard, loading/double-submit, stale-session callbacks, safe error text and old-row clearing | Direct Service role/session denial and transaction/audit rollback; UI guard alone is not RBAC acceptance |

No US-010 AC is claimed fully integrated or PO PASS. No code merge, WBS ownership change, production enablement or US DONE claim. All calls are off FX; Controller has no DAO/JDBC/transaction access.

## Test evidence

Java17.0.17 / Maven3.9.9 / Windows; Enforcer enabled. No DB is needed for injected fake-Service UI tests.

```powershell
mvn '-Dtest=ContributionUiTest,ContributionDAOTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest,LoginUiTest,NoticeControllerTest,AppShellTest,ProductionNavigationTest' test
# After final label/loading text adjustment:
mvn '-Dtest=ContributionUiTest' test
```

First final selection **178/178 PASS**, zero failures/errors/skips; includes 12 new UI cases and unchanged DAO DTO/Auth/RBAC/audit/JavaFX regressions. After visual review found compressed campaign date labels and completed-load message still showing loading text, layout/status text were corrected and **12/12 UI PASS** rerun on final source. These reruns overlap; do not sum them as unique test coverage. The earlier initial run found stale rows on Service read exception, fixed by clearing before dispatch; failed log is preserved. No full Maven or CI PASS claimed.

[Structured counts](../test/evidence/us010-ui/results.json), [regression log](../test/evidence/us010-ui/regression.txt), [final UI log](../test/evidence/us010-ui/final-ui.txt), [initial log](../test/evidence/us010-ui/initial.txt), [render](../test/evidence/us010-ui/screen.png). Render 1100x850 visually inspected; all form actions are readable and the contribution table is accessible by scroll.

Diff-check and dry merge into main are clean. DAO dependency remains exact expected #62 head. No real US-010 Service was delivered/connected during this task: integration tests are **NOT RUN**, not fake-Service PASS relabeled as integration.

## Dev-3 and PO handoff

Dev-3 owns 2.2.1.2.3: ACK/amend signatures before wiring, authoritative roles/validation, READ_COMMITTED connection ownership, SessionAuditTrail on same transaction, stale-session handling and commit/rollback uncertainty. Return committed Recorded with original payload/replay; do not report SYSTEM_ERROR as known no-write without proof. After unknown outcome, keep UUID/payload for reconciliation. Campaign unknown outcome retries exact code/payload or reads back exact immutable equality; no automatic replacement code.

Draft storage is per-account in process memory, survives component close/reopen/session replacement and restores only for authenticated ACCOUNTANT. It is not durable across process restart; no cross-device recovery or restart retry safety is claimed. Production wiring must preserve pending operations and use one active writer component per account; broader recovery/multi-window coordination requires contract review. No production navigation added here.

PO can prepare four AC acceptance from this component evidence. Once Dev-3 hands off a real integrated SHA, run create/record/read-back, no-debt audit, validation/FK/boundary, direct Service role/session denial, forced uncertain commit then same-UUID replay (one row/one audit), explicit retry conflict, rollback and loading/UI/session races on an isolated TEST database. Preserve initial attempts/results, actor, SHA, DB/Java/MySQL versions and raw logs. Independent acceptance remains NOT RUN until that handoff.
