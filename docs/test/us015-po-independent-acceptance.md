# US-015 — Independent PO acceptance, 15/12/2026

**AC01 PASS / AC02 PASS / AC03 PASS / AC04 PASS**, trong phạm vi implementation tích hợp và dữ liệu TEST cô lập. US015 không được đánh dấu DONE, code chưa merge. Không thay AC hoặc source production.

## Baseline và environment

PR76 HEAD expected=actual `8d878b53aebb20f32f0fe6acc58fa9b539531e88`. Fetch #69/#74 và kiểm cả hai ancestor #76 (exit0); không dựng tree trộn branch khác. Main tham chiếu `8b983fdc8c54edefe6c43279bd8b6798655294cc`; dry-merge no conflicts, tree `3249f8de8a4691c152bcc2e1c63888ecf4d50acf`. GitHub kiểm cuối #76 vẫn OPEN Draft, mergeable, HEAD không đổi. Lead vẫn cần review/checks và xem dependency trước merge; dry-tree không thay merge gate.

Đọc SRS US015 AC01..04 CONFIRMED, RTM và verified-residence adapter handoff. Không thay filter/date/age/export scope. MySQL Community **8.4.0**, portable binary, datadir PO mới, loopback33328, mysqlx OFF; user po015/password ngẫu nhiên, grant theo schema. Schema `po015_accept_test`, `po015_integration_test`, `po015_regression_test`, không DB/log Developer hoặc production. Engine evidence ở [engine.txt](evidence/po015/engine.txt). JDK17.0.14+7, Maven3.9.9, JavaFX17.0.18. Server riêng đã shutdown sau chạy.

Fixture PO: 2 hộ/2 tầng, 5 cư dân synthetic có ID riêng, giới tính NAM/NU; đăng ký mới CHUYEN_DEN/TAM_TRU và các sự kiện TAM_VANG/CHUYEN_DI/MAT. Không tạo BASELINE VERIFIED_BQT, verifier hoặc chứng nhận BQT giả. Người thứ6 LEGACY_UNVERIFIED_TEST chỉ để kiểm thiếu lịch sử. Schema/migration lấy nguyên tracked US001/002/003/004; giữ constraints. Dữ liệu được kiểm cấu trúc/key/state qua MySQL8 và replay thực, không phải entry dataset registry được phê duyệt AC11 hay chứng cứ thực địa.

## Test độc lập PO

[Harness PO](probes/PoUs015AcceptanceMySqlIT.java) viết riêng, không kế thừa fixture Developer; ServiceImpl.create → DAO → CurrentVerifiedResidenceSource thật. JavaFX Controller thật cho count/list/filter và incomplete UI; session fixture đi qua SessionContext thực. Kiểm denied-before-DAO bằng counter repository spy riêng chỉ ở case deny; không dùng spy thay happy-path DAO.

| AC | Verdict | Test case và kết quả |
|---|---|---|
| AC01 | PASS | ADMIN/ACCOUNTANT default IDs1,2; hộ POH1→1, tầng2→2, nữ→2; kết hợp hộ+tầng+status TAM_VANG+nam→3. Mỗi trạng thái chọn rõ trả đúng một ID1..5. Count bằng số ID duy nhất trong snapshot. UI count2/list2 rồi bốn filter kết hợp count1/ID3. |
| AC02 | PASS | Nguồn hợp lệ + filter hộ/tầng không khớp trả SUCCESS0/list rỗng. Thêm cư dân chưa có lịch sử trả INCOMPLETE_DATA/null snapshot; UI label “Chưa đủ”, count “—”, list rỗng, không 0 giả. |
| AC03 | PASS | Household không tồn tại/null filter trả VALIDATION_ERROR; tầng31 bị từ chối trước call. Không có write API; kiểm residents5/events8 giữ nguyên sau negative và valid reads. Integration suite bổ sung full dump trước/sau, snapshot concurrency. |
| AC04 | PASS | ADMIN/ACCOUNTANT nhận kết quả thật. RESIDENT và clear session DENIED trước repository access (counter0). Không hồi tố/tuổi/export. Integration suite bổ sung real Auth login, session replacement/logout race, Dashboard module navigation/lifecycle và lỗi an toàn. |

Lượt chuẩn bị fixture PO ban đầu: trùng identity không CCCD và reset DELETE trên append-only history gây 4 ERROR. Đã sửa duy nhất fixture: tên synthetic riêng, TRUNCATE reset trong schema test với FK bật lại trước test, thêm legacy thiếu lịch sử thay vì DELETE sự kiện. Không bỏ constraint, không đổi production hoặc nới assertion. Giữ log ban đầu; final rerun cả4 nhóm PASS.

## Commands và kết quả riêng từng invocation

Env BLUEMOON_MYSQL_TEST=1; BLUEMOON_DB_URL JDBC loopback33328/schema trong results.json, USERNAME/PASSWORD local. Không commit secret. Commands:

```text
mvn -o -Dtest=PoUs015AcceptanceMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ResidentStatisticsServiceMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -o -Dtest=ResidentStatisticsServiceTest,ResidentStatisticsDAOTest,ResidentStatisticsUiTest,ResidentStatisticsModuleTest,RoleBasedAuthorizationServiceTest -Dsurefire.useManifestOnlyJar=false test
```

| Invocation | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| PO initial fixture | 0 | 0 | 4 | 0 |
| Integration MySQL real UI/Service/DAO | 6 | 0 | 0 | 0 |
| Targeted DAO/Service/UI/module/RBAC regression | 142 | 0 | 0 | 0 |
| PO final 4 AC groups | 4 | 0 | 0 | 0 |

[Results SHAs/schemas](evidence/po015/results.json), [PO final log](evidence/po015/po015-final.txt), [integration log](evidence/po015/ResidentStatisticsServiceMySqlIT.txt); XML giữ testcase/outcome, chỉ bỏ process properties chứa env. Các invocation có coverage chồng nhau, không cộng thành số test độc nhất. Không chạy full regression ngoài phạm vi liên quan.

## Legacy/BQT và verdict bàn giao

Không có blocker implementation tái hiện trong phạm vi 4 AC. Integration Developer suite chạy độc lập bởi PO nhưng có fixture giả lập reference BQT-TEST-DOC-01 / kind VERIFIED_BQT: chỉ là test nhánh xử lý evidence, không xác minh tài liệu BQT thật; không dùng để đóng US004 AC12. Happy-path PO riêng không dùng baseline giả này.

Dữ liệu legacy thiếu xác minh là **blocker sử dụng dữ liệu/coverage thực tế**, không tự coi code sai hoặc báo thống kê0. AC02 yêu cầu fail closed đã đạt. Muốn thống kê legacy thực phải có baseline evidence thật qua quy trình US004; không biến synthetic/reference/hash fixture thành phê duyệt BQT. Không dùng report này làm provenance approval US019 AC11. US004 AC12 vẫn BLOCKED.

Đề xuất Lead chấp nhận 4 AC cho implementation ở SHA đã test, review dependency #69/#74/#76, đạt reviews/checks và kiểm lại HEAD/diff/mergeability trước tích hợp. Giữ US015 IN PROGRESS / acceptance PASS trên candidate cho tới merge và các gate hoàn tất; không tự merge, bật production navigation, thay ownership hoặc tuyên bố DONE. Không có issue production mới cần giao sửa. WBS giữ Dev1 DAO/Dev2 UI/Dev3 Service.
