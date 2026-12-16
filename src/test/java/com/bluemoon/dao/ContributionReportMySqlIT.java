package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.ContributionReportDAO.SnapshotStage;
import com.bluemoon.dao.ContributionReportException.Reason;
import com.bluemoon.dao.ContributionReportRepository.DetailRow;
import com.bluemoon.dao.ContributionReportRepository.Filter;
import com.bluemoon.dao.ContributionReportRepository.HouseholdSummary;
import com.bluemoon.dao.ContributionReportRepository.Snapshot;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.Contribution;
import com.bluemoon.models.ContributionCampaign;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.SessionAuditTrail;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

/**
 * MySQL 8.x integration tests for US-020 read-only DAO (WBS 2.4.4.2.1), covering R20-T01..T09 & T12.
 * Runs only on a dedicated disposable {@code *_test} database when {@code BLUEMOON_MYSQL_TEST=1}.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
class ContributionReportMySqlIT {
    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z"); // 2026-12-16 10:00 Asia/Bangkok
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ContributionReportDAO.ZONE);

    private static final UUID UUID_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID UUID_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID UUID_C = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID UUID_D = UUID.fromString("44444444-4444-4444-8444-444444444444");

    private static DatabaseConnection connections;

    @BeforeAll
    static void connect() throws Exception {
        connections = new DatabaseConnection(DatabaseConfig.load());
        try (Connection c = connections.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Refusing to run on non-_test database: " + c.getCatalog());
            assertEquals(8, c.getMetaData().getDatabaseMajorVersion());
        }
    }

    @BeforeEach
    void resetSchemaAndSeedFixture() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=0");
            for (String table : List.of("contributions", "contribution_campaigns", "audit_logs",
                    "phieu_thu", "apartment_credit", "invoice_lines", "invoices", "billing_periods",
                    "fee_rates", "fee_types", "households", "apartments", "users")) {
                st.execute("DROP TABLE IF EXISTS " + table);
            }
            st.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        applySql("database/schema.sql");
        for (String migration : List.of(
                "database/migrations/us001_household_apartment.sql",
                "database/migrations/us005_fee_types.sql",
                "database/migrations/us006_fee_rates.sql",
                "database/migrations/us007_billing.sql",
                "database/migrations/us008_receipts.sql",
                "database/migrations/us019_audit_log.sql",
                "database/migrations/us010_contributions.sql")) {
            applySql(migration);
        }

        sql("INSERT INTO apartments VALUES "
                + "('P0101', 1, 50.00, 'DANG_O'),"
                + "('P0102', 1, 60.00, 'DANG_O'),"
                + "('P0103', 1, 70.00, 'DANG_O');"
                + "INSERT INTO households VALUES "
                + "('H1', 'P0101', '2024-01-01'),"
                + "('H2', 'P0102', '2024-01-01'),"
                + "('H3', 'P0103', '2024-01-01')");

        // Seed standard PO fixture C_A via real US-010 ContributionDAO + SessionAuditTrail
        createCampaign(new ContributionCampaign("C_A", "Quy Tet 2026",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        recordContribution(new Contribution(UUID_A, "C_A", "H1", new BigDecimal("100000"),
                LocalDate.of(2026, 12, 1), "Payer A", "Note A"));
        recordContribution(new Contribution(UUID_B, "C_A", "H1", new BigDecimal("250000"),
                LocalDate.of(2026, 12, 15), "Payer B", null));
        recordContribution(new Contribution(UUID_C, "C_A", "H2", new BigDecimal("50000"),
                LocalDate.of(2026, 12, 16), "Payer C", "Note C"));
    }

    @AfterEach
    void cleanupSession() {
        FeeCategorySessionFixture.use(null);
    }

    @Test
    void r20T01_fullCampaignSnapshotExcludesUs008ReceiptsAndOtherCampaignsAndIsReadOnly() throws Exception {
        // Add another campaign C_B
        createCampaign(new ContributionCampaign("C_B", "Quy Khac",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        recordContribution(new Contribution(UUID.randomUUID(), "C_B", "H1", new BigDecimal("777000"),
                LocalDate.of(2026, 12, 10), "Other Payer", null));

        // Add US-008 receipt (990000) and apartment credit (333000) for H1/P0101
        sql("INSERT INTO users(id, username, password_hash, ho_ten, role, trang_thai, so_lan_sai, locked_until) "
                + "VALUES (71, 'acc-it', 'test-only-not-bcrypt', 'Ke Toan Test', 'ACCOUNTANT', 'ACTIVE', 0, NULL);"
                + "INSERT INTO billing_periods(ky_thu, han_nop, trang_thai, so_hoa_don, so_ho_bo_qua, tong_tien, created_by, created_at) "
                + "VALUES ('2026-12', '2026-12-31', 'DA_PHAT_HANH', 1, 0, 990000.00, 71, UTC_TIMESTAMP(6));"
                + "INSERT INTO invoices(ma_hoa_don, ky_thu, ma_ho, so_can_ho, dien_tich, so_nhan_khau, tong_tien, da_thanh_toan, trang_thai, han_nop, created_at) "
                + "VALUES ('HD-202612-H1', '2026-12', 'H1', 'P0101', 50.00, 1, 990000.00, 990000.00, 'DA_DONG_DU', '2026-12-31', UTC_TIMESTAMP(6));"
                + "INSERT INTO phieu_thu(ma_phieu_thu, request_id, ma_hoa_don, nguoi_nop, so_tien_nop, ngay_nop, hinh_thuc, ghi_chu, created_by, created_at) "
                + "VALUES ('PT-001', '55555555-5555-4555-8555-555555555555', 'HD-202612-H1', 'Nguoi nop PT', 990000.00, '2026-12-10', 'TIEN_MAT', NULL, 71, UTC_TIMESTAMP(6));"
                + "INSERT INTO apartment_credit(so_can_ho, so_du) VALUES ('P0101', 333000.00)");

        String before = dumpBusinessTables();
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);
        Snapshot snapshot = dao.readSnapshot(new Filter("C_A", null, null, null));

        assertEquals("C_A", snapshot.campaign().code());
        assertEquals(LocalDate.of(2026, 12, 1), snapshot.effectiveFrom());
        assertEquals(LocalDate.of(2026, 12, 31), snapshot.effectiveTo());
        assertNull(snapshot.householdFilter());
        assertEquals(NOW, snapshot.asOf());
        assertEquals(new BigDecimal("400000"), snapshot.totalAmountVnd());
        assertEquals(3L, snapshot.transactionCount());
        assertEquals(2L, snapshot.contributingHouseholdCount());
        assertEquals(List.of(
                new HouseholdSummary("H1", 2L, new BigDecimal("350000")),
                new HouseholdSummary("H2", 1L, new BigDecimal("50000"))),
                snapshot.households());
        assertEquals(List.of(
                new DetailRow(UUID_A, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("100000")),
                new DetailRow(UUID_B, "C_A", "H1", LocalDate.of(2026, 12, 15), new BigDecimal("250000")),
                new DetailRow(UUID_C, "C_A", "H2", LocalDate.of(2026, 12, 16), new BigDecimal("50000"))),
                snapshot.details());
        assertEquals(before, dumpBusinessTables());
    }

    @Test
    void r20T02_r20T03_r20T12_dateInclusiveHouseholdFilterAndTrustedEmpty() throws Exception {
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);

        // Inclusive range 2026-12-01..2026-12-15 -> A and B
        Snapshot range = dao.readSnapshot(new Filter("C_A",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 15), null));
        assertEquals(2L, range.transactionCount());
        assertEquals(new BigDecimal("350000"), range.totalAmountVnd());
        assertEquals(1L, range.contributingHouseholdCount());
        assertEquals(List.of(UUID_A, UUID_B), range.details().stream().map(DetailRow::requestId).toList());

        // Single day + household H2 -> C
        Snapshot single = dao.readSnapshot(new Filter("C_A",
                LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 16), "H2"));
        assertEquals(1L, single.transactionCount());
        assertEquals(new BigDecimal("50000"), single.totalAmountVnd());
        assertEquals(List.of(UUID_C), single.details().stream().map(DetailRow::requestId).toList());

        // Existing household H3 with 0 contributions -> trusted empty
        Snapshot emptyH3 = dao.readSnapshot(new Filter("C_A", null, null, "H3"));
        assertEquals(0L, emptyH3.transactionCount());
        assertEquals(BigDecimal.ZERO, emptyH3.totalAmountVnd());
        assertEquals(0L, emptyH3.contributingHouseholdCount());
        assertTrue(emptyH3.households().isEmpty());
        assertTrue(emptyH3.details().isEmpty());

        // Empty future campaign with no date filter -> trusted empty
        createCampaign(new ContributionCampaign("C_FUT", "Quy Tuong Lai",
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31)));
        Snapshot emptyFuture = dao.readSnapshot(new Filter("C_FUT", null, null, null));
        assertEquals(0L, emptyFuture.transactionCount());
        assertEquals(BigDecimal.ZERO, emptyFuture.totalAmountVnd());
        assertTrue(emptyFuture.details().isEmpty());

        // Non-existent household or wrong case -> NOT_FOUND
        for (String missingH : List.of("H999", "h1", "' OR 1=1 --")) {
            ContributionReportException ex = assertThrows(ContributionReportException.class,
                    () -> dao.readSnapshot(new Filter("C_A", null, null, missingH)));
            assertEquals(Reason.NOT_FOUND, ex.reason());
        }
    }

    @Test
    void r20T04_uuidReplayAndPendingOrFailedAttemptsAreNeverDoubleCounted() throws Exception {
        // Replay A with identical UUID and payload via US-010 ContributionDAO
        recordContribution(new Contribution(UUID_A, "C_A", "H1", new BigDecimal("100000"),
                LocalDate.of(2026, 12, 1), "Payer A", "Note A"));

        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);
        Snapshot afterReplay = dao.readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(3L, afterReplay.transactionCount());
        assertEquals(new BigDecimal("400000"), afterReplay.totalAmountVnd());

        // Record new D with new UUID
        recordContribution(new Contribution(UUID_D, "C_A", "H1", new BigDecimal("25000"),
                LocalDate.of(2026, 12, 16), "Payer D", null));
        Snapshot afterD = dao.readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(4L, afterD.transactionCount());
        assertEquals(new BigDecimal("425000"), afterD.totalAmountVnd());
        assertEquals(2L, afterD.contributingHouseholdCount());

        // Pending (uncommitted) transaction on a second connection MUST NOT be visible
        UUID pendingId = UUID.randomUUID();
        try (Connection writer = connections.getConnection()) {
            writer.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            writer.setAutoCommit(false);
            new ContributionDAO(new SessionAuditTrail(), FIXED_CLOCK).record(writer,
                    new Contribution(pendingId, "C_A", "H2", new BigDecimal("888000"),
                            LocalDate.of(2026, 12, 16), "Pending Payer", null));
            Snapshot duringPending = dao.readSnapshot(new Filter("C_A", null, null, null));
            assertEquals(4L, duringPending.transactionCount());
            assertEquals(new BigDecimal("425000"), duringPending.totalAmountVnd());
            writer.rollback();
        }

        // Audit-only STARTED / FAILED rows without committed contribution rows MUST NOT be counted
        insertAuditRow(AuditAction.CONTRIBUTION_RECORD.name(), "CONTRIBUTION",
                UUID.randomUUID().toString(), AuditOutcome.STARTED.name());
        insertAuditRow(AuditAction.CONTRIBUTION_RECORD.name(), "CONTRIBUTION",
                UUID.randomUUID().toString(), AuditOutcome.FAILED.name());
        Snapshot afterFailedAudits = dao.readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(4L, afterFailedAudits.transactionCount());
        assertEquals(new BigDecimal("425000"), afterFailedAudits.totalAmountVnd());
    }

    @Test
    void r20T05_concurrentCommitMidReadCannotMixOldAndNewSnapshots() throws Exception {
        var daoWithMidCommit = new ContributionReportDAO(connections::getConnection, FIXED_CLOCK, (conn, stage) -> {
            if (stage == SnapshotStage.AFTER_CAMPAIGN_READ) {
                // Commit contribution D on a completely separate connection AFTER consistent snapshot began
                recordContribution(new Contribution(UUID_D, "C_A", "H1", new BigDecimal("25000"),
                        LocalDate.of(2026, 12, 16), "Concurrent Payer", null));
            }
        });

        Snapshot oldSnapshot = daoWithMidCommit.readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(3L, oldSnapshot.transactionCount());
        assertEquals(new BigDecimal("400000"), oldSnapshot.totalAmountVnd());
        assertEquals(3, oldSnapshot.details().size());

        Snapshot freshSnapshot = new ContributionReportDAO(connections, FIXED_CLOCK)
                .readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(4L, freshSnapshot.transactionCount());
        assertEquals(new BigDecimal("425000"), freshSnapshot.totalAmountVnd());
        assertEquals(4, freshSnapshot.details().size());
    }

    @Test
    void r20T06_r20T07_caseSensitivityCode20BoundsAndLeapDay() throws Exception {
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);

        // Wrong case for existing C_A -> NOT_FOUND (no auto-uppercase)
        ContributionReportException wrongCase = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("c_a", null, null, null)));
        assertEquals(Reason.NOT_FOUND, wrongCase.reason());

        // 20-char campaign code valid
        String code20 = "C_123456789012345678";
        assertEquals(20, code20.length());
        createCampaign(new ContributionCampaign(code20, "Code 20",
                LocalDate.of(2024, 2, 1), LocalDate.of(2024, 3, 1)));
        recordContribution(new Contribution(UUID.randomUUID(), code20, "H1", new BigDecimal("12345"),
                LocalDate.of(2024, 2, 29), "Leap Payer", null));

        Snapshot leap = dao.readSnapshot(new Filter(code20,
                LocalDate.of(2024, 2, 29), LocalDate.of(2024, 2, 29), null));
        assertEquals(1L, leap.transactionCount());
        assertEquals(new BigDecimal("12345"), leap.totalAmountVnd());

        // Date outside campaign bounds -> INVALID_FILTER
        ContributionReportException outside = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_A",
                        LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 15), null)));
        assertEquals(Reason.INVALID_FILTER, outside.reason());
    }

    @Test
    void r20T08_missingAuditFuturePaidOnUnsupportedAuditOrExtraColumnFailClosedEvenWhenFilteredOut() throws Exception {
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);

        // 1) Corrupt row in ANOTHER campaign C_BAD does NOT block C_A
        createCampaign(new ContributionCampaign("C_BAD", "Bad Campaign",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        sql("INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('99999999-9999-4999-8999-999999999999', 'C_BAD', 'H1', 10000, '2026-12-05', 'No Audit', NULL)");
        assertEquals(new BigDecimal("400000"), dao.readSnapshot(new Filter("C_A", null, null, null)).totalAmountVnd());
        ContributionReportException badMissingAudit = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_BAD", null, null, "H3"))); // H3 filter MUST NOT hide corrupt H1 row!
        assertEquals(Reason.INCOMPLETE_DATA, badMissingAudit.reason());

        // 2) Only STARTED/FAILED audit on C_BAD row still fails closed (needs SUCCESS)
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", "99999999-9999-4999-8999-999999999999", "STARTED");
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", "99999999-9999-4999-8999-999999999999", "FAILED");
        ContributionReportException onlyNonSuccess = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_BAD", null, null, "H3")));
        assertEquals(Reason.INCOMPLETE_DATA, onlyNonSuccess.reason());

        // 3) Unsupported refund/cancel audit action on a row in C_A fails closed even when filtering H3
        insertAuditRow("CONTRIBUTION_REFUND", "CONTRIBUTION", UUID_A.toString(), "SUCCESS");
        ContributionReportException refundTrace = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_A", LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 16), "H3")));
        assertEquals(Reason.INCOMPLETE_DATA, refundTrace.reason());

        // 4) Future paid_on in a campaign fails closed even with no date filter
        createCampaign(new ContributionCampaign("C_FUTURE_ROW", "Future Row",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        String futUuid = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
        sql("INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + futUuid + "', 'C_FUTURE_ROW', 'H1', 10000, '2026-12-20', 'Future Payer', NULL)");
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", futUuid, "SUCCESS");
        ContributionReportException futurePaidOn = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_FUTURE_ROW", null, null, null)));
        assertEquals(Reason.INCOMPLETE_DATA, futurePaidOn.reason());

        // 5) Unsupported campaign audit action fails closed
        createCampaign(new ContributionCampaign("C_CANCELLED", "Cancelled",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        insertAuditRow("CONTRIBUTION_CAMPAIGN_CANCEL", "CONTRIBUTION_CAMPAIGN", "C_CANCELLED", "SUCCESS");
        ContributionReportException cancelledCampaign = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_CANCELLED", null, null, null)));
        assertEquals(Reason.INCOMPLETE_DATA, cancelledCampaign.reason());

        // 6) Unsupported extra schema column on contributions fails closed
        sql("ALTER TABLE contributions ADD COLUMN status VARCHAR(20) NULL");
        ContributionReportException extraColumn = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_A", null, null, null)));
        assertEquals(Reason.INCOMPLETE_DATA, extraColumn.reason());
    }

    @Test
    void r20T09_duplicateSuccessAuditDoesNotMultiplyAnd20DigitSumIsExact() throws Exception {
        // Insert duplicate SUCCESS audit rows for UUID_A
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", UUID_A.toString(), "SUCCESS");
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", UUID_A.toString(), "SUCCESS");

        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);
        Snapshot afterDupAudit = dao.readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(3L, afterDupAudit.transactionCount());
        assertEquals(new BigDecimal("400000"), afterDupAudit.totalAmountVnd());

        // Aggregate exceeding 19 digits: 9999999999999999999 + 1 = 10000000000000000000
        createCampaign(new ContributionCampaign("C_BIG", "Large Sum",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        recordContribution(new Contribution(UUID.randomUUID(), "C_BIG", "H1",
                new BigDecimal("9999999999999999999"), LocalDate.of(2026, 12, 1), "Big 1", null));
        recordContribution(new Contribution(UUID.randomUUID(), "C_BIG", "H1",
                BigDecimal.ONE, LocalDate.of(2026, 12, 2), "Big 2", null));

        Snapshot big = dao.readSnapshot(new Filter("C_BIG", null, null, null));
        assertEquals(2L, big.transactionCount());
        assertEquals(new BigDecimal("10000000000000000000"), big.totalAmountVnd());
        assertEquals(new BigDecimal("10000000000000000000"), big.households().get(0).totalAmountVnd());
    }

    @Test
    void hardening_multiUuidCampaignOutOfOrderInsertionSortsGroupsAndSameDayDetails() throws Exception {
        sql("INSERT INTO apartments VALUES ('P0104', 1, 75.00, 'DANG_O');"
                + "INSERT INTO households VALUES ('H10', 'P0104', '2024-01-01')");
        createCampaign(new ContributionCampaign("C_MULTI", "Multi UUID Campaign",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));

        UUID uHigh = UUID.fromString("ffffffff-ffff-4fff-8fff-ffffffffffff");
        UUID uLow = UUID.fromString("00000000-0000-4000-8000-000000000001");
        UUID uMid = UUID.fromString("88888888-8888-4888-8888-888888888888");
        UUID uEarly = UUID.fromString("55555555-5555-4555-8555-555555555551");
        UUID uLate = UUID.fromString("66666666-6666-4666-8666-666666666661");
        UUID uExtra = UUID.fromString("77777777-7777-4777-8777-777777777771");

        // Insert out of household order and out of UUID order on the same day (2026-12-10)
        recordContribution(new Contribution(uHigh, "C_MULTI", "H3", new BigDecimal("30000"),
                LocalDate.of(2026, 12, 10), "P1", null));
        recordContribution(new Contribution(uLow, "C_MULTI", "H10", new BigDecimal("100000"),
                LocalDate.of(2026, 12, 10), "P2", null));
        recordContribution(new Contribution(uMid, "C_MULTI", "H2", new BigDecimal("20000"),
                LocalDate.of(2026, 12, 10), "P3", null));
        recordContribution(new Contribution(uLate, "C_MULTI", "H1", new BigDecimal("15000"),
                LocalDate.of(2026, 12, 15), "P4", null));
        recordContribution(new Contribution(uEarly, "C_MULTI", "H1", new BigDecimal("5000"),
                LocalDate.of(2026, 12, 2), "P5", null));
        recordContribution(new Contribution(uExtra, "C_MULTI", "H3", new BigDecimal("40000"),
                LocalDate.of(2026, 12, 16), "P6", null));

        Snapshot snapshot = new ContributionReportDAO(connections, FIXED_CLOCK)
                .readSnapshot(new Filter("C_MULTI", null, null, null));

        assertEquals(6L, snapshot.transactionCount());
        assertEquals(new BigDecimal("210000"), snapshot.totalAmountVnd());
        assertEquals(4L, snapshot.contributingHouseholdCount());
        assertEquals(List.of("H1", "H10", "H2", "H3"),
                snapshot.households().stream().map(HouseholdSummary::householdCode).toList());
        assertEquals(List.of(
                new HouseholdSummary("H1", 2L, new BigDecimal("20000")),
                new HouseholdSummary("H10", 1L, new BigDecimal("100000")),
                new HouseholdSummary("H2", 1L, new BigDecimal("20000")),
                new HouseholdSummary("H3", 2L, new BigDecimal("70000"))),
                snapshot.households());
        assertEquals(List.of(uEarly, uLow, uMid, uHigh, uLate, uExtra),
                snapshot.details().stream().map(DetailRow::requestId).toList());
    }

    @Test
    void hardening_canonicalUuidConflictAndDamagedSchemaDuplicateOrNonCanonicalUuidFailClosed() throws Exception {
        // Conflicting replay via US-010 DAO (same UUID, different amount) is rejected and does not alter report
        try (Connection c = connections.getConnection()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            ContributionRuleException ex = assertThrows(ContributionRuleException.class, () ->
                    new ContributionDAO(new SessionAuditTrail(), FIXED_CLOCK).record(c,
                            new Contribution(UUID_A, "C_A", "H1", new BigDecimal("999999"),
                                    LocalDate.of(2026, 12, 1), "Payer A", "Note A")));
            assertEquals(ContributionRuleException.Reason.REQUEST_CONFLICT, ex.reason());
            c.rollback();
        }
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);
        assertEquals(new BigDecimal("400000"), dao.readSnapshot(new Filter("C_A", null, null, null)).totalAmountVnd());

        // Damaged schema: drop PK and insert duplicate canonical UUID row -> DAO MUST fail closed with INCOMPLETE_DATA
        sql("ALTER TABLE contributions DROP PRIMARY KEY;"
                + "INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + UUID_A + "', 'C_A', 'H1', 100000, '2026-12-01', 'Dup Payer', NULL)");
        ContributionReportException dupEx = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_A", null, null, null)));
        assertEquals(Reason.INCOMPLETE_DATA, dupEx.reason());

        // Damaged schema: non-canonical uppercase UUID -> DAO MUST fail closed with INCOMPLETE_DATA
        createCampaign(new ContributionCampaign("C_UPPER_UUID", "Upper UUID",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        String upperUuid = "AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA";
        sql("INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + upperUuid + "', 'C_UPPER_UUID', 'H1', 50000, '2026-12-05', 'Upper', NULL)");
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", upperUuid, "SUCCESS");
        ContributionReportException nonCanonical = assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_UPPER_UUID", null, null, null)));
        assertEquals(Reason.INCOMPLETE_DATA, nonCanonical.reason());
    }

    @Test
    void hardening_invalidAuditObjectTypeActionOrCaseMismatchFailsClosedWhileFailedThenSuccessRetryPasses()
            throws Exception {
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);

        // 1) Wrong object_type ('RECEIPT' instead of 'CONTRIBUTION') -> INCOMPLETE_DATA
        createCampaign(new ContributionCampaign("C_AUD1", "Wrong Object Type",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        String id1 = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb1";
        sql("INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + id1 + "', 'C_AUD1', 'H1', 10000, '2026-12-05', 'P1', NULL)");
        insertAuditRow("CONTRIBUTION_RECORD", "RECEIPT", id1, "SUCCESS");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(ContributionReportException.class,
                        () -> dao.readSnapshot(new Filter("C_AUD1", null, null, null))).reason());

        // 2) Wrong action ('PAYMENT_RECORD' on object_type='CONTRIBUTION') -> INCOMPLETE_DATA
        createCampaign(new ContributionCampaign("C_AUD2", "Wrong Action",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        String id2 = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb2";
        sql("INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + id2 + "', 'C_AUD2', 'H1', 10000, '2026-12-05', 'P2', NULL)");
        insertAuditRow("PAYMENT_RECORD", "CONTRIBUTION", id2, "SUCCESS");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(ContributionReportException.class,
                        () -> dao.readSnapshot(new Filter("C_AUD2", null, null, null))).reason());

        // 3) Case mismatch in audit_logs.object_id (uppercase vs lowercase UUID) -> INCOMPLETE_DATA
        createCampaign(new ContributionCampaign("C_AUD3", "Case Mismatch Audit",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        String id3 = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb3";
        sql("INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + id3 + "', 'C_AUD3', 'H1', 10000, '2026-12-05', 'P3', NULL)");
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", id3.toUpperCase(java.util.Locale.ROOT), "SUCCESS");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(ContributionReportException.class,
                        () -> dao.readSnapshot(new Filter("C_AUD3", null, null, null))).reason());

        // 4) Committed row with both FAILED (earlier attempt) and SUCCESS audit rows -> counted once
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", UUID_A.toString(), "FAILED");
        Snapshot snapshot = dao.readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(3L, snapshot.transactionCount());
        assertEquals(new BigDecimal("400000"), snapshot.totalAmountVnd());
    }

    @Test
    void hardening_multipleDuplicateAuditsAcrossAllRowsNeverMultiplyCountsOrTotals() throws Exception {
        for (int i = 0; i < 3; i++) {
            insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", UUID_A.toString(), "SUCCESS");
        }
        for (int i = 0; i < 2; i++) {
            insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", UUID_B.toString(), "SUCCESS");
        }
        for (int i = 0; i < 4; i++) {
            insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", UUID_C.toString(), "SUCCESS");
        }

        Snapshot snapshot = new ContributionReportDAO(connections, FIXED_CLOCK)
                .readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(3L, snapshot.transactionCount());
        assertEquals(new BigDecimal("400000"), snapshot.totalAmountVnd());
        assertEquals(2L, snapshot.contributingHouseholdCount());
        assertEquals(List.of(
                new HouseholdSummary("H1", 2L, new BigDecimal("350000")),
                new HouseholdSummary("H2", 1L, new BigDecimal("50000"))),
                snapshot.households());
        assertEquals(3, snapshot.details().size());
    }

    @Test
    void hardening_outOfFilterDateOrHouseholdCorruptRowsFailClosedAcrossWholeCampaign() throws Exception {
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);

        // 1) Row with paid_on before campaign.startsOn (outside filter 2026-12-15..2026-12-16 and outside H2)
        createCampaign(new ContributionCampaign("C_MASK1", "Mask Out Of Bounds Date",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        recordContribution(new Contribution(UUID.randomUUID(), "C_MASK1", "H2", new BigDecimal("50000"),
                LocalDate.of(2026, 12, 15), "Valid H2", null));
        String badDateId = "cccccccc-cccc-4ccc-8ccc-ccccccccccc1";
        sql("INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + badDateId + "', 'C_MASK1', 'H1', 10000, '2026-11-30', 'Out Of Range', NULL)");
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", badDateId, "SUCCESS");

        assertEquals(Reason.INCOMPLETE_DATA, assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_MASK1",
                        LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 16), "H2"))).reason());
        assertEquals(Reason.INCOMPLETE_DATA, assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_MASK1", null, null, "H3"))).reason());

        // 2) Orphan household row (FK bypassed in corrupt DB) hidden by H2 filter still fails closed
        createCampaign(new ContributionCampaign("C_MASK2", "Mask Orphan Household",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        recordContribution(new Contribution(UUID.randomUUID(), "C_MASK2", "H2", new BigDecimal("50000"),
                LocalDate.of(2026, 12, 15), "Valid H2", null));
        String orphanId = "cccccccc-cccc-4ccc-8ccc-ccccccccccc2";
        sql("SET FOREIGN_KEY_CHECKS=0;"
                + "INSERT INTO contributions(request_id, campaign_code, ma_ho, amount, paid_on, payer, note) "
                + "VALUES ('" + orphanId + "', 'C_MASK2', 'H_ORPHAN', 10000, '2026-12-01', 'Orphan', NULL);"
                + "SET FOREIGN_KEY_CHECKS=1");
        insertAuditRow("CONTRIBUTION_RECORD", "CONTRIBUTION", orphanId, "SUCCESS");

        assertEquals(Reason.INCOMPLETE_DATA, assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_MASK2",
                        LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 16), "H2"))).reason());

        // Unrelated valid campaign C_A remains unaffected
        assertEquals(new BigDecimal("400000"), dao.readSnapshot(new Filter("C_A", null, null, null)).totalAmountVnd());
    }

    @Test
    void hardening_emptyDateWindowLargeMultiHouseholdBigDecimalAndExactCampaignBoundaries() throws Exception {
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);

        // 1) Valid empty date window [2026-12-02..2026-12-14] inside C_A -> 0 / empty lists
        Snapshot emptyWindow = dao.readSnapshot(new Filter("C_A",
                LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 14), null));
        assertEquals(BigDecimal.ZERO, emptyWindow.totalAmountVnd());
        assertEquals(0L, emptyWindow.transactionCount());
        assertEquals(0L, emptyWindow.contributingHouseholdCount());
        assertEquals(LocalDate.of(2026, 12, 2), emptyWindow.effectiveFrom());
        assertEquals(LocalDate.of(2026, 12, 14), emptyWindow.effectiveTo());
        assertTrue(emptyWindow.households().isEmpty());
        assertTrue(emptyWindow.details().isEmpty());

        // 2) Exact campaign start/end boundaries inclusive & out-of-bounds rejected
        createCampaign(new ContributionCampaign("C_BOUND", "Boundary Campaign",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 16)));
        recordContribution(new Contribution(UUID.randomUUID(), "C_BOUND", "H1", new BigDecimal("10000"),
                LocalDate.of(2026, 12, 1), "Start", null));
        recordContribution(new Contribution(UUID.randomUUID(), "C_BOUND", "H1", new BigDecimal("20000"),
                LocalDate.of(2026, 12, 8), "Mid", null));
        recordContribution(new Contribution(UUID.randomUUID(), "C_BOUND", "H2", new BigDecimal("30000"),
                LocalDate.of(2026, 12, 16), "End", null));

        assertEquals(new BigDecimal("10000"), dao.readSnapshot(new Filter("C_BOUND",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1), null)).totalAmountVnd());
        assertEquals(new BigDecimal("30000"), dao.readSnapshot(new Filter("C_BOUND",
                LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 16), null)).totalAmountVnd());
        assertEquals(new BigDecimal("60000"), dao.readSnapshot(new Filter("C_BOUND",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 16), null)).totalAmountVnd());
        assertEquals(Reason.INVALID_FILTER, assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_BOUND",
                        LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 1), null))).reason());
        assertEquals(Reason.INVALID_FILTER, assertThrows(ContributionReportException.class,
                () -> dao.readSnapshot(new Filter("C_BOUND",
                        LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 17), null))).reason());

        // 3) Multi-household large BigDecimal (>19 digits across 2 households, 3 max rows + 1)
        createCampaign(new ContributionCampaign("C_HUGE", "Huge BigDecimal",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)));
        recordContribution(new Contribution(UUID.randomUUID(), "C_HUGE", "H1",
                new BigDecimal("9999999999999999999"), LocalDate.of(2026, 12, 1), "B1", null));
        recordContribution(new Contribution(UUID.randomUUID(), "C_HUGE", "H1",
                new BigDecimal("9999999999999999999"), LocalDate.of(2026, 12, 2), "B2", null));
        recordContribution(new Contribution(UUID.randomUUID(), "C_HUGE", "H2",
                new BigDecimal("9999999999999999999"), LocalDate.of(2026, 12, 3), "B3", null));
        recordContribution(new Contribution(UUID.randomUUID(), "C_HUGE", "H2",
                BigDecimal.ONE, LocalDate.of(2026, 12, 4), "B4", null));

        Snapshot huge = dao.readSnapshot(new Filter("C_HUGE", null, null, null));
        assertEquals(4L, huge.transactionCount());
        assertEquals(new BigDecimal("29999999999999999998"), huge.totalAmountVnd());
        assertEquals(List.of(
                new HouseholdSummary("H1", 2L, new BigDecimal("19999999999999999998")),
                new HouseholdSummary("H2", 2L, new BigDecimal("10000000000000000000"))),
                huge.households());
    }

    @Test
    void hardening_multiThreadedConcurrentReadsAndWritesAlwaysSeeConsistentSnapshots() throws Exception {
        var dao = new ContributionReportDAO(connections, FIXED_CLOCK);
        var startGate = new CountDownLatch(1);
        var writerDone = new AtomicBoolean(false);
        var readCount = new AtomicInteger(0);
        int writersToCommit = 10;
        var pool = Executors.newFixedThreadPool(5);
        try {
            var readerFutures = new ArrayList<Future<?>>();
            for (int r = 0; r < 4; r++) {
                readerFutures.add(pool.submit(() -> {
                    startGate.await(5, TimeUnit.SECONDS);
                    while (!writerDone.get() || readCount.get() < 20) {
                        Snapshot s = dao.readSnapshot(new Filter("C_A", null, null, null));
                        long added = s.transactionCount() - 3L;
                        assertTrue(added >= 0 && added <= writersToCommit,
                                "Unexpected transaction count: " + s.transactionCount());
                        BigDecimal expectedTotal = new BigDecimal("400000")
                                .add(BigDecimal.valueOf(added).multiply(new BigDecimal("10000")));
                        assertEquals(expectedTotal, s.totalAmountVnd(),
                                "Total diverged from count in snapshot: count=" + s.transactionCount());
                        assertEquals(s.transactionCount(), s.details().size());
                        BigDecimal sumGroups = s.households().stream()
                                .map(HouseholdSummary::totalAmountVnd)
                                .reduce(BigDecimal.ZERO, BigDecimal::add);
                        assertEquals(s.totalAmountVnd(), sumGroups);
                        readCount.incrementAndGet();
                    }
                    return null;
                }));
            }

            Future<?> writerFuture = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                try {
                    for (int i = 0; i < writersToCommit; i++) {
                        recordContribution(new Contribution(UUID.randomUUID(), "C_A", "H2",
                                new BigDecimal("10000"), LocalDate.of(2026, 12, 16), "Concurrent " + i, null));
                    }
                } finally {
                    writerDone.set(true);
                }
                return null;
            });

            startGate.countDown();
            writerFuture.get(30, TimeUnit.SECONDS);
            for (Future<?> f : readerFutures) {
                f.get(30, TimeUnit.SECONDS);
            }
            assertTrue(readCount.get() >= 20);
        } finally {
            pool.shutdownNow();
        }

        Snapshot finalSnap = dao.readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(13L, finalSnap.transactionCount());
        assertEquals(new BigDecimal("500000"), finalSnap.totalAmountVnd());
    }

    @Test
    void hardening_doesNotDependOnUs008ReceiptOrBillingTables() throws Exception {
        // Drop all US-007 / US-008 tables completely to prove zero SQL/schema dependency on receipts
        sql("SET FOREIGN_KEY_CHECKS=0;"
                + "DROP TABLE IF EXISTS phieu_thu;"
                + "DROP TABLE IF EXISTS apartment_credit;"
                + "DROP TABLE IF EXISTS invoice_lines;"
                + "DROP TABLE IF EXISTS invoices;"
                + "DROP TABLE IF EXISTS billing_periods;"
                + "SET FOREIGN_KEY_CHECKS=1");

        Snapshot snapshot = new ContributionReportDAO(connections, FIXED_CLOCK)
                .readSnapshot(new Filter("C_A", null, null, null));
        assertEquals(3L, snapshot.transactionCount());
        assertEquals(new BigDecimal("400000"), snapshot.totalAmountVnd());
        assertEquals(2L, snapshot.contributingHouseholdCount());
    }

    private static void createCampaign(ContributionCampaign campaign) throws SQLException {
        try (Connection c = connections.getConnection()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            new ContributionDAO(new SessionAuditTrail(), FIXED_CLOCK).createCampaign(c, campaign);
            c.commit();
        }
    }

    private static void recordContribution(Contribution contribution) throws SQLException {
        try (Connection c = connections.getConnection()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            new ContributionDAO(new SessionAuditTrail(), FIXED_CLOCK).record(c, contribution);
            c.commit();
        }
    }

    private static void insertAuditRow(String action, String objectType, String objectId, String outcome)
            throws SQLException {
        try (Connection c = connections.getConnection();
             var ps = c.prepareStatement("INSERT INTO audit_logs "
                     + "(occurred_at, actor_user_id, actor_username, actor_role, action, object_type, object_id, outcome, before_data, after_data) "
                     + "VALUES (UTC_TIMESTAMP(6), 71, 'fee-test', 'ACCOUNTANT', ?, ?, ?, ?, NULL, NULL)")) {
            ps.setString(1, action);
            ps.setString(2, objectType);
            ps.setString(3, objectId);
            ps.setString(4, outcome);
            ps.executeUpdate();
        }
    }

    private static void applySql(String relativePath) throws Exception {
        String content = Files.readString(Path.of(relativePath)).replaceAll("(?m)^\\s*--.*$", "");
        sql(content);
    }

    private static void sql(String script) throws SQLException {
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            for (String statement : script.split(";")) {
                if (!statement.isBlank()) {
                    st.execute(statement);
                }
            }
        }
    }

    private static String dumpBusinessTables() throws SQLException {
        var sb = new StringBuilder();
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            for (String table : List.of("contribution_campaigns", "contributions", "households",
                    "apartments", "audit_logs", "phieu_thu", "invoices", "apartment_credit")) {
                sb.append("## ").append(table).append('\n');
                try (var rs = st.executeQuery("SELECT * FROM " + table + " ORDER BY 1")) {
                    int cols = rs.getMetaData().getColumnCount();
                    while (rs.next()) {
                        for (int i = 1; i <= cols; i++) {
                            sb.append(rs.getString(i)).append('|');
                        }
                        sb.append('\n');
                    }
                }
            }
        }
        return sb.toString();
    }
}
