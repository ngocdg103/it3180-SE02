# Sprint 2 — SRS/AC baseline trình duyệt

## Trạng thái Sprint 2 — 14/12/2026 (hiện hành)

Nguồn quyết định: Lead giao PO “UNLOCK NEXT USER STORIES” trong hội thoại ngày 14/12/2026; đây là cập nhật trạng thái theo Lead, không phải PO tự tạo QA evidence. Baseline đọc main `1016442c5f04fa01bac8baa03c04a29fb9fcedb2`. Các section cũ có ngày là lịch sử, không mở lại AC đã chốt.

| US | Status | Giới hạn giữ nguyên |
|---|---|---|
| US-003 | DONE theo AC | eligibility/lịch sử đã duyệt; không tạo bằng chứng BQT |
| US-019 | DONE theo AC | TEST-only backup/restore, không production; retention cụ thể vẫn PENDING, không purge; registry gate/provenance theo entry đã duyệt, không coi synthetic là BQT |
| US-010 | DONE theo AC | create/record/list, không sửa/hủy, không tạo nợ; retry chỉ cùng tiến trình |
| US-013 | DONE theo AC | own-account, local-process logout; không cam kết session revocation liên máy |
| US-004 | PARTIAL — academic final closure PENDING | Baseline123 approved; full Owner-forwarded QA18/18/matrix13/13 PASS; chờ raw evidence/observation reconciliation, authorized integration và PO; AC12 gốc vẫn NOT PASSED |
| US-015 | BLOCKED final closure — corrective candidate available | 122/7c02 engineering APPROVE, Owner-forwarded QA22/22 PASS; remediation policy Owner-approved; chờ raw evidence, authorized integration/final source và PO; lịch sử giữ nguyên |
| US-021 | READY nghiệp vụ, BLOCKED implementation chờ Lead review/merge + contract ACK | 4 AC CONFIRMED PO D-NEXT-021; không khai thuế/tự gửi |
| US-016 | PENDING Lead mapping + quyết định công thức | chưa giải quyết US-016 báo cáo WBS vs phương tiện README; không mở code |
| US-017 | BLOCKED dữ liệu chia sẻ/Lead review | chưa có receiver/mandate/PII allowlist có căn cứ; không export cư dân |

US-020/022/023 giữ PROPOSED/PENDING, không đổi trạng thái DONE. Các dòng lịch sử “Not Started” trong workbook không dùng làm trạng thái hiện hành. WBS ownership/dependency không đổi.

Ngày: 08/12/2026. Baseline đọc: `86d84517da2e1aa68bce1f01e99b9b968d014981`. Trạng thái: **REVIEW REQUIRED**, US-003/004/019 đã được PO phê duyệt nghiệp vụ; còn chờ Lead duyệt cập nhật và merge trước implementation.

CONFIRMED = yêu cầu chính thức/SRS hoặc quyết định đã chốt có nguồn; PROPOSED = phương án trình PO/Lead, chưa duyệt; PENDING = thiếu nguồn/quyết định. WBS chỉ xác nhận phạm vi kế hoạch, ưu tiên và ownership; không biến mô tả task thành SRS đã được phê duyệt. US-003/004/019 và US-013 Must là CONFIRMED theo phê duyệt PO; các US còn lại vẫn PROPOSED/PENDING.

Nguồn: [inventory](../design/sprint2-requirements-inventory.md), [Decision Log](../design/sprint2-decision-log.md), [RTM](../design/sprint2-requirements-traceability.md), [WBS ownership](../design/sprint2-wbs-ownership.md).

CONFIRMED kế thừa: EP01 US-002 §2.1/BR-04/05 mô tả validation tạo cư dân, chủ hộ, hệ số phí vệ sinh; EP06 US-018 mô tả quyền sửa hồ sơ của ADMIN, ACCOUNTANT chỉ đọc; EP03 bảo lưu snapshot hóa đơn, lịch sử đơn giá và tách phí tự nguyện. Không mở rộng các quy tắc tạo thành cập nhật/biến động khi chưa duyệt. DEC-01/02/03/05/06/07/08/11/12/13/14 tại WBS `04 QUYET DINH CHUNG` là nguồn quyết định đã chốt. Ràng buộc triển khai chính thức mới: Dev-1/Dev-3 chỉ bắt đầu nghiệp vụ khi SRS/AC liên quan được duyệt và merge main.

## US-003 — Cập nhật nhân khẩu

**CONFIRMED — PO Đỗ Gia Ngọc, 08/12/2026; nguồn: trả lời “Duyệt cả 3 gói” trong hội thoại review PR #35.** Ưu tiên Must. Ownership giữ nguyên WBS. READY về nghiệp vụ; BLOCKED triển khai cho tới Lead phê duyệt cập nhật và merge main.

Actor: ADMIN cập nhật, ACCOUNTANT chỉ xem, RESIDENT không sửa. Preconditions: session hợp lệ, cư dân tồn tại, đọc phiên bản trước sửa. Input: ID/phiên bản và field sửa; output: hồ sơ đã lưu hoặc lỗi field/quyền/stale. Main flow: đọc → nhập → validate → xác nhận chủ hộ nếu có → transaction nghiệp vụ + audit → đọc lại. Không tồn tại/sai dữ liệu/mất quyền/stale/lỗi audit đều không được ghi dở dang.

BR đã chốt:
- Sửa họ tên, ngày sinh, giới tính, CCCD theo validation Sprint 1 EP01 §2.1 (tên 2–50 chữ/khoảng trắng, ngày sinh trước hôm nay, NAM/NU, CCCD 9/12 số duy nhất và bắt buộc tuổi >=14).
- ID/hộ/ngày chuyển đến/trạng thái không sửa ở form này; biến động thuộc US-004.
- Đổi chủ hộ phải chọn người thay cùng hộ và xác nhận, cập nhật hai người nguyên tử; hộ còn người giữ đúng một chủ hộ.
- Kiểm phiên bản, từ chối stale, không last-write-wins.
- Before/after các field được phép ghi theo US-019 cùng transaction; audit lỗi rollback. Không ghi đầy đủ tên/ngày sinh hay CCCD chưa che vào audit.
- Snapshot hóa đơn đã lập bất biến.

Dependencies: US-002/018/019; US-004 cho biến động. Nghiệm thu: QA AC dưới đây trên SHA cụ thể, negative/rollback/concurrency và PO signoff; không coi build là PASS.

### AC cuối cùng [CONFIRMED]

- **US-003-S2-AC01 [CONFIRMED]:** Given ADMIN và hồ sơ tồn tại, When sửa các field cho phép với dữ liệu hợp lệ, Then DB và chi tiết hiển thị giá trị mới; ID/hộ/ngày chuyển đến/trạng thái/hóa đơn cũ không đổi.
- **US-003-S2-AC02 [CONFIRMED]:** Given cư dân >=14 tuổi, When thiếu CCCD hoặc CCCD trùng người khác, Then báo lỗi và giữ nguyên toàn bộ hồ sơ/chủ hộ; tương tự khi sai tên/ngày sinh/giới tính.
- **US-003-S2-AC03 [CONFIRMED]:** Given ACCOUNTANT/RESIDENT/không session, When gọi cập nhật trực tiếp qua Service, Then bị từ chối trước ghi DB; ACCOUNTANT vẫn được xem theo quyền Sprint 1.
- **US-003-S2-AC04 [CONFIRMED]:** Given hai request cùng phiên bản, When request thứ hai lưu sau request đầu, Then báo stale và không ghi đè thay đổi đã commit.
- **US-003-S2-AC05 [CONFIRMED]:** Given hộ có chủ hộ, When chưa chọn người thay cùng hộ hoặc thiếu xác nhận, Then không đổi quan hệ; When xác nhận hợp lệ và phiên bản còn đúng, Then hai người đổi quan hệ nguyên tử và chỉ một chủ hộ.
- **US-003-S2-AC06 [CONFIRMED]:** Given cập nhật hợp lệ, When audit thất bại, Then rollback cả cập nhật và đổi chủ hộ; When thành công, Then có before/after đúng policy che dữ liệu US-019.


### Chủ hộ — bổ sung PO duyệt 08/12/2026, chờ Lead review/merge PR riêng

AC đã CONFIRMED phía trên giữ nguyên câu chữ; điều kiện bổ sung tại [Decision Log](../design/sprint2-decision-log.md) S2-HEAD-01/02 là quy tắc dùng chung US-003/004. Chưa cho phép implementation phần thay đổi trước Lead review + merge.

- **US-003-S2-AC07 [CONFIRMED PO; chờ Lead/merge] (S2-HEAD-01):** Given ADMIN chọn chủ hộ thay thế, When đánh giá ứng viên, Then chỉ chấp nhận người cùng hộ sau thao tác có THUONG_TRU/TAM_TRU được lịch sử hợp lệ chứng minh tại lúc thay và trạng thái cuối. TAM_VANG/thiếu xác minh/đã kết thúc cư trú bị từ chối; không đổi trạng thái để hợp thức hóa, không thay đổi hồ sơ hay chủ hộ khi lỗi.

## US-004 — Biến động cư trú

**CONFIRMED — PO Đỗ Gia Ngọc, 08/12/2026; nguồn: “Duyệt cả 3 gói” trong hội thoại review PR #35.** Must; giữ ownership WBS. READY nghiệp vụ, BLOCKED triển khai chờ Lead duyệt cập nhật + merge.

Actor ghi nhận: ADMIN. Input: cư dân, loại sự kiện, hộ nguồn/đích khi áp dụng, ngày hiệu lực, dữ liệu cần cho sự kiện. Output: lịch sử/trạng thái/count sau transaction hoặc lỗi, không ghi dở dang. Preconditions: session hợp lệ, dữ liệu nguồn tồn tại. Flow: chọn sự kiện → kiểm trạng thái/ngày → chọn người thay chủ hộ nếu cần → xác nhận → transaction lịch sử/trạng thái/hộ/audit → refresh.

