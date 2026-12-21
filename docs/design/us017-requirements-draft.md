# US-017 — Draft requirements baseline and decision matrix

**BLOCKED / NOT READY FOR CODING. All new policy below is PROPOSED, not CONFIRMED.** Prepared by PO Đỗ Gia Ngọc under the user instruction to clarify US-017. No receiver, mandate, field allowlist or legal authority has been approved by this document. Human answers are pending; no production code or existing AC is changed.

## Approved sources and scope

Reviewed main92e8d17662d380c1c511fd61d79dec94983ee7a4: [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-017, [RTM](sprint2-requirements-traceability.md), [Decision Log](sprint2-decision-log.md) D-US-017/D-SOURCE, [WBS mapping](sprint2-wbs-ownership.md) and tracked `SE_02_Implementation_WBS.xlsx`. WBS backlog row21 gives **Should**, “Thông tin cho cơ quan chức năng”, filters and controlled list-export screen. This is an approved planning assignment, not authority to disclose resident data. Existing SRS AC01–04 remain PROPOSED. Referenced standalone upstream Product Backlog files are not in the reviewed tracked tree; no external version or stakeholder approval is inferred.

Approved task dependencies below remain unchanged. The SRS's broader source dependencies are US-002/003/004/018/019. US-016 and US-013/021 production qualification are not new blocking predecessors for US-017. If delivery later chooses a managed gateway, its actual security readiness must be reviewed then; this draft does not silently require or reuse an unaccepted export implementation.

## Decision and traceability matrix

| ID | Subject | Existing support | Concrete proposed choice / approval needed | Readiness |
|---|---|---|---|---|
|17-D01|Receiver|SRS explicitly requires receiving organization; none identified|Human supplies exact organization/unit, authorized contact and approval reference; no default or free-text receiver granting authority. A demo receiver such as “Cơ quan Demo A” is synthetic only.|BLOCKED stakeholder|
|17-D02|Mandate/purpose|D-US-017 requires sharing basis and purpose|Human supplies actual request/reference, purpose, valid date/scope and authority. Purpose is mandatory and cannot be inferred from an ADMIN login. Synthetic demo has no real disclosure authority.|BLOCKED stakeholder|
|17-D03|Initiator|SRS proposes ADMIN, not confirmed|ADMIN only for preview/export; ACCOUNTANT, RESIDENT and no-session denied before source access; recheck principal/role/session generation before publication. Lead ACK action permission; current Permission enum contains no dedicated US-017 export permission, so no claim that RBAC is already implemented.|PROPOSED human/Lead|
|17-D04|PII allowlist|D-US-017 recommends minimum allowlist; no approved fields|Propose resident code, full name, household code, apartment code, verified current residence status ONLY if each is justified by D01/02. Names and internal codes remain sensitive. Exclude CCCD/passport, birth date, phone/email/address outside apartment, account IDs/credentials/hash, financial balances/receipts, free-text notes and full event/audit history. Any additional field needs explicit approval.|BLOCKED human field-by-field|
|17-D05|Scope/filter/selection|WBS filters/list screen; SRS scope unconfirmed|Require explicit approved household set and residence-status set; no automatic all-building export. Staff selects rows from preview; selected IDs must belong to approved scope. Current verified residence only, no historical/as-of/age inference; any unverified selected history fails whole request.|PROPOSED human|
|17-D06|Output/delivery|Controlled export contemplated; format and retention pending|Propose UTF-8 CSV, fixed approved column order, proper quoting and formula protection, immutable preview snapshot; no email/API/external upload or automatic delivery. Actual publication boundary/storage/path/cleanup and access mechanism must be Lead-reviewed before CONFIRMED; CSV alone does not authorize raw local PII storage.|PROPOSED human + Lead feasibility|
|17-D07|Validation/errors|Existing proposed AC02/04 require invalid/missing vs empty distinction|Unknown receiver/expired mandate/field outside allowlist/empty or duplicate selection/out-of-scope ID => reject, no artifact. Missing source=>NOT_FOUND; unverifiable/inconsistent source=>INCOMPLETE_DATA; valid zero matches=>empty UI, export disabled. No SQL/PII/secret in error. No partial rows on failure.|PROPOSED|
|17-D08|Audit/authorization|US-019 redaction and actor/session source; export must be audited|Durable redacted intent before publication, outcome after; failed required audit blocks publication. Actor from trusted session, record action/request reference/outcome/count; no names/CSV/free text/full paths in log. Define exact export-success vs user-save wording with delivery contract. No audit TTL/purge invented.|PROPOSED contract ACK|
|17-D09|Read-only/integrity|SRS no unintended data changes; residence/baseline verification rules already approved|One consistent preview snapshot for rows/count; changed source invalidates preview instead of silent stale export; exact approved row selection and fields. No changes to resident/household/finance data, no fictional BASELINE, no cleanup of source rows.|PROPOSED integration; existing source invariants preserved|
|17-D10|Resource/retention|SRS explicitly says retention unresolved|Lead proposes bounded row/byte limit and storage/access/expiry policy compatible with D06 and sensitive data; human approves retention/purpose window. No inheritance of US-021 quotas/24h policy by assumption; no coding until actual numeric boundaries and cleanup are approved.|BLOCKED human/Lead|

## Reusable functionality — inspect before contract ACK

- `HouseholdRepository`/`HouseholdDAO`, resident repositories and US-003 profile validation provide source identity and household relation; they do not grant external sharing authority.
- `CurrentVerifiedResidenceSource` calls `ResidenceTimeline.current` in caller's connection and checks household/projection consistency; `BaselineUnavailableException` and `IncompleteResidenceDataException` must not be converted to a zero count. Reuse verified current status; never infer BQT provenance from synthetic rows.
- US-015 `ResidentStatisticsService`/repository supplies current-snapshot filter/error patterns, not a ready-made US-017 PII export. US-016 snapshot/read-only and late-response fencing are reusable design patterns, not a dependency on US-016 DONE.
- US-018 `Permission`, SessionContext and service guards must enforce initiating role and session generation. Existing profile-read permission is insufficient proof of export permission.
- US-019 `AuditTrail.record(Connection,...)` uses caller's transaction; `SessionAuditTrail` supplies actor. Existing interface is a candidate integration point, not proof of atomic DB/filesystem delivery. Lead must ACK publication and audit sequencing without inventing distributed atomicity.

## Proposed measurable AC refinements (not replacement of confirmed AC)

| Existing AC | Proposed precise contract | Cases |
|---|---|---|
|AC01 PROPOSED|Given approved D01..10 and synthetic fixtures in permitted scope, ADMIN preview returns exact rows/count/allowlisted fields from one verified snapshot; confirm selected rows exports only those rows and columns, with quoted/formula-safe content; source changes force new preview. No source business writes.|17-T01/02/03|
|AC02 PROPOSED|Invalid/missing receiver/mandate/field/filter/selection rejects with safe typed error and no artifact; missing/inconsistent/unverified sources reject entire request. Audit/I/O failure never reports publication or user-save success; no partial disclosure.|17-T04/05/06/07|
|AC03 PROPOSED|ACCOUNTANT/RESIDENT/no session denied before I/O; forged actor/selection cannot broaden scope; logout/relogin/role/principal change invalidates in-flight output. Only approved actor can retrieve according to D06 contract. Audit redacted and business tables unchanged.|17-T08/09/10|
|AC04 PROPOSED|Verified empty returns0/empty with clear state and export disabled; unknown source returns error instead of0. Off-FX work/loading/error state; new filter/dispose clears stale data. QA/PO use independent synthetic TEST at exact SHA, source-before/after comparisons and output/audit evidence.|17-T11/12|

## Acceptance scenarios — synthetic only

Fixture: household DEMO-H1/apartment DEMO-A1 has residents R101 “Nguyễn Demo Một” THUONG_TRU and R102 “Trần Demo Hai” TAM_VANG; DEMO-H2 has R103 outside approved scope. Names/codes are fictional, no real stakeholder verification claimed.

| Case | Input / action | Expected / refusal |
|---|---|---|
|17-T01|Approved H1 + THUONG_TRU preview|Exactly R101,count1; no R102/R103; exact approved columns, no excluded fields|
|17-T02|Select only R101 from two eligible rows|CSV exactly one selected row; consistent preview; correct Unicode/quotes/comma/newline and neutralized formula text|
|17-T03|Source or household/status changes after preview|Stale rejection, no old/new mixed snapshot, explicit re-preview|
|17-T04|Blank/unknown/expired receiver mandate; field CCCD requested|Validation/denial, no source disclosure, no export|
|17-T05|Duplicate IDs, empty selection, R103 injected into H1 request|Reject whole request; no partial artifact|
|17-T06|Missing resident/household or unverified BASELINE|NOT_FOUND/INCOMPLETE_DATA, not0, no fabricated verification|
|17-T07|Intent/completion audit failure or I/O error|Fail closed at approved publication boundary; no false saved/success; cleanup according to ACKed delivery contract|
|17-T08|ADMIN vs ACCOUNTANT/RESIDENT/no session|Only approved ADMIN can proceed; denied calls have no source I/O/payload|
|17-T09|Logout/same-user relogin/role change during query or export|Late result discarded/revoked, no stale publication; authority rechecked|
|17-T10|Successful and failed requests, before/after DB snapshot|Business data identical; audit has trusted actor/outcome/count, no row PII/credential/free text|
|17-T11|Valid filter with0 verified matches vs unknown verification|0/empty/export disabled for former; error for latter|
|17-T12|Slow DB/error/filter switch/dispose plus resource boundary|Responsive FX thread, loading/error, no stale rows; exact limit/limit+1 tests after D10 numeric approval, no silent truncation|

## WBS ownership/dependency handoff

| Task | Owner | Original predecessor tasks |
|---|---|---|
|2.4.3.1.1 requirements|PO Đỗ Gia Ngọc|None|
|2.4.3.2.1 DAO|Dev-2 Nguyễn Hữu Gia Vinh|2.4.3.1.1,2.1.1.2.1,2.1.2.2.1|
|2.4.3.2.2 UI|Dev-1 Nguyễn Quang Minh|2.4.3.1.1|
|2.4.3.2.3 Service/integration|Dev-1 Nguyễn Quang Minh|2.4.3.2.1,2.4.3.2.2,2.1.1.2.3,2.1.2.2.3|
|2.4.3.3.1 QA|Phạm Gia Kiên|2.4.3.2.3,2.1.1.3.2,2.1.2.3.2|
|2.4.3.3.2 fixes|Dev-1 Nguyễn Quang Minh|2.4.3.3.1|
|2.4.3.4.1 acceptance|PO Đỗ Gia Ngọc|2.4.3.3.2|

After actual stakeholder decisions and Lead baseline approval/merge, DAO projection and mock UI can start against ACKed contract; Service must retain original dependencies before integration. At present only requirements review/test design/contract feedback is authorized, no implementation.

## Human approval requested / coding gate

Human PO/operator must provide **D01 receiver, D02 mandate/reference/purpose, D04 per-field allowlist, D05 scope and D06/D10 delivery/retention choices**; confirm D03 role and D07..09 behavior. A proposal to use a fictional organization for demonstration authorizes only isolated synthetic tests, never real resident sharing. Questions have been presented in this session; no response/elapsed time is approval.

Lead must ACK source contract, export authorization action, storage/publication/audit failure handling and numeric resource feasibility; required baseline reviews/checks and merge remain mandatory. No approved SRS/AC/DoD or WBS ownership changed. **Verdict BLOCKED / NOT READY FOR CODING**, not an approval to implement or share data. US-016 acceptance and US-013/021 QA continue independently.
## Current operator-authorized scope — synthetic demo only

Source: the human operator instruction in this session, “Continue the US-017 requirements baseline using the operator-approved synthetic demo scope.” PO records **CONFIRMED operator scope: isolated synthetic demonstration only**. This closes the question of whether PO may prepare a demo baseline, not the question of authority to send actual resident records. No real receiving organization, legal mandate or real PII allowlist is certified.

For that authorized demo, PO selects the existing fictional fixture “Cơ quan Demo A”, purpose “Minh họa quy trình cung cấp danh sách synthetic cho môn học”, and the fictional DEMO-H1/R101/R102 data above. Receiver and purpose must be visibly labelled DEMO/SYNTHETIC, not presented as an actual official request. No actual request number, signer, seal or provenance approval is invented. Data must come from a separately verified synthetic TEST dataset/manifest, never production, legacy BQT copies or anonymized production. File labels and UI must preserve the demo designation.

Demo-only requirements selected by PO for Lead review: ADMIN initiates, other roles denied; preview restricted to explicitly selected synthetic households/statuses; five candidate columns resident code, fictional full name, household code, apartment code and verified synthetic residence status. The existing exclusion list remains; synthetic names do not authorize exporting real names. All12 scenarios remain proposed implementation acceptance tests on these fixtures; none has been executed or marked PASS by this documentation task. The source of any synthetic verification marker must be fixture metadata, never represented as BQT confirmation.

Decision disposition: D01/D02 resolved **only as fictional demo receiver/purpose**, no real disclosure mandate; D03/D04/D05 selected by PO **only for demo baseline review**; D06 delivery/storage/audit publication and D10 numeric resource/retention policies still require Lead technical ACK and baseline approval. D07..09 remain concrete proposed behavior for that review. No external transmission, email/API integration or real stakeholder access is authorized. Retain read-only source behavior and redacted audit requirements; no code is started.

**Readiness: BLOCKED / NOT READY FOR CODING** until Lead reviews and merges the bounded synthetic baseline and resolves delivery/publication/retention/resource contract. Do not wait for real-world legal authority to conduct this authorized synthetic-only requirements review; do not silently expand the demo approval to real-data deployment. WBS/priority/dependencies remain unchanged. US-016 final ACCEPT and US-013/021 gates are independent.