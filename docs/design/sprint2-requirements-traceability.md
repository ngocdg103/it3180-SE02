# Sprint 2 — Requirements Traceability Matrix

## Final academic acceptance overlay — 2026-12-23

| Story | AC and normative cases | Frozen QA evidence | Merged result / PO status |
|---|---|---|---|
| US-022 Could | AC01–AC04; V01–V20 | [QA 22183 original report and mapping](https://github.com/ngocdg103/it3180-SE02/blob/89a57b5f43e9daf0d19c9ca9382ebef2d21b0d33/docs/test/qa-22183-acceptance-matrices.md), candidate `7d520200762f7b10d61e6bab957203e05c2171f5`; five opt-in SKIP remain distinct | Merge `6ab08e3f00eda0c901146a27aaa68d3d9b32d8fd`; [PO academic ACCEPT/DONE](https://github.com/ngocdg103/it3180-SE02/pull/133#issuecomment-7981675558) |
| US-023 Could | AC01–AC04; corrected Rev 5 U01–U20 | [Normative addendum](https://github.com/ngocdg103/it3180-SE02/blob/cf285a730cd5b90c102abcf0cf11e6b226bfb7a9/docs/test/qa-us023-rev5-normative-matrix-addendum.md), candidate `0a8437b780a890420890b938f79fc8772e7d8f58`; U19/U20 targeted dual-engine PASS; unit/mock, root and NOT RUN distinctions retained | Merge `5e518b674644aafb9a4066b8ab826f4a2a7fb0f6`; [PO academic ACCEPT/DONE](https://github.com/ngocdg103/it3180-SE02/pull/134#issuecomment-7981678579) |

Original Sprint 2 **12/12**, committed subset **10/10**, original project **23/23** academically accepted. Earlier partial/pending entries below remain historical snapshots. CR-024/US-024 AC01–AC05 is a separate approved scope extension, NOT DONE; see [project closure report](../verification/final-project-closure-draft.md). No production release status is implied.

## Latest closure readiness — source-linked overlay, no new DONE

[Owner remediation/full-QA narrative assessment](../verification/final-sprint-acceptance/closure-readiness.md) supersedes previous current-status checkpoints below: US004 baseline123 engineering APPROVED, QA narrative18/18/R1matrix13/13 PASS received; actual raw/probe publication, observation/count reconciliation and authorized integration/final PO remain pending. US015 corrective122/7c02 engineering APPROVED, QA narrative22/22 PASS received, D-US015-DEC12-13-REMEDIATION policy CONFIRMED OWNER; raw evidence review/authorized121+122 integration/final source/renewed PO remain pending. Historical143/143+8/8 and PO results retained, not corrective substitutes. No AC wording/DoD changed; original authentic AC12 NOT PASSED.10committed/8DONE,022/023 excluded, RG01–RG06 OPEN/navigation DISABLED. Prepared NOT RUN baseline labels are historical; reported new executions are separately attributed, not new PO runs or final acceptance.

## Current final PO acceptance snapshot — supersedes historical status below

Owner confirms committed Sprint2 set003/004/010/013/015/016/017/019/020/021 (10US). [Current acceptance ledger/dashboard](../verification/sprint2-acceptance-ledger.md):8/10 evidence-backed DONE =80% story completion;004 academic AC12-R1 now Owner-authorized, pending Lead baseline/QA/PO/DoD; original authentic AC12 stays BLOCKED/NOT PASSED for production.015 finalDONE is BLOCKED by confirmed Service session race76/6462986158: corrective Service, targeted independent QA, final engineering approval, DEC-12/13 remediation and updated PO acceptance required. US022 rolling implementation authorized/IN PROGRESS with Dev-2 VehicleDAO/test assignment ACTIVE under [formal activation112/7955244747](https://github.com/ngocdg103/it3180-SE02/pull/112#issuecomment-7955244747), excluded from the original10-story denominator and notDONE. US023 remains uncommitted/BLOCKED, excluded and notDONE. US017AC01–04/T01–12, US013AC01–04 and US021AC01/02/AC03-R1/04+ME01–13 accepted in approved synthetic TEST Sprint scope on merged940e3584/treee2379d9b. Production RG01–06 remain OPEN and navigation disabled. Historical READY/BLOCKED/NotStarted rows below do not override this dated/source-linked snapshot; Other accepted requirements remain unchanged; the bounded Owner-authorized AC12-R1 revision is recorded separately below.

## US004 AC12-R1 scope revision — current academic gate

Authority: [D-US004-AC12-R1-ACADEMIC](../verification/final-sprint-acceptance/us004-ac12-r1-academic.md), human Owner instruction recorded116/7956936783. No new acceptance claim; original18 academic slots retained with revision of slot12, not19 active ACs.

|Requirement|Evidence mapping|Current disposition|
|---|---|---|
|Original US004-S2-AC12 / S2-004-03|Original wording and decisions retained below/SRS; authentic BQT source, trusted production verifier, actual migration proof unavailable|AUTHENTIC-DATA BLOCKED / NOT PASSED; production release obligation|
|US004-S2-AC12-R1 academic|R1-T01–13 matrix links #48/#49 suites/assertions to synthetic register+manifest, exact-byte hash/metadata/prior, single baseline, atomic audit, rejection, immutability/billing/isolation controls|Owner policy CONFIRMED; Lead-reviewed baseline and final QA/PO/DoD PENDING; prepared new executions NOT RUN|
|US004-S2-AC18 and other accepted ACs|Anti-relabel/real-data eligibility boundaries unchanged; R1 grants no real-data authenticity|Retain prior acceptance; no reopening without regression evidence|
|Defense disclosure / production risk|Vietnamese mandatory disclosure and linked risk register; no actual resident PII|Required disclosure; RG01–RG06 OPEN/navigation DISABLED|

## Trạng thái Sprint 2 — 14/12/2026 (lịch sử)

Nguồn quyết định: Lead giao PO “UNLOCK NEXT USER STORIES” trong hội thoại ngày 14/12/2026; đây là cập nhật trạng thái theo Lead, không phải PO tự tạo QA evidence. Baseline đọc main `1016442c5f04fa01bac8baa03c04a29fb9fcedb2`. Các section cũ có ngày là lịch sử, không mở lại AC đã chốt.

| US | Status | Giới hạn giữ nguyên |
|---|---|---|
| US-003 | DONE theo AC | eligibility/lịch sử đã duyệt; không tạo bằng chứng BQT |
| US-019 | DONE theo AC | TEST-only backup/restore, không production; retention cụ thể vẫn PENDING, không purge; registry gate/provenance theo entry đã duyệt, không coi synthetic là BQT |
| US-010 | DONE theo AC | create/record/list, không sửa/hủy, không tạo nợ; retry chỉ cùng tiến trình |
| US-013 | DONE theo AC | own-account, local-process logout; không cam kết session revocation liên máy |
| US-004 | PARTIAL — AC12 BLOCKED | thiếu bằng chứng BQT thật; không dùng synthetic để đóng AC12 |
| US-015 | BLOCKED — Service session race | #76 REQUEST CHANGES6462986158; #69/#74 retrospective APPROVE; historical QA/PO acceptance preserved, corrective implementation and updated gates required |
| US-021 | READY nghiệp vụ, BLOCKED implementation chờ Lead review/merge + contract ACK | 4 AC CONFIRMED PO D-NEXT-021; không khai thuế/tự gửi |
| US-016 | CONFIRMED PO18/12, READY business | report một kỳ theo WBS; Lead review/merge mapping+baseline trước code; owner handoff bên dưới |
| US-017 | BLOCKED dữ liệu chia sẻ/Lead review | chưa có receiver/mandate/PII allowlist có căn cứ; không export cư dân |

Trạng thái cập nhật16/12: US020 CONFIRMED PO D-US020-P0, chờ Lead merge; US022/023 giữ PROPOSED/PENDING, không đổi trạng thái DONE. Các dòng lịch sử “Not Started” trong workbook không dùng làm trạng thái hiện hành. WBS ownership/dependency không đổi.

Baseline nguồn: `86d84517da2e1aa68bce1f01e99b9b968d014981`; ngày 08/12/2026. [SRS/AC](../srs/SPRINT2_RequirementsBaseline.md) là bản trình duyệt. Trạng thái hiện hành xem bảng 14/12/2026 ở trên. Độ ưu tiên WBS là CONFIRMED phân công, không phải approval nội dung AC. Nhận xét chưa kiểm thử ở vòng 08/12 là lịch sử; không ghi đè chỉ đạo DONE theo AC hiện tại.

| US | Ưu tiên WBS | Nguồn WBS sheet 02 | SRS / AC đề xuất | Task WBS | Quyết định | Gate |
|---|---|---|---|---|---|---|
| US-003 | Must | dòng 7, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-003-S2-AC01..07 — CONFIRMED | 2.1.1.1.1, 2.1.1.2.1, 2.1.1.2.2, 2.1.1.2.3, 2.1.1.3.1, 2.1.1.3.2, 2.1.1.4.1 | D-NEXT-STATUS; chỉ đạo Lead 14/12/2026 | DONE theo AC / giới hạn D-NEXT-STATUS |
| US-004 | Must | dòng 8, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) AC01–11/AC12-R1/AC13–18 academic slots; original AC12 historical/production retained | 2.1.2.1.1, 2.1.2.2.1, 2.1.2.2.2, 2.1.2.2.3, 2.1.2.3.1, 2.1.2.3.2, 2.1.2.4.1 | D-US004-AC12-R1-ACADEMIC; [matrix R1-T01–13](../verification/final-sprint-acceptance/us004-ac12-r1-academic.md) | PARTIAL — R1 Owner policy confirmed; Lead/QA/PO/DoD PENDING; original AC12 authentic NOT PASSED |
| US-010 | Should | dòng 14, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-010-S2-AC01..04 — CONFIRMED PO | 2.2.1.1.1, 2.2.1.2.1, 2.2.1.2.2, 2.2.1.2.3, 2.2.1.3.1, 2.2.1.3.2, 2.2.1.4.1 | D-NEXT-STATUS; chỉ đạo Lead 14/12/2026 | DONE theo AC / create-record-list, same-process retry |
| US-013 | Must | dòng 17, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-013-S2-AC01..04 — CONFIRMED PO | 2.3.1.1.1, 2.3.1.2.1, 2.3.1.2.2, 2.3.1.2.3, 2.3.1.3.1, 2.3.1.3.2, 2.3.1.4.1 | D-NEXT-STATUS; chỉ đạo Lead 14/12/2026 | DONE theo AC / own-account, local-process session |
| US-015 | Should | dòng 19, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-015-S2-AC01..04 — CONFIRMED PO | 2.4.1.1.1, 2.4.1.2.1, 2.4.1.2.2, 2.4.1.2.3, 2.4.1.3.1, 2.4.1.3.2, 2.4.1.4.1 | PO #77; merged #69/#74/#76; [reconciliation](../verification/final-sprint-acceptance/us015-closure-reconciliation.md) | Historical QA/PO PASS retained; current Service race BLOCKED: corrective Service, targeted QA, final engineering approval, DEC-12/13 remediation, updated PO acceptance; no age/as-of/export |
| US-016 | Must | dòng 20, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-016-S2-AC01..04 — CONFIRMED PO18/12 | 2.4.2.1.1, 2.4.2.2.1, 2.4.2.2.2, 2.4.2.2.3, 2.4.2.3.1, 2.4.2.3.2, 2.4.2.4.1 | D-US016-NOW | READY business; Lead review/merge baseline + ACK mapping/contract trước code |
| US-017 | Should | dòng 21, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-017-S2-AC01..04 — PROPOSED | 2.4.3.1.1, 2.4.3.2.1, 2.4.3.2.2, 2.4.3.2.3, 2.4.3.3.1, 2.4.3.3.2, 2.4.3.4.1 | D-US-017; D-SOURCE/D-CONTRACT | BLOCKED — chờ PO/Lead duyệt + merge |
| US-019 | Must | dòng 23, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-019-S2-AC01..11 — CONFIRMED | 2.3.2.1.1, 2.3.2.2.1, 2.3.2.2.2, 2.3.2.2.3, 2.3.2.2.4, 2.3.2.3.1, 2.3.2.3.2, 2.3.2.4.1 | D-NEXT-STATUS; chỉ đạo Lead 14/12/2026 | DONE theo AC / retention cụ thể PENDING; TEST-only restore |
| US-020 | Should | dòng 24, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-020-S2-AC01..04 — CONFIRMED PO16/12/2026 | 2.4.4.1.1, 2.4.4.2.1, 2.4.4.2.2, 2.4.4.2.3, 2.4.4.3.1, 2.4.4.3.2, 2.4.4.4.1 | D-US020-P0 | READY business; chờ Lead baseline review/merge + contract ACK; không chờ US022 |
| US-021 | Should | dòng 25, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-021-S2-AC01..04 — CONFIRMED PO 14/12/2026 | 2.4.5.1.1, 2.4.5.2.1, 2.4.5.2.2, 2.4.5.2.3, 2.4.5.3.1, 2.4.5.3.2, 2.4.5.4.1 | D-NEXT-021 | READY nghiệp vụ / chờ Lead review, merge và contract ACK |
| US-022 | Could | dòng 26, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-022-S2-AC01..04 — PROPOSED | 2.2.2.1.1, 2.2.2.2.1, 2.2.2.2.2, 2.2.2.2.3, 2.2.2.3.1, 2.2.2.3.2, 2.2.2.4.1 | D-US-022; D-SOURCE/D-CONTRACT | BLOCKED — chờ PO/Lead duyệt + merge |
| US-023 | Could | dòng 27, B–K | [SRS](../srs/SPRINT2_RequirementsBaseline.md) US-023-S2-AC01..04 — PROPOSED | 2.2.3.1.1, 2.2.3.2.1, 2.2.3.2.2, 2.2.3.2.3, 2.2.3.3.1, 2.2.3.3.2, 2.2.3.3.3, 2.2.3.4.1 | D-US-023; D-SOURCE/D-CONTRACT | BLOCKED — chờ PO/Lead duyệt + merge |

## Gate và nghiệm thu

- QA chuyển từng AC đã duyệt thành test có input/expected/actual và đối chiếu đúng SHA; success, invalid, role deny, boundary/concurrency/rollback khi phù hợp. Không dùng số test Sprint 1 làm bằng chứng Sprint 2.
- Trước triển khai: D-US liên quan được đóng, nguồn/field/role/BR/AC rõ, Lead approval được ghi và tài liệu đã ở main. Trước nghiệm thu: QA evidence + required checks + dry merge + PO signoff.
- Có thể làm ngay: PO hoàn thiện câu hỏi và thu nguồn; QA thiết kế test dự thảo; Dev-2 rà contract/DAO hiện có và đề xuất migration không quyết định BR. Dev-1/3 rà tài liệu và phản hồi contract; chưa bắt đầu nghiệp vụ. Không coi mock/prototype là nghiệp vụ được duyệt.
- Gate US-003/004/019: PO đã phê duyệt ba gói; sẵn sàng Lead review. Dev-1/3 chưa bắt đầu nghiệp vụ trước approval cập nhật + merge. US-016 tiếp tục PENDING xung đột nguồn.

Danh sách task/owner/dependency đầy đủ ở [WBS Ownership](sprint2-wbs-ownership.md); trạng thái và nguồn ở [Decision Log](sprint2-decision-log.md).

## RTM bổ sung — PO duyệt 08/12/2026

PR #35 đã merge trên main `f1a9ec2fbb7e6c9581695f17b5914c65f7ad6219`. Bảng gate phía trên ghi nhận vòng review trước; không dùng nó để mở lại AC cũ. US-003 không đổi. Phần bổ sung dưới đây **READY nghiệp vụ / BLOCKED implementation chờ Lead phê duyệt PR bổ sung + merge**.

| Quyết định | AC bổ sung | Ảnh hưởng / dependency | Gate |
|---|---|---|---|
| S2-004-01 | US-004-S2-AC10 | US-002/003/004/007/018/019; migration/lịch sử/phân quyền | READY PO; BLOCKED chờ Lead/merge |
| S2-004-02 | US-004-S2-AC11 | US-002/003/004/007/018/019; migration/lịch sử/phân quyền | READY PO; BLOCKED chờ Lead/merge |
| S2-004-03 | US-004-S2-AC12 | US-002/003/004/007/018/019; migration/lịch sử/phân quyền | READY PO; BLOCKED chờ Lead/merge |
| S2-004-04 | US-004-S2-AC13 | US-002/003/004/007/018/019; migration/lịch sử/phân quyền | READY PO; BLOCKED chờ Lead/merge |
| S2-019-05 | US-019-S2-AC08 | US-011/018/019; export/audit/backup | READY PO; BLOCKED chờ Lead/merge |
| S2-019-06 | US-019-S2-AC09 | US-011/018/019; export/audit/backup | READY PO; BLOCKED chờ Lead/merge |
| S2-019-07 | US-019-S2-AC10 | US-011/018/019; export/audit/backup | READY PO; BLOCKED chờ Lead/merge |
| S2-019-08 | US-019-S2-AC11 | US-011/018/019; export/audit/backup | READY PO; BLOCKED chờ Lead/merge |

Không thay WBS ownership hoặc tạo task UI/CLI mới. US-016 vẫn PENDING xung đột nguồn; retention số ngày cụ thể vẫn PENDING, purge tùy ý bị cấm. Tổng AC sau bổ sung: US-003 6, US-004 13, US-019 11; AC cũ không bị xóa hoặc nới.

## RTM chủ hộ — bổ sung PO duyệt 08/12/2026

Baseline main `ef524f611603f23f2f879d6680f32651134bdad8`; PR #48 head `cf883b1976a73660bd6f9071d959ca39b0064e31` là nguồn hiện trạng, không phải bằng chứng đã đạt quy tắc mới. Hai quyết định được PO phê duyệt trực tiếp trong hội thoại; cần Lead review/merge PR tài liệu riêng trước implementation.

| Quyết định | AC bổ sung | AC cũ liên quan (không xóa/nới) | Gate |
|---|---|---|---|
| S2-HEAD-01 | US-003 AC07, US-004 AC14/18 | US-003 AC05/06; US-004 AC02/12 | READY nghiệp vụ PO; BLOCKED implementation phần bổ sung chờ Lead/merge |
| S2-HEAD-02 | US-004 AC15/16/17 | US-003 AC04/05; US-004 AC04/05/08/10 | READY nghiệp vụ PO; BLOCKED implementation phần bổ sung chờ Lead/merge |

Tổng AC sau bổ sung: US-003 7; US-004 18; US-019 11 (36 AC trong ba US). Đây là số yêu cầu, không phải số test PASS. AC12 dữ liệu thật chưa có bằng chứng BQT; kết quả SYNTHETIC_TEST_ONLY không thay thế nghiệm thu thật. Không tạo bằng chứng BQT trong nhiệm vụ này. WBS ownership giữ nguyên; US-016 và retention cụ thể vẫn PENDING. Các bảng gate phía trên là lịch sử các vòng duyệt trước; gate ở đây chỉ áp dụng phần bổ sung mới.

## US-013 parallel lane — 09/12/2026

| US / AC | Quyết định | Gate | Evidence |
|---|---|---|---|
| US-013 AC01..04 | CONFIRMED PO, D-US-013-MUST, phê duyệt hội thoại “Duyệt gói Must US-013” | READY nghiệp vụ; BLOCKED implementation chờ Lead review/merge baseline | Test plan đã chuẩn bị; acceptance NOT RUN — chưa có PR code bàn giao |

Giữ ưu tiên Must. Dev-2 2.3.1.2.1–2, Dev-3 2.3.1.2.3; PO independent acceptance theo chỉ thị Lead mới, không sửa WBS hoặc trùng lane QA cũ. Thu hồi session đa máy/tiến trình PENDING Lead; local-process invalidation thuộc gói đã duyệt. US-015/010 vẫn PROPOSED cho đến quyết định riêng. Các gate/số tổng cũ ở trên là lịch sử trước bổ sung US-013.

## Readiness P1 — US-010 / US-015, 09/12/2026

| US | AC | Nguồn phê duyệt | Gate |
|---|---|---|---|
| US-010 | AC01..04 CONFIRMED PO | “Duyệt phạm vi US-010”, PO Đỗ Gia Ngọc 09/12/2026 | Ưu tiên mở kế tiếp; BLOCKED code trước Lead review/merge baseline |
| US-015 | AC01..04 CONFIRMED PO | “Duyệt phạm vi US-015”, PO Đỗ Gia Ngọc 09/12/2026 | BLOCKED code trước dependency US-003/004 + Lead review/merge baseline |

Chưa có acceptance PASS. Ưu tiên WBS cả hai Should; không nâng Must hoặc đổi owner. Bảng/dòng draft cũ là lịch sử, decisions mới ở section này và SRS có ưu tiên cho hai US.

## Final execution compatibility — #40 / #41

[Mapping](us010-us015-contract-compatibility.md) tại head #40 5233bfc / #41 736b8a0: US-010 AC01..04 CONFIRMED PO cho scope create/record/list, không sửa/hủy; US-015 AC01..04 CONFIRMED PO cho current snapshot, không age/as-of/export. Cột UI/DTO, transaction/schema agreement cần Lead/Dev chốt contract; nếu thêm age group hoặc business scope ngoài gói đã duyệt phải có quyết định riêng. Giữ BLOCKED implementation tới Lead merge baseline và đủ dependency WBS. Không có independent code acceptance PASS được tạo trong vòng tài liệu này.


## US021 managed export revision request — 15/12/2026

| Item | Business status | Implementation / acceptance gate |
|---|---|---|
| US021 AC03 existing #73 | CONFIRMED, unchanged | #79 FAIL on3771ffc remains; no retrospective PASS |
| D-ME-01 delivery / D-ME-02 artifact versus download audit | PROPOSED PO, Lead ACK PENDING | Local-path→managed gateway is real behavior change |
| D-ME-03 original-session/owner-only access | PROPOSED PO, Lead ACK PENDING | No download after relogin/restart, metadata-only resolve proposed |
| D-ME-04 capacity/24h TTL/cleanup/delete | PROPOSED PO, Lead ACK PENDING | Artifact TTL only, AuditLog retention still PENDING; no audit purge |
| D-ME-05 UNKNOWN/idempotency/resolve | PROPOSED PO, Lead ACK PENDING | No false SUCCESS/FAILED, no auto-new request |
| US021 AC03-R1 + related delivery BR | PROPOSED, NOT CONFIRMED | Need Lead explicit ACK/reference + baseline merge + real implementation/QA/PO retest |

[Full wording, thresholds and testable rules](us021-managed-export-po-proposal.md). #78 prototype35215fd is TEST-only evaluation, not production approval. US021 stays not DONE; no ownership change; US016/017 and US004 BQT limits unchanged.


## US021 AC03-R1 finalization — current status 15/12/2026

Nguồn ACK: Lead chỉ thị “FINALIZE US-021 AC03-R1 BASELINE”, reviewed head84604891fc6d376a06b575d5eb932452a099b813, trong hội thoại. D-ME-01/02/03/05 ACK; D-ME-04 CONDITIONAL ACK; R1 ACK IN PRINCIPLE, NOT CONFIRMED. Các section PROPOSED trước là lịch sử đề xuất, không phủ nhận ACK mới.

| Mapping | Wording / cases | Evidence/gate |
|---|---|---|
| AC03-R1 creation/rollback/UNKNOWN | ME-T01..04 | NOT RUN; artifact/state/SUCCESS transaction, no false delivery success |
| AC03-R1 role/revocation/isolation | ME-T05/06/12 | NOT RUN; TF01/06 PENDING, same-process class không đủ isolation |
| AC03-R1 capacity/TTL/quota/delete | ME-T07..10 | NOT RUN; TF02..05 PENDING, D-ME04 có điều kiện |
| AC03-R1 delivery và AC04 UI | ME-T11/13 | NOT RUN; TF06 PENDING, created khác downloaded/saved |
| AC01/02 regression | ME-T13 + ME-T07 | Data/filter/stale scope giữ, regression revision chưa PASS |

[Normative proposal/AC/cases/gates](us021-managed-export-po-proposal.md). Baseline READY FOR REVIEW, implementation/CONFIRM BLOCKED tới evidence TF01..06 + Lead final gate + baseline merge. Không tự thay current AC03 hoặc #79 FAIL; US021 chưa DONE.

## US020 P0 / US022 candidate — current16/12/2026

US020 AC01..04 CONFIRMED PO theo chỉ thị P0 hiện tại, thay trạng thái PROPOSED US020 ở các đoạn lịch sử. [Handoff/cases](us020-us022-baseline-handoff.md): AC01 R20-T01..05; AC02 T06..09; AC03 T10..11; AC04 T12..13. NOT RUN implementation acceptance. DAO/UI Dev3 .2.1/.2.2, Service Dev1 .2.3 theo WBS2.4.4; chuẩn bị code sau Lead merge baseline/contract ACK. Read-only, không receipt/debt/export/refund mới; no-match khác incomplete-data.

US022 AC01..04 vẫn PROPOSED, Could implementation BLOCKED C022-01/02/03 commit/capacity/price+Billing compatibility. Không đổi ownership hay US016 mapping; không làm chậm US020. Không US mới DONE, không mở lại AC đã nghiệm thu hoặc dùng synthetic làm BQT.


## US021 current final architecture / AC03-R1 baseline ? 16/12/2026

D-US021-ARCH-APPROVED supersedes historical proposal/in-principle status above: architecture APPROVED, five D-ME policies and AC03-R1 CONFIRMED effective on #81 merge. Reviewed #81 edc92e4 / #83 9cd6e3d / #82 1bea0a8. Bounded backend/auth/worker/provisioning/adapter implementation approved under existing Dev-2 ownership; no WBS workbook change. AC01/02/04 wording unchanged; old AC03 local-path contract is superseded, #79 FAIL preserved.

ME-T01..13 are unchanged and production NOT RUN. TF01..06 are release gates, not a circular requirement to implement before implementation permission: real protected backend/grants/auth/revocation, bounded streaming/resource evidence, production MySQL8.0.46/8.4.0, exact quotas/concurrency and UNKNOWN recovery,24h TTL/15min cleanup without audit/ledger purge, real gateway/UI and independent QA/PO acceptance. Compatibility uses #83 Java matrix; historical QA logs/Python gateway port are not prerequisites.

[Current normative policy, approved architecture, two #83 clarifications and implementation handoff](us021-managed-export-po-proposal.md). Restart invalidates old download capability; reserve exact encoded bytes after bounded counting over the same source snapshot. Dev-2 may implement immediately after baseline merge; production navigation/release and US021 DONE remain blocked pending independent acceptance. No auto-merge of #75/#78/#82/#83 or other implementation PR.


## Next immediate implementation —18/12/2026

US016 AC01..04 CONFIRMED PO, code NOT RUN, not DONE. [Existing handoff updated with12 F16 scenarios and exact WBS](sprint2-next-us-handoff.md): AC01 T01..04; AC02 T05..08; AC03 T09..10; AC04 T11..12. Maina75c78c có US007/008/009/RBAC/session; no US023 or managed-export dependency. DAO Dev2 .2.1, UI Dev3 .2.2, Service Dev1 .2.3 sau baseline merge/owner contract ACK. Lead review mapping README vehicle→US022 theo WBS trong PR này; không giả approval trước merge.

US023 AC01..04 PROPOSED, Could commitment/business rules PENDING, không mở code. Các ghi chú US016 PENDING PO cũ là lịch sử; cập nhật này chốt business trong thẩm quyền nhiệm vụ, giữ Lead merge gate và WBS. Không tạo lại backlog/workbook hoặc sửa AC đã CONFIRMED khác.


## US-017 draft decision matrix — review only

[Concrete decision matrix, proposed AC/scenarios and unchanged WBS dependencies](us017-requirements-draft.md). Receiver/mandate/PII allowlist and delivery/retention remain unapproved; all new wording PROPOSED. BLOCKED / NOT READY FOR CODING. Human stakeholder responses and Lead baseline review/merge required; no authority fabricated. Independent of US-016 and unrelated release gates.


## US-017 operator update — synthetic demo scope authorized

Human instruction authorizes continuation in isolated synthetic demo scope only. [Current scoped decision](us017-requirements-draft.md) selects fictional receiver/purpose and synthetic five-column demo for Lead review; no actual receiver/mandate/PII authority claimed. Delivery/publication/retention/resource contract and Lead baseline review/merge remain open. BLOCKED / NOT READY FOR CODING; no real-data sharing, code or owner change.


## D-US017-FINAL — operator-approved synthetic demo baseline

PO Đỗ Gia Ngọc records the human instruction FINALIZE US-017 REQUIREMENTS BASELINE PR #106: simulated ward police / residence management department, BM-US017-DEMO-001, residence verification/reporting; ADMIN, explicit households/statuses, preview, exact5fields. [Full matrix/AC/12cases/contracts](us017-requirements-draft.md). CONFIRMED PO synthetic scope only, no actual legal authority/disclosure. Internal HTML selected from SRS-supported formats; no CSV or new gateway. Lead ACK required for controlled internal render/temp lifecycle, audit/source/session fencing and1000rows/4MiB safety limits before baseline merge/coding. No added PII DB copy, metadata audit under existing retention/no purge. Business READY for Lead review; coding BLOCKED pending engineering ACK+merge. WBS2.4.3 unchanged; US013/021 gates independent. Earlier pending receiver/format paragraphs are historical and superseded only for this bounded synthetic scope.


## US022/023 parallel preparation — PROPOSED / Could uncommitted

[Readiness/dependency matrix and US022 candidate with12 scenarios](us022-us023-readiness-candidate.md), based on maind65a06f. Recommend US022 preparation first; neither Could has a commit or coding approval. Existing SRS16/12 candidate reused; actual pricing/scope/cutoff and per-vehicle BillingTx/model/legacy-charge compatibility require approval. US023 provider/collection/import policies open, final E2E retains US017/US022 task predecessors. Shared Dev-1/Dev-3 capacity must not interrupt US017. Lead feasibility review requested, no task/AC/ownership promotion; US016/#98 unchanged.


### Operator response — supersedes uncommitted-scope recommendation only

Human requests BOTH US022/US023 commitments after Lead confirms capacity/dependencies/contracts; no commitment/coding gate closed yet. US022 MOTO/CAR, effective canonical uniqueness, first-day full-month/no-prorate/no retrospective invoice edits CONFIRMED PO; synthetic TEST/DEMO configurable prices MOTO100000 and CAR1000000 approved, no actual tariff/hardcoding. [Current candidate and12scenarios](us022-us023-readiness-candidate.md) updated incl1200000 subtotal for2MOTO+1CAR. US023 policies remain pending. Lead review required before coding; WBS unchanged.


## US022 R1/R2 approved; R3/C1 re-review; US017 UI ownership amendment

[Resolution matrix/BR22/C22/M22/20scenarios](us022-review-resolution.md), source [Lead REQUEST CHANGES](https://github.com/ngocdg103/it3180-SE02/pull/108#issuecomment-7911164865) plus explicit human R1/R2 approvals in this session. R1 globally nonoverlapping/reusable canonical plate intervals, atomic transfer and issued-cutoff freeze CONFIRMED PO. R2 TEST/DEMO GUI_XE_MOTO100000/GUI_XE_CAR1000000 effective2027-01-01, activation2027-01, exact PHI_GUI_XE replacement with INCOMPLETE_DATA whole rollback on conflict CONFIRMED PO. SRS four business AC updated, additive shared contract/migration proposed for Lead ACK; capacity/commitment NOT confirmed. US017 UI2.4.3.2.2 now Dev-3, prior Dev-1 retained as history; Service/API stays Dev-1. Workbook01F152/G152 +03G21 updated, only3values; all other values/formulas preserved. US022 DAO workbookF107/G107 stays Dev-1 until explicit capacity activation to preferred Dev-2. No simultaneous Dev-2 US022 DAO/US023 Service. READY FOR LEAD RE-REVIEW; coding BLOCKED, no deadline/hours fabricated; US016/#98 untouched.


## US022 focused R3 refinement — all-publication fence

[Focused C22-03/V16 resolution](us022-review-resolution.md) now covers preactivation/enabled/feature-disabled invoice publications whenever registry mutations are available. Fence before source snapshot, fresh issued-cutoff locking read, both race orders; unsafe unfenced coexistence blocks registry mutation capability until all publication paths are upgraded/excluded. Legacy BillingTx/BillingCalculator arithmetic and R1/R2 remain unchanged. R3 awaiting focused Lead ACK; coding/commitment/DAO reassignment remain blocked. Workbook presentation normalization disclosure corrected: ALL sheets00/01/02/03/04 affected, not only00/03/04; prior readback guarantees3changed values and unchanged other values/formulas, not presentation identity. No workbook re-export or source code change in this refinement.


## D-US023-MANUAL — human-approved selected business scope; Lead review pending

[Draft baseline/12 scenarios/coding vs E2E dependencies](us023-requirements-draft.md). Human approves synthetic manual one-invoice entry (no batch), ACCOUNTANT obligation+separate full receipt confirmation, ADMIN read, provider+bill unique/idempotent and changed payload conflict; no partial/overpayment/refund/cancel/bank/settlement, no US016 contamination/new payment platform. Four selected business AC CONFIRMED PO; exact normalization/bounds/schema/API/capacity/commit/Lead ACK+merge still pending. WBS owners unchanged; US017 UI effective change and conditional US022 DAO traced to #108 Lead approval. US023 E2E2.2.3.3.3 retains all original predecessors incl US017/022; local independent coding only after its own gate opens. READY FOR REVIEW, BLOCKED FOR CODING; no additional Could commit or DONE.


## US023 confirmed synthetic input refinements / engineering ACK pending

Human explicitly approved catalog PWR_DEMO/WATER_DEMO/NET_DEMO, surrounding-whitespace trim/preserve case+zeros/no aliases, entry-time apartment snapshot and max17integer whole-VND exactBigDecimal/DECIMAL(19,2). [C01..09 contract and20cases](us023-requirements-draft.md) now specify Service-owned atomic transaction, durable UUID namespace/payload comparison, business key/lock order, one confirmation, permissions/redacted audit, additive migration/restricted rollback and US016 isolation. No engineering ACK, capacity or Sprint commitment assumed; coding BLOCKED. Existing obligation vs full-receipt semantics and exclusions unchanged.
# PO final closure update — 2026-12-23 (+07:00)

[US-015 formal ACCEPT](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7962769914): AC01–AC04 DONE in committed Sprint scope after merged corrective #122 and evidence #126. Fresh QA24/24 and historical results remain distinct; one-time Owner DEC12/13 remediation records original review deviation without backdating. [US-004 formal academic ACCEPT](https://github.com/ngocdg103/it3180-SE02/pull/123#issuecomment-7962780162): AC12-R1 synthetic-only DONE for committed Sprint; R1-T01–13/fresh18/18 PASS. Original authentic BQT AC12 remains BLOCKED/NOT PASSED and OBS-HARNESS-US004-01 OPEN. This current decision supersedes older PARTIAL/BLOCKED rows below, which remain historical. Official committed10/10 DONE; full original12-story backlog10/12 DONE, with Could US-022/023 active and NOT DONE. [Final ledger](../verification/sprint2-acceptance-ledger.md). RG01–RG06 OPEN; navigation DISABLED.

Workbook `01 TASK THUC THI` Q96:Q98/Q140:Q142 Done, R98/U98 and R142/U142 contain exact acceptance links/dates; `02 THEO USER STORY` M8/M19 formula results Done. Q106:Q109 and Q113 now reflect approved/active Could work without marking M26/M27 Done. The [Sprint 1 tag WBS](https://github.com/ngocdg103/it3180-SE02/blob/416c3aea3f39a909c3b2e999369b95372e83f477/SE_02_Implementation_WBS.xlsx) confirms five Must, five Should and two Could in Sprint 2; [Sprint 1 report](https://github.com/ngocdg103/it3180-SE02/blob/416c3aea3f39a909c3b2e999369b95372e83f477/docs/SPRINT1_REPORT.md) confirms 11/11, yielding full two-Sprint story count21/23. Owner-authorized US-023 coding against #124 Rev5/#115 does not authorize merge or DONE.
