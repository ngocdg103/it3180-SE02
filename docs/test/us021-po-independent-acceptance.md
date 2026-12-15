# US-021 — Independent PO acceptance, 15/12/2026

**REJECT acceptance against the currently CONFIRMED SRS: AC01 PASS / AC02 PASS / AC03 FAIL / AC04 PASS.** Không đánh dấu DONE, không thay code hoặc AC. Một blocker thực sự: baseline và contract handoff khác nhau ở kết quả file khi audit cuối lỗi; cần Lead giải quyết rõ trước acceptance.

## Exact baseline và môi trường

#78 expected=actual `3771ffce9f3c0efae954fbb09c0006a763dc2176`, #75 `d4f7e0d421c8863e0cd3d5116979555a4a96451f` là ancestor (git merge-base exit0). Worktree detached #78 đã chứa cả DAO/UI #75 và Service/export #78, không trộn code branch khác. Main đọc `d9250c9be59294663a77ba9c1b493d7ef1c27da1`. SRS/RTM US021 CONFIRMED từ #73 vẫn giữ rule file chỉ publish sau SUCCESS audit và không để file cuối được công bố khi audit cuối lỗi. Không tự sửa rule trong lần nghiệm thu này.

MySQL Community **8.4.0**, PO datadir mới, loopback33332, mysqlx OFF; credentials ngẫu nhiên mới po015 (tên test user tái sử dụng từ script nhưng tài khoản mới trên server mới), chỉ quyền schema. Schema riêng `po021_accept_test`, `bm_us021svc_po_test`, `bm_us021_po_test`, `po021_regression_test`. Không DB/log Dev-2 hoặc QA, không production/MariaDB. JDK17.0.14+7, Maven3.9.9, JavaFX17.0.18, Windows filesystem. Thư mục CSV PO riêng `.tools/po-exports/<UUID>` trong checkout; mỗi test có journal riêng. MySQL đã shutdown sau chạy.

Lượt đầu offline không resolve JNA5.16.0/CommonsCSV1.13.0: **0 tests thực thi**, không tính PASS/SKIP. Sau tải dependency đúng pom, tạo server/datadir/schema mới và chạy lại toàn bộ dưới đây; không đổi pom. Secret không được commit, XML chỉ bỏ process properties.

## Cases và verdict

| AC | Verdict | Kết quả thực chạy |
|---|---|---|
| AC01 | PASS | Harness PO chạy ADMIN và ACCOUNTANT qua Service/DAO/MySQL thật. Phí có giá10.10 trước ngày,20.20 đúng ngày,30.30 tương lai: preview chọn20.20. Phí bắt buộc thiếu giá CHUA_CO_GIA/null, tự nguyện KHONG_AP_DUNG, không default999. Xuất đúng header9 cột, metadata recipient không vào CSV, STARTED/SUCCESS audit đúng. Regression/parser suite kiểm UTF8, CRLF, RFC4180, decimal/date, Unicode/formula protection, bảng nghiệp vụ không đổi. |
| AC02 | PASS | PO sửa giá sau preview: STALE_PREVIEW, không file; selection thiếu mã NOT_FOUND; empty selection, blank/người nhận101, mục đích256 bị từ chối. DAO/unit bổ sung code20/21, null/date/enum, missing/off-filter/deleted selection và dedup. Không silent refresh/export dữ liệu cũ. |
| AC03 | FAIL theo SRS hiện hành | PO Resident/no-session denied, target tồn tại không overwrite; audit cuối bị IOException: export trả SYSTEM_ERROR (không success giả), **nhưng output.csv đã được publish và vẫn tồn tại**, trái baseline. Integration suite cũng xác nhận hành vi giữ file và reconcile về COMPLETE; đó là expected theo handoff mới, không là PASS cho rule SRS cũ. |
| AC04 | PASS | PO preview filter rỗng trả snapshot rỗng, không cho export selection rỗng. PO tự chạy UI/Service regression37/37 và real UI/MySQL suite8/8, có worker off-FX, loading/error/empty, dispose/session guards; không lấy báo cáo Developer làm bằng chứng thay chạy. |

[Harness PO riêng](probes/PoUs021AcceptanceMySqlIT.java) không kế thừa fixture Developer; happy path dùng FeeCatalogService/DAO/MySQL và audit thật. Fault injection riêng case AC03 dùng CatalogExportAudit thật cho STARTED, ném IOException chỉ tại SUCCESS để mô phỏng lỗi audit cuối. Không thay production. Case này giữ assertion baseline nguyên và FAIL.