BR đã chốt:
- Sự kiện: chuyển đến, chuyển đi, sinh, mất, tạm trú, tạm vắng, trở lại, chuyển hộ nội bộ.
- Trạng thái: THUONG_TRU, TAM_TRU, TAM_VANG, DA_CHUYEN_DI, DA_MAT. Đang ở (THUONG_TRU/TAM_TRU) → tạm vắng/chuyển đi/mất; TAM_VANG → trở lại trạng thái cư trú trước đó/chuyển đi/mất; DA_CHUYEN_DI chỉ trở lại bằng chuyển đến mới; DA_MAT không chuyển tiếp. Chuyển hộ không nhân đôi cư dân.
- Ngày hiệu lực không trước sự kiện cuối, không sau hôm nay. Lịch sử không xóa; sửa sai bằng sự kiện đính chính.
- Nhân khẩu kỳ tháng M = người THUONG_TRU/TAM_TRU tại **00:00 ngày đầu tháng M, Asia/Bangkok**, suy từ lịch sử hiệu lực. Biến động sau mốc này ảnh hưởng kỳ sau. Không lấy số người tại thời điểm bấm lập kỳ thay mốc đầu tháng.
- Chủ hộ chuyển đi phải có người thay nếu hộ còn người; hộ không còn người được phép không có chủ hộ.
- Chuyển hộ cập nhật hai hộ nguyên tử. Lịch sử/trạng thái/chủ hộ/audit cùng transaction, lỗi rollback tất cả. Hóa đơn đã lập không thay đổi kể cả khi nhập biến động có ngày hiệu lực quá khứ.

Dependencies: US-001/002/003/007/015/018/019. QA kiểm transition, thời gian biên kỳ, transfer, rollback, snapshot và quyền trên SHA cụ thể trước nghiệm thu.

### AC cuối cùng [CONFIRMED]

- **US-004-S2-AC01 [CONFIRMED]:** Given cư dân đang ở và ADMIN, When chuyển đi ngày hợp lệ, Then có sự kiện và trạng thái mới nguyên tử; số nhân khẩu được xác định theo cutoff đầu tháng, không sửa hóa đơn cũ.
- **US-004-S2-AC02 [CONFIRMED]:** Given chủ hộ chuyển đi/chuyển hộ, When hộ nguồn còn người mà chưa chọn người thay, Then từ chối và lịch sử/count/chủ hộ không đổi; nếu hộ không còn người thì cho phép không có chủ hộ.
- **US-004-S2-AC03 [CONFIRMED]:** Given sự kiện cuối ngày D, When ngày mới trước D hoặc sau hôm nay, Then từ chối không ghi lịch sử; ngày hợp lệ vẫn phải qua kiểm tra transition.
- **US-004-S2-AC04 [CONFIRMED]:** Given hai hộ hợp lệ và chuyển hộ nội bộ, When lưu thành công, Then không nhân đôi cư dân, thay đổi hai hộ nguyên tử và giữ nguyên snapshot hóa đơn.
- **US-004-S2-AC05 [CONFIRMED]:** Given lỗi ghi lịch sử/trạng thái/hộ/audit, When transaction thất bại, Then tất cả hồ sơ, lịch sử, chủ hộ và count khớp trạng thái trước thao tác.
- **US-004-S2-AC06 [CONFIRMED]:** Given lịch sử có người thường trú/tạm trú tại 00:00 ngày 01/M, When lập kỳ M dù lập muộn hơn, Then tính người đó theo trạng thái tại cutoff; người đến sau cutoff chỉ tính kỳ sau; người tạm vắng/chuyển đi/mất tại cutoff không tính.
- **US-004-S2-AC07 [CONFIRMED]:** Given từng trạng thái nguồn, When gửi sự kiện, Then chỉ chấp nhận các transition BR đã liệt kê; DA_MAT không chuyển tiếp, DA_CHUYEN_DI phải có chuyển đến mới, trở lại từ TAM_VANG phục hồi trạng thái cư trú trước đó.
- **US-004-S2-AC08 [CONFIRMED]:** Given lịch sử đã có sự kiện, When đính chính hợp lệ, Then lưu sự kiện đính chính và bảo toàn bản gốc; không xóa/sửa snapshot hóa đơn đã lập.
- **US-004-S2-AC09 [CONFIRMED]:** Given không phải ADMIN hoặc không session, When gọi ghi biến động trực tiếp, Then từ chối và DB không thay đổi.


### Bổ sung PO duyệt 08/12/2026 — chờ Lead review PR riêng

Các AC đã CONFIRMED phía trên giữ nguyên. BR chi tiết và approval tại [Decision Log](../design/sprint2-decision-log.md), các ID dưới đây. Phần bổ sung chưa được phép implementation trước Lead review + merge.

- **BR S2-004-01 [CONFIRMED PO]:** Chỉ đính chính loại biến động, ngày hiệu lực, hộ nguồn/đích, lý do của sự kiện sai. Không sửa ID cư dân, actor/thời điểm ghi gốc hoặc field nhân thân US-003. Tạo sự kiện mới liên kết bản gốc, giữ before/after trong lịch sử nghiệp vụ; audit che dữ liệu theo US-019. Kiểm lại toàn chuỗi trạng thái và không sửa hóa đơn đã lập.
- **US-004-S2-AC10 [CONFIRMED PO; chờ Lead/merge]:** Given sự kiện sai đã tồn tại, When ADMIN đính chính field trong allowlist, Then lưu sự kiện liên kết bản gốc và before/after nghiệp vụ, kiểm chuỗi trạng thái, không đổi bản gốc/hóa đơn; sửa field ngoài allowlist bị từ chối và không đổi DB.

- **BR S2-004-02 [CONFIRMED PO]:** US-002 sở hữu tạo hồ sơ và validation; US-004 sở hữu sự kiện SINH/TAM_TRU/CHUYEN_DEN. Ghép tạo hồ sơ, sự kiện và audit trong một transaction; lỗi bất kỳ bước nào rollback toàn bộ. Không giao lại ownership WBS.
- **US-004-S2-AC11 [CONFIRMED PO; chờ Lead/merge]:** Given người hoàn toàn mới, When ghi SINH/TAM_TRU/CHUYEN_DEN, Then dùng tạo hồ sơ/validation US-002 và sự kiện US-004 cùng transaction; lỗi validation, event hay audit không để lại hồ sơ/sự kiện dở dang.

- **BR S2-004-03 [CONFIRMED PO]:** Tạo sự kiện mốc BASELINE tại thời điểm migration với trạng thái được BQT xác nhận; không bịa lịch sử trước mốc. Chặn lập kỳ cần lịch sử nhân khẩu chưa xác minh. BASELINE là mốc migration, không phải sự kiện cư trú do người dùng tự ghi. Giữ cutoff 00:00 ngày đầu tháng Asia/Bangkok và snapshot hóa đơn cũ.
- **US-004-S2-AC12 [CONFIRMED PO; chờ Lead/merge]:** Given cư dân Sprint 1 chưa có ResidenceChange, When migration được BQT xác nhận trạng thái, Then có mốc BASELINE tại thời điểm migration, không có lịch sử giả trước mốc; lập kỳ cần lịch sử chưa xác minh bị chặn và không tạo hóa đơn. Snapshot hóa đơn cũ giữ nguyên.

