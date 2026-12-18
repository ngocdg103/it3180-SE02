package com.bluemoon.views;

import com.bluemoon.models.ChargeStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * UI-owned US-016 single-period financial report boundary for Dev-1 Service integration
 * (WBS 2.4.2.2.2 -> 2.4.2.2.3), aligned with the {@code FinanceReportService} proposal.
 *
 * <p>Production implementations must enforce {@code DEBT_REPORT_VIEW}, validate strict
 * {@code YYYY-MM} without normalization or latest-period fallback, read a single consistent
 * snapshot, re-verify session continuity before returning, and never supply a fake production
 * default.
 */
@FunctionalInterface
public interface FinancialReportGateway {

    Pattern STRICT_PERIOD_PATTERN = Pattern.compile("([1-9][0-9]{3})-(0[1-9]|1[0-2])");
    BigDecimal ZERO_RATE = new BigDecimal("0.00");

    enum Outcome { SUCCESS, VALIDATION_ERROR, DENIED, NOT_FOUND, INCOMPLETE_DATA, BUSY, SYSTEM_ERROR }

    static boolean isValidPeriod(String kyThu) {
        return kyThu != null && STRICT_PERIOD_PATTERN.matcher(kyThu).matches();
    }

    static String requireStrictPeriod(String kyThu) {
        if (!isValidPeriod(kyThu)) {
            throw new IllegalArgumentException("INVALID_PERIOD");
        }
        return kyThu;
    }

    /**
     * PII-free single-period invoice detail row (12 fields per US-016 SRS baseline):
     * excludes owner name, payer, note, CCCD, phone, and credentials.
     */
    record DetailRow(
            String invoiceId,
            String householdCode,
            String apartmentCode,
            BigDecimal snapshotArea,
            int snapshotResidentCount,
            BigDecimal billed,
            BigDecimal paid,
            BigDecimal signedRemaining,
            BigDecimal debt,
            BigDecimal surplus,
            ChargeStatus storedStatus,
            LocalDate lastPaidOn) {

        public DetailRow {
            invoiceId = requireCode(invoiceId, 64, "INVALID_INVOICE_ID");
            householdCode = requireCode(householdCode, 20, "INVALID_HOUSEHOLD_CODE");
            apartmentCode = requireCode(apartmentCode, 20, "INVALID_APARTMENT_CODE");
            if (snapshotArea == null || snapshotArea.signum() < 0) {
                throw new IllegalArgumentException("INVALID_SNAPSHOT_AREA");
            }
            if (snapshotResidentCount < 0) {
                throw new IllegalArgumentException("INVALID_SNAPSHOT_RESIDENT_COUNT");
            }
            billed = requireExactIntegerVnd(billed, false);
            paid = requireExactIntegerVnd(paid, false);
            signedRemaining = requireSignedExactIntegerVnd(signedRemaining);
            debt = requireExactIntegerVnd(debt, false);
            surplus = requireExactIntegerVnd(surplus, false);
            Objects.requireNonNull(storedStatus, "storedStatus");

            BigDecimal expectedRemaining = billed.subtract(paid);
            BigDecimal expectedDebt = expectedRemaining.max(BigDecimal.ZERO);
            BigDecimal expectedSurplus = expectedRemaining.negate().max(BigDecimal.ZERO);
            if (signedRemaining.compareTo(expectedRemaining) != 0
                    || debt.compareTo(expectedDebt) != 0
                    || surplus.compareTo(expectedSurplus) != 0) {
                throw new IllegalArgumentException("INCONSISTENT_ROW_AMOUNTS");
            }

            if (billed.signum() == 0) {
                if (paid.signum() > 0) {
                    throw new IllegalArgumentException("ZERO_BILLED_WITH_PAID");
                }
                if (storedStatus != ChargeStatus.CHUA_DONG && storedStatus != ChargeStatus.DA_DONG_DU) {
                    throw new IllegalArgumentException("INVALID_ZERO_BILLED_STATUS");
                }
            } else {
                ChargeStatus expectedStatus = paid.signum() == 0
                        ? ChargeStatus.CHUA_DONG
                        : paid.compareTo(billed) < 0
                                ? ChargeStatus.DONG_THIEU
                                : paid.compareTo(billed) == 0
                                        ? ChargeStatus.DA_DONG_DU
                                        : ChargeStatus.DONG_THUA;
                if (storedStatus != expectedStatus) {
                    throw new IllegalArgumentException("INCONSISTENT_STORED_STATUS");
                }
            }

            if (lastPaidOn != null) {
                if (lastPaidOn.getYear() < 1000 || lastPaidOn.getYear() > 9999) {
                    throw new IllegalArgumentException("INVALID_LAST_PAID_ON");
                }
                if (paid.signum() == 0) {
                    throw new IllegalArgumentException("LAST_PAID_WITHOUT_PAYMENT");
                }
            }
        }
    }

