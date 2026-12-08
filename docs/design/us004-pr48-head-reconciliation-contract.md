# US-004 #48 ? contract for Dev-3 / #44

Baseline: origin/main `98660ae` (PR #50 merged). Keep #48 and #44 Draft pending Lead/QA. Do not enable production residence navigation.

## Final Service / DTO

`ResidenceService.previewCorrection(ResidenceCorrectionForm)` returns `ResidentResult<ResidenceCorrectionPreview>`; ADMIN only, read-only. It uses exactly the same verified history, correction chain replay and household locks as commit. UI must preview again whenever event/type/date/source/target changes.

Each `ResidenceCorrectionPreview.Household` contains:

- `household`: all affected households, including historical source/targets.
- `beforeMembers`: complete `ResidentSnapshot` list (identity, household, relationship, personal fields, persisted version).
- `afterMembers`: projected active identities and statuses after full replay; terminal identities do not count as remaining members.
- `retainedHead`: current head to preserve, or null. Never restore an old head automatically.
- `eligibleReplacementHeads`: server-computed candidates present in this household at correction effective time AND final replay, with valid verified history.

`ResidenceCorrectionForm` retains its seven-argument constructor for source compatibility. The new eighth component is `Map<String, ResidenceHeadConfirmation> householdConfirmations`. For reconciliation use `replacementHead=null`; the old single-head argument cannot authorize a partial multi-household update.

`ResidenceHeadConfirmation(List<ResidentSnapshot> expectedMembers, Long selectedHead, boolean confirmed)` must contain the unchanged preview snapshots. Map keys must equal ALL affected households. Keep `retainedHead` where present; otherwise ADMIN explicitly selects an eligible replacement for every nonempty household. Empty household: null head. Show before/after for each household and obtain explicit confirmation. Never silently pick the first candidate or submit a subset of households.

Commit: `ResidenceService.correct(form)`. Missing/unconfirmed/stale/foreign/ineligible selections return `VALIDATION_ERROR` with `reconciliation`; invalid chains use `dinh_chinh`, missing evidence uses `baseline`. Any failure writes nothing. Reload/re-preview on stale data; do not automatically retry an old confirmation. SQL/audit failures return `SYSTEM_ERROR`. RBAC denial throws `AccessDeniedException` before access.

`record`, `register`, `history`, `verification` and typed baseline APIs retain their signatures. `record` uses replacement eligibility at the event effective instant and after final history. A valid new registration is eligible without an invented BASELINE. No age/CCCD rules beyond existing validation are added.

## Atomicity / evidence

All affected household rows are locked in sorted order, then resident rows by ID. Complete member snapshots detect member additions/removals and any resident version change. All projection writes use version predicates and the existing version trigger; demotions precede promotions to preserve the unique head key. Correction, projection, head audits and residence audit use the same caller-owned transaction and roll back together. `AuditTrail` and `SessionAuditTrail` implementation/transaction contract are unchanged. Published invoices and cutoff rules are unchanged.

Synthetic evidence remains `SYNTHETIC_TEST_ONLY`, usable only with explicit test opt-in and an isolated `_test` catalog. No real BQT evidence is manufactured or relabeled. AC12 acceptance on real data remains a QA/PO blocker.

## AC coverage

| Requirement | Implementation / verification |
| --- | --- |
| US-003 AC01..06 | Existing DAO field restrictions, stale/version checks, atomic head transfer and redacted audit/rollback assertions retained; upstream Service/UI checked separately on integration composition. |
| US-003 AC07 / US-004 AC14 | Shared history-based eligibility; absent, unknown, terminal and not-yet-registered candidates rejected; new registration allowed without BASELINE. |
| AC15 | Original rows immutable, effective correction leaf per root, full replay in effective-time/root-ID order; invalid transitions/source continuity rejected. Same-day order regression included. |
| AC16 | Server preview, preserve eligible current heads, explicit choices for every affected household; independent replacements for two households tested. |
| AC17 | Complete snapshot/version checks under locks, guarded writes, no partial commit; audit and correction-insert failures roll back all households. |
| AC18 | Existing synthetic/real verifier boundaries retained; synthetic test results do not claim real BQT acceptance. |

UI integration on #44 must consume preview/confirmation DTOs and rerun QA against the new #48 head. This handoff does not mark either story DONE.
