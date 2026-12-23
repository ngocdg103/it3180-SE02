# CR-024 / US-024 Fee-Rate Announcement UI — TEST/DEMO Evidence

> **DISCLOSURE:** All screenshots in this directory are **TEST/DEMO SYNTHETIC ONLY**, rendered by
> `RateAnnouncementDemoHarnessTest` against mock `FeeRateAnnouncementService` fixtures and fixed clock
> `2026-12-23T05:00:00Z` (`Asia/Ho_Chi_Minh`). No MySQL database, no real resident data, and no live
> backend integration is claimed. `ProductionModules.java` was NOT modified.

## Screenshots (`1200x720`)

| File | Perspective | Demonstrates |
|---|---|---|
| `screenshots/01-staff-announcement-view.png` | `ADMIN` (staff) | Full toolbar (`Tải lại`, `Xem trước bản in`, `Xuất bản in (HTML)`), populated 6-column table, detail pane |
| `screenshots/02-resident-readonly-list.png` | `RESIDENT` (read-only) | Export/preview controls hidden, initial-rate row (`oldRate == null`) displayed as `Áp dụng lần đầu` / `Chưa có (áp dụng lần đầu)` without zero |
| `screenshots/03-announcement-detail-old-new-effective.png` | `RESIDENT` (read-only) | Detail pane showing `Đơn giá trước đó (tại thời điểm công bố)` (`7.000 VNĐ/m²/tháng`), new rate (`8.000 VNĐ/m²/tháng`), delta (`+1.000 VNĐ/m²/tháng (+14,29%)`), future effective date (`01/01/2027 — Sắp áp dụng`), reason, and announcement-only scope disclosure |
| `screenshots/04-staff-printable-html-preview.png` | `ADMIN` (staff) | Printable text preview headed `THÔNG BÁO THAY ĐỔI ĐƠN GIÁ` with internal-publication notice (no email/SMS/read-receipt claim) |

## Checksums

See `SHA256SUMS.txt` (LF line endings). Reproduce with:

```text
mvn -o test "-Dtest=RateAnnouncementDemoHarnessTest" "-Dbluemoon.demo.screenshots=<output-dir>"
```

To launch the interactive TEST/DEMO role switcher locally: run `com.bluemoon.controllers.RateAnnouncementDemoMain` on the test classpath.
