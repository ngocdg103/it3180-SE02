# QA 22183 — Consolidated Acceptance Matrices, Historical Failures & Limitations

- **Source Report Date:** `2026-12-23T11:57+07:00` (see [`qa-22183-us022-us023-final-report.md`](qa-22183-us022-us023-final-report.md))
- **Frozen Candidate PR `#133` (US-022):** `integration/us022-rolling` @ **`7d520200762f7b10d61e6bab957203e05c2171f5`** / tree `03e11784416eec712658c122e2a952aeed33ef35`
- **Frozen Candidate PR `#134` (US-023):** `integration/us023-rolling` @ **`0a8437b780a890420890b938f79fc8772e7d8f58`** / tree `7b5536cab2b701fb9fb7787145f88d7e543b19f5`
- **Common Candidate Base:** `96b141251fd7eff8512e45f573120b311feaeca3` (tree `ce40f5f2560898d3d5d8b4eca25e573c924d4539`)
- **Current `origin/main` (Evidence Base):** `9e06d4931c29e03a44ba69a2abb38f6c4a9c09f7` (includes merged PR `#130` `2b25a3e`, PR `#131` `66bac73`, PR `#132` `9e06d49`)
- **Governance:** **NO `main` merge, NO production migration, NO production navigation activation, NO `DONE` declaration.** `RG01–RG06` remain **OPEN**.

---

## 1. US-022 Acceptance Matrix (`integration/us022-rolling` @ `7d520200`)

| Area | Verdict | Fresh Evidence on Frozen `7d520200` |
|---|---|---|
| F1 session lifecycle, stale login, commit admission | **PASS** | `AuthServiceTest` `12/12`, `SessionCommitAdmissionTest` `4/4` (offline Maven) |
| F2 billing configuration & source extraction | **PASS** | `BillingCalculatorTest` `18/18`, `BillingServiceTest` `47/47`, `VehicleBillingConfigTest` `2/2`, `LeadBillingWiringMySqlIT` `39/39` on **both** MySQL `8.0.46` & `8.4.0` |
| Trusted fixture attestation & actual guard invocation | **PASS** | Official `run_fixture.py` invoked `TrustedFixtureGuard.verify` from **both** `LeadBillingWiringMySqlIT` and `VehicleMySqlIT` (`11 protective bodies` verified on **both** engines) |
| Official restricted provisioning (`8.0.46` & `8.4.0`) | **PASS** | `provision.py --desktop-only --test-fixture` `rc=0`, `27` scoped grants, TLS `TLS_AES_256_GCM_SHA384` |
| Missing, stale, wrong-fixture & tampered attestation rejection | **PASS** | `test_us022_attestation_and_triggers.py` `ATT-01..06` `6/6 PASS` on both engines + `test_fixture_guard.py` `4/4` |
| Missing & tampered protective triggers | **PASS** | `TRG-01..03` `3/3 PASS` on both engines (`trg_vpk_immutable_update` dropped & body replaced; both rejected; restored clean DB passes) |
| Preactivation & disabled behavior | **PASS** | `preactivationMustKeepLegacyAndAvoidVehicleFees`, `disabledConfigurationMustKeepLegacyBilling`, `missingConfigurationMustNotSilentlyLoadInactiveSources` PASS on both engines |
| Legacy billing preservation | **PASS** | Verified via preactivation/disabled/incomplete-fee-mapping IT cases on both engines |
| Active cutoff boundaries & reuse | **PASS** | `activeCutoffIsInclusiveAndDuplicateDoesNotRewriteIssuedSources` & `reuseClosesTypeAndMembershipAtExactBoundary` PASS on both engines |
| Verified vehicle identity/type/membership sources | **PASS** | `activeBillingMustLoadVerifiedVehicleSources`, `missingEffectiveTypeFailsClosedInsteadOfOmittingVehicle`, `missingIdentityFailsClosedInsteadOfOmittingVehicle`, `overlappingTypesAndMembershipsCannotDoubleCount`, `sourceRefsUseCallerSnapshotAndRejectAmbiguousOrMissingType` PASS on both engines |
| Snapshot & source persistence | **PASS** | `activeGeneratePeriodMustPersistVehicleSourcesAndReplaceLegacy` & `officialInvoiceSourceCompositeFksRejectEachForeignVehicleRevision` PASS on both engines |
| Atomic rollback | **PASS** | `deniedAdmissionAndAuditFailureRollbackAllWrites`, `realAuditInsertThenFailureRollsBackDomainLedgerAndAudit`, `publishedRestrictedDesktopExecutesServiceAuditAndAtomicRollback`, `failedConcurrentClaimantRollsBackAndWaitingOriginalUuidCanExecute` PASS on both engines |
| Issued invoice immutability | **PASS** | `activeCutoffIsInclusiveAndDuplicateDoesNotRewriteIssuedSources` & `completedReceiptReplaysExactOriginalAfterDisplayCorrection` PASS on both engines |
| UI & production navigation disabled | **PASS (unit/mock)** | `VehicleUiTest` `12/12`, `ProductionNavigationTest` `4/4` (offline Java; navigation remains **DISABLED**) |

