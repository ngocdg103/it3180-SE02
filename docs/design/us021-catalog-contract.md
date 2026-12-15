# US-021 Dev-2 catalog contract — proposed integration ACK

> P0 AC03 BLOCKED (15/12/2026). The earlier handoff claim that its publish-before-
> audit ordering superseded the confirmed SRS is withdrawn. PO #79 reproduced
> the failure; SRS/AC remain unchanged. Neither ordering nor later reconciliation
> alone proves all required invariants. See the [decision evidence and proposed
> architecture](us021-ac03-publication-decision.md). Text below records the #75
> contract proposal, not approval of the nonconforming #78 implementation.

Lead subsequently selected evaluation of a [managed artifact/gateway prototype](us021-managed-export-prototype.md).
Its atomic DB boundary is executable in TEST only; replacing local-path UX/audit
semantics still needs PO/Lead decision before changing the production interface.

Baseline #73 merged as `8b983fdc8c54edefe6c43279bd8b6798655294cc` on
2026-12-14, reviewed PO head `cc6562e6445ed619db57695a9e62e5f16ececad0`.
SRS US-021 AC01–04 are CONFIRMED; no implementation/QA/PO acceptance is implied.
US-016 stays PENDING; US-017 stays BLOCKED. WBS is unchanged.

## Ownership and increment

WBS workbook sheet01 rows165–167 assigns all three tasks to Dev-2 Nguyễn Hữu
Gia Vinh: DAO `2.4.5.2.1`, UI `.2.2`, Service/integration `.2.3`.
There is no different Service/export owner in this WBS. This increment implements
DAO/query and an isolated injectable UI only. The Service/export lane remains
Dev-2, pending Lead ACK below; it is not reassigned to Dev-1/Dev-3. QA Phạm Gia
Kiên owns `.3.1`, Dev-1 Nguyễn Quang Minh owns fix `.3.2`, PO Đỗ Gia Ngọc `.4.1`.

No new schema/migration is needed. No billing, debt, tax filing/calculation,
resident/BQT data, production menu, audit enum or file writer is changed.

## Source, date and order (implemented)

`FeeCatalogDAO.preview(Filter)` reads current `fee_types` US-005 and
`fee_rates` US-006 using one prepared SELECT in a fresh read-only repeatable-read
transaction, rolled back before close. Snapshot time is the consistent read
created by that SELECT, not the date picker, FX render time or file save time.
No independent per-row DAO calls, locks/current reads, commits or business writes.

- Filter: required MySQL DATE 1000-01-01..9999-12-31; default calendar today
  Asia/Bangkok; kind BAT_BUOC/DONG_GOP/ALL; current status
  DANG_AP_DUNG/NGUNG_AP_DUNG/ALL, default DANG_AP_DUNG. Unknown enums rejected.
- Category status/name/method are current at the query snapshot. Date only
  chooses `MAX(ngay_ap_dung) <= date`; uniqueness `(ma_loai_thu,ngay_ap_dung)`
  prevents ambiguous rates. Sort ASCII uppercase code ascending (`ascii_bin`).
- BAT_BUOC: exact BigDecimal scale2, latest effective price. No price yields
  null amount/date and CHUA_CO_GIA. `so_tien_mac_dinh` is never selected or used.
- DONG_GOP: null amount/date and KHONG_AP_DUNG, even if legacy stray fee_rates
  rows exist. A valid required price yields CO_GIA. No false zero/fallback.
- Only the nine allowlisted fields exist on `FeeCatalog.Row`. Source free notes,
  users, residents, household and receipts are not queried.
- `Snapshot` is immutable, validates distinct sorted codes and filter consistency.
  `select(codes)` requires explicit nonempty selection, validates regex/code20,
  deduplicates/sorts, rejects the entire selection if any code is absent.

`selectedIfUnchanged(trustedPreview,codes)` validates selection before JDBC,
re-reads a complete snapshot for the same filter, rejects a missing selected code
as SelectionNotFoundException, and rejects any projected result change as
StaleCatalogException. It returns exactly the original preview's selected rows.
This conservatively detects changes to unselected rows within the filter too.
It does not claim to detect edit-then-revert or changes to irrelevant columns
outside the report projection. No version schema is invented.

## UI/Service boundary (implemented interface, no Service implementation)

`FeeCatalogGateway.preview(Filter) -> Result<Preview(token,Snapshot)>`

`FeeCatalogGateway.export(ExportRequest(token,codes,Metadata,target)) -> Result<Integer>`

Outcome allowlist: SUCCESS, VALIDATION_ERROR, NOT_FOUND, STALE_PREVIEW, DENIED,
SYSTEM_ERROR. Only success carries data. Metadata requires nonblank recipient
<=100 and purpose <=255 Unicode codepoints. Metadata is displayed for confirmation
only; it is never a CSV column, audit payload or claim of legal authorization.
Export success data is the exact selected row count, not a path or CSV body.

UI captures the login session id, permits ADMIN/ACCOUNTANT, blocks missing
session/RESIDENT, listens for logout/relogin (including the same actor), clears
rows/metadata and discards delayed responses after session change/close. Calls
run off FX; controls disable while loading. Empty/error clears old rows; filter
changes invalidate the preview/selection. Selection starts empty, never ALL by
default. Local date/metadata errors are field-specific. Choosing a path and
confirming metadata/selection happens on FX; cancelled dialogs dispatch nothing.
No production route or default/fake gateway is supplied.

UI guards are not a substitute for Service RBAC. Fixture gateway tests do not
establish direct Service deny-before-access or final file/session safety.

## Service/snapshot proposal — Lead ACK required

