package com.bluemoon.services;

import com.bluemoon.config.BackupPolicy;
import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.AccountDAO;
import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import static com.bluemoon.services.ApprovedDatasetRegistryTest.APPROVAL_REF;
import static com.bluemoon.services.ApprovedDatasetRegistryTest.CONFIRMED_BY;
import static com.bluemoon.services.ApprovedDatasetRegistryTest.EXPECTED_MANIFEST_SHA256;
import static com.bluemoon.services.ApprovedDatasetRegistryTest.EXPECTED_TABLE_SHA256;
import static com.bluemoon.services.ApprovedDatasetRegistryTest.MANIFEST_ID;
import static com.bluemoon.services.ApprovedDatasetRegistryTest.RECIPE_V2;
import static com.bluemoon.services.ApprovedDatasetRegistryTest.SOURCE_COMMIT;
import static org.junit.jupiter.api.Assertions.*;

/**
 * US-019-S2-AC11 (WBS 2.3.2.2.4): clean TEST-only positive and fail-closed negative verification
 * against the real tracked approved-datasets.properties entry for SAMPLE-TESTONLY-0900c5a.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
@Timeout(180)
class ApprovedDatasetV2MySqlIT {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-13T04:00:00Z"), ZoneOffset.UTC);
    private static final Account ADMIN = new Account(901, "ac11-admin", "Quan Tri AC11", Role.ADMIN);
    private static final Account ACCOUNTANT = new Account(902, "ac11-acc", "Ke Toan AC11", Role.ACCOUNTANT);
    private static final Account RESIDENT = new Account(903, "ac11-res", "Cu Dan AC11", Role.RESIDENT);
    private static final String RESTORE_DB = "bluemoon_v2_restore_test";
    private static final String USER = "bm_v2_reg_it";
    private static final String PASSWORD = "V2-" + UUID.randomUUID();
    private static final String MARK_SAMPLE = "database/test-env/mark_sample.sql";
    private static final String MARK_TARGET = "database/test-env/mark_restore_target.sql";
    private static final List<String> V2_DDL_ONLY = List.of(
            "database/schema.sql",
            "database/migrations/us001_household_apartment.sql",
            "database/migrations/us002_residents.sql",
            "database/migrations/us005_fee_types.sql",
            "database/migrations/us006_fee_rates.sql",
            "database/migrations/us007_billing.sql",
            "database/migrations/us008_receipts.sql",
            "database/migrations/us003_resident_version.sql",
            "database/migrations/us019_audit_log.sql");

    private static DatabaseConfig config;
    private static DatabaseConnection admin, adminTarget;
    private static DatabaseConnection source, target;
    private static String sourceDb;
    private static BackupPolicy trackedPolicy;
    @TempDir Path temp;
    private BackupRestoreService service;

    @BeforeAll static void setupAccounts() throws Exception {
        config = DatabaseConfig.load();
        admin = new DatabaseConnection(config);
        try (var c = admin.getConnection()) {
            sourceDb = c.getCatalog();
        }
        assertTrue(sourceDb.endsWith("_test"), "Disposable *_test database required");
        assertFalse(sourceDb.toLowerCase().contains("demo") || sourceDb.toLowerCase().contains("prod"),
                "Never run on demo/prod");
        adminTarget = new DatabaseConnection(config.withUrl(url(RESTORE_DB)));
        var limited = config.withAccount(USER, PASSWORD);
        source = new DatabaseConnection(limited);
        target = new DatabaseConnection(limited.withUrl(url(RESTORE_DB)));

        sql(admin, "DROP USER IF EXISTS '" + USER + "'@'%'");
        sql(admin, "CREATE USER '" + USER + "'@'%' IDENTIFIED BY '" + PASSWORD + "'");
        for (var db : List.of(sourceDb, RESTORE_DB)) {
            sql(admin, "GRANT SELECT, INSERT ON `" + db.replace("_", "\\_") + "`.* TO '" + USER + "'@'%'");
        }
        trackedPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), BackupPolicy.APPROVED_DATASETS);
    }

    @BeforeEach void rebuildCleanV2SourceAndTarget() throws Exception {
        // Rebuild source DB completely clean from exact source_commit recipe v2 in a single utf8mb4 session.
        recreateDatabase(admin, sourceDb);
        applyCommittedFilesInSingleSession(admin, RECIPE_V2);
        markSample(admin, MANIFEST_ID, SOURCE_COMMIT, EXPECTED_MANIFEST_SHA256, CONFIRMED_BY);

        // Rebuild clean RESTORE_TARGET with exact v2 schema (including us003_resident_version) and no seed rows.
        recreateDatabase(admin, RESTORE_DB);
        applyCommittedFilesInSingleSession(adminTarget, V2_DDL_ONLY);
        applySingleSessionSql(adminTarget, Files.readString(Path.of(MARK_TARGET), StandardCharsets.UTF_8));

        SessionContext.setCurrentUser(ADMIN);
        service = service(source, trackedPolicy);
    }

    private static void recreateDatabase(DatabaseConnection db, String name) throws SQLException {
        assertTrue(name.endsWith("_test"), "Disposable *_test schema only");
        try (var c = db.getConnection(); var s = c.createStatement()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable *_test schema only");
            s.execute("DROP DATABASE IF EXISTS `" + name + "`");
            s.execute("CREATE DATABASE `" + name + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
    }

    @AfterEach void clearSession() {
        SessionContext.clear();
    }

    @AfterAll static void cleanup() throws Exception {
        if (admin != null) {
            sql(admin, "DROP DATABASE IF EXISTS `" + RESTORE_DB + "`");
            sql(admin, "DROP USER IF EXISTS '" + USER + "'@'%'");
        }
    }

    private static String url(String database) {
        return config.url().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");
    }

    private static BackupRestoreService service(DatabaseConnection db, BackupPolicy policy) {
        return new BackupRestoreService(db, new RoleBasedAuthorizationService(null), new SessionAuditTrail(), CLOCK, policy);
    }

    private static void sql(DatabaseConnection db, String command) throws SQLException {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable *_test schema only");
            try (var s = c.createStatement()) {
                s.execute(command);
            }
        }
    }

    private static void applyCommittedFilesInSingleSession(DatabaseConnection db, List<String> files) throws Exception {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable *_test schema only");
            try (var s = c.createStatement()) {
                s.execute("SET NAMES utf8mb4");
                for (var path : files) {
                    var text = new String(ApprovedDatasetRegistryTest.gitShow(SOURCE_COMMIT, path), StandardCharsets.UTF_8);
                    executeStatements(c, text);
                }
            }
        }
    }

    private static void applySingleSessionSql(DatabaseConnection db, String sqlText) throws SQLException {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable *_test schema only");
            try (var s = c.createStatement()) {
                s.execute("SET NAMES utf8mb4");
            }
            executeStatements(c, sqlText);
        }
    }

    private static void executeStatements(Connection c, String sqlText) throws SQLException {
        var cleaned = sqlText.replaceAll("(?m)^\\s*--.*$", "");
        try (var s = c.createStatement()) {
            for (var command : cleaned.split(";")) {
                if (!command.isBlank()) {
                    s.execute(command);
                }
            }
        }
    }

    private static void markSample(DatabaseConnection db, String id, String commit, String sha, String by) throws Exception {
        var text = Files.readString(Path.of(MARK_SAMPLE), StandardCharsets.UTF_8);
        for (var value : new String[][] {
                {"@manifest_id", id}, {"@source_commit", commit}, {"@manifest_sha256", sha}, {"@confirmed_by", by}}) {
            text = text.replace(value[0], value[1] == null ? "NULL" : "'" + value[1].replace("'", "''") + "'");
        }
        applySingleSessionSql(db, text);
    }

    private static long count(DatabaseConnection db, String query) throws SQLException {
        try (var c = db.getConnection(); var s = c.createStatement(); var r = s.executeQuery(query)) {
            r.next();
            return r.getLong(1);
        }
    }

    private long targetRows() throws SQLException {
        long total = 0;
        for (var table : BackupRestoreService.TABLES) {
            total += count(target, "SELECT COUNT(*) FROM `" + table + "`");
        }
        return total;
    }

    private long audits(String action) throws SQLException {
        return count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = '" + action + "'");
    }

    private void assertBackupRefused(BackupRestoreService s, String reason) throws SQLException {
        var dir = temp.resolve("refused-" + UUID.randomUUID());
        var refused = assertThrows(BackupRestoreService.Refused.class, () -> s.backup(dir));
        assertTrue(refused.getMessage().contains(reason), refused.getMessage());
        assertFalse(Files.exists(dir), "Refused backup must not create output directory");
        assertEquals(0, audits("DATA_BACKUP"), "Refused pre-write guard must not write DATA_BACKUP audit");
    }

    private void assertRestoreRefused(BackupRestoreService s, Path dir, DatabaseConnection into, String reason) throws SQLException {
        var refused = assertThrows(BackupRestoreService.Refused.class, () -> s.restore(dir, into));
        assertTrue(refused.getMessage().contains(reason), refused.getMessage());
        assertEquals(0, targetRows(), "Refused restore must leave target empty");
        assertEquals(0, audits("DATA_RESTORE"), "Refused pre-write guard must not write DATA_RESTORE audit");
    }

    private Path writeTempRegistry(Properties props) throws Exception {
        var file = temp.resolve("registry-" + UUID.randomUUID() + ".properties");
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            props.store(out, "negative test registry");
        }
        return file;
    }

    // ---- TASK 2: POSITIVE TESTS (tracked approved-datasets.properties + clean recipe v2) ----

    @Test void positiveManifestAndChecksumsMatchCleanV2RecipeBuild() throws Exception {
        var registry = ApprovedDatasetRegistryTest.loadTrackedRegistry();
        assertEquals(EXPECTED_MANIFEST_SHA256, BackupRestoreService.entrySha256(registry, MANIFEST_ID));

        try (var c = source.getConnection()) {
            for (var table : BackupRestoreService.DATASET_TABLES) {
                var actual = BackupRestoreService.checksum(c, table);
                assertEquals(EXPECTED_TABLE_SHA256.get(table), actual, "Table checksum mismatch: " + table);
                assertEquals(registry.getProperty(MANIFEST_ID + "." + table + ".sha256"), actual,
                        "Tracked registry mismatch: " + table);
            }
        }
        assertEquals(3, count(source, "SELECT COUNT(*) FROM users"));
        assertEquals(6, count(source, "SELECT COUNT(*) FROM apartments"));
        assertEquals(6, count(source, "SELECT COUNT(*) FROM households"));
        assertEquals(5, count(source, "SELECT COUNT(*) FROM residents"));
        for (var emptyTable : List.of("fee_types", "fee_rates", "billing_periods", "invoices",
                "invoice_lines", "phieu_thu", "apartment_credit")) {
            assertEquals(0, count(source, "SELECT COUNT(*) FROM `" + emptyTable + "`"), emptyTable);
        }
    }

    @Test void positiveBackupAndRestoreWithTrackedRegistryPreservesDataProvenanceAndAudit() throws Exception {
        var dir = temp.resolve("bk-v2");
        var backupReport = service.backup(dir);

        assertEquals(3L, backupReport.rows().get("users"));
        assertEquals(6L, backupReport.rows().get("apartments"));
        assertEquals(6L, backupReport.rows().get("households"));
        assertEquals(5L, backupReport.rows().get("residents"));
        assertEquals(1L, backupReport.rows().get("audit_logs")); // STARTED audit captured in snapshot

        var manifest = new Properties();
        try (Reader in = Files.newBufferedReader(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) {
            manifest.load(in);
        }
        assertEquals(MANIFEST_ID, manifest.getProperty("provenance.manifest_id"));
        assertEquals(SOURCE_COMMIT, manifest.getProperty("provenance.source_commit"));
        assertEquals(EXPECTED_MANIFEST_SHA256, manifest.getProperty("provenance.manifest_sha256"));
        assertEquals(CONFIRMED_BY, manifest.getProperty("provenance.confirmed_by"));
        assertEquals(APPROVAL_REF, manifest.getProperty("provenance.approval_ref"));
        for (var table : BackupRestoreService.DATASET_TABLES) {
            assertEquals(EXPECTED_TABLE_SHA256.get(table), manifest.getProperty(table + ".sha256"), table);
        }
        assertFalse(Files.readString(dir.resolve("users.tsv"), StandardCharsets.UTF_8).contains("$2a$"));

        var restoreReport = service.restore(dir, target);
        assertEquals(backupReport.rows(), restoreReport.rows());

        // Compare restored tables against pre-backup v2 dataset checksums and row counts.
        try (var src = source.getConnection(); var dst = target.getConnection()) {
            for (var table : BackupRestoreService.DATASET_TABLES) {
                assertEquals(EXPECTED_TABLE_SHA256.get(table), BackupRestoreService.checksum(src, table), "source " + table);
                assertEquals(EXPECTED_TABLE_SHA256.get(table), BackupRestoreService.checksum(dst, table), "restored " + table);
            }
        }
        assertEquals(0, count(target, "SELECT COUNT(*) FROM residents r LEFT JOIN households h ON h.ma_ho = r.ma_ho WHERE h.ma_ho IS NULL"));
        assertEquals(0, count(target, "SELECT COUNT(*) FROM users WHERE password_hash <> '" + BackupRestoreService.NO_CREDENTIAL + "'"));
        assertEquals(3, count(target, "SELECT COUNT(*) FROM users WHERE trang_thai = 'LOCKED' AND locked_until IS NULL"));

        // Audit intent + success recorded on application DB.
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_BACKUP' AND outcome = 'STARTED' AND actor_username = 'ac11-admin'"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_BACKUP' AND outcome = 'SUCCESS' AND actor_username = 'ac11-admin'"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'STARTED' AND actor_username = 'ac11-admin'"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'SUCCESS' AND actor_username = 'ac11-admin'"));
    }

    // ---- TASK 3: NEGATIVE / FAIL-CLOSED TESTS ----

    @Test void negativeDemoCredentialsAndSyntheticUsersCannotLogInBeforeOrAfterRestore() throws Exception {
        var dir = temp.resolve("bk-login-check");
        service.backup(dir);
        service.restore(dir, target);
        SessionContext.clear();

        // Check both clean v2 source DB and restored target DB with real AuthService + AccountDAO.
        for (var db : List.of(admin, adminTarget)) {
            var auth = new AuthService(new AccountDAO(db), CLOCK);
            // Public README demo credentials must fail (accounts do not exist in v2).
            for (var demo : List.of(
                    new String[] {"admin", "admin@123"},
                    new String[] {"accountant", "accountant@123"},
                    new String[] {"resident", "resident@123"})) {
                var result = auth.login(demo[0], demo[1]);
                assertEquals(AuthStatus.INVALID_CREDENTIALS, result.status(), "Demo login must fail for " + demo[0]);
                assertTrue(SessionContext.getCurrentUser().isEmpty());
            }
            // Synthetic v2 accounts are administratively LOCKED and cannot log in with any password.
            for (var synthetic : List.of("sampleadmin", "sampleaccountant", "sampleresident")) {
                for (var pw : List.of("!test-only-no-login", "!restored-without-credential", "admin@123", "123456")) {
                    var result = auth.login(synthetic, pw);
                    assertEquals(AuthStatus.ACCOUNT_LOCKED, result.status(),
                            "Synthetic account must remain LOCKED: " + synthetic);
                    assertTrue(SessionContext.getCurrentUser().isEmpty());
                }
            }
            // Users table checksum must remain unchanged after login attempts.
            try (var c = db.getConnection()) {
                assertEquals(EXPECTED_TABLE_SHA256.get("users"), BackupRestoreService.checksum(c, "users"));
            }
        }
    }

    @Test void negativeWrongOrMissingManifestIdAndV1CandidateRefused() throws Exception {
        // Wrong manifest ID & superseded v1 candidate ID are refused by tracked registry.
        for (var badId : List.of("WRONG-MANIFEST-ID", "SAMPLE-TRACKED-SEED-93942d6", "SYNTHETIC-TEST-ONLY-backup-it")) {
            sql(admin, "UPDATE bluemoon_environment SET manifest_id = '" + badId + "'");
            assertBackupRefused(service, "chưa được phê duyệt");
        }
        // Empty/NULL manifest ID is rejected by CHECK constraint in mark_sample.sql.
        sql(admin, "DROP TABLE bluemoon_environment");
        assertThrows(SQLException.class, () -> markSample(admin, null, SOURCE_COMMIT, EXPECTED_MANIFEST_SHA256, CONFIRMED_BY));
        assertThrows(SQLException.class, () -> markSample(admin, "", SOURCE_COMMIT, EXPECTED_MANIFEST_SHA256, CONFIRMED_BY));
    }

    @Test void negativeWrongChecksumInMarkerAlteredDatasetAndTamperedBackupRefused() throws Exception {
        // 1. Wrong manifest_sha256 in SAMPLE marker.
        sql(admin, "UPDATE bluemoon_environment SET manifest_sha256 = '" + "0".repeat(64) + "'");
        assertBackupRefused(service, "không khớp manifest đã phê duyệt");

        // Restore valid marker, take a valid backup, then test tampered backup on restore.
        sql(admin, "UPDATE bluemoon_environment SET manifest_sha256 = '" + EXPECTED_MANIFEST_SHA256 + "'");
        var dir = temp.resolve("bk-tamper");
        service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");

        var residentsTsv = dir.resolve("residents.tsv");
        Files.writeString(residentsTsv, Files.readString(residentsTsv, StandardCharsets.UTF_8).replaceFirst("\t", "\tTAMPER"),
                StandardCharsets.UTF_8);
        assertRestoreRefused(service, dir, target, "checksum");

        // 2. Altered dataset row in source DB refuses backup against tracked registry.
        sql(admin, "UPDATE residents SET ho_ten = CONCAT(ho_ten, ' X') ORDER BY ma_nhan_khau LIMIT 1");
        assertBackupRefused(service, "Dữ liệu bảng residents khác bộ dữ liệu mẫu đã phê duyệt");
    }

    @Test void negativeMismatchedSourceCommitOrConfirmerRefused() throws Exception {
        // 1. Wrong source_commit or confirmed_by in SAMPLE marker.
        sql(admin, "UPDATE bluemoon_environment SET source_commit = '" + "f".repeat(40) + "'");
        assertBackupRefused(service, "không khớp manifest đã phê duyệt");

        sql(admin, "UPDATE bluemoon_environment SET source_commit = '" + SOURCE_COMMIT + "', confirmed_by = 'Fake Approver'");
        assertBackupRefused(service, "không khớp manifest đã phê duyệt");

        // 2. Restore with mismatched provenance in backup manifest.properties.
        sql(admin, "UPDATE bluemoon_environment SET confirmed_by = '" + CONFIRMED_BY + "'");
        var dir = temp.resolve("bk-prov-mismatch");
        service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");

        var original = new Properties();
        try (Reader in = Files.newBufferedReader(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) {
            original.load(in);
        }
        for (var mutation : List.of(
                new String[] {"provenance.manifest_id", "SAMPLE-TRACKED-SEED-93942d6", "chưa được phê duyệt"},
                new String[] {"provenance.source_commit", "a".repeat(40), "không khớp bộ dữ liệu mẫu đã phê duyệt"},
                new String[] {"provenance.manifest_sha256", "b".repeat(64), "không khớp bộ dữ liệu mẫu đã phê duyệt"},
                new String[] {"provenance.confirmed_by", "Other Person", "không khớp bộ dữ liệu mẫu đã phê duyệt"},
                new String[] {"provenance.approval_ref", "https://invalid.example/forged-approval", "không khớp bộ dữ liệu mẫu đã phê duyệt"})) {
            var edited = new Properties();
            edited.putAll(original);
            edited.setProperty(mutation[0], mutation[1]);
            try (Writer out = Files.newBufferedWriter(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) {
                edited.store(out, null);
            }
            assertRestoreRefused(service, dir, target, mutation[2]);
        }
    }

    @Test void negativeBackupManifestApprovalRefInvalidOrMismatchedRefusedAndValidPasses() throws Exception {
        var dir = temp.resolve("bk-approval-ref");
        var backupReport = service.backup(dir);
        sql(admin, "TRUNCATE TABLE audit_logs");

        var original = new Properties();
        try (Reader in = Files.newBufferedReader(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) {
            original.load(in);
        }
        var backupFilesBefore = listFileNames(dir);
        long totalAuditsBefore = count(source, "SELECT COUNT(*) FROM audit_logs");

        // 1. Missing provenance.approval_ref key.
        var missing = new Properties();
        missing.putAll(original);
        missing.remove("provenance.approval_ref");
        writeManifest(dir, missing);
        assertRestoreRefusedNoSideEffects(service, dir, target, backupFilesBefore, totalAuditsBefore);

        // 2. Empty, whitespace-only, forged valid URL, and valid-URL-with-surrounding-whitespace.
        for (var badRef : List.of(
                "",
                "   \t  ",
                "https://invalid.example/forged-approval",
                " " + APPROVAL_REF + " ")) {
            var edited = new Properties();
            edited.putAll(original);
            edited.setProperty("provenance.approval_ref", badRef);
            writeManifest(dir, edited);
            assertRestoreRefusedNoSideEffects(service, dir, target, backupFilesBefore, totalAuditsBefore);
        }

        // 3. Replaced with another approved candidate's approval_ref from a multi-entry registry.
        var otherCandidateId = "SAMPLE-OTHER-CANDIDATE";
        var otherApprovalRef = "https://github.com/ngocdg103/it3180-SE02/blob/"
                + "d5afc08cadda5c6a514c36f08775c4ac029f521d/docs/design/sprint2-decision-log.md#other-candidate";
        var multiRegistry = ApprovedDatasetRegistryTest.loadTrackedRegistry();
        multiRegistry.setProperty(otherCandidateId + ".source_commit", SOURCE_COMMIT);
        multiRegistry.setProperty(otherCandidateId + ".confirmed_by", CONFIRMED_BY);
        multiRegistry.setProperty(otherCandidateId + ".approval_ref", otherApprovalRef);
        EXPECTED_TABLE_SHA256.forEach((t, sha) -> multiRegistry.setProperty(otherCandidateId + "." + t + ".sha256", sha));
        var multiPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), writeTempRegistry(multiRegistry));
        var multiService = service(source, multiPolicy);

        var swappedRef = new Properties();
        swappedRef.putAll(original);
        swappedRef.setProperty("provenance.approval_ref", otherApprovalRef);
        writeManifest(dir, swappedRef);
        assertRestoreRefusedNoSideEffects(multiService, dir, target, backupFilesBefore, totalAuditsBefore);

        // 4. Exact matching approval_ref -> restore PASS.
        writeManifest(dir, original);
        var restored = service.restore(dir, target);
        assertEquals(backupReport.rows(), restored.rows());
        assertEquals(3, count(target, "SELECT COUNT(*) FROM users"));
        assertEquals(5, count(target, "SELECT COUNT(*) FROM residents"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'STARTED'"));
        assertEquals(1, count(source, "SELECT COUNT(*) FROM audit_logs WHERE action = 'DATA_RESTORE' AND outcome = 'SUCCESS'"));
    }

    private static void writeManifest(Path dir, Properties props) throws Exception {
        try (Writer out = Files.newBufferedWriter(dir.resolve("manifest.properties"), StandardCharsets.UTF_8)) {
            props.store(out, null);
        }
    }

    private static Set<String> listFileNames(Path dir) throws Exception {
        try (var stream = Files.list(dir)) {
            return stream.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toSet());
        }
    }

    private void assertRestoreRefusedNoSideEffects(BackupRestoreService s, Path dir, DatabaseConnection into,
                                                   Set<String> expectedFiles, long expectedTotalAudits) throws Exception {
        assertRestoreRefused(s, dir, into, "không khớp bộ dữ liệu mẫu đã phê duyệt");
        assertEquals(expectedTotalAudits, count(source, "SELECT COUNT(*) FROM audit_logs"),
                "Refused restore must not alter audit_logs");
        assertEquals(expectedFiles, listFileNames(dir),
                "Refused restore must not create extra files in backup directory");
    }

    @Test void negativeRegistryMissingMissingConfirmerMissingApprovalRefOrTamperedRefused() throws Exception {
        // Take a valid backup first so we can verify tampered registry blocks BOTH backup and restore.
        var validBackup = temp.resolve("bk-valid");
        service.backup(validBackup);
        sql(admin, "TRUNCATE TABLE audit_logs");

        // 1. Missing / unreadable registry path.
        var missingPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), temp.resolve("no-such-registry.properties"));
        assertBackupRefused(service(source, missingPolicy), "Không đọc được danh sách");
        assertRestoreRefused(service(source, missingPolicy), validBackup, target, "Không đọc được danh sách");

        var base = ApprovedDatasetRegistryTest.loadTrackedRegistry();

        // 2. Missing confirmed_by.
        var noConfirmer = new Properties();
        noConfirmer.putAll(base);
        noConfirmer.remove(MANIFEST_ID + ".confirmed_by");
        var noConfirmerPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), writeTempRegistry(noConfirmer));
        assertBackupRefused(service(source, noConfirmerPolicy), "chưa được phê duyệt");
        assertRestoreRefused(service(source, noConfirmerPolicy), validBackup, target, "chưa được phê duyệt");

        // 3. Missing approval_ref.
        var noApprovalRef = new Properties();
        noApprovalRef.putAll(base);
        noApprovalRef.remove(MANIFEST_ID + ".approval_ref");
        var noApprovalRefPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), writeTempRegistry(noApprovalRef));
        assertBackupRefused(service(source, noApprovalRefPolicy), "chưa được phê duyệt");
        assertRestoreRefused(service(source, noApprovalRefPolicy), validBackup, target, "chưa được phê duyệt");

        // 4. Invalid (non-40-hex) source_commit in registry.
        var badCommit = new Properties();
        badCommit.putAll(base);
        badCommit.setProperty(MANIFEST_ID + ".source_commit", "0900c5a");
        var badCommitPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), writeTempRegistry(badCommit));
        assertBackupRefused(service(source, badCommitPolicy), "chưa được phê duyệt");

        // 5. Tampered registry (altered approval_ref or altered users checksum -> entrySha256 mismatch).
        var tamperedRef = new Properties();
        tamperedRef.putAll(base);
        tamperedRef.setProperty(MANIFEST_ID + ".approval_ref", APPROVAL_REF + "#tampered");
        var tamperedRefPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), writeTempRegistry(tamperedRef));
        assertBackupRefused(service(source, tamperedRefPolicy), "không khớp manifest đã phê duyệt");
        assertRestoreRefused(service(source, tamperedRefPolicy), validBackup, target, "không khớp bộ dữ liệu mẫu đã phê duyệt");

        // 6. Fake/incomplete entry (missing a table checksum) for another ID in marker.
        var fakeEntry = new Properties();
        fakeEntry.putAll(base);
        fakeEntry.setProperty("FAKE-ENTRY.source_commit", SOURCE_COMMIT);
        fakeEntry.setProperty("FAKE-ENTRY.confirmed_by", CONFIRMED_BY);
        fakeEntry.setProperty("FAKE-ENTRY.approval_ref", APPROVAL_REF);
        var fakeEntryPolicy = new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB), writeTempRegistry(fakeEntry));
        sql(admin, "UPDATE bluemoon_environment SET manifest_id = 'FAKE-ENTRY'");
        assertBackupRefused(service(source, fakeEntryPolicy), "thiếu checksum");
    }

    @Test void negativeNonTestEnvironmentUntrustedDbDirtyTargetBadMarkerOverPrivilegedAndNonAdminRefused() throws Exception {
        var validBackup = temp.resolve("bk-env-checks");
        service.backup(validBackup);
        sql(admin, "TRUNCATE TABLE audit_logs");

        // 1. Non-TEST application environments.
        for (var env : List.of("DEMO", "PRODUCTION", "", "test")) {
            var badEnvPolicy = new BackupPolicy(env, Set.of(sourceDb, RESTORE_DB), BackupPolicy.APPROVED_DATASETS);
            assertBackupRefused(service(source, badEnvPolicy), "môi trường TEST");
            assertRestoreRefused(service(source, badEnvPolicy), validBackup, target, "môi trường TEST");
        }

        // 2. Demo/prod-named DB or unlisted DB refused even when marked.
        for (var badDb : List.of("bm_v2_demo_test", "bm_v2_prod_test", "bm_v2_unlisted_test")) {
            var p = badDb.contains("unlisted") ? trackedPolicy
                    : new BackupPolicy(BackupPolicy.TEST, Set.of(sourceDb, RESTORE_DB, badDb), BackupPolicy.APPROVED_DATASETS);
            sql(admin, "DROP DATABASE IF EXISTS `" + badDb + "`");
            sql(admin, "CREATE DATABASE `" + badDb + "` CHARACTER SET utf8mb4");
            try {
                var conn = new DatabaseConnection(config.withUrl(url(badDb)));
                markSample(conn, MANIFEST_ID, SOURCE_COMMIT, EXPECTED_MANIFEST_SHA256, CONFIRMED_BY);
                assertBackupRefused(service(conn, p), "không thuộc phạm vi test");
                sql(conn, "DROP TABLE bluemoon_environment");
                applySingleSessionSql(conn, Files.readString(Path.of(MARK_TARGET), StandardCharsets.UTF_8));
                assertRestoreRefused(service(source, p), validBackup, conn, "không thuộc phạm vi test");
            } finally {
                sql(admin, "DROP DATABASE IF EXISTS `" + badDb + "`");
            }
        }

        // 3. Over-privileged root account refused on backup and restore.
        assertBackupRefused(service(admin, trackedPolicy), "quyền vượt mức");
        assertRestoreRefused(service(source, trackedPolicy), validBackup, adminTarget, "quyền vượt mức");

        // 4. Non-ADMIN and unauthenticated users refused with AccessDeniedException and zero side effects.
        for (var nonAdmin : List.of(ACCOUNTANT, RESIDENT)) {
            SessionContext.setCurrentUser(nonAdmin);
            var deniedDir = temp.resolve("denied-" + nonAdmin.role());
            assertThrows(AccessDeniedException.class, () -> service.backup(deniedDir));
            assertThrows(AccessDeniedException.class, () -> service.restore(validBackup, target));
            assertFalse(Files.exists(deniedDir));
            assertEquals(0, targetRows());
        }
        SessionContext.clear();
        assertThrows(AccessDeniedException.class, () -> service.backup(temp.resolve("denied-anon")));
        assertThrows(AccessDeniedException.class, () -> service.restore(validBackup, target));
        assertEquals(0, audits("DATA_BACKUP"));
        assertEquals(0, audits("DATA_RESTORE"));

        // 5. Dirty restore target refused and left unchanged.
        SessionContext.setCurrentUser(ADMIN);
        service.restore(validBackup, target);
        long populatedRows = targetRows();
        assertTrue(populatedRows > 0);
        var dirtyRefused = assertThrows(BackupRestoreService.Refused.class, () -> service.restore(validBackup, target));
        assertTrue(dirtyRefused.getMessage().contains("không sạch"), dirtyRefused.getMessage());
        assertEquals(populatedRows, targetRows());

        // 6. Missing source marker refused.
        sql(admin, "TRUNCATE TABLE audit_logs");
        sql(admin, "DROP TABLE bluemoon_environment");
        assertBackupRefused(service, "chưa có marker");
    }
}
