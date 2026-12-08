package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.BillingDAO;
import com.bluemoon.dao.FeeRateDAO;
import com.bluemoon.dao.HouseholdDAO;
import com.bluemoon.dao.ReceiptDAO;
import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-019 AC04/AC05/AC07 (WBS 2.3.2.2.4): backup the *_test source, restore into a separate clean
 * bluemoon_restore_test database, compare. Never touches any database whose name does not end in _test.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
@Timeout(120)
class BackupRestoreMySqlIT {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-08T10:00:00Z"), ZoneOffset.UTC);
    private static final Account ADMIN = new Account(91, "backup-admin", "Quản Trị", Role.ADMIN);
    private static final Account ACCOUNTANT = new Account(92, "backup-acc", "Kế Toán", Role.ACCOUNTANT);
    private static final List<String> MIGRATIONS = List.of("database/schema.sql",
            "database/migrations/us001_household_apartment.sql", "database/migrations/us002_residents.sql",
            "database/migrations/us005_fee_types.sql", "database/migrations/us006_fee_rates.sql",
            "database/migrations/us007_billing.sql", "database/migrations/us008_receipts.sql",
            "database/migrations/us019_audit_log.sql");
    private static DatabaseConfig config;
    private static DatabaseConnection source;
    private static DatabaseConnection target;
    @TempDir Path temp;
    private BackupRestoreService service;

    @BeforeAll static void databases() throws Exception {
        config = DatabaseConfig.load();
        source = new DatabaseConnection(config);
        try (var c = source.getConnection()) { assertTrue(c.getCatalog().endsWith("_test")); }
        target = new DatabaseConnection(config.withUrl(
                config.url().replaceFirst("/[^/?]+(\\?|$)", "/bluemoon_restore_test$1")));
        apply(source, MIGRATIONS);
    }

    static void apply(DatabaseConnection db, List<String> files) throws Exception {
        for (var path : files) {
            var text = Files.readString(Path.of(path)).replaceAll("(?m)^\\s*--.*$", "");
            for (var command : text.split(";")) { if (!command.isBlank()) { sql(db, command); } }
        }
    }

