# US-010 UI / proposed Service contract

Dev-2 WBS 2.2.1.2.2. Stacked on #62 exact `59707daadfbd3acd63e482601e03bcc3b25e9976`, main `b12f081`. [Dev-2 DTO ACK on #62](https://github.com/ngocdg103/it3180-SE02/pull/62#issuecomment-7555923254). DAO is unchanged. Public ContributionService/ContributionResult are proposed interfaces/DTO only; **Dev-3 ACK and implementation are pending**.

## Signatures for Dev-3

```java
ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign campaign);
ContributionResult<ContributionRepository.Recorded> record(Contribution contribution);
ContributionResult<List<ContributionCampaign>> listCampaigns();
ContributionResult<List<Contribution>> listContributions(String campaignCode);
```

Result statuses SUCCESS/VALIDATION_ERROR/DUPLICATE/NOT_FOUND/REQUEST_CONFLICT/DENIED/SYSTEM_ERROR. No unsafe exception text is displayed. SUCCESS means committed and returns the exact persisted payload; Recorded includes replayed and the original stored Contribution. definitiveNoWrite=true only after proven rollback/no write, never for an uncertain commit/transport error. It permits explicit new operation only if this logical operation has never had an unknown outcome. Later rejection of one retry cannot resolve an earlier uncertain commit. Service must guard ACCOUNTANT writes, ADMIN/ACCOUNTANT reads, RESIDENT/no session denied before all DAO access and retain valid session through audit/commit. Controller role visibility is not authoritative RBAC.

## DTO/validation compatibility

Campaign code preserved case-sensitive ASCII `[A-Za-z0-9_-]{1,20}`, no trim/uppercase; name nonblank <=100 Unicode code points; valid start<=end. Contribution household nonblank <=20 (same length convention as DAO DTO), exact positive integer VND normalized scale0, max19 significant integer digits for DECIMAL(19,0) capacity (not a business cap); paidOn within campaign and <=Asia/Bangkok today; payer nonblank <=100 code points; note optional <=255, null distinct from empty via explicit checkbox. DatePicker typed input is parsed before DTO creation. UI reuses immutable DTO validation; Service remains authoritative, including FK/date/transaction/race checks.

## Retry and display invariants

Before first record dispatch, freeze UUID + full Contribution payload. While pending, form/campaign selection stays disabled; retry always sends the exact immutable object. Exceptions/null result/system failure/unknown response retain it. After ANY unknown outcome, no subsequent failure can enable a new UUID; only exact success/replay reconciles the operation. Before any unknown outcome, a proven no-write error permits an explicit new operation (never an automatic key reset). Replay upserts table by UUID. List reload replaces/deduplicates rows by UUID, campaign list by exact code. No update/cancel/refund flow.

Campaign creates have no UUID in #62: freeze code/payload and retry only that object; a duplicate cannot silently become success. Explicit list reconciliation clears pending campaign only for exact persisted equality. Do not invent a new campaign code after unknown outcome.

Pending payload/key survive component close/reopen/session replacement in an in-memory per-account store in the same process. UI clears visible PII on dispose/session change and restores drafts only for the same authenticated ACCOUNTANT. **Not durable across application/process restart**, and no cross-device recovery is claimed. Production integration must keep a single active contribution writer component per account; multi-window concurrent writers/restart recovery require a separately reviewed shared operation coordinator. No automatic retry or new UUID after process restart is claimed. No production navigation is registered here.

All Service calls run on worker Task; late responses are dropped after dispose/session identity replacement. No JDBC/transaction/DAO calls in Controller. The Service interface references existing Recorded as a return DTO only. Empty/read-failure states clear old rows. UI does not write audit or session.

## Integration gate

Dev-3 WBS 2.2.1.2.3 must ACK or amend signatures, implement Service authorization/validation and caller-owned READ_COMMITTED transaction with SessionAuditTrail from #62. No real Service US-010 has been handed off at implementation time; fake-Service tests are not integration acceptance. PO should independently test four confirmed AC on a resulting integrated SHA and isolated TEST. Do not merge or claim US DONE from component tests.