---

## 2. US-023 Acceptance Matrix (`integration/us023-rolling` @ `0a8437b7`)

### 2.1 `AC01–AC04` Summary
| AC | Status | Primary Evidence |
|---|---|---|
| **AC01** (Record & immutable apartment snapshot) | **PASS** | `QaUs023GapClosureIT#gap01,gap02` (fresh dual-engine restricted), `UtilityMySqlIT`, `UtilityServiceMySqlIT` |
| **AC02** (Separate full confirmation & atomic audit) | **PASS** | `QaUs023GapClosureIT#gap01,gap02`, `QaUs023FullOracleIT#ORA-01..04` |
| **AC03** (Idempotent replay, current-state reconciliation, RBAC) | **PASS** | `QaUs023GapClosureIT#gap01,gap02,gap03`, `QaUs023FullOracleIT#ORA-05/06` |
| **AC04** (Isolation from residential billing/reporting & fail-closed) | **PASS** | `QaUs023GapClosureIT#gap01` populated `US-007/008/016` invariance (`1750000/1600000/150000`, delta `0`), `ProductionNavigationTest` `4/4` |

### 2.2 Six Rev 5 Independent Outcome Oracles
| # | Oracle | MySQL `8.0.46` | MySQL `8.4.0` | Evidence |
|---|---|---|---|---|
| 1 | Audit failure with successful rollback | **PASS** | **PASS** | `ORA-01`: `AUDIT_ERROR`, `0` rows persisted |
| 2 | Rollback failure | **PASS** | **PASS** | `ORA-02`: `UncertainCommitException` → `UNKNOWN` |
| 3 | Ambiguous commit completion | **PASS** | **PASS** | `ORA-03` + fresh `gap03` (UI pending/retry reconciliation) |
| 4 | Commit admission rejection before commit | **PASS** | **PASS** | `ORA-04`: `AccessDeniedException`, `0` rows committed |
| 5 | Durable `SUCCESS` replay / zero cross-actor leak | **PASS** | **PASS** | `ORA-05`: `UUID A` replays `UNPAID/v0`; actor 72 rejected |
| 6 | Definitive retry rejection while unresolved | **PASS** | **PASS** | `ORA-06` (Service) + `UtilityUiTest` (mock UI) |

### 2.3 Case-by-Case `U01–U20` & `UI-U01–UI-U12`

See Section B.4 of [`qa-22183-us022-us023-final-report.md`](qa-22183-us022-us023-final-report.md) for the complete row-by-row table of `U01–U20` and `UI-U01–UI-U12`. Key explicit boundaries are summarized in Section 4 below.

---

## 3. Historical Failures & Harness Corrections (Preserved Verbatim)

### 3.1 Product / Historical Code Failures (Now Closed or Superseded)
1. **US-022 `OBS-US022-GUARD-01` (on superseded `b33d7cd0`):** Restricted desktop user sees `0` rows in `information_schema.triggers` (`QA_TRIGGERS_ROOT=8 QA_TRIGGERS_RESTRICTED=0`). **Closed** on `7d520200` via `run_fixture.py` + `fixture_guard.py` + `TrustedFixtureGuard.verify` without granting extra runtime privileges.
2. **US-022 `OBS-US022-F2-01` & `OBS-US022-F1-01`:** Closed on `7d520200` (`BillingDAO` 5s timeout/LEFT JOIN/fail-closed hardening; canceled login returns `INVALID_CREDENTIALS` without creating session or incrementing `failed_attempts`).
3. **US-023 `QA-US023-BLK-01` (CRITICAL, on PR `#128` `957b942`):** `UtilityDAO.SELECT_VIEW` appended `FOR UPDATE` across `LEFT JOIN utility_full_confirmations`, causing MySQL `1142` (`DAO-03/04/05/06/12` FAIL on both `8.0.46` and `8.4.0`). **Closed** on `ae7e2ee` / `0a8437b7` (`FOR UPDATE` + `FOR SHARE`, deterministic `REPEATABLE_READ` probe PASS).
4. **US-023 `QA-US023-BLK-02` (HIGH, on PR `#128` `957b942`):** `normalizeInvoiceKey` omitted `Character.isISOControl` rejection. **Closed** on `ae7e2ee` / `0a8437b7`.
5. **US-023 `QA-US023-DEP-01` (BLOCKER, on PR `#128` `957b942`):** `provision.py` lacked delimiter-aware parser and US-023 triggers. **Closed on rolling `0a8437b7`** (`--desktop-only --test-fixture` passes with 20 triggers). **Preserved standalone note:** on standalone PR `#128` (`ae7e2ee`), `--desktop-only --test-fixture` fails (`rc=1`, `provision_desktop()` omitted `create_test_source`), while full `provision.py --test-fixture` passes (`rc=0`, 12 triggers).
6. **US-023 `DAO-10`/`DAO-11` contract evolution:** On `ae7e2ee`, `QaUs023DaoMySqlIT` flagged `DAO-10`/`DAO-11` only because the older test asserted `957b942` raw messages; `ae7e2ee` intentionally wraps them in `UncertainCommitException("US023_FAILURE_ROLLBACK_FAILED" / "US023_AMBIGUOUS_COMMIT")`.

