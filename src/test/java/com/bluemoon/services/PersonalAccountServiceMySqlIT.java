package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.controllers.DashboardController;
import com.bluemoon.controllers.PersonalAccountController;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.models.PersonalAccountResult.Status;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mindrot.jbcrypt.BCrypt;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** US-013 Service + real DAO + SessionAuditTrail + AuthService on an isolated *_test schema. */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
class PersonalAccountServiceMySqlIT {
    static DatabaseConnection db;
    static final String OLD = "old-secret", NEXT = " new secret ";
    static final String OLD_HASH = BCrypt.hashpw(OLD, BCrypt.gensalt(4));
    long id; String username; AuthService auth; PersonalAccountServiceImpl service;

    static void script(String path) throws Exception {
        String text = Files.readString(Path.of(path)).replaceAll("(?m)^\\s*--.*$", "");
        try (var c = db.getConnection(); var s = c.createStatement()) { for (String q : text.split(";")) if (!q.isBlank()) s.execute(q); }
    }
    @BeforeAll static void schema() throws Exception {
        db = new DatabaseConnection(DatabaseConfig.load());
        try (var c = db.getConnection()) { assertTrue(c.getCatalog().endsWith("_test")); }
        script("database/schema.sql"); script("database/migrations/us013_account_version.sql"); script("database/migrations/us019_audit_log.sql");
    }
    @BeforeEach void seed() throws Exception {
        username = "s" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        try (var c = db.getConnection(); var s = c.prepareStatement(
                "INSERT INTO users(username,password_hash,ho_ten,role) VALUES(?,?,'Original Name','RESIDENT')", Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, username); s.setString(2, OLD_HASH); s.executeUpdate();
            try (var r = s.getGeneratedKeys()) { r.next(); id = r.getLong(1); }
        }
        auth = new AuthService(new AccountDAO(db));
        service = new PersonalAccountServiceImpl(new PersonalAccountDAO(db, new SessionAuditTrail()));
        assertTrue(auth.login(username, OLD).isSuccess());
    }
    @AfterEach void clear() { SessionContext.clear(); }

    String col(String column) throws Exception {
        try (var c = db.getConnection(); var s = c.prepareStatement("SELECT " + column + " FROM users WHERE id=?")) {
            s.setLong(1, id); try (var r = s.executeQuery()) { r.next(); return r.getString(1); }
        }
    }
    List<String> audits() throws Exception {
        var rows = new ArrayList<String>();
        try (var c = db.getConnection(); var s = c.prepareStatement("SELECT CONCAT_WS('|',action,actor_user_id,actor_username,outcome,COALESCE(before_data,''),COALESCE(after_data,'')) FROM audit_logs WHERE object_id=? ORDER BY id")) {
            s.setString(1, Long.toString(id)); try (var r = s.executeQuery()) { while (r.next()) rows.add(r.getString(1)); }
        }
        return rows;
    }
    long version() { return service.view().profile().version(); }

    @Test void ac01RenamePersistsRefreshesSessionAndAuditsRedactedActor() throws Exception {
        var saved = service.updateName(version(), "Trần Thị Bích");
        assertEquals(Status.SUCCESS, saved.status());
        assertEquals("Trần Thị Bích", col("ho_ten"));
        assertSame(saved.profile().account(), SessionContext.getCurrentUser().orElseThrow());
        assertEquals(List.of(username, "RESIDENT", "ACTIVE", OLD_HASH), List.of(col("username"), col("role"), col("trang_thai"), col("password_hash")));
        var rows = audits(); assertEquals(1, rows.size());
        assertTrue(rows.get(0).startsWith("ACCOUNT_PROFILE_UPDATE|" + id + "|" + username + "|SUCCESS"), rows.get(0));
        assertFalse(rows.get(0).contains("Trần Thị Bích")); assertFalse(rows.get(0).contains("Original Name"));
    }

    @Test void ac02PasswordChangeCommitsCost12SignsOutAndOnlyNewPasswordLogsIn() throws Exception {
        var r = service.changePassword(new PasswordChangeForm(version(), OLD, NEXT, NEXT));
        assertEquals(Status.SIGNED_OUT, r.status());
        assertTrue(SessionContext.getCurrentUser().isEmpty());
        assertTrue(col("password_hash").startsWith("$2a$12$"));
        var rows = audits(); assertEquals(1, rows.size());
        assertTrue(rows.get(0).startsWith("ACCOUNT_PASSWORD_CHANGE|" + id + "|" + username + "|SUCCESS"));
        assertFalse(rows.get(0).contains("secret")); assertFalse(rows.get(0).contains("$2a$"));
        assertFalse(auth.login(username, OLD).isSuccess());
        assertFalse(auth.login(username, NEXT.trim()).isSuccess());
        assertTrue(auth.login(username, NEXT).isSuccess());
    }

