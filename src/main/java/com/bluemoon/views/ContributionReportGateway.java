package com.bluemoon.views;

import com.bluemoon.models.ContributionCampaign;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/**
 * UI-owned US-020 contribution report boundary for Dev-1 Service integration (WBS 2.4.4.2.2 -> 2.4.4.2.3).
 *
 * <p>Production implementations must enforce {@code CONTRIBUTION_VIEW}, validate input, read a
 * single consistent snapshot, re-verify session continuity before returning, and never supply a
 * fake production default.
 */
@FunctionalInterface
public interface ContributionReportGateway {

    record Filter(String campaignCode, LocalDate from, LocalDate to, String householdCode) { }

    enum Outcome { SUCCESS, DENIED, VALIDATION_ERROR, NOT_FOUND, INCOMPLETE_DATA, SYSTEM_ERROR }

    record HouseholdGroup(String householdCode, long transactionCount, BigDecimal totalAmountVnd) {
        public HouseholdGroup {
            if (householdCode == null || householdCode.isBlank() || householdCode.length() > 20
                    || !householdCode.equals(householdCode.strip())) {
                throw new IllegalArgumentException("INVALID_HOUSEHOLD");
            }
            if (transactionCount <= 0L) {
                throw new IllegalArgumentException("INVALID_COUNT");
            }
            totalAmountVnd = requireExactIntegerVnd(totalAmountVnd, true);
        }
    }

    /** PII-free detail row per SRS US-020: excludes payer, note, CCCD, phone, and credentials. */
    record DetailRow(UUID requestId, String campaignCode, String householdCode, LocalDate paidOn, BigDecimal amount) {
        public DetailRow {
            if (requestId == null || campaignCode == null || !campaignCode.matches("[A-Za-z0-9_-]{1,20}")
                    || householdCode == null || householdCode.isBlank() || householdCode.length() > 20
                    || !householdCode.equals(householdCode.strip()) || !isMySqlDate(paidOn)) {
                throw new IllegalArgumentException("INVALID_DETAIL_ROW");
            }
            amount = requireExactIntegerVnd(amount, true);
            if (amount.precision() > 19) {
                throw new IllegalArgumentException("AMOUNT_OVERFLOW");
            }
        }
    }

    record Report(
            ContributionCampaign campaign,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            String householdFilter,
            Instant asOf,
            BigDecimal totalAmountVnd,
            long transactionCount,
            long contributingHouseholdCount,
            List<HouseholdGroup> households,
            List<DetailRow> details) {
        public Report {
            Objects.requireNonNull(campaign, "campaign");
            Objects.requireNonNull(asOf, "asOf");
            if (!isMySqlDate(effectiveFrom) || !isMySqlDate(effectiveTo)
                    || effectiveFrom.isAfter(effectiveTo)
                    || effectiveFrom.isBefore(campaign.startsOn())
                    || effectiveTo.isAfter(campaign.endsOn())) {
                throw new IllegalArgumentException("INVALID_EFFECTIVE_RANGE");
            }
            if (householdFilter != null && (householdFilter.isBlank() || householdFilter.length() > 20
                    || !householdFilter.equals(householdFilter.strip()))) {
                throw new IllegalArgumentException("INVALID_HOUSEHOLD_FILTER");
            }
            totalAmountVnd = requireExactIntegerVnd(totalAmountVnd, false);
            households = List.copyOf(Objects.requireNonNull(households, "households"));
            details = List.copyOf(Objects.requireNonNull(details, "details"));

            var seenIds = new HashSet<UUID>();
            var expectedCounts = new TreeMap<String, Long>();
            var expectedAmounts = new TreeMap<String, BigDecimal>();
            BigDecimal expectedTotal = BigDecimal.ZERO;
            DetailRow previous = null;

            for (DetailRow row : details) {
                Objects.requireNonNull(row, "detail row");
                if (!seenIds.add(row.requestId())
                        || !row.campaignCode().equals(campaign.code())
                        || row.paidOn().isBefore(effectiveFrom)
                        || row.paidOn().isAfter(effectiveTo)
                        || (householdFilter != null && !householdFilter.equals(row.householdCode()))) {
                    throw new IllegalArgumentException("INCONSISTENT_DETAIL");
                }
                if (previous != null) {
                    int cmp = previous.paidOn().compareTo(row.paidOn());
                    if (cmp == 0) {
                        cmp = previous.requestId().toString().compareTo(row.requestId().toString());
                    }
                    if (cmp >= 0) {
                        throw new IllegalArgumentException("UNSORTED_DETAILS");
                    }
                }
                previous = row;
                expectedTotal = expectedTotal.add(row.amount());
                expectedCounts.merge(row.householdCode(), 1L, Long::sum);
                expectedAmounts.merge(row.householdCode(), row.amount(), BigDecimal::add);
            }

            if (transactionCount != details.size()
                    || totalAmountVnd.compareTo(expectedTotal) != 0
                    || contributingHouseholdCount != expectedCounts.size()
                    || households.size() != expectedCounts.size()) {
                throw new IllegalArgumentException("INCONSISTENT_AGGREGATE");
            }

            int idx = 0;
            for (var entry : expectedCounts.entrySet()) {
                HouseholdGroup group = households.get(idx++);
                if (!group.householdCode().equals(entry.getKey())
                        || group.transactionCount() != entry.getValue()
                        || group.totalAmountVnd().compareTo(expectedAmounts.get(entry.getKey())) != 0) {
                    throw new IllegalArgumentException("INCONSISTENT_HOUSEHOLD_GROUPS");
                }
            }
        }
    }

    record Result(Outcome outcome, Report report) {
        public Result {
            Objects.requireNonNull(outcome, "outcome");
            if ((outcome == Outcome.SUCCESS) != (report != null)) {
                throw new IllegalArgumentException("Only SUCCESS carries a non-null report");
            }
        }
    }

    Result summarizeCampaign(Filter filter);

    private static BigDecimal requireExactIntegerVnd(BigDecimal value, boolean strictlyPositive) {
        if (value == null || (strictlyPositive ? value.signum() <= 0 : value.signum() < 0)) {
            throw new IllegalArgumentException("INVALID_AMOUNT");
        }
        try {
            return value.setScale(0, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("INVALID_AMOUNT");
        }
    }

    private static boolean isMySqlDate(LocalDate date) {
        return date != null && date.getYear() >= 1000 && date.getYear() <= 9999;
    }
}