    /** Consistent single-period snapshot report aligned with US-008/US-009 formulas. */
    record Report(
            String kyThu,
            Instant asOf,
            long invoiceCount,
            long settledInvoiceCount,
            BigDecimal billed,
            BigDecimal paid,
            BigDecimal debt,
            BigDecimal surplus,
            BigDecimal collectionRate,
            List<DetailRow> details) {

        public Report {
            kyThu = requireStrictPeriod(kyThu);
            Objects.requireNonNull(asOf, "asOf");
            billed = requireExactIntegerVnd(billed, false);
            paid = requireExactIntegerVnd(paid, false);
            debt = requireExactIntegerVnd(debt, false);
            surplus = requireExactIntegerVnd(surplus, false);
            collectionRate = requireScale2NonNegative(collectionRate);
            details = List.copyOf(Objects.requireNonNull(details, "details"));

            var seenInvoiceIds = new HashSet<String>();
            BigDecimal expectedBilled = BigDecimal.ZERO;
            BigDecimal expectedPaid = BigDecimal.ZERO;
            BigDecimal expectedDebt = BigDecimal.ZERO;
            BigDecimal expectedSurplus = BigDecimal.ZERO;
            long expectedSettled = 0L;
            DetailRow previous = null;

            for (DetailRow row : details) {
                Objects.requireNonNull(row, "detail row");
                if (!seenInvoiceIds.add(row.invoiceId())) {
                    throw new IllegalArgumentException("DUPLICATE_INVOICE_ID");
                }
                if (previous != null) {
                    int cmp = previous.apartmentCode().compareTo(row.apartmentCode());
                    if (cmp == 0) {
                        cmp = previous.invoiceId().compareTo(row.invoiceId());
                    }
                    if (cmp >= 0) {
                        throw new IllegalArgumentException("UNSORTED_DETAILS");
                    }
                }
                previous = row;
                expectedBilled = expectedBilled.add(row.billed());
                expectedPaid = expectedPaid.add(row.paid());
                expectedDebt = expectedDebt.add(row.debt());
                expectedSurplus = expectedSurplus.add(row.surplus());
                if (row.storedStatus() == ChargeStatus.DA_DONG_DU
                        || row.storedStatus() == ChargeStatus.DONG_THUA) {
                    expectedSettled++;
                }
            }

            if (invoiceCount != details.size()
                    || settledInvoiceCount != expectedSettled
                    || billed.compareTo(expectedBilled) != 0
                    || paid.compareTo(expectedPaid) != 0
                    || debt.compareTo(expectedDebt) != 0
                    || surplus.compareTo(expectedSurplus) != 0) {
                throw new IllegalArgumentException("INCONSISTENT_AGGREGATE");
            }

            if (billed.signum() == 0) {
                if (paid.signum() != 0 || collectionRate.compareTo(ZERO_RATE) != 0) {
                    throw new IllegalArgumentException("INVALID_ZERO_BILLING_RATE");
                }
            } else {
                BigDecimal expectedRate = paid
                        .multiply(BigDecimal.valueOf(100))
                        .divide(billed, 2, RoundingMode.HALF_UP);
                if (collectionRate.compareTo(expectedRate) != 0) {
                    throw new IllegalArgumentException("INCONSISTENT_COLLECTION_RATE");
                }
            }
        }

        public boolean noBilling() {
            return billed.signum() == 0 && paid.signum() == 0;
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

    record PeriodsResult(Outcome outcome, List<String> periods) {
        public PeriodsResult {
            Objects.requireNonNull(outcome, "outcome");
            periods = List.copyOf(Objects.requireNonNull(periods, "periods"));
            if (outcome != Outcome.SUCCESS && !periods.isEmpty()) {
                throw new IllegalArgumentException("Only SUCCESS carries periods");
            }
            for (String period : periods) {
                requireStrictPeriod(period);
            }
        }
    }

    Result summarizePeriod(String kyThu);

    default PeriodsResult listAvailablePeriods() {
        return new PeriodsResult(Outcome.SUCCESS, List.of());
    }

    private static String requireCode(String value, int maxLen, String error) {
        if (value == null || value.isBlank() || value.length() > maxLen || !value.equals(value.strip())) {
            throw new IllegalArgumentException(error);
        }
        return value;
    }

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

    private static BigDecimal requireSignedExactIntegerVnd(BigDecimal value) {
        if (value == null) {
            throw new IllegalArgumentException("INVALID_AMOUNT");
        }
        try {
            return value.setScale(0, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("INVALID_AMOUNT");
        }
    }

    private static BigDecimal requireScale2NonNegative(BigDecimal value) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException("INVALID_RATE");
        }
        try {
            return value.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("INVALID_RATE");
        }
    }
}
