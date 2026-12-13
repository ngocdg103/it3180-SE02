package com.bluemoon.services;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.NoticeSlip;
import com.bluemoon.models.Role;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** US-019 AC09 interruptions on a disposable *_test schema: STARTED without a result is found, nothing is written. */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
@Timeout(60)
class NoticeExportReconciliationMySqlIT {
    private static final Account ADMIN = new Account(91, "recon-admin", "Recon Admin", Role.ADMIN);
    private static final Account ACCOUNTANT = new Account(92, "recon-acc", "Recon Acc", Role.ACCOUNTANT);
    private static final List<NoticeSlip> ALL = List.of(NoticeExportServiceTest.slip("P1101", "Trần Thị Bình"),
            NoticeExportServiceTest.slip("P1204", "Lê Văn Cường"));
    private static DatabaseConnection db;
    private static AuditLogDAO dao;
    private final SessionAuditTrail trail = new SessionAuditTrail();
    /** Reads one second ahead so rows written just now count as older than a zero grace. */
    private final NoticeExportReconciliation reconciliation = new NoticeExportReconciliation(dao,
            new RoleBasedAuthorizationService(null), Clock.offset(Clock.systemUTC(), Duration.ofSeconds(1)));
    private AuditOutcome failOn;
    private boolean stop;

    /** Simulates the JVM dying right after the file move: not caught by the service, like a kill. */
    static final class Stop extends Error { }

    @BeforeAll static void schema() throws Exception {
        db = new DatabaseConnection(DatabaseConfig.load());
        dao = new AuditLogDAO(db);
        var text = Files.readString(Path.of("database/migrations/us019_audit_log.sql")).replaceAll("(?m)^\\s*--.*$", "");
        for (var command : text.split(";")) { if (!command.isBlank()) { sql(command); } }
    }

    static void sql(String command) throws SQLException {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable test schema only");
            try (var s = c.createStatement()) { s.execute(command); }
        }
    }

    static long count() throws SQLException {
        try (var c = db.getConnection(); var s = c.createStatement(); var r = s.executeQuery("SELECT COUNT(*) FROM audit_logs")) {
            r.next();
            return r.getLong(1);
        }
    }

    @BeforeEach void clean() throws SQLException { sql("TRUNCATE TABLE audit_logs"); failOn = null; stop = false; }
    @AfterEach void logout() { SessionContext.clear(); }

    private NoticeExportService exporter() {
        return new NoticeExportService(new RoleBasedAuthorizationService(null), entry -> {
            if (entry.outcome() == failOn) {
                if (stop) { throw new Stop(); }
                throw new SQLException("audit down");
            }
            dao.append(entry);
        }, trail);
    }

    private List<AuditEntry> unfinishedAsAdmin() {
        SessionContext.setCurrentUser(ADMIN);
        var result = reconciliation.unfinished(Duration.ZERO);
        assertTrue(result.isSuccess(), result.message());
        return result.data().orElseThrow();
    }

    @Test void crashAfterStartedBeforeTheFileIsFound() throws Exception {
        SessionContext.setCurrentUser(ACCOUNTANT);
        // What the database holds when the app dies between the STARTED commit and the file write.
        dao.append(trail.entry(AuditAction.NOTICE_EXPORT, "2026-11", AuditOutcome.STARTED, null,
                Map.of("request_id", "r-crash", "pham_vi", "ALL", "ky_thu", "2026-11", "so_thong_bao", 2)));
        var found = unfinishedAsAdmin();
        assertEquals(1, found.size());
        assertEquals("recon-acc", found.get(0).actorUsername());
        assertTrue(found.get(0).afterData().contains("r-crash"));
    }

    @Test void crashAfterTheFileBeforeSuccessIsFoundAndTheFileIsKept(@TempDir Path dir) throws Exception {
        SessionContext.setCurrentUser(ACCOUNTANT);
        failOn = AuditOutcome.SUCCESS;
        stop = true;
        var target = dir.resolve("all.html");
        assertThrows(Stop.class, () -> exporter().export(ALL, "BQT", target, true));
        long rows = count();
        String html = Files.readString(target);
        var found = unfinishedAsAdmin();
        assertEquals(1, found.size());
        assertEquals(AuditOutcome.STARTED, found.get(0).outcome());
        assertEquals(rows, count(), "reconciliation writes no audit row");
        assertEquals(html, Files.readString(target), "reconciliation never touches the file");
    }

    @Test void successAuditFailureIsFoundAndReportedAsSystemError(@TempDir Path dir) throws Exception {
        SessionContext.setCurrentUser(ACCOUNTANT);
        failOn = AuditOutcome.SUCCESS;
        var target = dir.resolve("all.html");
        var result = exporter().export(ALL, "BQT", target, true);
        assertEquals(BillingResult.Status.SYSTEM_ERROR, result.status());
        assertTrue(Files.exists(target), "Lead decision: the written file is kept");
        assertEquals(1, unfinishedAsAdmin().size());
    }

    @Test void failedAuditFailureAfterIoErrorIsFound(@TempDir Path dir) throws Exception {
        SessionContext.setCurrentUser(ACCOUNTANT);
        failOn = AuditOutcome.FAILED;
        var result = exporter().export(ALL, "BQT", dir.resolve("missing").resolve("x.html"), true);
        assertEquals(NoticeExportService.MSG_IO, result.message());
        var found = unfinishedAsAdmin();
        assertEquals(1, found.size());
        for (String leak : List.of("missing", "x.html", dir.toString(), "<", "Trần", "BQT")) {
            assertFalse((found.get(0).objectId() + found.get(0).afterData()).contains(leak), "leaks " + leak);
        }
    }

    @Test void finishedExportsRecentStartsAndOtherActionsAreNotListed(@TempDir Path dir) throws Exception {
        SessionContext.setCurrentUser(ACCOUNTANT);
        assertTrue(exporter().export(ALL, "BQT", dir.resolve("ok.html"), true).isSuccess());
        assertFalse(exporter().export(ALL, "BQT", dir.resolve("missing").resolve("x.html"), true).isSuccess());
        dao.append(trail.entry(AuditAction.DATA_BACKUP, "b1", AuditOutcome.STARTED, null, Map.of("backup_id", "b1")));
        assertEquals(List.of(), unfinishedAsAdmin(), "SUCCESS and FAILED close their request; backup is not an export");
        SessionContext.setCurrentUser(ACCOUNTANT);
        failOn = AuditOutcome.SUCCESS;
        exporter().export(ALL, "BQT", dir.resolve("late.html"), true);
        SessionContext.setCurrentUser(ADMIN);
        assertTrue(reconciliation.unfinished(Duration.ofHours(1)).data().orElseThrow().isEmpty(), "still within grace");
        assertEquals(1, reconciliation.unfinished(Duration.ZERO).data().orElseThrow().size());
    }

    @Test void onlyAdminMayReconcileAndGraceIsValidated() throws Exception {
        for (Account who : new Account[] {ACCOUNTANT, new Account(93, "recon-res", "Res", Role.RESIDENT), null}) {
            if (who == null) { SessionContext.clear(); } else { SessionContext.setCurrentUser(who); }
            assertThrows(AccessDeniedException.class, () -> reconciliation.unfinished(Duration.ZERO));
        }
        SessionContext.setCurrentUser(ADMIN);
        assertEquals(AuditLogResult.Status.VALIDATION_ERROR, reconciliation.unfinished(Duration.ofSeconds(-1)).status());
        assertEquals(0, count());
    }
}
