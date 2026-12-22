package com.bluemoon.services;

import com.bluemoon.config.BackupPolicy;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-019 AC02/AC04/AC05/AC07 (WBS 2.3.2.2.4) and the Lead 08/12 environment guard: backup the marked *_test source,
 * restore into a separate clean, marked bluemoon_restore_test, compare. The service runs with a SELECT/INSERT-only
 * account; root is used for fixtures only. Never touches any database whose name does not end in _test.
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
            "database/migrations/us003_resident_version.sql", "database/migrations/us019_audit_log.sql", "database/migrations/us019_desktop_audit.sql");
    private static DatabaseConfig config;
    private static OwnedTestDatabaseHarness harness;
    private static DatabaseConnection admin, adminTarget;   // root on harness-owned DBs only
    private static DatabaseConnection source, target;       // least-privilege per-run account used by the service
    private static String sourceDb, restoreDb;
    private static BackupPolicy policy;
    /**
     * AC11 fixture. SYNTHETIC_TEST_ONLY: a registry written to a temp folder for the database this test builds,
     * so the mechanism can be exercised. It is not an approval; the tracked registry has no approved entry.
     */
    private static final String MARK_SAMPLE = "database/test-env/mark_sample.sql";
    private static final String MARK_TARGET = "database/test-env/mark_restore_target.sql";
    private static final String FIXTURE_ID = "SYNTHETIC-TEST-ONLY-backup-it";
    private static final String FIXTURE_COMMIT = "0123456789abcdef0123456789abcdef01234567";
    private static final String FIXTURE_BY = "SYNTHETIC_TEST_ONLY (not an approval)";
    private static final String FIXTURE_REF = "test-only:BackupRestoreMySqlIT";
    private final Map<String, String> fixtureChecksums = new LinkedHashMap<>();
    private String fixtureSha;
    @TempDir Path temp;
    private BackupRestoreService service;

    @BeforeAll static void databases() throws Exception {
        config = DatabaseConfig.load();
        harness = OwnedTestDatabaseHarness.initialize(config, BackupRestoreMySqlIT.class.getName());
        sourceDb = harness.createOwnedDatabase("bm_bk_src", "SOURCE");
        restoreDb = harness.createOwnedDatabase("bm_bk_dst", "RESTORE_TARGET");
        admin = harness.adminConnectionFor(sourceDb);
        adminTarget = harness.adminConnectionFor(restoreDb);
        var limitedAccount = harness.createOwnedLimitedUser(List.of(sourceDb, restoreDb));
        var limited = config.withAccount(limitedAccount.username(), limitedAccount.password());
        source = new DatabaseConnection(limited.withUrl(harness.urlFor(sourceDb)));
        target = new DatabaseConnection(limited.withUrl(harness.urlFor(restoreDb)));
    }

    /** Writes the temp registry with one entry and returns its manifest checksum. */
    private String approve(Map<String, String> checksums, String by, String ref) throws Exception {
        var registry = new Properties();
        registry.setProperty(FIXTURE_ID + ".source_commit", FIXTURE_COMMIT);
        registry.setProperty(FIXTURE_ID + ".confirmed_by", by);
        registry.setProperty(FIXTURE_ID + ".approval_ref", ref);
        checksums.forEach((table, sha) -> registry.setProperty(FIXTURE_ID + "." + table + ".sha256", sha));
        try (var out = Files.newBufferedWriter(policy.datasetRegistry(), StandardCharsets.UTF_8)) { registry.store(out, "SYNTHETIC_TEST_ONLY"); }
        return BackupRestoreService.entrySha256(registry, FIXTURE_ID);
    }

    /** The tracked SAMPLE marker script, with the session variables it expects filled in. */
    private static void markSample(DatabaseConnection db, String id, String commit, String sha, String by) throws Exception {
        var text = Files.readString(Path.of(MARK_SAMPLE), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*--.*$", "");
        for (var value : new String[][] {{"@manifest_id", id}, {"@source_commit", commit}, {"@manifest_sha256", sha}, {"@confirmed_by", by}}) {
            text = text.replace(value[0], value[1] == null ? "NULL" : "'" + value[1].replace("'", "''") + "'");
        }
        executeScriptInSingleSession(db, text);
    }

    private void markSample(DatabaseConnection db) throws Exception { markSample(db, FIXTURE_ID, FIXTURE_COMMIT, fixtureSha, FIXTURE_BY); }

    static String url(String database) { return config.url().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1"); }

    static BackupRestoreService service(DatabaseConnection db, BackupPolicy p) {
        return new BackupRestoreService(db, new RoleBasedAuthorizationService(null), new SessionAuditTrail(), Clock.systemUTC(), p);
    }

    static void apply(DatabaseConnection db, List<String> files) throws Exception {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable test schema only");
            try (var s = c.createStatement()) {
                s.execute("SET NAMES utf8mb4");
                for (var path : files) {
                    var text = Files.readString(Path.of(path), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*--.*$", "");
                    for (var command : text.split(";")) {
                        if (!command.isBlank()) { s.execute(command); }
                    }
                }
            }
        }
    }

    private static void executeScriptInSingleSession(DatabaseConnection db, String script) throws SQLException {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable test schema only");
            try (var s = c.createStatement()) {
                s.execute("SET NAMES utf8mb4");
                for (var command : script.split(";")) {
                    if (!command.isBlank()) { s.execute(command); }
                }
            }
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
        harness.recreateOwnedDatabase(sourceDb);
        apply(admin, MIGRATIONS);
        apply(admin, List.of("database/seed.sql", "database/migrations/us001_seed.sql", "database/migrations/us002_seed.sql"));
        sql(admin, "INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES"
                + "(91,'backup-admin','$2a$10$notARealHashButLooksLikeOne000000000000000000000000000','Backup Admin','ADMIN'),"
                + "(92,'backup-acc','$2a$10$notARealHashButLooksLikeOne000000000000000000000000000','Backup Acc','ACCOUNTANT')");
        sql(admin, "INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh,trang_thai) "
                + "VALUES('BK_FEE','Phí quản lý','BAT_BUOC','THEO_CAN_HO','DANG_AP_DUNG')");
        new FeeRateDAO(admin).insert(new FeeRate(null, "BK_FEE", new BigDecimal("150000"), LocalDate.of(2026, 1, 1), null));
        SessionContext.setCurrentUser(ACCOUNTANT);
        assertTrue(new BillingServiceImpl(new BillingDAO(admin), CLOCK).generatePeriod("2026-11").isSuccess());
        var invoice = new BillingDAO(admin).findPeriod("2026-11").isPresent();
        assertTrue(invoice);
        var payments = new ReceiptServiceImpl(new ReceiptDAO(admin, new SessionAuditTrail()), new RoleBasedAuthorizationService(null), CLOCK);
        var outstanding = payments.listOutstanding().data().orElseThrow().get(0);
        assertTrue(payments.recordPayment(new ReceiptForm(UUID.randomUUID().toString(), outstanding.maHoaDon(),
                "Nguyễn Văn Nộp", "200000", LocalDate.of(2026, 11, 8), PaymentMethod.TIEN_MAT, null)).isSuccess());
        SessionContext.setCurrentUser(ADMIN);
        new HouseholdDAO(admin, new SessionAuditTrail()).insert(new HouseholdProfile(
                new Apartment("P2001", 20, new BigDecimal("66.00"), ApartmentStatus.DANG_O),
                new Household("HK-2001", "P2001", LocalDate.of(2025, 1, 1))));

        policy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, restoreDb), temp.resolve("approved-datasets.properties"));
        fixtureChecksums.clear();
        try (var c = admin.getConnection()) {
            for (var table : BackupRestoreService.DATASET_TABLES) { fixtureChecksums.put(table, BackupRestoreService.checksum(c, table)); }
        }
        fixtureSha = approve(fixtureChecksums, FIXTURE_BY, FIXTURE_REF);
        markSample(admin);

        harness.recreateOwnedDatabase(restoreDb);
        apply(adminTarget, MIGRATIONS);
        apply(adminTarget, List.of(MARK_TARGET));
        service = service(source, policy);
    }

    @AfterEach void logout() { SessionContext.clear(); }

    @AfterAll static void cleanup() throws Exception {
        if (harness != null) {
            try {
                harness.cleanupOwnedResources();
            } finally {
                harness = null;
                admin = null;
                adminTarget = null;
                source = null;
                target = null;
                sourceDb = null;
                restoreDb = null;
            }
        }
    }

    private long audits(String action) throws SQLException {
        return count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = '" + action + "'");
    }

    /** Refused before reading or writing anything: no backup folder, no audit row. */
    private void assertBackupRefused(BackupRestoreService s, String reason) throws SQLException {
        var dir = temp.resolve("refused-" + UUID.randomUUID());
        var refused = assertThrows(BackupRestoreService.Refused.class, () -> s.backup(dir));
        assertTrue(refused.getMessage().contains(reason), refused.getMessage());
        assertFalse(Files.exists(dir));
        assertEquals(0, audits("DATA_BACKUP"));
    }

    private void assertRestoreRefused(BackupRestoreService s, Path dir, DatabaseConnection into, String reason) throws SQLException {
        var refused = assertThrows(BackupRestoreService.Refused.class, () -> s.restore(dir, into));
        assertTrue(refused.getMessage().contains(reason), refused.getMessage());
        assertEquals(0, targetRows());
        assertEquals(0, audits("DATA_RESTORE"));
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
        sql(adminTarget, "ALTER TABLE residents ADD COLUMN extra_col INT NULL");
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
                new SessionAuditTrail(Optional::empty, CLOCK), CLOCK, policy);
        assertThrows(BackupRestoreService.Refused.class, () -> noAudit.backup(temp.resolve("second")));
        assertFalse(Files.exists(temp.resolve("second")));
        assertThrows(BackupRestoreService.Refused.class, () -> noAudit.restore(dir, target));
        assertEquals(0, targetRows());
    }

    // ---- Lead 08/12 environment guard: refused before any business table is read or any row is written ----

    @Test void guard1SourceWithoutMarkerIsRefused() throws Exception {
        sql(admin, "DROP TABLE bluemoon_environment");
        assertBackupRefused(service, "chưa có marker");
    }

    @Test void guard2WrongMarkerRoleOrDatabaseIsRefused() throws Exception {
        sql(admin, "UPDATE bluemoon_environment SET kind = 'RESTORE_TARGET'");
        assertBackupRefused(service, "không phải SAMPLE");
        sql(admin, "UPDATE bluemoon_environment SET kind = 'SAMPLE', database_name = 'copied_from_test'");
        assertBackupRefused(service, "không phải SAMPLE");
    }

    @Test void guard3And4SampleMarkedDemoOrProductionDatabaseIsStillRefused() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");
        // Even when misconfigured as trusted and marked, demo/prod names are refused; an unlisted DB is refused too.
        for (var prefix : List.of("bm_bk_demo", "bm_bk_production", "bm_bk_unlisted")) {
            var name = harness.createOwnedNegativeGuardDatabase(prefix, "GUARD_NEG");
            var trusted = prefix.contains("unlisted") ? policy
                    : new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, restoreDb, name), policy.datasetRegistry());
            try {
                // root connection: the scope check comes before the account check, so the refusal is for the name.
                var db = harness.adminConnectionFor(name);
                markSample(db);
                assertBackupRefused(service(db, trusted), "không thuộc phạm vi test");
                sql(db, "DROP TABLE bluemoon_environment");
                apply(db, List.of(MARK_TARGET));
                assertRestoreRefused(service(source, trusted), dir, db, "không thuộc phạm vi test");
                assertEquals(0, count(db, "SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() "
                        + "AND TABLE_NAME NOT IN ('bluemoon_environment', '" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "')"));
            } finally {
                harness.dropOwnedDatabase(name);
            }
        }
    }

    @Test void guard5NonTestApplicationEnvironmentIsRefused() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");
        for (var env : List.of("DEMO", "PRODUCTION", "", "test")) {
            var outside = service(source, new BackupPolicy(env, policy.testDatabases(), policy.datasetRegistry()));
            assertBackupRefused(outside, "môi trường TEST");
            assertRestoreRefused(outside, dir, target, "môi trường TEST");
        }
    }

    @Test void guard7RestoreTargetWithoutRestoreTargetMarkerIsRefused() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");
        sql(adminTarget, "DROP TABLE bluemoon_environment");
        assertRestoreRefused(service, dir, target, "chưa có marker");
        markSample(adminTarget);
        assertRestoreRefused(service, dir, target, "không phải RESTORE_TARGET");
    }

    @Test void guardAccountWithMoreThanSelectInsertIsRefused() throws Exception {
        assertBackupRefused(service(admin, policy), "quyền vượt mức");
        var dir = temp.resolve("bk");
        service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");
        assertRestoreRefused(service, dir, adminTarget, "quyền vượt mức");
    }

    @Test void guard8VerificationMismatchInsideTheTransactionRollsBack() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        // Passes checksum/row checks, inserts fine, but DECIMAL(19,2) re-reads as 150000.00: the post-insert
        // comparison with the manifest must fail and roll every table back.
        var manifest = new Properties();
        try (var in = Files.newBufferedReader(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) { manifest.load(in); }
        int price = List.of(manifest.getProperty("fee_rates.columns").split(",")).indexOf("don_gia");
        var file = dir.resolve("fee_rates.tsv");
        var lines = new java.util.ArrayList<String>();
        for (var line : Files.readString(file, StandardCharsets.UTF_8).split("\n")) {
            var cells = line.split("\t", -1);
            cells[price] = cells[price].replace(".00", "");
            lines.add(String.join("\t", cells));
        }
        var bytes = (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8);
        Files.write(file, bytes);
        manifest.setProperty("fee_rates.sha256", BackupRestoreService.sha256(bytes));
        fixtureChecksums.put("fee_rates", BackupRestoreService.sha256(bytes)); // keep provenance consistent: reach the insert
        manifest.setProperty("provenance.manifest_sha256", approve(fixtureChecksums, FIXTURE_BY, FIXTURE_REF));
        try (var out = Files.newBufferedWriter(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) { manifest.store(out, null); }

        var refused = assertThrows(BackupRestoreService.Refused.class, () -> service.restore(dir, target));
        assertTrue(refused.getMessage().contains("không khớp manifest"), refused.getMessage());
        assertEquals(0, targetRows());
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'STARTED'"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'FAILED'"));
        assertEquals(0, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'SUCCESS'"));
    }

    // ---- US-019-S2-AC11 provenance -----------------------------------------------------------------------------

    @Test void ac11BackupCarriesTheApprovedProvenanceAndRestoreAcceptsIt() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        var manifest = new Properties();
        try (var in = Files.newBufferedReader(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) { manifest.load(in); }
        assertEquals(FIXTURE_ID, manifest.getProperty("provenance.manifest_id"));
        assertEquals(FIXTURE_COMMIT, manifest.getProperty("provenance.source_commit"));
        assertEquals(fixtureSha, manifest.getProperty("provenance.manifest_sha256"));
        assertEquals(FIXTURE_BY, manifest.getProperty("provenance.confirmed_by"));
        assertEquals(FIXTURE_REF, manifest.getProperty("provenance.approval_ref"));
        for (var table : BackupRestoreService.DATASET_TABLES) { assertEquals(fixtureChecksums.get(table), manifest.getProperty(table + ".sha256"), table); }
        assertTrue(service.restore(dir, target).rows().get("residents") > 0);
    }

    @Test void ac11TrackedRegistryHasNoApprovedDatasetSoBackupIsRefused() throws Exception {
        var tracked = new BackupPolicy(BackupPolicy.TEST, policy.testDatabases(), BackupPolicy.APPROVED_DATASETS);
        assertBackupRefused(service(source, tracked), "chưa được phê duyệt");
        assertBackupRefused(service(source, new BackupPolicy(BackupPolicy.TEST, policy.testDatabases(), temp.resolve("missing"))),
                "Không đọc được danh sách");
    }

    @Test void ac11MarkerWithoutProvenanceIsRefused() throws Exception {
        sql(admin, "DROP TABLE bluemoon_environment");   // a marker created before AC11: no provenance columns
        sql(admin, "CREATE TABLE bluemoon_environment (id TINYINT PRIMARY KEY, kind VARCHAR(20), database_name VARCHAR(64))");
        sql(admin, "INSERT INTO bluemoon_environment VALUES (1, 'SAMPLE', DATABASE())");
        assertBackupRefused(service, "thiếu provenance");
        sql(admin, "DROP TABLE bluemoon_environment");   // the tracked script refuses a SAMPLE marker without values
        assertThrows(SQLException.class, () -> markSample(admin, FIXTURE_ID, FIXTURE_COMMIT, fixtureSha, null));
        assertThrows(SQLException.class, () -> markSample(admin, FIXTURE_ID, "", fixtureSha, FIXTURE_BY));
    }

    @Test void ac11MarkerValuesMustEqualTheApprovedEntry() throws Exception {
        for (var change : List.of("manifest_id = 'OTHER-DATASET'", "source_commit = 'ffffffffffffffffffffffffffffffffffffffff'",
                "manifest_sha256 = '" + "0".repeat(64) + "'", "confirmed_by = 'Someone Else'")) {
            sql(admin, "DROP TABLE bluemoon_environment");
            markSample(admin);
            sql(admin, "UPDATE bluemoon_environment SET " + change);
            assertBackupRefused(service, change.startsWith("manifest_id") ? "chưa được phê duyệt" : "không khớp manifest đã phê duyệt");
        }
    }

    @Test void ac11RegistryEntryWithoutConfirmerOrApprovalReferenceIsRefused() throws Exception {
        for (var entry : List.of(new String[] {" ", FIXTURE_REF}, new String[] {FIXTURE_BY, ""})) {
            var sha = approve(fixtureChecksums, entry[0], entry[1]);
            sql(admin, "DROP TABLE bluemoon_environment");
            markSample(admin, FIXTURE_ID, FIXTURE_COMMIT, sha, entry[0].isBlank() ? "x" : entry[0]);
            assertBackupRefused(service, "chưa được phê duyệt");
        }
        var missingTable = new LinkedHashMap<>(fixtureChecksums);
        missingTable.remove("residents");
        approve(missingTable, FIXTURE_BY, FIXTURE_REF);
        assertBackupRefused(service, "thiếu checksum bảng residents");
    }

    @Test void ac11DataThatDiffersFromTheApprovedDatasetIsRefused() throws Exception {
        sql(admin, "UPDATE residents SET ho_ten = CONCAT(ho_ten, ' X') ORDER BY ma_nhan_khau LIMIT 1");
        assertBackupRefused(service, "Dữ liệu bảng residents khác bộ dữ liệu mẫu đã phê duyệt");
        sql(admin, "UPDATE residents SET ho_ten = LEFT(ho_ten, CHAR_LENGTH(ho_ten) - 2) ORDER BY ma_nhan_khau LIMIT 1");
        sql(admin, "INSERT INTO apartments(so_can_ho, tang, dien_tich, trang_thai) VALUES ('P2999', 29, 70.00, 'CAN_HO_TRONG')");
        assertBackupRefused(service, "Dữ liệu bảng apartments khác");
    }

    @Test void ac11RestoreOfABackupWithoutMatchingProvenanceIsRefusedBeforeAnyWrite() throws Exception {
        var dir = temp.resolve("bk");
        service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");
        var manifest = new Properties();
        try (var in = Files.newBufferedReader(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) { manifest.load(in); }
        for (var change : List.of(new String[] {"provenance.manifest_id", ""}, new String[] {"provenance.confirmed_by", "Someone Else"},
                new String[] {"provenance.source_commit", "f".repeat(40)})) {
            var edited = (Properties) manifest.clone();
            edited.setProperty(change[0], change[1]);
            try (var out = Files.newBufferedWriter(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) { edited.store(out, null); }
            assertRestoreRefused(service, dir, target, change[1].isEmpty() ? "Thiếu provenance" : "không khớp bộ dữ liệu mẫu đã phê duyệt");
        }
        // A backup that is internally consistent but holds other data than the approved dataset.
        try (var out = Files.newBufferedWriter(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) { manifest.store(out, null); }
        var changed = new LinkedHashMap<>(fixtureChecksums);
        changed.put("residents", "0".repeat(64));
        manifest.setProperty("provenance.manifest_sha256", approve(changed, FIXTURE_BY, FIXTURE_REF));
        try (var out = Files.newBufferedWriter(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) { manifest.store(out, null); }
        assertRestoreRefused(service, dir, target, "không khớp bộ dữ liệu mẫu đã phê duyệt");
    }

    // ---- Test-harness isolation regressions (schema parity + clean rebuild after prior suite state) ----

    @Test void fixtureSchemaIncludesResidentVersionAndMatchesRestoreTarget() throws Exception {
        try (var src = source.getConnection(); var dst = target.getConnection()) {
            var sourceResidentColumns = BackupRestoreService.columns(src, "residents");
            var targetResidentColumns = BackupRestoreService.columns(dst, "residents");
            assertTrue(sourceResidentColumns.contains("version"), "source residents must include us003 version column");
            assertTrue(targetResidentColumns.contains("version"), "restore target residents must include us003 version column");
            for (var table : BackupRestoreService.TABLES) {
                assertEquals(BackupRestoreService.columns(src, table), BackupRestoreService.columns(dst, table),
                        "Source and restore target columns must match for " + table);
            }
        }
        // Clean rebuild resets AUTO_INCREMENT and leaves no leftover rows from any earlier suite.
        assertEquals(5, count(source, "SELECT COUNT(*) FROM users"));
        assertEquals(0, count(source, "SELECT COUNT(*) FROM users WHERE username = 'sampleadmin'"));
        assertEquals(1, count(source, "SELECT MIN(ma_nhan_khau) FROM residents"));
        assertEquals(5, count(source, "SELECT MAX(ma_nhan_khau) FROM residents"));
    }

    @Test void setupIsolatesDirtySourceSchemaFkChildrenAndLeftoverRowsFromPriorSuite() throws Exception {
        // Simulate leftover state from a prior suite (e.g., ApprovedDatasetV2MySqlIT + US-004 append-only FK child
        // + schema drift + extra rows + different marker).
        sql(admin, "ALTER TABLE residents ADD COLUMN prior_suite_extra_col INT NULL");
        sql(admin, "CREATE TABLE prior_suite_fk_child ("
                + "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, "
                + "ma_nhan_khau BIGINT NOT NULL, "
                + "CONSTRAINT fk_prior_suite_resident FOREIGN KEY (ma_nhan_khau) REFERENCES residents (ma_nhan_khau))");
        sql(admin, "CREATE TRIGGER trg_prior_suite_no_delete BEFORE DELETE ON prior_suite_fk_child FOR EACH ROW "
                + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'append-only prior suite table'");
        sql(admin, "INSERT INTO prior_suite_fk_child(ma_nhan_khau) SELECT ma_nhan_khau FROM residents ORDER BY ma_nhan_khau LIMIT 1");
        sql(admin, "INSERT INTO users(username,password_hash,ho_ten,role,trang_thai) "
                + "VALUES('sampleadmin','!test-only-no-login','Prior Suite User','ADMIN','LOCKED')");
        sql(admin, "INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('P2998',29,99.00,'CAN_HO_TRONG')");
        sql(admin, "UPDATE bluemoon_environment SET manifest_id = 'SAMPLE-TESTONLY-0900c5a'");

        // Re-running fixture setup must completely rebuild a clean source and restore target with matching schema.
        sampleDataAndCleanTarget();

        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.TABLES "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'prior_suite_fk_child'"));
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'residents' AND COLUMN_NAME = 'prior_suite_extra_col'"));
        assertEquals(0, count(source, "SELECT COUNT(*) FROM users WHERE username = 'sampleadmin'"));
        assertEquals(0, count(source, "SELECT COUNT(*) FROM apartments WHERE so_can_ho = 'P2998'"));
        assertEquals(1, count(source, "SELECT MIN(ma_nhan_khau) FROM residents"));

        var dir = temp.resolve("bk-after-dirty");
        var backup = service.backup(dir);
        var restored = service.restore(dir, target);
        assertEquals(backup.rows(), restored.rows());
        assertEquals(5, count(target, "SELECT COUNT(*) FROM residents"));
    }

    // ---- PR #72 security guard tests: provable ownership, no blind _test drops, safe failed-setup cleanup ----

    @Test void guardRefusesDroppingPreExistingTestDatabaseAndPreservesItsData() throws Exception {
        // Create an independent pre-existing *_test DB owned by another harness instance (simulating another suite/owner).
        var foreignOwner = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.other.ForeignSuite");
        String foreignDb = foreignOwner.createOwnedDatabase("bm_bk_preexist", "FOREIGN");
        var foreignConn = foreignOwner.adminConnectionFor(foreignDb);
        try {
            sql(foreignConn, "CREATE TABLE sentinel_data (id INT PRIMARY KEY, note VARCHAR(50))");
            sql(foreignConn, "INSERT INTO sentinel_data VALUES (1, 'must-not-be-dropped')");

            // Even though foreignDb ends in _test, our harness MUST refuse drop, recreate, or adopting its name.
            assertThrows(SecurityException.class, () -> harness.dropOwnedDatabase(foreignDb));
            assertThrows(SecurityException.class, () -> harness.recreateOwnedDatabase(foreignDb));
            assertThrows(SQLException.class,
                    () -> harness.createOwnedDatabaseExact(foreignDb, "COLLISION", false, null));
            assertFalse(harness.ownedDatabaseNames().contains(foreignDb));

            // Pre-existing DB and its data must remain 100% intact.
            assertEquals(1, count(foreignConn, "SELECT COUNT(*) FROM sentinel_data WHERE note = 'must-not-be-dropped'"));
        } finally {
            foreignOwner.cleanupOwnedResources();
        }
    }

    @Test void guardRefusesDroppingSharedConfiguredDatabaseAndLeavesItUntouched() throws Exception {
        String configuredDb = harness.protectedConfiguredDb();
        assertNotEquals(configuredDb, sourceDb, "Owned source DB must never reuse the shared configured DB");
        assertNotEquals(configuredDb, restoreDb, "Owned restore DB must never reuse the shared configured DB");
        assertFalse(harness.ownedDatabaseNames().contains(configuredDb));

        // Any attempt to drop, recreate, or register the configured/shared DB must be refused.
        assertThrows(SecurityException.class, () -> harness.dropOwnedDatabase(configuredDb));
        assertThrows(SecurityException.class, () -> harness.recreateOwnedDatabase(configuredDb));
        assertThrows(SecurityException.class,
                () -> harness.createOwnedDatabaseExact(configuredDb, "SHARED", false, null));

        // Put a sentinel table in the configured/shared DB and verify rebuilding our fixture never touches it.
        var sharedConn = new DatabaseConnection(config);
        String sentinelTable = "bm_shared_sentinel_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        sql(sharedConn, "CREATE TABLE `" + sentinelTable + "` (id INT PRIMARY KEY)");
        try {
            sql(sharedConn, "INSERT INTO `" + sentinelTable + "` VALUES (42)");
            sampleDataAndCleanTarget();
            assertEquals(1, count(sharedConn, "SELECT COUNT(*) FROM `" + sentinelTable + "` WHERE id = 42"));
        } finally {
            sql(sharedConn, "DROP TABLE IF EXISTS `" + sentinelTable + "`");
        }
    }

    @Test void guardRefusesWrongOwnershipTokenClassDatabaseNameServerUuidNonceStatusOrMissingTable() throws Exception {
        var testHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.GuardProbeIT");
        String probeDb = testHarness.createOwnedDatabase("bm_bk_probe", "PROBE");
        var probeConn = testHarness.adminConnectionFor(probeDb);
        try {
            sql(probeConn, "CREATE TABLE probe_sentinel (id INT PRIMARY KEY)");
            sql(probeConn, "INSERT INTO probe_sentinel VALUES (7)");

            String origToken;
            String origNonce;
            try (var c = probeConn.getConnection();
                 var s = c.createStatement();
                 var rs = s.executeQuery("SELECT run_token, ownership_nonce FROM `"
                         + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` WHERE id = 1")) {
                assertTrue(rs.next());
                origToken = rs.getString(1);
                origNonce = rs.getString(2);
            }

            // 1) Wrong run_token (simulating another run's ownership record).
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET run_token = '" + "f".repeat(64) + "'");
            assertThrows(SecurityException.class, () -> testHarness.dropOwnedDatabase(probeDb));
            assertEquals(1, count(probeConn, "SELECT COUNT(*) FROM probe_sentinel"));
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET run_token = '" + origToken + "'");

            // 2) Wrong ownership_nonce (simulating a recreated/replaced DB reusing run_token).
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET ownership_nonce = '" + "e".repeat(64) + "'");
            assertThrows(SecurityException.class, () -> testHarness.dropOwnedDatabase(probeDb));
            assertEquals(1, count(probeConn, "SELECT COUNT(*) FROM probe_sentinel"));
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET ownership_nonce = '" + origNonce + "'");

            // 3) Wrong status (PROVISIONING instead of CONFIRMED).
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET status = 'PROVISIONING'");
            assertThrows(SecurityException.class, () -> testHarness.dropOwnedDatabase(probeDb));
            assertEquals(1, count(probeConn, "SELECT COUNT(*) FROM probe_sentinel"));
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET status = 'CONFIRMED'");

            // 4) Wrong harness_class.
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET harness_class = 'com.other.Class'");
            assertThrows(SecurityException.class, () -> testHarness.dropOwnedDatabase(probeDb));
            assertEquals(1, count(probeConn, "SELECT COUNT(*) FROM probe_sentinel"));
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET harness_class = '" + testHarness.ownerClass() + "'");

            // 5) Wrong database_name (simulating a database cloned/copied from an owned DB).
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET database_name = 'cloned_other_test'");
            assertThrows(SecurityException.class, () -> testHarness.dropOwnedDatabase(probeDb));
            assertEquals(1, count(probeConn, "SELECT COUNT(*) FROM probe_sentinel"));
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET database_name = '" + probeDb + "'");

            // 6) Wrong server_uuid.
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET server_uuid = '00000000-0000-0000-0000-000000000000'");
            assertThrows(SecurityException.class, () -> testHarness.dropOwnedDatabase(probeDb));
            assertEquals(1, count(probeConn, "SELECT COUNT(*) FROM probe_sentinel"));
            sql(probeConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET server_uuid = '" + testHarness.serverUuid() + "'");

            // 7) Missing ownership table (temporarily renamed aside so no unguarded DROP or blind restamp is used).
            sql(probeConn, "RENAME TABLE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` TO `"
                    + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "_bak`");
            assertThrows(SecurityException.class, () -> testHarness.dropOwnedDatabase(probeDb));
            assertEquals(1, count(probeConn, "SELECT COUNT(*) FROM probe_sentinel"));
            assertFalse(testHarness.manualCleanupNotices().isEmpty());
            sql(probeConn, "RENAME TABLE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "_bak` TO `"
                    + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "`");
        } finally {
            testHarness.cleanupOwnedResources();
        }
        assertTrue(testHarness.manualCleanupNotices().isEmpty());
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + probeDb + "'"));
    }

    @Test void guardRefusesInvalidConfigurationAndPreExistingCreateCollision() throws Exception {
        // Misconfigured non-_test catalog (mysql system DB) must fail closed before any DDL.
        var badConfig = config.withUrl(config.url().replaceFirst("/[^/?]+(\\?|$)", "/mysql$1"));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.initialize(badConfig, BackupRestoreMySqlIT.class.getName()));

        // Demo/prod-named catalog must fail closed even if it ends with _test.
        var demoName = harness.createOwnedNegativeGuardDatabase("bm_bk_demo_cfg", "CFG_NEG");
        try {
            var demoConfig = config.withUrl(harness.urlFor(demoName));
            assertThrows(SecurityException.class,
                    () -> OwnedTestDatabaseHarness.initialize(demoConfig, BackupRestoreMySqlIT.class.getName()));
        } finally {
            harness.dropOwnedDatabase(demoName);
        }
    }

    @Test void guardCleanupDoesNothingDestructiveAfterCollisionOrMidwaySetupFailure() throws Exception {
        // 1) Failure during CREATE DATABASE collision on a pre-existing DB: finally cleanup must NOT drop it.
        var ownerA = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.SetupFailOwnerA");
        String existingDb = ownerA.createOwnedDatabase("bm_bk_midfail", "EXISTING");
        var existingConn = ownerA.adminConnectionFor(existingDb);
        var failingHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.SetupFailRunner");
        try {
            sql(existingConn, "CREATE TABLE keep_me (id INT PRIMARY KEY)");
            sql(existingConn, "INSERT INTO keep_me VALUES (99)");

            try {
                assertThrows(SQLException.class,
                        () -> failingHarness.createOwnedDatabaseExact(existingDb, "SHOULD_FAIL", false, null));
                assertTrue(failingHarness.ownedDatabaseNames().isEmpty());
                assertNull(failingHarness.ownedUserName());
                assertTrue(failingHarness.manualCleanupNotices().isEmpty());
            } finally {
                // Zero unguarded DROP DATABASE: finally runs only the verified harness cleanup.
                failingHarness.cleanupOwnedResources();
            }
            assertEquals(1, count(existingConn, "SELECT COUNT(*) FROM keep_me WHERE id = 99"));
        } finally {
            ownerA.cleanupOwnedResources();
        }

        // 2) Failure midway AFTER PROVISIONING ownership stamp but BEFORE CONFIRMED registration:
        //    not usable via owned APIs, dropOwnedDatabase refuses, and cleanupOwnedResources() verifies
        //    the cryptographic PROVISIONING proof under lock before dropping (zero unguarded DROP DATABASE).
        var midwayHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.MidwayConfirmFail");
        String provisionalDb = "bm_bk_prov_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "_test";
        try {
            assertThrows(SQLException.class, () -> midwayHarness.createOwnedDatabaseExact(
                    provisionalDb, "MIDWAY", false, null,
                    dbName -> { throw new SQLException("simulated midway failure before confirmation"); }));
            assertFalse(midwayHarness.ownedDatabaseNames().contains(provisionalDb));
            assertThrows(SecurityException.class, () -> midwayHarness.adminConnectionFor(provisionalDb));
            assertThrows(SecurityException.class, () -> midwayHarness.dropOwnedDatabase(provisionalDb));
            assertEquals(1, midwayHarness.manualCleanupNotices().size());

            // Tampering with PROVISIONING ownership causes cleanup to fail closed (preserve DB).
            var provConn = new DatabaseConnection(config.withUrl(midwayHarness.urlFor(provisionalDb)));
            sql(provConn, "RENAME TABLE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` TO `"
                    + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "_bak`");
            assertThrows(SecurityException.class, midwayHarness::cleanupOwnedResources);
            assertEquals(1, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + provisionalDb + "'"));

            // Restore the original PROVISIONING proof so verified cleanup can drop it without any unguarded DROP.
            sql(provConn, "RENAME TABLE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "_bak` TO `"
                    + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "`");
        } finally {
            midwayHarness.cleanupOwnedResources();
        }
        assertTrue(midwayHarness.manualCleanupNotices().isEmpty());
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + provisionalDb + "'"));
    }

    @Test void guardPartialMultiDbSetupOnlyCleansConfirmedOwnedDatabase() throws Exception {
        var preExistingOwner = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.PartialPreExisting");
        String preExistingSecondDb = preExistingOwner.createOwnedDatabase("bm_bk_partial2", "FOREIGN");
        var partialHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.PartialRunner");
        String firstOwnedDb = null;
        try {
            firstOwnedDb = partialHarness.createOwnedDatabase("bm_bk_partial1", "OWNED_1");
            assertEquals(List.of(firstOwnedDb), partialHarness.ownedDatabaseNames());

            // Second DB creation fails because preExistingSecondDb already exists.
            assertThrows(SQLException.class,
                    () -> partialHarness.createOwnedDatabaseExact(preExistingSecondDb, "OWNED_2", false, null));
            assertEquals(List.of(firstOwnedDb), partialHarness.ownedDatabaseNames());

            // Cleanup drops ONLY firstOwnedDb (confirmed owned) and preserves preExistingSecondDb and configuredDb.
            partialHarness.cleanupOwnedResources();
            assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + firstOwnedDb + "'"));
            assertEquals(1, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + preExistingSecondDb + "'"));
            assertEquals(1, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + harness.protectedConfiguredDb() + "'"));
        } finally {
            preExistingOwner.cleanupOwnedResources();
        }
    }

    @Test void guardRefusesDroppingReplacedOrAlteredUserAccount() throws Exception {
        // Reproduces Lead P1 probe: create harness user, replace same username/host with different credentials,
        // invoke cleanup -> must fail closed and preserve the replacement account (zero unguarded DROP USER).
        var originalHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.UserOwnerOriginal");
        var replacementHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.UserOwnerReplacement");
        String origDb = originalHarness.createOwnedDatabase("bm_bk_uorig", "UORIG");
        String replDb = replacementHarness.createOwnedDatabase("bm_bk_urepl", "UREPL");
        OwnedTestDatabaseHarness.OwnedUser origUser = null;
        OwnedTestDatabaseHarness.OwnedUser replUser = null;
        String savedOrigUsername = null;
        boolean renamedAside = false;
        try {
            origUser = originalHarness.createOwnedLimitedUser(List.of(origDb));
            savedOrigUsername = origUser.username() + "_b";

            // Move original account aside with RENAME USER so a brand-new replacement account takes the exact
            // same username/host with different credentials and ownership, without any unguarded DROP USER.
            sql(admin, "RENAME USER '" + origUser.username() + "'@'%' TO '" + savedOrigUsername + "'@'%'");
            renamedAside = true;
            replUser = replacementHarness.createOwnedLimitedUserExact(origUser.username(), List.of(replDb));
            assertNotEquals(origUser.password(), replUser.password());

            // Original harness cleanup MUST refuse to drop the replacement account (fail-closed)
            // while still safely dropping its own genuinely-owned origDb.
            assertThrows(SecurityException.class, originalHarness::cleanupOwnedResources);
            assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + origDb + "'"));
            final String origUsername = origUser.username();
            assertEquals(1, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + origUsername + "' AND Host = '%'"),
                    "Replacement account MUST be preserved");
            assertTrue(originalHarness.manualCleanupNotices().stream()
                    .anyMatch(n -> "USER".equals(n.resourceType()) && n.resourceName().equals(origUsername + "@%")));

            // Verify replacement account still authenticates cleanly with its own credentials.
            var replConn = new DatabaseConnection(config.withUrl(replacementHarness.urlFor(replDb))
                    .withAccount(replUser.username(), replUser.password()));
            try (var c = replConn.getConnection()) {
                assertEquals(replDb, c.getCatalog());
            }
        } finally {
            // 1) Replacement harness drops the replacement account & replDb via its own verified ownership guard.
            replacementHarness.cleanupOwnedResources();
            // 2) Restore original account and let originalHarness drop it via its own verified ownership guard.
            if (renamedAside && origUser != null) {
                sql(admin, "RENAME USER '" + savedOrigUsername + "'@'%' TO '" + origUser.username() + "'@'%'");
            }
            originalHarness.cleanupOwnedResources();
        }
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + origUser.username() + "'"));
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + savedOrigUsername + "'"));
    }

    @Test void guardPartialCreateUserWithFailedGrantTracksAndCleansUpSafely() throws Exception {
        // 1) Reproduces Lead P2 probe: administrative test account with CREATE USER but WITHOUT GRANT OPTION.
        //    CREATE USER succeeds, GRANT throws, ownership is already recorded before GRANT, and cleanup removes
        //    the created user cleanly with zero leak.
        var fixtureHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.PartialGrantFixture");
        OwnedTestDatabaseHarness.OwnedUser limitedAdmin = null;
        OwnedTestDatabaseHarness limitedHarness = null;
        String partialUser = null;
        String limitedDb = null;
        try {
            limitedAdmin = fixtureHarness.createOwnedTestAdminUser(
                    "bm_bk_lim", "CREATE, DROP, SELECT, INSERT, DELETE, CREATE USER");
            var limitedCfg = config.withAccount(limitedAdmin.username(), limitedAdmin.password());
            limitedHarness = OwnedTestDatabaseHarness.initialize(limitedCfg, "com.bluemoon.services.PartialGrantLeadProbe");
            limitedDb = limitedHarness.createOwnedDatabase("bm_bk_pgrant", "PGRANT");

            final var activeLimitedHarness = limitedHarness;
            final var activeLimitedDb = limitedDb;
            assertThrows(SQLException.class,
                    () -> activeLimitedHarness.createOwnedLimitedUser(List.of(activeLimitedDb)));

            // Proven creation MUST already be recorded before GRANT failed.
            partialUser = limitedHarness.ownedUserName();
            assertNotNull(partialUser, "Created user must be recorded immediately after CREATE USER before GRANT");
            assertEquals(1, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + partialUser + "' AND Host = '%'"));

            // Cleanup verifies live credential + USER_ATTRIBUTES ownership and drops both DB and user (0 leak).
            limitedHarness.cleanupOwnedResources();
            assertNull(limitedHarness.ownedUserName());
            assertTrue(limitedHarness.manualCleanupNotices().isEmpty());
            assertEquals(0, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + partialUser + "'"));
            assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + limitedDb + "'"));
        } finally {
            if (limitedHarness != null) {
                try { limitedHarness.cleanupOwnedResources(); } catch (Exception ignored) { }
            }
            fixtureHarness.cleanupOwnedResources();
        }

        // 2) Fault-injected GRANT failure on second DB after CREATE USER and first GRANT succeed.
        var faultHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.PartialGrantFaultProbe");
        String db1 = null;
        String db2 = null;
        String faultUser = null;
        try {
            db1 = faultHarness.createOwnedDatabase("bm_bk_gf1", "GF1");
            db2 = faultHarness.createOwnedDatabase("bm_bk_gf2", "GF2");
            final String failOnDb = db2;
            final List<String> dbs = List.of(db1, db2);
            assertThrows(SQLException.class, () -> faultHarness.createOwnedLimitedUserWithGrantHook(dbs, (u, db) -> {
                if (failOnDb.equals(db)) {
                    throw new SQLException("simulated GRANT failure on second DB");
                }
            }));
            faultUser = faultHarness.ownedUserName();
            assertNotNull(faultUser);
            assertEquals(1, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + faultUser + "' AND Host = '%'"));
        } finally {
            faultHarness.cleanupOwnedResources();
        }
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + faultUser + "'"));
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + db1 + "'"));
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + db2 + "'"));

        // 3) Partial GRANT failure followed by external account replacement -> fail-closed (never blind-drop replacement).
        var partialReplaceFixture = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.PartialReplaceFixture");
        var replacementOwner = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.PartialReplacementOwner");
        String replDb = replacementOwner.createOwnedDatabase("bm_bk_prepl", "PREPL");
        String targetDb = null;
        String replacedPartialUser = null;
        String savedPartialUser = null;
        boolean renamed = false;
        try {
            targetDb = partialReplaceFixture.createOwnedDatabase("bm_bk_ptgt", "PTGT");
            final List<String> targets = List.of(targetDb);
            assertThrows(SQLException.class, () -> partialReplaceFixture.createOwnedLimitedUserWithGrantHook(targets, (u, db) -> {
                throw new SQLException("simulated GRANT failure before replacement");
            }));
            replacedPartialUser = partialReplaceFixture.ownedUserName();
            assertNotNull(replacedPartialUser);
            savedPartialUser = replacedPartialUser + "_b";

            sql(admin, "RENAME USER '" + replacedPartialUser + "'@'%' TO '" + savedPartialUser + "'@'%'");
            renamed = true;
            replacementOwner.createOwnedLimitedUserExact(replacedPartialUser, List.of(replDb));

            assertThrows(SecurityException.class, partialReplaceFixture::cleanupOwnedResources);
            assertEquals(1, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + replacedPartialUser + "' AND Host = '%'"),
                    "Replaced account after partial GRANT must NOT be dropped");
            assertFalse(partialReplaceFixture.manualCleanupNotices().isEmpty());
        } finally {
            replacementOwner.cleanupOwnedResources();
            if (renamed && replacedPartialUser != null) {
                sql(admin, "RENAME USER '" + savedPartialUser + "'@'%' TO '" + replacedPartialUser + "'@'%'");
            }
            partialReplaceFixture.cleanupOwnedResources();
        }
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + replacedPartialUser + "'"));
    }

    @Test void guardToctouBoundaryReverificationAndConcurrentLockContentionFailClosed() throws Exception {
        var raceHarness = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.ToctouRaceProbe");
        String raceDb = raceHarness.createOwnedDatabase("bm_bk_race", "RACE");
        var raceConn = raceHarness.adminConnectionFor(raceDb);
        var replacementOwner = OwnedTestDatabaseHarness.initialize(config, "com.bluemoon.services.UserRaceReplacement");
        String replDb = replacementOwner.createOwnedDatabase("bm_bk_urace", "URACE");
        OwnedTestDatabaseHarness.OwnedUser raceUser = null;
        String savedRaceUser = null;
        try {
            sql(raceConn, "CREATE TABLE race_sentinel (id INT PRIMARY KEY)");
            sql(raceConn, "INSERT INTO race_sentinel VALUES (123)");
            String origToken;
            try (var c = raceConn.getConnection();
                 var s = c.createStatement();
                 var rs = s.executeQuery("SELECT run_token FROM `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` WHERE id = 1")) {
                assertTrue(rs.next());
                origToken = rs.getString(1);
            }

            // 1) Deterministic DB race probe: ownership mutated on another connection AFTER pre-flight check passes
            //    and BEFORE destructive boundary executes -> FOR SHARE boundary check catches it and refuses DROP DATABASE.
            assertThrows(SecurityException.class, () -> raceHarness.dropOwnedDatabaseWithHook(raceDb, dbName -> {
                sql(raceConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET run_token = '" + "a".repeat(64) + "'");
            }));
            assertEquals(1, count(raceConn, "SELECT COUNT(*) FROM race_sentinel WHERE id = 123"));
            assertTrue(raceHarness.manualCleanupNotices().stream()
                    .anyMatch(n -> "DATABASE".equals(n.resourceType()) && raceDb.equals(n.resourceName())));
            sql(raceConn, "UPDATE `" + OwnedTestDatabaseHarness.OWNERSHIP_TABLE + "` SET run_token = '" + origToken + "'");

            // 2) Concurrent DB cleanup / advisory lock contention: another session holds GET_LOCK -> fail-closed.
            String dbLock = OwnedTestDatabaseHarness.databaseLockName(raceDb);
            try (var holder = admin.getConnection(); var ps = holder.prepareStatement("SELECT GET_LOCK(?, 0)")) {
                ps.setString(1, dbLock);
                try (var rs = ps.executeQuery()) {
                    assertTrue(rs.next() && rs.getInt(1) == 1);
                }
                assertThrows(SecurityException.class, () -> raceHarness.dropOwnedDatabase(raceDb));
                assertEquals(1, count(raceConn, "SELECT COUNT(*) FROM race_sentinel WHERE id = 123"));
                try (var rel = holder.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                    rel.setString(1, dbLock);
                    rel.executeQuery().close();
                }
            }

            // 3) Deterministic USER race probe: user replaced AFTER pre-flight verification and BEFORE DROP USER.
            raceUser = raceHarness.createOwnedLimitedUser(List.of(raceDb));
            final String raceUserName = raceUser.username();
            savedRaceUser = raceUserName + "_b";
            final String savedName = savedRaceUser;

            // 3a) Concurrent USER advisory lock contention -> fail-closed.
            String userLock = OwnedTestDatabaseHarness.userLockName(raceUserName, "%");
            try (var holder = admin.getConnection(); var ps = holder.prepareStatement("SELECT GET_LOCK(?, 0)")) {
                ps.setString(1, userLock);
                try (var rs = ps.executeQuery()) {
                    assertTrue(rs.next() && rs.getInt(1) == 1);
                }
                assertThrows(SecurityException.class, () -> raceHarness.dropOwnedUser(raceUserName));
                assertEquals(1, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + raceUserName + "' AND Host = '%'"));
                try (var rel = holder.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                    rel.setString(1, userLock);
                    rel.executeQuery().close();
                }
            }

            // 3b) Account replaced between pre-flight check and destructive boundary -> fail-closed, replacement preserved.
            //     Prepare an owned replacement user first, then atomically swap usernames inside the TOCTOU window
            //     using RENAME USER so cleanup happens strictly through each harness's verified ownership guard.
            var replUser = replacementOwner.createOwnedLimitedUser(List.of(replDb));
            final String replUserName = replUser.username();
            final boolean[] didSwap = {false};
            try {
                assertThrows(SecurityException.class, () -> raceHarness.dropOwnedUserWithHook(raceUserName, u -> {
                    sql(admin, "RENAME USER '" + u + "'@'%' TO '" + savedName + "'@'%', '"
                            + replUserName + "'@'%' TO '" + u + "'@'%'");
                    didSwap[0] = true;
                }));
                assertEquals(1, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + raceUserName + "' AND Host = '%'"),
                        "Replaced account during TOCTOU window must NOT be dropped");
                assertTrue(raceHarness.manualCleanupNotices().stream()
                        .anyMatch(n -> "USER".equals(n.resourceType()) && n.resourceName().equals(raceUserName + "@%")));
                // Replacement account still authenticates with replacementOwner's credentials under the swapped name.
                var swappedConn = new DatabaseConnection(config.withUrl(replacementOwner.urlFor(replDb))
                        .withAccount(raceUserName, replUser.password()));
                try (var c = swappedConn.getConnection()) {
                    assertEquals(replDb, c.getCatalog());
                }
            } finally {
                if (didSwap[0]) {
                    sql(admin, "RENAME USER '" + raceUserName + "'@'%' TO '" + replUserName + "'@'%', '"
                            + savedName + "'@'%' TO '" + raceUserName + "'@'%'");
                }
            }
        } finally {
            replacementOwner.cleanupOwnedResources();
            raceHarness.cleanupOwnedResources();
        }
        assertTrue(replacementOwner.manualCleanupNotices().isEmpty());
        assertTrue(raceHarness.manualCleanupNotices().isEmpty());
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + raceDb + "'"));
        assertEquals(0, count(admin, "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = '" + replDb + "'"));
        if (raceUser != null) {
            assertEquals(0, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + raceUser.username() + "'"));
        }
        if (savedRaceUser != null) {
            assertEquals(0, count(admin, "SELECT COUNT(*) FROM mysql.user WHERE User = '" + savedRaceUser + "'"));
        }
    }
}
