# CR-024 / US-024 — separate scope extension register

Owner has approved CR-024 / US-024 as a **separate extension** after the original BlueMoon 23-story baseline. Objective: provide a building-wide notice when a fee rate is first created or changed, with read-only resident visibility and controlled staff export. This register does not redefine the accepted US-022/023 baselines or add US-024 to the original 23-story denominator.

The [Dev-1 AC01–AC05 handoff](https://github.com/ngocdg103/it3180-SE02/pull/135#issuecomment-7981187718) provides the current implementation mapping; formal baseline and acceptance evidence must still be checked against the Owner approval record before PO final sign-off.

| AC | Business objective in current handoff | Current verification boundary |
|---|---|---|
| AC01 | Create one immutable announcement atomically with initial or updated fee rate | Unit/developer evidence; final integrated QA pending |
| AC02 | Resident read-only list/detail; unauthenticated deny; no actor ID or resident PII | Unit/UI mock evidence; official restricted dual-engine QA pending |
| AC03 | ADMIN/ACCOUNTANT export only, RESIDENT denied; controlled audit | Supplementary disposable MySQL 8.4.13 evidence; final integrated restricted QA pending |
| AC04 | Preserve old-rate snapshot, show future-effective announcements without requiring a billing period, enforce immutability | Targeted integration and invariant review pending |
| AC05 | Additive upgrade and compatible non-destructive rollback; no fabricated announcement history | Official dual-engine migration/rollback verification pending |

[Backend PR #135](https://github.com/ngocdg103/it3180-SE02/pull/135) and [UI PR #136](https://github.com/ngocdg103/it3180-SE02/pull/136) remain Draft/unmerged. The developer-reported unit, mock and supplementary MySQL runs are **not** final independent acceptance. Independent engineering review findings, reconciled shared API, official restricted dual-engine QA, explicit AC matrix, authorized integration, post-merge equivalence and separate PO verdict remain open. No production navigation or migration authorization is inferred. No actual effort or cost is recorded.
