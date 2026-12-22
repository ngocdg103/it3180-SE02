# PR120 independent delta-review preparation

Prepared 2026-12-23 (Asia/Saigon). This is an author handoff, **not engineering approval**. Independent reviewer: Dev3 / `bbnahihi`; author: Dev2 / `NHGVinh`. Final non-author approval remains mandatory after upstream blockers resolve.

## Exact comparison

Previously independently reviewed HEAD: `93de970faef6a2f1f39ba5237eeee0ad8e55b9c8`, tree `b5153ab6d7b5783921c0e1095acb2ade07e870e9`; [COMMENT/HOLD6463678279](https://github.com/ngocdg103/it3180-SE02/pull/120#pullrequestreview-6463678279), no DAO-owned defect identified.

Latest synchronized executable DAO candidate at handoff preparation: `ed974843f3f7843980bcce357daea794e2c351b9`, tree `657251f0723aff36559aa696b0ac5aed757e19fb`. The commit publishing this handoff adds documentation/audit output only; resolve and record the live PR HEAD/tree when issuing any formal review. Do not use a documentation tree as a different tested executable candidate.

```text
git diff 93de970 ed974843 -- src/main/java/com/bluemoon/dao/VehicleDAO.java src/test/java/com/bluemoon/dao/VehicleDAOTest.java src/test/java/com/bluemoon/dao/VehicleMySqlIT.java
# empty: no owned VehicleDAO production or executable test delta
git diff --name-status 93de970 ed974843
```

The interrupted merge was already committed as `4062c1d4b8f54980a9ec66a71293e82fc12de62d`, parents `93de970` and shared `df1c27c`. It was pushed without rewriting history. Author-owned subsequent changes are verification records, raw logs, archived probes and checksums under `docs/verification/evidence/us022-resume-20261222`, plus the accompanying report. Archived `.java` files are outside Maven source roots and are not production changes or automatically failing build tests.

## Shared dependency delta (Dev1 owns)

Shared HEAD `df1c27c4bf6755e3e0de3d67ce1149d4c08f8755`, tree `6cf954ad6a448e664923ee1bae8819e1e7ffdd05`, replaces prior shared `8b44ff7`:

| File | Changed behavior | Review focus / current result |
|---|---|---|
| `dao/BillingDAO.java` | Real fence lock and configuration loader | Fence failures now pass; loader alone does not wire full billing |
| `services/VehicleServiceImpl.java` | Closes covering type interval on end/reuse | V13 exact boundary passes on both engines |
| `services/AuthService.java` | Removes AUTH_LOCK from logout | Responsive FX logout, but late successful login resurrects session: OPEN |
| `services/SessionCommitAdmissionTest.java` | Adds nonblocking logout supporting test | Supporting evidence, not complete Eng-S1 acceptance |
| `tools/managed-export/provision.py` | Safe digit-bearing column names; mandatory trigger inventory | Official two-engine provisioning PASS |
| `tools/managed-export/test_provision_triggers.py` | Targeted regression additions | Python4/4 preserved |

None of these shared files is reclassified as DAO-author-owned merely because the shared merge appears in PR120.

## Reused verification, with exact artifacts

All links below are relative to the committed [evidence directory](evidence/us022-resume-20261222/summary.json). No unchanged passing suite was rerun for this handoff.

- Official `provision_desktop`: MySQL8.0.46 and8.4.0 PASS; `payload_sha256`, all11protective triggers, missing/altered-trigger rejection, CA+hostname TLS. [Provisioning output](evidence/us022-resume-20261222/official-provisioning.json).
- Effective grants equal manifest:25table privilege tuples,154column tuples, exactly bounded audit EXECUTE, no global/schema-wide/GRANT OPTION/inherited/default/mandatory/proxy authority. [Exact grant verification](evidence/us022-resume-20261222/effective-grants-exact.json).
- `VehicleMySqlIT`: **28/28 PASS per engine**,0errors/skips. [8.0.46 log](evidence/us022-resume-20261222/dao80-official.log), [8.4.0 log](evidence/us022-resume-20261222/dao84-official.log). Test fixture setup uses privileged synthetic administration; scoped runtime cases use officially issued restricted credentials. This is not a claim that fixture setup or every test uses restricted credentials.
- Rolling production composition at `d78cd4d` passed Java31/31 and Python4/4. Published rolling `9acb6a28c72bb735ba1e3e20ebedd2a60c5da9f5` / tree `e4b633765a5027252aff317a2708e26bdebb0e96` adds evidence only. Historical rolling10/10, prior engine26PASS/2FAIL and superseded session/UI failures remain preserved.

## Tracked integration findings and exact reproductions

| Owner / task | Open invariant | Durable reproduction |
|---|---|---|
| Dev1 /22121 | Actual FX logout completes, then late successful login republishes invalidated session; login listener still under AUTH_LOCK | [LeadLateLoginProbeTest](evidence/us022-resume-20261222/LeadLateLoginProbeTest.java), [log](evidence/us022-resume-20261222/late-login-df1c.log), [handoff](https://github.com/ngocdg103/it3180-SE02/pull/118#issuecomment-7960096251) |
| Dev1 /22121 | Config/source/calculator/line/persistence/historical-reference path incomplete | [LeadBillingWiringMySqlIT](evidence/us022-resume-20261222/LeadBillingWiringMySqlIT.java), [8.0.46](evidence/us022-resume-20261222/final-wiring80.log), [8.4.0](evidence/us022-resume-20261222/final-wiring84.log):5failed wiring invariants per engine, separate V13 boundary1PASS |
| Dev3 /22122, now component CLOSED | Historical pending mismatch released unresolved original mutation; corrected by d1bcfe2, exact tree f578a35453ab8e41ff15b8016e55f43532957dac, APPROVE6464795836 | [Original probe](evidence/us022-resume-20261222/LeadVehicleMismatchProbeTest.java), [historical failing log](evidence/us022-resume-20261222/mismatch-79a5-tests.log), [4PASS affected-run metadata](evidence/us022-ui-d1bc-22115/result.json) |

For a corrective candidate, copy only the relevant archived probe into its stated Java test package in an isolated worktree and run the named affected method/class; configure private officially issued credentials locally. No shared credentials are distributed in Git. Recheck the original reproduction, corrected production path and affected rollback/session/source-history boundaries. Do not rerun the unchanged accepted matrix or infer full integration from fence acquisition and a loader method. Final billing source reconstruction / issued-source immutability acceptance remains blocked.

## Review activation

Prepared now; final review is **not yet unblocked**. Dev3 may inspect the narrow owned evidence delta now without issuing final approval. Dev3's UI correction was independently approved during this turn; Dev1's auth/billing corrections remain outstanding. When shared corrective candidates arrive, synchronize without discarding commits, record new exact HEAD/tree, verify only affected behavior, update this handoff, then request formal independent non-author DAO review. No self-approval, main merge, production migration, navigation activation or DONE is authorized here.
