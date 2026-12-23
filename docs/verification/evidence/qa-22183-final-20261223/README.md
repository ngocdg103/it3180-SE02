# QA 22183 Final Evidence Bundle (US-022 & US-023)

- **Published Report Date:** `2026-12-23T11:57+07:00` (packaged without rerunning tests)
- **Base `origin/main` at Packaging:** `9e06d4931c29e03a44ba69a2abb38f6c4a9c09f7` (includes merged PR `#130`, PR `#131`, PR `#132`)
- **Frozen Candidate PR `#133` (US-022):** `integration/us022-rolling` @ `7d520200762f7b10d61e6bab957203e05c2171f5` (tree `03e11784416eec712658c122e2a952aeed33ef35`)
- **Frozen Candidate PR `#134` (US-023):** `integration/us023-rolling` @ `0a8437b780a890420890b938f79fc8772e7d8f58` (tree `7b5536cab2b701fb9fb7787145f88d7e543b19f5`)
- **Governance Status:** **NO `main` merge, NO production migration, NO production navigation activation, NO `DONE` declaration.** `RG01–RG06` remain **OPEN**.

## Bundle Contents

| Path | Description |
|---|---|
| [`docs/test/qa-22183-us022-us023-final-report.md`](../../../test/qa-22183-us022-us023-final-report.md) | Complete original final QA report dated `2026-12-23T11:57+07:00` (sanitized local paths only; all verdicts, metrics, and limitations preserved verbatim) |
| [`docs/test/qa-22183-acceptance-matrices.md`](../../../test/qa-22183-acceptance-matrices.md) | Consolidated US-022 & US-023 acceptance matrices, historical failures, harness corrections, unit/mock-only and restricted live `NOT RUN` limitations |
| `harnesses/test_us022_attestation_and_triggers.py` | Reusable US-022 live attestation & trigger tamper test suite (`ATT-01..06`, `TRG-01..03`) |
| `harnesses/QaUs023GapClosureIT.java` | Reusable US-023 gap-closure restricted dual-engine E2E & invariance IT (`gap01..gap03`) |
| `harnesses/QaUs023FullOracleIT.java` | Reusable US-023 full Rev 5 six-oracle restricted MySQL IT (`13` cases) |
| `harnesses/QaUs023DaoMySqlIT.java` | Reusable US-023 early backend restricted `UtilityDAO` IT (`12` cases) |
| `harnesses/qa_us023_mysql_verify.py` | Reusable US-023 schema/F2/D1/D2/triggers/grants/race verifier (`34` checks) |
| `harnesses/start_qa_mysql_tls.py` | Reusable ephemeral WSL2 Docker MySQL `8.0.46`/`8.4.0` TLS launcher |
| `reports-history/QA_US-022_20261223_003207.md` | Superseded US-022 rolling `b33d7cd` report (historical reference only; NOT fresh results for `7d52020`) |
| `reports-history/QA_US-023_20261223_013536.md` | Historical early backend `FAIL / CHANGES REQUESTED` report on PR `#128` `957b942` |
| `reports-history/QA_US-023_20261223_111458.md` | Historical corrective PR `#128` `ae7e2ee` / PR `#127` `f4f09c4` / rolling `0a8437b` report (includes `0a8437b` blob checksums) |
| `SHA256SUMS.txt` | LF-normalized committed Git blob SHA-256 manifest covering this bundle and both `docs/test/qa-22183-*.md` files |

## Original Available Raw Logs & Honest Disclosure

Per local QA workspace policy (disk-space hygiene on host OS), disposable `.qa-tmp/` raw Maven/console logs produced during the `2026-12-23` test runs were cleaned after each report was finalized. **No raw logs were fabricated or regenerated.** Original committed raw test logs available on GitHub (`origin/main`) are preserved verbatim in:

- **PR `#130` (merged `2b25a3e`):** `docs/verification/evidence/lead-closure-20261223/` (`case-results.json`, `us022-unit.log`, `us022-live80.log`, `us022-live80-corrective.log`, `us022-live84.log`, `us022-live84-corrective.log`, `us023-integrated.log`, `us023-live80.log`, `us023-live84.log`, `SHA256SUMS.txt` — manifest independently verified `9/9 EXACT MATCH`).
- **PR `#132` (merged `9e06d49`):** `docs/verification/evidence/us023-real-e2e-20261223/` (`us023-rolling-0a8437b-focused.sanitized.log`, `us023-rolling-real-e2e.sanitized.log`, 4 TEST-only screenshots, recovered harness, `SHA256SUMS.txt`).

## Sanitization Notes

- Local absolute Windows/WSL filesystem paths (`<workspace>`, `<qa-beacon>`) and local file URI links were replaced with neutral placeholders or repo-relative links.
- No passwords, tokens, private keys, or personal data are included. `start_qa_mysql_tls.py` generates ephemeral random root credentials at runtime via Python `secrets`.

## Verify Manifest

```bash
sha256sum -c docs/verification/evidence/qa-22183-final-20261223/SHA256SUMS.txt
```

## Addendum (Priority B/C — US-023 Rev 5 Normative Matrix Correction)

- Original Priority A commit (preserved unchanged): `89a57b5f43e9daf0d19c9ca9382ebef2d21b0d33`
- Normative Rev 5 addendum (addresses Lead PR `#134` `#issuecomment-7980174508`): `docs/test/qa-us023-rev5-normative-matrix-addendum.md`
- New targeted harness: `harnesses/QaUs023U19U20IT.java`
- Sanitized U19/U20 logs: `logs/u19_mysql80_sanitized.log`, `logs/u19_mysql84_sanitized.log`, `logs/u20_mysql80_sanitized.log`, `logs/u20_mysql84_sanitized.log`