## Reproduction blocker

Test: `PoUs021AcceptanceMySqlIT.AC03_finalAuditFailureMustNotPublishPerConfirmedSrs`.

1. ACCOUNTANT tạo Service/journal mới, preview3 dòng synthetic rồi chọn xuất.
2. Audit adapter lưu STARTED thật, chỉ từ chối append SUCCESS.
3. export trả SYSTEM_ERROR, không có SUCCESS audit.
4. `Files.exists(request.target())` là true. Assertion baseline `assertFalse` FAIL.

Log giữ exact failure “Confirmed SRS: no final published CSV when final audit fails ... expected false but was true”. CSV synthetic đã xuất lưu trong [csv-output](evidence/po021/csv-output), không dữ liệu cư dân/BQT. Đã giữ nguyên constraints/schema và không sửa production (`git diff --exit-code HEAD -- src/main database`).

## Commands / kết quả

Env BLUEMOON_MYSQL_TEST=1, BLUEMOON_DB_URL/USERNAME/PASSWORD trỏ schema33332. Suite Service thêm BLUEMOON_CATALOG_SERVICE_TEST_DB=bm_us021svc_po_test; DAO thêm BLUEMOON_CATALOG_TEST_DB=bm_us021_po_test. Mỗi suite schema mới riêng, thư mục file riêng. Commands thực tế sau resolve dependencies:

```text
mvn -Dtest=PoUs021AcceptanceMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -Dtest=FeeCatalogServiceMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -Dtest=FeeCatalogMySqlIT -Dsurefire.useManifestOnlyJar=false test
mvn -Dtest=FeeCatalogTest,FeeCatalogCsvTest,FeeCatalogServiceTest,FeeCatalogUiTest -Dsurefire.useManifestOnlyJar=false test
```

| Run | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|
| PO independent five cases | 4 | 1 | 0 | 0 |
| Service/UI/MySQL/files/audit integration | 8 | 0 | 0 | 0 |
| DAO MySQL | 6 | 0 | 0 | 0 |
| Catalog/CSV/Service/UI regression | 37 | 0 | 0 | 0 |

[Machine-readable SHA/schema/results](evidence/po021/results.json), [engine](evidence/po021/engine.txt), [PO log](evidence/po021/PoUs021AcceptanceMySqlIT.txt), XML theo suite. Không cộng overlap thành số test độc nhất hoặc gọi Developer suite PASS là PO AC03 PASS.

## Yêu cầu Lead chốt, không tự hợp thức hóa AC

SRS #73 hiện ở main yêu cầu SUCCESS trước publish và final audit lỗi không công bố file. Handoff/PR78 lại ghi một “current Lead instruction” đổi thứ tự SUCCESS sau verified publication, giữ final file nếu audit lỗi và reconcile; body PR78 cũng nói supersede proposal cũ. Đã đọc PR78 body/comments: không thấy reference phê duyệt trực tiếp gắn quyết định thay SRS trong comment tại thời điểm đọc. Không phủ nhận instruction Dev-2 nhận ở nơi khác; chỉ không coi một lời tường thuật trong handoff là SRS đã được sửa/phê duyệt.

Lead cần xác nhận nguồn quyết định và đồng bộ baseline/RTM nếu phương án publish-before-SUCCESS/reconciliation thực sự được duyệt. Nếu giữ nguyên rule SRS, implementation phải đáp ứng rule đó trước retest. PO không tự yêu cầu đảo thứ tự audit hoặc xóa file cuối một cách không an toàn; không sửa code/AC để cho PASS. Đây là blocker business/contract consistency, không lỗi giá/CSV/MySQL hoặc false UI success.

Owner integration vẫn Dev-2 2.4.5.2.3; QA .3.1, fix theo WBS Dev-1 .3.2 sau điều phối Lead, PO .4.1. Không giao hai Dev sửa chồng chéo. Đề xuất **REJECT acceptance ở baseline hiện tại**, giữ US021 IN PROGRESS / AC03 FAIL cho đến Lead chốt rule + evidence tham chiếu và retest điều kiện liên quan. Không tự merge #75/#78, không bật production, không tính/kê khai thuế hoặc công nợ, không tuyên bố DONE.
