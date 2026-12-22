# Sprint 2 — focused acceptance / release risk register

This register records the US004 scope-revision risks only; it does not close or replace RG01–RG06 or other existing security findings. Authority: [D-US004-AC12-R1-ACADEMIC](final-sprint-acceptance/us004-ac12-r1-academic.md), explicit Owner instruction recorded by PO, not a fabricated BQT approval.

|ID|Risk / actual limitation|Owner / mitigation / closure evidence|Status|
|---|---|---|---|
|R-US004-REAL-SOURCE|No authenticated actual BQT resident register is available in inspected repository evidence; academic fixtures cannot establish real-world authenticity.|PO/operator obtains authorized stakeholder source; Lead/existing Dev-2 DAO/Service owner reviews trusted production verifier; QA/PO verify actual migration under separate production authorization. Preserve original AC12 BLOCKED and RG01. No real PII posted to GitHub.|OPEN — production external dependency|
|R-US004-SYNTHETIC-CLAIM|Synthetic acceptance could be misrepresented as authentic BQT/production readiness.|PO presents mandatory Vietnamese disclosure; all artifacts keep SYNTHETIC_TEST_ONLY labels, no original AC12 PASS. QA negative relabel/guard tests; Lead checks default unavailable verifier and composition. RG01–RG06 OPEN/navigation DISABLED.|OPEN — disclosure/release control retained|
|R-US004-R1-EVIDENCE|Existing suite totals do not prove all revised R1 clauses; old digest is a 64-character test constant, not a register-byte checksum.|QA reconciles R1-T01–13 with exact cases/results, new fixture manifest and targeted uncovered paths; Lead approves revised baseline; PO signs off only after DoD. Existing valid evidence reused with original failures/NOT RUN limits, no blanket full rerun.|OPEN — academic acceptance gate|

US004 remains PARTIAL. Committed denominator10, DONE8 (80%); US022/023 excluded. This documentation does not authorize production execution, change WBS assignments or alter DoD.