    @Test void ac03FailedRequestsLeaveHashCountersLockSessionAndAuditUntouched() throws Exception {
        String before = col("CONCAT_WS('|',ho_ten,password_hash,so_lan_sai,trang_thai,version)");
        var session = SessionContext.getCurrentUser().orElseThrow();
        long v = version();
        assertEquals(Status.VALIDATION_ERROR, service.changePassword(new PasswordChangeForm(v, "wrong-secret", NEXT, NEXT)).status());
        assertEquals(Status.VALIDATION_ERROR, service.changePassword(new PasswordChangeForm(v, OLD, "12345", "12345")).status());
        assertEquals(Status.VALIDATION_ERROR, service.updateName(v, " ".repeat(3)).status());
        assertEquals(Status.VALIDATION_ERROR, service.updateName(v, "x".repeat(51)).status());
        assertEquals(before, col("CONCAT_WS('|',ho_ten,password_hash,so_lan_sai,trang_thai,version)"));
        assertSame(session, SessionContext.getCurrentUser().orElseThrow()); assertTrue(audits().isEmpty());
    }

    @Test void ac04SameVersionConcurrentRenamesCommitExactlyOnce() throws Exception {
        long v = version(); var start = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(2);
        try {
            var jobs = new ArrayList<Future<Status>>();
            for (String name : List.of("Writer A", "Writer B")) jobs.add(pool.submit(() -> { start.await(); return service.updateName(v, name).status(); }));
            start.countDown();
            var statuses = new ArrayList<Status>(); for (var j : jobs) statuses.add(j.get(20, TimeUnit.SECONDS));
            assertEquals(1, Collections.frequency(statuses, Status.SUCCESS), statuses.toString());
            assertEquals(1, Collections.frequency(statuses, Status.CONFLICT), statuses.toString());
            assertEquals(v + 1, Long.parseLong(col("version"))); assertEquals(1, audits().size());
            assertEquals(col("ho_ten"), SessionContext.getCurrentUser().orElseThrow().hoTen());
        } finally { pool.shutdownNow(); }
    }

    @Test void ac04AuditFailureRollsBackWriteAndNeverPublishesOrSignsOut() throws Exception {
        var failing = new PersonalAccountServiceImpl(new PersonalAccountDAO(db, (c, a, o, b, n) -> {
            new SessionAuditTrail().record(c, a, o, b, n); throw new SQLException("private audit failure");
        }));
        var session = SessionContext.getCurrentUser().orElseThrow(); long v = version();
        assertEquals(Status.SYSTEM_ERROR, failing.updateName(v, "Rolled back").status());
        assertEquals(Status.SYSTEM_ERROR, failing.changePassword(new PasswordChangeForm(v, OLD, NEXT, NEXT)).status());
        assertEquals(List.of("Original Name", OLD_HASH, Long.toString(v)), List.of(col("ho_ten"), col("password_hash"), col("version")));
        assertSame(session, SessionContext.getCurrentUser().orElseThrow()); assertTrue(audits().isEmpty());
    }

    @Test void ac04LockedAccountStaleVersionAndLogoutAreRefused() throws Exception {
        long v = version();
        assertEquals(Status.CONFLICT, service.updateName(v - 1, "Stale").status());
        try (var c = db.getConnection(); var s = c.prepareStatement("UPDATE users SET trang_thai='LOCKED' WHERE id=?")) { s.setLong(1, id); s.executeUpdate(); }
        assertEquals(Status.DENIED, service.view().status());
        assertEquals(Status.DENIED, service.updateName(v + 1, "Locked").status());
        auth.logout();
        assertEquals(Status.DENIED, service.changePassword(new PasswordChangeForm(v + 1, OLD, NEXT, NEXT)).status());
        assertEquals("Original Name", col("ho_ten")); assertEquals(OLD_HASH, col("password_hash"));
    }

    @Test void ac04LoginRacingPasswordChangeNeverLeavesASessionAfterACommittedChange() throws Exception {
        for (int round = 0; round < 3; round++) {
            if (round > 0) { reset(); assertTrue(auth.login(username, OLD).isSuccess()); }
            long v = version(); var start = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(2);
            try {
                var change = pool.submit(() -> { start.await(); return service.changePassword(new PasswordChangeForm(v, OLD, NEXT, NEXT)).status(); });
                var login = pool.submit(() -> { start.await(); return auth.login(username, OLD).isSuccess(); });
                start.countDown();
                var status = change.get(20, TimeUnit.SECONDS); login.get(20, TimeUnit.SECONDS);
                boolean changed = BCrypt.checkpw(NEXT, col("password_hash"));
                assertEquals(changed, status == Status.SIGNED_OUT);
                assertEquals(changed, SessionContext.getCurrentUser().isEmpty(), "committed change => no session; otherwise login kept it");
            } finally { pool.shutdownNow(); }
        }
    }
    void reset() throws Exception {
        SessionContext.clear();
        try (var c = db.getConnection(); var s = c.prepareStatement("UPDATE users SET password_hash=?,so_lan_sai=0,trang_thai='ACTIVE' WHERE id=?")) {
            s.setString(1, OLD_HASH); s.setLong(2, id); s.executeUpdate();
        }
    }

