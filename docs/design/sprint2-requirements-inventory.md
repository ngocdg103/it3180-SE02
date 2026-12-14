# Sprint 2 — Inventory nguồn và handoff Lead Dev

Ngày kiểm tra: 08/12/2026. Repository `ngocdg103/it3180-SE02`, fetched main `86d84517da2e1aa68bce1f01e99b9b968d014981`. Branch tài liệu `docs/sprint2-requirements-baseline`. Chỉ đọc source và workbook; không chạy test suite, không sửa code/SQL/WBS/tag.

## Nguồn tìm thấy

| Nguồn | Kết quả đọc / giới hạn |
|---|---|
| `SE_02_Implementation_WBS.xlsx` | Dùng đúng bản repo không có `(1)`; SHA-256 `d8441de1c811a272146d5662a769260dd937bf7f48972aef16cc41c544629b7d`; sheet 01 có 86 task Sprint 2; sheet 02 có đủ 12 US; sheet 03 contracts chưa chốt; sheet 04 có DEC-01..14 đã chốt |
| `docs/srs/README.md`, EP01/03/04/06/07 | Chỉ đặc tả 11 US Sprint 1; EP01 có US-001/002, chưa có US-003/004; EP06 có US-012/018, chưa có US-013/019 |
| `docs/design/*` | Handoff/contracts cho Sprint 1, không thấy SDS/SRS/AC hoàn chỉnh cho 12 US Sprint 2; UML/ERD ở docs/diagram là thiết kế tham chiếu, không tự thay thế AC |
| `docs/KNOWN_LIMITATIONS.md`, README, USER_GUIDE | Có backlog dạng mô tả và quyết định hoãn; không phải Product Backlog đầy đủ. Mâu thuẫn US-016/US-022 cần D-US-016, không sửa scope im lặng |
| Chỉ thị PO/Lead đính kèm | Xác nhận 12 US, ownership ba US ưu tiên, gate approval + merge trước Dev-1/3 và quy trình nghiệm thu; không có nội dung phê duyệt các phương án BR mới |

## Nguồn còn thiếu

Không có Product Backlog độc lập, `SE_02-W02-UserStory.xlsx`, `SE_02-W02-Features.xlsx`, `SE_02_2.WBS.xlsx` (WBS sheet 00 dẫn chiếu) trong tracked tree main. Chưa thấy AC gốc cho 12 US Sprint 2, field/role/event matrix US-003/004/019 hoặc biên bản duyệt các quyết định mới. Không lấy status Not Started trong workbook làm kết luận code chưa có trên mọi branch.

## Hiện trạng code đã đối chiếu

- `src/main/java/com/bluemoon/services/ResidentService.java`: chỉ createForHousehold/getHousehold; chưa có update/changeStatus hoặc contract biến động. `ResidentDAO` xử lý tạo/thay chủ hộ và search; không phải bằng chứng US-003/004 đã hoàn thành.
- `database/migrations/us002_residents.sql`: có field cư dân, unique CCCD, unique head, FK household; chưa có trạng thái/ngày kết thúc cư trú hoặc bảng ResidenceChange. Thiết kế mới cần migration/contract sau khi chốt rule.
- `Permission.RESIDENT_PROFILE_UPDATE` hiện có; action audit/backup/restore chưa có permission riêng. Không tự cấp quyền mới từ tên role.
- Main không có ResidenceChange/AuditLog/Backup service; có DebtReport/Billing snapshot của Sprint 1 làm dependency US-016. Sự vắng mặt tên class không thay thế kiểm thử, đây chỉ là inventory source.
- Branch remote `feature/sprint2-search-pagination` có TablePager/HouseholdListController/ResidentSearchController và test/evidence phân trang, chưa thuộc main tại lần fetch. Đây là hạ tầng UI/search, không phải approval BR hoặc hoàn thành 12 US. Không sửa hay merge branch đó trong PR tài liệu.

## Handoff theo ưu tiên

1. Review [SRS/AC US-003/004/019 và 9 US còn lại](../srs/SPRINT2_RequirementsBaseline.md). Ba US ưu tiên có input/actor/flow/exception và ít nhất 3 AC Given–When–Then đề xuất; chốt các dòng D-US tương ứng trước.
2. Review [Decision Log](sprint2-decision-log.md): đủ 12 nhóm quyết định; không có approval giả. [RTM](sprint2-requirements-traceability.md) giữ gate BLOCKED cho tới ký và merge.
3. Đối chiếu [86 task ownership/dependency](sprint2-wbs-ownership.md); giữ đủ PO, Dev-1/2/3, QA và các owner sửa lỗi đúng WBS.
4. Sau Lead approval cụ thể, có thể merge subset US-003/004/019 trước; cập nhật SRS/RTM đúng nội dung đã ký, kiểm tra protection/review/checks, không bypass. Ghi final origin/main SHA sau merge.
5. Handoff Dev-1/2/3 phải gồm final SHA, đường dẫn SRS/AC đã merge, READY US và PENDING US. Hiện chưa có final SHA sau merge vì chưa được Lead phê duyệt; SHA nguồn ở đầu tài liệu không được gọi là SHA bàn giao đã merge.

## Kiểm tra PR tài liệu

Chỉ Markdown trong docs được thay đổi. Kiểm tra đủ 12 US, đủ 86 task đúng row/ID/owner/dependency workbook, link nội bộ, mã AC duy nhất và git diff --check. Không chạy Maven/regression vì không có thay đổi code; required checks GitHub vẫn phải được tôn trọng.


Cập nhật 08/12/2026: PO đã duyệt cả ba gói US-003/004/019 trong hội thoại. SRS/AC ba US đã chuyển CONFIRMED, READY nghiệp vụ; BLOCKED implementation chờ Lead review cập nhật + merge main. Chín US khác vẫn PROPOSED/PENDING; US-016 chưa giải quyết xung đột. Nội dung inventory ở trên ghi nhận thời điểm baseline ban đầu.


## Handoff hiện hành 14/12/2026

Inventory 08/12 phía trên là lịch sử. Xem [handoff nhóm tiếp theo](sprint2-next-us-handoff.md) và trạng thái hiện hành đầu RTM/SRS: US003/019/010/013 DONE theo chỉ đạo Lead, US004 AC12 BLOCKED, US015 IN PROGRESS. US021 CONFIRMED PO chờ Lead merge/contract, US016/017 vẫn PENDING. Không dùng nhận xét source/code cũ để mở lại AC đã được chốt.
