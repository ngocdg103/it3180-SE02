# US-020 — Independent PO business acceptance,16/12/2026

**ACCEPT implementation in the tested scope: AC01 PASS / AC02 PASS / AC03 PASS / AC04 PASS.** All13 baseline scenarios are checked below. No production code/AC/WBS changed; code PR remains unmerged, no production navigation enabled, no US020 DONE claim.

## Tested baseline / integration

[Baseline#84](https://github.com/ngocdg103/it3180-SE02/pull/84) merged; read four CONFIRMED AC in SRS/RTM and13 R20-T scenarios in [baseline handoff](../design/us020-us022-baseline-handoff.md). Tested [integration#87](https://github.com/ngocdg103/it3180-SE02/pull/87) expected=actual HEAD **2b20d84b08cc5559a5dadb630f12d1378f9eec07**; actual `git rev-parse HEAD^{tree}` **30fd63497b271bb9787389eba1e7bc7926ea6bc0**, matches the reported tree independently. #85 and #86 fetched HEADs are both ancestors of #87 (exit0), so the checkout already contains the integration; no alternative tree substituted. Rechecked GitHub after runs: same HEAD, OPEN Draft, mergeable. Main reference645d695; source/SQL diff against tested HEAD clean.

## Independent TEST environment

Own MySQL Community **8.4.0**, new datadir owned by PO, loopback127.0.0.1:33335, mysqlx disabled; schema-scoped account with newly randomized credentials. TEST schemas `po020_accept_test`, `po020_dao_test`, `po020_e2e_test`, `po020_regression_test`; no Dev1/QA database/logs copied. JDK17.0.14+7, Maven3.9.9, JavaFX17.0.18, Windows. Engine proof [engine.txt](evidence/po020/engine.txt); own server shut down after final runs.

PO harness independently constructs schema from tracked schema/migrations US001/005/006/007/008/019/010, initializes three households and C_A with paid dates01/12,15/12,16/12 and exact amounts100000/250000/50000. UUIDs A/B/C are distinct. Writes use real US010 ContributionDAO + SessionAuditTrail in caller transaction; no fabricated result object. Fixed business day16/12/2026 Asia/Bangkok for DAO/UI. Service uses actual request clock on the same day. Fixture is synthetic-only structure/business-rule evidence, not real BQT/bank reconciliation or dataset registry approval.

[PO harness](probes/PoUs020AcceptanceMySqlIT.java) has13 independent scenario methods and its own fixture, does not inherit Developer fixtures. Reads use real Service + DAO + MySQL. Observation hooks inject concurrent commits/session replacement around the real snapshot; deny case has a separate access counter and must never call repository. UI error-state case injects safe error only after an initial real report; it does not replace happy-path query results. Additional existing DAO/E2E/UI tests were freshly executed by PO, not accepted from Developer/QA reports.

Initial preparation hit an ambiguous Java import Group in PO harness, so first three invocations executed zero tests; fixed only import to javafx.scene.Scene. These compile errors are setup errors, not product verdict. Final runs below use new datadir/schema and unchanged business assertions. Original unit regression also passed26 before final run; not added to final counts as unique tests.

## 13 scenarios — input / expected / actual

| Scenario / AC | PO input and expected | Actual / verdict |
|---|---|---|
| R20-T01 / AC01 | C_A full; A100000+B250000+C50000; H1=350000/2,H2=50000/1; other campaign900000 and receipt990000/credit333000 excluded | PASS: total400000,count3,homes2; H1=350000; details/groups invariants and DB dump unchanged. E2E confirms real UI400,000/3, five PII-free detail columns. |
| R20-T02 / AC01 | from01/12 through15/12 inclusive =>350000/2/home1; reversed/half pair invalid | PASS: exact totals and VALIDATION_ERROR/null for rejected pair. |
| R20-T03 / AC01 | H2/day16 =>50000/1; missing household not found; valid H3 no contribution | PASS:50000/1/home1, NOT_FOUND/null, H3 zero/empty. |
| R20-T04 / AC01 | Retry UUID_A same100000; then conflict100001; then new UUID_D25000 | PASS: replay keeps400000/3, conflict rejected by US010 DAO, D yields425000/4; no duplicate UUID count. E2E excludes uncommitted row and audit-only FAILED. |
| R20-T05 / AC01 | Commit D on second connection after campaign snapshot read; inspect report then refresh | PASS: first400000/3, next425000/4, count/list/groups agree; no mixed3/425000. |
| R20-T06 / AC02 | Missing/case code, null, whitespace/injection/code21; valid existing code20 | PASS: NOT_FOUND for valid syntax missing/case, VALIDATION_ERROR for bad input, code20 empty SUCCESS. E2E UI also clears old success on errors. |
| R20-T07 / AC02 | Invalid29/02/2025, valid29/02/2024 parser, range outside campaign, to17/12 future, reversed/half pairs | PASS: invalid calendar rejected, valid leap represented; Service rejects outside/future/pair. E2E UI tests invalid date text before dispatch. |
| R20-T08 / AC02 | Insert committed row without SUCCESS audit; select H3 or date/H2 that would hide row | PASS: INCOMPLETE_DATA/null for entire campaign, never zero. Fresh DAO/E2E tests additionally cover unsupported mutation traces/schema, invalid source fields/dates/references and campaign isolation. |
| R20-T09 / AC02 | Duplicate SUCCESS evidence for A; separate LARGE campaign amounts9999999999999999999+1 | PASS: C_A remains400000/3; LARGE exact10000000000000000000/2/home1, no19digit cast/float wrap. |
| R20-T10 / AC03 | ADMIN/ACCOUNTANT same filter; RESIDENT/no session with counter repository | PASS: staff400000/3, denied roles DENIED with0 repository calls. Scope/privacy/error-safe states also checked by fresh Service/UI regression. |
| R20-T11 / AC03 | Replace login with same ACCOUNTANT after real read; compare business/audit/receipt dump before/after | PASS: DENIED/null and byte-equal dump; E2E exercises in-flight session/logout and discarded UI responses. |
| R20-T12 / AC04 | Valid H3 no-match, EMPTY campaign, FUTURE campaign no rows | PASS: all SUCCESS amount0/count0/households0/groups/detail empty. Missing audit handled as error in T08, no BQT/residence dependency invented. |
| R20-T13 / AC04 | Real UI request followed by controlled SYSTEM_ERROR; worker-thread observation | PASS: first detail3, second detail0 and total—, no stale success; gateway off-FX. Fresh E2E/UITest supplements loading/invalid input/filter/dispose/session errors; no export/file. |

All13 named PO cases have no assertion failure/error/skip; [PO XML](evidence/po020/PoUs020AcceptanceMySqlIT/TEST-com.bluemoon.dao.PoUs020AcceptanceMySqlIT.xml). Boundary variants not individually authored in PO harness are explicitly labelled supplemental fresh DAO/E2E/UI tests, not claimed as manual execution of every variant or inherited Dev evidence.

## Commands and final results (per invocation, overlapping coverage)

Set JAVA_HOME JDK17, BLUEMOON_MYSQL_TEST=1 and BLUEMOON_DB_URL/USERNAME/PASSWORD to own server/schema. Passwords local only. Commands actually run:

```text
mvn -o -Dtest=PoUs020AcceptanceMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ContributionReportMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ContributionReportE2eMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ContributionReportServiceTest,ContributionReportDAOTest,ContributionReportUiTest -Dsurefire.useManifestOnlyJar=false test
```

| Run | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| PO13 scenarios |13|0|0|0|
| DAO MySQL |15|0|0|0|
| Real JavaFX/Service/DAO/MySQL E2E |10|0|0|0|
| Service/DAO/UI regression |26|0|0|0|

[Machine-readable counts/SHA/schema](evidence/po020/results.json). Logs/XML included by invocation; only process properties removed from XML to avoid environment secrets, testcase/failures preserved. Logs normalize whitespace only. No broad full-regression claim and no sum presented as unique coverage. No existing production assertions or AC weakened.

## Verdict / limits / handoff

AC01 PASS via T01..05; AC02 PASS via T06..09; AC03 PASS via T10..11; AC04 PASS via T12..13, supported by fresh integration/regression. No business mismatch/new product bug found in the tested scope, so no bug issue created. Missing counterpart evidence remains an expected INCOMPLETE_DATA condition, not a zero contribution report. No bank verification, real cash verification, BQT certificate or imported-source certification is supplied by these synthetic tests.

Scope review: report DAO/Service reads only, no write/export/refund/cancel/amendment API or UI workflow introduced; request cancellation on UI dispose means cancel read task, not cancel financial transaction. Receipt/invoice/credit sentinels unchanged, no recalculation debt. Report source integrity validates committed contributions+SUCCESS evidence; no hidden edit/refund assumed. WBS remains DAO/UI Dev3, Service/fix Dev1, QA then PO.

**Recommend ACCEPT business implementation at tested HEAD/tree**, conditional integration release gate: Lead review, Ready status, required reviews/checks/protection and recheck exact head/diff/mergeability/dependencies before merge. #87 still Draft/unmerged at last check; no CI absence interpreted PASS. PO does not merge, enable production navigation or declare US020 DONE. Source changes after this HEAD require affected retest. Baseline#84 AC remain unchanged; US022 Could decision unaffected.


## Post-merge verification —16/12/2026 — US020 DONE

Theo chỉ thị “FINAL MERGE US-020 PR87”, PO được ủy quyền final merge sau QA/PO ACCEPT. HEAD mới562ddc4e1882070b7adb6cd8026e3e7945abb0c7 đã fetch và kiểm chính xác, GitHub mergeable=true/clean; Ready rồi merge commit qua GitHub API không bypass. #86 merge438d7aabf1e9eb3106fb070ad89b18a700d49af0, #85 mergeb9f410f36f2abf663b62f5466eb78ba932e86d77, #87 merge**a75c78c018e8264e9a4f0dd51f6f3c1487b6cd10**. Final origin/main cùng SHA #87 merge.

Final full tree0d886c38de08bbe9cd5caa11a50058111cd1a952; src subtreeca142718b75921ea86691d439ec531c2c9450f05 bằng src của QA/PO tree30fd63497b271bb9787389eba1e7bc7926ea6bc0. `git diff --exit-code <accepted-tree> origin/main -- src database pom.xml` exit0. Full-tree difference là bốn tài liệu US021 đã tồn tại trên main trước lần merge, không code US021 mới. Delta #87 chỉ6 source/test integration và3 tài liệu US020, diff-check đạt; không WBS/AC/production navigation changes.

GitHub main protected=false, branch rules empty, quyền push/merge có; không required reviews/checks chặn. GitHub checks/statuses vắng không được tính là test PASS. QA383/383 regression trên HEAD mới theo chỉ thị Lead; PO actual13/13 + DAO15/15 + E2E10/10 + regression26/26 ở source tương đương như bảng trên. Không chạy lại regression vì source/test/database/pom không khác bản ACCEPT; không claim PO tự chạy383.

**US020 DONE theo AC01..04 và R20-T01..T13, code đã có trên main, final merge gates đã đạt theo ủy quyền hiện tại.** Các nhận xét chưa merge/Draft ở sections trên ghi lịch sử acceptance, được post-merge record này thay thế về trạng thái. Production navigation tiếp tục disabled, scope read-only report không đổi; #89 và US021 code PR không merge. WBS/AC/ownership giữ nguyên. Hồ sơ này cập nhật trong PR88, không tự merge thêm PR tài liệu.