**D-US004-AC12-R1-ACADEMIC — CONFIRMED OWNER policy; revised baseline chờ Lead review/merge, không phải test PASS.** [Nguồn ủy quyền Owner được PO ghi nhận](https://github.com/ngocdg103/it3180-SE02/pull/116#issuecomment-7956936783); [wording, matrix R1-T01–13, fixture provenance và disclosure bắt buộc](../verification/final-sprint-acceptance/us004-ac12-r1-academic.md). AC12 nguyên văn ở trên được giữ làm lịch sử và yêu cầu production, trạng thái authentic-data BLOCKED/NOT PASSED. R1 thay slot nghiệm thu học thuật của AC12, không thêm slot hoặc sửa AC01–11/13–18.

- **US-004-S2-AC12-R1 [CONFIRMED OWNER academic policy; Lead/QA/PO gates PENDING]:** Given cư dân legacy chưa có ResidenceChange trong TEST cô lập được phép, register fixture và verifier đều gắn SYNTHETIC_TEST_ONLY, có provenance/giá trị kỳ vọng xác định và SHA-256 khớp byte register, When ADMIN migration với metadata/priorPresentStatus hợp lệ, Then tạo đúng một BASELINE tại thời điểm migration (Asia/Bangkok), một evidence record liên kết và audit trong cùng transaction; không tạo sự kiện cư trú giả trước mốc. priorPresentStatus giữ validation đã duyệt (trạng thái hiện diện khớp prior; TAM_VANG có prior THUONG_TRU/TAM_TRU, không suy đoán). Lần lặp không tạo BASELINE/evidence thứ hai. Thiếu/sai/mismatch metadata/hash/evidence, prior không hợp lệ hoặc đổi nhãn synthetic thành VERIFIED_BQT đều bị từ chối, không có side effect ngoài dự kiến. Lỗi audit/event/evidence rollback toàn bộ migration. Snapshot hóa đơn đã phát hành không đổi; lập kỳ cần lịch sử chưa xác minh/prebaseline fail closed và không tạo invoice/partial period. Synthetic verifier chỉ hoạt động với opt-in TEST và catalog `_test`; production/DEMO thông thường bị từ chối, không bypass verifier production. Các kịch bản mới chuẩn bị NOT RUN cho tới khi có kết quả thật.

Nguồn BQT thật có thẩm quyền, production verifier tin cậy và kiểm chứng migration dữ liệu thật tiếp tục là yêu cầu phát hành production chưa hoàn tất. R1 chỉ chứng minh hành vi phần mềm trên fixture học thuật, không chứng minh tính xác thực cư dân. RG01–RG06 OPEN; navigation production DISABLED; phải trình bày disclosure tiếng Việt trong báo cáo/bảo vệ cuối. Không tự DONE trước Lead-reviewed baseline, QA/PO evidence và DoD.

- **BR S2-004-04 [CONFIRMED PO]:** ADMIN và ACCOUNTANT xem lịch sử trong phạm vi xem hồ sơ hiện có; chỉ ADMIN ghi biến động/đính chính. RESIDENT không được mở rộng quyền từ quyết định này; guard xem và guard ghi phải tách biệt tại Service.
- **US-004-S2-AC13 [CONFIRMED PO; chờ Lead/merge]:** Given ADMIN/ACCOUNTANT có quyền xem hồ sơ trong phạm vi hiện có, When xem lịch sử, Then chỉ đọc được phạm vi đó; ACCOUNTANT ghi/đính chính hoặc caller không có quyền xem bị Service từ chối trước truy cập trái phép.


### Chủ hộ — bổ sung PO duyệt 08/12/2026, chờ Lead review/merge PR riêng

AC đã CONFIRMED phía trên giữ nguyên câu chữ; điều kiện bổ sung tại [Decision Log](../design/sprint2-decision-log.md) S2-HEAD-01/02 là quy tắc dùng chung US-003/004. Chưa cho phép implementation phần thay đổi trước Lead review + merge.

- **US-004-S2-AC14 [CONFIRMED PO; chờ Lead/merge] (S2-HEAD-01):** Given cần thay chủ hộ khi biến động hoặc đính chính, When ứng viên là THUONG_TRU/TAM_TRU cùng hộ với lịch sử hợp lệ, Then được chọn; người mới có đăng ký hợp lệ không cần BASELINE giả. TAM_VANG, thiếu lịch sử hoặc BASELINE xác minh, DA_CHUYEN_DI/DA_MAT không được chọn. Hộ còn người không có ứng viên thì từ chối thao tác mất chủ hộ; hộ rỗng được không có chủ hộ.

- **US-004-S2-AC15 [CONFIRMED PO; chờ Lead/merge] (S2-HEAD-02):** Given chuỗi sự kiện có đính chính, When replay, Then lấy phiên bản hiệu lực theo chuỗi, giữ bản gốc và thứ tự ngày hiệu lực/ID gốc; kiểm toàn chuỗi transition và hộ nguồn/đích. Chuỗi không hợp lệ hoặc thiếu xác minh bị từ chối không ghi dữ liệu.

- **US-004-S2-AC16 [CONFIRMED PO; chờ Lead/merge] (S2-HEAD-02):** Given replay làm ảnh hưởng chủ hộ nhiều hộ, When chuẩn bị lưu, Then giữ chủ hộ hiện tại còn hợp lệ; với mỗi hộ có chủ hộ không hợp lệ, ADMIN phải chọn rõ người thay đủ eligibility và xác nhận before/after. Không tự phục hồi chủ hộ cũ, tự chọn ứng viên hay tự sửa sự kiện khác; thiếu xác nhận hoặc không bảo đảm một chủ hộ ở hộ còn người thì từ chối toàn bộ.

- **US-004-S2-AC17 [CONFIRMED PO; chờ Lead/merge] (S2-HEAD-02):** Given các hồ sơ/hộ bị ảnh hưởng đã được đọc, When phiên bản thay đổi trước commit hoặc có lỗi ghi projection/chủ hộ/đính chính/audit, Then khóa/kiểm phiên bản phát hiện xung đột và rollback tất cả, không commit riêng từng hộ. Khi thành công, tất cả thay đổi và audit commit nguyên tử, lịch sử giữ before/after, audit che dữ liệu và hóa đơn/cutoff không đổi.

- **US-004-S2-AC18 [CONFIRMED PO; chờ Lead/merge] (S2-HEAD-01):** Given fixture SYNTHETIC_TEST_ONLY hoặc BASELINE chưa xác minh thật của cư dân Sprint 1, When đánh giá triển khai/nghiệm thu dữ liệu thật, Then không coi đó là VERIFIED_BQT hoặc bằng chứng đủ eligibility, không tự tạo bằng chứng thật; test synthetic phải ghi nhãn và không được báo AC12 dữ liệu thật PASS.

## US-019 — Audit Log và backup/restore

**CONFIRMED — PO Đỗ Gia Ngọc, 08/12/2026; nguồn: “Duyệt cả 3 gói” trong hội thoại review PR #35.** Must; WBS giữ Dev-3 DAO/Service/Backup-Restore, Dev-2 UI. READY nghiệp vụ, BLOCKED triển khai chờ Lead duyệt cập nhật + merge.

Actor: chỉ ADMIN xem/lọc log và backup/restore; Service lấy actor từ session. Input audit: actor, thời gian, action, object ID, kết quả, before/after theo allowlist; filter người/thời gian; backup dữ liệu mẫu + manifest/schema/checksum. Output: log được lọc hoặc kết quả backup/restore/đối chiếu. Flow: ghi audit cùng nghiệp vụ; ADMIN xem/lọc; backup mẫu → kiểm manifest → restore DB test sạch → đối chiếu.

BR đã chốt:
- Bắt buộc audit thao tác ghi thành công: hộ/nhân khẩu/chủ hộ/biến động; khoản thu/đơn giá; lập kỳ/thu tiền; profile/mật khẩu/quyền tài khoản; xuất dữ liệu nhạy cảm; backup/restore. Đây không phải phê duyệt implementation các US khác.
- Không lưu password/hash/token/credential; CCCD che; không lưu đầy đủ họ tên/ngày sinh trong payload audit. Before/after chỉ các field được phép; tên/ngày sinh không được giữ đầy đủ vì yêu cầu before/after không vượt policy dữ liệu.
- Ghi DB nghiệp vụ lỗi audit phải rollback. Export/backup/restore ghi audit ý định bền vững trước thực hiện và kết quả sau; lỗi không báo thành công giả. Không khẳng định file export hay restore ngoài transaction có thể rollback như DB nghiệp vụ.
- Backup chỉ dữ liệu mẫu, không secret. Restore chỉ DB test sạch tên kết thúc `_test`, kiểm manifest/checksum/schema, đối chiếu dữ liệu sau restore.
- Cấm restore production/demo, cấm ghi đè DB có dữ liệu; chỉ suffix `_test` không thay thế kiểm tra môi trường và DB sạch.

Alternative: không đủ quyền/filter sai/audit lỗi/backup hỏng/schema không tương thích/đích không sạch phải báo lỗi và không phá DB hiện hành. Dependencies: US-012/018 và các Service phát sinh sự kiện. Nghiệm thu QA: quyền, redaction, audit failure, restore mẫu cô lập và đối chiếu dữ liệu.

### AC cuối cùng [CONFIRMED]

- **US-019-S2-AC01 [CONFIRMED]:** Given thao tác trong danh mục bắt buộc thành công, When commit, Then log có đúng actor từ session/thời gian/action/object/kết quả và before/after được phép, không nhận actor giả từ payload caller.
- **US-019-S2-AC02 [CONFIRMED]:** Given ACCOUNTANT/RESIDENT/không session, When xem/lọc log hoặc backup/restore trực tiếp, Then từ chối và không lộ log hay thay đổi DB.
- **US-019-S2-AC03 [CONFIRMED]:** Given ADMIN và filter user/thời gian hợp lệ, When truy vấn, Then chỉ trả log thỏa filter; không khớp trả rỗng; khoảng ngày sai bị báo lỗi.
- **US-019-S2-AC04 [CONFIRMED]:** Given backup dữ liệu mẫu hợp lệ và DB test sạch, When ADMIN restore, Then số hàng, FK, dữ liệu và audit khớp manifest; không chứa credential thật.
- **US-019-S2-AC05 [CONFIRMED]:** Given audit bắt buộc lỗi trong ghi DB nghiệp vụ, When thao tác thất bại, Then rollback nghiệp vụ; Given export/backup/restore, When không ghi được audit ý định, Then không bắt đầu, hoặc nếu lỗi ghi kết quả thì báo lỗi chứ không thành công giả.
- **US-019-S2-AC06 [CONFIRMED]:** Given payload có password/hash/token/credential/CCCD/tên/ngày sinh, When tạo audit, Then không lưu bí mật, không lưu đầy đủ tên/ngày sinh, CCCD được che, kể cả before/after.
- **US-019-S2-AC07 [CONFIRMED]:** Given đích production/demo/DB có dữ liệu hoặc backup lỗi checksum/schema, When yêu cầu restore, Then từ chối trước ghi và giữ nguyên đích.


### Bổ sung PO duyệt 08/12/2026 — chờ Lead review PR riêng

Các AC đã CONFIRMED phía trên giữ nguyên. BR chi tiết và approval tại [Decision Log](../design/sprint2-decision-log.md), các ID dưới đây. Phần bổ sung chưa được phép implementation trước Lead review + merge.

- **BR S2-019-05 [CONFIRMED PO]:** Chưa phê duyệt số ngày/tháng lưu. Giữ AuditLog, không purge/TTL tự động hoặc xóa tùy ý. Bất kỳ chính sách xóa nào phải được phê duyệt riêng.
- **US-019-S2-AC08 [CONFIRMED PO; chờ Lead/merge]:** Given chưa có retention được duyệt, When vận hành hoặc chạy job định kỳ, Then không purge/TTL/xóa AuditLog tùy ý; số ngày lưu không được tự gán.

- **BR S2-019-06 [CONFIRMED PO]:** Xuất thông báo phí HTML US-011 thuộc xuất dữ liệu nhạy cảm: ghi audit ý định bền vững trước thực hiện và kết quả sau; không lưu nội dung HTML/PII vào audit. Áp dụng policy audit thất bại đã CONFIRMED, không báo thành công giả.
- **US-019-S2-AC09 [CONFIRMED PO; chờ Lead/merge]:** Given xuất HTML US-011, When thực hiện, Then có audit ý định bền vững trước export và kết quả sau; audit không chứa nội dung HTML/PII; lỗi audit áp dụng policy đã chốt và không báo thành công giả.

- **BR S2-019-07 [CONFIRMED PO]:** Chấp nhận thao tác quản trị có kiểm soát theo WBS Dev-3, không bắt buộc UI/CLI sản phẩm mới. Vẫn xác minh ADMIN, ghi audit và kiểm đích test sạch; cấm production/demo và ghi đè DB có dữ liệu. Không phân thêm task/owner.
- **US-019-S2-AC10 [CONFIRMED PO; chờ Lead/merge]:** Given thao tác quản trị backup/restore có kiểm soát theo WBS, When đánh giá nghiệm thu, Then không yêu cầu thêm UI/CLI sản phẩm nhưng vẫn kiểm ADMIN, audit, đích test sạch, manifest/checksum/schema và cấm production/demo/ghi đè DB có dữ liệu.

- **BR S2-019-08 [CONFIRMED PO]:** Chỉ DB test cô lập tạo từ schema/seed/dataset tổng hợp tracked, có commit nguồn, manifest và người xác nhận. Cấm bản sao production kể cả anonymized, credential thật và dữ liệu cư dân thật. File tracked hoặc suffix _test đơn lẻ không đủ chứng minh nguồn mẫu.
- **US-019-S2-AC11 [CONFIRMED PO; chờ Lead/merge]:** Given nguồn backup, When xác minh điều kiện dữ liệu mẫu, Then chỉ chấp nhận DB test cô lập từ schema/seed/dataset tổng hợp tracked có commit nguồn, manifest, người xác nhận; thiếu provenance, dữ liệu thật, secret hoặc bản sao production/anonymized production bị từ chối trước backup.

## US-010 — Đóng góp tự nguyện (Should)

**CONFIRMED PO — Đỗ Gia Ngọc, 09/12/2026**, nguồn hội thoại: “Duyệt phạm vi US-010”. READY nghiệp vụ, chờ Lead review/merge baseline và dependencies trước implementation.

Actor/RBAC: ACCOUNTANT tạo đợt/ghi nhận; ADMIN và ACCOUNTANT xem; RESIDENT không thao tác. Không đổi quyền ghi phiếu thu US-008.

Input/output/validation: Đợt: mã duy nhất bất biến, tối đa 20 ký tự chữ/số/_/-; tên không rỗng tối đa 100; ngày bắt đầu/kết thúc hợp lệ, bắt đầu <= kết thúc. Giao dịch: hộ và đợt tồn tại; ngày nộp trong khoảng đợt, không sau hôm nay; tiền VNĐ nguyên >0; người nộp không rỗng <=100; ghi chú <=255; request ID chống trùng.

BR/exception: Có thể không đóng, nhiều lần và mức khác nhau; không phát sinh nợ bắt buộc. Cùng request ID/payload trả cùng kết quả, không ghi trùng; cùng ID khác payload bị từ chối. Ghi contribution và audit redacted nguyên tử; lỗi rollback. Không sửa/xóa/hủy đợt hoặc giao dịch đã ghi ở lượt này. Danh sách đợt/chi tiết khoản đóng thuộc US-010, báo cáo tổng hợp US-020 riêng.

Preconditions: session và quyền hợp lệ, baseline đã merge, schema/dependencies sẵn sàng. Main flow: chọn filter/đợt/hộ → nhập dữ liệu nếu chức năng ghi → validate và guard → Service/DAO → refresh kết quả; lỗi validation/quyền/DB/audit hiển thị an toàn, không báo success giả.

Dependency/gate: US-001 household đã có, US-018 và audit backend main. Không chờ US-003/004 hoặc dataset #54. US-010 có thể mở tiếp sớm nhất sau Lead review/merge baseline.

Ownership WBS giữ nguyên: Dev-1 DAO 2.2.1.2.1; Dev-2 UI 2.2.1.2.2; Dev-3 Service/integration 2.2.1.2.3. QA theo WBS, PO independent acceptance cho US mới theo lane Lead giao; không đổi workbook.

### AC cuối cùng — CONFIRMED PO, chờ Lead/merge

- **US-010-S2-AC01 [CONFIRMED PO; chờ Lead/merge]:** Given ACCOUNTANT, When tạo đợt và ghi khoản đóng hợp lệ theo field/rule, Then đọc lại DB và danh sách/chi tiết đúng; contribution và audit commit nguyên tử, không tạo nợ bắt buộc. Hộ không đóng không có khoản nợ tự sinh.
- **US-010-S2-AC02 [CONFIRMED PO; chờ Lead/merge]:** Given cùng hộ/đợt có nhiều khoản với request ID khác nhau, When ghi hợp lệ, Then lưu các mức đóng khác nhau; retry cùng ID/payload không nhân đôi, cùng ID khác payload bị từ chối.
- **US-010-S2-AC03 [CONFIRMED PO; chờ Lead/merge]:** Given thiếu/sai code/name/date/household/amount/payer/note, When lưu, Then báo lỗi và DB giữ nguyên; test tiền 0/âm/lẻ, giới hạn 20/100/255, ngày ngoài đợt hoặc sau hôm nay. Không sửa/xóa/hủy đợt/giao dịch đã ghi.
- **US-010-S2-AC04 [CONFIRMED PO; chờ Lead/merge]:** Given role không đủ quyền/không session, stale hoặc lỗi audit/transaction, When gọi Service, Then không ghi hoặc rollback toàn bộ, không lộ PII/secret trong log và không success giả; ADMIN được xem nhưng không ghi, RESIDENT không xem/ghi qua module này.

Nghiệm thu: PO kiểm thử độc lập code head SHA, TEST cô lập, happy/negative/RBAC/boundary và dependency/dry merge; không dùng Dev tests làm acceptance hoặc tự đánh dấu DONE trước code main.


Đối chiếu contract draft và gate cuối: [#40/#41 compatibility](../design/us010-us015-contract-compatibility.md). Không triển khai update/cancel hoặc age/as-of chỉ vì xuất hiện trong draft; scope PO đã duyệt ở trên giữ nguyên.

## US-013 — Quản lý hồ sơ tài khoản cá nhân (Must)

**CONFIRMED PO — Đỗ Gia Ngọc, 09/12/2026**, nguồn: trả lời “Duyệt gói Must US-013” trong hội thoại Requirements & Parallel Acceptance Lane. READY nghiệp vụ; BLOCKED implementation chờ Lead review/merge baseline này. Không chờ các US khác hoặc dataset.

### Actor, dữ liệu và phạm vi

ADMIN/ACCOUNTANT/RESIDENT chỉ xem/sửa chính tài khoản xác định bằng userId session, không tin userId/username/role do caller gửi. Xem ID, username, họ tên, role, trạng thái; chỉ sửa họ tên không rỗng, tối đa 50 ký tự. ID/username/role/trạng thái bất biến. Không thêm email/avatar/reset-password/quản lý người khác. Account data trả ra không có password_hash hoặc bí mật.

Đổi mật khẩu nhập hiện tại/mới/xác nhận; không trim mật khẩu. Mới tối thiểu 6 ký tự theo chuẩn Auth hiện có, tối đa 72 byte UTF-8, khác mật khẩu cũ và khớp xác nhận. Băm BCrypt cost 12; không lưu plaintext. Sai mật khẩu hiện tại không đổi counter/lock đăng nhập US-012; không gọi AuthService.login() để kiểm vì hàm đó xóa session và cập nhật lock state.

### Preconditions / flows / lỗi

Session hợp lệ, account tồn tại và không bị khóa, đọc phiên bản trước sửa. Xem hồ sơ → sửa tên hoặc nhập đủ ba field mật khẩu → kiểm quyền/validation/phiên bản → transaction cập nhật + audit redacted → commit → cập nhật session/UI. Không có session, account khóa, input sai, tài khoản khác, stale hoặc lỗi DB/audit: từ chối; không ghi dở dang hoặc ghi đè. Không tiết lộ SQL/secret trên UI.

Profile thành công refresh tên session sau commit, ID/role không đổi. Mật khẩu thành công xóa session của **tiến trình hiện tại**, quay Login; mật khẩu cũ không đăng nhập được, mới đăng nhập được. Audit cùng transaction, trước/sau field được phép và metadata đổi mật khẩu, không password/hash/tên đầy đủ theo US-019. Lỗi rollback không công bố session mới hoặc báo thành công giả. Cần phối hợp thay đổi session và Auth đồng thời để callback cũ không khôi phục session đã logout; chi tiết khóa/version do Dev-3 đề xuất Lead review.

**PENDING Lead:** thu hồi phiên ở tiến trình/máy khác chưa có hạ tầng. Không cam kết global invalidation, không mở rộng token/session-store/reset flow trong Must này nếu chưa có quyết định mới. Thời hạn retention và US-016 không bị thay đổi.

Dependencies: Auth/Session US-012, RBAC US-018, audit backend US-019 đã có trên main; không phụ thuộc BQT/ResidenceChange hay approved dataset #43/#54.

Ownership WBS giữ nguyên: Dev-2 DAO 2.3.1.2.1 + UI 2.3.1.2.2; Dev-3 Service/integration 2.3.1.2.3; Dev-1 sửa lỗi 2.3.1.3.2. PO independent acceptance là lane được Lead giao ngày 09/12/2026, không sửa owner QA trong workbook.

### AC cuối cùng — CONFIRMED PO, chờ Lead/merge

- **US-013-S2-AC01 [CONFIRMED PO; chờ Lead/merge]:** Given từng role ADMIN/ACCOUNTANT/RESIDENT có session hợp lệ, When xem hồ sơ và lưu họ tên hợp lệ của chính mình, Then đọc lại DB có tên mới, session/UI refresh sau commit; ID/username/role/trạng thái không đổi, không trả hash/secret. Caller chọn tài khoản khác hoặc field bất biến bị từ chối không ghi.
- **US-013-S2-AC02 [CONFIRMED PO; chờ Lead/merge]:** Given account đang hoạt động, When nhập đúng mật khẩu hiện tại, mới đạt min 6 ký tự/max 72 byte UTF-8, khác cũ và xác nhận khớp, Then commit BCrypt cost 12 + audit an toàn, xóa session tiến trình hiện tại, quay Login; cũ không login được, mới login được. Không trim các field password.
- **US-013-S2-AC03 [CONFIRMED PO; chờ Lead/merge]:** Given thiếu/sai dữ liệu, When lưu tên rỗng/>50 hoặc mật khẩu thiếu/sai hiện tại/quá ngắn/>72 byte/giống cũ/xác nhận lệch, Then lỗi field/generic an toàn, hồ sơ/hash/counter/lock/session không bị thay đổi bởi request thất bại; không ghi audit thành công giả. Tên 50 ký tự và mật khẩu đúng 72 byte được chấp nhận nếu các điều kiện còn lại đạt.
- **US-013-S2-AC04 [CONFIRMED PO; chờ Lead/merge]:** Given thiếu session/account khóa, request stale, xung đột đồng thời hoặc lỗi transaction/audit, When gọi Service trực tiếp hay từ UI, Then từ chối/rollback cả nghiệp vụ và audit, không công bố session mới hoặc success giả. Xác thực/lockout/logout và quyền dùng chung US-012/018 vẫn đúng; callback cũ không khôi phục session sau đổi mật khẩu/logout.

Nghiệm thu: [PO independent acceptance plan](../test/us013-po-independent-acceptance.md), đúng SHA code bàn giao, DB TEST cô lập, bằng chứng riêng cho từng AC; không dùng Dev tests PASS làm PO acceptance PASS hoặc tự đánh dấu DONE trước code main.

## US-015 — Thống kê cư dân (Should)

**CONFIRMED PO — Đỗ Gia Ngọc, 09/12/2026**, nguồn hội thoại: “Duyệt phạm vi US-015”. READY nghiệp vụ, chờ Lead review/merge baseline và dependencies trước implementation.

Actor/RBAC: ADMIN/ACCOUNTANT chỉ đọc; RESIDENT không xem thống kê toàn tòa.

Input/output/validation: Filter hộ, tầng, trạng thái cư trú, giới tính; output count và danh sách. Thời điểm là lúc truy vấn, không hồi tố; không thêm tuổi hoặc export trong lượt này.

BR/exception: Count/list dùng cùng snapshot và filter; mỗi cư dân đếm một lần. Mặc định THUONG_TRU/TAM_TRU; TAM_VANG/DA_CHUYEN_DI/DA_MAT phải chọn filter rõ. Không có dữ liệu trả 0/list rỗng. Trạng thái/lịch sử không xác minh phải báo chưa đủ dữ liệu, không đoán hoặc báo 0. Không ghi dữ liệu.

Preconditions: session và quyền hợp lệ, baseline đã merge, schema/dependencies sẵn sàng. Main flow: chọn filter/đợt/hộ → nhập dữ liệu nếu chức năng ghi → validate và guard → Service/DAO → refresh kết quả; lỗi validation/quyền/DB/audit hiển thị an toàn, không báo success giả.

Dependency/gate: US-003/004 cập nhật/biến động và nguồn trạng thái đã xác minh; US-018. Giữ dependency WBS, BLOCKED implementation tới khi dependencies phù hợp và baseline được Lead duyệt/merge; không dùng thống kê row-count Sprint 1 để lách lịch sử.

Ownership WBS giữ nguyên: Dev-1 DAO 2.4.1.2.1; Dev-2 UI 2.4.1.2.2; Dev-3 Service/integration 2.4.1.2.3. QA theo WBS, PO independent acceptance cho US mới theo lane Lead giao; không đổi workbook.

### AC cuối cùng — CONFIRMED PO, chờ Lead/merge

- **US-015-S2-AC01 [CONFIRMED PO; chờ Lead/merge]:** Given ADMIN/ACCOUNTANT và nguồn trạng thái xác minh, When xem thống kê mặc định hoặc theo hộ/tầng/trạng thái/giới tính, Then count bằng số cư dân duy nhất trong list cùng snapshot/filter; default chỉ THUONG_TRU/TAM_TRU, trạng thái khác phải chọn rõ.
- **US-015-S2-AC02 [CONFIRMED PO; chờ Lead/merge]:** Given không có cư dân khớp filter và nguồn đủ tin cậy, When truy vấn, Then count 0 và list rỗng, không báo lỗi hệ thống; thiếu xác minh trạng thái/lịch sử phải trả chưa đủ dữ liệu, không trả 0 giả.
- **US-015-S2-AC03 [CONFIRMED PO; chờ Lead/merge]:** Given filter sai hoặc ngoài dữ liệu hợp lệ, When gửi request, Then lỗi validation rõ, không truy vấn gây lộ dữ liệu; không ghi bất kỳ dữ liệu nghiệp vụ nào.
- **US-015-S2-AC04 [CONFIRMED PO; chờ Lead/merge]:** Given RESIDENT hoặc thiếu session, When gọi thống kê trực tiếp, Then Service deny trước data access; ADMIN/ACCOUNTANT không được gọi flow này để sửa dữ liệu. Không có hồi tố, tuổi hoặc export trong scope này.

Nghiệm thu: PO kiểm thử độc lập code head SHA, TEST cô lập, happy/negative/RBAC/boundary và dependency/dry merge; không dùng Dev tests làm acceptance hoặc tự đánh dấu DONE trước code main.


Đối chiếu contract draft và gate cuối: [#40/#41 compatibility](../design/us010-us015-contract-compatibility.md). Không triển khai update/cancel hoặc age/as-of chỉ vì xuất hiện trong draft; scope PO đã duyệt ở trên giữ nguyên.

## US-016 — Báo cáo thu phí/công nợ (Must)

**AC01–AC04 CONFIRMED PO — Đỗ Gia Ngọc,18/12/2026**, D-US016-NOW, theo chỉ thị “FINALIZE NEXT US FOR IMMEDIATE CODING” trong hội thoại. Phạm vi đúng WBS sheet02 row20 là báo cáo; không quản lý xe. Các nhãn phương tiện US016 trong README/KNOWN_LIMITATIONS được đề nghị đồng bộ thành US022 Could trong cùng PR; Lead review/merge xác nhận mapping tài liệu, không thay ownership/WBS hoặc tự commit Could. Business READY; implementation sau baseline merge/owner contract ACK, không chờ US023.

### Phạm vi và inputs

Một báo cáo màn hình **một kỳ đã phát hành** từ US007, snapshot invoice và payment committed tại lúc truy vấn. Input kyThu bắt buộc strict YYYY-MM, year1000..9999/month01..12, không trim/auto-correct/default latest; period đúng syntax nhưng không tồn tại NOT_FOUND. Chọn từ danh sách kỳ có thật. Lượt đầu không filter ngày nộp/hộ/tầng/status, không nhiều kỳ/as-of lịch sử/export/PDF/CSV/thuế/ngân hàng/công nợ mới. Không mở CRUD/huỷ/sửa/refund/carry-forward consumption.

Output: kyThu/asOf, invoiceCount/settledInvoiceCount; totals phải thu B, đã thu P, nợ dương D, nộp thừa S và tỷ lệ thu. Detail: invoiceId,householdCode,apartmentCode,snapshotArea,snapshotResidentCount,billed,paid,signedRemaining,debt,surplus,storedStatus,lastPaidOn(optional). Không owner/payer/note/CCCD/phone. Order apartmentCode rồi invoiceId tăng dần. Count/totals/list trong cùng read-only consistent snapshot, không sum join receipts làm nhân invoice, không cache totals ghi DB. asOf là thời điểm snapshot đọc, không ngày đầu kỳ hay hồi tố.

### Công thức và đối soát — giữ US008/009

- Mỗi invoice đúng kỳ lấy B_i=invoices.tong_tien, P_i=invoices.da_thanh_toan, R_i=B_i-P_i=con_thieu đã lưu/generated, D_i=max(R_i,0), S_i=max(-R_i,0). Totals B/P/D/S là sum từng invoice đúng một lần; D-S=B-P, không lấy max(sum remaining,0) làm tổng nợ. Không dùng dư căn hộ khác hoặc kỳ khác bù nợ. BigDecimal whole-VNĐ chính xác, không float/round/clamp aggregate.
- P là **toàn số tiền nộp gắn invoice**, gồm phần nộp thừa, khớp semantics ReceiptDAO/US009. Check sum committed phieu_thu.so_tien_nop theo invoice và request_id unique bằng P_i; retry UUID không tăng. Phiếu nộp tháng sau nhưng gắn invoice kỳ đã chọn vẫn tính (đây là trạng thái hiện tại của invoice kỳ đó, không cashflow-theo-ngày). Không trừ S khỏi P để đổi nghĩa “đã thu”, không cộng apartment_credit vào P hoặc trừ lần hai. Credit ledger hiện hành không được gọi là credit riêng của kỳ này; không hiển thị/consume số dư toàn lịch sử trong lượt báo cáo một kỳ.
- Tỷ lệ=100*P/B, HALF_UP2 decimal; có thể >100 khi thừa. B=0,P=0 dùng0.00% như quy ước US009 và UI ghi “không phát sinh phải thu”, không chia0. B=0 mà P>0 coi inconsistent source trong scope hiện tại. Settled count theo trạng thái DA_DONG_DU/DONG_THUA; không tự reclassify invoice0 CHUA_DONG đã được US007 lưu. Invoice0/paid0 chấp nhận stored CHUA_DONG hoặc DA_DONG_DU theo nguồn hợp lệ, không sửa snapshot.
- Reference: US007/008/009 main đã có. Area/people/price/line totals lấy snapshot, không tính lại theo resident/fee hiện tại hoặc dùng BQT chưa xác minh US004 AC12 để chặn snapshot đã phát hành. Không cộng contributions US010/020 vào billed/paid. Không sửa status/balance/credit khi report.
- Integrity toàn kỳ: period header count/total khớp invoices; invoice lines sum khớp billed; payment rows hợp lệ đúng invoice và paid sum; required references, canonical UUID, positive integer amount, signedRemaining/status nhất quán. Với B>0: paid0=CHUA_DONG;0<paid<B=DONG_THIEU;paid=B=DA_DONG_DU;paid>B=DONG_THUA. Có unsupported cancellation/refund/amendment source-version phải INCOMPLETE_DATA, không tự net hoặc đoán từ note. Không buộc legacy US008 có audit mới nếu contract cũ không có; không tạo fake audit để đủ đối soát.
- Thiếu/inconsistent invoice/line/receipt/header/version => INCOMPLETE_DATA/null report, không partial totals hay empty0 giả. SQL/busy/lỗi tính exact => safe SYSTEM_ERROR/BUSY (contract owner ACK), không rawSQL/PII/secret. Valid issued period header0/total0/no invoices => SUCCESS0/list rỗng; không có period => NOT_FOUND chứ không0. Legacy nguồn không đối soát được cần owner dữ liệu xử lý, report không backfill/sửa nguồn.

### Quyền và UI

ADMIN/ACCOUNTANT chỉ đọc theo DEBT_REPORT_VIEW hiện có; RESIDENT/no session denied trước DAO; recheck principal/role/login generation trước trả response. Logout/relogin/dispose bỏ response cũ; Service/JDBC off-FX, loading/empty/error rõ, đổi kỳ xóa rows/totals cũ. Không read-audit/export task mới vì không trong scope; audit payment nguồn giữ theo US008/019. Không production navigation tự bật trước QA/PO gate.

### AC cuối — CONFIRMED PO, implementation acceptance NOT RUN

- **US-016-S2-AC01 [CONFIRMED PO]:** Given staff và kỳ đã phát hành, nguồn invoices/lines/receipts nhất quán, When xem report một kỳ, Then totals/count/details cùng snapshot đúng B/P/D/S/tỷ lệ và request UUID một lần, không cộng contributions/credit hoặc net nợ giữa invoice, không tính lại snapshot. Nộp thừa có thể tỷ lệ>100; ngày nộp sau kỳ vẫn tính đúng invoice. Kiểm concurrent payment không trộn count/totals/list.
- **US-016-S2-AC02 [CONFIRMED PO]:** Given kỳ sai/không tồn tại hoặc header/invoice/line/payment thiếu đối soát, UUID/source version không hỗ trợ, When gửi request, Then VALIDATION_ERROR/NOT_FOUND/INCOMPLETE_DATA tương ứng, null report; không0 giả, partial, sửa dữ liệu hay tạo giao dịch huỷ/hoàn. Check zero-denominator convention và aggregate không overflow/round.
- **US-016-S2-AC03 [CONFIRMED PO]:** Given RESIDENT/no session hoặc đổi session/role/principal khi query, When gọi Service/UI, Then deny trước I/O hoặc discard response cũ; ADMIN/ACCOUNTANT đọc cùng scope, không write/export. Error an toàn, DB nghiệp vụ trước/sau giữ nguyên, no SQL/PII/secret leak.
- **US-016-S2-AC04 [CONFIRMED PO]:** Given period hợp lệ không phát sinh invoice hoặc query loading/error, When xem report, Then SUCCESS0/list rỗng chỉ khi period+header xác minh rỗng; thiếu đối soát báo lỗi, không0. UI off-FX, không stale totals. QA/PO kiểm MySQL8 TEST riêng và exact integration SHA sau ghép; không coi baseline merge là DONE.

Dependencies đã có maina75c78c: US007 published invoices/lines; US008 committed receipts/idempotency/credit; US009 current debt formulas; US012/013 session và US018 DEBT_REPORT_VIEW. Không phụ thuộc US021 gateway hoặc US023 Could. DAO Dev2 2.4.2.2.1; UI Dev3 .2.2; Service Dev1 .2.3; QA .3.1; fix Dev3 .3.2; PO .4.1. Contract/query/DTO ACK bởi owner/Lead trong first implementation handoff, không tự mở lại BR hoặc gate chờ tài liệu khác.

## US-017 — Thông tin cho cơ quan chức năng (Should, synthetic demo only)

**CONFIRMED PO under operator instruction “FINALIZE US-017 REQUIREMENTS BASELINE PR #106”; pending Lead engineering ACK and baseline merge.** WBS2.4.3 ownership/dependencies unchanged. No real legal mandate or resident disclosure authorization.

Simulated local ward police authority / residence management department, request BM-US017-DEMO-001; purpose residence information verification and reporting. ADMIN only; explicit selected households/statuses and preview before confirmation. Exactly five fields: resident code, full name, household code, apartment code, residence status. All other attributes excluded, including national ID, birth date, contacts, account and financial data. Synthetic verified TEST source only; read-only. Internal UTF-8 HTML report, no external transmission/public endpoint/new export platform; ephemeral application-controlled data, no DB PII copy; release on close/session invalidation. Audit metadata only under existing retention (no invented purge deadline).

[Normative decision matrix, full contract and12 scenarios](../design/us017-requirements-draft.md). HTML is selected from SRS-supported formats, not inherited US-011 permission; Lead must ACK US-017 controlled temporary-file/internal-render implementation,1000row/4MiB safety bounds, source/session fencing, cleanup and audit publication semantics before coding. No US-013/021 deployment gate is added as unrelated dependency.

- **US-017-S2-AC01 [CONFIRMED PO; Lead/merge pending]:** ADMIN explicitly filters synthetic households/statuses, previews and selects rows; confirmed internal HTML has exactly selected rows/five fields, stable order/simulated header, consistent verified snapshot; source changes invalidate preview; no source writes or external delivery.
- **US-017-S2-AC02 [CONFIRMED PO; Lead/merge pending]:** Invalid/empty/duplicate/out-of-scope input, missing/incomplete source or stale preview yields safe typed rejection and null report; no partial output/false0. Audit/I/O/cleanup failure cannot claim successful generation/cleanup; resource boundaries tested after Lead ACK; no PII payload in logs.
- **US-017-S2-AC03 [CONFIRMED PO; Lead/merge pending]:** ACCOUNTANT/RESIDENT/no session denied before source I/O; forged authority/token cannot expand scope; session/principal/role/login generation changes discard/clear report; trusted metadata-only audit and no extra DB PII copies or source-data mutation.
- **US-017-S2-AC04 [CONFIRMED PO; Lead/merge pending]:** Verified empty gives0/list-empty and confirmation disabled; unverified source errors rather than0. UI off-FX/loading/error, stale content cleared; temporary content released on report/session closure, failures surfaced safely. Independent QA/PO exact integrated SHA/MySQL8 TEST evidence required before acceptance; no DONE claim.

Coding gate: **BLOCKED pending Lead engineering review/contract ACK and baseline merge**. Business decisions no longer wait for actual receiver/mandate because scope is explicitly simulated; real-data disclosure remains prohibited.
## US-020 — Báo cáo đóng góp (Should)

**CONFIRMED PO — Đỗ Gia Ngọc,16/12/2026**, D-US020-P0 theo chỉ thị “P0 UNBLOCK US-020 & US-022 FOR IMPLEMENTATION” trong hội thoại. READY nghiệp vụ; chỉ mở implementation sau Lead review/merge baseline. Không chờ quyết định Could US022. Không phải code acceptance/DONE.

### Báo cáo, fields và validation

- Một báo cáo trên màn hình cho **một campaign US010 đã tồn tại**: tổng số giao dịch, tổng VNĐ, số hộ có đóng, bảng nhóm hộ và danh sách giao dịch để đối soát. Không đa đợt, không theo kỳ invoice, không công nợ/tỷ lệ hoàn thành/thuế/ngân hàng. Đợt là đơn vị báo cáo; khoảng ngày là ngày nộp paid_on, không created_at hay thời điểm audit.
- Input campaignCode bắt buộc, giữ nguyên case `[A-Za-z0-9_-]{1,20}` như US010; không trim/uppercase tự động. householdCode optional, null=mọi hộ, nonblank<=20 và phải tồn tại theo US001; hộ hợp lệ chưa đóng được empty. Không cho mã hộ whitespace đầu/cuối, không tự sửa mã.
- fromDate/toDate optional **cùng có hoặc cùng không**; date lịch hợp lệ trong MySQL DATE1000-01-01..9999-12-31, from<=to. Nếu có, cả hai trong [campaign.starts_on,campaign.ends_on], to<=hôm nay Asia/Bangkok lấy một lần cho request; inclusive cả hai đầu. Nếu đều không có: toàn đợt, không giới hạn theo ngày UI hôm nay; vẫn phát hiện giao dịch có paid_on tương lai là invalid-source. Đợt có ngày bắt đầu tương lai và chưa có khoản đóng hợp lệ trả empty, không tự tạo giao dịch. Không suy “tháng hiện tại” hoặc dùng billing_periods.
- Output header: mã/tên/ngày campaign, from/to thực áp dụng (default full campaign), filter hộ, snapshot/asOf thời điểm request. Totals: transactionCount, totalAmountVnd, contributingHouseholdCount. Nhóm hộ: householdCode,transactionCount,totalAmountVnd. Chi tiết: requestId UUID,campaignCode,householdCode,paidOn,amount. Không payer/note/CCCD/phone/credential. Sort nhóm householdCode tăng dần; chi tiết paidOn rồi requestId tăng dần. Nếu UI phân trang thì total toàn filter, không chỉ trang; đổi trang giữ cùng snapshot hoặc tải lại cả totals+list với asOf mới, không trộn.

### Nguồn giao dịch, đối soát và lỗi

- Nguồn tiền duy nhất là rows **committed** bảng contributions theo campaign, với identity request_id; đúng FK/hộ/đợt, số tiền nguyên dương trong storage US010, paid_on trong đợt và không tương lai, metadata bắt buộc đúng rule US010. Mỗi row phải có audit CONTRIBUTION_RECORD/SUCCESS tương ứng object_id=request_id như atomic US010. Kiểm existence của evidence, không JOIN làm nhân bản row; nhiều audit row không được cộng thêm tiền. Đây là kiểm integrity US010 hiện có, không yêu cầu đối chiếu ngân hàng hoặc BQT mới.
- Retry cùng UUID/payload là một row/một giao dịch; cùng hộ nhiều UUID hợp lệ là nhiều khoản. Không đếm audit events như giao dịch; không đếm intent/FAILED, UI draft hoặc lời gọi commit UNKNOWN chưa chứng minh committed. Nếu reply US010 mất nhưng row và audit đã commit thì báo cáo tính đúng một lần theo snapshot, không suy từ trạng thái UI. Không thấy row thì không tự tạo/suy tiền; nếu nguồn đang không đọc được/không bảo đảm consistency thì báo lỗi, không tổng0.
- US010 baseline không có edit/cancel/refund/delete và schema không có status của các thao tác này. US020 **không thêm** sửa/hủy/hoàn, không tự net negative, không giả định tồn tại refund. Nếu có bất kỳ dấu vết cancellation/refund/amendment hoặc schema/data version chưa được contract hỗ trợ, trả INCOMPLETE_DATA/unsupported-source cho toàn report, không tự bỏ dòng/cộng trừ hoặc suy trạng thái từ note. Cần change request riêng nếu sau này US010 mở các nghiệp vụ đó.
- Báo cáo đọc trong một consistent snapshot của các bảng campaign/contributions/households/audit liên quan (ví dụ read-only REPEATABLE_READ, contract do Dev chốt). Validate integrity **toàn campaign được chọn trước filter ngày/hộ**, để dữ liệu lỗi không bị filter che; không quét/bắt dữ liệu campaign khác. Thiếu FK/audit, invalid amount/date/UUID/required metadata hay dấu vết version không hỗ trợ => INCOMPLETE_DATA, snapshot kết quả null, không partial tổng hoặc0 giả. Thiếu campaign/hộ input => NOT_FOUND; input sai => VALIDATION_ERROR; DB/lỗi đọc => SYSTEM_ERROR an toàn, không raw SQL/PII/secret. Không dùng synthetic để xác nhận giao dịch thật, không tạo approval/provenance mới.
- Reconciliation invariants: totalAmountVnd=sum(amount của distinct request_id sau filter)=sum(tổng nhóm hộ); transactionCount=count distinct request_id=sum(count nhóm hộ)=số dòng chi tiết toàn filter; contributingHouseholdCount=count distinct householdCode của giao dịch sau filter. Không gồm hộ không đóng trong nhóm, không phát sinh “nợ”. Số tiền BigDecimal/integer VNĐ chính xác, không float, không làm tròn hoặc cast tổng về giới hạn19digits của một row. Aggregate overflow/không tính chính xác được thì SYSTEM_ERROR, không wrap/truncate. Amount hiển thị không phần lẻ; formatted grouping chỉ là UI, dữ liệu tính giữ nguyên.
- Không đọc/cộng phieu_thu, invoices, apartment_credit US008 hoặc billing tổng vào contribution report. Một contribution100 và receipt500 khác nguồn => báo cáo100/1, không600/2. Không suy paymentMethod/cash/bank khi Contribution không có field đó.

### Quyền, giao diện và audit/export

ADMIN/ACCOUNTANT chỉ đọc report; RESIDENT/no session DENIED trước DAO access. Recheck same principal/role/login generation trước trả response; logout/relogin/role đổi lúc đang đọc phải bỏ response cũ, không tự dùng phiên mới. Không write campaign/contribution/audit hoặc bảng nghiệp vụ khi xem report; không thêm bắt buộc audit cho read-only này vì không thuộc scope đã chốt. **Không export/CSV/PDF/download/print workflow** trong lượt US020 này, không kế thừa managed export US021. Nếu bổ sung read audit/export sau này cần quyết định riêng. Lỗi query/audit-read không làm thay dữ liệu.

UI có filter campaign/ngày/hộ, loading/empty/error; Service/JDBC trên worker, clear dữ liệu cũ khi đổi filter/session/close. Một report không có giao dịch hợp lệ sau filter trả SUCCESS với totals0, groups/detail empty và thông báo rõ; lỗi thiếu xác minh khác empty. Không show tổng thành công khi query/validation/integrity lỗi.

### AC cuối cùng — CONFIRMED PO, chưa test implementation

- **US-020-S2-AC01 [CONFIRMED PO]:** Given ADMIN/ACCOUNTANT, campaign/filter hợp lệ và nguồn US010 committed+audit đủ, When xem tổng/nhóm/chi tiết, Then chỉ contributions được tính một lần/UUID, đúng date inclusive/hộ và snapshot; total/count/household invariants khớp, nhiều lần đóng được cộng, retry không tăng, không cộng receipt/credit hoặc thay dữ liệu. Test ngày đầu/cuối, default full campaign và concurrent commit không làm totals/list lệch.
- **US-020-S2-AC02 [CONFIRMED PO]:** Given input sai/thiếu, mã không tồn tại, integrity thiếu/audit thiếu hoặc unsupported cancellation/refund/amendment source, When truy vấn, Then VALIDATION_ERROR/NOT_FOUND/INCOMPLETE_DATA thích hợp và không kết quả partial/0 giả; query lỗi SYSTEM_ERROR an toàn. Test code20/21/case, date pair/invalid/leap/reversed/outside/future, hộ sai, invalid row bị filter che, aggregate lớn hơn max single-row. Không tự sửa nguồn hoặc thêm luồng hủy/hoàn.
- **US-020-S2-AC03 [CONFIRMED PO]:** Given RESIDENT/no session hoặc session/principal/role đổi khi đang đọc, When gọi Service trực tiếp/UI, Then deny trước data access hoặc hủy response cũ, không lộ dữ liệu. ADMIN/ACCOUNTANT được đọc cùng scope, không write/export; test request injection, error redaction, logout/relogin và DB before/after.
- **US-020-S2-AC04 [CONFIRMED PO]:** Given campaign tồn tại, nguồn tin cậy và không giao dịch khớp filter, When xem report, Then count0/amount0/households0 và groups/detail rỗng, empty state; thiếu nguồn xác minh báo lỗi chứ không0. Loading/error rõ, không giữ rows cũ, không chạy JDBC trên FX. QA/PO kiểm độc lập MySQL8 exact SHA sau tích hợp; không coi tài liệu merge là DONE.

Dependency: US010 #62/#64/#63, household US001, Auth/Session US012/013, RBAC US018, audit schema/write contract US019 có trên main111fb3f. US008 chỉ là đối chứng phải loại khỏi contribution, không là nguồn bắt buộc cần extend. Không phụ thuộc US022/US021 gateway/US004 BQT AC12. Ownership WBS: DAO+UI Dev3 2.4.4.2.1/.2.2; Service/integration Dev1 .2.3; QA .3.1; fix Dev1 .3.2; PO .4.1. Contract signature/query/DTO do Lead cùng owner ACK, không thay rule PO; WBS method summarizeCampaign là đề xuất.

## US-021 — Danh sách loại phí cho thuế (Should)

**CONFIRMED PO, 14/12/2026 — D-NEXT-021**, theo ủy quyền “UNLOCK NEXT USER STORIES” trong hội thoại. **Current 16/12/2026: final Lead architecture approval and AC03-R1 baseline decision recorded below; implementation opens on merge of #81, release/navigation still gated.** Không phải chứng nhận pháp lý cho việc gửi dữ liệu tới một cơ quan cụ thể.

### Phạm vi, fields và rule

- ADMIN/ACCOUNTANT xem trước và xuất danh mục; RESIDENT/no session bị từ chối cả UI và Service. Read-only với dữ liệu nghiệp vụ. Không tạo/sửa phí, giá, invoice, payment, contribution hoặc tính/kê khai thuế, thuế suất; không gửi file tự động.
- Input: ngày hiệu lực bắt buộc, ngày lịch hợp lệ trong MySQL DATE 1000-01-01..9999-12-31; mặc định hôm nay Asia/Bangkok. Filter loại BAT_BUOC/DONG_GOP và trạng thái DANG_AP_DUNG/NGUNG_AP_DUNG hoặc ALL; mặc định ALL loại, DANG_AP_DUNG. Giá trị enum khác bị từ chối. Không suy trạng thái danh mục quá khứ: filter trạng thái hiện tại tại lúc truy vấn; ngày chỉ dùng chọn giá.
- Người dùng chọn rõ ít nhất một mã trong kết quả trước xuất, không tự export toàn bộ vì chưa chọn; mã đúng US-005/006 `[A-Z0-9_]{1,20}`, trùng lựa chọn khử trùng, mã mất/ngoài filter thì từ chối toàn yêu cầu, không âm thầm bỏ dòng. Sort mã tăng dần. Preview/list và file lấy cùng snapshot/filter/selection; khi refresh nguồn thay đổi phải xem trước/xác nhận lại, không trộn phiên bản.
- Columns allowlist cố định: maKhoanThu, tenKhoanThu, loai, hinhThuc, trangThaiHienTai, ngayTraCuuGia, donGiaHieuLuc, ngayApDungGia, tinhTrangGia. Nguồn FeeType US-005 và FeeRate US-006; không resident/household/receipt/CCCD/phone/credential hoặc ghi chú tự do. Không dùng soTienMacDinh thay giá.
- BAT_BUOC: chọn giá có ngayApDung lớn nhất <= ngày tra cứu, Decimal chính xác 2 số lẻ theo US-006, không số thực nhị phân. Thiếu giá: donGia/ngayApDung rỗng và tinhTrangGia=CHUA_CO_GIA, vẫn hiển thị/xuất đúng marker, không 0 hoặc fallback. DONG_GOP: hai field giá rỗng, tinhTrangGia=KHONG_AP_DUNG; không giả định mức đóng bắt buộc. Có giá: tinhTrangGia=CO_GIA.
- Xuất CSV UTF-8 với header cố định, ngày ISO yyyy-MM-dd, giá thập phân dấu chấm không phân cách hàng nghìn; escape dấu phẩy/quote/newline đúng CSV; text có nguy cơ formula spreadsheet (=,+,-,@ sau whitespace) phải được vô hiệu hóa khi serialize, không đổi dữ liệu DB. Tạo managed artifact và tải/lưu qua adapter riêng theo AC03-R1; không native PDF/XLSX, email hay API cơ quan thuế.
- Trước export phải nhập người nhận (tên đơn vị thuế, nonblank <=100 Unicode codepoints) và mục đích (nonblank <=255), xem selection và xác nhận. Chỉ là metadata cho người xuất, không xác nhận một cơ quan thật đã cho phép; không đưa metadata tự do vào CSV/audit. Không đặt tên cơ quan/approval giả. Chia sẻ thực tế ngoài ứng dụng theo phê duyệt của đơn vị, không tự động hóa trong US này.
- Audit truy vết actor, loại thao tác, thời điểm, outcome và số dòng; không nội dung CSV/PII/free text/đường dẫn đầy đủ. STARTED durable trước artifact transaction; immutable payload/state và creation SUCCESS commit cùng transaction InnoDB trước gateway visibility. Rollback không bytes; UNKNOWN phải resolve cùng UUID/fingerprint, không giả FAILED/SUCCESS. Download audit riêng, không chứng nhận local save; owner/original-session/RBAC/expiry/revocation guard theo AC03-R1. Không publish bằng arbitrary filesystem path/fallback local writer. Đây là yêu cầu US-021; không mở lại AC US-019 đã DONE. Mapping action/DTO/adapter dưới ownership Dev-2, không giao thêm task Dev-3.
- Invalid input báo lỗi field; không quyền báo DENIED; nguồn/mã mất báo NOT_FOUND; DB/I/O/audit báo lỗi an toàn không SQL/secret. Không có dữ liệu là empty state, không lỗi hoặc báo cáo giá trị 0; không cho xuất khi chưa có dòng chọn. Loading/empty/error rõ, UI worker không chặn FX, không publish response sau dispose/session đổi.

### AC cuối cùng

- **US-021-S2-AC01 [CONFIRMED PO]:** Given ADMIN/ACCOUNTANT, filter/ngày hợp lệ và FeeType/FeeRate fixture, When preview và xác nhận xuất các mã đã chọn, Then chỉ có allowlist/rows đã chọn, giá đúng latest<=date, không fallback, phân biệt thiếu giá/tự nguyện; CSV cùng snapshot và đọc lại khớp, không sửa bảng nghiệp vụ. Test giá đúng ngày, trước/sau giá, thiếu giá, DONG_GOP, trạng thái hiện tại khác ngày tra cứu.
- **US-021-S2-AC02 [CONFIRMED PO]:** Given ngày/enum/code/selection/người nhận/mục đích sai hoặc nguồn thay đổi, When preview/export, Then validation/NOT_FOUND thích hợp, không xuất một phần hoặc dữ liệu cũ; test code20/21, người nhận100/101, mục đích255/256, blank, mã trùng/mất/ngoài filter, đổi dữ liệu giữa preview và xác nhận. Không thay dữ liệu nghiệp vụ.
- **US-021-S2-AC03 [SUPERSEDED BY AC03-R1 on merge of #81, 16/12/2026]:** Historical local-file contract: Given RESIDENT/no session/session đổi hoặc lỗi DB/file/audit, When gọi Service trực tiếp hoặc UI export, Then deny hoặc fail an toàn, audit đúng actor/outcome redacted, không công bố file chưa đủ gate; test audit đầu/cuối lỗi, I/O lỗi, logout/relogin, escaping/formula text, không SQL/PII/secret leak. ADMIN và ACCOUNTANT cùng được phép, các permission khác không thay đổi. Historical #79 FAIL remains unchanged.
- **US-021-S2-AC04 [CONFIRMED PO]:** Given kết quả trống hoặc đang tải/lỗi, When xem danh mục, Then empty/loading/error rõ và không giữ rows cũ hay cho export rỗng; Service/JDBC không chạy FX thread. QA dùng MySQL8 TEST riêng, kiểm DB trước/sau, file và audit, PO nghiệm thu độc lập exact SHA sau tích hợp.

Dependency kỹ thuật tối thiểu: FeeType/Rate US-005/006, trusted backend auth/session/RBAC adapters cho US-012/018, audit US-019 contract và managed store/gateway; thay dependency file writer cục bộ. Không phụ thuộc US-015/016/017 hoặc dữ liệu BQT AC12 US-004. WBS 2.4.5.2.1 DAO, .2.2 UI, .2.3 Service/integration đều Dev-2; .3.1 QA; .3.2 fix Dev-1; .4.1 PO. Giữ workbook/ownership. Không coi baseline approval/merge là test PASS hoặc DONE.

### US021 managed-export AC03-R1 — CONFIRMED, effective on merge of #81 (16/12/2026)

Lead final gate theo chỉ thị “FINAL ARCHITECTURE APPROVAL & AC03-R1 BASELINE #81” ngày16/12/2026: architecture APPROVED, D-ME-01..05 và AC03-R1 CONFIRMED làm contract implementation khi #81 merge. Nguồn reviewed #81 edc92e4, #83 9cd6e3d, #82 1bea0a8. Quyết định chính thức [D-US021-ARCH-APPROVED](../design/sprint2-decision-log.md) và [approved boundary/release gates](../design/us021-managed-export-po-proposal.md) giải quyết restart epoch và exact-byte reservation. Thay thế ACK nguyên tắc15/12; không sửa verdict FAIL#79 và không tạo production acceptance PASS.

**Wording AC03-R1:** Given staff owner/original-login hợp lệ và preview/selection/metadata trong giới hạn; When tạo managed export với UUID/fingerprint; Then artifact immutable, state và creation SUCCESS commit cùng transaction trước gateway visibility, receipt chỉ xác nhận “Đã tạo bản xuất”. Rollback/crash-before-commit không có artifact khả dụng/SUCCESS; commit unknown trả UNKNOWN, giữ UUID để resolve/idempotent retry, không auto-new hoặc false FAILED. Given download, When gateway nhận request, Then kiểm role/owner/original-session/committed+SUCCESS/digest/non-revoked/time<expires_at trước bytes và recheck revocation trong stream; DOWNLOAD_STARTED durable trước bytes, response completion không là local-save proof. Lỗi tải/audit sau gửi không báo thành công giả hoặc đảo nghĩa creation SUCCESS. Given caps1000rows/4194304bytes, quota16MiB actor/256MiB global,1create actor/8global,24h payload TTL/cleanup15min; When boundary/expiry/delete/cleanup/unknown xảy ra, Then đúng rules định lượng, atomic reservation/delete-audit, expiry deny độc lập cleanup, không truncate/purge AuditLog hoặc UUID ledger. Không có raw DB/file bypass, không đổi dữ liệu nghiệp vụ.

[AC03-R1 đầy đủ, ME-T01..13, TF-01..06 và BR deltas](../design/us021-managed-export-po-proposal.md) là normative revision được duyệt. AC01 data/CSV, AC02 input/stale, AC04 UI/no false-success giữ nguyên wording/scope và regression mapping ME-T13; chỉ các BR delivery/audit/session/resource được revision cho managed artifact/gateway/download riêng. Dev-2 được triển khai sau baseline merge; production release/navigation BLOCKED tới TF-01..06 evidence và QA/PO độc lập trên implementation mới. Các test cases production NOT RUN. Không thêm thuế/công nợ hoặc thay WBS.

## US-022 — Phí gửi xe (Could; commitment pending)

**CONFIRMED PO business subset:** prior operator MOTO/CAR/full-month/no-prorate/no-retroactivity and TEST tariffs; current human R1 lifecycle and R2 TEST configuration approvals. **Coding BLOCKED pending Lead C22/M22 contract ACK, capacity/commitment and baseline merge.** Could is not silently promoted.

[Current normative review resolution/BR22/contract/migration/20 scenarios](../design/us022-review-resolution.md) supersedes older unapproved candidate wording only for this US022 synthetic scope. [Original readiness analysis](../design/us022-us023-readiness-candidate.md) retained as history; US023 policy unaffected.

MOTO→GUI_XE_MOTO100000, CAR→GUI_XE_CAR1000000 VNĐ/vehicle/month; configured synthetic rates effective2027-01-01, activation2027-01, never business-logic constants. Before activation preserve legacy; from activation replace exact configured legacy PHI_GUI_XE only; ambiguous/missing mapping/rate/legacy list or both old/new charged=>INCOMPLETE_DATA, rollback whole period. No actual operational tariff, production seed or activation authorized.

Stable canonical identity; raw<=20, ASCII uppercase/remove ASCII space/dot/hyphen, canonical2..20 A-Z/0-9, not legal validation. Half-open membership intervals globally nonoverlapping including future; reuse after end and end=start permitted. ADMIN register/end/transfer/correct, no hard-delete; transfer atomic. Any edit changing plate/type/household eligibility at any issued first-day00:00 Asia/Bangkok cutoff rejected FROZEN_ISSUED_CUTOFF; raw-only correction with unchanged canonical/billed meaning allowed. Full month/no prorate; no invoice retroactivity. Registry/version/UUID/audit atomic; DB canonical key+row locks, not pre-check alone. C22-03 fences registry mutations with ALL applicable issued-cutoff publications, including preactivation/feature-disabled paths while registry writes remain available; unsafe unfenced coexistence blocks mutation admission. Legacy arithmetic is unchanged.

- **US-022-S2-AC01 [CONFIRMED PO business; Lead/commit/merge pending]:** Approved lifecycle/read/preview yields exact globally valid registry and cutoff quantity×configured effective prices through single billing pipeline, exact activation switch and immutable reproducible snapshots;2MOTO+1CAR=1200000 synthetic VNĐ.
- **US-022-S2-AC02 [CONFIRMED PO business; Lead/commit/merge pending]:** Invalid/missing/overlap/frozen/stale/config errors typed safely, null output/no partial writes; conflicting old/new fee config=>INCOMPLETE_DATA whole-period rollback; original unique-period behavior retained.
- **US-022-S2-AC03 [CONFIRMED PO business; Lead/commit/merge pending]:** ADMIN mutations, ADMIN/ACCOUNTANT view/preview, RESIDENT/no session denied; existing BILLING_PERIOD_CREATE unchanged. Trusted session recheck, version/UUID/payload reconciliation and canonical locks prevent concurrent duplicates; common fence covers all applicable publications/issued cutoffs regardless of vehicle fee feature state; safe metadata audit same transaction, error rollback.
- **US-022-S2-AC04 [CONFIRMED PO business; Lead/commit/merge pending]:** Verified zero vehicles=>0/empty, missing registry/history/mapping/rate=>error; off-FX/no stale UI. Independent MySQL8 synthetic tests on exact integrated SHA include old-invoice migration compatibility, source/finance invariance, new line snapshots and concurrency; no docs PASS substitutes.

WBS task dependencies unchanged. Effective DAO/API/Service Dev-1, UI Dev-3, fixes Dev-2. Preferred DAO Dev-2 remains conditional, not effective. Proposed per-vehicle BillingInputs/ChargeMethod/ChargeLine/BillingTx/snapshot extension and additive migration require Lead/owner ACK; no parallel invoice generator, guessed backfill or incompatible rollback. US017 implementation and #98 gates independent.
## US-023 — Thu hộ điện/nước/internet (Could; no commitment/coding approval)

**CONFIRMED PO selected synthetic-demo business scope** per explicit human response in current PR preparation; engineering detail/capacity/commitment/Lead baseline merge pending. [Full obligation/confirmation contract,12 scenarios,WBS/E2E matrix](../design/us023-requirements-draft.md).

Manual single provider-invoice entry, no file/batch. ACCOUNTANT records obligation and separately confirms full actual receipt attestation; ADMIN read-only, RESIDENT/no-session denied. Provider+external invoice number is business unique key; equal payload resolves original/current state, changed payload rejects. Entry never implies money received; one full confirmation only. No partial/overpayment/refund/cancel/bank/settlement. Synthetic-only; keep provider obligations/confirmations separate from internal fee revenue/invoices/receipts and US016 reports. Reuse trusted session/transaction/audit patterns without a new payment subsystem.

- **US-023-S2-AC01 [CONFIRMED PO selected scope; contract/commit/merge pending]:** Valid manual entry creates one UNPAID obligation; explicit full-amount confirmation creates one PAID attestation; exact household/provider/bill/period/amount, no internal fee/report changes.
- **US-023-S2-AC02 [CONFIRMED PO selected scope; contract/commit/merge pending]:** Invalid/missing source/input safe rejection/no write; same provider+bill/payload idempotent, changed payload conflict; no partial/excess/duplicate distinct collection or overwrite of accepted record.
- **US-023-S2-AC03 [CONFIRMED PO selected scope; contract/commit/merge pending]:** ACCOUNTANT-only writes, staff read, no-session/RESIDENT deny; session/version/UUID/locks fence duplicate confirmation, audit failure atomic rollback; no sensitive error/log payload.
- **US-023-S2-AC04 [CONFIRMED PO selected scope; contract/commit/merge pending]:** Verified empty vs source errors distinct, UI off-FX/stale response safe and obligation/payment states explicit. QA/PO exact-SHA/MySQL8 synthetic source/report invariance and unchanged WBS E2E predecessors required.

Human confirms synthetic catalog PWR_DEMO/WATER_DEMO/NET_DEMO; trim invoice surrounding whitespace, preserve case/leading zeros, no alias merging; retain entry-time apartment snapshot after relocation. Positive whole-VND max17integer digits, exact BigDecimal/DECIMAL(19,2), no rounding/overflow; respect stricter existing domain constraints. Field/storage/schema/transaction/UUID/locks/confirmation-isolation engineering contract still requires explicit Lead ACK; never rely on default collation. Existing broad “nhập” flow is manual for this approved scope; no hidden import requirement added. **BLOCKED FOR CODING**, not DONE, no actual Sprint commitment.
