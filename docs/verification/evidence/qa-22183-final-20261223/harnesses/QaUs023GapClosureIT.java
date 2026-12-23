package com.bluemoon.controllers;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.FinanceReportDAO;
import com.bluemoon.dao.FinanceReportRepository;
import com.bluemoon.dao.UtilityDAO;
import com.bluemoon.dao.UtilityTxHooks;
import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import com.bluemoon.models.UtilityConfirmFullRequest;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityRecordRequest;
import com.bluemoon.models.UtilityResult;
import com.bluemoon.models.UtilityStatus;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.UtilityService;
import com.bluemoon.services.UtilityServiceImpl;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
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
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(named = "qa.us023.gap.it", matches = "true")
class QaUs023GapClosureIT {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2030-01-02T00:00:00Z"), ZoneOffset.UTC);
    private static String jdbcUrl;
    private static Properties restrictedProps;
    private static String adminUser;
    private static String adminPass;
    private static Account acct71;
    private static Account admin1;
    private static Account res99;

    private UtilityController ui;

    @BeforeAll
    static void init() throws Exception {
        jdbcUrl = System.getProperty("qa.mysql.url");
        Path propsPath = Path.of(System.getProperty("qa.scoped.properties"));
        restrictedProps = new Properties();
        try (var r = Files.newBufferedReader(propsPath)) {
            restrictedProps.load(r);
        }
        adminUser = System.getProperty("qa.admin.user", "root");
        adminPass = System.getProperty("qa.admin.password");
        acct71 = new Account(71L, "acct71qa", "Ke toan 71", Role.ACCOUNTANT);
        admin1 = new Account(1L, "adminqa", "Admin QA", Role.ADMIN);
        res99 = new Account(99L, "res99qa", "Cu dan 99", Role.RESIDENT);

        try (Connection c = openRestricted(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT CURRENT_USER(), VERSION(), DATABASE()")) {
            assertTrue(rs.next());
            System.out.println("QA_RESTRICTED_IDENTITY=" + rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3));
        }

        var done = new CompletableFuture<Void>();
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                done.complete(null);
            });
        } catch (IllegalStateException alreadyRunning) {
            done.complete(null);
        }
        done.get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (ui != null) {
            UtilityController toClose = ui;
            ui = null;
            fx(toClose::close);
        }
        clearSession();
    }

    private static Connection openRestricted() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, restrictedProps);
    }

    private static Connection openAdmin() throws SQLException {
        Properties p = new Properties(restrictedProps);
        p.setProperty("user", adminUser);
        p.setProperty("password", adminPass);
        return DriverManager.getConnection(jdbcUrl, p);
    }

    private static void setSession(Account account) {
        try {
            var m = Class.forName("com.bluemoon.services.SessionContext").getDeclaredMethod("setCurrentUser", Account.class);
            m.setAccessible(true);
            m.invoke(null, account);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void clearSession() {
        try {
            var m = Class.forName("com.bluemoon.services.SessionContext").getDeclaredMethod("clear");
            m.setAccessible(true);
            m.invoke(null);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static DatabaseConnection adminDb() throws Exception {
        var ctor = DatabaseConfig.class.getDeclaredConstructor(String.class, String.class, String.class);
        ctor.setAccessible(true);
        return new DatabaseConnection(ctor.newInstance(jdbcUrl, adminUser, adminPass));
    }

    private static UtilityService realService(UtilityTxHooks hooks) {
        UtilityDAO dao = new UtilityDAO(QaUs023GapClosureIT::openRestricted, hooks);
        return new UtilityServiceImpl(dao, new RoleBasedAuthorizationService(null), FIXED_CLOCK);
    }

    private static int adminCount(String sql, String param) throws SQLException {
        try (Connection c = openAdmin(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (param != null) ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getInt(1);
            }
        }
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var f = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                f.complete(action.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(15, TimeUnit.SECONDS);
    }

    private static void fx(Runnable action) throws Exception {
        fx(() -> {
            action.run();
            return null;
        });
    }

    private static void waitUntil(Callable<Boolean> cond, long timeoutMs, String msg) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (fx(cond)) return;
            Thread.sleep(25);
        }
        fail("Timed out waiting for: " + msg);
    }

    private static void printLabels(Node node) {
        if (node instanceof javafx.scene.control.Label l && l.getText() != null && !l.getText().isBlank()) {
            System.out.println("  LBL: " + l.getText());
        }
        if (node instanceof Parent p) {
            for (Node c : p.getChildrenUnmodifiable()) printLabels(c);
        }
    }

    private static Button findButtonByText(Parent root, String text) {
        return (Button) findBy(root, n -> n instanceof Button b && text.equals(b.getText()));
    }

    private static Node findBy(Node root, java.util.function.Predicate<Node> pred) {
        if (pred.test(root)) return root;
        if (root instanceof Parent p) {
            for (Node child : p.getChildrenUnmodifiable()) {
                Node found = findBy(child, pred);
                if (found != null) return found;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static TableView<UtilityObligationView> findTable(Parent root) {
        return (TableView<UtilityObligationView>) findBy(root, n -> n instanceof TableView);
    }

    // GAP-01: Populated US-007 / US-008 / US-016 invariance across real restricted US-023 mutations
    @Test
    void gap01_populatedBillingAndReportingInvariance() throws Exception {
        FinanceReportDAO reportDao = new FinanceReportDAO(adminDb(), FIXED_CLOCK);
        FinanceReportRepository.PeriodSnapshot beforeSnap = reportDao.readPeriodSnapshot("2026-12");
        assertEquals(2, beforeSnap.details().size(), "Expected 2 populated US-007 invoices");
        assertEquals(0, beforeSnap.totalBilled().compareTo(new BigDecimal("1750000.00")));
        assertEquals(0, beforeSnap.totalPaid().compareTo(new BigDecimal("1600000.00")));
        assertEquals(0, beforeSnap.totalDebt().compareTo(new BigDecimal("150000.00")));

        int beforePeriods = adminCount("SELECT COUNT(*) FROM billing_periods", null);
        int beforeLines = adminCount("SELECT COUNT(*) FROM invoice_lines", null);
        int beforeReceipts = adminCount("SELECT COUNT(*) FROM phieu_thu", null);
        int beforeFeeTypes = adminCount("SELECT COUNT(*) FROM fee_types", null);
        int beforeVehicles = adminCount("SELECT COUNT(*) FROM vehicle_identity_revisions", null);

        // Execute real US-023 mutations via RESTRICTED identity
        setSession(acct71);
        UtilityService svc = realService(UtilityTxHooks.NOOP);
        String invKey = "000Inv-" + UUID.randomUUID().toString().substring(0, 8);
        UUID req1 = UUID.randomUUID();
        var rec = svc.recordObligation(new UtilityRecordRequest(
                req1, UtilityProvider.WATER_DEMO, " \u00A0" + invKey + " ", "H-DEMO", "2030-01", new BigDecimal("350000.00")));
        assertEquals(UtilityResult.Status.SUCCESS, rec.status());
        assertEquals(invKey, rec.payload().externalInvoiceNumber());

        UUID req2 = UUID.randomUUID();
        var conf = svc.confirmFullReceipt(new UtilityConfirmFullRequest(
                req2, rec.payload().obligationId(), rec.payload().version()));
        assertEquals(UtilityResult.Status.SUCCESS, conf.status());
        assertEquals(UtilityStatus.PAID, conf.payload().status());

        // Duplicate replay returns original UNPAID/v0
        var replay = svc.recordObligation(new UtilityRecordRequest(
                req1, UtilityProvider.WATER_DEMO, invKey, "H-DEMO", "2030-01", new BigDecimal("350000.00")));
        assertEquals(UtilityResult.Status.SUCCESS, replay.status());
        assertEquals(UtilityStatus.UNPAID, replay.payload().status());

        // Verify ZERO impact on populated US-007 / US-008 / US-016 / US-022 tables & FinanceReportDAO snapshot
        FinanceReportRepository.PeriodSnapshot afterSnap = reportDao.readPeriodSnapshot("2026-12");
        assertEquals(beforeSnap.details(), afterSnap.details());
        assertEquals(0, beforeSnap.totalBilled().compareTo(afterSnap.totalBilled()));
        assertEquals(0, beforeSnap.totalPaid().compareTo(afterSnap.totalPaid()));
        assertEquals(0, beforeSnap.totalDebt().compareTo(afterSnap.totalDebt()));
        assertEquals(0, beforeSnap.collectionRatePercent().compareTo(afterSnap.collectionRatePercent()));
        assertEquals(beforePeriods, adminCount("SELECT COUNT(*) FROM billing_periods", null));
        assertEquals(beforeLines, adminCount("SELECT COUNT(*) FROM invoice_lines", null));
        assertEquals(beforeReceipts, adminCount("SELECT COUNT(*) FROM phieu_thu", null));
        assertEquals(beforeFeeTypes, adminCount("SELECT COUNT(*) FROM fee_types", null));
        assertEquals(beforeVehicles, adminCount("SELECT COUNT(*) FROM vehicle_identity_revisions", null));
        System.out.println("GAP01_INVAR_OK=invoices:2,receipts:2,total:1750000.00,paid:1600000.00,debt:150000.00,rate:" + afterSnap.collectionRatePercent() + ",delta:0");
    }

    // GAP-02: Real UI -> Service -> DAO -> MySQL E2E under official RESTRICTED fixture
    @Test
    void gap02_realUiToServiceToDaoRestrictedE2E() throws Exception {
        String invKey = "000UiQa-" + UUID.randomUUID().toString().substring(0, 8);
        UUID regReq = UUID.randomUUID();
        UUID confReq = UUID.randomUUID();
        UtilityService svc = realService(UtilityTxHooks.NOOP);

        setSession(acct71);
        var dialogs = new UtilityController.DialogPrompter() {
            @Override
            public Optional<UtilityRecordRequest> promptRegister() {
                return Optional.of(new UtilityRecordRequest(
                        regReq, UtilityProvider.PWR_DEMO, " \u00A0" + invKey + " ", "H-DEMO", "2030-02", new BigDecimal("420000.00")));
            }
            @Override
            public Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
                return Optional.of(new UtilityConfirmFullRequest(
                        confReq, row.obligationId(), row.version()));
            }
        };
        ui = fx(() -> new UtilityController(() -> svc, dialogs));
        var root = ui.view();
        var table = findTable(root);
        Button regBtn = findButtonByText(root, "Ghi nhận nghĩa vụ");
        Button confBtn = findButtonByText(root, "Xác nhận thu đủ");

        fx(() -> regBtn.fire());
        waitUntil(() -> !ui.busyProperty().get() && table.getItems().stream().anyMatch(r -> invKey.equals(r.externalInvoiceNumber())),
                10000, "UI table shows newly registered UNPAID obligation");
        UtilityObligationView created = fx(() -> table.getItems().stream()
                .filter(r -> invKey.equals(r.externalInvoiceNumber())).findFirst().orElseThrow());
        assertEquals(UtilityStatus.UNPAID, created.status());
        assertEquals(0L, created.version());
        assertEquals("P0001", created.entryApartmentCode());

        fx(() -> table.getSelectionModel().select(created));
        fx(() -> confBtn.fire());
        waitUntil(() -> !ui.busyProperty().get() && table.getItems().stream()
                .anyMatch(r -> invKey.equals(r.externalInvoiceNumber()) && r.status() == UtilityStatus.PAID),
                10000, "UI table refreshes obligation to PAID/v1");

        assertEquals(1, adminCount("SELECT COUNT(*) FROM audit_logs WHERE action='UTILITY_OBLIGATION_CREATE' AND JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.request_id'))=?", regReq.toString()));
        assertEquals(1, adminCount("SELECT COUNT(*) FROM audit_logs WHERE action='UTILITY_FULL_CONFIRM' AND JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.request_id'))=?", confReq.toString()));

        // ADMIN: read-only
        fx(ui::close);
        setSession(admin1);
        ui = fx(() -> new UtilityController(() -> svc, dialogs));
        var adminRoot = ui.view();
        assertTrue(findButtonByText(adminRoot, "Ghi nhận nghĩa vụ").isDisabled());
        assertTrue(findButtonByText(adminRoot, "Xác nhận thu đủ").isDisabled());
        fx(() -> findButtonByText(adminRoot, "Làm mới").fire());
        waitUntil(() -> !ui.busyProperty().get() && findTable(adminRoot).getItems().stream()
                .anyMatch(r -> invKey.equals(r.externalInvoiceNumber())),
                10000, "ADMIN read-only loads obligation");

        // RESIDENT: disabled with 0 calls
        fx(ui::close);
        AtomicInteger calls = new AtomicInteger(0);
        UtilityService countingSvc = (UtilityService) Proxy.newProxyInstance(
                UtilityService.class.getClassLoader(),
                new Class<?>[]{UtilityService.class},
                (proxy, method, args) -> {
                    calls.incrementAndGet();
                    return method.invoke(svc, args);
                });
        setSession(res99);
        ui = fx(() -> new UtilityController(() -> countingSvc, dialogs));
        var resRoot = ui.view();
        assertTrue(resRoot.isDisabled());
        assertEquals(0, calls.get());
        System.out.println("GAP02_UI_E2E_OK=invKey:" + invKey);
    }

    // GAP-03: Real UI ambiguous commit reply lost -> UNKNOWN pending retained -> retry reconciles with 0 duplicates
    @Test
    void gap03_realUiAmbiguousCommitEntersPendingAndReconciles() throws Exception {
        String invKey = "000Amb-" + UUID.randomUUID().toString().substring(0, 8);
        UUID regReq = UUID.randomUUID();
        AtomicBoolean dropCommitReply = new AtomicBoolean(true);

        UtilityDAO proxyDao = new UtilityDAO(() -> {
            Connection real = openRestricted();
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    (p, m, a) -> {
                        if ("commit".equals(m.getName()) && dropCommitReply.compareAndSet(true, false)) {
                            real.commit();
                            throw new SQLException("Simulated lost commit reply", "08006", 2013);
                        }
                        try {
                            return m.invoke(real, a);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        }, UtilityTxHooks.NOOP);
        UtilityService svc = new UtilityServiceImpl(proxyDao, new RoleBasedAuthorizationService(null), FIXED_CLOCK);

        setSession(acct71);
        var dialogs = new UtilityController.DialogPrompter() {
            @Override
            public Optional<UtilityRecordRequest> promptRegister() {
                return Optional.of(new UtilityRecordRequest(
                        regReq, UtilityProvider.WATER_DEMO, invKey, "H-DEMO", "2030-03", new BigDecimal("190000.00")));
            }
            @Override
            public Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
                return Optional.empty();
            }
        };
        ui = fx(() -> new UtilityController(() -> svc, dialogs));
        var root = ui.view();
        var table = findTable(root);
        Button regBtn = findButtonByText(root, "Ghi nhận nghĩa vụ");
        Button retryBtn = findButtonByText(root, "Thử lại cùng mã yêu cầu");

        fx(() -> regBtn.fire());
        waitUntil(() -> !ui.busyProperty().get() && retryBtn.isVisible(),
                10000, "UI enters UNKNOWN pending and shows retry button");

        fx(() -> retryBtn.fire());
        waitUntil(() -> !ui.busyProperty().get() && !retryBtn.isVisible()
                && table.getItems().stream().anyMatch(r -> invKey.equals(r.externalInvoiceNumber())),
                10000, "Retry reconciles durable receipt, hides retry button, and refreshes table");

        assertEquals(1, adminCount("SELECT COUNT(*) FROM utility_obligations WHERE external_invoice_key=?", invKey));
        assertEquals(1, adminCount("SELECT COUNT(*) FROM utility_mutation_requests WHERE request_id=?", regReq.toString()));
        assertEquals(1, adminCount("SELECT COUNT(*) FROM audit_logs WHERE action='UTILITY_OBLIGATION_CREATE' AND JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.request_id'))=?", regReq.toString()));
        System.out.println("GAP03_AMB_RETRY_OK=invKey:" + invKey + ",rows:1,req:1,audit:1");
    }
}
