# US-010 UI / adopted Dev-3 Service contract

Dev-2 WBS 2.2.1.2.2. Stacked on Service #64 `78d39f1acb19a1a681f06b1aeed29b9620e3248f`, which depends on DAO #62 `59707daadfbd3acd63e482601e03bcc3b25e9976`; main `b12f081`. [Dev-2 DTO ACK](https://github.com/ngocdg103/it3180-SE02/pull/62#issuecomment-7555923254) and [Service compatibility ACK](https://github.com/ngocdg103/it3180-SE02/pull/64#issuecomment-7556306638). Adopted Dev-3 ContributionService/ContributionResult byte-for-byte; no DAO/Service/Auth/RBAC implementation changes by Dev-2. Initial fake-Service proposal is superseded by the published Dev-3 contract.

## Adopted signatures

```java
ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign campaign);
ContributionResult<ContributionRepository.Recorded> record(Contribution contribution);
ContributionResult<List<ContributionCampaign>> listCampaigns();
ContributionResult<List<Contribution>> listContributions(String campaignCode);
```

Result fields: status/data/definitiveNoWrite/fieldErrors, statuses SUCCESS/VALIDATION_ERROR/DUPLICATE/NOT_FOUND/REQUEST_CONFLICT/DENIED/SYSTEM_ERROR. UI shows fixed safe messages, not exception text. SUCCESS means committed and returns the exact persisted payload; Recorded includes replayed and the original stored Contribution. definitiveNoWrite=true only after proven rollback/no write, never for an uncertain commit/transport error. It permits explicit new operation only if this logical operation has never had an unknown outcome. Later rejection of one retry cannot resolve an earlier uncertain commit. Service guards ACCOUNTANT writes, ADMIN/ACCOUNTANT reads and session-through-commit; Controller role visibility is not authoritative RBAC. UI tests use the adopted result constructor/factories without changing Dev-3 API.

## DTO/validation compatibility

Campaign code preserved case-sensitive ASCII `[A-Za-z0-9_-]{1,20}`, no trim/uppercase; name nonblank <=100 Unicode code points; valid start<=end. Contribution household nonblank <=20 (same length convention as DAO DTO), exact positive integer VND normalized scale0, max19 significant integer digits for DECIMAL(19,0) capacity (not a business cap); paidOn within campaign and <=Asia/Bangkok today; payer nonblank <=100 code points; note optional <=255, null distinct from empty via explicit checkbox. DatePicker typed input is parsed before DTO creation. UI reuses immutable DTO validation; Service remains authoritative, including FK/date/transaction/race checks.

## Retry and display invariants

Before first record dispatch, freeze UUID + full Contribution payload. While pending, form/campaign selection stays disabled; retry always sends the exact immutable object. Exceptions/null result/system failure/unknown response retain it. After ANY unknown outcome, no subsequent failure can enable a new UUID; only exact success/replay reconciles the operation. Before any unknown outcome, a proven no-write error permits an explicit new operation (never an automatic key reset). Replay upserts table by UUID. List reload replaces/deduplicates rows by UUID, campaign list by exact code. No update/cancel/refund flow.

Campaign creates have no UUID in #62: freeze code/payload and retry only that object; a duplicate cannot silently become success. Explicit list reconciliation clears pending campaign only for exact persisted equality. Do not invent a new campaign code after unknown outcome.

Pending payload/key survive component close/reopen/session replacement in an in-memory per-account store in the same process. UI clears visible PII on dispose/session change and restores drafts only for the same authenticated ACCOUNTANT. **Not durable across application/process restart**, and no cross-device recovery is claimed. Production integration must keep a single active contribution writer component per account; multi-window concurrent writers/restart recovery require a separately reviewed shared operation coordinator. No automatic retry or new UUID after process restart is claimed. No production navigation is registered here.

All Service calls run on worker Task; late responses are dropped after dispose/session identity replacement. No JDBC/transaction/DAO calls in Controller. The Service interface references existing Recorded as a return DTO only. Empty/read-failure states clear old rows. UI does not write audit or session.

## Integration gate

Dev-3 WBS 2.2.1.2.3 delivered Service #64 during this task. Integration adopted it unchanged, resolved only the two add/add proposal-contract files to exact upstream content, and added UI tests against the real implementation. Three UI→Service→DAO→MySQL cases now PASS within the 210-test final selection: create/read-back plus lost-response same-key replay (one row/one audit), ADMIN/RESIDENT/no-session boundaries, and audit-failure rollback. This is developer integration evidence, not PO acceptance. Keep Draft for dependency/review/PO gates; no production navigation or code merge performed by Dev-2.
