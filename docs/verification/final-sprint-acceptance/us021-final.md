# US021 formal final PO acceptance — ACCEPT / DONE (approved managed-export Sprint scope)

PO Đỗ Gia Ngọc completes WBS2.4.5.4.1. **AC01 PASS,AC02 PASS,AC03-R1 PASS,AC04 PASS; ME-T01–ME-T13 PASS within approved synthetic TEST scope. US021 DONE for Sprint acceptance, production release/navigation BLOCKED.** Historical #79 local-writer FAIL is retained; approved merged #81 AC03-R1 superseded that behavior, not a retroactive PASS for old implementation.

|AC|Formal verdict / evidence oracle|
|---|---|
|01|PASS: exact allowlisted nine CSV columns/selected fee rows/effective price latest<=date from one read-only snapshot, correct voluntary/missing price treatment; source not mutated. Accepted MySQL/export integration evidence and PO CSV semantic review/test.|
|02|PASS: invalid inputs/missing rates or source-change/stale preview safely refuse, no stale/partial export or extra tax/debt behavior; fixture/business bounds unchanged. QA/regression+tracked source mappings reviewed.|
|03-R1|PASS: committed artifact/state/creationSUCCESS atomic; STARTED intent durable; rollback/UNKNOWN/same-UUID resolve; download audit distinct from user save; owner/original-session/time/revocation guards; quotas/TTL/cleanup preserve audit/ledger; no raw desktop bypass. Reviewed full TEST mappings below; actual installed-production portions remain OPEN RG gates.|
|04|PASS: loading/empty/error and no false save, off-FX I/O, stale/cancel lifecycle; actual manual ME11/13 mapping reviewed via EV01 closure. No new OS ENOSPC or production qualification claimed.|

New PO merged-main `ExportCodecTest#csvIsUtf8NoBomCrlfNineColumnsAndProtectsFormula+strictWireRejectsMalformedCountsTrailingAndOversizeBeforeAllocation`: **2PASS/0FAIL/ERROR/SKIP**, exact CSV UTF8/noBOM/CRLF/nine-column/formula guard and strict bounded wire behavior, not full gateway/MySQL retest. Same JDK17.0.14+7/Maven3.9.9 offline command/time as separate US0133methods. [Case results](evidence/us013-us021-po-targeted.json), [sanitized log](evidence/us013-us021-po-targeted.txt). No new crypto/security weakness analysis or production qualification; functional interoperability/authorization evidence only.

## ME acceptance evidence reconciliation

Normative source [approved managed-export baseline](../../design/us021-managed-export-po-proposal.md), [production implementation case mapping](../us021-production-results.md), actual independent QA/EV01 closure and final handoff below. Tracked implementation results are developer-authored; independent closure/manual/binding artifacts remain separately attributed. Do not sum repeated case executions into unique counts.

|ME|Sprint verdict / reviewed evidence binding|
|---|---|
|01|PASS TEST: me01/me01b real HTTPS/UI+stored artifact, nine columns/prices/CSV consistency and new PO exact codec test; metadata confirms generated artifact, not local save.|
|02|PASS TEST: me02/me04 payload/intent/SUCCESS/authority rollback and source invariance; no visible chunks/SUCCESS on failure.|
|03|PASS TEST: me03/me03b/me19 lost commit reply/request conflict, same UUID/fingerprint and receipt, UNKNOWN not inferred failure.|
|04|PASS TEST: me04/me14 process checkpoints/backend epoch/concurrent UUID/recovery fences; accepted source/runtime evidence preserved, no blanket operational crash claim.|
|05|PASS TEST: me05/me10/me17 ADMIN/ACCOUNTANT original owner vs RESIDENT/forged/foreign/no-session deny, admin revoke without foreign payload access.|
|06|PASS TEST: me01/me06/me16 original-session/relogin/restart/role/status revocation before and between chunks; full binding QA/BLK closure, already-sent bytes not recalled.|
|07|PASS TEST: me07/me15 exact1000/1001row,4MiB/+1,actor16MiB/global256MiB and exact residual byte, reservations not truncation.|
|08|PASS TEST: me08/me14/me19 one actor/eight global admission, bounded actual writes/UNKNOWN reservations/off-FX; no installed-production sizing claim.|
|09|PASS TEST: me09/me18 serverUTC commit+24h expiry independently of cleanup; exact boundary accepted/denied according to clock, bytes charged until deletion.|
|10|PASS TEST: me09/me10 cleanup/owner delete/admin revoke with audit rollback/retry, immutable audit+ledger retained. Production scheduler observation remains RG.|
|11|PASS TEST: me01b/me11/me16 no bytes before durable DOWNLOAD_STARTED, interruption/completion-audit no false delivered/saved; EV01 native cancel/write-denied/existing-file refusal/partial cleanup evidence. Actual disk ENOSPC NOT RUN, not substituted as tested.|
|12|PASS TEST boundary: me05/me12+grants and EV01 live two-process TLS/scoped principals; desktop direct payload writes/reads denied. Actual installed principal/TLS/ACL/secret packaging NOT qualified, remains RG02/03/04.|
|13|PASS TEST: me01/me01b/me13/me17 stale filter/selection/source/relogin/cleanup/read-only business data, EV01 nine-column CRLF/formula/DPI manual mapping; Low UX observations retained backlog.|

