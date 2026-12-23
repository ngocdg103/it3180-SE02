# QA Report — US-022 Final Independent Verification & US-023 Acceptance Gap Closure

- **Timestamp:** `2026-12-23T11:57+07:00`
- **Workspace:** `<workspace>` (Windows 11, PowerShell 5.1, JDK `17.0.12`, Maven `3.9.9` `-o -B`, WSL2 Docker `mysql:8.0` / `8.0.46` & `mysql:8.4.0`, TLS `VERIFY_IDENTITY`)
- **Current `origin/main`:** `53d712c209726732c0a7f2582eb3f7fb139f1e5b` (PR `#129` PO closure docs merged; candidates `7d52020` and `0a8437b` remain anchored on `96b141251fd7eff8512e45f573120b311feaeca3`, tree `ce40f5f2560898d3d5d8b4eca25e573c924d4539`)
- **Evidence PR `#130` (`docs/lead-us022-us023-closure`):** `c92b4551766d385a54efedd852b1932c6bdea07e` — **Manifest independently verified `9/9 EXACT MATCH`** against committed Git blob bytes (`case-results.json` + 8 raw Maven logs).

## Separate Final Verdicts

| Story | Frozen Candidate HEAD / Tree | Independent Verdict | Governance / Merge Status |
|---|---|---|---|
| **US-022** | `integration/us022-rolling` **`7d520200762f7b10d61e6bab957203e05c2171f5`** / tree `03e11784416eec712658c122e2a952aeed33ef35` | **PASS (CONDITIONAL — INDEPENDENT TECHNICAL QA COMPLETE)** | `0` P0/P1/P2 defects found. All fresh independent runs GREEN (`108/108` offline Java, `8/8` Python non-opt-in, `9/9` live attestation & trigger tamper on BOTH engines, **`67/67` attested live IT on MySQL `8.0.46` AND `67/67` on MySQL `8.4.0`**). **NO `main` merge, NO production migration/navigation, NO `DONE` declaration** pending formal Lead/non-author review of `7d52020`, PO acceptance, Owner authorization, and open `RG01–RG06`. |
| **US-023** | `integration/us023-rolling` **`0a8437b780a890420890b938f79fc8772e7d8f58`** / tree `7b5536cab2b701fb9fb7787145f88d7e543b19f5` | **PASS (CONDITIONAL — ACCEPTANCE GAPS CLOSED ON RESTRICTED DUAL-ENGINE)** | All 3 previously closed technical blockers (`BLK-01`, `BLK-02`, `DEP-01`) preserved. **Fresh `3/3` `QaUs023GapClosureIT` PASS on BOTH MySQL `8.0.46` (`qa23b_80_desktop`) AND MySQL `8.4.0` (`qa23b_84_desktop`)** closing populated `US-007/008/016` invariance and real `UtilityController -> UtilityServiceImpl -> UtilityDAO -> MySQL` restricted E2E (including ambiguous commit retry reconciliation). **NO `main` merge, NO production migration/navigation, NO `DONE` declaration** pending formal review, PO acceptance, Owner authorization, and open `RG01–RG06`. |

> **Historical separation notice:** Earlier independent US-022 `185/185` results apply **only** to superseded rolling commit `b33d7cd04670b2cba3ee3aa817c1c69f75cd4886` (`reports/QA_US-022_20261223_003207.md`). They are **NOT** presented as fresh results for `7d52020`. All US-022 results in Section 1 below are **fresh independent executions** on exact frozen commit `7d520200762f7b10d61e6bab957203e05c2171f5`.

---

## PRIORITY A — US-022 Final Independent Verification (`7d52020`)

