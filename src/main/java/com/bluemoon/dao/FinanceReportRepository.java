package com.bluemoon.dao;

import com.bluemoon.models.ChargeStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * US-016 read-only single-period financial report DAO boundary (WBS 2.4.2.2.1).
 *
 * <p>Implementations must read the issued billing period header, invoices, household/apartment
 * references, invoice lines, and committed receipts within a single {@code REPEATABLE READ},
 * read-only consistent snapshot without JOIN row multiplication and without touching
 * {@code contributions} or {@code apartment_credit}.
 */
public interface FinanceReportRepository {

    Pattern STRICT_KY_THU = Pattern.compile("^[1-9][0-9]{3}-(0[1-9]|1[0-2])$");

    /** Returns real issued billing period keys ({@code DA_PHAT_HANH}) ordered descending. */
    List<String> listIssuedPeriods() throws SQLException, FinanceReportException;

    /**
     * Reads and reconciles one issued billing period snapshot.
     *
     * @param kyThu strict {@code YYYY-MM} period key (year 1000..9999, month 01..12; no trim, no default latest)
     * @return immutable reconciled snapshot preserving US-008/009 financial formulas
     */
    PeriodSnapshot readPeriodSnapshot(String kyThu) throws SQLException, FinanceReportException;

    /**
     * PII-free US-016 detail row containing the exact 12 approved fields.
     * Excludes owner name, payer name, note, CCCD, phone, and credentials.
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
            if (isInvalidCode(invoiceId, 30) || isInvalidCode(householdCode, 20) || isInvalidCode(apartmentCode, 10)) {
                throw new IllegalArgumentException("INVALID_DETAIL_IDENTITY");
            }
            snapshotArea = requirePositiveArea(snapshotArea);
            if (snapshotResidentCount < 0) {
                throw new IllegalArgumentException("INVALID_RESIDENT_COUNT");
            }
            billed = requireExactWholeVnd(billed, false);
            paid = requireExactWholeVnd(paid, false);
            signedRemaining = requireExactWholeVnd(signedRemaining, true);
            debt = requireExactWholeVnd(debt, false);
            surplus = requireExactWholeVnd(surplus, false);
            Objects.requireNonNull(storedStatus, "storedStatus");

            BigDecimal expectedRemaining = billed.subtract(paid);
            BigDecimal expectedDebt = expectedRemaining.max(BigDecimal.ZERO);
            BigDecimal expectedSurplus = expectedRemaining.negate().max(BigDecimal.ZERO);
            if (signedRemaining.compareTo(expectedRemaining) != 0
                    || debt.compareTo(expectedDebt) != 0
                    || surplus.compareTo(expectedSurplus) != 0) {
                throw new IllegalArgumentException("INCONSISTENT_AMOUNTS");
            }
            if (!isConsistentStatus(billed, paid, storedStatus)) {
                throw new IllegalArgumentException("INCONSISTENT_STATUS");
            }
            if (paid.signum() == 0) {
                if (lastPaidOn != null) {
                    throw new IllegalArgumentException("UNEXPECTED_LAST_PAID_DATE");
                }
            } else {
                if (!isMySqlDate(lastPaidOn)) {
                    throw new IllegalArgumentException("MISSING_OR_INVALID_LAST_PAID_DATE");
                }
            }
        }
    }

    /** Immutable reconciled snapshot for one issued billing period. */
    record PeriodSnapshot(
            String kyThu,
            Instant asOf,
            int invoiceCount,
            int settledInvoiceCount,
            BigDecimal totalBilled,
            BigDecimal totalPaid,
            BigDecimal totalDebt,
            BigDecimal totalSurplus,
            BigDecimal collectionRatePercent,
            boolean zeroReceivable,
            List<DetailRow> details) {

        public PeriodSnapshot {
            if (!isStrictPeriod(kyThu)) {
                throw new IllegalArgumentException("INVALID_PERIOD");
            }
            Objects.requireNonNull(asOf, "asOf");
            totalBilled = requireExactWholeVnd(totalBilled, false);
            totalPaid = requireExactWholeVnd(totalPaid, false);
            totalDebt = requireExactWholeVnd(totalDebt, false);
            totalSurplus = requireExactWholeVnd(totalSurplus, false);
            Objects.requireNonNull(collectionRatePercent, "collectionRatePercent");
            if (collectionRatePercent.scale() != 2 || collectionRatePercent.signum() < 0) {
                throw new IllegalArgumentException("INVALID_COLLECTION_RATE");
            }
            details = List.copyOf(Objects.requireNonNull(details, "details"));

            BigDecimal sumBilled = BigDecimal.ZERO;
            BigDecimal sumPaid = BigDecimal.ZERO;
            BigDecimal sumDebt = BigDecimal.ZERO;
            BigDecimal sumSurplus = BigDecimal.ZERO;
            int settled = 0;
            var seenInvoices = new HashSet<String>(details.size());
            var seenApartments = new HashSet<String>(details.size());
            DetailRow previous = null;

            for (DetailRow row : details) {
                Objects.requireNonNull(row, "detail row");
                if (!seenInvoices.add(row.invoiceId()) || !seenApartments.add(row.apartmentCode())) {
                    throw new IllegalArgumentException("DUPLICATE_DETAIL_ROW");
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
                sumBilled = sumBilled.add(row.billed());
                sumPaid = sumPaid.add(row.paid());
                sumDebt = sumDebt.add(row.debt());
                sumSurplus = sumSurplus.add(row.surplus());
                if (row.storedStatus() == ChargeStatus.DA_DONG_DU || row.storedStatus() == ChargeStatus.DONG_THUA) {
                    settled++;
                }
            }

            if (invoiceCount != details.size()
                    || settledInvoiceCount != settled
                    || totalBilled.compareTo(sumBilled) != 0
                    || totalPaid.compareTo(sumPaid) != 0
                    || totalDebt.compareTo(sumDebt) != 0
                    || totalSurplus.compareTo(sumSurplus) != 0
                    || totalDebt.subtract(totalSurplus).compareTo(totalBilled.subtract(totalPaid)) != 0) {
                throw new IllegalArgumentException("INCONSISTENT_TOTALS");
            }

            boolean expectedZero = totalBilled.signum() == 0;
            if (zeroReceivable != expectedZero) {
                throw new IllegalArgumentException("INCONSISTENT_ZERO_RECEIVABLE_FLAG");
            }
            BigDecimal expectedRate = computeCollectionRate(totalBilled, totalPaid);
            if (collectionRatePercent.compareTo(expectedRate) != 0) {
                throw new IllegalArgumentException("INCONSISTENT_COLLECTION_RATE");
            }
        }
    }

    static boolean isStrictPeriod(String kyThu) {
        return kyThu != null && STRICT_KY_THU.matcher(kyThu).matches();
    }

    static BigDecimal computeCollectionRate(BigDecimal totalBilled, BigDecimal totalPaid) {
        if (totalBilled.signum() == 0) {
            if (totalPaid.signum() != 0) {
                throw new IllegalArgumentException("ZERO_BILLED_WITH_POSITIVE_PAID");
            }
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return totalPaid.multiply(BigDecimal.valueOf(100)).divide(totalBilled, 2, RoundingMode.HALF_UP);
    }

    static boolean isConsistentStatus(BigDecimal billed, BigDecimal paid, ChargeStatus status) {
        if (status == null) {
            return false;
        }
        if (billed.signum() == 0) {
            // SRS US-016: B=0, P=0 accepts stored CHUA_DONG or DA_DONG_DU without modifying snapshot;
            // B=0 with P>0 is inconsistent source data in current scope.
            return paid.signum() == 0 && (status == ChargeStatus.CHUA_DONG || status == ChargeStatus.DA_DONG_DU);
        }
        int cmp = paid.compareTo(billed);
        if (paid.signum() == 0) {
            return status == ChargeStatus.CHUA_DONG;
        }
        if (cmp < 0) {
            return status == ChargeStatus.DONG_THIEU;
        }
        if (cmp == 0) {
            return status == ChargeStatus.DA_DONG_DU;
        }
        return status == ChargeStatus.DONG_THUA;
    }

    static BigDecimal requireExactWholeVnd(BigDecimal value, boolean allowNegative) {
        if (value == null) {
            throw new IllegalArgumentException("NULL_AMOUNT");
        }
        if (!allowNegative && value.signum() < 0) {
            throw new IllegalArgumentException("NEGATIVE_AMOUNT");
        }
        try {
            return value.setScale(0, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException fractional) {
            throw new IllegalArgumentException("FRACTIONAL_VND", fractional);
        }
    }

    private static BigDecimal requirePositiveArea(BigDecimal value) {
        if (value == null || value.signum() <= 0) {
            throw new IllegalArgumentException("INVALID_AREA");
        }
        try {
            return value.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException tooPrecise) {
            throw new IllegalArgumentException("INVALID_AREA_SCALE", tooPrecise);
        }
    }

    private static boolean isInvalidCode(String value, int maxLength) {
        return value == null || value.isBlank() || value.length() > maxLength || !value.equals(value.strip());
    }

    static boolean isMySqlDate(LocalDate date) {
        return date != null && date.getYear() >= 1000 && date.getYear() <= 9999;
    }
}
