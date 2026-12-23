# BlueMoon — academic demonstration sequence

Use an isolated synthetic TEST/DEMO database and approved fixtures. Check the exact demo build and role accounts before presenting. **No production navigation is authorized**; RG01–RG06 remain OPEN. The sequence below describes what to show in TEST, not a production rollout.

| Step | Demonstration in isolated TEST | Evidence / boundary to say aloud |
|---|---|---|
| 1 | Log in as synthetic ADMIN, ACCOUNTANT and RESIDENT; show Dashboard greeting, session changes and RBAC denials. | Sprint 1 US-012/018 and accepted Sprint 2 US-013; never show a real password or resident account. |
| 2 | Show apartment, household and resident search/profile; edit a permitted resident field and show residence-change history. | Sprint 1 US-001/002/014 and Sprint 2 US-003/004. Demonstrate only authorized synthetic history. |
| 3 | Demonstrate an academic BASELINE migration in the isolated TEST fixture, invalid evidence rejection and unchanged issued invoice snapshot. | US-004 **AC12-R1 synthetic-only**; do not present synthetic data as verified BQT records. Keep the original authentic-data AC12 BLOCKED. |
| 4 | Show fee catalog/effective prices, issue one synthetic monthly billing period, inspect immutable invoice/notice HTML, record a receipt and view debt plus single-period report. | Sprint 1 US-005/006/007/008/009/011 and accepted US-016. The HTML and figures are demo data. |
| 5 | Show voluntary contribution entry and contribution report; show resident statistics with a verified empty case and an incomplete-data error. | Accepted Sprint 2 US-010/020/015. Do not equate missing data with zero residents. |
| 6 | Show only the authorized internal synthetic residence report preview, five-field allowlist and audit metadata; then show TEST-only managed fee catalog export if its isolated gateway is available. | Accepted US-017/019/021 scope. No external transmission or real resident data. Do not display audit payloads with PII. |
| 7 — optional, **only after separate US acceptance** | Vehicle registration/cutoff price example and utility obligation followed by a distinct full-receipt confirmation. | US-022/023 are **currently NOT DONE**. If shown before formal acceptance, label as an unaccepted TEST prototype and do not include in delivered-feature totals. US-023 uses synthetic PWR_DEMO/WATER_DEMO/NET_DEMO providers, manual single-invoice entry, no provider API, bank transfer or settlement. |

## Mandatory Vietnamese disclosure for US-004

> “Dự án chưa có sổ cư dân BQT thực tế được xác thực. Nhóm đánh giá quy trình migration và xác minh BASELINE bằng dữ liệu giả lập có nhãn SYNTHETIC_TEST_ONLY trong môi trường TEST cô lập. Kết quả này chứng minh hành vi phần mềm trong phạm vi kiểm thử, không chứng minh tính xác thực của dữ liệu cư dân ngoài thực tế. Trước khi triển khai production, cần nguồn dữ liệu BQT thật được cấp quyền, verifier tin cậy và kiểm chứng migration trên nguồn thật theo quy trình được phê duyệt. Các gate an toàn và phát hành production RG01–RG06 vẫn OPEN; navigation production vẫn DISABLED. Hệ thống chưa được công bố là production-ready.”

Close with three separate figures: **Sprint 1 11/11**, **committed Sprint 2 10/10**, and **full two-Sprint story baseline 21/23**. State that the remaining two Could stories are active and not yet accepted. The WBS task formula (37/165 at the PR #129 snapshot) is a separate task measure and must not be shown as the US completion percentage. The [final report draft](final-project-closure-draft.md) contains links to the approved scope and acceptance sources.
