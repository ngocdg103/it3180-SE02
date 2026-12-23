# US-004 Academic AC12-R1 Independent QA Report

- **Decision / Scope:** Owner-authorized targeted evidence recovery and fresh academic verification for `D-US004-AC12-R1-ACADEMIC`
- **Authorization:** Owner-authorized evidence recovery and publication (no production code changes, no self-merge, no production migration, no navigation activation, no DONE declaration)
- **Reference PR:** [PR #123](https://github.com/ngocdg103/it3180-SE02/pull/123) (`codex/us004-ac12-r1-academic`, HEAD `a44360f9fcd6e7affaa829ab626c30cc6a6ab99c`, tree `7e9631d918b1e3b569499f334922de9e7027dbc0`, now included in `origin/main` via `a248464 Merge PR #125 DEC12/DEC13 governance remediation`)
- **Tested Implementation (`origin/main`):** `a2484648e0c0af780eb2372fface7fe4e8f8a16c` (tree `fb8331ae958babb2a975c7ecad988595219b210d`)
- **Verdict:** **ACCEPT (`D-US004-AC12-R1-ACADEMIC` ACADEMIC SCOPE ONLY)**
- **Original Authentic BQT AC12:** **BLOCKED / NOT PASSED** (authentic BQT resident register does not exist in repo)

---

## 1. Mandatory Vietnamese Defense Disclosure

> “Dự án chưa có sổ cư dân BQT thực tế được xác thực. Nhóm đánh giá quy trình migration và xác minh BASELINE bằng dữ liệu giả lập có nhãn SYNTHETIC_TEST_ONLY trong môi trường TEST cô lập. Kết quả này chứng minh hành vi phần mềm trong phạm vi kiểm thử, không chứng minh tính xác thực của dữ liệu cư dân ngoài thực tế. Trước khi triển khai production, cần nguồn dữ liệu BQT thật được cấp quyền, verifier tin cậy và kiểm chứng migration trên nguồn thật theo quy trình được phê duyệt. Các gate an toàn và phát hành production RG01–RG06 vẫn OPEN; navigation production vẫn DISABLED. Hệ thống chưa được công bố là production-ready.”

---

## 2. Provenance & Fixture Integrity

- **Original consolidated report preserved:** `QA_US-004_20261223_000118.md` (SHA-256 `3E519F09A7BB117ED6458BB9A76EE46FAE845DC469559436B466DC46EE84FBCE`, verified exact match).
- **Missing original raw artifacts (explicit disclosure):** Original temporary raw Maven logs and the original `QaUs004Ac12R1MySqlIT.java` from the earlier `18/18` run were cleaned with `.qa-tmp/` and `.worktrees/` at the end of that session. No fabricated or backdated artifacts are presented.
- **Reconstructed independent probe:** `docs/test/evidence/qa-recovery-20261223/us004/QaUs004Ac12R1MySqlIT.java.txt` is a **fresh reconstruction** from `docs/verification/final-sprint-acceptance/us004-ac12-r1-academic.md`, stored as `.txt` (outside `src/test/` Maven discovery).
- **Fixture & Manifest SHA-256 (exact LF git blob bytes):**
  - `docs/verification/final-sprint-acceptance/us004-ac12-r1-register.json`: **`08b9d6495595685d3b58e8806700e31babe08a4b89cde469a2e122039342ae3f`** (**EXACT MATCH**)
  - `docs/verification/final-sprint-acceptance/us004-ac12-r1-manifest.json`: **`c3a9f7dc5b8e801e2478fd92cef2f189cd8385d37b2e40acb31af0951c6b0a5e`**
  - Labeling preserved: `evidence_kind="SYNTHETIC_TEST_ONLY"`, `verified_by="SYNTHETIC_TEST_ONLY"`, `authentic_bqt_source=false`, `production_dataset_registry_approval=false`.

---

## 3. Environment & Execution Breakdown

- **Host:** Windows 11 (`amd64`), PowerShell 5.1, Oracle JDK `17.0.12+8-LTS-286`, Apache Maven `3.9.9`
- **Database:** WSL2 Docker `mysql:8.4.0` (`--network host --tmpfs /var/lib/mysql:rw,size=1g --port=13384 --bind-address=0.0.0.0 --skip-log-bin`), isolated catalogs `bluemoon_ac12_r1_bare_test` and `bluemoon_ac12_r1_test`.

| Run | Finished (`+07:00`) | Suite | Result | Raw Log |
|---|---|---|---|---|
| 1 | `2026-12-23T01:05:17` | `ResidenceSyntheticBoundaryTest` (no `BLUEMOON_MYSQL_TEST`) | **`3/3 PASS`** | `us004_boundary_no_optin.log` |
| 2 | `2026-12-23T01:05:32` | `ResidenceSyntheticBoundaryTest` (`BLUEMOON_MYSQL_TEST=1`) | **`3/3 PASS`** | `us004_boundary_with_optin.log` |
| 3 | `2026-12-23T01:05:53` | `OBS-HARNESS-US004-01` repro on bare DB (`ResidenceCompletionMySqlIT#baselineAuditFailureRollsBackEvidenceAndEvent`) | **`0/1` FAIL** (`ResidenceMySqlIT.seed:44`) | `us004_obs_harness_repro.log` |
| 4 | `2026-12-23T01:10:08` | `QaUs004Ac12R1MySqlIT` (`10/10`) + `ResidenceCompletionMySqlIT` T06/T07 (`2/2`) on provisioned `bluemoon_ac12_r1_test` | **`12/12 PASS`** (`0 FAIL / 0 ERROR / 0 SKIP`) | `us004_ac12_r1_mysql.log` |

**Fresh Academic Matrix Total:** **`18/18 PASS`** (`3 + 3 + 10 + 2`, excluding the intentional negative harness repro Run 3).

---

## 4. R1-T01–R1-T13 Matrix (Fresh Reconstructed Execution)

| Case | Result | Fresh Test Method | Evidence Summary |
|---|---|---|---|
| **R1-T01** Exact-byte SHA-256 binding & 1-byte tamper rejection | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t01_exactByteHashBindingAndOneByteTamperRejection` | Matched `08b9d649...ae3f`; 1-byte flipped hash rejected with `baseline` error & unchanged DB; valid bytes persisted exact SHA-256. |
| **R1-T02** Isolation (`_test` + opt-in; no opt-in; demo/prod) | **PASS** | `ResidenceSyntheticBoundaryTest` ×2 envs | `3/3 PASS` without and `3/3 PASS` with `BLUEMOON_MYSQL_TEST=1`; `bluemoon_production`/`bluemoon_demo` always rejected. |
| **R1-T03** Malformed/mismatched metadata rejection | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t03_malformedAndMismatchedMetadataRejectedWithoutWrites` | Bad SHA, empty ref, blank verifier, `UNVERIFIED`, and mismatched status/digest all rejected (`VALIDATION_ERROR`, `baseline`); DB unchanged. |
| **R1-T04** `priorPresentStatus` consistency & `TAM_VANG` -> `TRO_LAI` | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t04_priorPresentStatusConsistencyAndReturnFromAbsentRestoresTamTru` | Invalid priors rejected; valid `R1-ABSENT` migrated and `TRO_LAI` restored `TAM_TRU`. |
| **R1-T05** Uniqueness (1 `BASELINE`, 1 linked evidence; retry denied) | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t05_uniquenessSingleBaselineAndEvidenceRetryRejected` | 1 `BASELINE`, 1 evidence row (`verified_by='SYNTHETIC_TEST_ONLY'`); repeat call rejected, DB unchanged. |
| **R1-T06** Atomic audit failure rollback | **PASS** | `ResidenceCompletionMySqlIT#baselineAuditFailureRollsBackEvidenceAndEvent` | Forced audit `SQLException` rolled back event & evidence atomically. |
| **R1-T07** Evidence insert failure rollback | **PASS** | `ResidenceCompletionMySqlIT#evidenceWriteFailureRollsBackBaselineAndAlreadyWrittenAudit` | Forced `BEFORE INSERT` trigger on `residence_baseline_evidence` rolled back event & audit atomically. |
| **R1-T08** Event insert failure rollback | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t08_eventInsertFailureRollsBackTransactionAtomically` | Forced `BEFORE INSERT` trigger on `BASELINE` returned `SYSTEM_ERROR`; full DB snapshot unchanged. |
| **R1-T09** Relabel synthetic as `VERIFIED_BQT` rejected | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t09_relabelingSyntheticAsVerifiedBqtRejected` | All 4 relabel/substitution variants rejected (`VALIDATION_ERROR`, `baseline`); DB unchanged. |
| **R1-T10** Exact migration timestamp (`2026-11-15T00:00:00Z`) & no fake history | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t10_exactMigrationInstantAndNoFabricatedPriorHistory` | 1 event per resident, `ngay_hieu_luc='2026-11-15'`, `effective_at='2026-11-15 00:00:00'`, 0 earlier events, `SYNTHETIC_TEST_ONLY`. |
| **R1-T11** Issued invoices & lines unchanged across migration | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t11_issuedInvoicesAndLinesRemainByteIdenticalAcrossMigration` | Before/after snapshots of `invoices` and `invoice_lines` (`QA-R1-ISSUED`) byte-identical. |
| **R1-T12** Pre-baseline billing fails closed | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t12_preBaselineBillingFailsClosedWithoutInvoicesOrPeriods` | `BillingServiceImpl.generatePeriod("2026-12")` returned `BillingResult.Status.VALIDATION_ERROR` (`baseline`); 0 periods/invoices/lines. |
| **R1-T13** Default verifier `UNAVAILABLE` & unauthorized roles denied | **PASS** | `QaUs004Ac12R1MySqlIT#r1_t13_defaultVerifierUnavailableAndUnauthorizedRolesDenied` | Default 3-arg `ResidenceServiceImpl` rejects baseline; `ACCOUNTANT`/`RESIDENT`/`null` throw `AccessDeniedException`; DB unchanged. |

---

## 5. Reconciliation of `OBS-HARNESS-US004-01` & Test Counts

- **Original setup failure preserved & freshly reproduced:** `ResidenceMySqlIT.schema()` omits `database/migrations/us019_desktop_audit.sql` (defines `append_desktop_audit`, required by `AuditLogDAO.insert`). On a fresh empty `_test` DB (`bluemoon_ac12_r1_bare_test`), `ResidenceCompletionMySqlIT#baselineAuditFailureRollsBackEvidenceAndEvent` fails at `ResidenceMySqlIT.seed:44` (`expected: <true> but was: <false>`).
- **Correct fixture provisioning:** Drop/recreate `append_desktop_audit` from `database/migrations/us019_desktop_audit.sql` (stripping `IF NOT EXISTS` for MySQL `8.4.0` compatibility).
- **Historical `18/18` vs separately reported `15/15` MySQL execution (do NOT sum):**
  - Historical `18/18` academic matrix = `3` (`ResidenceSyntheticBoundaryTest` no opt-in) + `3` (`ResidenceSyntheticBoundaryTest` with opt-in) + `10` (`QaUs004Ac12R1MySqlIT`) + `2` (`ResidenceCompletionMySqlIT` T06/T07).
  - Historical `15/15` MySQL execution (referenced in `QA_US-004_20261223_000118.md`) = `10` (`QaUs004Ac12R1MySqlIT`) + `2` (`ResidenceCompletionMySqlIT` T06/T07) + **`3` additional `ResidenceSyntheticBoundaryTest` executions with `BLUEMOON_MYSQL_TEST=1` enabled** (or overlapping MySQL-env cases). Those overlap with the `18/18` matrix and must **never** be added together into `33/33`.
- **Recommendation (test-only):** Lead/Dev-2 add `database/migrations/us019_desktop_audit.sql` to `ResidenceMySqlIT.schema()`.

---

## 6. Checksum Integrity Correction & Governance Gates

- **Checksum integrity correction (`2026-12-23`, Lead blocker `7962384867`):** Commit `63c0a3e`'s `SHA256SUMS.txt` recorded pre-publication Windows CRLF SHA-256 hashes for the 4 US-004 `.log` files (and 1 US-015 `.log` file), whereas Git normalized the committed blobs to LF (`core.autocrlf=true`, no `*.log` rule in `.gitattributes`). `SHA256SUMS.txt` has been corrected to the exact committed LF Git blob SHA-256 hashes for all 9 entries, preserving the previous CRLF hashes in labeled comments and Git history. Original `.qa-tmp/` pre-publication files are no longer on disk; no log or probe source blobs were modified and no tests were rerun.
- **US-022 preserved:** Rolling candidate `b33d7cd` (`185/185` runtime PASS) preserved without rerun; Lead guard compatibility & `OBS-US022-F1-01`/`F2-01` remain OPEN; US-022 remains **MERGE HOLD**.
- **Original BQT AC12:** Remains **BLOCKED / NOT PASSED**.
- **Production gates:** `RG01–RG06` remain **OPEN**; production navigation remains **DISABLED**; no **DONE** declaration.
