package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.controllers.DashboardController;
import com.bluemoon.controllers.ResidentStatisticsModule;
import com.bluemoon.dao.AccountDAO;
import com.bluemoon.dao.CurrentVerifiedResidenceSource;
import com.bluemoon.dao.ResidentStatisticsDAO;
import com.bluemoon.models.Account;
import com.bluemoon.models.Gender;
import com.bluemoon.models.Role;
import com.bluemoon.views.ResidentStatisticsGateway.Filter;
import com.bluemoon.views.ResidentStatisticsGateway.Outcome;
import com.bluemoon.views.ResidentStatisticsGateway.Result;
import com.bluemoon.views.ResidentStatisticsGateway.Row;
import com.bluemoon.views.ResidentStatisticsGateway.Status;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mindrot.jbcrypt.BCrypt;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-015 (WBS 2.4.1.2.3) real MySQL 8.x end-to-end integration test:
 * Dev-2 UI + DashboardModule + Dev-3 Service + Dev-1 DAO + real US-004 CurrentVerifiedResidenceSource.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
class ResidentStatisticsServiceMySqlIT {
    private static final String PASSWORD = "Password-123!";
    private static final String PASSWORD_HASH = BCrypt.hashpw(PASSWORD, BCrypt.gensalt(4));
    private static final Filter DEFAULT = new Filter(null, null, null, null);
    private static DatabaseConnection db;

    private AuthService auth;
    private ResidentStatisticsServiceImpl service;

