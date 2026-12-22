# US-023 Shared API Contract Proposal (Design-Only — Resolving `U-Q1..U-Q6`)

- **Status**: **DESIGN-ONLY PROPOSAL** — uncommitted & `BLOCKED FOR CODING`. No production code, no executable migration, no `ProductionModules` activation, no self-merge, no `DONE` claim.
- **Authority**: Merged [PR #111](https://github.com/ngocdg103/it3180-SE02/pull/111) (`977dac188b5daac0011fff4a91ec26fdc8f64dbe`, `docs/design/us023-requirements-draft.md`) and [PR #115](https://github.com/ngocdg103/it3180-SE02/pull/115) (`4b0b2e4b34c5fd27c1b30fc4d2ea58824e02d2ff`, `docs/design/us023-ui-design.md`).
- **Scope**: Proposes concrete Java contracts in `com.bluemoon.{models,services}` (zero JavaFX or JDBC imports) for Lead / Dev-1 / Dev-2 review. Preserves complete isolation from residential billing (`BillingController`), internal receipts (`ReceiptModule` / `phieu_thu`), and US-016 reporting (`FinancialReportController`).

---

## 1. `U-Q1` — `UtilityService` Signatures & Responsibilities

```java
package com.bluemoon.services;

import com.bluemoon.models.*;

public interface UtilityService {
    UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter);
    UtilityResult<UtilityObligationView> getObligation(long obligationId);
    UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest request);
    UtilityResult<UtilityObligationView> confirmFullReceipt(UtilityConfirmFullRequest request);
}
```

- Uses `recordObligation` (not `importBill`) to match owner-approved single manual entry (no batch/file import, no bank/external API).
- **Service owns**: RBAC (`Permission`), coherent original-session capture, validation, canonical trimming/money checks, canonical payload SHA-256 digest (`payload_version = 1`), single-connection transaction lifecycle, and atomic audit insertion.
- **DAO owns**: `REPEATABLE_READ` connection bounds (`<=5s` network/lock-wait timeout), lock ordering (`requestUUID → provider/bill → household link` for create; `requestUUID → obligation` for confirm), `UNIQUE(provider_code, invoice_binary_key)`, `UNIQUE(confirmation.obligation_id)`, `rollbackOnly`, and immutable read projections.
- **UI owns**: mockable `UtilityService` consumption, off-FX `Task` execution, `PendingUtilityMutation` retry, post-success refresh, and stale callback suppression.

---

## 2. `U-Q2` — Provider Code Representation & Validation

```java
public enum UtilityProvider {
    PWR_DEMO("Điện (PWR_DEMO)"),
    WATER_DEMO("Nước (WATER_DEMO)"),
    NET_DEMO("Internet (NET_DEMO)");
}
```

- Closed synthetic allowlist; exact ASCII canonical code (`<= 20` chars).
- **No** aliases, **no** lowercase coercion, **no** auto-insert.
- Any unknown/null/alias code from caller or corrupted DB row fails closed (`VALIDATION_ERROR` or `INCOMPLETE_DATA`, `field = PROVIDER`).

---

## 3. `U-Q3` — Typed Results & Explicit Definitive vs Ambiguous Outcome Classification

```java
public enum UtilityField {
    NONE, REQUEST_ID, PROVIDER, INVOICE_NUMBER, HOUSEHOLD, APARTMENT,
    PERIOD, AMOUNT, OBLIGATION, VERSION, AUDIT, SESSION
}

public record UtilityResult<T>(
        Status status,
        T payload,
        ConflictReason conflictReason,
        UtilityField field) {
    public enum Status {
        SUCCESS, VALIDATION_ERROR, NOT_FOUND, CONFLICT,
        INCOMPLETE_DATA, AUDIT_ERROR, UNKNOWN, SYSTEM_ERROR
    }
    public enum ConflictReason {
        NONE, PAYLOAD_MISMATCH, ALREADY_CONFIRMED, STALE_VERSION, IDEMPOTENCY_PAYLOAD_MISMATCH
    }
}
```

- Invariant: `SUCCESS` iff `payload != null && conflictReason == NONE && field == NONE`; all failures have `payload == null`.

### Outcome Classification for UI `PendingUtilityMutation` (PO `B23-01` Final & US-022 PR #119 Lesson)

Every mutation mints a valid `UUID requestId` in its immutable request DTO **before** the first service invocation. The UI **must** distinguish three classes: (1) authoritative matching `SUCCESS`, (2) definitive rejection with **guaranteed non-commit or rollback**, and (3) ambiguous transaction outcome (default to `UNKNOWN_PENDING`; **never infer rollback solely from a generic error status**):

| Outcome | First Attempt (`pendingMutation == null`) | Retry While `pendingMutation != null` |
|---|---|---|
| Authoritative, well-formed `SUCCESS` (matches pending target/key) | Refresh active list; clear selection | **Clears** `PendingUtilityMutation`, clears selection, **always** refreshes active list |
| Malformed, missing, or unrelated `SUCCESS` (`payload == null`, bad `conflictReason`/`field`, mismatched `obligationId` or key) | **Ambiguous — default to `UNKNOWN_PENDING`**: retain exact `(UUID, DTO)`; lock filters, household selection, and new mutations; surface safe warning | **Retain** exact `(UUID, DTO)`; lock filters, household selection, and new mutations; surface safe warning |
| `VALIDATION_ERROR`, `NOT_FOUND`, `INCOMPLETE_DATA` | **Definitive (pre-admission non-commit)**: keep pending empty; display safe error + `UtilityField` | **Non-authoritative for ambiguous commit**: **retain** exact `(UUID, DTO)` until authoritative reconciliation or session invalidation/`close()` |
| `CONFLICT` (`PAYLOAD_MISMATCH`, `ALREADY_CONFIRMED`, `STALE_VERSION`) | **Definitive (guaranteed non-commit)**: keep pending empty; clear selection on `ALREADY_CONFIRMED`/`STALE_VERSION` | **Non-authoritative** unless explicitly tied to the original request by approved contract: **retain** exact `(UUID, DTO)` |
| `CONFLICT` (`IDEMPOTENCY_PAYLOAD_MISMATCH`) | Keep pending empty; display safe error (only if guaranteed never admitted) | **Retain** exact `(UUID, DTO)`; must NOT unlock new writes or clear unresolved pending state |
| `AUDIT_ERROR`, `SYSTEM_ERROR` | **Ambiguous by default** (enter `UNKNOWN_PENDING`, retain exact `(UUID, DTO)`). May stay definitive **only** if the backend contract explicitly guarantees rollback or non-commit | **Ambiguous / Retryable**: **retain** exact `(UUID, DTO)`; NOT proof of rollback |
| `UNKNOWN`, `null`, unexpected exception (excl. `AccessDeniedException`) | Enter `UNKNOWN_PENDING`; retain exact `(UUID, DTO)`; lock UI; **no Discard button** | **Retain** exact `(UUID, DTO)`; lock filters, household selection, and new mutations; **no Discard button** |
| `AccessDeniedException` / session invalidation / `close()` | Immediately revoke UI access, clear local state (not a rollback claim), suppress late callbacks | Immediately revoke UI access, clear local `PendingUtilityMutation`/table/form (not a rollback claim), suppress late callbacks |

---

## 4. `U-Q4` — Immutable DTO Shapes

```java
public enum UtilityStatus { UNPAID, PAID }

public record UtilityRecordRequest(
        UUID requestId,
        UtilityProvider provider,
        String externalInvoiceNumber, // trimmed surrounding Unicode whitespace; 1..50 code points; case & leading zeros preserved; no internal control chars
        String maHo,                  // non-blank <= 20 chars; apartment snapshot derived by Service
        String period,                // strict YYYY-MM (4-digit year, 01..12)
        BigDecimal amount) { }        // mathematically whole VND 1..99999999999999999; scale 2 (UNNECESSARY)

public record UtilityConfirmFullRequest(
        UUID requestId,
        long obligationId,            // > 0
        long expectedVersion,         // >= 0
        BigDecimal fullAmount) { }    // must equal immutable obligation amount exactly

public record UtilityFullConfirmation(
        long confirmationId,
        long obligationId,
        BigDecimal fullAmount,        // scale 2
        Instant confirmedAt,          // UTC application attestation time (not bank settlement)
        long confirmedByUserId,
        UUID requestId) { }

public record UtilityObligationView(
        long obligationId,
        UtilityProvider provider,
        String externalInvoiceNumber,
        String maHo,
        String entryApartmentCode,    // immutable entry-time snapshot preserved after relocation
        String period,
        BigDecimal amount,            // scale 2
        UtilityStatus status,
        long version,
        Instant createdAt,
        long createdByUserId,
        UtilityFullConfirmation confirmation) { } // null iff UNPAID; non-null iff PAID
```

- **Normalization rules**: `externalInvoiceNumber` removes surrounding Unicode whitespace/space separators (`Character.isWhitespace` / `Character.isSpaceChar`) only; preserves case, internal whitespace, and leading zeros; binary comparison. `amount` rejects `double`/scientific notation, `<= 0`, nonzero fractional VND, and `> 99999999999999999` (`DECIMAL(19,2)`).
- **Idempotency & immutable versioned receipts (PR #124 Rev 4 alignment)**: Server hashes `(payload_version = 1, action_kind, actor_user_id, canonical fields)`. Replay checks `request_id` **before** stale-version checks; `UNKNOWN` reconciliation submits the exact original `(UUID requestId, DTO)` with no client hashing. If `UUID A` creates `UNPAID/v0` and `UUID B` confirms `PAID/v1`, replaying `UUID A` returns the exact original `UNPAID/v0` receipt (`resultStatus`/`resultVersion`), whereas a new `UUID C` with identical business key and canonical payload returns the current `PAID/v1` obligation (PR #124 Rev 4 `D1`/`D2` **CLOSED at design level**, review `#6465382107`).

---

## 5. `U-Q5` — Query Filtering, Ordering, Bounds & Pagination

```java
public record UtilityFilter(
        UtilityProvider provider, // nullable = all approved providers
        String period,            // nullable = all periods; strict YYYY-MM when non-null
        String maHo,              // nullable = all households; non-blank <= 20 when non-null
        UtilityStatus status,     // nullable = both UNPAID and PAID
        int page,                 // >= 0
        int pageSize) { }         // 1..100 (default 50)

public record UtilityPage<T>(
        List<T> items,            // immutable List.copyOf
        int page,
        int pageSize,
        long totalCount,          // >= 0
        boolean hasNext) { }
```

- Deterministic ordering: `period DESC, provider_code ASC, external_invoice_binary_key ASC, obligation_id ASC`.
- All four filters may be `null` for `ACCOUNTANT`/`ADMIN` browsing within bounded `pageSize <= 100`.
- Verified empty query returns `SUCCESS(UtilityPage(List.of(), page, pageSize, 0, false))`; out-of-range empty page returns `items = []` with the **actual** matching `totalCount` from a single consistent snapshot; missing provider/schema/source returns `INCOMPLETE_DATA` (never `0` rows).

---

## 6. `U-Q6` — Proposed `Permission`, `AuditAction` & Coherent Session Capture

### 6.1 `Permission` & `AuditAction`
- `Permission`:
  - `UTILITY_VIEW`: `ACCOUNTANT`, `ADMIN`
  - `UTILITY_OBLIGATION_CREATE`: `ACCOUNTANT` only
  - `UTILITY_FULL_CONFIRM`: `ACCOUNTANT` only
  - `RESIDENT` / missing session: denied before DB/audit I/O (`AccessDeniedException`).
- `AuditAction`:
  - `UTILITY_OBLIGATION_CREATE`, `UTILITY_FULL_CONFIRM`
  - Same JDBC transaction connection; audit failure rolls back obligation/confirmation/ledger atomically.
  - **Final C07 Policy (PO decision [`#124#issuecomment-7961253310`](https://github.com/ngocdg103/it3180-SE02/pull/124#issuecomment-7961253310))**: Preserve existing PR #111 C07 allowlist **unchanged** — `actor_user_id`, `action`, `outcome`, internal references (`request_id`, `obligation_id`, `confirmation_id`), and `count`.
  - **Rejected / NOT authorized**: `provider_code`, `period`, `amount_scale2` (must NOT be added to audit metadata).
  - **Excluded**: external invoice text, resident/household/apartment values, bank/account data, PII, free text.

### 6.2 Coherent Session Capture (US-015 PR #122 Lessons)
- Service captures a single coherent `CapturedSession(Account account, long sessionId)` inside `synchronized (SessionContext.class)` (O(1) in-memory only; zero JDBC/network/listener I/O under lock; no null-principal bypass; rejects `sessionId <= 0L`).
- Final check (and commit admission before JDBC commit) re-verifies the captured `sessionId`, `userId`, `username`, and `role` so **same-account relogin (`g` → `g+1`)** cannot rebind or authorize an old operation.

---

## 7. Contract-to-Scenario Traceability (`UI-U01..UI-U12` & `U01..U20`)

| Contract Element | UI Tests | Approved Scenarios |
|---|---|---|
| `recordObligation`, `UtilityProvider`, `externalInvoiceNumber`, `entryApartmentCode` | `UI-U01`, `UI-U04`, `UI-U10` | `U01`, `U05`, `U13`, `U14`, `U15`, `U19` |
| `confirmFullReceipt`, `UtilityFullConfirmation`, read-only `fullAmount` | `UI-U02`, `UI-U05` | `U02`, `U06`, `U12`, `U16` |
| `CONFLICT` (`PAYLOAD_MISMATCH`, `ALREADY_CONFIRMED`, `STALE_VERSION`) | `UI-U03`, `UI-U06` | `U03`, `U04`, `U07`, `U10`, `U18` |
| First-attempt ambiguous `SYSTEM_ERROR` / `AUDIT_ERROR` / `UNKNOWN` / malformed `SUCCESS` & pending retries (`PendingUtilityMutation`, no Discard) | `UI-U07` | `U08`, `U17`, `U18` |
| `Permission.UTILITY_*` + coherent `CapturedSession` + stale callback suppression | `UI-U08`, `UI-U09` | `U09` |
| `listByProviderPeriodHousehold`, `UtilityFilter`/`UtilityPage`, empty vs `INCOMPLETE_DATA`, `close()` | `UI-U11`, `UI-U12` | `U11`, `U12` |
| DB isolation / upgrade / rollback (backend IT + QA) | *(non-UI)* | `U12`, `U20` |

---

## 8. Decisions Requiring Shared Implementation Owner Approval

1. **Lead (`@NHGVinh`)**: Approve `UtilityService` signatures, definitive-vs-ambiguous first-attempt rollback/non-commit guarantee (`B23-01`), lock ordering (`requestUUID → provider/bill → household link`), and commit-admission seam.
2. **Dev-1 (`@nqminhh-1711`, Technical Contract PR #124 Rev 4 — `1f30920`, Dev-3 `APPROVE` `#6465382107`)**: **`D1`**, **`D2`**, and **`B23-02`** are **CLOSED at design level**. Coordinate wording on whether first-attempt `SYSTEM_ERROR`/`AUDIT_ERROR` guarantees rollback/non-commit (or exposes an explicit certainty signal) before coding activation.
3. **Dev-2 (`@NHGVinh`, Service owner)**: Confirm `UtilityServiceImpl` method contracts, `payload_version = 1` canonical digest, and coherent `CapturedSession` reuse.
4. **PO / QA (`@ngocdg103` / `@kitnee`)**: `UtilityFilter` `pageSize` (`50`/`100`), synthetic fixtures, and **C07 audit policy (`B23-02` — existing allowlist retained; `provider_code`/`period`/`amount_scale2` rejected)** are **decided**. Remaining PO action: re-review PR #115 for **`B23-01` first-attempt closure**.
