package com.bluemoon.dao;

import com.bluemoon.dao.ContributionReportException.Reason;
import com.bluemoon.dao.ContributionReportRepository.DetailRow;
import com.bluemoon.dao.ContributionReportRepository.Filter;
import com.bluemoon.dao.ContributionReportRepository.HouseholdSummary;
import com.bluemoon.dao.ContributionReportRepository.Snapshot;
import com.bluemoon.models.ContributionCampaign;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Unit tests for US-020 read-only DAO validation, snapshot invariants, and fail-closed guards. */
class ContributionReportDAOTest {
    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z"); // 2026-12-16 10:00 Asia/Bangkok
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ContributionReportDAO.ZONE);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);
    private static final ContributionCampaign CAMPAIGN = new ContributionCampaign(
            "C_A", "Quy Khuyen Hoc", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));

    @Test
    void invalidFiltersFailClosedBeforeOpeningConnection() {
        var opened = new AtomicInteger();
        var dao = new ContributionReportDAO(() -> {
            opened.incrementAndGet();
            throw new AssertionError("Connection should not open for invalid filter");
        }, FIXED_CLOCK, (c, s) -> { });

        var invalid = new ArrayList<Filter>();
        invalid.add(null);
        for (String badCode : Arrays.asList(null, "", " C_A", "C_A ", "x".repeat(21), "C_A;DROP", "C A")) {
            invalid.add(new Filter(badCode, null, null, null));
        }
        invalid.add(new Filter("C_A", TODAY, null, null));
        invalid.add(new Filter("C_A", null, TODAY, null));
        invalid.add(new Filter("C_A", TODAY, TODAY.minusDays(1), null));
        invalid.add(new Filter("C_A", TODAY.minusDays(1), TODAY.plusDays(1), null));
        invalid.add(new Filter("C_A", LocalDate.of(999, 12, 31), TODAY, null));
        for (String badHousehold : List.of("", " ", " H1", "H1 ", "H".repeat(21))) {
            invalid.add(new Filter("C_A", null, null, badHousehold));
        }

        for (Filter filter : invalid) {
            ContributionReportException ex = assertThrows(
                    ContributionReportException.class, () -> dao.readSnapshot(filter));
            assertEquals(Reason.INVALID_FILTER, ex.reason());
        }
        assertEquals(0, opened.get());
    }

    @Test
    void snapshotEnforcesInvariantsLargeBigDecimalAndImmutability() {
        UUID u1 = UUID.fromString("00000000-0000-4000-8000-000000000001");
        UUID u2 = UUID.fromString("00000000-0000-4000-8000-000000000002");
        var d1 = new DetailRow(u1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("9999999999999999999"));
        var d2 = new DetailRow(u2, "C_A", "H1", LocalDate.of(2026, 12, 2), BigDecimal.ONE);
        var sum20 = new BigDecimal("10000000000000000000");

        var groups = new ArrayList<>(List.of(new HouseholdSummary("H1", 2, sum20)));
        var details = new ArrayList<>(List.of(d1, d2));
        var snapshot = new Snapshot(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                sum20, 2, 1, groups, details);
        groups.clear();
        details.clear();

        assertEquals(sum20, snapshot.totalAmountVnd());
        assertEquals(2, snapshot.transactionCount());
        assertEquals(1, snapshot.contributingHouseholdCount());
        assertEquals(1, snapshot.households().size());
        assertEquals(2, snapshot.details().size());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.households().clear());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.details().clear());

        // Single-row precision cap (DECIMAL(19,0)) & fractional/non-positive rejections
        assertThrows(IllegalArgumentException.class,
                () -> new DetailRow(u1, "C_A", "H1", TODAY, new BigDecimal("10000000000000000000")));
        assertThrows(IllegalArgumentException.class,
                () -> new DetailRow(u1, "C_A", "H1", TODAY, new BigDecimal("100.50")));
        assertThrows(IllegalArgumentException.class,
                () -> new DetailRow(u1, "C_A", "H1", TODAY, BigDecimal.ZERO));

        // Duplicate UUID in Snapshot rejected
        assertThrows(IllegalArgumentException.class, () -> new Snapshot(
                CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("2"), 2, 1,
                List.of(new HouseholdSummary("H1", 2, new BigDecimal("2"))),
                List.of(d2, d2)));

        // Mismatched total rejected
        assertThrows(IllegalArgumentException.class, () -> new Snapshot(
                CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                BigDecimal.TEN, 1, 1,
                List.of(new HouseholdSummary("H1", 1, BigDecimal.ONE)),
                List.of(d2)));

        // Unsorted details rejected
        assertThrows(IllegalArgumentException.class, () -> new Snapshot(
                CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                sum20, 2, 1,
                List.of(new HouseholdSummary("H1", 2, sum20)),
                List.of(d2, d1)));

        // Trusted empty snapshot succeeds with 0 and empty lists
        var empty = new Snapshot(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), "H3", NOW,
                BigDecimal.ZERO, 0, 0, List.of(), List.of());
        assertEquals(BigDecimal.ZERO, empty.totalAmountVnd());
        assertEquals(0, empty.transactionCount());
        assertTrue(empty.households().isEmpty());
        assertTrue(empty.details().isEmpty());
    }

    @Test
    void sqlFailurePropagatesWithoutMaskingAsZeroAndSetsReadOnlyRepeatableRead() {
        var isolation = new AtomicInteger();
        var readOnly = new AtomicBoolean();
        var autoCommit = new AtomicBoolean(true);
        var rolledBack = new AtomicBoolean();
        var closed = new AtomicBoolean();

        Connection proxy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, args) -> switch (m.getName()) {
                    case "setTransactionIsolation" -> { isolation.set((Integer) args[0]); yield null; }
                    case "setReadOnly" -> { readOnly.set((Boolean) args[0]); yield null; }
                    case "setAutoCommit" -> { autoCommit.set((Boolean) args[0]); yield null; }
                    case "prepareStatement" -> throw new SQLException("DB offline secret");
                    case "rollback" -> { rolledBack.set(true); yield null; }
                    case "close" -> { closed.set(true); yield null; }
                    default -> throw new UnsupportedOperationException(m.getName());
                });

        var dao = new ContributionReportDAO(() -> proxy, FIXED_CLOCK, (c, s) -> { });
        assertThrows(SQLException.class, () -> dao.readSnapshot(new Filter("C_A", null, null, null)));
        assertEquals(Connection.TRANSACTION_REPEATABLE_READ, isolation.get());
        assertTrue(readOnly.get());
        assertFalse(autoCommit.get());
        assertTrue(rolledBack.get());
        assertTrue(closed.get());
    }

    @Test
    void extraUnsupportedColumnOnCampaignFailsClosedWithIncompleteData() {
        var rolledBack = new AtomicBoolean();
        ResultSetMetaData meta = (ResultSetMetaData) Proxy.newProxyInstance(
                ResultSetMetaData.class.getClassLoader(),
                new Class<?>[]{ResultSetMetaData.class},
                (p, m, args) -> switch (m.getName()) {
                    case "getColumnCount" -> 5;
                    case "getColumnLabel" -> List.of("code", "name", "starts_on", "ends_on", "status")
                            .get(((Integer) args[0]) - 1);
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        ResultSet rs = (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                (p, m, args) -> switch (m.getName()) {
                    case "getMetaData" -> meta;
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        PreparedStatement ps = (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (p, m, args) -> switch (m.getName()) {
                    case "setString", "close" -> null;
                    case "executeQuery" -> rs;
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        Connection conn = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (p, m, args) -> switch (m.getName()) {
                    case "setTransactionIsolation", "setReadOnly", "setAutoCommit", "close" -> null;
                    case "rollback" -> { rolledBack.set(true); yield null; }
                    case "prepareStatement" -> ps;
                    default -> throw new UnsupportedOperationException(m.getName());
                });

        var dao = new ContributionReportDAO(() -> conn, FIXED_CLOCK, (c, s) -> { });
        ContributionReportException ex = assertThrows(
                ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_A", null, null, null)));
        assertEquals(Reason.INCOMPLETE_DATA, ex.reason());
        assertTrue(rolledBack.get());
    }
}