### A.1 Candidate Identity & Ancestry
- **Branch:** `integration/us022-rolling`
- **HEAD:** `7d520200762f7b10d61e6bab957203e05c2171f5`
- **Tree:** `03e11784416eec712658c122e2a952aeed33ef35`
- **Lead handoff:** PR `#118` `#issuecomment-7978953434` (`NHGVinh`)
- **Evidence PR:** PR `#130` (`c92b4551766d385a54efedd852b1932c6bdea07e`) — `9/9` manifest entries exact Git blob SHA-256 match.
- **Confirmed ancestors:** PR `#118` `a653cb04ebf7f1e89bf04cc40669fc1d71235448`, PR `#119` `d1bcfe207fbf1e66c49a2e390facf2a921dfd47c`, PR `#120` `0f42baae009b6c93fb37f2e528dc01618c2ade7b`.

### A.2 Fresh Independent Test Executions on `7d52020`

| Suite | Engine / Mode | PASS | FAIL | ERROR | SKIP | Notes |
|---|---|---:|---:|---:|---:|---|
| Offline Maven (`AuthServiceTest` 12, `BillingCalculatorTest` 18, `BillingServiceTest` 47, `SessionCommitAdmissionTest` 4, `VehicleUiTest` 12, `ProductionNavigationTest` 4, `VehicleServiceTest` 5, `VehicleContractTest` 4, `VehicleBillingConfigTest` 2) | JDK 17 / Maven `-o -B` | **108** | 0 | 0 | 0 | `BUILD SUCCESS` (`02:29 min`, nav disabled confirmed) |
| Python Provisioning & Fixture Guard (`test_fixture_guard.py` 4, `test_provision_triggers.py` 4; 5 opt-in `OperatorProvisionMySqlTest` skipped) | WSL2 Python 3 | **8** | 0 | 0 | 5 | `OK` (`0.367s`) |
| Official `provision.py --desktop-only --test-fixture` | MySQL `8.0.46` (`13380`, `us022_dev2_qa80_test`, `qa22a_80_desktop`) | **1** | 0 | 0 | 0 | `rc=0`, `27` scoped grants, TLS `TLS_AES_256_GCM_SHA384` |
| Official `provision.py --desktop-only --test-fixture` | MySQL `8.4.0` (`13384`, `us022_dev2_qa84_test`, `qa22a_84_desktop`) | **1** | 0 | 0 | 0 | `rc=0`, `27` scoped grants, TLS `TLS_AES_256_GCM_SHA384` |
| Live Attestation & Protective Trigger Guard (`test_us022_attestation_and_triggers.py`: `ATT-01..06`, `TRG-01..03`) | MySQL `8.0.46` (`13380`) | **9** | 0 | 0 | 0 | Valid passes; missing, stale (>300s), wrong-nonce, wrong-fixture identity, tampered MAC/payload, missing `trg_vpk_immutable_update`, tampered trigger body all rejected; restored clean DB passes |
| Live Attestation & Protective Trigger Guard (`test_us022_attestation_and_triggers.py`: `ATT-01..06`, `TRG-01..03`) | MySQL `8.4.0` (`13384`) | **9** | 0 | 0 | 0 | Identical `9/9 PASS` |
| **Attested Live IT via official `run_fixture.py` + `TrustedFixtureGuard.verify`** (`LeadBillingWiringMySqlIT` 39 + `VehicleMySqlIT` 28) | MySQL `8.0.46` (`13380`, `qa22a_80_desktop`) | **67** | 0 | 0 | 0 | `Fresh fixture verified: 8.0.46 us022_dev2_qa80_test qa22a_80_desktop@127.0.0.1 11 protective bodies`; `RUN_FIXTURE us022_80 EXIT=0`; `LeadBillingWiringMySqlIT` 39/39 (`40.12s`) + `VehicleMySqlIT` 28/28 (`25.43s`) |
| **Attested Live IT via official `run_fixture.py` + `TrustedFixtureGuard.verify`** (`LeadBillingWiringMySqlIT` 39 + `VehicleMySqlIT` 28) | MySQL `8.4.0` (`13384`, `qa22a_84_desktop`) | **67** | 0 | 0 | 0 | `Fresh fixture verified: 8.4.0 us022_dev2_qa84_test qa22a_84_desktop@127.0.0.1 11 protective bodies`; `RUN_FIXTURE us022_84 EXIT=0`; `LeadBillingWiringMySqlIT` 39/39 (`40.30s`) + `VehicleMySqlIT` 28/28 (`24.12s`) |

