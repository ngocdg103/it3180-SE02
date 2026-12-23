# CR-024 / US-024 Historical Supplementary Real E2E Evidence (2026-12-23)

> **HISTORICAL SUPPLEMENTARY EVIDENCE ONLY — DO NOT TREAT AS FINAL CANDIDATE VERIFICATION**
>
> - This bundle preserves the original single-engine local **MySQL 8.4.13** execution on the
>   historical disposable merge `ab40807fcf3779cc334e23cbf5c5e453be06c714` (tree
>   `c0b400ed3db4dc6d133f951db8545385c068c30a`).
> - It does **NOT** verify later backend corrections (Dev-1 assignment 22206, including B-01/B-02)
>   or later UI/export corrections (Dev-3 assignment 22207).
> - It does **NOT** replace official restricted dual-engine QA (`MySQL 8.0.46 + 8.4.0`) executed
>   through `tools/managed-export/provision.py` and `tools/managed-export/run_fixture.py`.
> - Production navigation (`ProductionModules.java`) remains **DISABLED**. CR-024 / US-024 is **NOT DONE**.

## Exact Tested Disposable Merge Identity

| Field | Exact Identity |
|---|---|
| Disposable merge commit (deleted worktree after run) | `ab40807fcf3779cc334e23cbf5c5e453be06c714` |
| Disposable merge tree | `c0b400ed3db4dc6d133f951db8545385c068c30a` |
| Backend parent — PR #135 (`feature/us024-announcement-backend`) | `a475ef6884553ba17c8a78236d4abb9749a566a6` (tree `a991f777f2cc36b3426ba7d1a64a5f0b349a9099`) |
| UI parent — PR #136 (`feature/us024-announcement-ui`, pre-22207) | `0426ffaeb0d0964bde24e1220b3cb13cfe6beb96` (tree `82c79f5d23c3280151e3268d43edfa7c174d1d12`) |
| Common base (`origin/main` at test time) | `9e06d4931c29e03a44ba69a2abb38f6c4a9c09f7` |
| Database engine | Local **MySQL 8.4.13** (single engine; containerized disposable instance) |
| Execution date (local `+07:00`) | `2026-12-23T12:47:38+07:00` (`Us024RealIntegrationE2eTest`), `2026-12-23T12:47:42+07:00` (`FeeRateAnnouncementMySqlIT`) |

## Fixture & Restricted Grant Details

- **Disposable schema:** `bluemoon_us024_e2e_test` (freshly created, dropped immediately after execution: `{"status": "DROPPED", "schema": "bluemoon_us024_e2e_test", "user": "us024_desktop_test"}`).
- **Migrations applied (16 official files):** `schema.sql`, `us001_household_apartment.sql`, `us002_residents.sql`, `us003_resident_version.sql`, `us004_residence_history.sql`, `us004_completion.sql`, `us005_fee_types.sql`, `us006_fee_rates.sql`, `us007_billing.sql`, `us008_receipts.sql`, `us010_contributions.sql`, `us013_account_version.sql`, `us019_audit_log.sql`, `us019_desktop_audit.sql`, `us013_core_sessions.sql`, `us024_fee_rate_announcements.sql`.
- **Provisioner verification:** `provision.py` (`_split_sql_statements` + `desktop_manifest`) returned `desktop_manifest_verified: true`.
- **Triggers verified via `information_schema.triggers` (10 total):**
  - `trg_audit_logs_no_delete@audit_logs`
  - `trg_audit_logs_no_update@audit_logs`
  - `trg_baseline_evidence_no_delete@residence_baseline_evidence`
  - `trg_baseline_evidence_no_update@residence_baseline_evidence`
  - `trg_fra_immutable_update@fee_rate_announcements`
  - `trg_fra_no_delete@fee_rate_announcements`
  - `trg_residence_no_delete@residence_changes`
  - `trg_residence_no_update@residence_changes`
  - `trg_residents_version@residents`
  - `trg_users_version@users`
- **Restricted desktop principal:** `us024_desktop_test` granted exact table/column rights from `desktop-grants.json` (including `fee_rate_announcements`: `SELECT` + 10-column `INSERT`, **zero** `UPDATE`/`DELETE`/`TRIGGER`) plus `EXECUTE ON PROCEDURE bluemoon_us024_e2e_test.append_desktop_audit`.
- **Principal separation disclosure:**
  - `runtimeDb` = `us024_desktop_test` (restricted) for all JavaFX controllers, services, DAOs, and `RateAnnouncementExportService`.
  - `adminDb` = `root` strictly for pre/post SQL assertions and US-007 invoice snapshot digests.
  - `FeeRateAnnouncementMySqlIT` (Dev-1 IT) executed with `root` because the IT runs raw DDL/fixture setup itself.
  - **Caveat:** `UPDATE`/`DELETE` exceptions raised on `us024_desktop_test` prove **grant denial**, not that the `BEFORE UPDATE`/`BEFORE DELETE` triggers fired. Separate operator-side trigger-fire drills remain required in official dual-engine QA.
