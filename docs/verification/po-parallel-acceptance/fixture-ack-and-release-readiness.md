**CURRENT US022 delta:** [Final fixture ACK against formally approved ff474514](us022-final-fixture-delta-ack.md) supersedes the historical F1/F2/F4/F5 OPEN/provisional-binding passages below. Findings CLOSED at design level per Lead6460278119; no runtime/coding/merge authorization. US013/021 readiness below is historical evidence context, not re-reviewed by this US022-only delta.

# Fixture ACK and acceptance readiness — no new approval/implementation

## US022 PO business-fixture ACK

**ACK business-level fixtures/oracles in this package against approved #108**: household-scoped selection, MOTO100000/CAR1000000 configuration,2MOTO+1CAR1200000 parking subtotal, first-day00:00 Asia/Bangkok half-open membership, exact±1second, atomic transfer/correction/issued-cutoff freeze, canonical duplicate, retry same/changed request, activation2027-01 with exact legacyPHI_GUI_XE replacement and unchanged historical arithmetic/snapshots. V01–V20 remain NOT RUN. This ACK does NOT close F1/F2/F4/F5, approve #112 or authorize UI/DAO/Service coding.

[Dev-1 Q1–Q6](https://github.com/ngocdg103/it3180-SE02/pull/113#issuecomment-7947416509) describes #112 proposal43a8fdc747a125f14cf93024133c2a59c664af27/tree8de0153061f6e6da9c61902b314bb6452029dff4, not final Lead contract ACK. No unbounded listAll: use explicit nonblank household; current fixture H-DEMO-1 slice only, H-DEMO-2 for transfer, client filters cannot widen server scope. Optional bounded search<=100 and proactive mutation-enabled query are NOT required by this ACK, and not new baseline API.

|Q / finding dependency|Fixture reconciliation after final contract approval|
|---|---|
|Q1|Bind listByHousehold(maHo), reject blank household; do not turn multiple fixture households into unbounded browsing.|
|Q2 /F1,F4|Map conceptual vehicle/membership/type labels to exact immutable revision IDs and expectedVersion/expectedMembershipRevisionId/expectedTypeRevisionId; V04/V08/V09/V14/V15 results depend on retained revision and source-snapshot representation. No invented executable migration/data rows before ACK.|
|Q3,Q4 /F2|Closed correction-reason enum, typed VehicleField and safe metadata actor binding; no raw plate/free-text audit. V10/11/V14 fixtures must match final action/catalog/redaction implementation. Disabled capability remains server-authoritative; reactive banner may consume typed refusal, not bypass it.|
|Q5 /F4|On UNKNOWN retain exact original UUID+DTO, no client digest computation or new UUID/edited pending payload. Bind durable original-result replay before stale check to final ledger/revision contract (V15); PO ACKs approved idempotence semantics, not unreviewed digest/ledger implementation.|
|Q6|Convert explicit Asia/Bangkok local date/time to UTC Instant; date-only00:00; retain second precision for V03/V16, never workstation default timezone.|
|F1/F5 /V17–20|Exact per-type fee-method enums/source refs, invoice-line composite key/consumer CHECKs, reader-first migration/rollback fixtures require final #112 correction and owner ACK. Preserve approved amounts/activation/freeze; do not assume a scalar count or old-method alias is sufficient.|

Normative V01–20 count remains20. Repeated schedules, lock barriers, seed permutations or Eng-S1..S4 are supplemental parameterized engineering evidence mapped to existing V09/V15/V16/V19/V20, not substitute PASS results or added business AC. Required all-publication/fence coverage within V16 remains mandatory even if individual probes are labelled engineering.

Handoff recipients: Dev-1 API/Service, Dev-2 assigned DAO/fix work only after actual ownership activation and Lead reserve, Dev-3 household-scoped mock UI, QA independent exact-SHA verification. Effective DAO remains original owner until approved reassignment, no capacity/commitment change. Corrected contract source is authoritative after Lead review; prepared JSON uses conceptual bindings and must not prescribe contested DDL.

## US013/US021 final acceptance readiness

Source: [Lead final test-gate disposition](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7910316528), [PO104 decision](https://github.com/ngocdg103/it3180-SE02/pull/104). Latest inspected PR98 remains OPEN/Draft at0060ce45c4413984bda5a4745ac2a53bf505e92a. This checklist supersedes stale assumptions that original BLK01 itself still needs a new fix: Lead retains supplied QA BLK01/TOOL01 CLOSED, OBS-UNIT-01 closure and OBS-UNIT-02 nonblocking environment-sensitive observation. Historical error stays historical, not erased. No independent raw QA artifact review or new QA execution is claimed here.

|Gate family|Required evidence / owner action|Readiness distinction|
|---|---|---|
|EV-01 access|Existing independent QA report, sequential20/20 and original19/20+ERROR artifacts, exact candidate/runner and commands, manual ME-T11/13/OBS-OS references in durable accessible sanitized location|OPEN in latest reviewed Lead disposition; QA/operator owns existing evidence transfer. PO only reviews accessible references and records completeness; does not recreate/transfer artifacts or rerun matrix.|
|Code merge|EV01 attachment/review; formal exact-HEAD review under DEC13; current main/source identity/compatibility, required reviews/checks/protection, explicit authorized Ready/merge action; keep navigation off|Engineering technical ACK alone is not merge permission; installed-production RG gates do not themselves forbid code-only merge after actual premerge gates. No merge performed here.|
|Sprint acceptance|Independent PO US013AC01–04 and US021AC01/02/AC03-R1/04+ME-T01–13 on eventual exact integrated SHA; full evidence and required QA/merge/final identity gates|No automatic ACCEPT/DONE from engineering counts, summaries, source identity or docs package. Do not add repeated executions as unique tests; prior ERROR retains provenance.|
|RG01 production|Actual legacy BQT provenance/import verification for real-data scope; legitimate stakeholder/verified source|External dependency, not filled by synthetic data; no real-data approval fabricated.|
|RG02 production|Installed principal/roles/alternate-host/PROXY/DEFINER/trigger/grants inventory and actual denial proof|OPEN operational qualification; operator/Lead owns installed evidence.|
|RG03 production|Actual hostname/CA/TLS runtime qualification|OPEN; test TLS is not installed-production certificate proof.|
|RG04 production|Actual Windows protected installation/service identity/secret/file ACL and tamper denial|OPEN; local test ACL or write-denial alone does not qualify production packaging.|
|RG05 production|Actual credential retirement/pool fencing/rollback rehearsal|OPEN; qualified versions and CLI vs Java evidence must stay distinct.|
|RG06 production/navigation|Required manual/QA/PO mapping and separate explicit production/navigation authorization after applicable RG01–05|OPEN; navigation disabled, no production activation granted here.|

Retained limitations: manual OS ENOSPC NOT RUN/PARTIAL-BLOCKED; historical manual7/8PASS+1PARTIAL-BLOCKED is not8/8. ACL write-denied/partial cleanup proves tested I/O paths only; real disk exhaustion not inferred. No extra mandatory VHD test is invented, but required safe I/O/cleanup/no-false-save behavior needs existing mapped evidence. Actual MySQL8.4.13 retirement CLI NOT RUN (live8.0.46/8.4.0 only); Java8.4.13 results are not CLI qualification. This is not an unconditional merge blocker if no such platform claim is made. OBS-OS-01/02 nonblocking backlog, not fixed/closed; escalate only if evidence reveals AC/security impact.

Remaining owner actions are evidence location/access (EV01), actual operational stakeholder/production scope and eventual release/navigation decision; existing requirements/roles/session/delivery rules are not reopened. Specific AuditLog purge duration remains pending under existing preserve/no-purge policy, not a new task or arbitrary retention number. No new product development required absent an actual defect/missing approved contract. No US023 commitment/coding or interference with US017/PR98 retest/transfer workflow.