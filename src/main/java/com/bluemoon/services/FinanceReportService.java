package com.bluemoon.services;

import com.bluemoon.models.ChargeStatus;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** US-016 Service-owned proposal port; real DAO/UI adapters require their owners' ACK. */
public interface FinanceReportService {
    String SOURCE_VERSION = "US007_US008_V1";
    enum Outcome { SUCCESS, VALIDATION_ERROR, DENIED, NOT_FOUND, INCOMPLETE_DATA, BUSY, SYSTEM_ERROR }
    record Result(Outcome outcome, Report report) {
        public Result {
            Objects.requireNonNull(outcome);
            if ((outcome == Outcome.SUCCESS) != (report != null))
                throw new IllegalArgumentException("Only success carries a report");
        }
    }
    record Report(String kyThu, Instant asOf, int invoiceCount, int settledInvoiceCount,
                  BigDecimal billed, BigDecimal paid, BigDecimal debt, BigDecimal surplus,
                  BigDecimal collectionRate, List<Detail> details) {
        public Report { details = List.copyOf(details); }
        public boolean noBilling() { return billed.signum() == 0; }
    }
    record Detail(String invoiceId, String householdCode, String apartmentCode,
                  BigDecimal snapshotArea, int snapshotResidentCount, BigDecimal billed,
                  BigDecimal paid, BigDecimal signedRemaining, BigDecimal debt, BigDecimal surplus,
                  ChargeStatus storedStatus, LocalDate lastPaidOn) { }

    @FunctionalInterface interface Repository {
        /** One complete issued-period read-only consistent snapshot; never defaults to latest. */
        Snapshot readSnapshot(String kyThu) throws SQLException, SourceException;
    }
    /** Raw evidence allows malformed values so Service can fail closed with INCOMPLETE_DATA. */
    record Snapshot(String kyThu, Instant asOf, String sourceVersion, boolean referencesVerified,
                    int expectedInvoiceCount, BigDecimal expectedBilled,
                    List<Invoice> invoices, List<Payment> payments) {
        public Snapshot { invoices = copy(invoices); payments = copy(payments); }
    }
    record Invoice(String invoiceId, String kyThu, String householdCode, String apartmentCode,
                   BigDecimal snapshotArea, int snapshotResidentCount, BigDecimal billed,
                   BigDecimal paid, BigDecimal signedRemaining, ChargeStatus storedStatus,
                   List<BigDecimal> lineAmounts) {
        public Invoice { lineAmounts = copy(lineAmounts); }
    }
    record Payment(String requestId, String invoiceId, BigDecimal amount, LocalDate paidOn) { }
    enum SourceFailure { NOT_FOUND, INCOMPLETE_DATA }
    final class SourceException extends Exception {
        private final SourceFailure failure;
        public SourceException(SourceFailure failure) {
            super(Objects.requireNonNull(failure).name()); this.failure = failure;
        }
        public SourceFailure failure() { return failure; }
    }
    private static <T> List<T> copy(List<T> values) {
        return values == null ? null : Collections.unmodifiableList(new ArrayList<>(values));
    }
    Result summarizePeriod(String kyThu);
}