1. Add the real implementation under Dev-2 `.2.3`. Check live session and exact
   ADMIN/ACCOUNTANT role before repository access, audit or I/O. Do not reuse
   ADMIN-only backup permissions or widen existing permissions. If adding
   FEE_CATALOG_VIEW/EXPORT permission constants, obtain Lead review of that
   matrix change; no permission changes are made here.
2. Store an opaque random preview token -> immutable snapshot + actor/session id
   in Service-owned memory. Never trust snapshots supplied by callers. Invalidate
   tokens on refresh/logout/dispose and after successful export. No durable PII
   cache, guessed time retention or cross-process/restart token guarantee.
3. Resolve the token, validate metadata/selection/path, then call
   `selectedIfUnchanged` once immediately before staging. Changed source requires
   a new preview and explicit reconfirmation; never silently refresh and export.
4. Freeze the exact selected rows at this revalidation consistent-read boundary.
   Serialize only those rows. Updates committed later belong to a future preview;
   the report remains the confirmed snapshot, not a live query during writing.
   Lead ACK must confirm this cutoff; enforcing no concurrent write until rename
   would require a separate locking/version design, not promised by this DAO.
5. Recheck the same session before staging and atomically with final publish
   authorization, including logout/relogin of the same account. Never adopt the
   next login's actor for an older request. UI close alone cannot revoke a file
   already being generated: Service token invalidation/session synchronization
   must enforce it.

## CSV wire format proposal — Lead ACK before serializer

Header order is fixed by the confirmed baseline:

```text
maKhoanThu,tenKhoanThu,loai,hinhThuc,trangThaiHienTai,ngayTraCuuGia,donGiaHieuLuc,ngayApDungGia,tinhTrangGia
```

Proposed encoding UTF-8 without BOM, CRLF records, RFC4180 double-quote escaping
for comma/quote/CR/LF (quoting all fields is acceptable if chosen consistently).
Dates ISO yyyy-MM-dd; enum wire values use `.name()`, not translated labels.
Prices `BigDecimal.toPlainString()` scale2, dot decimal/no grouping. Null price
and date serialize as empty cells. No metadata, notes, PII or extra columns.

Before CSV escaping, protect text whose first significant character after
whitespace/control/BOM is `=`, `+`, `-`, `@` by prefixing an apostrophe at the
beginning of the cell. Include Unicode whitespace, NBSP, tabs, CR/LF and BOM in
the scanner. Never mutate DB/source objects. Quoting CSV alone is not formula
protection. Apostrophe protection is a proposed representation change, not a
promise that every spreadsheet import preserves arbitrary numeric precision.
QA must parse decimal/date values as strings/exact decimals; Excel may auto-round
large numeric cells even when the CSV bytes are exact.

Serializer test vectors for the integration owner (NOT executed by this increment):

| Input name | Expected decoded CSV cell after protection |
|---|---|
| `Phí 😀` | unchanged Unicode |
| comma, double quote, embedded CR/LF | exact text restored by an RFC4180 parser |
| `=1+1`, `+SUM(1,2)`, `-1+2`, `@SUM(A1)` | leading apostrophe |
| tab/space/NBSP/BOM followed by `=1+1` | apostrophe before all original characters |
| `Phí - thường` | unchanged |
| missing required price | two empty price/date cells + CHUA_CO_GIA |
| voluntary with legacy rate row | two empty cells + KHONG_AP_DUNG |

## Audit/file lifecycle proposal — Lead ACK required, not implemented

Propose new `AuditAction.FEE_CATALOG_EXPORT`, object type FEE_CATALOG, object id
request UUID. Do not reuse NOTICE_EXPORT or change existing US-019 behavior.
Use existing append-only AuditLogDAO with separate durable audit commits.
Allowlist actor/time/action/outcome/request_id/row_count/phase only; no recipient,
purpose, CSV/name/row content, credential or full filesystem path in audit/errors.

Proposed sequence: validate/authorize/token/revalidate -> durable STARTED ->
exclusive private sibling staging file -> write/close/force -> same-session
publish guard -> durable SUCCESS result -> atomic no-replace move to user target
-> only then return SUCCESS. No overwrite in this increment's proposed contract;
existing destination or missing ATOMIC_MOVE fails safely. Temp names are random;
never expose a staging path to another session or leave a final file on a known
write/audit failure. Failure cleanup must remove only files owned by this request.

Important unresolved crash boundary: MySQL commit and filesystem rename are not
one atomic transaction. A crash after SUCCESS audit and before rename can leave
an audited success without a published file; a failed rename after durable
SUCCESS needs an append-only FAILED/phase=PUBLISH record and reconciliation,
never UI success. A private stage must not be exposed as a finished CSV. Lead
must ACK the audit phase/outcome interpretation and recovery mechanism (e.g.
request journal/outbox, no path in audit) before `.2.3`; do not claim exactly-once
publication or copy NoticeExportService's weaker write-before-result behavior.
If safe ownership/recovery cannot be proven, fail closed and do not enable export.
No retention duration, purge flow or automatic delivery is introduced.

## Handoff and remaining gates

Lead ACK: Service token ownership/cutoff, UI attachment/permission mapping,
CSV BOM/record/formula convention, audit action/redaction and atomic publication
with crash reconciliation. These are concrete proposals for review, not invented
ACKs. DAO/UI independent work follows the confirmed data/validation rules above.

Remaining implementation owner: Dev-2 `.2.3` after ACK; coordinate with US-019
audit owner only for reviewed API changes, not new ownership. Then QA `.3.1`,
Dev-1 fix `.3.2`, PO `.4.1` exact-SHA independent acceptance. CSV/file/audit/direct
Service RBAC tests remain to be executed in that lane. No production activation
and no US-021 DONE claim in this PR.
