# US-015 — Independent Functional QA Test Evidence

- **Ngày thực hiện:** 15/12/2026
- **Người thực hiện:** QA – Phạm Gia Kiên (`kitnee`)
- **Repository:** `https://github.com/ngocdg103/it3180-SE02`
- **Verdict tổng thể:** **ACCEPT** *(đủ điều kiện kỹ thuật để Lead xem xét chuyển Ready for review & merge; QA không tự merge, không bật production navigation, không coi dữ liệu TEST/synthetic là bằng chứng BQT thật).*

---

## 1. Baseline & Integration Tree Verified

| Thành phần | PR / Ref | Trạng thái GitHub | HEAD SHA đã xác minh |
|---|---|---|---|
| `origin/main` | `main` | — | `8b983fdc8c54edefe6c43279bd8b6798655294cc` |
| DAO (Dev-1) | PR #69 | `open`, `draft=true`, `mergeable=true`, `clean` | `18e20dd2ff4df15f4ce95f659f7c553e5085c05f` |
| UI (Dev-2) | PR #74 | `open`, `draft=true`, `mergeable=true`, `clean` | `e0379cd97eed659b9bfdf43efb3726801a14aa25` |
| Service/Integration (Dev-3) | PR #76 | `open`, `draft=true`, `mergeable=true`, `clean` | `8d878b53aebb20f32f0fe6acc58fa9b539531e88` |

- **Xác minh quan hệ ancestor:** `origin/main` (`8b983fd`), PR #69 (`18e20dd`), và PR #74 (`e0379cd`) đều là **ancestor** của integration HEAD `8d878b53aebb20f32f0fe6acc58fa9b539531e88`.
- **Diff & phạm vi:** 20 file mới thuần US-015 (`+2534` dòng), `git diff --check origin/main` = **PASS** (exit 0). Không sửa `ProductionModules.java` (production navigation vẫn tắt).
- **Môi trường QA độc lập:** Windows 11 + WSL2 + Docker `mysql8` (**MySQL `8.0.46`**, `utf8mb4` / `utf8mb4_0900_ai_ci`), **JDK `17.0.12`**, **Maven `3.9.9`**, dùng các DB `*_test` tạo mới độc lập (`qa_us015_probe_test`, `qa_us015_test`, `bluemoon_us015_dao_test`, `qa_us015_reg_test`), đã dọn sạch sau khi kiểm thử.

---

## 2. Kết quả theo từng AC (US-015-S2-AC01 – AC04)

| AC | Kết quả | Bằng chứng kiểm thử độc lập |
|---|---|---|
| **AC01** | **PASS** | Đủ 4 bộ lọc (hộ, tầng, trạng thái, giới tính); count luôn bằng số cư dân duy nhất trong list trên cùng snapshot `REPEATABLE READ` + `readOnly=true`; mặc định chỉ lấy `THUONG_TRU`/`TAM_TRU`, trạng thái khác (`TAM_VANG`, `DA_CHUYEN_DI`, `DA_MAT`) phải chọn rõ; correction lịch sử US-004 (`TAM_VANG → CHUYEN_DI`) không nhân đôi cư dân (`defaultCount=4, movedOutCount=1, tamVangCount=0`). |
| **AC02** | **PASS** | Nguồn đã xác minh nhưng không có cư dân khớp filter → `SUCCESS`, `count=0`, list rỗng, không báo lỗi hệ thống; nguồn thiếu xác minh trạng thái/lịch sử → trả `INCOMPLETE_DATA` với `snapshot=null`, không biến thành `count=0` giả. |
| **AC03** | **PASS** | Filter null, hộ không tồn tại (`HK9999`), tầng không tồn tại (`29`), tầng ngoài `[1..30]` → `VALIDATION_ERROR`, không lộ dữ liệu, không ghi bất kỳ dòng dữ liệu nghiệp vụ hay `audit_logs` nào. |
| **AC04** | **PASS** | `ADMIN` & `ACCOUNTANT` đọc thành công; `RESIDENT` hoặc không có session bị `ResidentStatisticsServiceImpl` từ chối (`DENIED`) trước khi chạm DAO/DB (`repoCalls=0`). Logout / đổi session giữa luồng đọc bất đồng bộ bị chặn (`DENIED`, `snapshot=null`); `ResidentStatisticsModule` tự động `close()`, hủy task nền và xóa bảng/count hiển thị. Không có hồi tố, tuổi hay export trong scope. |