> **Test-harness adaptation disclosure (zero repo modifications):**
> 1. Windows JDK 17 `DriverManager` requires a `PKCS12` truststore (`truststore.p12` built from `ca.pem` via `keytool -importcert`) rather than `trustCertificateKeyStoreType=PEM`.
> 2. Windows `python.exe` (3.14.3) lacks `pymysql`, so a disposable 10-line native `python.exe` launcher (compiled with built-in `csc.exe` into `.qa-tmp/pyshim/python.exe` and deleted during cleanup) forwarded `TrustedFixtureGuard`'s `ProcessBuilder("python", "tools/managed-export/fixture_guard.py", ...)` invocation to `wsl.exe -e python3`.
> 3. Initial invocations on `8.0.46` failed purely on harness config (`PEM not found`, missing `us022.mysql.user/password`, missing `sslMode=VERIFY_IDENTITY` inside `scoped_*.properties`, and `python.exe` missing `pymysql`). After fixing those harness inputs, both `8.0.46` and `8.4.0` passed `67/67` on the first complete run.

### A.3 US-022 Verification Checklist & Acceptance Mapping

| Requirement Area | Status | Evidence on `7d52020` |
|---|---|---|
| F1 session lifecycle, stale login, commit admission | **PASS** | `AuthServiceTest` `12/12`, `SessionCommitAdmissionTest` `4/4`; `AuthService.java`, `SessionContext.java`, `AccountDAO.java` unchanged from previously verified F1 fix; `OBS-US022-F1-01` disposed as contract-aligned cancellation semantics (see A.4). |
| F2 billing configuration & source extraction | **PASS** | `BillingCalculatorTest` `18/18`, `BillingServiceTest` `47/47`, `VehicleBillingConfigTest` `2/2`, `LeadBillingWiringMySqlIT` `39/39` on BOTH `8.0.46` and `8.4.0`. |
| Trusted fixture attestation & actual guard invocation | **PASS** | Official `run_fixture.py` invoked `TrustedFixtureGuard.verify` from **both** `LeadBillingWiringMySqlIT` and `VehicleMySqlIT` (`11 protective bodies` verified against both operator and restricted live identities on BOTH engines). |
| Official restricted provisioning (`8.0.46` & `8.4.0`) | **PASS** | `provision.py --desktop-only --test-fixture` `rc=0`, `27` scoped grants, TLS `VERIFY_IDENTITY` on both engines. |
| Missing, stale, wrong-fixture & tampered attestation rejection | **PASS** | `ATT-01..06` `6/6 PASS` on both engines + `test_fixture_guard.py` `4/4 PASS`. |
| Missing & tampered protective triggers | **PASS** | `TRG-01..03` `3/3 PASS` on both engines (`trg_vpk_immutable_update` dropped & body replaced; both rejected; restored clean DB passes). |
| Preactivation & disabled behavior | **PASS** | `preactivationMustKeepLegacyAndAvoidVehicleFees`, `disabledConfigurationMustKeepLegacyBilling`, `missingConfigurationMustNotSilentlyLoadInactiveSources` PASS on both engines (`BILLING_WIRING preactivationGenerate=SUCCESS`). |
| Legacy billing preservation | **PASS** | Verified by `preactivationMustKeepLegacyAndAvoidVehicleFees`, `disabledConfigurationMustKeepLegacyBilling`, and `activeFeeMappingMustMatchCategoryAndCannotSuppressLegacyWhenIncomplete`. |
| Active cutoff boundaries | **PASS** | `activeCutoffIsInclusiveAndDuplicateDoesNotRewriteIssuedSources` & `reuseClosesTypeAndMembershipAtExactBoundary` PASS on both engines. |
| Verified vehicle identity/type/membership sources | **PASS** | `activeBillingMustLoadVerifiedVehicleSources`, `missingEffectiveTypeFailsClosedInsteadOfOmittingVehicle`, `missingIdentityFailsClosedInsteadOfOmittingVehicle`, `overlappingTypesAndMembershipsCannotDoubleCount`, `sourceRefsUseCallerSnapshotAndRejectAmbiguousOrMissingType` PASS on both engines. |
| Snapshot & source persistence | **PASS** | `activeGeneratePeriodMustPersistVehicleSourcesAndReplaceLegacy` (`BILLING_WIRING activeGenerate=SUCCESS`) & `officialInvoiceSourceCompositeFksRejectEachForeignVehicleRevision` PASS on both engines. |
| Atomic rollback | **PASS** | `deniedAdmissionAndAuditFailureRollbackAllWrites`, `deniedAdmissionAndAuditFailureRollbackAllWrites`, `realAuditInsertThenFailureRollsBackDomainLedgerAndAudit`, `publishedRestrictedDesktopExecutesServiceAuditAndAtomicRollback`, `failedConcurrentClaimantRollsBackAndWaitingOriginalUuidCanExecute` PASS on both engines. |
| Issued invoice immutability | **PASS** | `activeCutoffIsInclusiveAndDuplicateDoesNotRewriteIssuedSources` & `completedReceiptReplaysExactOriginalAfterDisplayCorrection` PASS on both engines. |

