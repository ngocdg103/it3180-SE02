# US004 / US015 — Owner remediation and evidence-readiness record

**Official committed status remains8/10 DONE=80%. Neither remaining story is declared final ACCEPT/DONE here.** This record advances readiness using the Owner-forwarded full QA report while preserving the explicit instruction to inspect necessary published raw evidence first. US022/023 excluded; independent higher-priority closures do not wait for them. No new test execution, source changes or completion/effort dates are invented.

## Source authority and integrity

Owner supplied the complete text of `QA-Consolidated-20261223.md`, report timestamp2026-12-23T00:01:18+07:00, author QA Phạm Gia Kiên, directly in this PO session. This is an Owner-forwarded QA narrative, not a claim that PO recovered/verified raw logs or a commit-pinned QA publication. Owner explicitly says those publications/probes/checksums are being prepared and final ACCEPT must wait for necessary evidence review. Do not create a duplicate historical121 or relabel the narrative as original raw evidence. The report's US022/023/other PR inventories are historical snapshots, not current gate overrides.

|Artifact|Independent PO identity/integrity check|
|---|---|
|US004 baseline123|HEADa44360f9fcd6e7affaa829ab626c30cc6a6ab99c / tree7e9631d918b1e3b569499f334922de9e7027dbc0; engineering APPROVE6463463011|
|US004 tested implementation|d59d35354ab067314205401abb5818b947eb3fd2 / tree5d4058728db33a88c141a8fe17d7bf8b784795c4|
|Register exact committed bytes|SHA25608b9d6495595685d3b58e8806700e31babe08a4b89cde469a2e122039342ae3f MATCH|
|Manifest exact committed bytes|SHA256c3a9f7dc5b8e801e2478fd92cef2f189cd8385d37b2e40acb31af0951c6b0a5e MATCH|
|US015 historical121|d36c001c47bd92d88c63117aad260f80b11472f4 / tree55c9f3d0450bf2ce31018704bc827892f9bdf86e; exactly2 documentation files|
|Original121 QA report|SHA2565af29eff1bea20cf115d5140a27c8db2233f53d88b96a88f2058c984621fd29b MATCH; historical143/143 automated+8/8 probes and original synthetic/MySQL8.0.46 scope retained|
|US015 corrective122|7c02f3fc20a0308b7d388ca61fbaee3dd0f2a2ac / tree120471a81e8bceaa8858a06487b134e48315faa2; engineering APPROVE6464429468,15/15 engineering PASS distinct from corrective QA|

## US004 academic readiness and OBS-HARNESS-US004-01

Full QA narrative reports18/18PASS/0FAIL/ERROR/SKIP: boundary suite3 without opt-in +3 with opt-in, independent MySQL probe10, existing baseline audit/evidence rollback cases2. R1-T01–13 each QA-reported PASS: actual-byte hash/tamper; isolation; malformed/mismatched metadata; prior-status/return; single baseline/evidence/retry; audit rollback; evidence rollback; baseline event rollback; relabel rejection; migration instant/no earlier history; old invoice/line invariance; actual billing refusal/no generated period/invoice/lines; default verifier/RBAC. These now have a detailed reported oracle, but raw per-case evidence/probe implementation review remains pending. Do not keep calling these QA executions NOT RUN; distinguish the historical prepared NOT RUN baseline from new QA-reported execution and still-pending PO final acceptance.

PO independently inspected source atd59d3535: `ResidenceMySqlIT.schema()` loads through `us019_audit_log.sql`, omitting the existing `us019_desktop_audit.sql`. The latter defines `append_desktop_audit`, which scoped `AuditLogDAO` calls. Report describes initial clean-schema missing-procedure failure and success after loading the official migration.

**Disposition:** LOW/test-only bootstrap completeness, nonblocking to the academic business requirement on the documented correctly provisioned isolated TEST environment. It is not a production-code defect or permission to fake/disable audit. Keep observation/follow-up OPEN: Lead assigns test-only bootstrap correction under existing ownership and verifies clean-schema setup, without changing production migration/source or weakening assertions. Preserve the initial setup failure. Final evidence gate must still verify official provisioning, unchanged product/assertions and actual successful rerun logs.

