# US-004 AC12 — exact remaining acceptance gate

**Historical authentic-data handoff, retained unchanged below.** Current academic scope is governed by [D-US004-AC12-R1-ACADEMIC](us004-ac12-r1-academic.md), Owner-authorized policy awaiting Lead baseline/QA/PO gates. Original AC12 remains authentic-data BLOCKED/NOT PASSED and a production requirement. Do not use the historical real-source dependency below to erase the new bounded academic route, or claim R1 already PASS/DONE.

Verdict: **PARTIAL / AC12 BLOCKED**. This is an external evidence and trusted-verification composition gap, not a newly demonstrated product regression. Other accepted ACs are not reopened. Snapshot: main `940e3584c42376c788a2de9a9a92d211ace8efa8`.

Approved basis: SRS US-004-S2-AC12 and Decision S2-004-03 require actual BQT-confirmed legacy status, a BASELINE at migration time, no invented earlier history, fail-closed billing for unverified history, and unchanged issued invoices. Synthetic fixtures cannot satisfy the real BQT condition.

Merged implementation: [#48](https://github.com/ngocdg103/it3180-SE02/pull/48), head `7d46d2b7e134de54f80678480304eb26dad19539`, merge `2fac2aa2a062b13834cafb0639a60d22918a6144`; [#49](https://github.com/ngocdg103/it3180-SE02/pull/49), head `b3ad39ce89f1086dc80a6c78221345bfbbedad45`, merge `5d0e618f6a1fd9c6aad0e210fa72b280b856b15b`. [Final developer evidence](https://github.com/ngocdg103/it3180-SE02/pull/48#issuecomment-7548099164): 257/257 PASS, explicitly synthetic, not BQT certification. Existing `docs/test/us004-final-tasks-qa.md` and completion/reconciliation contracts preserve this distinction. No new tests executed for this reconciliation.

Affected components: `BaselineEvidenceVerifier`, `ResidenceServiceImpl`, `TrustedMaintenanceOperator`, `ResidenceBaselineForm`, `ResidenceCompletionDAO`, `ResidenceTimeline`. Default trusted composition uses `BaselineEvidenceVerifier.UNAVAILABLE` and rejects unsupported evidence intentionally. Caller-provided reference/hash is not independent verification. The guarded SYNTHETIC_TEST_ONLY path is not an approved real-data verifier.

|Owner/action|Exact closure evidence required|
|---|---|
|PO/operator + actual BQT stakeholder|Supply an authorized, protected register for the named legacy cohort, confirmed status and prior-present status where required, authentic reference/hash and verifier provenance. Do not publish resident PII in GitHub. No such register was located in reviewed evidence.|
|Lead + existing US-004 DAO/Service owner Dev-2|Review trusted verifier/composition against that real register, including rejection of forged/mismatched evidence. This may require a reviewed adapter/configuration; the default UNAVAILABLE is not a defect to bypass. Retain Dev-3 UI ownership; existing fix task remains Dev-1.|
|QA Phạm Gia Kiên + independent PO|After the source/verifier is available, target actual VERIFIED_BQT migration: correct migration-time BASELINE, no fabricated prehistory, rejected missing/mismatched evidence, atomic evidence/event/audit rollback, blocked unverified/prebaseline billing with no invoice, unchanged issued snapshots. Record exact candidate/environment/results and authoritative confirmation.|

Existing evidence reconciliation can close the source gap only if authentic evidence already exists and is supplied. Another synthetic run cannot do so. No specific implementation fix is justified by current evidence alone. If the project cannot obtain external BQT evidence, owner/Lead must separately approve a traceable scope/acceptance disposition; this report does not waive or revise AC12. US-004 remains outside the DONE numerator. RG01–RG06 and navigation restrictions are unchanged.
