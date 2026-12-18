package com.bluemoon.dao;

import com.bluemoon.dao.FinanceReportException.Reason;
import com.bluemoon.dao.FinanceReportRepository.DetailRow;
import com.bluemoon.dao.FinanceReportRepository.PeriodSnapshot;
import com.bluemoon.models.ChargeStatus;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for US-016 DAO contract, DTO invariants, strict period validation,
 * exact arbitrary-precision BigDecimal formulas, and zero-PII enforcement (WBS 2.4.2.2.1).
 */
class FinanceReportDAOTest {

    private static final Instant AS_OF = Instant.parse("2026-12-18T05:00:00Z");

    @Test
    void invalidPeriodSyntaxRejectedBeforeOpeningConnection() {
        var openCount = new AtomicInteger();
        var dao = new FinanceReportDAO(() -> {
            openCount.incrementAndGet();
            throw new AssertionError("Connection must not open on invalid period");
        }, Clock.fixed(AS_OF, FinanceReportDAO.ZONE), FinanceReportDAO.SnapshotHook.NOOP);

        for (String bad : Arrays.asList(
                null, "", "   ", " 2026-12", "2026-12 ", "2026-13", "2026-00",
                "26-12", "0999-01", "2026-1", "2026/12", "2026-12-01")) {
            var ex = assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot(bad), "Input: " + bad);
            assertEquals(Reason.INVALID_PERIOD, ex.reason());
            assertEquals("INVALID_PERIOD", ex.getMessage());
        }
        assertEquals(0, openCount.get());
    }

    @Test
    void detailRowHasExactTwelveNonPiiFields() {
        List<String> fields = Arrays.stream(DetailRow.class.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();
        assertEquals(List.of(
                "invoiceId", "householdCode", "apartmentCode", "snapshotArea", "snapshotResidentCount",
                "billed", "paid", "signedRemaining", "debt", "surplus", "storedStatus", "lastPaidOn"),
                fields);
        Set<String> forbiddenPii = Set.of("owner", "ownerName", "chuHo", "payer", "nguoiNop", "note", "ghiChu", "cccd", "phone");
        assertTrue(fields.stream().noneMatch(forbiddenPii::contains));
    }

    @Test
    void f16T01_exactFixtureFormulasWithoutCrossInvoiceNetting() {
        var rowA = new DetailRow("HD-2026-12-A101", "HO-A101", "A101", new BigDecimal("75.00"), 3,
                new BigDecimal("1000"), new BigDecimal("1200"), new BigDecimal("-200"),
                BigDecimal.ZERO, new BigDecimal("200"), ChargeStatus.DONG_THUA, LocalDate.of(2026, 12, 12));
        var rowB = new DetailRow("HD-2026-12-A102", "HO-A102", "A102", new BigDecimal("80.00"), 4,
                new BigDecimal("2000"), new BigDecimal("500"), new BigDecimal("1500"),
                new BigDecimal("1500"), BigDecimal.ZERO, ChargeStatus.DONG_THIEU, LocalDate.of(2026, 12, 14));
        var rowC = new DetailRow("HD-2026-12-A103", "HO-A103", "A103", new BigDecimal("60.00"), 2,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, ChargeStatus.CHUA_DONG, null);

        var snapshot = new PeriodSnapshot(
                "2026-12", AS_OF, 3, 1,
                new BigDecimal("3000"), new BigDecimal("1700"), new BigDecimal("1500"), new BigDecimal("200"),
                new BigDecimal("56.67"), false, List.of(rowA, rowB, rowC));

        assertEquals(new BigDecimal("3000"), snapshot.totalBilled());
        assertEquals(new BigDecimal("1700"), snapshot.totalPaid());
        assertEquals(new BigDecimal("1500"), snapshot.totalDebt());
        assertEquals(new BigDecimal("200"), snapshot.totalSurplus());
        assertEquals(new BigDecimal("56.67"), snapshot.collectionRatePercent());
        assertEquals(snapshot.totalBilled().subtract(snapshot.totalPaid()),
                snapshot.totalDebt().subtract(snapshot.totalSurplus()));
        assertFalse(snapshot.zeroReceivable());
    }

    @Test
    void f16T02_overpaidPeriodAllowsRateAbove100Percent() {
        var rowA = new DetailRow("HD-2026-12-A101", "HO-A101", "A101", new BigDecimal("75.00"), 3,
                new BigDecimal("1000"), new BigDecimal("1200"), new BigDecimal("-200"),
                BigDecimal.ZERO, new BigDecimal("200"), ChargeStatus.DONG_THUA, LocalDate.of(2027, 1, 10));

        var snapshot = new PeriodSnapshot(
                "2026-12", AS_OF, 1, 1,
                new BigDecimal("1000"), new BigDecimal("1200"), BigDecimal.ZERO, new BigDecimal("200"),
                new BigDecimal("120.00"), false, List.of(rowA));

        assertEquals(new BigDecimal("120.00"), snapshot.collectionRatePercent());
        assertEquals(BigDecimal.ZERO, snapshot.totalDebt());
        assertEquals(new BigDecimal("200"), snapshot.totalSurplus());
    }

    @Test
    void f16T07_zeroDenominatorConventionAndInconsistentZeroBilledWithPositivePaid() {
        var zeroRow = new DetailRow("HD-2026-12-A101", "HO-A101", "A101", new BigDecimal("50.00"), 1,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, ChargeStatus.CHUA_DONG, null);
        var zeroSnapshot = new PeriodSnapshot(
                "2026-12", AS_OF, 1, 0,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("0.00"), true, List.of(zeroRow));
        assertEquals(new BigDecimal("0.00"), zeroSnapshot.collectionRatePercent());
        assertTrue(zeroSnapshot.zeroReceivable());

        assertThrows(IllegalArgumentException.class, () -> new DetailRow(
                "HD-2026-12-A102", "HO-A102", "A102", new BigDecimal("50.00"), 1,
                BigDecimal.ZERO, new BigDecimal("100"), new BigDecimal("-100"),
                BigDecimal.ZERO, new BigDecimal("100"), ChargeStatus.DONG_THUA, LocalDate.of(2026, 12, 10)));
    }

    @Test
    void f16T08_exactBigDecimalAggregatesExceeding19DigitsAndLongMaxWithoutOverflow() {
        BigDecimal billedEach = new BigDecimal("40000000000000000000"); // 20 digits (> Long.MAX_VALUE & > DECIMAL(19,2))
        BigDecimal paidEach = new BigDecimal("50000000000000000000");
        BigDecimal remEach = new BigDecimal("-10000000000000000000");
        BigDecimal surplusEach = new BigDecimal("10000000000000000000");
        var r1 = new DetailRow("HD-1", "HO-1", "A101", new BigDecimal("70.00"), 2,
                billedEach, paidEach, remEach, BigDecimal.ZERO, surplusEach, ChargeStatus.DONG_THUA, LocalDate.of(2026, 12, 5));
        var r2 = new DetailRow("HD-2", "HO-2", "A102", new BigDecimal("70.00"), 2,
                billedEach, paidEach, remEach, BigDecimal.ZERO, surplusEach, ChargeStatus.DONG_THUA, LocalDate.of(2026, 12, 6));
        var r3 = new DetailRow("HD-3", "HO-3", "A103", new BigDecimal("70.00"), 2,
                billedEach, paidEach, remEach, BigDecimal.ZERO, surplusEach, ChargeStatus.DONG_THUA, LocalDate.of(2026, 12, 7));

        var snapshot = new PeriodSnapshot(
                "2026-12", AS_OF, 3, 3,
                new BigDecimal("120000000000000000000"),
                new BigDecimal("150000000000000000000"),
                BigDecimal.ZERO,
                new BigDecimal("30000000000000000000"),
                new BigDecimal("125.00"),
                false,
                List.of(r1, r2, r3));

        assertEquals(new BigDecimal("120000000000000000000"), snapshot.totalBilled());
        assertEquals(new BigDecimal("150000000000000000000"), snapshot.totalPaid());
        assertEquals(new BigDecimal("30000000000000000000"), snapshot.totalSurplus());
        assertEquals(new BigDecimal("125.00"), snapshot.collectionRatePercent());
    }

    @Test
    void snapshotRejectsUnsortedDuplicatesFractionalAndMismatchedTotals() {
        var rA = new DetailRow("HD-1", "HO-1", "A101", new BigDecimal("70.00"), 2,
                new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("1000"),
                new BigDecimal("1000"), BigDecimal.ZERO, ChargeStatus.CHUA_DONG, null);
        var rB = new DetailRow("HD-2", "HO-2", "A102", new BigDecimal("70.00"), 2,
                new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("1000"),
                new BigDecimal("1000"), BigDecimal.ZERO, ChargeStatus.CHUA_DONG, null);

        assertThrows(IllegalArgumentException.class, () -> new PeriodSnapshot(
                "2026-12", AS_OF, 2, 0,
                new BigDecimal("2000"), BigDecimal.ZERO, new BigDecimal("2000"), BigDecimal.ZERO,
                new BigDecimal("0.00"), false, List.of(rB, rA)));

        assertThrows(IllegalArgumentException.class, () -> new DetailRow(
                "HD-3", "HO-3", "A103", new BigDecimal("70.00"), 2,
                new BigDecimal("1000.50"), BigDecimal.ZERO, new BigDecimal("1000.50"),
                new BigDecimal("1000.50"), BigDecimal.ZERO, ChargeStatus.CHUA_DONG, null));

        assertThrows(IllegalArgumentException.class, () -> new DetailRow(
                "HD-4", "HO-4", "A104", new BigDecimal("70.00"), 2,
                new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("1000"),
                new BigDecimal("1000"), BigDecimal.ZERO, ChargeStatus.DA_DONG_DU, null));
    }

    @Test
    void financeReportExceptionCarriesOnlySafeReasonCode() {
        for (Reason reason : Reason.values()) {
            var ex = new FinanceReportException(reason);
            assertEquals(reason, ex.reason());
            assertEquals(reason.name(), ex.getMessage());
        }
    }
}