This resolves Sprint behavioral criteria only, not TF/RG installed-production release evidence. RG01–06 stay OPEN; partial manual and unsupported platform claims remain exactly disclosed. No tax filing, bank/debt/export scope extension or new field approval.
## Common final merged identity / QA governance and attribution

Inspected main940e3584c42376c788a2de9a9a92d211ace8efa8/treee2379d9b35406a567b7837b81e4a8a22c64d3af8. PR98 approved0060ce45c4413984bda5a4745ac2a53bf505e92a is ancestor via actual merge820741a3ddf8067e25e1a8c8751f7683b5b41da7/treeccd79840bf9460f0dfe9f9cd60b6180cb838c47b, parents US017-integrated96f7dd73 and approved0060ce45. Non-author exact-HEAD approval bbnahihi verified through GitHub reviews; authorized merge completed. Current auth/export/personal-account/TrustedAuthBackend/MySqlTrustedAuthRepository paths exactly match PR98; subsequent820741a3→940e3584 only adds US022 contract Markdown. No assertion that entire current tree equals an older pre-US017 QA tree; source-content compatibility and merged composition are recorded by Lead and protected paths were checked by PO.

Sources: [final merged PO handoff](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7953867613), [formal EV01 CLOSED review](https://github.com/ngocdg103/it3180-SE02/pull/98#pullrequestreview-6458986701), [merge-gate reconciliation](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7953841098), [detailed disposition/history](https://github.com/ngocdg103/it3180-SE02/pull/98#issuecomment-7910316528), tracked combined-security and us021-production-results mappings. EV01 CLOSED means owner-transferred original QA artifacts were accessible and verified by Lead (45package entries/43manifest artifacts); PO reviews the durable verification/excerpts, not falsely claiming raw V: archive access on this host. Published closure and actual non-author approval/merge supersede historical HOLDs. No re-transfer or full QA matrix requested.

Independent QA evidence reused with attribution: controlled sequential20/20 PASS, full binding40/40, slowBCrypt2/2, targeted203/203, prior compatible smoke41/41; reported aggregate325PASS/1historical ERROR is repeated execution history, not unique-case count or fresh PO execution. BLK01/OBS-UNIT-01/TOOL01 CLOSED at reviewed QA/governance level; new PO targeted methods below are additional independent checks, not those QA runs. Existing tracked developer MySQL/export evidence is labelled developer evidence, not relabelled QA.

Historical diagnostics retained: original19PASS/1ERROR OBS-UNIT-02 (HttpConnectTimeoutException/line718,71line log/dumpstream/verbatim JUnit capture) nonblocking; no proven host-contention causality claimed. Original standalone20-run Maven/JUnit and some ephemeral files UNAVAILABLE after disclosed QA cleanup; preserved JSON/console/original failed-run captures are not regenerated replacements. Prior OBS-UNIT-01 synchronization race, old midstream TLS failure, JavaFX timing attempt and Python82 diagnostic remain historical records, not silently counted as clean PASS. No timeout/assertion/seed altered to obtain acceptance.

Retained limits: manual7/8PASS+1PARTIAL-BLOCKED; actual OS ENOSPC NOT RUN; actual MySQL8.4.13 retirement CLI NOT RUN (live CLI8.0.46/8.4.0 only, Java8.4.13 is not CLI). OBS-OS01/02 stay OPEN nonblocking backlog, not fixed; escalate only if new AC/security impact. Required safe I/O/no-false-save semantics have existing native cancel/write-denied/partial cleanup evidence; physical VHD/disk-full is not an extra standalone Sprint AC invented here. Qualification beyond tested environments is not granted.

RG01–RG06 **remain OPEN for production/real-data/release/navigation**: real BQT provenance, installed principals/DEFINER/trigger inventory, actual production TLS hostname/CA, Windows protected installation/ACL, credential retirement/rollback rehearsal, and installed manual/final release/navigation authorization. Sprint PO portion of RG06 is now satisfied for this US, but composite gate is not CLOSED. No real BQT substitute from synthetic fixtures; no production grants/restore/deployment or navigation approval. Existing production-disabled modules verified unchanged. Specific audit purge retention remains pending, preserve/no purge; no new policy invented. No applicable Sprint requirement waived by this distinction.

Required final QA, evidence access, exact merged-identity, authorization and PO business review gates are satisfied within disclosed synthetic TEST Sprint scope. No source or production code changed. Formal Sprint ACCEPT/DONE is separate from all applicable production release gates.