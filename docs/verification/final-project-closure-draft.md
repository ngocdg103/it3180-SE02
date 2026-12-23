# BlueMoon — project closure report draft

**Status: preparation only.** Story counts are fixed to the latest formal PO decisions, not a production-release verdict. [PR #129](https://github.com/ngocdg103/it3180-SE02/pull/129) merged as `53d712c209726732c0a7f2582eb3f7fb139f1e5b`; its synchronized WBS/RTM/ledger candidate was `eb096b584b720c6229f485037fdfe94ad2139019`. This draft does not edit that candidate.

## Baseline and scope

| Scope | Approved source | Current accepted stories | Meaning |
|---|---|---:|---|
| Sprint 1 | [Release-tag report `v0.1.0-sprint1`](https://github.com/ngocdg103/it3180-SE02/blob/416c3aea3f39a909c3b2e999369b95372e83f477/docs/SPRINT1_REPORT.md) | 11/11 | Reported integrated and accepted Sprint 1 baseline. |
| Sprint 2 committed | [Original tagged WBS, sheet 02](https://github.com/ngocdg103/it3180-SE02/blob/416c3aea3f39a909c3b2e999369b95372e83f477/SE_02_Implementation_WBS.xlsx), [PO ledger #129](https://github.com/ngocdg103/it3180-SE02/blob/eb096b584b720c6229f485037fdfe94ad2139019/docs/verification/sprint2-acceptance-ledger.md) | 10/10 | Five Must (003,004,013,016,019) and five Should (010,015,017,020,021); Owner confirmed this committed subset. |
| Sprint 2 original backlog | Same tagged WBS | 10/12 | Could US-022 and US-023 remain active, NOT DONE; not removed or reclassified. |
| Full two-Sprint story baseline | Sprint 1 report + original WBS | **21/23 (91.30%)** | Story count only, not task-weighted completion or production readiness. |

The [Sprint 2 inventory](https://github.com/ngocdg103/it3180-SE02/blob/96b141251fd7eff8512e45f573120b311feaeca3/docs/design/sprint2-requirements-inventory.md) records that a separate Product Backlog workbook was not tracked; the tagged WBS is the available original 12-story Sprint 2 classification. The WBS `00 HUONG DAN` task formula on PR #129 yields **37/165 (22.42%) tasks**, a different population and unit. The Sprint 1 signed report provides the accepted 11-story outcome; historical workbook formula caches for Sprint 1 are not used as a replacement for that sign-off.

## Functionality and evidence delivered

- **Sprint 1:** authentication/RBAC and app shell; apartments/households/residents and search; fee catalog/effective prices; monthly billing with immutable invoices, receipts and overpayment balance; debt report and printable HTML fee notice. Source: tagged [Sprint 1 report](https://github.com/ngocdg103/it3180-SE02/blob/416c3aea3f39a909c3b2e999369b95372e83f477/docs/SPRINT1_REPORT.md). This is the historical Sprint 1 acceptance, not a new PO execution.
- **Sprint 2 committed:** household/residence update and history (003/004), voluntary contributions (010), personal account (013), resident statistics (015), single-period financial report (016), simulated residence report (017), audit/TEST backup scope (019), contribution report (020), managed fee catalog export (021). The [RTM/ledger on #129](https://github.com/ngocdg103/it3180-SE02/blob/eb096b584b720c6229f485037fdfe94ad2139019/docs/design/sprint2-requirements-traceability.md) maps each to approved AC. Separate final PO records for [US-015](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7962769914) and [US-004 academic AC12-R1](https://github.com/ngocdg103/it3180-SE02/pull/123#issuecomment-7962780162) closed the last committed stories. [Recovered QA evidence #126](https://github.com/ngocdg103/it3180-SE02/blob/b80eee1e54e5981d038a45947d32141ed071319b/docs/test/evidence/qa-recovery-20261223/SHA256SUMS.txt) binds 9/9 committed evidence blobs; reconstructed probes and earlier raw-artifact loss are disclosed.
- **US-022 and US-023:** active Could implementation targets, not accepted functionality. [Checklist](us022-us023-final-acceptance-checklists.md) names evidence and gates; developer execution reported by [Lead #130](https://github.com/ngocdg103/it3180-SE02/blob/c92b4551766d385a54efedd852b1932c6bdea07e/docs/verification/us022-us023-final-technical-handoff.md) is kept separate from independent QA and PO acceptance.

## Remaining limits and release gates

- **US-004:** academic AC12-R1 was accepted only with `SYNTHETIC_TEST_ONLY` data. Original AC12 authentic BQT register verification remains **BLOCKED / NOT PASSED**. `OBS-HARNESS-US004-01` is OPEN LOW/test-only. No real-data authenticity or production migration claim.
- **US-017:** simulated academic receiver and five-field allowlist only; no actual legal mandate or real resident-data disclosure authorization.
- **US-023:** synthetic utility providers and manual invoice/receipt demonstration; no real provider connection, bank settlement or production collection claim.
- **Production:** RG01–RG06 remain OPEN and production navigation DISABLED. Historical OS/CLI NOT RUN and manual limitations in the [acceptance ledger](https://github.com/ngocdg103/it3180-SE02/blob/eb096b584b720c6229f485037fdfe94ad2139019/docs/verification/sprint2-acceptance-ledger.md) remain. This report cannot be presented as production-ready.
- **Cost/effort:** no actual effort or cost record was supplied for this closure. Original estimates, owners, planned dates and dependencies remain as in the WBS; no actuals are inferred.

## Final-result placeholders — complete only after new formal gates

| Story | Current PO verdict | Exact accepted main SHA / tree | Independent QA and AC-case matrix | Final decision/date |
|---|---|---|---|---|
| US-022 | **PENDING; NOT DONE** | Pending authorized merge | Pending exact-candidate QA and PO review; V01–V20 | Pending |
| US-023 | **QA CONDITIONAL PASS; PO PENDING; NOT DONE** | Pending authorized merge | QA-reported candidate `0a8437b` / tree `7b5536c`: Java 52/52; Python 10 PASS, 5 opt-in SKIP; restricted dual-engine Service Oracle 13/13 per engine and Rev 5 oracles PASS. Supplementary Dev-3 real UI E2E 5/5 used MySQL 8.4.13, root and disposable TEST. Full U01–U20/AC matrix and independent technical review pending; US-022 dependency precedes merge. See [checklist](us022-us023-final-acceptance-checklists.md). | Pending |

When a story legitimately closes, update this table, WBS, RTM, Decision Log, risk register and dashboard using the actual timestamp and source links. Do not turn developer checks into independent QA or promote a Could story into the committed denominator without a separate Owner scope decision.
