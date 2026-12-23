# Sprint 2 — WBS Ownership & Dependencies

## Final story acceptance status — 2026-12-23

Workbook `01 TASK THUC THI` updates only Q112/R112/U112 and Q120/R120/U120 for the two PO acceptance tasks. `02 THEO USER STORY` M26/M27 and `00 HUONG DAN` E9/E10 formulas remain unchanged and may continue to show task-level work in progress; they are not the 23/23 story acceptance count. No other task status is inferred from PO story acceptance.

PO acceptance task 2.2.2.4.1 (US-022, sheet 01 row 112) and 2.2.3.4.1 (US-023, row 120) are complete under the separate [US-022](https://github.com/ngocdg103/it3180-SE02/pull/133#issuecomment-7981675558) and [US-023](https://github.com/ngocdg103/it3180-SE02/pull/134#issuecomment-7981678579) academic decisions. Story-level original Sprint 2 is 12/12 and project baseline 23/23; this does **not** establish completion of every implementation/QA task or all 165 workbook tasks. Preserve all existing owners, planned dates, estimates, dependencies and blank/unavailable actual effort/cost. CR-024/US-024 is outside this original WBS baseline; its approved AC01–AC05 require separate scope tracking and final gates, with Draft backend #135 and UI #136 not merged or DONE. Historical pending text below reflects its original checkpoint.

## Latest US004 / US015 closure readiness — no reassignment

[Owner-approved remediation/readiness record](../verification/final-sprint-acceptance/closure-readiness.md): US004 QA18/18/R1matrix13/13 and US015 corrective22/22 are now available as full Owner-forwarded QA narrative, pending actual raw/probe/checksum publication review. US015 one-time DEC12/13 policy confirmation is COMPLETE; operational evidence/integration/final PO gates remain. US004 observation LOW/test-only follow-up OPEN; no final academic ACCEPT/DONE. QA2.1.2.3.1/2.4.1.3.1 have reported execution milestones, PO2.1.2.4.1/2.4.1.4.1 closure remains pending. Existing owners, effort, dependencies, dates and all workbook values/formulas unchanged; no unsupported Done input or invented effort/date. Retain Dev-3 Service / existing Dev-1 fix-task coordination and Dev-2 US004 DAO/Service. Lead integrates only with actual authority; PO checks final identity and closes each story independently.8/10 remains official.

## Current US004 academic acceptance gate amendment

[D-US004-AC12-R1-ACADEMIC](../verification/final-sprint-acceptance/us004-ac12-r1-academic.md), explicit Owner policy recorded116/7956936783: WBS2.1.2.3.1 QA Phạm Gia Kiên maps #48/#49 synthetic evidence and runs only missing R1 cases;2.1.2.4.1 PO Đỗ Gia Ngọc remains In Progress until Lead-reviewed baseline/QA/PO/DoD. Dev-2 DAO/Service, Dev-3 UI, Dev-1 existing fix ownership unchanged; no new product defect assigned merely from revision. Original authentic AC12 remains production BLOCKED, not PASS; all other accepted ACs retained. Workbook/status formulas/owner/effort/dependencies unchanged in this revision; no story DONE credit or new estimate. This supersedes the academic real-source dependency in earlier closure narrative only. RG01–RG06 remain OPEN, production navigation DISABLED; US015 closure independent.

Nguồn duy nhất: `SE_02_Implementation_WBS.xlsx`, sheet `01 TASK THUC THI`. Giữ nguyên WBS ID, task, owner và dependency; AC là mapping đề xuất tới SRS mới, không khẳng định WBS có nguyên văn AC.

PO – Đỗ Gia Ngọc; Dev-1 – Nguyễn Quang Minh; Dev-2 – Nguyễn Hữu Gia Vinh; Dev-3 – Bùi Bằng Nam; QA – Phạm Gia Kiên.

| US | WBS ID | Task | Owner | Dependency (WBS) | AC tương ứng | Nguồn |
|---|---|---|---|---|---|---|
| US-003 | 2.1.1.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-003-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 85 |
| US-003 | 2.1.1.2.1 | Làm phần lưu và đọc dữ liệu | Dev-2 – Nguyễn Hữu Gia Vinh | 2.1.1.1.1 | US-003-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 86 |
| US-003 | 2.1.1.2.2 | Làm giao diện | Dev-1 – Nguyễn Quang Minh | 2.1.1.1.1 | US-003-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 87 |
| US-003 | 2.1.1.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-1 – Nguyễn Quang Minh | 2.1.1.2.1, 2.1.1.2.2 | US-003-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 88 |
| US-003 | 2.1.1.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.1.1.2.3 | US-003-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 89 |
| US-003 | 2.1.1.3.2 | Sửa lỗi và chạy lại | Dev-3 – Bùi Bằng Nam | 2.1.1.3.1 | US-003-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 90 |
| US-003 | 2.1.1.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.1.1.3.2 | US-003-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 91 |
| US-004 | 2.1.2.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-004-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 92 |
| US-004 | 2.1.2.2.1 | Làm phần lưu và đọc dữ liệu | Dev-2 – Nguyễn Hữu Gia Vinh | 2.1.2.1.1, 2.1.1.2.1 | US-004-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 93 |
| US-004 | 2.1.2.2.2 | Làm giao diện | Dev-3 – Bùi Bằng Nam | 2.1.2.1.1 | US-004-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 94 |
| US-004 | 2.1.2.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.1.2.2.1, 2.1.2.2.2, 2.1.1.2.3 | US-004-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 95 |
| US-004 | 2.1.2.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.1.2.2.3, 2.1.1.3.2 | US-004-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 96 |
| US-004 | 2.1.2.3.2 | Sửa lỗi và chạy lại | Dev-1 – Nguyễn Quang Minh | 2.1.2.3.1 | US-004-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 97 |
| US-004 | 2.1.2.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.1.2.3.2 | US-004-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 98 |
| US-010 | 2.2.1.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-010-S2-AC* (PROPOSED) | sheet 01 dòng 99 |
| US-010 | 2.2.1.2.1 | Làm phần lưu và đọc dữ liệu | Dev-1 – Nguyễn Quang Minh | 2.2.1.1.1 | US-010-S2-AC* (PROPOSED) | sheet 01 dòng 100 |
| US-010 | 2.2.1.2.2 | Làm giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.2.1.1.1 | US-010-S2-AC* (PROPOSED) | sheet 01 dòng 101 |
| US-010 | 2.2.1.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-3 – Bùi Bằng Nam | 2.2.1.2.1, 2.2.1.2.2 | US-010-S2-AC* (PROPOSED) | sheet 01 dòng 102 |
| US-010 | 2.2.1.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.2.1.2.3 | US-010-S2-AC* (PROPOSED) | sheet 01 dòng 103 |
| US-010 | 2.2.1.3.2 | Sửa lỗi và chạy lại | Dev-2 – Nguyễn Hữu Gia Vinh | 2.2.1.3.1 | US-010-S2-AC* (PROPOSED) | sheet 01 dòng 104 |
| US-010 | 2.2.1.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.2.1.3.2 | US-010-S2-AC* (PROPOSED) | sheet 01 dòng 105 |
| US-022 | 2.2.2.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-022-S2-AC* (PROPOSED) | sheet 01 dòng 106 |
| US-022 | 2.2.2.2.1 | Làm phần lưu và đọc dữ liệu | Dev-1 – Nguyễn Quang Minh | 2.2.2.1.1 | US-022-S2-AC* (PROPOSED) | sheet 01 dòng 107 |
| US-022 | 2.2.2.2.2 | Làm giao diện | Dev-3 – Bùi Bằng Nam | 2.2.2.1.1 | US-022-S2-AC* (PROPOSED) | sheet 01 dòng 108 |
| US-022 | 2.2.2.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-1 – Nguyễn Quang Minh | 2.2.2.2.1, 2.2.2.2.2 | US-022-S2-AC* (PROPOSED) | sheet 01 dòng 109 |
| US-022 | 2.2.2.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.2.2.2.3 | US-022-S2-AC* (PROPOSED) | sheet 01 dòng 110 |
| US-022 | 2.2.2.3.2 | Sửa lỗi và chạy lại | Dev-2 – Nguyễn Hữu Gia Vinh | 2.2.2.3.1 | US-022-S2-AC* (PROPOSED) | sheet 01 dòng 111 |
| US-022 | 2.2.2.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.2.2.3.2 | US-022-S2-AC* (PROPOSED) | sheet 01 dòng 112 |
| US-023 | 2.2.3.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 113 |
| US-023 | 2.2.3.2.1 | Làm phần lưu và đọc dữ liệu | Dev-1 – Nguyễn Quang Minh | 2.2.3.1.1 | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 114 |
| US-023 | 2.2.3.2.2 | Làm giao diện | Dev-3 – Bùi Bằng Nam | 2.2.3.1.1 | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 115 |
| US-023 | 2.2.3.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.2.3.2.1, 2.2.3.2.2 | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 116 |
| US-023 | 2.2.3.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.2.3.2.3 | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 117 |
| US-023 | 2.2.3.3.2 | Sửa lỗi và chạy lại | Dev-1 – Nguyễn Quang Minh | 2.2.3.3.1 | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 118 |
| US-023 | 2.2.3.3.3 | Chạy thử các luồng chính | QA – Phạm Gia Kiên | 2.3.1.3.2, 2.1.1.3.2, 2.1.2.3.2, 2.2.1.3.2, 2.4.1.3.2, 2.4.2.3.2, 2.4.3.3.2, 2.3.2.3.2, 2.4.4.3.2, 2.4.5.3.2, 2.2.2.3.2, 2.2.3.3.2 | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 119 |
| US-023 | 2.2.3.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.2.3.3.2, 2.2.3.3.3 | US-023-S2-AC* (PROPOSED) | sheet 01 dòng 120 |
| US-013 | 2.3.1.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-013-S2-AC* (PROPOSED) | sheet 01 dòng 121 |
| US-013 | 2.3.1.2.1 | Làm phần lưu và đọc dữ liệu | Dev-2 – Nguyễn Hữu Gia Vinh | 2.3.1.1.1 | US-013-S2-AC* (PROPOSED) | sheet 01 dòng 122 |
| US-013 | 2.3.1.2.2 | Làm giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.3.1.1.1 | US-013-S2-AC* (PROPOSED) | sheet 01 dòng 123 |
| US-013 | 2.3.1.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-3 – Bùi Bằng Nam | 2.3.1.2.1, 2.3.1.2.2 | US-013-S2-AC* (PROPOSED) | sheet 01 dòng 124 |
| US-013 | 2.3.1.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.3.1.2.3 | US-013-S2-AC* (PROPOSED) | sheet 01 dòng 125 |
| US-013 | 2.3.1.3.2 | Sửa lỗi và chạy lại | Dev-1 – Nguyễn Quang Minh | 2.3.1.3.1 | US-013-S2-AC* (PROPOSED) | sheet 01 dòng 126 |
| US-013 | 2.3.1.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.3.1.3.2 | US-013-S2-AC* (PROPOSED) | sheet 01 dòng 127 |
| US-019 | 2.3.2.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 128 |
| US-019 | 2.3.2.2.1 | Làm phần lưu và đọc dữ liệu | Dev-3 – Bùi Bằng Nam | 2.3.2.1.1 | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 129 |
| US-019 | 2.3.2.2.2 | Làm giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.3.2.1.1 | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 130 |
| US-019 | 2.3.2.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-3 – Bùi Bằng Nam | 2.3.2.2.1, 2.3.2.2.2 | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 131 |
| US-019 | 2.3.2.2.4 | Thử sao lưu và khôi phục dữ liệu | Dev-3 – Bùi Bằng Nam | 2.3.2.2.1 | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 132 |
| US-019 | 2.3.2.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.3.2.2.3, 2.3.2.2.4 | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 133 |
| US-019 | 2.3.2.3.2 | Sửa lỗi và chạy lại | Dev-2 – Nguyễn Hữu Gia Vinh | 2.3.2.3.1 | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 134 |
| US-019 | 2.3.2.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.3.2.3.2 | US-019-S2-AC* (CONFIRMED PO; chờ Lead/merge) | sheet 01 dòng 135 |
| US-015 | 2.4.1.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-015-S2-AC* (PROPOSED) | sheet 01 dòng 136 |
| US-015 | 2.4.1.2.1 | Làm phần lưu và đọc dữ liệu | Dev-1 – Nguyễn Quang Minh | 2.4.1.1.1, 2.1.1.2.1, 2.1.2.2.1 | US-015-S2-AC* (PROPOSED) | sheet 01 dòng 137 |
| US-015 | 2.4.1.2.2 | Làm giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.4.1.1.1 | US-015-S2-AC* (PROPOSED) | sheet 01 dòng 138 |
| US-015 | 2.4.1.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-3 – Bùi Bằng Nam | 2.4.1.2.1, 2.4.1.2.2, 2.1.1.2.3, 2.1.2.2.3 | US-015-S2-AC* (PROPOSED) | sheet 01 dòng 139 |
| US-015 | 2.4.1.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.4.1.2.3, 2.1.1.3.2, 2.1.2.3.2 | US-015-S2-AC* (PROPOSED) | sheet 01 dòng 140 |
| US-015 | 2.4.1.3.2 | Sửa lỗi và chạy lại | Dev-1 – Nguyễn Quang Minh | 2.4.1.3.1 | US-015-S2-AC* (PROPOSED) | sheet 01 dòng 141 |
| US-015 | 2.4.1.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.4.1.3.2 | US-015-S2-AC* (PROPOSED) | sheet 01 dòng 142 |
| US-016 | 2.4.2.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-016-S2-AC* (PROPOSED) | sheet 01 dòng 143 |
| US-016 | 2.4.2.2.1 | Làm phần lưu và đọc dữ liệu | Dev-2 – Nguyễn Hữu Gia Vinh | 2.4.2.1.1 | US-016-S2-AC* (PROPOSED) | sheet 01 dòng 144 |
| US-016 | 2.4.2.2.2 | Làm giao diện | Dev-3 – Bùi Bằng Nam | 2.4.2.1.1 | US-016-S2-AC* (PROPOSED) | sheet 01 dòng 145 |
| US-016 | 2.4.2.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-1 – Nguyễn Quang Minh | 2.4.2.2.1, 2.4.2.2.2 | US-016-S2-AC* (PROPOSED) | sheet 01 dòng 146 |
| US-016 | 2.4.2.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.4.2.2.3 | US-016-S2-AC* (PROPOSED) | sheet 01 dòng 147 |
| US-016 | 2.4.2.3.2 | Sửa lỗi và chạy lại | Dev-3 – Bùi Bằng Nam | 2.4.2.3.1 | US-016-S2-AC* (PROPOSED) | sheet 01 dòng 148 |
| US-016 | 2.4.2.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.4.2.3.2 | US-016-S2-AC* (PROPOSED) | sheet 01 dòng 149 |
| US-017 | 2.4.3.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 150 |
| US-017 | 2.4.3.2.1 | Làm phần lưu và đọc dữ liệu | Dev-2 – Nguyễn Hữu Gia Vinh | 2.4.3.1.1, 2.1.1.2.1, 2.1.2.2.1 | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 151 |
| US-017 | 2.4.3.2.2 | Làm giao diện | Dev-3 – Bùi Bằng Nam | 2.4.3.1.1 | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 152 |
| US-017 | 2.4.3.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-1 – Nguyễn Quang Minh | 2.4.3.2.1, 2.4.3.2.2, 2.1.1.2.3, 2.1.2.2.3 | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 153 |
| US-017 | 2.4.3.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.4.3.2.3, 2.1.1.3.2, 2.1.2.3.2 | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 154 |
| US-017 | 2.4.3.3.2 | Sửa lỗi và chạy lại | Dev-1 – Nguyễn Quang Minh | 2.4.3.3.1 | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 155 |
| US-017 | 2.4.3.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.4.3.3.2 | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 156 |
| US-020 | 2.4.4.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-020-S2-AC* (PROPOSED) | sheet 01 dòng 157 |
| US-020 | 2.4.4.2.1 | Làm phần lưu và đọc dữ liệu | Dev-3 – Bùi Bằng Nam | 2.4.4.1.1, 2.2.1.2.1 | US-020-S2-AC* (PROPOSED) | sheet 01 dòng 158 |
| US-020 | 2.4.4.2.2 | Làm giao diện | Dev-3 – Bùi Bằng Nam | 2.4.4.1.1 | US-020-S2-AC* (PROPOSED) | sheet 01 dòng 159 |
| US-020 | 2.4.4.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-1 – Nguyễn Quang Minh | 2.4.4.2.1, 2.4.4.2.2, 2.2.1.2.3 | US-020-S2-AC* (PROPOSED) | sheet 01 dòng 160 |
| US-020 | 2.4.4.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.4.4.2.3, 2.2.1.3.2 | US-020-S2-AC* (PROPOSED) | sheet 01 dòng 161 |
| US-020 | 2.4.4.3.2 | Sửa lỗi và chạy lại | Dev-1 – Nguyễn Quang Minh | 2.4.4.3.1 | US-020-S2-AC* (PROPOSED) | sheet 01 dòng 162 |
| US-020 | 2.4.4.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.4.4.3.2 | US-020-S2-AC* (PROPOSED) | sheet 01 dòng 163 |
| US-021 | 2.4.5.1.1 | Chốt thông tin và quy tắc | PO/SM – Đỗ Gia Ngọc | — | US-021-S2-AC* (PROPOSED) | sheet 01 dòng 164 |
| US-021 | 2.4.5.2.1 | Làm phần lưu và đọc dữ liệu | Dev-2 – Nguyễn Hữu Gia Vinh | 2.4.5.1.1 | US-021-S2-AC* (PROPOSED) | sheet 01 dòng 165 |
| US-021 | 2.4.5.2.2 | Làm giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.4.5.1.1 | US-021-S2-AC* (PROPOSED) | sheet 01 dòng 166 |
| US-021 | 2.4.5.2.3 | Xử lý nghiệp vụ và ghép giao diện | Dev-2 – Nguyễn Hữu Gia Vinh | 2.4.5.2.1, 2.4.5.2.2 | US-021-S2-AC* (PROPOSED) | sheet 01 dòng 167 |
| US-021 | 2.4.5.3.1 | Kiểm thử chức năng | QA – Phạm Gia Kiên | 2.4.5.2.3 | US-021-S2-AC* (PROPOSED) | sheet 01 dòng 168 |
| US-021 | 2.4.5.3.2 | Sửa lỗi và chạy lại | Dev-1 – Nguyễn Quang Minh | 2.4.5.3.1 | US-021-S2-AC* (PROPOSED) | sheet 01 dòng 169 |
| US-021 | 2.4.5.4.1 | Kiểm tra theo tiêu chí chấp nhận | PO/SM – Đỗ Gia Ngọc | 2.4.5.3.2 | US-021-S2-AC* (PROPOSED) | sheet 01 dòng 170 |

Xác nhận: US-003 DAO Dev-2, UI/Service Dev-1; US-004 DAO/Service Dev-2, UI Dev-3; US-019 AuditLog DAO/Service và backup/restore Dev-3, UI Audit Log Dev-2. Các task sửa lỗi giữ đúng owner WBS, không chuyển sang owner tầng mặc định.

Gate bổ sung của Lead áp dụng ngoài dependency gốc: Dev-1/Dev-3 phải đợi approval + merge SRS/AC liên quan. Không sửa cột dependency trong workbook.


## D-US017-FINAL — operator-approved synthetic demo baseline

PO Đỗ Gia Ngọc records the human instruction FINALIZE US-017 REQUIREMENTS BASELINE PR #106: simulated ward police / residence management department, BM-US017-DEMO-001, residence verification/reporting; ADMIN, explicit households/statuses, preview, exact5fields. [Full matrix/AC/12cases/contracts](us017-requirements-draft.md). CONFIRMED PO synthetic scope only, no actual legal authority/disclosure. Internal HTML selected from SRS-supported formats; no CSV or new gateway. Lead ACK required for controlled internal render/temp lifecycle, audit/source/session fencing and1000rows/4MiB safety limits before baseline merge/coding. No added PII DB copy, metadata audit under existing retention/no purge. Business READY for Lead review; coding BLOCKED pending engineering ACK+merge. WBS2.4.3 unchanged; US013/021 gates independent. Earlier pending receiver/format paragraphs are historical and superseded only for this bounded synthetic scope.


## US022 R1/R2 approved; R3/C1 re-review; US017 UI ownership amendment

[Resolution matrix/BR22/C22/M22/20scenarios](us022-review-resolution.md), source [Lead REQUEST CHANGES](https://github.com/ngocdg103/it3180-SE02/pull/108#issuecomment-7911164865) plus explicit human R1/R2 approvals in this session. R1 globally nonoverlapping/reusable canonical plate intervals, atomic transfer and issued-cutoff freeze CONFIRMED PO. R2 TEST/DEMO GUI_XE_MOTO100000/GUI_XE_CAR1000000 effective2027-01-01, activation2027-01, exact PHI_GUI_XE replacement with INCOMPLETE_DATA whole rollback on conflict CONFIRMED PO. SRS four business AC updated, additive shared contract/migration proposed for Lead ACK; capacity/commitment NOT confirmed. US017 UI2.4.3.2.2 now Dev-3, prior Dev-1 retained as history; Service/API stays Dev-1. Workbook01F152/G152 +03G21 updated, only3values; all other values/formulas preserved. US022 DAO workbookF107/G107 stays Dev-1 until explicit capacity activation to preferred Dev-2. No simultaneous Dev-2 US022 DAO/US023 Service. READY FOR LEAD RE-REVIEW; coding BLOCKED, no deadline/hours fabricated; US016/#98 untouched.

## Committed closure status reconciliation — US004 / US015

No ownership/dependency/effort change. [Exact closure reports](../verification/sprint2-acceptance-ledger.md): US004 WBS2.1.2.1.1/.2.1/.2.2/.2.3 existing requirements/merged implementation Done; .3.1 QA and .4.1 PO In Progress because AC12 external BQT/trusted-verifier evidence remains blocked. This does not certify real-data deployment or mark all ACs complete. Existing fix .3.2 retained without inventing a new bug or declaring its completion.

US015 initial requirements/DAO/UI/Service increments were merged69/74/76; current #76 Service has confirmed session race and REQUEST CHANGES6462986158. DAO69 APPROVE6462980084 and UI74 APPROVE6462956796 are retrospective independent dispositions, not historical pre-merge approvals. Service owner Dev-3 and Lead coordinate corrective scope with existing Dev-1 fix-task2.4.1.3.2 responsibility; no owner transfer or overlapping edits inferred. QA2.4.1.3.1 Phạm Gia Kiên must independently verify exact fix; final engineering approval, DEC-12/13 governance remediation and updated PO2.4.1.4.1 acceptance remain required. Historical QA/PO evidence retained. Workbook unchanged in this status-only correction: prior initial-merge Done inputs are historical, not Service correction/acceptance gates met. Story remains BLOCKED,8/10 DONE; US004 AC12-R1 remains separate, RG01–RG06/nav/US022 governance preserved.

## Final PO acceptance US017 / US013 / US021 and committed denominator

Authority: owner's “FINAL SPRINT ACCEPTANCE” instruction plus explicit confirmation in-session of10committedUS003/004/010/013/015/016/017/019/020/021. [Separate final reports/evidence](../verification/sprint2-acceptance-ledger.md): US017AC01–04/T01–12 ACCEPT, US013AC01–04 ACCEPT, US021AC01/02/AC03-R1/04+ME01–13 ACCEPT within disclosed synthetic TEST Sprint scope, merged940e3584/treee2379d9b. WBS2.4.3.4.1/2.3.1.4.1/2.4.5.4.1 COMPLETE; PO owner unchanged. Evidence sources/QA vs PO counts and historical errors/NOTRUN explicitly retained. RG01–06 production gates remain OPEN/nav disabled; no purge/real-data/deployment approval. Current ledger8DONE/10committed=80%, no partial credit, no inference of US015DONE;022/023 excluded from the original10-story acceptance denominator; US022 implementation and Dev-2 VehicleDAO/test assignment ACTIVE under [formal activation112/7955244747](https://github.com/ngocdg103/it3180-SE02/pull/112#issuecomment-7955244747), not DONE; US023 remains uncommitted/BLOCKED. This acceptance PR itself grants no new activation. Earlier conditional/hold wording is historical and superseded by that activation; workbook ownership/effort/dependencies/formulas are not edited by this correction. Older pending PO/merge labels superseded for these finalized increments only, not reopened requirements or erased diagnostics. Workbook updates21 completed task-status inputs across these3US; original3story-status formulas recalculate toDone, unchanged. No effort/date/cost/owner/dependency changes; nonblocking backlog observations not closed.
# Final WBS acceptance status — 2026-12-23 (+07:00)

PO tasks 2.1.2.4.1 (US-004 academic AC12-R1 only) and 2.4.1.4.1 (US-015) are COMPLETE under separate [US-004](https://github.com/ngocdg103/it3180-SE02/pull/123#issuecomment-7962780162) and [US-015](https://github.com/ngocdg103/it3180-SE02/pull/122#issuecomment-7962769914) sign-offs. QA evidence #126 is merged; original authentic BQT AC12 stays BLOCKED for production. This status note does not change WBS owner, effort, date, formula or dependency cells. Full original 12-story WBS retains Could US-022/023 as active implementation targets; official committed Sprint subset is10/10 DONE, full12-story scope10/12. Owner authorized US-023 coding against approved PR #124 Rev5 and UI #115; implementation/merge/DONE remain separate. Older rows below are historical snapshots where superseded by these actual decisions.

Workbook sync: Q96:Q98/Q140:Q142 Done with PO acceptance links in R98/R142 and actual acceptance dates in U98/U142; Q106 Done/Q107:Q109 In Progress for US-022 and Q113 Done for approved US-023 requirements. M8/M19 formulas yield Done; M26/M27 yield In Progress. `00 HUONG DAN` E9/E10 recalculate to37/165 tasks=22.42%, distinct from story counts. No owner, estimated effort/cost, planned date, task dependency, formula or range changed. Actual effort/cost is unavailable and remains blank/original.

Q97 is Done for the completed Sprint acceptance defect-fix gate; it does not close the separately tracked LOW test-bootstrap observation OBS-HARNESS-US004-01. Q141 is Done for corrective #122 and its verified QA. Workbook `02 THEO USER STORY` still contains both Could stories. The workbook has no native charts to modify; its existing sheet structure, formulas and formatting were preserved during a scoped value edit and reopened verification.
