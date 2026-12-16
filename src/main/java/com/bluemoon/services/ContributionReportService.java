package com.bluemoon.services;

import com.bluemoon.models.Contribution;
import com.bluemoon.models.ContributionCampaign;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** US-020 Service-owned proposed boundary; DAO/UI adapters await Dev-3 ACK. */
public interface ContributionReportService {
    record Filter(String campaignCode, LocalDate from, LocalDate to, String householdCode) { }
    enum Outcome { SUCCESS, DENIED, VALIDATION_ERROR, NOT_FOUND, INCOMPLETE_DATA, SYSTEM_ERROR }
    record Group(long count, BigDecimal total) { }
    record Report(ContributionCampaign campaign, BigDecimal total, long count,
                  Map<String, Group> households, List<Contribution> details) {
        public Report {
            Objects.requireNonNull(campaign);
            Objects.requireNonNull(total);
            households = Map.copyOf(households);
            details = List.copyOf(details);
        }
    }
    record Result(Outcome outcome, Report report) {
        public Result {
            Objects.requireNonNull(outcome);
            if ((outcome == Outcome.SUCCESS) != (report != null))
                throw new IllegalArgumentException("Only success carries a report");
        }
    }
    /** All campaign integrity checks precede filtering inside one DAO-owned snapshot. */
    @FunctionalInterface interface Repository {
        Snapshot readSnapshot(Filter filter) throws SQLException, SourceException;
    }
    record Snapshot(ContributionCampaign campaign, List<Contribution> details) {
        public Snapshot { Objects.requireNonNull(campaign); details = List.copyOf(details); }
    }
    enum SourceFailure { NOT_FOUND, INVALID_FILTER, INCOMPLETE_DATA }
    final class SourceException extends Exception {
        private final SourceFailure failure;
        public SourceException(SourceFailure failure) {
            super(Objects.requireNonNull(failure).name());
            this.failure = failure;
        }
        public SourceFailure failure() { return failure; }
    }
    Result summarizeCampaign(Filter filter);
}
