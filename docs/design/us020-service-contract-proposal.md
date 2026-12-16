# US-020 Dev-1 Service boundary — proposed, awaiting Dev-3 ACK

> Historical proposal, superseded by the ACK supplied in the integration assignment
> and the [completed integration handoff](us020-dev1-handoff.md), including actual
> DAO/UI adaptation and MySQL8 E2E evidence. Pending statements below describe #85's
> original state, not current integration status.

Dependency: PR #84, `32bf174099ed1907310c067875302330a9f716e1`.
Scope: WBS 2.4.4.2.3 only. AC01–AC04 CONFIRMED PO read; no AC/WBS changes.

No Dev-3 contract/PR was present in the fetched remote or open PR inventory on
2026-12-16. This is an interface proposal, not a bilateral ACK or takeover of DAO/UI.

Proposed Service `ContributionReportService.summarizeCampaign(Filter)` accepts exact
case-sensitive campaign code, optional paired ISO dates, optional household code.
Outcomes: SUCCESS, DENIED, VALIDATION_ERROR, NOT_FOUND, INCOMPLETE_DATA, SYSTEM_ERROR;
only SUCCESS carries a report. Existing CONTRIBUTION_VIEW permission is reused.

The nested `Repository` is a Service-owned injection port, not a DAO implementation.
Dev-3 may implement it or propose an adapter to their own DAO contract. Exactly one
`readSnapshot(filter)` call must own a read-only consistent transaction across campaign,
household existence, all campaign contributions and SUCCESS audit existence. Verify
the whole campaign before filtering (including unmatched date/household rows). Use
audit EXISTS, never multiply rows via audit joins; no US008 receipt sources. Return
NOT_FOUND for absent campaign/household, INVALID_FILTER for dates outside campaign,
INCOMPLETE_DATA for missing evidence/malformed source. Never infer verified empty
from failed reads. Snapshot contains campaign and matching immutable Contribution
rows; Service derives totals, count and household groups from those same rows.

Money: exact BigDecimal integer VND, aggregate may exceed 19 digits; no rounding.
Session is captured before DAO and checked again on every result, including failures.
No audit writes, SQL or secondary reference queries in Service.

Dev-3 UI gateway can delegate directly or adapt Filter/Result; worker runs off FX,
strict ISO parsing maps invalid dates to validation, clears old data on change/error,
and discards results after filter generation/session/dispose changes. Module must
bind the session id, unsubscribe/clear/cancel on close and remain absent from
ProductionModules pending approval. Exact controller/gateway lifecycle API is still
awaiting Dev-3; production factory/module wiring and MySQL E2E cannot be claimed yet.

Requested ACK: reuse this injection port and DTO, or supply Dev-3 names/signatures,
snapshot/error semantics and lifecycle methods so Dev-1 can adapt without changing
DAO/UI ownership. No merge before Lead baseline gate.