### A.4 Disposition of Outstanding US-022 Observations
- **`OBS-US022-GUARD-01` (`information_schema.triggers` visibility under restricted desktop user):** **CLOSED** — `7d52020` replaces direct restricted metadata querying with `run_fixture.py` + `fixture_guard.py` + `TrustedFixtureGuard.verify` (operator checks 11 protective bodies; runtime checks restricted live identity & grants). No extra runtime privileges granted.
- **`OBS-US022-F2-01` (`BillingDAO.loadVerifiedVehicleSourcesAt` hardening):** **CLOSED** — reviewed in `7d52020` (`BillingDAO.java`): 5s query timeout on fence/config/source queries, `LEFT JOIN`/`wasNull`, missing/overlapping revision rejection, active fee-method mapping, fail-closed incomplete config.
- **`OBS-US022-F1-01` (Canceled login returning `AuthStatus.INVALID_CREDENTIALS`):** **CLOSED (No Defect)** — cancellation semantics do not publish a session or increment `failed_attempts`; `AccountDAO` serializes state transitions via `SELECT ... FOR UPDATE`.
- **Historical `b33d7cd` note & Lead initial `59 PASS / 3 FAIL` fixture log:** Preserved separately; not overwritten.

---

## PRIORITY B — US-023 Acceptance Evidence Gap Closure (`0a8437b`)

### B.1 Fresh Gap-Closure Execution (`QaUs023GapClosureIT`) on Official Restricted Dual-Engine Fixtures

Executed against `integration/us023-rolling` (`0a8437b780a890420890b938f79fc8772e7d8f58`) over TLS `VERIFY_IDENTITY` using **official restricted desktop accounts** provisioned via `provision.py --desktop-only --test-fixture` (`30` scoped grants each):

