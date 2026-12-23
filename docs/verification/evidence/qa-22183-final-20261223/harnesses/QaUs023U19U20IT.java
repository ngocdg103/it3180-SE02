package com.bluemoon.dao;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import com.bluemoon.models.UtilityConfirmFullRequest;
import com.bluemoon.models.UtilityField;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityPage;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityRecordRequest;
import com.bluemoon.models.UtilityResult;
import com.bluemoon.models.UtilityStatus;
import com.bluemoon.services.AccessDeniedException;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.UtilityServiceImpl;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Targeted normative US-023 Rev 5 acceptance tests for U19 and U20 ONLY.
 * No production code modification; runs against isolated disposable *_test schemas.
 */
@EnabledIfSystemProperty(named = "qa.us023.u19u20.it", matches = "true")
class QaUs023U19U20IT {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2030-02-01T00:00:00Z"), ZoneOffset.UTC);
    private static String jdbcUrl;
    private static String jdbcBaseUrl;
    private static Properties restrictedProps;
    private static String adminUser;
    private static String adminPass;
    private static String u20Schema;
    private static Path repoRoot;
    private static Account acct71;
    private static Account admin1;

    @BeforeAll
    static void init() throws Exception {
        jdbcUrl = System.getProperty("qa.mysql.url");
        int q = jdbcUrl.indexOf('?');
        String withoutQuery = q >= 0 ? jdbcUrl.substring(0, q) : jdbcUrl;
        String query = q >= 0 ? jdbcUrl.substring(q) : "";
        int lastSlash = withoutQuery.lastIndexOf('/');
        jdbcBaseUrl = withoutQuery.substring(0, lastSlash + 1) + query;

        Path propsPath = Path.of(System.getProperty("qa.scoped.properties"));
        restrictedProps = new Properties();
        try (var r = Files.newBufferedReader(propsPath)) {
            restrictedProps.load(r);
        }
        adminUser = System.getProperty("qa.admin.user", "root");
        adminPass = System.getProperty("qa.admin.password");
        u20Schema = System.getProperty("qa.u20.schema");
        repoRoot = Path.of(System.getProperty("qa.repo.root"));

        acct71 = new Account(71L, "acct71qa", "Ke toan 71", Role.ACCOUNTANT);
        admin1 = new Account(1L, "adminqa", "Admin QA", Role.ADMIN);

        try (Connection c = openRestricted(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT CURRENT_USER(), VERSION(), DATABASE()")) {
            assertTrue(rs.next());
            assertTrue(rs.getString(3).endsWith("_test"), "Disposable *_test schema required");
            System.out.println("QA_U19U20_RESTRICTED_ID=" + rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3));
        }
    }

    @AfterEach
    void clearSession() {
        try {
            var m = Class.forName("com.bluemoon.services.SessionContext").getDeclaredMethod("clear");
            m.setAccessible(true);
            m.invoke(null);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void useAccount(Account account) {
        try {
            var m = Class.forName("com.bluemoon.services.SessionContext").getDeclaredMethod("setCurrentUser", Account.class);
            m.setAccessible(true);
            m.invoke(null, account);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static Connection openRestricted() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, restrictedProps);
    }

    private static Connection openAdmin(String url) throws SQLException {
        Properties p = new Properties();
        p.putAll(restrictedProps);
        p.setProperty("user", adminUser);
        p.setProperty("password", adminPass);
        return DriverManager.getConnection(url, p);
    }

    private static Connection openAdminMain() throws SQLException {
        return openAdmin(jdbcUrl);
    }

    private static UtilityDAO restrictedDao() {
        return new UtilityDAO(QaUs023U19U20IT::openRestricted);
    }

    private static UtilityServiceImpl restrictedService(UtilityRepository repo) {
        return new UtilityServiceImpl(repo, new RoleBasedAuthorizationService(null), FIXED_CLOCK);
    }

    private static void seedApartmentAndHousehold(Connection c, String apt1, String apt2, String maHo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT IGNORE INTO apartments (so_can_ho, tang, dien_tich, trang_thai) VALUES (?, 1, 70.00, 'DANG_O')")) {
            ps.setString(1, apt1);
            ps.executeUpdate();
            ps.setString(1, apt2);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO households (ma_ho, so_can_ho, ngay_nhan_nha) VALUES (?, ?, '2026-01-01') "
                        + "ON DUPLICATE KEY UPDATE so_can_ho = VALUES(so_can_ho)")) {
            ps.setString(1, maHo);
            ps.setString(2, apt1);
            ps.executeUpdate();
        }
    }