---

## 3. Kết quả Independent QA Probe (`QaUs015Probe` trên MySQL `qa_us015_probe_test`)

- `PROBE_RBAC_BEFORE_DB=PASS repoCalls=0`
- `PROBE_RBAC_DENY_REAL=PASS`
- `PROBE_UNVERIFIED_INCOMPLETE_DATA=PASS`
- `PROBE_DEFAULT_AND_EXPLICIT_STATUS=PASS`
- `PROBE_CORRECTION_NO_DUPLICATE=PASS defaultCount=4 movedOutCount=1 tamVangCount=0`
- `PROBE_4_FILTERS_ACCOUNTANT_AND_EMPTY=PASS`
- `PROBE_VALIDATION_AND_READONLY=PASS`
- `PROBE_MIDFLIGHT_LOGOUT_NO_LEAK=PASS`
- `QA_US015_INDEPENDENT_PROBE=ALL_PASS`

---

## 4. Kết quả Automated Test Suites & Regression (143/143 unique tests PASS)

### 4.1 US-015 Suites (39/39 PASS, 0 FAIL, 0 ERROR, 0 SKIP)
| Suite | Run | PASS | FAIL | ERROR | SKIP | DB cô lập |
|---|---:|---:|---:|---:|---:|---|
| `ResidentStatisticsDAOTest` | 3 | 3 | 0 | 0 | 0 | Unit |
| `ResidentStatisticsMySqlIT` (`BLUEMOON_US015_IT_ISOLATED=1`) | 12 | 12 | 0 | 0 | 0 | `bluemoon_us015_dao_test` |
| `ResidentStatisticsServiceTest` | 9 | 9 | 0 | 0 | 0 | Unit |
| `ResidentStatisticsServiceMySqlIT` | 6 | 6 | 0 | 0 | 0 | `qa_us015_test` |
| `ResidentStatisticsUiTest` | 6 | 6 | 0 | 0 | 0 | JavaFX |
| `ResidentStatisticsModuleTest` | 3 | 3 | 0 | 0 | 0 | JavaFX |

### 4.2 Regression US-003 / US-004 / Auth / Navigation (104/104 PASS, 0 FAIL, 0 ERROR, 0 SKIP)
| Suite | Run | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|---:|
| `AuthMySqlIT` | 6 | 6 | 0 | 0 | 0 |
| `ProductionNavigationTest` | 4 | 4 | 0 | 0 | 0 |
| `ResidentUpdateServiceTest` | 40 | 40 | 0 | 0 | 0 |
| `ResidentUpdateMySqlIT` | 9 | 9 | 0 | 0 | 0 |
| `ResidentUpdateIntegratedMySqlIT` | 13 | 13 | 0 | 0 | 0 |
| `ResidentEligibilityMySqlIT` | 16 | 16 | 0 | 0 | 0 |
| `ResidenceSyntheticBoundaryTest` | 3 | 3 | 0 | 0 | 0 |
| `ResidenceMySqlIT` | 13 | 13 | 0 | 0 | 0 |

---

## 5. Issue / Blocker & Khuyến Nghị Merge

- **Lỗi kỹ thuật / regression phát hiện:** **Không có (0 lỗi tái hiện được).**
- **Lưu ý quy trình trước khi merge:**
  - Cả 3 PR `#69`, `#74`, `#76` hiện đang ở trạng thái **Draft** — cần owner chuyển sang **Ready for review** và merge theo thứ tự dependency (`#69 → #74 → #76`, retarget `#76` về `main` sau `#69`).
  - Dữ liệu kiểm thử hoàn toàn là `SYNTHETIC_TEST_ONLY` trên DB `*_test` cô lập, không phải bằng chứng BQT thật; production navigation chưa được bật.
- **Đề xuất QA cho Lead Dev:** **ACCEPT** cho chuỗi PR US-015 (`#69`, `#74`, `#76`) tại integration HEAD `8d878b53aebb20f32f0fe6acc58fa9b539531e88`.