| Test Case | MySQL `8.0.46` (`qa23b_80_desktop`) | MySQL `8.4.0` (`qa23b_84_desktop`) | Evidence Output |
|---|---|---|---|
| `gap01_populatedBillingAndReportingInvariance` | **PASS** | **PASS** | Populated `US-007`/`US-008`/`US-016` fixture (`2` invoices `HD-202612-H1` `DONG_THIEU` `750,000`/`600,000`, `HD-202612-H2` `DA_DONG_DU` `1,000,000`/`1,000,000`, `2` `phieu_thu` receipts). `FinanceReportDAO.readPeriodSnapshot("2026-12")` before == after: `GAP01_INVAR_OK=invoices:2,receipts:2,total:1750000.00,paid:1600000.00,debt:150000.00,rate:91.43,delta:0` (zero change across `billing_periods`, `invoices`, `invoice_lines`, `phieu_thu`, `fee_types`, `vehicle_identity_revisions`). |
| `gap02_realUiToServiceToDaoRestrictedE2E` | **PASS** | **PASS** | Real `UtilityController` → `UtilityServiceImpl` → `UtilityDAO` → MySQL (restricted): `ACCOUNTANT` registers `" \u00A0000UiQa-... "` → table shows `UNPAID/v0/P0001` → confirms full → table refreshes `PAID/v1` + 2 redacted `audit_logs`; `ADMIN` read-only disables mutation buttons and loads rows; `RESIDENT` disables root with `0` service calls. |
| `gap03_realUiAmbiguousCommitEntersPendingAndReconciles` | **PASS** | **PASS** | Real `UtilityController` + `UtilityServiceImpl` + `UtilityDAO` proxy drops `commit()` reply after real commit → `retryPendingButton` becomes visible (`UNKNOWN_PENDING`) → Retry reconciles durable receipt, hides `retryPendingButton`, auto-reloads table (`rows:1, req:1, audit:1`, zero duplicates). |
| **Total (`QaUs023GapClosureIT`)** | **`3/3 PASS` (`9.442s`)** | **`3/3 PASS` (`9.034s`)** | `BUILD SUCCESS` on both engines |

> **Harness-note transparency:** Initial runs hit (a) `Zero date value prohibited` on `billing_periods.created_at` in our seed script (fixed with `NOW()`), and (b) `gap03` checked `retryBtn.isDisabled()` instead of `retryBtn.isVisible()` (`UtilityController.updateActionStates()` intentionally hides `retryPendingButton` via `setVisible(showPending)` / `setManaged(showPending)` when `pendingMutation == null`). After correcting those test assertions, both engines passed `3/3`.

### B.2 Explicit Disposition of Skipped `OperatorProvisionMySqlTest` (5 cases)
- `tools/managed-export/test_operator_provision.py` contains 5 `@unittest.skipUnless(ME_OPERATOR_PROVISION_TEST == '1')` tests covering `operator_provision.py` (`_backup` and `_residence` DCL provisioning/relock from US-019/US-021).
- **Disposition:** **OUTSIDE the applicable US-023 acceptance matrix** (US-023 uses only the `provision.py` desktop identity; zero `_backup`/`_residence` DCL changes). Not a US-023 acceptance gap.

### B.3 Preservation of Earlier / External Limitations
- **Standalone PR `#128` (`ae7e2ee`):** `provision.py --desktop-only --test-fixture` failed (`rc=1`, `Desktop allowlist accepts base tables only; no DEFINER views`) because `provision_desktop()` omitted `create_test_source`; full `provision.py --test-fixture` passed (`rc=0`, 12 triggers). This standalone failure is **preserved separately** from rolling `0a8437b`, where `--desktop-only --test-fixture` passes (`rc=0`, 20 triggers).
- **Dev-3 supplementary E2E report (PR `#128` `#issuecomment-7979011146`):** Its 5 real E2E flows ran on **MySQL `8.4.13`** with **`root`** on a disposable `*_test` schema. That limitation is preserved; the new `QaUs023GapClosureIT` above supplements it with official **restricted** desktop fixtures on both supported engines (`8.0.46` and `8.4.0`).

### B.4 Case-by-Case US-023 Matrix

