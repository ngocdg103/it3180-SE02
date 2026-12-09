# US-010 DAO implementation handoff — WBS 2.2.1.2.1

Baseline: `b12f081d9831823a1bdecda6a2cdd13f1f4b11c8` (PR #56 merged), fetched 09/12/2026.
Dev-1 implementation only; no Service/UI, campaign edit/cancel, WBS or AC changes.
Reference #40 head `5233bfc42a5b31665ed0d54c118cb222cc42faaa` was fetched and read; it remains a documentation draft.

Sources: [SRS US-010](../srs/SPRINT2_RequirementsBaseline.md),
[Decision Log D-US-010](sprint2-decision-log.md), [RTM](sprint2-requirements-traceability.md),
[PO compatibility mapping](us010-us015-contract-compatibility.md).

## Resolved draft assumptions

The four confirmed AC authorize create/record/list only. Campaign code/name/dates, household reference,
whole positive VND, payer/note bounds, same-key replay/conflict and atomic redacted audit replace #40's
PENDING questions. Multiple payments per household/campaign are legal. No mandatory FeeType link,
campaign lifecycle state, update/cancel/correction/refund, payment method or compulsory debt is added.
Household FK follows `households.ma_ho VARCHAR(20)`; US-008 receipts/invoices/credit remain separate.

## API for Dev-3 and DTOs for Dev-2

`ContributionRepository` exposes:

```java
void createCampaign(Connection tx, ContributionCampaign campaign) throws SQLException;
Recorded record(Connection tx, Contribution contribution) throws SQLException;
List<ContributionCampaign> listCampaigns(Connection connection) throws SQLException;
List<Contribution> listContributions(Connection connection, String campaignCode) throws SQLException;
```

`ContributionCampaign(code, name, startsOn, endsOn)` and
`Contribution(requestId: UUID, campaignCode, householdCode, amount: BigDecimal, paidOn, payer, note)`
are immutable. `Recorded(contribution, replayed)` returns the original stored payload on retry.
No actor/role is accepted in a DTO. No ID is fabricated on replay. Lists are immutable, deterministic
(campaign start/code; contribution paidOn/requestId); no matches return an empty list.

Technical choices for review: codes are ASCII, case-sensitive, preserved without trim/uppercase;
UUID is canonicalized by Java, globally unique across campaigns; null note and empty note are distinct
payloads. Amounts normalize to scale 0 before equality, `1` equals `1.00`. DECIMAL(19,0) stores up to
9,999,999,999,999,999,999 VND; overflow is a storage error, not a new business cap.
Default date clock is Asia/Bangkok. UTF-8 name/payer/note limits count Unicode code points.

## Transaction, permission and audit ownership

Dev-3 obtains Connection from existing DatabaseConnection, sets READ_COMMITTED before disabling
autoCommit, invokes DAO, commits once, rolls back on **every** exception, then closes. DAO never opens,
closes, commits or rolls back that Connection. Never return success to UI before commit. Failed commit
has uncertain outcome: reconcile by calling record again with the same UUID/payload; no automatic new key.
Every writer requires explicit AuditTrail injection; production must use SessionAuditTrail, never NONE.
The two added AuditAction values use existing text-backed audit schema (no audit migration).
Audit runs after business INSERT on the same Connection; replay writes no second audit. Payer/name/note
are omitted entirely from DAO audit payloads. Existing allowlisted dates/amount/household/request metadata
are retained; the campaign code or request UUID is the object ID. No audit allowlist/Service implementation
was changed by Dev-1.

Service must authorize **before all DAO access**: ACCOUNTANT create/record; ADMIN/ACCOUNTANT list;
RESIDENT/no session denied. Existing US-008 permissions must not be reused for campaign writes.
Keep session identity/permission valid through audit and commit; stale/locked session handling belongs
to Dev-3. DAO is an internal persistence API, not a second Service permission guard. There is no editable
campaign version in this immutable scope. Direct DAO calls do not constitute permission-boundary coverage.

## Errors and concurrency

DTO validation throws IllegalArgumentException with field code. ContributionRuleException.reason is
DUPLICATE_CAMPAIGN, NOT_FOUND (campaign/household), INVALID_DATE or REQUEST_CONFLICT. Other SQLException
means database/audit/transaction failure; Service maps to safe UI errors without SQL/PII/secret details.
Never commit after any exception, including audit failure.

Shared locks retain campaign/household existence while inserting. The global request primary key
serializes concurrent same-key inserts; after MySQL 1062 a READ_COMMITTED query reads the committed
winner, compares all persisted business fields and returns replay or conflict. Different keys preserve
legitimate multiple payments. No unique(campaign,household). Lock timeout/deadlock are propagated;
Service may offer retry with the original key, never silently create a new request. Caller must bound
lock/socket waits using existing connection conventions.

## Schema and acceptance handoff

Apply additive `database/migrations/us010_contributions.sql` after schema.sql and US-001 (MySQL 8.0.16+).
Creates contribution_campaigns/contributions only; FK RESTRICT retains household/campaign references.
No existing data backfill, billing update, receipt insert or FeeType changes. Migration is rerunnable.
DAO validates fractional money before JDBC; direct SQL into DECIMAL(19,0) can round, so bypassing DAO is
not a supported money-input boundary. No update/delete/cancel API is exposed.

| AC | Dev-1 coverage | Remaining independent/integration coverage |
|---|---|---|
| AC01 | campaign/create/list, exact contributions, real audit + caller rollback, empty billing tables | Service/UI flow and PO independent acceptance |
| AC02 | repeat payments, normalized same-key replay/conflict, concurrent same/different keys | Service retry/error presentation |
| AC03 | code/name/payer/note/amount bounds, missing refs, date ranges, rollback | UI field messages and Service mapping |
| AC04 | required transaction/isolation, missing-session audit failure, audit redaction/rollback | full Service role matrix, stale/session guard, commit failure integration |

Dev-2/Dev-3 must review signatures, technical choices and ownership above. **Not yet acknowledged or
agreed by either owner.** PR handoff requests that confirmation; no approval is fabricated. PO receives
the implementation SHA and isolated TEST evidence once contract is confirmed. Dev tests are not PO
independent PASS; US-010 is not declared DONE. No dependency on US-003/004 or dataset #54 is introduced.
