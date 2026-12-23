# US-022 Lead verification recovery milestone

Recovered 2026-12-23 after workstation interruption. This milestone preserves
unfinished Lead verification for independent review; it is not final acceptance.

## Candidate changes

The existing rolling branch contains current main through evidence merge
`96b141251fd7eff8512e45f573120b311feaeca3` and the component service integration
at `643cfe8`. See Git ancestry for exact inherited component revisions.

The TEST runner creates an ephemeral HMAC key and nonce outside the artifact,
captures the privileged fixture inventory, and checks a fresh snapshot before
launching Maven. Java integration checks invoke the guard against their actual
restricted JDBC connection identity. Bindings include server UUID/version,
schema, runtime principal, grants inventory, grants-manifest hash and normalized
protective trigger bodies. Missing, changed, stale or wrong-run artifacts fail
closed. Operator and runtime connections are separate; runtime receives no
TRIGGER privilege. This trusts the local runner/operator on an exclusive
disposable server and does not defend against a compromised operator or host.

`LeadBillingWiringMySqlIT` preserves recovered billing/session probes and adds
source integrity, mapping and cutoff checks. `VehicleMySqlIT` business operations
use the restricted identity; privileged setup and inspection remain fixture-only.
The initial MySQL 8.4 failure log is retained: three fixture errors were corrected
by creating the billing actor and aligning a vehicle's instant with the local
month cutoff. These were test fixture corrections, not production fixes.

## Recovered completed verification

| Execution | Tests | Failures | Errors | Skips |
| --- | ---: | ---: | ---: | ---: |
| MySQL 8.0.46: VehicleMySqlIT + LeadBillingWiringMySqlIT | 62 | 0 | 0 | 0 |
| MySQL 8.4.0: VehicleMySqlIT + LeadBillingWiringMySqlIT | 62 | 0 | 0 | 0 |
| MySQL 8.4.0: additional focused billing probes | 5 | 0 | 0 | 0 |
| AuthService, BillingCalculator, BillingService, SessionCommitAdmission | 81 | 0 | 0 | 0 |

Completed Maven logs and JUnit reports are in the primary workspace under
`.tools/assignment-22172/`: `us022-live80`, `us022-live84`,
`us022-live84-corrective`, and `us022-unit`. These results were recovered from
completed pre-interruption executions; no claim of a post-reboot live rerun is
made. The focused five cases overlap the full suite and must not be counted as
five additional unique tests. Historical independent QA 185/185 is separate.

After recovery, Python guard tests passed 4/4 and provisioning trigger tests
passed 4/4; zero failures/errors/skips. `git diff --check` passed.

## Reproduction and pending gates

Provision a fresh official disposable TEST fixture on each supported engine with
`provision.py`. Keep the private result and TLS material outside Git. Run Maven
through `tools/managed-export/run_fixture.py --config PRIVATE.json -- ...`,
selecting `VehicleMySqlIT,LeadBillingWiringMySqlIT`, setting
`BLUEMOON_MYSQL_TEST=1`, the explicit `us022.mysql.url`, `us022.mysql.version`
and `us022.scoped.properties` for that exact restricted identity. Use Java 17.
Never reuse an attestation from an earlier invocation.

Final F1/F2 observation disposition and the full independent corrective review
remain pending. Review all Lead-authored fixture, guard and probe changes before
independent QA acceptance. Production navigation remains disabled, RG01–RG06
remain open, and no US-022/023 main merge is authorized.