#### `U01–U20` (Service & Integrated Evidence)
| Case | Unit (`UtilityServiceTest` `0a8437b`, prior run) | Live Restricted / Integrated Evidence (`8.0.46` & `8.4.0`) | Status |
|---|---|---|---|
| U01 | `u01RecordHasExactAmountAndImmutableApartment` PASS | `QaUs023FullOracleIT` (`13/13`, prior `11:14:58`) + `QaUs023GapClosureIT#gap02` (fresh) | **PASS** |
| U02 | `u02ConfirmationUsesFullAmountAndExactlyOneAudit` PASS | `QaUs023GapClosureIT#gap01,gap02` (fresh, exact `audit_logs` count = 1) | **PASS** |
| U03 | `u03BusinessKeyEqualReturnsCurrentPaidWithoutDuplicateAuditOrSnapshotRead` PASS | `UtilityServiceMySqlIT` (`1/1`) + `QaUs023FullOracleIT` | **PASS** |
| U04 | `u04SameBusinessKeyDifferentPayloadRollsBackClaim` PASS | `QaUs023FullOracleIT` (`13/13` both engines) | **PASS** |
| U05 | `u05InvoiceNormalizationPreservesCaseZerosAndUnicodeCodePoints` PASS | `UtilityMySqlIT` (`1/1`) + `QaUs023FullOracleIT` (`BLK02-01/02`) + `gap02` | **PASS** |
| U06 | `u06OriginalUuidReceiptRemainsUnpaidAfterConfirmationAndRelogin` PASS | `QaUs023GapClosureIT#gap01` (fresh) + `QaUs023FullOracleIT#ORA-05` | **PASS** |
| U07 | `u07AuthorizationDeniesAllProtectedCallsAndAdminIsReadOnly` PASS | `QaUs023GapClosureIT#gap02` (fresh: `ADMIN` read-only, `RESIDENT` 0 calls) | **PASS** |
| U08 | `u08AuditFailureSuccessfulRollbackIsDefinitiveAndAtomic` PASS | `QaUs023FullOracleIT#ORA-01` (both engines) | **PASS** |
| U09 | `u09AdmissionDeniedRollsBackAndPublishesNoStaleSuccess` PASS | `QaUs023FullOracleIT#ORA-04` (both engines) | **PASS** |
| U10 | `u10ConcurrentConfirmationSerializesToOneSuccessAndOneConflict` PASS | `QaUs023FullOracleIT#U07` (both engines: 1 `SUCCESS`, 1 `ALREADY_CONFIRMED`) | **PASS** |
| U11 | `u11VerifiedEmptyIsDistinctFromMissingSourceAndStaleReadIsSuppressed` PASS | Unit PASS; live stale-read cancellation not separately re-run on MySQL | **PASS (unit) / NOT RUN (live stale-read)** |
| U12 | `u12NoResidentialBillingPortOrAuditExpansion` PASS | `QaUs023GapClosureIT#gap01` (fresh populated `US-007/008/016` invariance, delta=0) | **PASS** |
| U13 | `u13MoneyBoundariesHaveNoRoundingOrOverflow` PASS | Unit PASS (`UtilityContractTest` 3/3 + `UtilityServiceTest`) | **PASS (unit)** |
| U14 | `u14NullRequestsAndBadIdsAvoidRepository` PASS | Unit PASS | **PASS (unit)** |
| U15 | `u15UuidMismatchAndCrossActorNeverLoadReceiptOrDisclosePayload` PASS | `QaUs023FullOracleIT#ORA-05/06` (actor 72 gets `IDEMPOTENCY_PAYLOAD_MISMATCH`) | **PASS** |
| U16 | `u16BusinessKeyDuplicateRaceUsesCurrentLockingWinner` PASS | `QaUs023FullOracleIT#BLK01` (`REPEATABLE_READ` snapshot probe both engines) | **PASS** |
| U17 | `u17RollbackFailureAndAmbiguousCommitAreUnknown` PASS | `QaUs023FullOracleIT#ORA-02/03` + `QaUs023GapClosureIT#gap03` (fresh) | **PASS** |
| U18 | `u18StaleVersionAndAlreadyConfirmedDoNotCommitClaims` PASS | Unit PASS + `QaUs023FullOracleIT#U07` | **PASS** |
| U19 | `u19LaterDefinitiveRetryRejectionDoesNotFabricateOriginalSuccess` PASS | `QaUs023FullOracleIT#ORA-06` + `UtilityUiTest` | **PASS** |
| U20 | `u20SessionLossAfterAdmissionSuppressesSuccessButAllowsAuthorizedDurableRecovery` PASS | `QaUs023FullOracleIT#ORA-04/05` | **PASS** |

