# US-004 AC08/10/11/12 — final supplemental API for Dev-3

WBS 2.1.2.2.1 / 2.1.2.2.3, Dev-2. SRS/Decision Log at main `34c4815` (#35/#45 merged).
This supplements #38 B1–B6; `history(long)` / `record(ResidenceChangeForm)` and the 12-field
ResidenceChange are unchanged. No Service/UI source owned by Dev-1 and no UI source owned by Dev-3 is edited.
Keep #48 DRAFT, no production wiring/merge before QA and the eligibility decisions below.

## Service boundary

All supplemental methods are on ResidenceService and implemented by ResidenceServiceImpl:

```java
ResidentResult<ResidenceChange> correct(ResidenceCorrectionForm form);
ResidentResult<ResidenceChange> register(ResidenceNewResidentForm form);
ResidentResult<ResidenceChange> confirmBaseline(ResidenceBaselineForm form);
ResidentResult<ResidenceVerification> verification(long residentId);

record ResidenceCorrectionForm(long correctsEventId, ResidenceEventType correctedEventType,
    String effectiveDate, String sourceHousehold, String targetHousehold,
    String reason, Long replacementHead);
record ResidenceNewResidentForm(String requestId, ResidentForm resident,
    ResidenceEventType eventType, String effectiveDate, String reason);
record ResidenceBaselineForm(long residentId, ResidenceStatus confirmedStatus,
    ResidenceStatus priorPresentStatus, String evidenceReference, String evidenceSha256,
    String verifiedBy, ResidenceVerificationStatus evidenceKind);
record ResidenceVerification(long residentId, ResidenceVerificationStatus status,
    String evidenceReference, String evidenceSha256, String verifiedBy);
```

Dates are ISO yyyy-MM-dd. Reads require RESIDENT_PROFILE_VIEW (ADMIN/ACCOUNTANT); writes require
RESIDENT_PROFILE_UPDATE; register additionally requires RESIDENT_PROFILE_CREATE. Service guards run before DAO.
Denial is AccessDeniedException. Actor/recordedAt always come from session/clock, never DTO verifiedBy.

## AC08/10 correction

Allowlist is S2-004-01 only: event type/date/source/target/reason. replacementHead is a reconciliation control,
not permission to edit identity, personal fields, original actor or original recording time. BASELINE and
DINH_CHINH are not replacement event types. Call correct(), not the legacy record(DINH_CHINH) form.

Returns a **new** ResidenceChange whose loaiSuKien is the corrected type, correctsEventId points to the
target event, and values are the corrected values. UI resolves Before using that id and After using the new row.
Original rows, including subsequent rows, stay byte-for-byte unchanged. A subsequent correction must target
the current leaf; retrying a superseded leaf is a validation error, never an extra correction or last-write-wins.

Replay removes superseded leaves, follows correction chains, and sorts by effective instant then original
root event id (preserves ordering for same-day events). Whole-chain transitions and source/target continuity
must remain valid. Current status and monthly counts use this projection, not a stale stored after-status of a
later original row. Business history still displays all immutable original and correction rows newest first.
Resident membership/version + correction + redacted audit share one Connection/transaction. Audit before/after
contains only approved keys, including corrects_event_id; free-text reasons stay out of audit.

Historical head reversals/reconciliation that could change the final household/head and involve a present/past
head return fieldErrors["eligibility"] BLOCKED until PO/Dev-1 agree reconciliation. No guessed head restoration.

## AC11 new person, one transaction

UI sends ResidentForm plus SINH/TAM_TRU/CHUYEN_DEN, matching initial event/arrival date, optional reason and a
UUID requestId kept unchanged on retry. New-person event produces THUONG_TRU (SINH/CHUYEN_DEN) or TAM_TRU.
This API does not replace or fork US-002 validation. It composes the unchanged ResidentServiceImpl with
ResidentDAO.inTransaction(Connection), a package-private caller-owned repository adapter. All adapter reads,
resident creation, initial event, request ledger and both audit records use that same JDBC Connection.

Existing US-002 format/age/date/CCCD/head rules apply. No head replacement is implicitly confirmed by the new
form; existing-head confirmation is rejected without a partial insert. New initial event is sufficient to
establish this identity's start; it is not a fabricated BQT BASELINE. Before its effective date it is not counted.

Request ledger stores UUID/hash/event id, not the form/PII. Same key + same payload returns the original event
without extra rows/audit. Same key + changed payload -> request_id error. Concurrent retries serialize and
unique resident keys prevent a second identity. Event/audit/ledger failures roll back the resident and earlier logs.
Dev-1/Dev-3 must route the new-person UI through register(), never create() then record() in separate commits.

## AC12 evidence modes — Lead decision: no real BQT evidence currently exists

ResidenceVerificationStatus separates VERIFIED_BQT, SYNTHETIC_TEST_ONLY and UNVERIFIED; new identities from
register() use NOT_REQUIRED_NEW_RESIDENT. verification(id) exposes the mode without changing ResidenceHistory.
Dev-3 must use this mode for the banner; a simulated BASELINE must not be labelled as real BQT verification.

Production constructor defaults to BaselineEvidenceVerifier.UNAVAILABLE. An authorized server composition must
inject a verifier matching the exact trusted BQT register (id/status/prior-status/reference/hash/verifier/mode);
a caller-supplied reference/hash alone is not proof. No such real register is supplied or invented in this PR.
The legacy confirmBaseline(id,status) overload returns a baseline error; it cannot assert verification.

Test composition alone uses BaselineEvidenceVerifier.syntheticTestOnly(predicate). It additionally requires
BLUEMOON_MYSQL_TEST=1, a *_test catalog, evidenceKind=SYNTHETIC_TEST_ONLY, reference starting with that marker,
and verifiedBy exactly SYNTHETIC_TEST_ONLY. Demo/production catalogs reject this mode. Persisted synthetic
proof remains synthetic; history/counts fail closed outside the opted-in test context. It cannot be relabelled
VERIFIED_BQT. No real report number/person is assigned to a synthetic fixture.

TAM_VANG requires explicit verified prior THUONG_TRU/TAM_TRU. Active baseline requires matching explicit prior;
terminal baseline may leave an unknown prior null. Missing/invalid/mismatched evidence or prior -> baseline error.
Event + append-only evidence ledger + audit commit atomically at the actual migration clock instant. No past
residence timeline is invented. Legacy BASELINE rows without valid proof remain UNVERIFIED, never auto-promoted.
Cutoff remains 00:00 first day, Asia/Bangkok. Unverified/pre-baseline history blocks billing with key baseline;
published invoices/lines are never changed by registration, migration or correction.

## Error keys / unresolved PO decisions

| Key | Meaning |
|---|---|
| baseline | Missing/untrusted evidence, missing prior, unknown/pre-migration history; not an infrastructure retry |
| dinh_chinh | Allowlist, superseded target or replay/chain failure |
| ngay_hieu_luc, ma_ho_dich, ghi_chu | Date/household/reason validation |
| request_id | Missing/noncanonical UUID or payload conflict |
| eligibility | BLOCKED PO decision; no business/audit rows written |
| US-002 field keys | Returned by the unchanged ResidentServiceImpl validation |

Eligibility TAM_VANG / no verified history / terminal status is **not a newly approved reject policy**.
Both ResidentUpdateDAO (US-003) and ResidenceDAO (US-004) stop these uncertain assignments with eligibility
until PO decides; no migration/history also cannot establish eligibility. Proposed PO policy: only known
THUONG_TRU/TAM_TRU may be selected, TAM_VANG requires an explicit decision, terminal/unknown require a separate
decision. US-003 Service/UI remain Dev-1's scope; Dev-1 should display the new error key in joint integration.

## Migration and AC12 mapping

Apply us003_resident_version.sql, us004_residence_history.sql, **us004_completion.sql**, us019_audit_log.sql.
Completion adds append-only evidence, typed evidence kind (old rows default UNVERIFIED), and registration ledger;
unknown terminal prior is nullable rather than invented. DDL needs a maintenance window. No production/demo seed
is added; all simulated evidence is generated only in test fixtures against a disposable scoped test schema.

| AC12 area | Result |
|---|---|
| Synthetic valid/absent/invalid proof and TAM_VANG valid/missing prior | PASS in isolated MySQL tests; explicitly SYNTHETIC_TEST_ONLY |
| Atomic evidence/event/audit rollback, Bangkok cutoff, published snapshot immutability | PASS in isolated MySQL tests |
| Actual BQT data acceptance | NOT RUN / PARTIAL: Lead confirms no real evidence exists; no real backfill |
| Future trusted BQT import | API ready; requires actual reviewed register and QA, not fake evidence |
| Eligibility/head reversal | BLOCKED PO decision; independent AC11/12 work continues |
