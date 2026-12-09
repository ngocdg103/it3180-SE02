# US-010 UI handoff — Dev-2 WBS 2.2.1.2.2

Code SHA `4a7dc0dfe8fe77749b6a008d1222aa271d61d40e`. Main `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8`; UI #63 stacks on Service #64 `78d39f1acb19a1a681f06b1aeed29b9620e3248f`, which stacks on DAO #62 `59707daadfbd3acd63e482601e03bcc3b25e9976`. Retarget main only after dependencies merge and diff/review are rechecked.

[DTO ACK on #62](https://github.com/ngocdg103/it3180-SE02/pull/62#issuecomment-7555923254); [Service compatibility ACK on #64](https://github.com/ngocdg103/it3180-SE02/pull/64#issuecomment-7556306638); [adopted contract](us010-ui-service-contract.md). When Dev-3 delivered Service during this task, it was merged preserving exact upstream Service/Result/Auth/RBAC source. Two add/add contract conflicts were resolved to upstream verbatim; only fake-Service tests adapted to the additional fieldErrors field/factories. No Service implementation, DAO, migration or owner tests modified by Dev-2. UI diff against #64 contains only Controller, UI tests and handoff/evidence.

## Delivered behavior / AC coverage

| AC | Developer evidence | Independent gate |
|---|---|---|
| 01 | Create campaign, record and both lists through async Service; real DB read-back/audit; upstream Service no-compulsory-debt assertions PASS | PO acceptance NOT RUN |
| 02 | Frozen UUID/payload before dispatch; unknown-outcome retry; later refusal cannot erase prior uncertainty; replay/list upsert by UUID; distinct successful operations get distinct keys; close/reopen same-process retention. Real lost-response-after-commit retry yields one DB row/one audit | PO independent failure/retry validation |
| 03 | Code/name/date/whole VND/Unicode payer/note boundaries, optional null vs empty, no edit/cancel; upstream DTO/Service invalid-date/reference cases PASS | Independent field/FK/date boundary acceptance |
| 04 | Role visibility plus direct real Service deny, stale-session result suppression, loading/double-click, safe errors/old-row clear. Real audit failure rolls back; Service unit/MySQL RBAC/session/transaction cases PASS | PO independent direct Service/session/rollback acceptance |

No production navigation, automatic merge, WBS change or US DONE claim. Controller contains no DAO/JDBC/transaction call. UI guard is not authoritative RBAC.

## Final verification

JDK17.0.17 / Maven3.9.9 / MySQL8.4.0 / Windows; Enforcer enabled. New isolated synthetic `bluemoon_us010_ui_1209_test`, explicit BLUEMOON_MYSQL_TEST=1, private DB config outside git.

```powershell
mvn '-Dtest=ContributionUiTest,ContributionUiMySqlIT,ContributionServiceTest,ContributionServiceMySqlIT,ContributionDAOTest,AuthServiceTest,AuthenticationContractTest,RoleBasedAuthorizationServiceTest,SessionAuditTrailTest,LoginUiTest,NoticeControllerTest,AppShellTest,ProductionNavigationTest' test
```

**210/210 PASS, 0 failures/errors/skips** on final source. Includes 12 fake-Service UI component cases, **3 real UI→Service→DAO→MySQL integration cases**, 7 upstream real Service/MySQL cases, 10 Service unit cases, 4 DTO/DAO unit cases and Auth/RBAC/audit/JavaFX regressions. No overlapping rerun is added into unique coverage. Developer integration PASS is not PO independent PASS or whole-system acceptance.

[Structured results](../test/evidence/us010-ui/results.json), [final integration log](../test/evidence/us010-ui/integration-final.txt), [initial integration attempt](../test/evidence/us010-ui/integration-initial.txt), [inspected screen](../test/evidence/us010-ui/screen.png). Screenshot 1100x850 inspected; controls readable, contribution table accessible by scroll. Diff-check and dry merge into main clean; ProductionModules equals main.

Historical component selection 178/178 and final UI rerun12/12 PASS overlap. Initial component read-exception test exposed stale rows; clearing before request fixed it. First integrated run's three real UI cases passed, but its shared fixture retained a proven-no-write draft between suites, contaminating later fake-Service cases; test cleanup now explicitly starts a new operation after proven no-write. No assertion was weakened or Service/DAO changed. Both failed logs are retained. Latest combined invocation above is the merge-review evidence; no full Maven/CI PASS claimed.

## Retry limitations and PO handoff

Service receives the exact original immutable Contribution on retry, including null-vs-empty note and normalized scale0 amount. Any prior unknown outcome prevents releasing that UUID on later errors. Campaign create uses immutable code/payload and exact list reconciliation; no automatic new code. Pending drafts survive component close/session replacement for the same authenticated ACCOUNTANT in process memory. **Not durable across process restart**, no cross-device retry/recovery claim. Production integration must preserve ownership of unresolved drafts and use one active writer component per account; broader recovery/multi-window coordination requires contract review.

PO can now independently test the four confirmed AC on this integrated code SHA and an isolated TEST DB: happy flow/read-back/no-debt/redacted audit, direct role/session boundaries, input/reference/date/storage edges, commit response loss with exact UUID retry (one row/audit), payload conflict, audit rollback, loading/double-submit/session races. Record actual input/expected/DB before-after/audit/SHA/environment and raw logs. PO verdict remains NOT RUN; #63 stays Draft for dependency/review/independent acceptance. Dev-3 owns Service/integration WBS 2.2.1.2.3 and production wiring; Dev-2 does not enable navigation or merge code.
