# US-004 backend — DRAFT, not acceptance-ready

WBS 2.1.2.2.1 / 2.1.2.2.3, Dev-2. Baseline `34c4815` includes #35/#42/#45:
US-004 has 13 approved AC. This PR is stacked on the independent US-003 DAO PR #46,
so its base is `feature/s2-us003-dao-implementation`. Do not merge before #46 or retarget without reviewing the diff.
No Dev-1 Service/UI or Dev-3 UI is modified. No production navigation/wiring is enabled in this draft.

## Contract / handoff Dev-3

PR #38 A1–A4/B1–B6 ACK: same `ResidenceService.history(long)` and `record(ResidenceChangeForm)` return
ResidentResult; same 12-field ResidenceChange, model package, error keys and newest-first order.
`new ResidenceServiceImpl(new ResidenceDAO(db,new SessionAuditTrail()), authorization, clock)`.
recordedBy is the authenticated username; recordedAt comes from the injected clock. No actor form field.
One additive enum value **BASELINE** labels the BQT migration event; it is never in allowedEvents and
record(BASELINE) is rejected. This extension is reported on #38 for Dev-3 acknowledgment before integration.

Apply US-002, US-003 version, US-004 history, US-019 audit migrations. History is append-only with DB triggers.
There is deliberately no automatic migration assigning THUONG_TRU. Controlled ADMIN `confirmBaseline(id,status)`
requires BQT's explicit status input and records the actual confirmation timestamp; no history before it is invented.
TAM_VANG baseline is blocked until its prior resident status can also be explicitly confirmed in an extended DTO.
Same-day post-baseline events never get an effective timestamp earlier than the known baseline instant.

Households are locked in code order then residents by ID. Transition, last date, target household and source head
replacement are rechecked under transaction locks. Resident writes trigger version increments shared with US-003.
History, household/head changes and audit commit together; audit failure rolls back all, including earlier logs.

`ResidenceDAO.countsAt(connection,YearMonth)` resolves a single state/household per identity at 00:00 first day,
Asia/Bangkok, ordering equal effective instants by id. BillingDAO uses this when the history migration exists.
If any resident lacks verified history at cutoff, preview/generation fails closed (no guessed count/invoice).
Pre-US-004 databases retain the old billing path until the explicit migration is installed. Existing invoices
and invoice_lines are never rewritten. US-002 new residents after migration remain blocked for billing until
the atomic create/event integration below is finished; this is why rollout is gated.

## AC status (not whole-US DONE)

| AC | Status / remaining work |
|---|---|
| 01,02,03,04,05,06,07,09,13 | Core implemented with MySQL evidence; still needs Dev-3 UI integration + independent QA |
| 08,10 | BLOCKED correction DTO agreement/replay implementation. record(DINH_CHINH) refuses without writing. Original rows cannot be edited/deleted. |
| 11 | BLOCKED atomic US-002 new-person validation/create seam using the same Connection; no create-then-event separate commits. SINH/TAM_TRU initial-create flow not implemented. |
| 12 | PARTIAL explicit baseline command + pre-baseline cutoff guard. BQT data/procedure and TAM_VANG prior-status DTO remain pending. No fabricated real backfill. |

Also review the US-003 head-picker/DAO eligibility against terminal US-004 states before enabling both modules;
the current US-003 snapshot type has no residence status. This draft is not a claim that cross-module acceptance
is complete. Proposed correction/new-person DTO details and BQT input requirements are posted on #38.

## Validation

JDK17.0.17/Maven3.9.9/Enforcer, MySQL8.4.0 isolated schema `bluemoon_s2_us004_1208_test`, user scoped to schema.
- ResidenceMySqlIT: **13 PASS**: transition/date/terminal/return-to-TAM_TRU, exact cutoff, chronological history,
  source/destination head handling, concurrent terminal requests, audit rollback, ADMIN/ACCOUNTANT guards,
  append-only, pre-baseline rejection, billing history selection and immutable real invoice snapshot.
- BillingCalculatorTest (18), BillingServiceTest (47): **65 PASS**.
- BillingMySqlIT on separate pre-migration regression schema: **31 PASS**.
- git diff --check PASS. No CI PASS claimed. UI end-to-end/QA pending; keep Draft.

Dev-3: review the additive BASELINE enum and correction/new-person DTO proposal on #38, merge this branch only
into a separate integration worktree with UI #44 for review/testing. Do not mark US-004 DONE or enable production
until correction/new-person/baseline and cross-module eligibility are resolved.