    static void sql(DatabaseConnection db, String command) throws SQLException {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable test schema only");
            try (var s = c.createStatement()) { s.execute(command); }
        }
    }

    static long count(DatabaseConnection db, String query) throws SQLException {
        try (var c = db.getConnection(); var s = c.createStatement(); var r = s.executeQuery(query)) {
            r.next();
            return r.getLong(1);
        }
    }

    @BeforeEach void sampleDataAndCleanTarget() throws Exception {
        sql(source, "TRUNCATE TABLE audit_logs");
        for (var table : List.of("phieu_thu", "apartment_credit", "invoice_lines", "invoices", "billing_periods",
                "residents", "households", "apartments", "fee_rates", "fee_types", "users")) {
            sql(source, "DELETE FROM " + table);
        }
        apply(source, List.of("database/seed.sql", "database/migrations/us001_seed.sql", "database/migrations/us002_seed.sql"));
        sql(source, "INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES"
                + "(91,'backup-admin','$2a$10$notARealHashButLooksLikeOne000000000000000000000000000','Backup Admin','ADMIN'),"
                + "(92,'backup-acc','$2a$10$notARealHashButLooksLikeOne000000000000000000000000000','Backup Acc','ACCOUNTANT')");
        sql(source, "INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh,trang_thai) "
                + "VALUES('BK_FEE','Phí quản lý','BAT_BUOC','THEO_CAN_HO','DANG_AP_DUNG')");
        new FeeRateDAO(source).insert(new FeeRate(null, "BK_FEE", new BigDecimal("150000"), LocalDate.of(2026, 1, 1), null));
        SessionContext.setCurrentUser(ACCOUNTANT);
        assertTrue(new BillingServiceImpl(new BillingDAO(source), CLOCK).generatePeriod("2026-11").isSuccess());
        var invoice = new BillingDAO(source).findPeriod("2026-11").isPresent();
        assertTrue(invoice);
        var payments = new ReceiptServiceImpl(new ReceiptDAO(source, new SessionAuditTrail()), new RoleBasedAuthorizationService(null), CLOCK);
        var outstanding = payments.listOutstanding().data().orElseThrow().get(0);
        assertTrue(payments.recordPayment(new ReceiptForm(UUID.randomUUID().toString(), outstanding.maHoaDon(),
                "Nguyễn Văn Nộp", "200000", LocalDate.of(2026, 11, 8), PaymentMethod.TIEN_MAT, null)).isSuccess());
        SessionContext.setCurrentUser(ADMIN);
        new HouseholdDAO(source, new SessionAuditTrail()).insert(new HouseholdProfile(
                new Apartment("P2001", 20, new BigDecimal("66.00"), ApartmentStatus.DANG_O),
                new Household("HK-2001", "P2001", LocalDate.of(2025, 1, 1))));

        sql(source, "DROP DATABASE IF EXISTS bluemoon_restore_test");
        sql(source, "CREATE DATABASE bluemoon_restore_test CHARACTER SET utf8mb4");
        apply(target, MIGRATIONS);
        service = new BackupRestoreService(source, new RoleBasedAuthorizationService(null));
    }

    @AfterEach void logout() { SessionContext.clear(); }

    @AfterAll static void cleanup() throws Exception {
        sql(source, "DROP DATABASE IF EXISTS bluemoon_restore_test");
        for (var table : List.of("phieu_thu", "apartment_credit")) { sql(source, "DROP TABLE IF EXISTS " + table); }
    }

    private long targetRows() throws SQLException {
        long total = 0;
        for (var table : BackupRestoreService.TABLES) { total += count(target, "SELECT COUNT(*) FROM " + table); }
        return total;
    }

    @Test void ac04BackupThenRestoreIntoCleanTestDbMatchesRowsFkDataAndAudit() throws Exception {
        var dir = temp.resolve("bk");
        var backup = service.backup(dir);
        for (var table : BackupRestoreService.TABLES) {
            var text = Files.readString(dir.resolve(table + ".tsv"), StandardCharsets.UTF_8);
            assertFalse(text.contains("$2a$"), "credential hash leaked in " + table);
        }
        assertTrue(backup.rows().get("residents") > 0);
        assertTrue(backup.rows().get("phieu_thu") > 0);
        assertTrue(backup.rows().get("audit_logs") > 0);

        var restored = service.restore(dir, target);
        assertEquals(backup.rows(), restored.rows());
        for (var table : BackupRestoreService.TABLES) {
            assertEquals(backup.rows().get(table), count(target, "SELECT COUNT(*) FROM " + table), table);
        }
        // Spot-check content and relations, independent of the service's own checksum comparison.
        assertEquals(0, count(target, "SELECT COUNT(*) FROM residents r LEFT JOIN households h ON h.ma_ho = r.ma_ho WHERE h.ma_ho IS NULL"));
        assertEquals(0, count(target, "SELECT COUNT(*) FROM phieu_thu p LEFT JOIN invoices i ON i.ma_hoa_don = p.ma_hoa_don WHERE i.ma_hoa_don IS NULL"));
        assertEquals(count(source, "SELECT SUM(tong_tien) + SUM(da_thanh_toan) FROM invoices"),
                count(target, "SELECT SUM(tong_tien) + SUM(da_thanh_toan) FROM invoices"));
        assertEquals(0, count(target, "SELECT COUNT(*) FROM users WHERE password_hash <> '" + BackupRestoreService.NO_CREDENTIAL + "'"));
        assertEquals(1, count(target, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_BACKUP' AND outcome = 'STARTED'"));
        assertEquals(count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'PAYMENT_RECORD'"),
                count(target, "SELECT COUNT(*) FROM audit_logs WHERE action = 'PAYMENT_RECORD'"));
        // Intent and result rows in the application database.
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_BACKUP' AND outcome = 'SUCCESS' AND actor_username = 'backup-admin'"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'STARTED'"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'SUCCESS'"));
    }

    @Test void ac07TargetWithDataIsRefusedAndLeftUnchanged() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        service.restore(dir, target);
        long before = targetRows();
        var refused = assertThrows(BackupRestoreService.Refused.class, () -> service.restore(dir, target));
        assertTrue(refused.getMessage().contains("không sạch"), refused.getMessage());
        assertEquals(before, targetRows());
    }

    @Test void ac07TamperedBackupIsRefusedBeforeAnyWrite() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        var file = dir.resolve("residents.tsv");
        Files.writeString(file, Files.readString(file).replaceFirst("\t", "\tX"));
        var refused = assertThrows(BackupRestoreService.Refused.class, () -> service.restore(dir, target));
        assertTrue(refused.getMessage().contains("checksum"), refused.getMessage());
        assertEquals(0, targetRows());
        assertEquals(0, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE'"));
    }

    @Test void ac07IncompatibleTargetSchemaIsRefused() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        sql(target, "ALTER TABLE residents ADD COLUMN extra_col INT NULL");
        var refused = assertThrows(BackupRestoreService.Refused.class, () -> service.restore(dir, target));
        assertTrue(refused.getMessage().contains("Schema"), refused.getMessage());
        assertEquals(0, targetRows());
    }

    @Test void ac07ApplicationOrNonTestDatabaseIsNeverATarget() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        long sourceRows = count(source, "SELECT COUNT(*) FROM residents");
        assertThrows(BackupRestoreService.Refused.class, () -> service.restore(dir, source));
        var system = new DatabaseConnection(config.withUrl(config.url().replaceFirst("/[^/?]+(\\?|$)", "/mysql$1")));
        assertThrows(BackupRestoreService.Refused.class, () -> service.restore(dir, system));
        assertEquals(sourceRows, count(source, "SELECT COUNT(*) FROM residents"));
    }

    @Test void ac02NonAdminCannotBackupOrRestore() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        SessionContext.setCurrentUser(ACCOUNTANT);
        assertThrows(AccessDeniedException.class, () -> service.backup(temp.resolve("other")));
        assertThrows(AccessDeniedException.class, () -> service.restore(dir, target));
        assertFalse(Files.exists(temp.resolve("other")));
        assertEquals(0, targetRows());
        SessionContext.clear();
        assertThrows(AccessDeniedException.class, () -> service.backup(temp.resolve("other")));
    }

    @Test void ac05NoIntentAuditMeansNoBackupAndNoRestore() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        var noAudit = new BackupRestoreService(source, new RoleBasedAuthorizationService(null),
                new SessionAuditTrail(Optional::empty, CLOCK), CLOCK);
        assertThrows(BackupRestoreService.Refused.class, () -> noAudit.backup(temp.resolve("second")));
        assertFalse(Files.exists(temp.resolve("second")));
        assertThrows(BackupRestoreService.Refused.class, () -> noAudit.restore(dir, target));
        assertEquals(0, targetRows());
    }
}
