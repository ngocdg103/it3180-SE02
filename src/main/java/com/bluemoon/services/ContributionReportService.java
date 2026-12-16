package com.bluemoon.services;

import com.bluemoon.dao.ContributionReportRepository.DetailRow;
import com.bluemoon.models.ContributionCampaign;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Read-only US-020 service boundary, with snapshot metadata and PII-free details. */
public interface ContributionReportService {
    record Filter(String campaignCode, LocalDate from, LocalDate to, String householdCode) { }
    enum Outcome { SUCCESS, DENIED, VALIDATION_ERROR, NOT_FOUND, INCOMPLETE_DATA, SYSTEM_ERROR }
    record Group(long count, BigDecimal total) { }
    record Report(ContributionCampaign campaign, BigDecimal total, long count,
                  Map<String, Group> households, List<DetailRow> details,
                  LocalDate effectiveFrom, LocalDate effectiveTo, String householdFilter, Instant asOf) {
        public Report {
            Objects.requireNonNull(campaign);
            Objects.requireNonNull(total);
            households = java.util.Collections.unmodifiableSortedMap(new java.util.TreeMap<>(households));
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
    record Snapshot(ContributionCampaign campaign, List<DetailRow> details,
                    LocalDate effectiveFrom, LocalDate effectiveTo, String householdFilter, Instant asOf) {
        public Snapshot {
            Objects.requireNonNull(campaign); details = List.copyOf(details);
            Objects.requireNonNull(effectiveFrom); Objects.requireNonNull(effectiveTo); Objects.requireNonNull(asOf);
        }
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
