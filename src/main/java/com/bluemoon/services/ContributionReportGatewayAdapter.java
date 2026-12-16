package com.bluemoon.services;

import com.bluemoon.views.ContributionReportGateway;
import java.util.Objects;

/** Maps the agreed UI contract to the authorized service; performs no database reads. */
public final class ContributionReportGatewayAdapter implements ContributionReportGateway {
    private final ContributionReportService service;

    public ContributionReportGatewayAdapter(ContributionReportService service) {
        this.service = Objects.requireNonNull(service);
    }

    @Override public Result summarizeCampaign(Filter filter) {
        var result = service.summarizeCampaign(filter == null ? null : new ContributionReportService.Filter(
                filter.campaignCode(), filter.from(), filter.to(), filter.householdCode()));
        var outcome = Outcome.valueOf(result.outcome().name());
        if (outcome != Outcome.SUCCESS) return new Result(outcome, null);
        var report = result.report();
        return new Result(outcome, new Report(report.campaign(), report.effectiveFrom(), report.effectiveTo(),
                report.householdFilter(), report.asOf(), report.total(), report.count(), report.households().size(),
                report.households().entrySet().stream().map(entry -> new HouseholdGroup(entry.getKey(),
                        entry.getValue().count(), entry.getValue().total())).toList(),
                report.details().stream().map(row -> new DetailRow(row.requestId(), row.campaignCode(),
                        row.householdCode(), row.paidOn(), row.amount())).toList()));
    }
}