    @BeforeAll
    static void initSchema() throws Exception {
        db = new DatabaseConnection(DatabaseConfig.load());
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Must run on disposable *_test schema");
            assertEquals(8, c.getMetaData().getDatabaseMajorVersion(), "MySQL 8.x required");
        }
        runSql("DROP TABLE IF EXISTS residence_baseline_evidence; DROP TABLE IF EXISTS residence_registration_requests;"
                + "DROP TABLE IF EXISTS residence_changes; DROP TABLE IF EXISTS residents;"
                + "DROP TABLE IF EXISTS households; DROP TABLE IF EXISTS apartments; DROP TABLE IF EXISTS users");
        for (var path : List.of(
                "database/schema.sql",
                "database/migrations/us001_household_apartment.sql",
                "database/migrations/us002_residents.sql",
                "database/migrations/us003_resident_version.sql",
                "database/migrations/us004_residence_history.sql",
                "database/migrations/us004_completion.sql")) {
            runScript(path);
        }
    }

    @BeforeEach
    void resetFixture() throws Exception {
        SessionContext.clear();
        runSql("SET FOREIGN_KEY_CHECKS = 0;"
                + "TRUNCATE TABLE residence_baseline_evidence;"
                + "TRUNCATE TABLE residence_registration_requests;"
                + "TRUNCATE TABLE residence_changes;"
                + "TRUNCATE TABLE residents;"
                + "TRUNCATE TABLE households;"
                + "TRUNCATE TABLE apartments;"
                + "TRUNCATE TABLE users;"
                + "SET FOREIGN_KEY_CHECKS = 1");
        try (var c = db.getConnection(); var ps = c.prepareStatement(
                "INSERT INTO users(id, username, password_hash, ho_ten, role) VALUES "
                        + "(1, 'statadmin', ?, 'Admin Stats', 'ADMIN'),"
                        + "(2, 'statacc', ?, 'Accountant Stats', 'ACCOUNTANT'),"
                        + "(3, 'statres', ?, 'Resident Stats', 'RESIDENT')")) {
            ps.setString(1, PASSWORD_HASH);
            ps.setString(2, PASSWORD_HASH);
            ps.setString(3, PASSWORD_HASH);
            ps.executeUpdate();
        }
        runSql("INSERT INTO apartments VALUES ('P0101', 1, 55.00, 'DANG_O'), ('P3001', 30, 72.00, 'DANG_O');"
                + "INSERT INTO households VALUES ('HK1', 'P0101', '2024-01-01'), ('HK2', 'P3001', '2024-01-01');"
                + "INSERT INTO residents (ma_nhan_khau, ma_ho, ho_ten, ngay_sinh, gioi_tinh, so_cccd, quan_he_chu_ho, ngay_chuyen_den) VALUES "
                + "(1, 'HK1', 'Nguyễn Văn A', '1990-01-01', 'NAM', NULL, 'CON', '2024-01-01'),"
                + "(2, 'HK2', 'Nguyễn Văn A', '1992-05-05', 'NAM', '001092000002', 'CHU_HO', '2024-01-02'),"
                + "(3, 'HK1', 'Trần Thị B', '1995-03-03', 'NU', NULL, 'VO', '2024-01-03'),"
                + "(4, 'HK2', 'Lê Văn C', '1988-07-07', 'NAM', '001088000004', 'CON', '2024-01-04'),"
                + "(5, 'HK1', 'Phạm Thị D', '1960-09-09', 'NU', NULL, 'BO_ME', '2024-01-05')");
        auth = new AuthService(new AccountDAO(db));
        service = ResidentStatisticsServiceImpl.create(db);
    }

    @AfterEach
    void clearSession() {
        SessionContext.clear();
    }

    @Test
    void ac01VerifiedProjectionFiltersCorrectionReplayNullCccdAndNoMutation() throws Exception {
        seedFiveVerifiedStatusesWithCorrection();
        String before = dumpState();

        // Both ADMIN and ACCOUNTANT receive identical verified snapshots.
        for (String user : List.of("statadmin", "statacc")) {
            assertTrue(auth.login(user, PASSWORD).isSuccess());

            // Default: THUONG_TRU (id=1) + TAM_TRU (id=2) only; NULL CCCD and same name preserved.
            Result def = service.summarize(DEFAULT);
            assertEquals(Outcome.SUCCESS, def.outcome());
            assertEquals(2, def.snapshot().count());
            assertEquals(List.of(1L, 2L), def.snapshot().residents().stream().map(Row::residentId).toList());
            assertEquals(Set.of(Status.THUONG_TRU, Status.TAM_TRU),
                    Set.copyOf(def.snapshot().residents().stream().map(Row::status).toList()));

            // Combined filters: household + floor + gender.
            Result hk1Floor1Nam = service.summarize(new Filter("HK1", 1, null, Gender.NAM));
            assertEquals(Outcome.SUCCESS, hk1Floor1Nam.outcome());
            assertEquals(1, hk1Floor1Nam.snapshot().count());
            assertEquals(1L, hk1Floor1Nam.snapshot().residents().get(0).residentId());

            Result hk2Floor30Nam = service.summarize(new Filter("HK2", 30, null, Gender.NAM));
            assertEquals(Outcome.SUCCESS, hk2Floor30Nam.outcome());
            assertEquals(1, hk2Floor30Nam.snapshot().count());
            assertEquals(2L, hk2Floor30Nam.snapshot().residents().get(0).residentId());

            // All 5 explicit statuses (including TAM_VANG from correction replay, DA_CHUYEN_DI, DA_MAT).
            assertSingleResident(service.summarize(new Filter(null, null, Status.THUONG_TRU, null)), 1L);
            assertSingleResident(service.summarize(new Filter(null, null, Status.TAM_TRU, null)), 2L);
            assertSingleResident(service.summarize(new Filter(null, null, Status.TAM_VANG, null)), 3L);
            assertSingleResident(service.summarize(new Filter(null, null, Status.DA_CHUYEN_DI, null)), 4L);
            assertSingleResident(service.summarize(new Filter(null, null, Status.DA_MAT, null)), 5L);

            // Filter by gender NU with default status: resident 3 is TAM_VANG, resident 5 is DA_MAT -> 0.
            Result nuDefault = service.summarize(new Filter(null, null, null, Gender.NU));
            assertEquals(Outcome.SUCCESS, nuDefault.outcome());
            assertEquals(0, nuDefault.snapshot().count());
            assertTrue(nuDefault.snapshot().residents().isEmpty());
        }

        // Strict read-only: database state untouched.
        assertEquals(before, dumpState());
    }

    @Test
    void ac02EmptyMatchIsZeroWhileMissingOrUnverifiedHistoryNeverBecomesZero() throws Exception {
        assertTrue(auth.login("statadmin", PASSWORD).isSuccess());

        // 1) Residents present without US-004 verified history -> INCOMPLETE_DATA (even on non-matching filter!).
        assertIncomplete(service.summarize(DEFAULT));
        assertIncomplete(service.summarize(new Filter("HK2", 1, null, null)));

        // 2) Valid verified population with non-matching filter -> SUCCESS count 0.
        seedFiveVerifiedStatusesWithCorrection();
        Result nonMatching = service.summarize(new Filter("HK2", 1, null, null));
        assertEquals(Outcome.SUCCESS, nonMatching.outcome());
        assertEquals(0, nonMatching.snapshot().count());
        assertTrue(nonMatching.snapshot().residents().isEmpty());

        // 3) Membership mismatch between residents.ma_ho and US-004 projected household -> INCOMPLETE_DATA.
        runSql("UPDATE residents SET ma_ho = 'HK2' WHERE ma_nhan_khau = 1");
        assertIncomplete(service.summarize(DEFAULT));
        assertIncomplete(service.summarize(new Filter("HK2", 1, null, null)));

        // 4) Empty verified population -> SUCCESS count 0.
        runSql("SET FOREIGN_KEY_CHECKS = 0; TRUNCATE TABLE residence_baseline_evidence;"
                + "TRUNCATE TABLE residence_changes; TRUNCATE TABLE residents; SET FOREIGN_KEY_CHECKS = 1");
        Result emptyPop = service.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, emptyPop.outcome());
        assertEquals(0, emptyPop.snapshot().count());
        assertTrue(emptyPop.snapshot().residents().isEmpty());
    }

    @Test
    void ac03InvalidFiltersAndUnknownReferencesReturnValidationErrorWithoutMutatingData() throws Exception {
        seedFiveVerifiedStatusesWithCorrection();
        assertTrue(auth.login("statacc", PASSWORD).isSuccess());
        String before = dumpState();

        for (Filter bad : List.of(
                new Filter("HK-MISSING", null, null, null),
                new Filter("' OR 1=1 --", null, null, null),
                new Filter(null, 15, null, null))) {
            Result res = service.summarize(bad);
            assertEquals(Outcome.VALIDATION_ERROR, res.outcome(), "Expected VALIDATION_ERROR for " + bad);
            assertNull(res.snapshot());
        }
        Result nullFilter = service.summarize(null);
        assertEquals(Outcome.VALIDATION_ERROR, nullFilter.outcome());
        assertNull(nullFilter.snapshot());
        assertEquals(before, dumpState());
    }

    @Test
    void ac04ResidentAndUnauthenticatedDeniedBeforeOpeningAnyConnection() throws Exception {
        seedFiveVerifiedStatusesWithCorrection();
        var connectionsOpened = new AtomicInteger();
        var guardedService = new ResidentStatisticsServiceImpl(filter -> {
            connectionsOpened.incrementAndGet();
            return new ResidentStatisticsDAO(db).summarize(filter);
        }, new RoleBasedAuthorizationService(null));

        // Unauthenticated
        SessionContext.clear();
        Result noSession = guardedService.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, noSession.outcome());
        assertNull(noSession.snapshot());
        assertEquals(0, connectionsOpened.get());

        // RESIDENT logged in via real AuthService
        assertTrue(auth.login("statres", PASSWORD).isSuccess());
        Result resident = guardedService.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, resident.outcome());
        assertNull(resident.snapshot());
        assertEquals(0, connectionsOpened.get());
    }

    @Test
    void snapshotIsolationConcurrencyAndMidQueryLogoutWorkOnRealMySql() throws Exception {
        seedFiveVerifiedStatusesWithCorrection();
        assertTrue(auth.login("statadmin", PASSWORD).isSuccess());

        // 1) Two-connection snapshot isolation: mid-query move committed on another connection
        //    must NOT split residents/residence_changes in the in-flight REPEATABLE READ snapshot.
        var realAdapter = new CurrentVerifiedResidenceSource();
        var moveHookedDao = new ResidentStatisticsDAO(db, (connection, ids) -> {
            insertEvent(1L, "CHUYEN_HO", "THUONG_TRU", "THUONG_TRU", "HK1", "HK2", null);
            runSql("UPDATE residents SET ma_ho = 'HK2' WHERE ma_nhan_khau = 1");
            return realAdapter.currentStatuses(connection, ids);
        });
        var hookedService = new ResidentStatisticsServiceImpl(moveHookedDao, new RoleBasedAuthorizationService(null));
        Result inFlightSnapshot = hookedService.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, inFlightSnapshot.outcome());
        assertEquals(2, inFlightSnapshot.snapshot().count());
        assertEquals("HK1", inFlightSnapshot.snapshot().residents().get(0).household());

        // Subsequent call sees the committed move cleanly.
        Result afterMove = service.summarize(DEFAULT);
        assertEquals(Outcome.SUCCESS, afterMove.outcome());
        assertEquals(2, afterMove.snapshot().count());
        assertEquals("HK2", afterMove.snapshot().residents().get(0).household());

        // 2) Logout during an in-flight real MySQL read denies the result.
        var logoutDao = new ResidentStatisticsDAO(db, (connection, ids) -> {
            var statuses = realAdapter.currentStatuses(connection, ids);
            auth.logout();
            return statuses;
        });
        var logoutService = new ResidentStatisticsServiceImpl(logoutDao, new RoleBasedAuthorizationService(null));
        Result deniedAfterLogout = logoutService.summarize(DEFAULT);
        assertEquals(Outcome.DENIED, deniedAfterLogout.outcome());
        assertNull(deniedAfterLogout.snapshot());

        // 3) Parallel readers under real MySQL return consistent snapshots.
        assertTrue(auth.login("statacc", PASSWORD).isSuccess());
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(4);
        try {
            var futures = new ArrayList<Future<Result>>();
            for (int i = 0; i < 8; i++) {
                Filter filter = (i % 2 == 0) ? DEFAULT : new Filter("HK2", 30, null, Gender.NAM);
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return service.summarize(filter);
                }));
            }
            start.countDown();
            for (var future : futures) {
                Result r = future.get(20, TimeUnit.SECONDS);
                assertEquals(Outcome.SUCCESS, r.outcome());
                assertEquals(2, r.snapshot().count());
                assertEquals(r.snapshot().residents().size(), r.snapshot().count());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void endToEndRealUiModuleDashboardServiceDaoMySqlLifecycle() throws Exception {
        seedFiveVerifiedStatusesWithCorrection();
        startFx();

        // 1) ADMIN logs in via real AuthService, opens ResidentStatisticsModule through DashboardController.
        assertTrue(auth.login("statadmin", PASSWORD).isSuccess());
        Account admin = SessionContext.getCurrentUser().orElseThrow();
        var registration = ResidentStatisticsModule.registration(db);
        var logouts = new AtomicInteger();
        var dashRef = new AtomicReference<DashboardController>();
        var rootRef = new AtomicReference<Parent>();
        try {
            fx(() -> {
                var dashboard = new DashboardController(
                        auth, admin, logouts::incrementAndGet,
                        new RoleBasedAuthorizationService(null), List.of(registration));
                var loader = new FXMLLoader(getClass().getResource("/com/bluemoon/views/DashboardView.fxml"));
                loader.setControllerFactory(t -> dashboard);
                try {
                    Parent root = loader.load();
                    new Scene(root, 1200, 760);
                    root.applyCss();
                    root.layout();
                    dashRef.set(dashboard);
                    rootRef.set(root);
                    ((Button) root.lookup("#" + ResidentStatisticsModule.MODULE_ID + "Button")).fire();
                    root.applyCss();
                    root.layout();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            // Default refresh through real UI -> Service -> DAO -> CurrentVerifiedResidenceSource -> MySQL.
            fx(() -> ((Button) rootRef.get().lookup("#statisticsRefresh")).fire());
            waitIdle(dashRef.get());
            fx(() -> {
                assertEquals("Số cư dân: 2", ((Label) rootRef.get().lookup("#statisticsCount")).getText());
                @SuppressWarnings("unchecked")
                var table = (TableView<Row>) rootRef.get().lookup("#statisticsTable");
                assertEquals(List.of(1L, 2L), table.getItems().stream().map(Row::residentId).toList());
            });

            // Explicit TAM_VANG filter (resident 3 via correction replay).
            fx(() -> {
                @SuppressWarnings("unchecked")
                var statusBox = (ComboBox<Status>) rootRef.get().lookup("#statisticsStatus");
                statusBox.setValue(Status.TAM_VANG);
                ((Button) rootRef.get().lookup("#statisticsRefresh")).fire();
            });
            waitIdle(dashRef.get());
            fx(() -> {
                assertEquals("Số cư dân: 1", ((Label) rootRef.get().lookup("#statisticsCount")).getText());
                @SuppressWarnings("unchecked")
                var table = (TableView<Row>) rootRef.get().lookup("#statisticsTable");
                assertEquals(List.of(3L), table.getItems().stream().map(Row::residentId).toList());
            });

            // Valid non-matching filter -> zero (not error).
            fx(() -> {
                ((TextField) rootRef.get().lookup("#statisticsHousehold")).setText("HK2");
                ((TextField) rootRef.get().lookup("#statisticsFloor")).setText("1");
                @SuppressWarnings("unchecked")
                var statusBox = (ComboBox<Status>) rootRef.get().lookup("#statisticsStatus");
                statusBox.setValue(null);
                ((Button) rootRef.get().lookup("#statisticsRefresh")).fire();
            });
            waitIdle(dashRef.get());
            fx(() -> {
                assertEquals("Số cư dân: 0", ((Label) rootRef.get().lookup("#statisticsCount")).getText());
                assertEquals("Không có cư dân khớp bộ lọc.", ((Label) rootRef.get().lookup("#statisticsMessage")).getText());
            });

            // Break verification in DB -> UI must show insufficient-data, NEVER zero!
            runSql("UPDATE residents SET ma_ho = 'HK2' WHERE ma_nhan_khau = 1");
            fx(() -> ((Button) rootRef.get().lookup("#statisticsReset")).fire());
            waitIdle(dashRef.get());
            fx(() -> {
                assertEquals("Số cư dân: —", ((Label) rootRef.get().lookup("#statisticsCount")).getText());
                assertTrue(((Label) rootRef.get().lookup("#statisticsMessage")).getText().contains("Chưa đủ dữ liệu"));
            });

            // Logout clears session and closes module.
            fx(() -> ((Button) rootRef.get().lookup("#logoutButton")).fire());
            assertEquals(1, logouts.get());
            assertTrue(SessionContext.getCurrentUser().isEmpty());
        } finally {
            if (dashRef.get() != null) {
                fx(dashRef.get()::close);
            }
        }
    }

    private void seedFiveVerifiedStatusesWithCorrection() throws Exception {
        // 1: verified legacy BASELINE (THUONG_TRU in HK1)
        long e1 = insertEvent(1L, "BASELINE", "THUONG_TRU", "THUONG_TRU", null, "HK1", null);
        try (var c = db.getConnection(); var ps = c.prepareStatement(
                "INSERT INTO residence_baseline_evidence(event_id, evidence_reference, evidence_sha256, verified_by, evidence_kind) "
                        + "VALUES (?, 'BQT-TEST-DOC-01', ?, 'BQT Reviewer', 'VERIFIED_BQT')")) {
            ps.setLong(1, e1);
            ps.setString(2, "a".repeat(64));
            ps.executeUpdate();
        }
        // 2: new TAM_TRU in HK2
        insertEvent(2L, "TAM_TRU", "TAM_TRU", "TAM_TRU", null, "HK2", null);
        // 3: new CHUYEN_DEN in HK1, mistakenly recorded CHUYEN_HO to HK2, then corrected to TAM_VANG in HK1
        insertEvent(3L, "CHUYEN_DEN", "THUONG_TRU", "THUONG_TRU", null, "HK1", null);
        long wrongMove = insertEvent(3L, "CHUYEN_HO", "THUONG_TRU", "THUONG_TRU", "HK1", "HK2", null);
        insertEvent(3L, "TAM_VANG", "TAM_VANG", "THUONG_TRU", "HK1", "HK1", wrongMove);
        // 4: new SINH in HK2 -> CHUYEN_DI (DA_CHUYEN_DI)
        insertEvent(4L, "SINH", "THUONG_TRU", "THUONG_TRU", null, "HK2", null);
        insertEvent(4L, "CHUYEN_DI", "DA_CHUYEN_DI", "THUONG_TRU", "HK2", "HK2", null);
        // 5: new SINH in HK1 -> MAT (DA_MAT)
        insertEvent(5L, "SINH", "THUONG_TRU", "THUONG_TRU", null, "HK1", null);
        insertEvent(5L, "MAT", "DA_MAT", "THUONG_TRU", "HK1", "HK1", null);
    }

    private static long insertEvent(long residentId, String type, String after, String prior,
                                    String source, String target, Long corrects) throws SQLException {
        try (var c = db.getConnection(); var ps = c.prepareStatement(
                "INSERT INTO residence_changes(ma_nhan_khau, loai_su_kien, ngay_hieu_luc, effective_at, "
                        + "trang_thai_sau, previous_present_status, ma_ho_nguon, ma_ho_dich, corrects_event_id, recorded_at, recorded_by) "
                        + "VALUES (?, ?, '2026-01-01', '2026-01-01 08:00:00', ?, ?, ?, ?, ?, '2026-01-01 08:00:00', 'it-fixture')",
                java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, residentId);
            ps.setString(2, type);
            ps.setString(3, after);
            ps.setString(4, prior);
            ps.setString(5, source);
            ps.setString(6, target);
            ps.setObject(7, corrects);
            ps.executeUpdate();
            try (var keys = ps.getGeneratedKeys()) {
                assertTrue(keys.next());
                return keys.getLong(1);
            }
        }
    }

    private static void assertSingleResident(Result result, long expectedId) {
        assertEquals(Outcome.SUCCESS, result.outcome());
        assertEquals(1, result.snapshot().count());
        assertEquals(1, result.snapshot().residents().size());
        assertEquals(expectedId, result.snapshot().residents().get(0).residentId());
    }

    private static void assertIncomplete(Result result) {
        assertEquals(Outcome.INCOMPLETE_DATA, result.outcome());
        assertNull(result.snapshot());
    }

    private static String dumpState() throws SQLException {
        var sb = new StringBuilder();
        try (var c = db.getConnection(); var s = c.createStatement()) {
            for (var sql : List.of(
                    "SELECT CONCAT_WS('|', ma_nhan_khau, ma_ho, ho_ten, gioi_tinh, COALESCE(so_cccd,'NULL')) FROM residents ORDER BY ma_nhan_khau",
                    "SELECT CONCAT_WS('|', id, ma_nhan_khau, loai_su_kien, trang_thai_sau, COALESCE(ma_ho_nguon,''), ma_ho_dich, COALESCE(corrects_event_id,'')) FROM residence_changes ORDER BY id",
                    "SELECT CONCAT_WS('|', event_id, evidence_kind) FROM residence_baseline_evidence ORDER BY event_id")) {
                try (var rs = s.executeQuery(sql)) {
                    while (rs.next()) {
                        sb.append(rs.getString(1)).append('\n');
                    }
                }
            }
        }
        return sb.toString();
    }

    private static void runScript(String path) throws Exception {
        String text = Files.readString(Path.of(path), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*--.*$", "");
        runSql(text);
    }

    private static void runSql(String script) throws SQLException {
        try (Connection c = db.getConnection(); var s = c.createStatement()) {
            s.execute("SET NAMES utf8mb4");
            for (String stmt : script.split(";")) {
                if (!stmt.isBlank()) {
                    s.execute(stmt);
                }
            }
        }
    }

    private static void startFx() throws Exception {
        var started = new CompletableFuture<Void>();
        try {
            Platform.startup(() -> { Platform.setImplicitExit(false); started.complete(null); });
        } catch (IllegalStateException running) {
            started.complete(null);
        }
        started.get(10, TimeUnit.SECONDS);
    }

    private static void waitIdle(DashboardController dashboard) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            var busy = new AtomicBoolean();
            fx(() -> busy.set(dashboard.isBusy()));
            if (!busy.get()) {
                return;
            }
            Thread.sleep(20);
        }
        fail("Dashboard UI stayed busy");
    }

    private static void fx(Runnable action) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> {
            try { action.run(); done.complete(null); }
            catch (Throwable t) { done.completeExceptionally(t); }
        });
        try { done.get(10, TimeUnit.SECONDS); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof Error err) throw err;
            if (e.getCause() instanceof RuntimeException re) throw re;
            throw e;
        }
    }
}