- **Synthetic seed fixtures:**
  - Users `1` (`admin`/`ADMIN`), `2` (`accountant`/`ACCOUNTANT`), `3` (`resident`/`RESIDENT`) with non-login synthetic bcrypt placeholder hashes.
  - Apartment `P1204` (80.00 m²) / household `HK-1204`.
  - Active fee type `PHI_QL` (`Phí quản lý chung cư`, `BAT_BUOC`, `THEO_DIEN_TICH`).
  - Pre-US-024 historical `fee_rates` row: `7000.00` effective `2026-01-01` (**no** historical announcement row backfilled).
  - Pre-existing issued US-007 invoice snapshot: billing period `2026-11`, invoice `HD-202611-P1204` (`560000.00`). No `2027-01` billing period existed before or after the run.

## Acceptance Mapping & Known Gaps

| Harness Step (`Us024RealIntegrationE2eTest`) | Requirement / Security Property | Result (Historical `ab40807f`) | Remaining QA Gap |
|---|---|---|---|
| Restricted `UPDATE`/`DELETE` on `fee_rate_announcements` | Least-privilege desktop grants | PASS (SQL exception on `us024_desktop_test`) | Operator-side trigger-fire drill still needed |
| Step 1–2: `ADMIN` creates `8000.00` rate effective `2027-01-01` via `FeeRateController` -> `FeeRateServiceImpl` -> `FeeRateDAO` | Atomic `fee_rates` + `fee_rate_announcements` + `FEE_RATE_CREATE` audit; `oldRate=7000.00` pre-US-024 lookup | PASS (`+1` row, `created_by=1`) | B-01 missing-table fail-closed, B-02 actor capture race, and US-005 initial-rate path NOT covered here |
| Step 3: Duplicate `2027-01-01` save rejected | Failed save creates zero announcement & never claims publication | PASS (`dateError` shown, count unchanged) | Injected announcement-INSERT failure rollback still needed |
| Step 4: `RESIDENT` views announcement immediately with no `2027-01` billing period | Immediate resident read-only visibility independent of billing period; no export/preview buttons; service boundary rejects export & fee admin | PASS (`7000.00 -> 8000.00`, `AccessDeniedException`) | Multi-category / out-of-order retrospective E2E on dual engine |
| Step 5: Logout clears resident UI | Session invalidation clears table & shows `SESSION_INVALIDATED` | PASS | Export admission race tested in focused unit suite (post-22207) |
| Step 6: `ACCOUNTANT` exports printable HTML | `AuditAction.NOTICE_EXPORT` with `pham_vi=RATE_ANNOUNCEMENT` logs `STARTED` + `SUCCESS` via `append_desktop_audit` | PASS (1 `STARTED`, 1 `SUCCESS`, `actor_user_id=2`, HTML contains formatted values) | Restricted `FAILED` audit row + post-22207 actor-bound export re-check |
| Step 7: Pre-existing US-007 invoice digest & `2027-01` period count | Issued invoices remain immutable; no future billing period created | PASS (digest unchanged, `2027-01` count = 0) | Re-run on final frozen dual-engine candidate |
| Dev-1 `FeeRateAnnouncementMySqlIT` (`root`) | Dev-1 DAO/Service MySQL IT | PASS (`1/1`, `0.357 s`) | Re-run after Dev-1 assignment 22206 on `8.0.46 + 8.4.0` |

## Artifact Provenance

No original execution logs were fabricated or altered beyond explicit encoding/path sanitization. The entire suite was **NOT** rerun to recreate this evidence.

| Committed File | Provenance | Original Hash / Notes |
|---|---|---|
| `.gitattributes` | `GENERATED_METADATA` | Forces `-text` binary/raw byte preservation (`-text -diff` for `.log`) |
| `Us024RealIntegrationE2eTest.RECOVERED_ORIGINAL.java.txt` | `RECOVERED_FROM_SESSION_TOOL_LOG` | Original disposable test file was deleted with `wt-us024-integration-e2e`; recovered verbatim from local session `transcript_full.jsonl` line 447 (`write_file` `Content` argument, 293 lines, 15,093 B, LF SHA-256 `d4f5d2491b7f54fcf337cd96370a410cf4dc0e098653edfb8fa5b7232ddcfa99`). Zero credentials or local paths present. |
| `provision_us024_e2e.SANITIZED.py.txt` | `SANITIZED_COPY_OF_ORIGINAL_SCRIPT` | Original scratch script (`6,215 B`, SHA-256 `3ed93908c3b44f1f984daa08a6133b674b53c0757fd50960f224f633930b1100`); normalized to LF and sanitized ONLY `REPO` path (`-> os.environ.get("US024_REPO_PATH", ".")`) and `ROOT_PASS` default (`-> os.environ["ME_ADMIN_PASSWORD"]`). |
| `us024-real-integration-e2e.sanitized.log` | `SANITIZED_COPY_OF_ORIGINAL_LOG` | Original `us024-real-integration-e2e.log` (`11,766 B`, UTF-16LE with BOM, SHA-256 `d15ef29c3d08ccdc6e2ba23131e1e1e88f37f0b2b0ffbfc2fd7360d21b2f32aa`); decoded UTF-16LE -> UTF-8 LF and replaced only the deleted local worktree path with `<DISPOSABLE_WORKTREE>`. All timestamps and Maven outputs preserved verbatim. |
| `README.md` | `CURATED_PROVENANCE_DOC` | This provenance, identity, grant, and acceptance mapping document |
| `SHA256SUMS.txt` | `GENERATED_MANIFEST` | LF SHA-256 checksums of the 5 committed sibling files above |