    private static void execSqlScript(Connection c, Path sqlFile) throws Exception {
        String raw = Files.readString(sqlFile, StandardCharsets.UTF_8);
        StringBuilder current = new StringBuilder();
        String delimiter = ";";
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--")) continue;
            if (trimmed.toUpperCase().startsWith("DELIMITER ")) {
                delimiter = trimmed.substring("DELIMITER ".length()).trim();
                continue;
            }
            if (current.length() > 0) current.append('\n');
            current.append(line);
            String curTrim = current.toString().trim();
            if (curTrim.endsWith(delimiter)) {
                String stmt = curTrim.substring(0, curTrim.length() - delimiter.length()).trim();
                if (!stmt.isEmpty()) {
                    try (Statement s = c.createStatement()) {
                        s.execute(stmt);
                    }
                }
                current.setLength(0);
            }
        }
        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            try (Statement s = c.createStatement()) {
                s.execute(tail);
            }
        }
    }

    private static void seedOldFinanceFixture(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.executeUpdate("INSERT IGNORE INTO users (id, username, password_hash, ho_ten, role) VALUES "
                    + "(1, 'adminu20', '$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5E0k5y3lW0Z6F5V6K6u6r6s6t6u6v', 'Admin U20', 'ADMIN'), "
                    + "(71, 'acct71u20', '$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5E0k5y3lW0Z6F5V6K6u6r6s6t6u6v', 'Ke toan 71', 'ACCOUNTANT')");
            s.executeUpdate("INSERT IGNORE INTO apartments (so_can_ho, tang, dien_tich, trang_thai) VALUES ('P0021', 2, 75.00, 'DANG_O'), ('P0022', 2, 80.00, 'DANG_O')");
            s.executeUpdate("INSERT IGNORE INTO households (ma_ho, so_can_ho, ngay_nhan_nha) VALUES ('H-U20-1', 'P0021', '2026-01-01'), ('H-U20-2', 'P0022', '2026-01-01')");
            s.executeUpdate("INSERT IGNORE INTO fee_types (ma_loai_thu, ten_loai_thu, loai_thu, phuong_thuc_tinh, so_tien_mac_dinh, trang_thai) "
                    + "VALUES ('PHI_QL_U20', 'Phi quan ly U20', 'BAT_BUOC', 'THEO_CAN_HO', 750000.00, 'DANG_AP_DUNG')");
            s.executeUpdate("INSERT IGNORE INTO billing_periods (ky_thu, han_nop, trang_thai, so_hoa_don, so_ho_bo_qua, tong_tien, created_by, created_at) "
                    + "VALUES ('2026-12', '2026-12-25', 'DA_PHAT_HANH', 2, 0, 1750000.00, 71, NOW(6))");
            s.executeUpdate("INSERT IGNORE INTO invoices (ma_hoa_don, ky_thu, ma_ho, so_can_ho, dien_tich, so_nhan_khau, tong_tien, da_thanh_toan, trang_thai, han_nop, created_at) VALUES "
                    + "('HD-U20-H1', '2026-12', 'H-U20-1', 'P0021', 75.00, 2, 750000.00, 600000.00, 'DONG_THIEU', '2026-12-25', NOW(6)), "
                    + "('HD-U20-H2', '2026-12', 'H-U20-2', 'P0022', 80.00, 3, 1000000.00, 1000000.00, 'DA_DONG_DU', '2026-12-25', NOW(6))");
            s.executeUpdate("INSERT IGNORE INTO phieu_thu (ma_phieu_thu, request_id, ma_hoa_don, nguoi_nop, so_tien_nop, ngay_nop, hinh_thuc, created_by, created_at) VALUES "
                    + "('PT-U20-1', '11111111-1111-4111-8111-111111111101', 'HD-U20-H1', 'Cu dan 1', 600000.00, '2026-12-05', 'CHUYEN_KHOAN', 71, NOW(6)), "
                    + "('PT-U20-2', '11111111-1111-4111-8111-111111111102', 'HD-U20-H2', 'Cu dan 2', 1000000.00, '2026-12-06', 'TIEN_MAT', 71, NOW(6))");
        }
    }

    private static String financeSnapshot(Connection c) throws SQLException {
        // Direct SQL query on this specific connection to avoid DatabaseConfig pointing at another schema
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT (SELECT COUNT(*) FROM invoices WHERE ky_thu='2026-12'), "
                        + "(SELECT COUNT(*) FROM phieu_thu p JOIN invoices i ON i.ma_hoa_don=p.ma_hoa_don WHERE i.ky_thu='2026-12'), "
                        + "(SELECT COALESCE(SUM(tong_tien),0) FROM invoices WHERE ky_thu='2026-12'), "
                        + "(SELECT COALESCE(SUM(da_thanh_toan),0) FROM invoices WHERE ky_thu='2026-12'), "
                        + "(SELECT COALESCE(SUM(tong_tien - da_thanh_toan),0) FROM invoices WHERE ky_thu='2026-12'), "
                        + "(SELECT COUNT(*) FROM billing_periods), "
                        + "(SELECT COUNT(*) FROM invoice_lines), "
                        + "(SELECT COUNT(*) FROM fee_types)")) {
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return "inv=" + rs.getLong(1) + ",rcpt=" + rs.getLong(2)
                        + ",total=" + rs.getBigDecimal(3).toPlainString()
                        + ",paid=" + rs.getBigDecimal(4).toPlainString()
                        + ",debt=" + rs.getBigDecimal(5).toPlainString()
                        + ",bp=" + rs.getLong(6) + ",il=" + rs.getLong(7) + ",ft=" + rs.getLong(8);
            }
        }
    }

    @Test
    void u19a_relocationCommitsFirstCreateWaitsAndSnapshotsNewApartment() throws Exception {
        String maHo = "H-U19A";
        try (Connection admin = openAdminMain()) {
            seedApartmentAndHousehold(admin, "P0011", "P0012", maHo);
        }
        String inv = "000U19A-" + UUID.randomUUID().toString().substring(0, 8);
        CountDownLatch relocLocked = new CountDownLatch(1);
        AtomicLong createWaitMs = new AtomicLong();
        var pool = Executors.newFixedThreadPool(2);
        try {
            Future<Void> reloc = pool.submit(() -> {
                try (Connection c = openAdminMain()) {
                    c.setAutoCommit(false);
                    try (PreparedStatement sel = c.prepareStatement(
                            "SELECT so_can_ho FROM households WHERE ma_ho = ? FOR UPDATE")) {
                        sel.setString(1, maHo);
                        try (ResultSet rs = sel.executeQuery()) {
                            assertTrue(rs.next());
                            assertEquals("P0011", rs.getString(1));
                        }
                    }
                    try (PreparedStatement upd = c.prepareStatement(
                            "UPDATE households SET so_can_ho = 'P0012' WHERE ma_ho = ?")) {
                        upd.setString(1, maHo);
                        assertEquals(1, upd.executeUpdate());
                    }
                    relocLocked.countDown();
                    Thread.sleep(900);
                    c.commit();
                }
                return null;
            });

            Future<UtilityResult<UtilityObligationView>> create = pool.submit(() -> {
                assertTrue(relocLocked.await(5, TimeUnit.SECONDS));
                useAccount(acct71);
                long t0 = System.nanoTime();
                var res = restrictedService(restrictedDao()).recordObligation(new UtilityRecordRequest(
                        UUID.randomUUID(), UtilityProvider.PWR_DEMO, inv, maHo, "2027-01",
                        new BigDecimal("250000.00")));
                createWaitMs.set(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0));
                return res;
            });

            reloc.get(15, TimeUnit.SECONDS);
            var result = create.get(15, TimeUnit.SECONDS);
            assertEquals(UtilityResult.Status.SUCCESS, result.status(), "Create must succeed after relocation commits");
            assertEquals("P0012", result.payload().entryApartmentCode(),
                    "Create blocked by relocation lock MUST observe committed new apartment P0012");
            assertTrue(createWaitMs.get() >= 500,
                    "Create should have waited on FOR UPDATE household lock (actual=" + createWaitMs.get() + "ms)");
            System.out.println("U19A_PASS=apt:" + result.payload().entryApartmentCode()
                    + ",waitMs:" + createWaitMs.get() + ",obligationId:" + result.payload().obligationId());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void u19b_createHoldsLockFirstRelocationWaitsOldSnapshotImmutableNewCapturesRelocated() throws Exception {
        String maHo = "H-U19B";
        try (Connection admin = openAdminMain()) {
            seedApartmentAndHousehold(admin, "P0013", "P0014", maHo);
        }
        String inv1 = "000U19B1-" + UUID.randomUUID().toString().substring(0, 8);
        String inv2 = "000U19B2-" + UUID.randomUUID().toString().substring(0, 8);
        CountDownLatch createLocked = new CountDownLatch(1);
        CountDownLatch releaseCreate = new CountDownLatch(1);
        AtomicLong relocWaitMs = new AtomicLong();
        UUID req1 = UUID.randomUUID();
        var pool = Executors.newFixedThreadPool(2);
        try {
            Future<UtilityObligationView> create1 = pool.submit(() -> {
                var dao = restrictedDao();
                return dao.inTransaction(tx -> {
                    assertTrue(tx.claimOrLoadRequest(req1, "RECORD_OBLIGATION", acct71.userId(), 1, "b".repeat(64)).isEmpty());
                    var snap = tx.lockHouseholdApartmentSnapshot(maHo).orElseThrow();
                    assertEquals("P0013", snap);
                    var row = tx.insertObligation(UtilityProvider.PWR_DEMO, inv1, maHo, snap, "2027-01",
                            new BigDecimal("250000.00"), acct71.userId(), FIXED_CLOCK.instant());
                    tx.completeRequest(req1, row.obligationId(), null, UtilityStatus.UNPAID, 0L);
                    createLocked.countDown();
                    try {
                        assertTrue(releaseCreate.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException(e);
                    }
                    return row;
                }, () -> true);
            });

            Future<Long> reloc = pool.submit(() -> {
                assertTrue(createLocked.await(5, TimeUnit.SECONDS));
                long t0 = System.nanoTime();
                try (Connection c = openAdminMain(); PreparedStatement upd = c.prepareStatement(
                        "UPDATE households SET so_can_ho = 'P0014' WHERE ma_ho = ?")) {
                    upd.setString(1, maHo);
                    assertEquals(1, upd.executeUpdate());
                }
                long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
                relocWaitMs.set(ms);
                return ms;
            });

            Thread.sleep(800);
            assertFalse(reloc.isDone(), "Relocation must block while create holds FOR UPDATE lock on household");
            releaseCreate.countDown();

            var first = create1.get(15, TimeUnit.SECONDS);
            long waited = reloc.get(15, TimeUnit.SECONDS);
            assertEquals("P0013", first.entryApartmentCode());
            assertTrue(waited >= 500, "Relocation waited on household lock: " + waited + "ms");

            // Replay of first obligation after relocation MUST return original P0013
            useAccount(acct71);
            var svc = restrictedService(restrictedDao());
            var replay = svc.recordObligation(new UtilityRecordRequest(
                    UUID.randomUUID(), UtilityProvider.PWR_DEMO, inv1, maHo, "2027-01",
                    new BigDecimal("250000.00")));
            assertEquals(UtilityResult.Status.SUCCESS, replay.status());
            assertEquals(first.obligationId(), replay.payload().obligationId());
            assertEquals("P0013", replay.payload().entryApartmentCode());

            // Brand-new invoice after relocation captures P0014
            var second = svc.recordObligation(new UtilityRecordRequest(
                    UUID.randomUUID(), UtilityProvider.PWR_DEMO, inv2, maHo, "2027-01",
                    new BigDecimal("300000.00")));
            assertEquals(UtilityResult.Status.SUCCESS, second.status());
            assertEquals("P0014", second.payload().entryApartmentCode());

            System.out.println("U19B_PASS=firstApt:" + first.entryApartmentCode()
                    + ",replayApt:" + replay.payload().entryApartmentCode()
                    + ",newApt:" + second.payload().entryApartmentCode()
                    + ",relocWaitMs:" + waited);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void u19c_missingApartmentRelationAndNoHouseholdMutationPrivilege() throws Exception {
        useAccount(acct71);
        UUID blankReq = UUID.randomUUID();

        // Part 1: Service-level missing/blank apartment snapshot -> INCOMPLETE_DATA, zero writes
        UtilityDAO realDao = restrictedDao();
        UtilityRepository blankAptRepo = new UtilityRepository() {
            @Override public Optional<UtilityObligationView> findById(long id) throws SQLException { return realDao.findById(id); }
            @Override public UtilityPage<UtilityObligationView> search(com.bluemoon.models.UtilityFilter f) throws SQLException { return realDao.search(f); }
            @Override public <T> T inTransaction(UtilityTxWork<T> work, java.util.function.BooleanSupplier admit) throws SQLException {
                return realDao.inTransaction(tx -> work.execute(new UtilityTx() {
                    @Override public Connection connection() { return tx.connection(); }
                    @Override public Optional<UtilityMutationReceipt> claimOrLoadRequest(UUID id, String k, long a, int pv, String h) throws SQLException { return tx.claimOrLoadRequest(id, k, a, pv, h); }
                    @Override public Optional<String> lockHouseholdApartmentSnapshot(String m) { return Optional.of(""); }
                    @Override public Optional<UtilityObligationView> findByBusinessKeyForUpdate(UtilityProvider p, String i) throws SQLException { return tx.findByBusinessKeyForUpdate(p, i); }
                    @Override public Optional<UtilityObligationView> findByIdForUpdate(long id) throws SQLException { return tx.findByIdForUpdate(id); }
                    @Override public UtilityObligationView insertObligation(UtilityProvider p, String i, String m, String a, String pe, BigDecimal am, long cb, Instant ca) throws SQLException { return tx.insertObligation(p, i, m, a, pe, am, cb, ca); }
                    @Override public UtilityObligationView insertFullConfirmation(long oid, long ev, BigDecimal am, long cb, Instant ca) throws SQLException { return tx.insertFullConfirmation(oid, ev, am, cb, ca); }
                    @Override public void completeRequest(UUID id, long oid, Long cid, UtilityStatus st, long v) throws SQLException { tx.completeRequest(id, oid, cid, st, v); }
                    @Override public UtilityObligationView loadImmutableResult(UtilityMutationReceipt r) throws SQLException { return tx.loadImmutableResult(r); }
                    @Override public void rollbackOnly() { tx.rollbackOnly(); }
                }), admit);
            }
        };
        var blankRes = restrictedService(blankAptRepo).recordObligation(new UtilityRecordRequest(
                blankReq, UtilityProvider.PWR_DEMO, "000U19-BLANK-" + UUID.randomUUID().toString().substring(0, 6),
                "H-DEMO", "2027-01", new BigDecimal("250000.00")));
        assertEquals(UtilityResult.Status.INCOMPLETE_DATA, blankRes.status());
        assertEquals(UtilityField.APARTMENT, blankRes.field());
        assertNull(blankRes.payload());
        try (Connection c = openAdminMain(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM utility_mutation_requests WHERE request_id = ?")) {
            ps.setString(1, blankReq.toString());
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "Rolled-back INCOMPLETE_DATA must leave 0 request rows");
            }
        }

        // Part 2: Non-existent household -> NOT_FOUND
        var missingRes = restrictedService(realDao).recordObligation(new UtilityRecordRequest(
                UUID.randomUUID(), UtilityProvider.PWR_DEMO, "000U19-MISS-" + UUID.randomUUID().toString().substring(0, 6),
                "H-NONEXIST-U19", "2027-01", new BigDecimal("250000.00")));
        assertEquals(UtilityResult.Status.NOT_FOUND, missingRes.status());
        assertEquals(UtilityField.HOUSEHOLD, missingRes.field());
        assertNull(missingRes.payload());

        // Part 3: DB schema NOT NULL + FK reject broken apartment linkage
        try (Connection admin = openAdminMain()) {
            assertThrows(SQLException.class, () -> {
                try (Statement s = admin.createStatement()) {
                    s.executeUpdate("INSERT INTO households (ma_ho, so_can_ho, ngay_nhan_nha) VALUES ('H-BAD-NULL', NULL, '2026-01-01')");
                }
            });
            assertThrows(SQLException.class, () -> {
                try (Statement s = admin.createStatement()) {
                    s.executeUpdate("INSERT INTO households (ma_ho, so_can_ho, ngay_nhan_nha) VALUES ('H-BAD-FK', 'P9999', '2026-01-01')");
                }
            });
        }

        // Part 4: Restricted desktop account has NO privilege to alter household data (1142)
        try (Connection r = openRestricted(); Statement s = r.createStatement()) {
            SQLException denied = assertThrows(SQLException.class, () ->
                    s.executeUpdate("UPDATE households SET so_can_ho = 'P0014' WHERE ma_ho = 'H-U19B'"));
            assertTrue(denied.getErrorCode() == 1142 || denied.getErrorCode() == 1143,
                    "Expected MySQL 1142/1143 UPDATE denied on households.so_can_ho, got " + denied.getErrorCode());
        }
        System.out.println("U19C_PASS=blankApt:INCOMPLETE_DATA,missingHh:NOT_FOUND,dbFkNotNull:ENFORCED,desktopUpdate:DENIED_1142_1143");
    }

    @Test
    void u20_upgradeOldFinanceFixtureUtilityActionsAndRollbackCompatibilityDrill() throws Exception {
        String u20Url = jdbcBaseUrl.replaceFirst("/\\?", "/" + u20Schema + "?");
        if (!u20Url.contains("/" + u20Schema)) {
            u20Url = jdbcBaseUrl + u20Schema;
        }
        try (Connection rootBase = openAdmin(jdbcBaseUrl); Statement s = rootBase.createStatement()) {
            s.executeUpdate("DROP DATABASE IF EXISTS `" + u20Schema + "`");
            s.executeUpdate("CREATE DATABASE `" + u20Schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        }

        List<String> preUs023Migrations = List.of(
                "database/schema.sql",
                "database/migrations/us001_household_apartment.sql",
                "database/migrations/us002_residents.sql",
                "database/migrations/us003_resident_version.sql",
                "database/migrations/us004_residence_history.sql",
                "database/migrations/us004_completion.sql",
                "database/migrations/us005_fee_types.sql",
                "database/migrations/us006_fee_rates.sql",
                "database/migrations/us007_billing.sql",
                "database/migrations/us008_receipts.sql",
                "database/migrations/us010_contributions.sql",
                "database/migrations/us013_account_version.sql",
                "database/migrations/us013_core_sessions.sql",
                "database/migrations/us019_audit_log.sql",
                "database/migrations/us019_desktop_audit.sql",
                "database/migrations/us022_vehicles.sql"
        );

        String snapBefore;
        String snapAfterUpgrade;
        String snapAfterUtility;
        String snapAfterRollbackDrill;
        try (Connection u20 = openAdmin(u20Url)) {
            for (String rel : preUs023Migrations) {
                Path p = repoRoot.resolve(rel);
                if (Files.exists(p)) {
                    execSqlScript(u20, p);
                }
            }
            seedOldFinanceFixture(u20);
            snapBefore = financeSnapshot(u20);

            // Confirm pre-upgrade has NO utility tables
            try (Statement s = u20.createStatement();
                 ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name LIKE 'utility_%'")) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1), "Pre-US-023 fixture must have 0 utility tables");
            }

            // Apply additive US-023 migration on top of old finance fixture
            execSqlScript(u20, repoRoot.resolve("database/migrations/us023_utilities.sql"));
            snapAfterUpgrade = financeSnapshot(u20);
            assertEquals(snapBefore, snapAfterUpgrade, "Additive US-023 upgrade must not alter old finance sources/totals");

            // Execute utility create + confirm actions on upgraded DB
            final String finalU20Url = u20Url;
            UtilityDAO u20Dao = new UtilityDAO(() -> openAdmin(finalU20Url));
            UtilityServiceImpl u20Svc = new UtilityServiceImpl(u20Dao, new RoleBasedAuthorizationService(null), FIXED_CLOCK);
            useAccount(acct71);
            String inv = "000U20-" + UUID.randomUUID().toString().substring(0, 8);
            var created = u20Svc.recordObligation(new UtilityRecordRequest(
                    UUID.randomUUID(), UtilityProvider.PWR_DEMO, inv, "H-U20-1", "2027-01",
                    new BigDecimal("250000.00")));
            assertEquals(UtilityResult.Status.SUCCESS, created.status());
            var confirmed = u20Svc.confirmFullReceipt(new UtilityConfirmFullRequest(
                    UUID.randomUUID(), created.payload().obligationId(), 0L));
            assertEquals(UtilityResult.Status.SUCCESS, confirmed.status());
            assertEquals(UtilityStatus.PAID, confirmed.payload().status());
            assertEquals(1L, confirmed.payload().version());

            snapAfterUtility = financeSnapshot(u20);
            assertEquals(snapBefore, snapAfterUtility, "Utility actions must not change old finance totals/counts");

            // Non-destructive rollback compatibility drill:
            // - NO DROP TABLE / DELETE ledger / state reset
            // - Utility records & audit remain readable by ADMIN (read-only) while write is denied
            useAccount(admin1);
            var readBack = u20Svc.getObligation(created.payload().obligationId());
            assertEquals(UtilityResult.Status.SUCCESS, readBack.status());
            assertEquals(UtilityStatus.PAID, readBack.payload().status());
            assertEquals("P0021", readBack.payload().entryApartmentCode());
            assertThrows(AccessDeniedException.class, () -> u20Svc.recordObligation(new UtilityRecordRequest(
                    UUID.randomUUID(), UtilityProvider.PWR_DEMO, "000U20-BLOCK", "H-U20-1", "2027-01",
                    new BigDecimal("100000.00"))));

            // Verify additive tables, ledger, confirmation, audit intact
            try (Statement s = u20.createStatement()) {
                try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM utility_obligations")) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
                try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM utility_full_confirmations")) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
                try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM utility_mutation_requests WHERE state='COMPLETED'")) {
                    assertTrue(rs.next());
                    assertEquals(2, rs.getInt(1));
                }
                try (ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM audit_logs WHERE action IN ('UTILITY_OBLIGATION_CREATE','UTILITY_FULL_CONFIRM')")) {
                    assertTrue(rs.next());
                    assertEquals(2, rs.getInt(1));
                }
            }
            snapAfterRollbackDrill = financeSnapshot(u20);
            assertEquals(snapBefore, snapAfterRollbackDrill, "Rollback compatibility drill must preserve old finance totals/counts");
            System.out.println("U20_PASS=schema:" + u20Schema + ",before:[" + snapBefore
                    + "],afterUpgrade:MATCH,afterUtility:MATCH,afterRollbackDrill:MATCH,utilRows:1,confRows:1,reqRows:2,auditRows:2");
        } finally {
            try (Connection rootBase = openAdmin(jdbcBaseUrl); Statement s = rootBase.createStatement()) {
                s.executeUpdate("DROP DATABASE IF EXISTS `" + u20Schema + "`");
            }
        }
    }
}
