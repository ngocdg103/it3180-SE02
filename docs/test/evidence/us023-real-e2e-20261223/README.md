# US-023 Supplementary Real Service/DAO/UI E2E Evidence (2026-12-23)

- **Target Integrated Candidate**: `integration/us023-rolling`
  - **HEAD**: `0a8437b780a890420890b938f79fc8772e7d8f58`
  - **Tree**: `7b5536cab2b701fb9fb7787145f88d7e543b19f5`
- **Base of This Evidence Branch**: `origin/main` `53d712c209726732c0a7f2582eb3f7fb139f1e5b` (PR #129 merged)
- **Associated Review Comment**: https://github.com/ngocdg103/it3180-SE02/pull/128#issuecomment-7979011146
- **Scope**: **Evidence-only Draft PR** — zero production/application/test code changes, zero `ProductionModules` changes, zero navigation activation.

## Mandatory Disclosures

1. **MySQL Engine**: Local **`MySQL 8.4.13`** (containerized disposable instance).
2. **Disposable TEST Schema**: `bluemoon_us023_ui_e2e_test` (freshly created with all 5 migrations, 6 protective triggers + `append_desktop_audit`, and **dropped immediately after execution**).
3. **`root` Runtime Credential Limitation**: The temporary local harness executed with **`root`** credentials on the disposable `*_test` schema to support schema setup, household relocation, and fault injection. It does **NOT** test restricted least-privilege desktop credentials.
4. **Supplementary E2E Coverage Only**: Demonstrates real `UtilityController -> UtilityServiceImpl -> UtilityDAO -> MySQL 8.4.13` UI flows (5/5 PASS) alongside the untouched focused Java suite (52/52 PASS, where `UtilityUiTest` uses a mock `UtilityService`).
5. **No Replacement of Official Restricted Dual-Engine QA**: This evidence does **NOT** replace official restricted-grant `provision.py` / `run_fixture.py` dual-engine (`MySQL 8.0.46` / `8.4.0`) verification or the full independent QA `U01–U20` matrix. `RG01–RG06` remain **OPEN**, production navigation remains **DISABLED**, and US-023 is **NOT DONE**.

## Artifact Provenance

| File | Provenance | Notes / Original Hash |
| --- | --- | --- |
| `screenshots/01-accountant-registered-unpaid.png` | **ORIGINAL_UNMODIFIED** | 1120x680 PNG, 35754 B, SHA-256 `bf4a0c3b50e298a4bb06b465574417563a8e12912619d489593e593f84d06faf` |
| `screenshots/02-accountant-confirmed-paid.png` | **ORIGINAL_UNMODIFIED** | 1120x680 PNG, 38533 B, SHA-256 `476550982f2819c0ddbf4976009c3da47107cff5140d833c6d886f356a4bfe3f` |
| `screenshots/03-accountant-unknown-pending-retry.png` | **ORIGINAL_UNMODIFIED** | 1120x680 PNG, 30224 B, SHA-256 `5f59fa3666d7a076653ac1dbae5254e30e0a6c528b9728f421f4e955718ad3d6` |
| `screenshots/04-admin-readonly-relocation-snapshot.png` | **ORIGINAL_UNMODIFIED** | 1120x680 PNG, 39311 B, SHA-256 `9f21cf88eacc75d017af347d10429a44a9203c9c2d8f81e76a8537aac4794e28` |
| `us023-rolling-0a8437b-focused.sanitized.log` | **SANITIZED_COPY_OF_ORIGINAL_LOG** | Original `us023-rolling-0a8437b-focused.log` (7676 B, SHA-256 `ea6b2a42efd8c13c45786e68c5b8ad96b9718a855f0c72c03bbb788ac6915e92`); UTF-16LE decoded to UTF-8 LF and path-sanitized |
| `us023-rolling-real-e2e.sanitized.log` | **SANITIZED_COPY_OF_ORIGINAL_LOG** | Original `us023-rolling-real-e2e.log` (3474 B, SHA-256 `44ccc2745c00c0a11e0341811a9f18287df6e73799f44c680802da88a66b75f1`); UTF-8 LF path-sanitized |
| `Us023RealIntegrationHarnessTest.RECOVERED_SANITIZED.java.txt` | **RECOVERED_AND_SANITIZED** | Original temp file was deleted after execution; recovered from local session tool-call log (pre-sanitization LF SHA-256 `b482f89f8759fefb87962b08ac9f682387a0a41651035d6a45736adef024fdef`) and sanitized to remove local credentials/paths. **Not the unmodified original on-disk file.** |

*(All committed-byte checksums are listed in `SHA256SUMS.txt` and preserved via `.gitattributes`.)*

## Academic Demonstration Screenshots (For PO `@ngocdg103`)

All four screenshots below are **TEST-only** captures using synthetic fixtures (`PWR_DEMO`, `WATER_DEMO`, `NET_DEMO`, `H-DEMO`, `P0001 -> P0002`, isolated `bluemoon_us023_ui_e2e_test` schema). They demonstrate UI behavior in an isolated TEST environment and make no production-readiness or real-payment claim:

1. **`screenshots/01-accountant-registered-unpaid.png`**: `ACCOUNTANT` after registering `000Ab-01` (`UNPAID/v0`, `entryApartmentCode = P0001`) with separate empty confirmation panel.
2. **`screenshots/02-accountant-confirmed-paid.png`**: `ACCOUNTANT` after confirming full receipt (`PAID/v1`, `250000.00 VND`, non-bank disclaimer).
3. **`screenshots/03-accountant-unknown-pending-retry.png`**: `ACCOUNTANT` in `UNKNOWN_PENDING` state after real commit + dropped commit reply (no Discard button; locked filters/register; retry-with-same-UUID button visible).
4. **`screenshots/04-admin-readonly-relocation-snapshot.png`**: `ADMIN` read-only view after relocating `H-DEMO` `P0001 -> P0002` (`000Ab-01` retains `P0001`; `000Ab-02` captures `P0002`; write buttons hidden/unmanaged).

## Executed Test Summary

- Untouched focused Java suite (`integration/us023-rolling` `0a8437b7`): **52/52 PASS** (`UtilityUiTest` 15 mock, `UtilityServiceTest` 20 in-memory, `UtilityDAOTest` 6 proxy JDBC, `UtilityContractTest` 3, `ProductionNavigationTest` 4, `SessionAuditTrailTest` 4).
- Temporary real E2E harness (`MySQL 8.4.13`, `root` on disposable `*_test`): **5/5 PASS** (`flow1`..`flow5`, `3.643 s`, `0 Failures, 0 Errors, 0 Skipped`).
