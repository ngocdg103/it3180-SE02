# US017 independent preliminary PO verification — actual execution

**Preliminary only; no formal ACCEPT/DONE.** Candidate branch integration/us017-qa-ad89f9a, exact HEAD87818d4234a990f76b26a1d51feb39285697e5ed, tree6098166f4dee305f335a4a7a7dd9735aa16bda29 verified. Clean detached worktree; no source/assertion/fixture-code changes. No QA environment accessed. Prepared T01–T12 matrix remains NOT RUN as a complete acceptance matrix; executed method-level evidence below is separate and must not be promoted into12/12 acceptance.

## Actual commands/environment and results

PO runner Windows DGN, JDK17.0.14+7/Maven3.9.9 offline. PO-owned portable MySQL8.4.0 reused with separate freshly created catalog `bluemoon_us017_dao_20261221_test` on127.0.0.1:33416, mandatory TLS/MySQLX disabled; application user SELECT-only, setup user schema-scoped, operator authority used only to apply unchanged TEST migrations. Config private/ACL restricted, never published. [Observed engine/TLS/grants](evidence/us017-mysql-environment.txt). Dedicated PO instance shut down after capture; schema/logs retained; no QA runtime/fixtures/credentials reused.

```powershell
# JDK17.0.14+7 and Maven3.9.9, exact detached candidate
mvn -o '-Dtest=AgencyReportFoundationTest#stagingEscapesAllTextAndHasOnlyFiveCellsNoActiveContent+successfulGenerationHasIntentThenTerminalAuditBeforeVisibilityAndRevokes+auditMetadataHasOnlyApprovedKeysAndTrustedOriginalActor+sourceChangeRequiresNewPreviewAndCannotGenerateOrAudit+forgedSelectionRejectedAndScopeProjectionViolationIsIncomplete+verifiedEmptyAndUnavailableSourceRemainDistinct,AgencyReportUiTest#ac01HappyPathExplicitSelectionAndInternalHtmlViewer+ac03RbacDenialSessionInvalidationAndStaleResultRejection' test
# Private read/setup configs and operator CNF; no values printed.
# BLUEMOON_US017_IT_ISOLATED=1; BLUEMOON_US017_IT_CONFIG=<private setup.properties>
# BLUEMOON_DB_CONFIG=<private SELECT-only read.properties>
# BLUEMOON_US017_IT_MYSQL=<owned mysql.exe>; BLUEMOON_US017_IT_OPERATOR_CNF=<private operator.cnf>
mvn -o '-Dtest=AgencyReportMySqlIT#exactProjectionOrderingAndSourceUnchanged+explicitFiltersEmptyUnknownAndNoGuessedStatus' test
```

|Run / layer|Actual PASS|FAIL|ERROR|SKIP|Evidence|
|---|---:|---:|---:|---:|---|
|Selected Foundation6 + real JavaFX UI2|8|0|0|0|[log](evidence/us017-targeted-log.txt)|
|Selected actual MySQL DAO2|2|0|0|0|[log](evidence/us017-mysql-log.txt)|

Both Maven exit0. Finish times2026-12-22T17:46:12+07:00 and17:46:50+07:00 respectively. [Sanitized case-level results](evidence/us017-preliminary-results.json) extracted from JUnit XML, no raw environment/secret-bearing properties. Ten selected methods, not a repeated engineering regression or ten completed normative cases.

## Observations and honest scope mapping

|Approved coverage|Observed PASS within executed scope|Limits / next evidence|
|---|---|---|
|AC01/T01,T02|Actual DAO projects5record fields; H1+THUONG_TRU=>resident1 only, valid all-status rows ordered resident3(P0101),1/2(P0102). Real JavaFX with mock Service checks five data columns plus a separate selection-control column, explicit scope/selection, internal viewer/off-FX calls. Real renderer escapes text, exactly5cells, no active/external elements.|DAO and Service/UI fixtures are separate. This is NOT one end-to-end UI→real Service→real DAO→MySQL report run.|
|Authority/purpose/reference|Static constants inspected: Simulated local ward police authority / Simulated residence management department / Residence information verification and reporting / BM-US017-DEMO-001; UI test asserts labels bind these constants, renderer checks synthetic label/reference.|No actual authority/PII disclosure authorized; label inspection is not stakeholder/legal certification.|
|AC01/02 T03,T05|Real Service implementation with synthetic source test double rejects source change/stale preview and forged selection; no false generation/audit.|Does not prove every concurrent DB/source race or complete validation/boundaries.|
|AC02/04 T06,T11|Real DAO verifies known-empty status DA_MAT=>0; unknown household=>NOT_FOUND. Service test distinguishes verified-empty vs unavailable source.|Did not execute all malformed/unverified history and error variants.|
|AC03 T08,T09|Selected real JavaFX test exercises RBAC/session/stale response; Service document revoked on close.|Not full pending-cleanup/cancel/crash/lifecycle matrix or platform qualification.|
|AC03 T10|Actual DAO dump before/after unchanged and SELECT account UPDATE denial. Service audit test verifies STARTED then SUCCESS before visibility; approved key set request_id/pham_vi/so_dong/loi, trusted original actor17, AGENCY_REPORT_GENERATE, objectId reference, beforeData null, SYNTHETIC_EXPLICIT_SELECTION, no H1 payload.|Audit sink is test double here, not persisted MySQL audit durability evidence. Full DB audit/intent/UNKNOWN fault mapping not executed.|
|No external delivery|Renderer selected test rejects script/link/href/src/form/iframe/http/https content; UI selected test uses internal viewer and inspected candidate constants.|Not network traffic capture or proof against every possible unauthorized disclosure; no external network delivery was invoked by these selected tests.|

Fixture binding: prepared R101/R102/R103 are conceptual. Actual DAO test defines resident1/2/3, H1→P0102 and H2→P0101; names “Synthetic <&> One”,“Synthetic Two”,“Synthetic Three”; statuses THUONG_TRU,TAM_VANG,TAM_TRU. Expected filtered DAO row is(1,Synthetic <&> One,H1,P0102,THUONG_TRU). UI test separately uses IDs1001/1002 and mocked HO-001/A101 labels; those are mock DTOs, not inserted into real apartment schema. Do not claim these are the original JSON's literal IDs or a single combined data path. Test manifests explicitly synthetic; no BQT verification invented.

Remaining formal gates: independent QA ACCEPT/current defect closure, authorized integration merge, final merged source identity check, independent PO complete AC/T evidence including uncovered error/audit/lifecycle/bounds and exact integrated data path. These preliminary results may be reused by source identity and actual scope, not substituted for missing coverage. No AC final verdict/PASS4of4/acceptance granted. No production navigation or #98 changes.