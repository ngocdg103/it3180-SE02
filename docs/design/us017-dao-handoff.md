# US017 — Dev-2 bounded synthetic report DAO

Contract [ACK](https://github.com/ngocdg103/it3180-SE02/pull/107#issuecomment-7910995869)
was published before implementation. This branch is stacked on PR107 exact HEAD
`98452834931c4502008f94850404e89878db6196`, tree
`631920d4333a62877f36de232f27b51b1a9e2173`, itself based on merged PR106
`d65a06f35fb73185460ff839b37d99e52b8d611f`. No shared DTO/interface/signature edit.

## Ownership and composition

Dev-2 owns `AgencyReportDAO`, `AgencyReportConnections`,
`AgencyReportSyntheticSource` and their DAO tests. Existing signature-only
AgencyReportRepository/SourceSnapshot are reused unchanged. Service/session/audit,
HTML generation/presentation, UI and navigation are outside this branch.

The operator subsequently approved US017 UI reassignment Dev-1→Dev-3; Dev-1
retains shared API/Service, Dev-2 DAO. [PO/owner coordination and exact WBS update
request](https://github.com/ngocdg103/it3180-SE02/pull/107#issuecomment-7911165247)
preserves the old owner as history. PO is responsible for applying the referenced
workbook/ownership update; this DAO branch does not silently rewrite the workbook.

Dev-1 composition (not navigation activation):

```java
var admitted = AgencyReportSyntheticSource.verify(
    exactTestCatalog, "SYNTHETIC_TEST_ONLY:REVIEWED_FIXTURE", reviewedFixturePath,
    pinnedFixtureSha256, declaredSyntheticResidentIds, declaredSyntheticHouseholds,
    explicitlyIsolatedTestConfiguration);
AgencyReportRepository repository = new AgencyReportDAO(
    AgencyReportConnections.mysql(explicitPrivateTestDatabaseConfig), admitted);
```

No default database constructor exists. Pin the independently reviewed synthetic
fixture bytes and exact declared identities; changing them requires deliberate
operator review, not runtime discovery of arbitrary resident data. The hash
checks file integrity, not legal provenance or proof that arbitrary data is
fictional. TEST suffix/environment alone never admits a source. Configuration
and manifest are trusted operator inputs, not UI input. No production or copied/
anonymized production fixtures are permitted. Use a dedicated SELECT-only DAO
account; audit appender has its own separately reviewed permissions/deadlines.

Connection factory sets Connector/J acquisition/read timeouts from remaining
deadline (<=5s), server prepared cursor fetches<=256, no reconnect/multiqueries.
Competing timeout/cursor URL properties are rejected, because URL values override
Properties. Connect only through a vetted explicit TEST configuration; no fallback
to default DatabaseConfig.load occurs inside the DAO. The injectable connection
port must honor the same acquisition/cursor bounds if replaced by integration.

## Source, privacy and snapshot rules

Each call closes a fresh read-only REPEATABLE_READ transaction with rollback only.
All five source tables must be InnoDB on MySQL8 and expected text widths must hold
before source text is retrieved. Catalog must exactly match the admitted manifest.
Admission scans only resident IDs/household membership in keyset pages and rejects
missing/extra/unlisted identities. Scope references use exact binary identity;
unknown household/apartment returns NOT_FOUND. No broad Resident or US015 Row is
loaded. Name<=50, household<=20 and apartment<=10 follow the merged schema.

Only ID/name/household/apartment/derived status enter report rows. Residence loader
selects the event fields required by merged ResidenceTimeline.replay plus verification
evidence; never notes, DOB, CCCD, gender, contacts, accounts or financial attributes.
Verifier presence/hash is checked without returning its raw name. BASELINE evidence
must be SYNTHETIC_TEST_ONLY with the exact pinned manifest reference/hash and valid
prior-present rules. New-registration history is admitted only for declared synthetic
identities. Replay is the existing US004 engine, not duplicated transition logic.
Final replay household must equal current resident membership in the same snapshot.

Scope households are processed deterministically; statuses are all explicit. All
scoped residents are verified before status filtering/verified empty, including those
not matching the selected status. Rows sort by apartment then numeric resident ID;
count is derived. SHA256 fingerprint includes scope/statuses, identity/name/membership,
apartment, replay/correction/verification inputs and manifest identity, excluding asOf.
It stays internal, never authority or audit/UI data. Confirmation calls snapshot again
on a fresh transaction; Service compares its full snapshot/fingerprint and returns
STALE_PREVIEW before publication. DAO never trusts a caller preview token.

## Bounds and failures

One/two binds per data query; fixed SQL, no generated unbounded IN list. Residents
and admission use256-row keyset pages; per-resident history uses128-row pages.
The1001st matching row marks whole-request RESOURCE_LIMIT while remaining source
verification continues; no first1000/truncated success or hidden late corruption.
Only1000 result rows are retained. Scratch reserves metadata/page/output storage and
2048 conservative bytes per retained event (including downstream replay maps/states)
before growth, max16MiB. Per-resident scratch is released from accounting after replay;
results remain accounted. Large history is rejected before calling unbounded replay.
This is conservative allocation accounting, not an unsupported exact JVM/native RSS claim.

Every query timeout<=5s within AgencyReportWork's30s monotonic deadline. Poll between
rows/pages; watchdog aborts the owned connection once on cancellation/deadline, and
try-with-resources closes statements/results/connection. Socket/acquisition controls
remain necessary: cancellation cannot make a noncompliant replacement driver/connection
factory bounded. Connection.abort and JDBC driver cancellation are tested with real
Connector/J8.4.0. No worker/session is restored by late completion.

Null input=>VALIDATION_ERROR; missing selected relation=>NOT_FOUND; wrong catalog,
schema drift, nontransactional/missing/unverified/mismatched source=>INCOMPLETE_DATA;
rows/scratch overflow=>RESOURCE_LIMIT; cancellation/deadline/query timeout=>TIMEOUT;
other SQL failure=>SYSTEM_ERROR. Failure has null payload, fixed Field/SOURCE and no
raw SQL, exception, resident data or path. No source write/commit, migration, schema
creation, audit, report file or HTML inside runtime code.

## Focused developer evidence

See [sanitized results](../verification/evidence/us017-dao/results.json). Run only
AgencyReportDAOTest and AgencyReportMySqlIT (plus unchanged contract tests as indicated
in results); no unrelated full matrix. Environment: JDK17.0.17, Maven3.9.9 offline,
Connector/J8.4.0 and existing portable MySQL8.4.0 bound127.0.0.1:33326.

Separate disposable schema `bluemoon_us017_dao_20261221_test`; operator configuration
is local/ACL-protected. Fixture writer has schema-only DDL/DML/trigger privileges;
runtime DAO account SELECT only, with an explicit UPDATE-denied assertion. Operator
CLI applies the unchanged existing migrations because trigger creation under binary
logging requires setup authority. No global server setting changed. No other schema,
especially the US016 PO fixture, was accessed or modified by tests. The existing
server was reused, no duplicate server provisioned and no server shutdown performed.

Reproduce from a fresh separately provisioned schema of that exact name. Set only
private paths, never paste file contents:

```powershell
$env:JAVA_HOME='V:\it3180-SE02\.tools\jdk17\jdk-17.0.17+10'
$env:PATH="$env:JAVA_HOME\bin;$env:PATH"
$env:BLUEMOON_US017_IT_ISOLATED='1'
$env:BLUEMOON_US017_IT_CONFIG="$env:LOCALAPPDATA\BlueMoon\us017-dao\us017_fixture.properties"
$env:BLUEMOON_DB_CONFIG="$env:LOCALAPPDATA\BlueMoon\us017-dao\us017_read.properties"
$env:BLUEMOON_US017_IT_MYSQL='V:\it3180-SE02\.tools\mysql84\mysql-8.4.0-winx64\bin\mysql.exe'
$env:BLUEMOON_US017_IT_OPERATOR_CNF="$env:LOCALAPPDATA\BlueMoon\us016-po\operator.cnf"
'BLUEMOON_DB_URL','BLUEMOON_DB_USERNAME','BLUEMOON_DB_PASSWORD' | ForEach-Object { Remove-Item "Env:$_" -ErrorAction SilentlyContinue }
& 'V:\it3180-SE02\.tools\maven\apache-maven-3.9.9\bin\mvn.cmd' -o test '-Dtest=AgencyReportContractTest,AgencyReportDAOTest,AgencyReportMySqlIT' '-Dsurefire.useManifestOnlyJar=false'
```

Integration fixture setup drops/recreates ONLY this exact dedicated test schema's
source tables. Never redirect it to another schema or run concurrently with a tester.
The fixture guard checks catalog before setup. Read-only runtime never performs setup.
No raw Surefire XML/system-properties or private config is published.

| AC/scenario | DAO evidence / limits of claim |
|---|---|
|AC01 T01/T02|Explicit multi-household/status filter, five-field projection, count/order, allowed HTML metacharacters preserved as data; rendering/selection belongs to Dev-1/Dev-3.|
|AC01 T03|Stable fingerprint, name/evidence change detection, two-connection snapshot consistency and fresh-call detection; actual preview token/STALE_PREVIEW orchestration remains Service.|
|AC02 T04/T05/T06|Scope DTO reused; unknown references, wrong catalog/manifest, undeclared identity, missing history, real-BQT evidence, invalid replay, schema drift fail closed with null result.|
|AC02 T07 / AC03 T10|SQL error redaction, SELECT-only database account and source-before/after invariance; audit faults are not DAO responsibility.|
|AC03 T08/T09|DAO cancellation/no late success; ADMIN/session role/generation and publication tests remain Service/UI integration, not claimed DAO coverage.|
|AC04 T11/T12|Verified empty vs invalid source,1000/1001, late corruption beyond sentinel, exact scratch/+1 unit boundary and adversarial long-history IT, timeout/abort/cleanup and transaction configuration.|

Initial attempt:6 unit PASS/9 integration setup ERROR due to trigger privileges; retained
locally, not relabelled PASS. Subsequent bounded DAO run18/18 PASS; InnoDB/schema guard run passed19/19 at18:58:08 +07:00. Final committed
timeout-cleanup/wrapped-timeout run completed2026-12-21 at19:00:49 +07:00:
**30/30 PASS, zero failures/errors/skips** (DAO unit7, MySQL IT13, unchanged
contract10), Maven BUILD SUCCESS. Tested code `bb78185e89997baac65453c410dbbbf4bbae1ba6`,
tree `4f0a14c6adb4805246f3682d83f7ddcb2b4027fc`. Final log and fresh Surefire
reports agree; recovered without rerunning. Rollback failure cannot replace a
primary timeout/refusal; connection-close exceptions are suppressed behind the
primary exception by try-with-resources. Full source/test compilation passed in
this final Maven run; the earlier empty compile log is not standalone evidence. No observed product failure is hidden by that history.
No independent QA/PO acceptance or full AC PASS claim.

Dev-1 must supply deadline-aware audit Appender/Lookup, full preview/selection/source/session
recheck and synthetic manifest composition, then integrate with Dev-3 viewer. QA/PO run
their own exact integrated SHA/fixtures. PR107 remains the explicit stacked dependency;
review Dev-2 changes against that branch and retarget/rebase deliberately after its merge.
No US022/US023 code, PR98 integration, navigation activation, self-merge or DONE.
