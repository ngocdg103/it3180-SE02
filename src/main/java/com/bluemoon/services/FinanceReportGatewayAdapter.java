package com.bluemoon.services;

import com.bluemoon.views.FinancialReportGateway;
import java.util.List;
import java.util.Objects;

/** Integration-owned mapping between unchanged Dev-2 projection and unchanged Dev-3 UI gateway. */
public final class FinanceReportGatewayAdapter implements FinancialReportGateway {
    private final FinanceReportService service;
    public FinanceReportGatewayAdapter(FinanceReportService service) { this.service = Objects.requireNonNull(service); }
    @Override public Result summarizePeriod(String kyThu) {
        var result = service.summarizePeriod(kyThu);
        var outcome = Outcome.valueOf(result.outcome().name());
        if (outcome != Outcome.SUCCESS) return new Result(outcome, null);
        var source = result.report();
        var rows = source.details().stream().map(row -> new DetailRow(row.invoiceId(), row.householdCode(),
                row.apartmentCode(), row.snapshotArea(), row.snapshotResidentCount(), row.billed(), row.paid(),
                row.signedRemaining(), row.debt(), row.surplus(), row.storedStatus(), row.lastPaidOn())).toList();
        return new Result(outcome, new Report(source.kyThu(), source.asOf(), source.invoiceCount(),
                source.settledInvoiceCount(), source.totalBilled(), source.totalPaid(), source.totalDebt(),
                source.totalSurplus(), source.collectionRatePercent(), rows));
    }
    @Override public PeriodsResult listAvailablePeriods() {
        var result = service.listIssuedPeriods();
        return new PeriodsResult(Outcome.valueOf(result.outcome().name()),
                result.periods() == null ? List.of() : result.periods());
    }
}
