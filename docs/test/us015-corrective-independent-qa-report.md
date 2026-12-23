# US-015 Corrective Independent QA Report (PR #122)

- **Decision / Scope:** Independent targeted evidence recovery and fresh verification for PR `#122` (`fix/us015-session-race`)
- **Authorization:** Owner-authorized evidence recovery and publication (no production code changes, no self-merge, no DONE declaration)
- **Tested PR:** [PR #122](https://github.com/ngocdg103/it3180-SE02/pull/122)
- **Candidate HEAD SHA:** `7c02f3fc20a0308b7d388ca61fbaee3dd0f2a2ac`
- **Candidate Tree SHA:** `120471a81e8bceaa8858a06487b134e48315faa2`
- **Base `origin/main` at recovery time:** `a2484648e0c0af780eb2372fface7fe4e8f8a16c` (tree `fb8331ae958babb2a975c7ecad988595219b210d`)
- **Engineering Review State (preserved from prior report `QA_US-004_20261223_000118.md`):** Prior `CHANGES_REQUESTED` (`6463704182` on `fa401633`) superseded by **`APPROVED` (`6464429468`, `2026-12-22T16:49:12Z`)** on HEAD `7c02f3fc`.
- **Verdict:** **PASS / ACCEPT (corrective service candidate only; NOT a DONE declaration)**

---

## 1. Provenance & Historical-vs-Fresh Reconciliation

- **Original consolidated report preserved:** `QA_US-004_20261223_000118.md` (SHA-256 `3E519F09A7BB117ED6458BB9A76EE46FAE845DC469559436B466DC46EE84FBCE`, verified exact match).
- **Historical PR `#121` evidence NOT overwritten:** Already merged into `origin/main` via `c7b0163` (`docs/test/us015-independent-qa-report.md` and `docs/test/us015-evidence-reconciliation-20261222.md`).
- **Missing original raw artifacts (explicit disclosure):** Original temporary raw Maven logs and the original `QaUs015SessionRaceProbeTest.java` from the earlier `22/22` execution were cleaned with `.qa-tmp/` and `.worktrees/` at the end of that session. No fabricated or backdated artifacts are presented.
- **Reconstructed independent probes:** `docs/test/evidence/qa-recovery-20261223/us015/QaUs015SessionRaceProbeTest.java.txt` is a **fresh reconstruction** written from documented verification requirements and stored as `.txt` (outside `src/test/` Maven discovery).

| Execution | Date / Time (local `+07:00`) | Suite Breakdown | Result | Provenance |
|---|---|---|---|---|
| Historical US-015 acceptance | 2026-12-22 (PR `#76` / `#121`) | `143/143` automated + `8/8` probes | PASS | Preserved in merged PR `#121` (`c7b0163`) |
| Earlier corrective run | 2026-12-23 `00:01:18` | `ResidentStatisticsServiceTest` `12/12` + original probe `10/10` | `22/22 PASS` | Summary preserved in `QA_US-004_20261223_000118.md`; raw files cleaned earlier |
| **Fresh reconstructed run (this report)** | **2026-12-23 `01:00:40`** | **`ResidentStatisticsServiceTest` `12/12` + reconstructed `QaUs015SessionRaceProbeTest` `12/12`** | **`24/24 PASS`** (`0 FAIL / 0 ERROR / 0 SKIP`) | **Fresh raw log & `.java.txt` source published here** |

> Historical `22/22` and fresh `24/24` are kept strictly separate and are **not** summed together.

---

## 2. Environment & Exact Command

- **OS:** Windows 11 (`amd64`), PowerShell 5.1
- **JDK:** Oracle JDK `17.0.12+8-LTS-286` (`D:\tools\JDK\jdk`)
- **Maven:** Apache Maven `3.9.9`
- **Worktree:** detached HEAD `7c02f3fc20a0308b7d388ca61fbaee3dd0f2a2ac`
- **Command:**
  ```powershell
  Remove-Item Env:BLUEMOON_MYSQL_TEST -ErrorAction SilentlyContinue
  mvn.cmd -o test "-Dtest=ResidentStatisticsServiceTest,QaUs015SessionRaceProbeTest"
  ```
- **Exit code:** `0` (`BUILD SUCCESS`, total time `45.623 s`, finished `2026-12-23T01:00:40+07:00`)

---

## 3. Targeted Verification Matrix (Fresh Reconstructed Suite)

| Probe | Requirement Verified | Outcome | Repo Calls |
|---|---|---|---|
| `probe01` | Valid `ADMIN` and `ACCOUNTANT` sessions succeed | **PASS** | 2 (1 each) |
| `probe02` | Logout before initial capture completes is denied | **PASS** | 0 |
| `probe03` | Logout between authorization check and principal capture is denied | **PASS** | 0 |
| `probe04` | Same-account replacement between principal capture and generation lookup is denied (regression for `6463704182`) | **PASS** | 0 |
| `probe05` | Different-account replacement between principal capture and generation lookup is denied | **PASS** | 0 |
| `probe06` | Logout, same-account relogin, different-account `ADMIN_B` relogin, and `ACCOUNTANT` relogin during repository execution (deterministic `CountDownLatch` barriers) all return `DENIED` with `null` snapshot | **PASS** | 4 barrier cases |
| `probe07` | Invalid session generations (`0`, `-1`, `Long.MIN_VALUE`) denied | **PASS** | 0 |
| `probe08` | Unauthorized initial sessions (no session, `RESIDENT`, even with permissive `AuthorizationService` stub) denied | **PASS** | 0 |
| `probe09` | Final authorization remains bound to original session generation; changed generation returns `DENIED` with `null` snapshot | **PASS** | 1 |
| `probe10` | `SessionContext.class` monitor is NOT held during repository execution (`assertFalse(Thread.holdsLock(SessionContext.class))`) | **PASS** | 1 |
| `probe11` | Same-session profile refresh (`SessionContext.refreshCurrentUser`) preserves generation and succeeds | **PASS** | 1 |
| `probe12` | Read-only snapshot (`residents()` unmodifiable) does not mutate `SessionContext` | **PASS** | 1 |

Existing suite `ResidentStatisticsServiceTest`: **`12/12 PASS`** (`0.271 s`).
Reconstructed suite `QaUs015SessionRaceProbeTest`: **`12/12 PASS`** (`0.615 s`).

---

## 4. Artifacts & Governance Limits

- Probe source (`.java.txt`, outside Maven discovery): `docs/test/evidence/qa-recovery-20261223/us015/QaUs015SessionRaceProbeTest.java.txt`
- Sanitized raw log: `docs/test/evidence/qa-recovery-20261223/us015/us015_pr122_maven.log`
- **Checksum integrity correction (`2026-12-23`, Lead blocker `7962384867`):** Commit `63c0a3e`'s `SHA256SUMS.txt` recorded the pre-publication Windows CRLF SHA-256 for `us015_pr122_maven.log` (`f5b26af9...353c`, 2,699 bytes), whereas Git normalized the committed blob to LF (`core.autocrlf=true`, `8d8c9269...ef96`, 2,653 bytes). `SHA256SUMS.txt` has been corrected to match the exact committed LF Git blob bytes, with the historical CRLF hash preserved in comments and Git history. No log or probe source bytes were modified and no tests were rerun.
- **Limitations & open gates:**
  - Reconstructed probes are fresh artifacts, not byte-for-byte recoveries of the deleted temporary files.
  - This report covers **PR `#122` corrective service verification only**.
  - Production navigation remains **DISABLED**, `RG01–RG06` remain **OPEN**, and US-015 is **NOT declared DONE** by QA.