### 3.2 Harness Adaptations & Corrections (Zero Production Modifications)
1. **JDK 17 TLS truststore:** Windows JDK 17 `DriverManager` required `PKCS12` (`truststore.p12` via `keytool -importcert`) instead of `trustCertificateKeyStoreType=PEM`.
2. **Windows Python shim:** Host Windows `python.exe` lacked `pymysql`; a disposable `csc.exe` launcher forwarded `TrustedFixtureGuard`'s `ProcessBuilder("python", ...)` call to `wsl.exe -e python3` (deleted during cleanup).
3. **US-022 initial `8.0.46` harness misses:** Initial runs failed only on harness config (`PEM not found`, missing `us022.mysql.user/password`, missing `sslMode=VERIFY_IDENTITY` in `scoped_*.properties`, missing `pymysql`). Both `8.0.46` and `8.4.0` passed `67/67` on the first complete run after correction.
4. **US-023 `QaUs023GapClosureIT` initial misses:** (a) Seed script hit `Zero date value prohibited` on `billing_periods.created_at` (fixed with `NOW()`); (b) `gap03` asserted `retryBtn.isDisabled()` instead of `!retryBtn.isVisible()` (`UtilityController.updateActionStates()` intentionally hides `retryPendingButton`). Both engines passed `3/3` after correction.
5. **US-023 `QaUs023FullOracleIT` `U07` initial miss:** Calling `SessionContext.setCurrentUser(acct71)` inside both concurrent worker threads bumped the global session epoch and properly revoked the first thread; removing redundant re-login yielded `13/13 PASS` on both engines.

---

## 4. Explicit Unit/Mock-Only & Restricted Live `NOT RUN` Limitations

| Limitation / Boundary | Status | Impact / Context |
|---|---|---|
| US-022 `VehicleUiTest` (`12/12`) | **Unit / mock-only** | Not executed as a live restricted JavaFX UI → MySQL session |
| US-023 `U11` live stale-read cancellation on MySQL | **Unit PASS / live `NOT RUN`** | Verified in `UtilityServiceTest`; not separately re-run live on MySQL |
| US-023 `U13`, `U14` | **Unit PASS / live `NOT RUN`** | Money bounds & null/bad-id guards verified in `UtilityContractTest` / `UtilityServiceTest` |
| US-023 `UI-U03` | **Mock UI + live Service** | Live UI-layer duplicate-conflict rendering not separately re-run restricted |
| US-023 `UI-U04` (invalid dialog inputs) | **Mock UI** | Trim/`\u00A0`/case preservation verified live in `gap02`; invalid dialog rejection verified mock |
| US-023 `UI-U05`, `UI-U11`, `UI-U12` | **Mock UI** | Verified in `UtilityUiTest` (`15/15`, mock `UtilityService`) |
| US-023 `UI-U06 / UI-U06b` & `UI-U09` | **Mock UI / restricted live `NOT RUN`** | Covered by Dev-3 supplementary real E2E on MySQL `8.4.13` **`root`** (PR `#132` merged `9e06d49`); **not** re-run on restricted dual-engine |
| `OperatorProvisionMySqlTest` (`5` tests) | **Skipped (`ME_OPERATOR_PROVISION_TEST != 1`)** | Outside US-023 acceptance matrix (`_backup`/`_residence` DCL from US-019/021) |
| Live MySQL `8.4.13` restricted suite | **NOT RUN** | Local QA host provides `mysql:8.0` (`8.0.46`) and `mysql:8.4.0` only; Dev-3 PR `#132` ran `8.4.13` as `root` |
| `RG01–RG06` & production navigation | **OPEN / DISABLED** | Production migration, navigation enablement, `main` merge, and `DONE` declaration are **NOT authorized** |
