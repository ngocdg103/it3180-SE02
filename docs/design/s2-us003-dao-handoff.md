# US-003 DAO handoff — WBS 2.1.1.2.1

Baseline: origin/main `34c4815` (#35/#42/#45 merged). Contract ACK: PR #37 comment 7514253414.
UI/Service remain Dev-1's ownership. This PR adds persistence and shared DTO/API copied byte-for-byte
from Dev-1 Service `8943bd2`; it does not enable or replace that Service/UI.

## API and migration

`new ResidentUpdateDAO(DatabaseConnection, AuditTrail)` implements Dev-1's `ResidentUpdateRepository`.
Production must pass `new SessionAuditTrail()`, never NONE. `findById` returns the database version;
`apply` accepts expected snapshot, personal-field replacement and optional confirmed replacement-head
snapshot. Outcomes: Updated/Missing/Stale/Rejected; checked duplicate/SQL failures retain Service mapping.

Apply `us002_residents.sql`, then `us003_resident_version.sql`; apply `us019_audit_log.sql` before enabling
production audit. Run migration in a maintenance window: MySQL DDL/trigger replacement is not transactional.
Existing residents backfill version 0; repeat migration preserves versions. A BEFORE UPDATE trigger increments
OLD.version+1 for every resident update, including existing US-002 head demotion and future US-004 writers.
Do not independently set/reset version or disable the trigger. No field/status/billing migration is implied.

Household lock precedes resident locks sorted by ID. Both complete snapshots/versions are rechecked with
current reads. Personal edits preserve ID, household, relation and arrival date; only explicit head transfer
demotes the original to KHAC and promotes the same-household member. Generated unique head key remains.
Both updates/versions and RESIDENT_UPDATE/HOUSEHOLD_HEAD_CHANGE audit records commit together. Failure
rolls everything back; SessionAuditTrail resolves session actor and masks copies of raw field maps.

## AC mapping and evidence

| AC | Persistence / integration evidence |
|---|---|
| AC01 | Round-trip fields/version, immutable household/arrival; real invoice and invoice_lines unchanged |
| AC02 | Duplicate rollback at DAO; missing/invalid fields rejected by unchanged Dev-1 Service |
| AC03 | Unchanged Service denies ACCOUNTANT/RESIDENT/no session; ACCOUNTANT reads |
| AC04 | Stale source/replacement version; two concurrent connections have exactly one winner |
| AC05 | Same-household atomic transfer, invalid confirmation/foreign replacement denied; US-002 demotion invalidates editor |
| AC06 | First/second audit failures and session loss roll back fields, both versions and earlier audit; session actor and masked PII |

JDK 17.0.17, Maven 3.9.9, Enforcer enabled, isolated MySQL 8.4.0 on loopback port 33318,
schema `bluemoon_s2_us003_1208_test`, app user granted only this schema. Credentials stay outside git.

- DAO branch: `mvn -Dtest=ResidentUpdateMySqlIT test`: **9 PASS**, 0 failures/errors/skips.
- Integration branch `integration/s2-us003-dao-verification`, adapter commit `4568fc7`:
  `mvn -Dtest=ResidentUpdateIntegratedMySqlIT test`: **13 PASS**, 0 failures/errors/skips.
  This merges Dev-1 `integration/s2-us003-prep` at `e5606e0` and the DAO, and adds only a test fixture
  adapter. Dev-1's 13 abstract assertions and production Service/UI are unchanged.
- Integration opt-ins: BLUEMOON_MYSQL_TEST=1, BLUEMOON_US003_IT_ISOLATED=1 and a separate test DB config.
- `git diff --check`: PASS. QA independent review/dry merge is still required; no CI PASS claimed.

Dev-1: merge this DAO into `integration/s2-us003-prep`, reuse/cherry-pick adapter `4568fc7`, wire
ResidentUpdateDAO + SessionAuditTrail with the migrations above, then run the same 13 tests and UI integration.
Do not mark US-003 DONE until integrated production wiring and independent QA acceptance complete.