#### `UI-U01–UI-U12` (UI Matrix)
| Case | Mock UI (`UtilityUiTest`, prior `15/15 PASS`) | Live Restricted UI→Service→DAO→MySQL (`QaUs023GapClosureIT` fresh) | Status |
|---|---|---|---|
| UI-U01 | `uiU01AccountantRecordsObligationOffFxWithTrimmedInvoice` PASS | `gap02` PASS (both engines) | **PASS** |
| UI-U02 | `uiU02SeparateFullConfirmationRefreshesRowToPaid` PASS | `gap02` PASS (both engines) | **PASS** |
| UI-U03 | `uiU03DuplicateEqualPayloadReconcilesCurrentStateAndMismatchConflicts` PASS | Covered at Service/DAO layer (`ORA-05/06`); UI mock PASS | **PASS (mock UI + live Service)** |
| UI-U04 | `uiU04ClientValidationPreservesCaseAndRejectsInvalidInvoiceOrPeriod` PASS | `gap02` trims `\u00A0` & preserves case live; invalid dialog inputs mock PASS | **PASS** |
| UI-U05 | `uiU05WholeVndMoneyBoundsEnforcedWithoutRounding` PASS | Mock UI PASS + `UtilityContractTest` | **PASS (mock UI)** |
| UI-U06 / UI-U06b | `uiU06...` / `uiU06b...` PASS | Dev-3 `8.4.13` root Flow 4 PASS (not re-run on restricted) | **PASS (mock UI; restricted live NOT RUN)** |
| UI-U07 / UI-U07b | `uiU07...` / `uiU07b...` PASS | **`gap03` PASS (fresh on both `8.0.46` & `8.4.0` restricted)** | **PASS** |
| UI-U08 | `uiU08RbacEnforcesAdminReadOnlyAndUnauthorizedZeroServiceCalls` PASS | **`gap02` PASS (fresh on both `8.0.46` & `8.4.0` restricted)** | **PASS** |
| UI-U09 | `uiU09SessionInvalidationClearsUiAndSuppressesStaleCallback` PASS | Dev-3 `8.4.13` root Flow 5 PASS (not re-run on restricted) | **PASS (mock UI; restricted live NOT RUN)** |
| UI-U10 | `uiU10DisplaysImmutableEntryApartmentSnapshot` PASS | `gap02` verifies `entryApartmentCode="P0001"` live; relocation live on Dev-3 `8.4.13` root | **PASS** |
| UI-U11 | `uiU11DistinguishesVerifiedEmptyOutOfRangeAndIncompleteData` PASS | Mock UI PASS | **PASS (mock UI)** |
| UI-U12 | `uiU12ModuleCloseCancelsInFlightReadAndDisablesRoot` PASS | Mock UI PASS | **PASS (mock UI)** |

#### `AC01–AC04` & Six Rev 5 Outcome Oracles
- **AC01 (Record & immutable apartment snapshot):** **PASS** (`gap01`, `gap02`, `UtilityMySqlIT`, `UtilityServiceMySqlIT`).
- **AC02 (Separate full confirmation & atomic audit):** **PASS** (`gap01`, `gap02`, `ORA-01..04`).
- **AC03 (Idempotent replay, current-state reconciliation, RBAC):** **PASS** (`gap01`, `gap02`, `gap03`, `ORA-05/06`).
- **AC04 (Isolation from residential billing/reporting & fail-closed):** **PASS** (`gap01` populated `US-007/008/016` invariance delta = `0`; `ProductionNavigationTest` `4/4`).
- **Six Rev 5 Outcome Oracles:** All 6 **PASS** on both MySQL `8.0.46` and `8.4.0` restricted fixtures (`ORA-01` audit rollback, `ORA-02` rollback failure → `UNKNOWN`, `ORA-03` ambiguous commit → `UNKNOWN`, `ORA-04` admission denied rollback, `ORA-05` durable `SUCCESS` replay / no cross-actor leak, `ORA-06` definitive retry rejection while unresolved; Oracle 3 UI pending/retry additionally verified live in `gap03`).

---

