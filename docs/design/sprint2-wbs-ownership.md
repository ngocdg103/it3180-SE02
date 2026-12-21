# Sprint 2 — WBS Ownership & Dependencies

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
| US-017 | 2.4.3.2.2 | Làm giao diện | Dev-1 – Nguyễn Quang Minh | 2.4.3.1.1 | US-017-S2-AC* (PROPOSED) | sheet 01 dòng 152 |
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

## Current US-016 final PO gate — merged92e8d17

[Formal PO acceptance and current WBS/backlog ledger](../verification/us016-po-final-acceptance.md): #99/#102/#103/#101 merged; tree48c574235afc6bc738036647739a683a2cc7b3b2 equals accepted candidate. Lead APPROVE and independent QA ACCEPT238/238 per final handoff. PO targeted Service/contract/adapter/JavaFX30/30 PASS,0FAIL/ERROR/SKIP. AC01–03 PASS within executed scope; AC04 BLOCKED pending PO independent MySQL8 TEST execution. Overall PO BLOCKED, US-016 NOT DONE, navigation disabled. WBS2.4.2.4.1 remains open; ownership/AC unchanged. Navigation activation is separate from AC acceptance, but final release approval and the outstanding PO gate are not waived. This current-state record supersedes historical READY-business and pre-baseline US-016 PENDING labels only; US-013/021 gates remain independent.

## Final US-016 PO sign-off — supersedes prior PO BLOCKED

[Final ACCEPT and evidence](../verification/us016-po-final-acceptance.md): exact merged92e8d17/tree48c5742, independent PO MySQL8.4.0 four cases4/4 PASS,0FAIL/ERROR/SKIP; prior30/30 retained. AC01–04 PASS. WBS2.4.2.4.1 COMPLETE; US-016 DONE according to approved AC after merged code, Lead APPROVE, QA ACCEPT and PO ACCEPT. No open product defect. Navigation remains disabled, separate release approval/wiring required; no requirement/owner change. Workbook historical statuses preserved; this current-state ledger supersedes earlier PO access blockers only. US-013/021 gates independent.