    /** UI/Service composition: Dev-2 controller wired to the real Service (no production navigation). */
    @Test void dev2ControllerOnRealServiceRenamesThenSignsOutAfterPasswordChange() throws Exception {
        var started = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); started.complete(null); }); } catch (IllegalStateException running) { started.complete(null); }
        started.get(10, TimeUnit.SECONDS);
        var signedOut = new AtomicInteger(); var ui = new AtomicReference<PersonalAccountController>();
        fx(() -> { ui.set(new PersonalAccountController(service, signedOut::incrementAndGet)); new Scene(ui.get().view(), 850, 650); });
        try {
            idle(ui.get());
            fx(() -> { ((TextField) ui.get().view().lookup("#personalName")).setText("Tên từ UI"); ((Button) ui.get().view().lookup("#personalSave")).fire(); });
            idle(ui.get());
            assertEquals("Tên từ UI", col("ho_ten")); assertEquals("Tên từ UI", SessionContext.getCurrentUser().orElseThrow().hoTen());
            fx(() -> {
                ((PasswordField) ui.get().view().lookup("#personalCurrent")).setText(OLD);
                ((PasswordField) ui.get().view().lookup("#personalNew")).setText(NEXT);
                ((PasswordField) ui.get().view().lookup("#personalConfirm")).setText(NEXT);
                ((Button) ui.get().view().lookup("#personalPassword")).fire();
            });
            idle(ui.get());
            assertEquals(1, signedOut.get()); assertTrue(SessionContext.getCurrentUser().isEmpty());
            assertTrue(auth.login(username, NEXT).isSuccess());
        } finally { fx(() -> ui.get().dispose()); }
    }

    /** Issue #66 (P02) regression: real MySQL + Service + Dashboard FXML rename -> refresh -> Home -> password logout. */
    @Test void ac01Ac04RenameRefreshesExistingDashboardAndPreservesHomeThenPasswordChangeLogsOut() throws Exception {
        var started = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); started.complete(null); }); } catch (IllegalStateException running) { started.complete(null); }
        started.get(10, TimeUnit.SECONDS);
        try (var c = db.getConnection(); var s = c.prepareStatement("UPDATE users SET role='ADMIN' WHERE id=?")) { s.setLong(1, id); s.executeUpdate(); }
        assertTrue(auth.login(username, OLD).isSuccess());
        Account original = SessionContext.getCurrentUser().orElseThrow();
        Stage[] stage = {null}; Parent[] root = {null}; DashboardController[] dashboard = {null};
        var logouts = new AtomicInteger();
        try {
            fx(() -> {
                stage[0] = new Stage();
                dashboard[0] = new DashboardController(auth, original, logouts::incrementAndGet);
                var loader = new FXMLLoader(getClass().getResource("/com/bluemoon/views/DashboardView.fxml"));
                loader.setControllerFactory(t -> dashboard[0]);
                try { root[0] = loader.load(); } catch (Exception e) { throw new RuntimeException(e); }
                stage[0].setScene(new Scene(root[0], 1000, 760));
                stage[0].show();
            });
            assertEquals(Status.SUCCESS, service.updateName(version(), "PO Updated Unicode Ánh").status());
            assertEquals("PO Updated Unicode Ánh", col("ho_ten"));
            assertEquals("PO Updated Unicode Ánh", SessionContext.getCurrentUser().orElseThrow().hoTen());
            fx(() -> {
                String shown = ((Label) root[0].lookup("#greeting")).getText();
                String title = ((Label) root[0].lookup("#pageTitle")).getText();
                ((Button) root[0].lookup("#homeButton")).fire();
                assertEquals("PO Updated Unicode Ánh", shown);
                assertTrue(title.contains("PO Updated Unicode Ánh"), "pageTitle=" + title);
                assertEquals(0, logouts.get());
                assertTrue(SessionContext.getCurrentUser().isPresent());
                assertEquals("PO Updated Unicode Ánh", SessionContext.getCurrentUser().orElseThrow().hoTen());
            });
            // Password change after rename must still sign out and invalidate Dashboard navigation.
            assertEquals(Status.SIGNED_OUT, service.changePassword(new PasswordChangeForm(version(), OLD, NEXT, NEXT)).status());
            assertTrue(SessionContext.getCurrentUser().isEmpty());
            fx(() -> {
                ((Button) root[0].lookup("#homeButton")).fire();
                assertEquals(1, logouts.get());
                assertTrue(SessionContext.getCurrentUser().isEmpty());
            });
            assertFalse(auth.login(username, OLD).isSuccess());
            assertTrue(auth.login(username, NEXT).isSuccess());
        } finally {
            fx(() -> { if (dashboard[0] != null) dashboard[0].close(); if (stage[0] != null) stage[0].close(); });
        }
    }

    static void fx(Runnable r) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> { try { r.run(); done.complete(null); } catch (Throwable e) { done.completeExceptionally(e); } });
        try { done.get(10, TimeUnit.SECONDS); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof Error err) throw err;
            if (e.getCause() instanceof Exception ex) throw ex;
            throw e;
        }
    }
    static void idle(PersonalAccountController ui) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < end) { var b = new AtomicBoolean(); fx(() -> b.set(ui.busyProperty().get())); if (!b.get()) return; Thread.sleep(20); }
        fail("UI did not finish");
    }
}