## PRIORITY C — Committed Git Blob SHA-256 Checksums & Reusable Artifacts

### US-022 `7d520200762f7b10d61e6bab957203e05c2171f5` Exact Git Blob SHA-256
| Commit | SHA-256 (Git blob bytes) | Size | Path |
|---|---|---:|---|
| `7d520200` | `f6c1ea8fc0a610534825cfec09378d7201396fcefa29a5c90155c61680d00b82` | 29667 | `src/main/java/com/bluemoon/dao/BillingDAO.java` |
| `7d520200` | `c62ed4c8c20f4f1c26fc681bff6b0edb9dea1c033df54680dbad781fe00e7de1` | 4793 | `src/main/java/com/bluemoon/services/AuthService.java` |
| `7d520200` | `74561f01eda1dfc56d036b30aa7c13546f7dbe156ffa808e19cf77b1f51150dd` | 6068 | `src/main/java/com/bluemoon/services/SessionContext.java` |
| `7d520200` | `6fd16b722bce8bb0bc64481962b13ebca051e7ecb8def4e2dd8f22502a1ca9a1` | 49072 | `src/test/java/com/bluemoon/dao/LeadBillingWiringMySqlIT.java` |
| `7d520200` | `c011a00a7f1bbbabf0bdb8e60bb3a059af70217bcfae8f4b99cc107eff0d8c38` | 1807 | `src/test/java/com/bluemoon/dao/TrustedFixtureGuard.java` |
| `7d520200` | `b337c54458ddfd9f63bcdda1fa50f1dba081c53260c98ffefad4dc70d56c278e` | 40318 | `src/test/java/com/bluemoon/dao/VehicleMySqlIT.java` |
| `7d520200` | `b26b3ba96eb2dccf870460bf0028d956e5fef1cfcfc581547c987dd072894911` | 5995 | `tools/managed-export/fixture_guard.py` |
| `7d520200` | `bb36b255ff98f6a4f37f637aca1ee6e200107238d39b6a6d58dd03d6b756f225` | 13941 | `tools/managed-export/provision.py` |
| `7d520200` | `418d3caeaddf656325bdfb0ffb299fa1beeb74f643f2049304aa56161dc79ec9` | 2067 | `tools/managed-export/run_fixture.py` |
| `7d520200` | `d84c2a2f485f2340966cea0f33603ab723e75485699cc7bac2daf94e6e9170d7` | 2103 | `tools/managed-export/test_fixture_guard.py` |
| `7d520200` | `4d0610409d602ca35eac3f5220a4da7791ab179543e36f6ffc630f202c02155d` | 4964 | `tools/managed-export/test_provision_triggers.py` |

- **PR `#130` Manifest (`c92b4551766d385a54efedd852b1932c6bdea07e`):** `9/9 EXACT MATCH` verified against committed Git blob bytes.
- **US-023 `0a8437b7` blob checksums:** Preserved unchanged in ``QA_US-023_20261223_111458.md``.
- **Reusable QA harnesses saved:**
  - `qa-beacon/reusable/test_us022_attestation_and_triggers.py`
  - `qa-beacon/reusable/QaUs023GapClosureIT.java`
  - (Previously saved: `QaUs023FullOracleIT.java`, `QaUs023DaoMySqlIT.java`, `qa_us023_mysql_verify.py`, `start_qa_mysql_tls.py`.)

## Governance & Next Actions (GitHub UI)
1. **US-022 (`7d52020`, PR `#130` `c92b455`):** Independent technical QA **PASS**. Do **NOT** merge yet — wait for Lead/non-author review of `7d52020` guard/probes, PO acceptance, and explicit Owner merge authorization.
2. **US-023 (`0a8437b`, PR `#128` `ae7e2ee`, PR `#127` `f4f09c4`):** Independent acceptance gap closure **PASS**. Sequence after US-022 integration; do **NOT** merge yet.
3. **`RG01–RG06` remain OPEN.** Production navigation remains **DISABLED**. No production migration and no `DONE` declaration are authorized by this report.
