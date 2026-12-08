# US-010 DAO — blocked requirements / proposed handoff

Owner Nguyễn Quang Minh (Dev-1), WBS **2.2.1.2.1**; source sheet
`01 TASK THUC THI`, row 100, dependency **2.2.1.1.1** (PO rules).
Baseline main `86d84517da2e1aa68bce1f01e99b9b968d014981`, inspected 08/12/2026.
The supplied workbook's five sheets match repository cell values; contracts in
sheet 03 are explicitly **Chưa chốt**.

**BLOCKED: no approved US-010 field/rule/AC contract.**
[PR #35](https://github.com/ngocdg103/it3180-SE02/pull/35) at `e56c0d4` marks
D-US-010 PENDING PO DECISION. Existing EP03 specifies voluntary fee categories
but does not define campaign/contribution persistence. No production schema,
DAO, Service, or UI is introduced by this draft; no CRUD/MySQL PASS is claimed.

## Source review

Main has FeeType/FeeTypeDAO (`DONG_GOP`, `TU_NGUYEN`) and mandatory billing/receipt
tables, but no ContributionCampaign or Contribution repository/migration. Do not
reuse mandatory invoice debt or apartment credit as a voluntary contribution.
BR-07 retention and existing household PK/FK conventions must remain intact.

## Decisions needed from PO / Lead

1. Campaign identifiers, required fields, lengths, date range/closed status,
   relation to an existing DONG_GOP fee type, and uniqueness.
2. Contribution identity, household versus apartment association, payer data,
   amount precision/maximum, whether zero is rejected or means no record, and
   payment/effective dates (including backdated/future payments).
3. Legitimate repeat contributions versus duplicate submission; confirm an
   idempotency key and same-key/different-payload conflict behavior.
4. Correction/cancellation policy, retained originals and audit requirements.
   CRUD does not authorize hard deletion of recorded contributions.
5. Actor/action matrix and which campaign edits are legal after money is recorded.

These are questions, not inferred rules. Never add a unique (campaign, household)
constraint before confirming whether repeated contributions are allowed.

## Proposed boundary for Dev-3 Service / Dev-2 UI

Keep the WBS `ContributionService: createCampaign / record / list` names pending
agreement. Proposed repository responsibilities after PO signs the data dictionary:
create/find/list campaigns; guarded campaign updates; atomic record and
list-by-campaign; correction/cancellation only according to approved policy.
Use exact decimal money, prepared SQL, deterministic ordering and retained PK/FK
references. Decide the transaction/audit boundary with Dev-3 before implementing
methods that commit independently. No final Java signatures are invented while
required field types and identifiers are undecided.

Dev-2 confirms display fields and empty/error contract; Dev-3 confirms DTOs,
transaction ownership, error taxonomy and Service permissions. This is a proposal
for review, not confirmation that either developer agreed. Their UI/Service remain
outside Dev-1 scope.

## Targeted MySQL plan after unblocking

Apply migration twice on a disposable `_test` database, create/read/update allowed
campaign fields, record and query exact amounts by campaign, FK failures, invalid
amount/date/data, duplicate retry and concurrent requests, rejected mutation leaves
DB unchanged, and retention after closing/correcting a campaign. Assert each
approved rule and audit rollback if required. Recheck relevant FeeType/household
contracts; do not run full regression without a reason.

Current result: documentation/source review only; `git diff --check`. Tests
**NOT RUN**, because no implementation is approved or present. Ask PO to close
D-US-010, then Lead reviews contract, merges requirements and authorizes the DAO
implementation. This draft PR is not the requested completed DAO deliverable.