**Count clarification requested:** named final runs total18 with12 MySQL executions, whereas the observation paragraph says15/15 MySQL. QA must identify a separate/intermediate invocation or correct the report with provenance, keeping failures/reruns distinct. This discrepancy does not itself establish a product defect or justify another full regression. [Published PO assessment/QA request](https://github.com/ngocdg103/it3180-SE02/pull/123#issuecomment-7960685934).

US004 final gates: published probe/log/checksum review and observation/count reconciliation; authorized baseline123 integration and exact final identity; formal academic PO sign-off and task/ledger closure. Original authentic-data AC12 stays BLOCKED/NOT PASSED; actual BQT source/trusted production verifier/real migration verification remain production obligations. [Mandatory Vietnamese defense disclosure](us004-ac12-r1-academic.md#mandatory-defense-disclosure--vietnamese) remains required in final presentation/defense; no BQT authenticity, production migration or readiness claim.

## US015 governance policy approved; operational closure pending

Owner explicitly answered **“Duyệt remediation đúng phạm vi nêu trên”** to [D-US015-DEC12-13-REMEDIATION proposal](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7960534526). [Approval recorded by PO](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7960685210), not an invented Owner GitHub review/signature. **Owner policy confirmation is COMPLETE**; it must not continue to be listed as an unanswered decision.

Owner subsequently clarified in this PO session: **“Cho phép Lead merge #121, #122, #123, #125 sau khi từng PR đáp ứng đầy đủ review, evidence, dependency và governance. Không cho phép merge US-022/023 hoặc bật production navigation.”** This grants Lead conditional integration authority for the four named PRs, including the governance record in #125. It is not a PO self-merge instruction or final story acceptance. The actual GitHub review/merge timestamps and SHAs must be recorded when those actions occur; no approval date is backdated or inferred from this session.

One-time scope69/74/76: current-time independent retrospective reviews plus corrective engineering/QA and explicit remediation may reconcile the missing pre-merge review sequence. Historical deviation remains recorded; no backdating/original-compliance rewrite or general future policy change. No defect/QA/PO waiver or implicit merge grant. Preserve DAO69 APPROVE6462980084, UI74 APPROVE6462956796, Service76 REQUEST CHANGES6462986158; superseded corrective APPROVE6463211376 and REQUEST CHANGES6463704182 remain historical, replaced for7c02 only by APPROVE6464429468. No evidence or original failures erased.

Full corrective QA narrative reports22/22PASS:12 Service tests +10 independent probes with deterministic barriers/no sleeps. Covers valid ADMIN/ACCOUNTANT, initial logout, between-authorization/capture logout, initial same/different-account replacement, mid-repository logout/relogin, nonpositive generations, final binding, no unauthorized I/O, no session monitor during repository work, read-only consistency and module lifecycle inspection. This is new corrective QA evidence as reported, not the historical121 report and not a new PO execution. Raw probe sources/logs and pinned publication remain pending.

Remaining operational gates: inspect those corrective raw artifacts; Lead-authorized121/122 integration after their individual gates; verify exact final source equivalence to approved/tested7c02 and historical121 integrity; renew PO acceptance; finalize remediation closure using actual references. Current main still lacks the unmerged correction at this snapshot. Owner-approved conditional Lead merge authority does not automatically complete those conditions. QA/Lead/PO must not wait for US022/023.

## WBS / accounting / risk boundaries

US0042.1.2.3.1/.4.1 and US0152.4.1.3.1/.4.1 retain final closure pending, with reported QA results separately attributed. US015 Service owner Dev-3/Lead coordinate with existing Dev-1 fix-task responsibility; no reassignment/overlap or new effort estimate. Workbook remains unchanged in this record; old initial-merge task caches are not final corrective approval. Risk R-US004-R1-EVIDENCE narrows to raw evidence/probe/diagnostic reconciliation; authentic-source and synthetic-claim risks remain OPEN. OBS-HARNESS-US004-01 remains an OPEN low follow-up with nonblocking academic-business disposition, not silently closed. US015 Owner-policy question is closed, but operational evidence/integration/acceptance gates remain OPEN.

RG01–RG06 remain OPEN; production navigation DISABLED. Historical errors, manual partial acceptance, OS ENOSPC and actual MySQL8.4.13 CLI NOT RUN limits remain intact. No new real data, production execution, unapproved merge or DONE credit. Publish9/10 or10/10 only after the corresponding legitimate story closure, independently.
