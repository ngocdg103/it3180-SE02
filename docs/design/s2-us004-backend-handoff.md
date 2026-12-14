# US-004 backend handoff — WBS 2.1.2.2.1 / 2.1.2.2.3

PR #48 remains DRAFT, stacked on US-003 DAO #46. No production navigation is enabled.
The authoritative final DTO/API, transaction rules, evidence modes and AC mapping are in
[s2-us004-completion-contract.md](s2-us004-completion-contract.md).

AC08/10: append-only linked correction and complete effective-history replay; original rows and published
billing snapshots are preserved. Historical head reconciliation remains BLOCKED pending PO eligibility decisions.
AC11: unchanged US-002 Service validation is composed with the caller-owned ResidentDAO transaction; initial
residence event, request idempotency ledger and audit commit/rollback with the new resident.
AC12: trusted/synthetic/unverified modes are distinct. SYNTHETIC_TEST_ONLY is restricted to opted-in test
composition and a *_test catalog. Missing prior/evidence returns baseline. Lead confirms no real BQT evidence
exists, so no real migration/acceptance is claimed. Dev-3 should use verification(id) to label synthetic banners.

Apply us003_resident_version.sql, us004_residence_history.sql, us004_completion.sql and us019_audit_log.sql
in the documented order/maintenance window. Default production evidence verifier is UNAVAILABLE.
Do not call legacy create() and record() in separate transactions or use legacy confirmBaseline(id,status).

Targeted tests and integration evidence are recorded in the PR #48 handoff comment on its exact updated SHA.
Independent QA and PO eligibility decisions remain required; no PR is auto-merged and no US is marked DONE.
