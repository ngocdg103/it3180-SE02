package com.bluemoon.controllers;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import com.bluemoon.services.AccessDeniedException;
import com.bluemoon.services.AuthorizationService;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.FeeRateAnnouncementResult;
import com.bluemoon.services.FeeRateAnnouncementResult.Status;
import com.bluemoon.services.FeeRateAnnouncementService;
import com.bluemoon.services.RateAnnouncementExportService;
import com.bluemoon.services.RateAnnouncementFormatter;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.SessionAuditTrail;
import com.bluemoon.services.SessionContext;
import com.bluemoon.views.DashboardModule;
import com.bluemoon.views.ModuleRegistration;
import java.lang.reflect.Field;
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
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focused mock UI tests for CR-024 / US-024 building-wide fee-rate announcements.
 * Uses controlled mock FeeRateAnnouncementService, real RBAC, real HTML exporter, and real FXML/FX thread.
 */
class RateAnnouncementUiTest {
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);

    private MockService mockService;
    private RateAnnouncementController controller;
    private Parent view;
    private List<AuditEntry> auditRows;
    private AtomicBoolean failAudit;
    private volatile Optional<Path> selectedPath;
    private volatile String lastSuggestedName;

    @BeforeAll
    static void toolkit() throws Exception {
        var ready = new CompletableFuture<Void>();
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                ready.complete(null);
            });
        } catch (IllegalStateException started) {
            ready.complete(null);
        }
        ready.get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void cleanup() throws Exception {
        if (mockService != null) {
            mockService.releaseAll();
        }
        if (controller != null) {
            fx(() -> {
                controller.dispose();
                return null;
            });
            ExecutorService pool = workerPool();
            if (pool != null) {
                assertTrue(pool.awaitTermination(8, TimeUnit.SECONDS));
            }
            fx(() -> null);
            controller = null;
        }
        FeeCategorySessionFixture.use(null);
    }

    private static List<FeeRateAnnouncementView> sampleAnnouncements() {
        return List.of(
                new FeeRateAnnouncementView(
                        101L, 501L, "PHI_QL", "Phí quản lý chung cư",
                        ChargeMethod.THEO_DIEN_TICH,
                        new BigDecimal("7000.00"), new BigDecimal("8000.50"),
                        LocalDate.of(2027, 1, 1),
                        "Điều chỉnh theo nghị quyết Hội nghị nhà chung cư 2026",
                        Instant.parse("2026-12-20T02:30:00Z")),
                new FeeRateAnnouncementView(
                        102L, 502L, "PHI_VS", "Phí vệ sinh môi trường",
                        ChargeMethod.THEO_NHAN_KHAU,
                        null, new BigDecimal("6000.00"),
                        LocalDate.of(2026, 12, 1),
                        "Áp dụng mức giá ban đầu cho năm vận hành mới",
                        Instant.parse("2026-11-25T08:15:00Z")),
                new FeeRateAnnouncementView(
                        103L, 503L, "PHI_QL", "Phí quản lý chung cư",
                        ChargeMethod.THEO_DIEN_TICH,
                        new BigDecimal("6500.00"), new BigDecimal("7000.00"),
                        LocalDate.of(2026, 1, 1),
                        "Đơn giá áp dụng từ đầu năm 2026",
                        Instant.parse("2025-12-15T03:00:00Z")),
                new FeeRateAnnouncementView(
                        104L, 504L, "PHI_BAO_TRI", "Phí dịch vụ cố định",
                        ChargeMethod.THEO_CAN_HO,
                        new BigDecimal("100000.00"), new BigDecimal("95000.00"),
                        LocalDate.of(2026, 10, 1),
                        "",
                        Instant.parse("2026-09-20T04:00:00Z"))
        );
    }

    private void open(Role role, List<FeeRateAnnouncementView> initialRows) throws Exception {
        mockService = new MockService(initialRows);
        auditRows = new CopyOnWriteArrayList<>();
        failAudit = new AtomicBoolean(false);
        selectedPath = Optional.empty();
        lastSuggestedName = "";
        FeeCategorySessionFixture.use(role);
        AuthorizationService auth = new RoleBasedAuthorizationService(null);
        var exporter = new RateAnnouncementExportService(
                auth,
                entry -> {
                    if (failAudit.get()) {
                        throw new SQLException("audit unavailable");
                    }
                    auditRows.add(entry);
                },
                new SessionAuditTrail(),
                FIXED_CLOCK);
        view = fx(() -> {
            controller = new RateAnnouncementController(
                    mockService,
                    exporter,
                    auth,
                    FIXED_CLOCK,
                    java.util.concurrent.Executors.newSingleThreadExecutor(job -> {
                        var t = new Thread(job, "test-rate-announcement-worker");
                        t.setDaemon(true);
                        return t;
                    }),
                    true,
                    name -> {
                        lastSuggestedName = name;
                        return selectedPath;
                    });
            Parent root = RateAnnouncementController.load(controller);
            new Scene(root, 1160, 700);
            root.applyCss();
            root.layout();
            return root;
        });
    }

    private ExecutorService workerPool() throws Exception {
        Field f = RateAnnouncementController.class.getDeclaredField("executor");
        f.setAccessible(true);
        return (ExecutorService) f.get(controller);
    }

    @SuppressWarnings("unchecked")
    private <T> T node(String id) {
        return (T) view.lookup("#" + id);
    }

    private String label(String id) {
        return this.<Label>node(id).getText();
    }

    private TableView<FeeRateAnnouncementView> table() {
        return node("announcementTable");
    }

    private void waitIdle() throws Exception {
        until(() -> !controller.busyProperty().get());
    }

    private void until(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (fx(condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(10);
        }
        fail("Timed out waiting for UI condition");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var done = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                done.complete(action.call());
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
        return done.get(10, TimeUnit.SECONDS);
    }

    @Test
    void residentHasReadOnlyListAndDetailWithoutExportOrPreviewAndServiceEnforcesExportDenied() throws Exception {
        open(Role.RESIDENT, sampleAnnouncements());
        waitIdle();

        assertEquals(4, fx(() -> table().getItems().size()));
        assertEquals(RateAnnouncementController.SUBTITLE_RESIDENT, fx(() -> label("roleSubtitleLabel")));
        assertFalse(fx(() -> this.<Button>node("exportHtmlButton").isVisible()));
        assertFalse(fx(() -> this.<Button>node("exportHtmlButton").isManaged()));
        assertFalse(fx(() -> this.<Button>node("previewHtmlButton").isVisible()));
        assertFalse(fx(() -> this.<Button>node("previewHtmlButton").isManaged()));
        assertFalse(fx(() -> this.<VBox>node("previewSection").isVisible()));
        assertTrue(fx(() -> label("detailFeeName").contains("Phí quản lý chung cư")));
        assertFalse(mockService.anyOnFxThread.get());

        // Direct exporter call as RESIDENT must fail closed at the authorization boundary.
        AuthorizationService auth = new RoleBasedAuthorizationService(null);
        var directExporter = new RateAnnouncementExportService(
                auth,
                entry -> fail("Audit must not be written for unauthorized export"),
                new SessionAuditTrail(),
                FIXED_CLOCK);
        Path target = Files.createTempFile("should-not-write", ".html");
        Files.deleteIfExists(target);
        assertThrows(AccessDeniedException.class,
                () -> directExporter.export(sampleAnnouncements().get(0), target));
        assertFalse(Files.exists(target));
    }

    @Test
    void staffCanPreviewAndExportPrintableHtmlWithAuditedLifecycle(@TempDir Path dir) throws Exception {
        for (Role role : List.of(Role.ADMIN, Role.ACCOUNTANT)) {
            open(role, sampleAnnouncements());
            waitIdle();
            assertEquals(RateAnnouncementController.SUBTITLE_STAFF, fx(() -> label("roleSubtitleLabel")));
            assertTrue(fx(() -> this.<Button>node("exportHtmlButton").isVisible()));
            assertTrue(fx(() -> this.<Button>node("previewHtmlButton").isVisible()));

            // Preview toggle works for staff
            fx(() -> {
                this.<Button>node("previewHtmlButton").fire();
                return null;
            });
            assertTrue(fx(() -> this.<VBox>node("previewSection").isVisible()));
            assertTrue(fx(() -> this.<TextArea>node("htmlPreviewArea").getText().contains("THÔNG BÁO THAY ĐỔI ĐƠN GIÁ")));

            // Cancel writes nothing and records zero audit entries
            selectedPath = Optional.empty();
            fx(() -> {
                this.<Button>node("exportHtmlButton").fire();
                return null;
            });
            assertTrue(fx(() -> label("messageLabel").contains("Đã hủy")));
            assertTrue(auditRows.isEmpty());

            // Confirmed export writes HTML + STARTED/SUCCESS audit without HTML or reason text
            Path out = dir.resolve("announcement-" + role.name().toLowerCase() + ".html");
            selectedPath = Optional.of(out);
            fx(() -> {
                this.<Button>node("exportHtmlButton").fire();
                return null;
            });
            waitIdle();
            assertTrue(Files.exists(out));
            assertEquals("thong-bao-don-gia-phi_ql-2027-01-01.html", lastSuggestedName);
            String html = Files.readString(out, StandardCharsets.UTF_8);
            assertTrue(html.contains("THÔNG BÁO THAY ĐỔI ĐƠN GIÁ"));
            assertTrue(html.contains("Phí quản lý chung cư (PHI_QL)"));
            assertTrue(html.contains("Theo diện tích"));
            assertTrue(html.contains("7.000 VNĐ/m²/tháng"));
            assertTrue(html.contains("8.000,50 VNĐ/m²/tháng"));
            assertTrue(html.contains("01/01/2027 (Sắp áp dụng)"));
            assertTrue(html.contains("20/12/2026 09:30"));
            assertTrue(html.contains("Điều chỉnh theo nghị quyết Hội nghị nhà chung cư 2026"));
            assertTrue(html.contains("không gửi email, SMS"));
            assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS),
                    auditRows.stream().map(AuditEntry::outcome).toList());
            for (AuditEntry row : auditRows) {
                assertEquals(AuditAction.NOTICE_EXPORT, row.action());
                assertTrue(row.afterData().contains("\"pham_vi\":\"RATE_ANNOUNCEMENT\""));
                assertFalse(row.afterData().contains("<html"));
                assertFalse(row.afterData().contains("nghị quyết"));
            }

            // Audit failure fails closed without claiming success
            auditRows.clear();
            failAudit.set(true);
            Path blocked = dir.resolve("blocked-" + role.name().toLowerCase() + ".html");
            selectedPath = Optional.of(blocked);
            fx(() -> {
                this.<Button>node("exportHtmlButton").fire();
                return null;
            });
            waitIdle();
            assertFalse(Files.exists(blocked));
            assertTrue(fx(() -> label("messageLabel").contains("Không ghi được nhật ký")));

            cleanup();
        }
    }

    @Test
    void unauthenticatedUserIsDeniedWithZeroServiceAndExportCalls() throws Exception {
        open(null, sampleAnnouncements());
        waitIdle();
        assertEquals(RateAnnouncementController.DENIED, fx(() -> label("messageLabel")));
        assertEquals(0, mockService.listCalls.get());
        assertEquals(0, mockService.detailCalls.get());
        assertTrue(fx(() -> table().getItems().isEmpty()));
        assertTrue(fx(() -> this.<Button>node("refreshButton").isDisabled()));
        assertFalse(fx(() -> this.<Button>node("exportHtmlButton").isVisible()));
        assertTrue(auditRows.isEmpty());
    }

    @Test
    void futureEffectiveAndInitialRateNullPreviousAreDisplayedAccuratelyWithoutZero() throws Exception {
        List<FeeRateAnnouncementView> rows = sampleAnnouncements();
        open(Role.RESIDENT, rows);
        waitIdle();

        // Future-effective item (101) appears immediately as "Sắp áp dụng"; 103 is reached on 2026-12-23.
        assertEquals(RateAnnouncementFormatter.STATUS_UPCOMING,
                RateAnnouncementFormatter.effectiveStatus(rows.get(0), rows, TODAY));
        assertEquals(RateAnnouncementFormatter.STATUS_EFFECTIVE_REACHED,
                RateAnnouncementFormatter.effectiveStatus(rows.get(1), rows, TODAY));
        assertEquals(RateAnnouncementFormatter.STATUS_EFFECTIVE_REACHED,
                RateAnnouncementFormatter.effectiveStatus(rows.get(2), rows, TODAY));
        // On 2027-01-01, 101 takes effect and supersedes 103 for PHI_QL.
        LocalDate effectiveDay = LocalDate.of(2027, 1, 1);
        assertEquals(RateAnnouncementFormatter.STATUS_EFFECTIVE_REACHED,
                RateAnnouncementFormatter.effectiveStatus(rows.get(0), rows, effectiveDay));
        assertEquals(RateAnnouncementFormatter.STATUS_SUPERSEDED,
                RateAnnouncementFormatter.effectiveStatus(rows.get(2), rows, effectiveDay));

        // Select initial rate row (oldRate == null)
        fx(() -> {
            table().getSelectionModel().select(1);
            return null;
        });
        waitIdle();
        assertEquals(RateAnnouncementFormatter.INITIAL_TABLE_LABEL,
                RateAnnouncementFormatter.oldRateTableLabel(rows.get(1)));
        assertEquals(RateAnnouncementFormatter.INITIAL_DETAIL_LABEL, fx(() -> label("detailOldRate")));
        assertEquals(RateAnnouncementFormatter.INITIAL_DIFF_LABEL, fx(() -> label("detailDifference")));
        assertFalse(fx(() -> label("detailOldRate").contains("0 VNĐ")));
        assertEquals("6.000 VNĐ/người/tháng", fx(() -> label("detailNewRate")));
        assertEquals("Theo nhân khẩu", fx(() -> label("detailMethod")));

        // Select negative delta row with blank reason
        fx(() -> {
            table().getSelectionModel().select(3);
            return null;
        });
        waitIdle();
        assertEquals("100.000 VNĐ/căn hộ/tháng", fx(() -> label("detailOldRate")));
        assertEquals("95.000 VNĐ/căn hộ/tháng", fx(() -> label("detailNewRate")));
        assertEquals("-5.000 VNĐ/căn hộ/tháng (-5,00%)", fx(() -> label("detailDifference")));
        assertEquals(RateAnnouncementFormatter.NO_REASON_LABEL, fx(() -> label("detailReason")));
    }

    @Test
    void formattingHandlesWholeAndFractionalVndAndPositiveDelta() {
        var sample = sampleAnnouncements().get(0);
        assertEquals("7.000 VNĐ", RateAnnouncementFormatter.formatRate(sample.oldRate()));
        assertEquals("8.000,50 VNĐ", RateAnnouncementFormatter.formatRate(sample.newRate()));
        assertEquals("+1.000,50 VNĐ/m²/tháng (+14,29%)", RateAnnouncementFormatter.differenceLabel(sample));
        assertEquals("01/01/2027", RateAnnouncementFormatter.formatDate(sample.effectiveDate()));
        assertEquals("20/12/2026 09:30", RateAnnouncementFormatter.formatPublishedAt(sample.publishedAt()));
        // Exact precision >2 decimals without silent rounding
        assertEquals("7.000,125 VNĐ", RateAnnouncementFormatter.formatRate(new BigDecimal("7000.125")));
    }

    @Test
    void statusSemanticsCoverMultipleCategoriesMultipleFutureAndOutOfOrderRetrospective() {
        var catAFuture1 = new FeeRateAnnouncementView(
                1L, 10L, "PHI_A", "Phí A", ChargeMethod.THEO_DIEN_TICH,
                new BigDecimal("5000"), new BigDecimal("6000"),
                LocalDate.of(2027, 1, 1), "Đợt tăng 1", Instant.parse("2026-12-10T00:00:00Z"));
        var catAFuture2 = new FeeRateAnnouncementView(
                2L, 11L, "PHI_A", "Phí A", ChargeMethod.THEO_DIEN_TICH,
                new BigDecimal("6000"), new BigDecimal("7000"),
                LocalDate.of(2027, 3, 1), "Đợt tăng 2", Instant.parse("2026-12-15T00:00:00Z"));
        var catACurrent = new FeeRateAnnouncementView(
                3L, 9L, "PHI_A", "Phí A", ChargeMethod.THEO_DIEN_TICH,
                null, new BigDecimal("5000"),
                LocalDate.of(2026, 6, 1), "Ban đầu", Instant.parse("2026-05-01T00:00:00Z"));
        // Inserted later (higher feeRateId & publishedAt) with an earlier effective date
        var catARetrospective = new FeeRateAnnouncementView(
                4L, 99L, "PHI_A", "Phí A", ChargeMethod.THEO_DIEN_TICH,
                null, new BigDecimal("4500"),
                LocalDate.of(2026, 1, 1), "Bổ sung hồi tố", Instant.parse("2026-12-22T00:00:00Z"));
        // Separate category must not supersede PHI_A
        var catBOther = new FeeRateAnnouncementView(
                5L, 100L, "PHI_B", "Phí B", ChargeMethod.THEO_CAN_HO,
                null, new BigDecimal("200000"),
                LocalDate.of(2026, 12, 1), "Khác loại phí", Instant.parse("2026-11-01T00:00:00Z"));
        List<FeeRateAnnouncementView> all = List.of(catAFuture1, catAFuture2, catACurrent, catARetrospective, catBOther);

        assertEquals(RateAnnouncementFormatter.STATUS_UPCOMING,
                RateAnnouncementFormatter.effectiveStatus(catAFuture1, all, TODAY));
        assertEquals(RateAnnouncementFormatter.STATUS_UPCOMING,
                RateAnnouncementFormatter.effectiveStatus(catAFuture2, all, TODAY));
        assertEquals(RateAnnouncementFormatter.STATUS_EFFECTIVE_REACHED,
                RateAnnouncementFormatter.effectiveStatus(catACurrent, all, TODAY));
        assertEquals(RateAnnouncementFormatter.STATUS_SUPERSEDED,
                RateAnnouncementFormatter.effectiveStatus(catARetrospective, all, TODAY));
        assertEquals(RateAnnouncementFormatter.STATUS_EFFECTIVE_REACHED,
                RateAnnouncementFormatter.effectiveStatus(catBOther, all, TODAY));
    }

    @Test
    void emptyAndErrorStatesWorkAndRefreshRecovers() throws Exception {
        open(Role.RESIDENT, List.of());
        waitIdle();
        assertTrue(fx(() -> table().getItems().isEmpty()));
        assertEquals(RateAnnouncementController.EMPTY_STATE, fx(() -> label("messageLabel")));
        assertFalse(fx(() -> this.<VBox>node("detailContent").isVisible()));

        // System error never exposes internal details
        mockService.listFailure = FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR,
                RateAnnouncementController.SYSTEM_ERROR);
        fx(() -> {
            this.<Button>node("refreshButton").fire();
            return null;
        });
        waitIdle();
        assertEquals(RateAnnouncementController.SYSTEM_ERROR, fx(() -> label("messageLabel")));

        // Recover on refresh
        mockService.listFailure = null;
        mockService.rows = sampleAnnouncements();
        fx(() -> {
            this.<Button>node("refreshButton").fire();
            return null;
        });
        waitIdle();
        assertEquals(4, fx(() -> table().getItems().size()));
    }

    @Test
    void staleDetailCallbackAfterSelectionChangeIsSuppressed() throws Exception {
        mockService = new MockService(sampleAnnouncements());
        auditRows = new CopyOnWriteArrayList<>();
        failAudit = new AtomicBoolean(false);
        selectedPath = Optional.empty();
        FeeCategorySessionFixture.use(Role.RESIDENT);
        AuthorizationService auth = new RoleBasedAuthorizationService(null);
        var exporter = new RateAnnouncementExportService(auth, auditRows::add, new SessionAuditTrail(), FIXED_CLOCK);
        // Use a 2-thread executor so the newer selection completes while the older slow call is still blocked.
        view = fx(() -> {
            controller = new RateAnnouncementController(
                    mockService, exporter, auth, FIXED_CLOCK,
                    java.util.concurrent.Executors.newFixedThreadPool(2, job -> {
                        var t = new Thread(job, "test-stale-detail-worker");
                        t.setDaemon(true);
                        return t;
                    }),
                    true,
                    name -> selectedPath);
            Parent root = RateAnnouncementController.load(controller);
            new Scene(root, 1160, 700);
            root.applyCss();
            root.layout();
            return root;
        });
        waitIdle();

        mockService.blockDetailId = 102L;
        fx(() -> {
            table().getSelectionModel().select(1);
            return null;
        });
        assertTrue(mockService.detailEntered.await(5, TimeUnit.SECONDS));

        // Switch quickly to row 3 (id 104) while id 102 is still blocked
        fx(() -> {
            table().getSelectionModel().select(3);
            return null;
        });
        until(() -> label("detailFeeName").contains("Phí dịch vụ cố định"));

        // Release stale id 102; detail must stay on id 104
        mockService.releaseDetail.countDown();
        waitIdle();
        assertTrue(fx(() -> label("detailFeeName").contains("Phí dịch vụ cố định")));
        assertFalse(mockService.anyOnFxThread.get());
    }

    @Test
    void sessionInvalidationClearsUiAndSuppressesPendingCallback() throws Exception {
        mockService = new MockService(sampleAnnouncements());
        mockService.blockList = true;
        auditRows = new CopyOnWriteArrayList<>();
        failAudit = new AtomicBoolean(false);
        selectedPath = Optional.empty();
        FeeCategorySessionFixture.use(Role.ADMIN);
        AuthorizationService auth = new RoleBasedAuthorizationService(null);
        var exporter = new RateAnnouncementExportService(auth, auditRows::add, new SessionAuditTrail(), FIXED_CLOCK);
        view = fx(() -> {
            controller = new RateAnnouncementController(
                    mockService, exporter, auth, FIXED_CLOCK,
                    java.util.concurrent.Executors.newSingleThreadExecutor(job -> {
                        var t = new Thread(job, "test-session-worker");
                        t.setDaemon(true);
                        return t;
                    }),
                    true,
                    name -> selectedPath);
            Parent root = RateAnnouncementController.load(controller);
            new Scene(root, 1160, 700);
            root.applyCss();
            root.layout();
            return root;
        });
        assertTrue(mockService.listEntered.await(5, TimeUnit.SECONDS));

        // Simulate logout while list load is in flight
        FeeCategorySessionFixture.use(null);
        mockService.releaseList.countDown();
        waitIdle();
        assertEquals(RateAnnouncementController.SESSION_INVALIDATED, fx(() -> label("messageLabel")));
        assertTrue(fx(() -> table().getItems().isEmpty()));
        assertFalse(fx(() -> this.<Button>node("exportHtmlButton").isVisible()));
        assertTrue(fx(() -> this.<Button>node("refreshButton").isDisabled()));
    }

    @Test
    void moduleRegistrationAndLifecycleEnforceFxThreadAndDropLateCallbacks() throws Exception {
        open(Role.RESIDENT, sampleAnnouncements());
        waitIdle();
        assertThrows(IllegalStateException.class, controller::dispose);

        AuthorizationService auth = new RoleBasedAuthorizationService(null);
        var exporter = new RateAnnouncementExportService(auth, auditRows::add, new SessionAuditTrail(), FIXED_CLOCK);
        ModuleRegistration reg = RateAnnouncementModule.registration(mockService, exporter, auth, FIXED_CLOCK);
        assertEquals(RateAnnouncementModule.MODULE_ID, reg.id());
        assertEquals(Permission.RATE_ANNOUNCEMENT_VIEW, reg.permission());
        assertThrows(IllegalStateException.class, () -> RateAnnouncementModule.open(mockService, exporter, auth, FIXED_CLOCK));

        // Disposal during in-flight read drops late callback and is idempotent
        mockService.resetListLatch();
        mockService.blockList = true;
        DashboardModule mod = fx(() -> RateAnnouncementModule.open(mockService, exporter, auth, FIXED_CLOCK));
        assertTrue(mockService.listEntered.await(5, TimeUnit.SECONDS));
        fx(() -> {
            mod.close();
            mod.close();
            return null;
        });
        mockService.releaseList.countDown();
        TableView<?> modTable = (TableView<?>) mod.view().lookup("#announcementTable");
        assertTrue(fx(() -> modTable.getItems().isEmpty()));
        assertThrows(IllegalStateException.class, mod::close);
    }

    @Test
    void htmlEscapesUntrustedFeeNameAndReasonContent() {
        var hostile = new FeeRateAnnouncementView(
                999L, 888L, "XSS_TEST",
                "Phí <script>alert(\"x\")</script> & 'test'",
                ChargeMethod.THEO_DIEN_TICH,
                new BigDecimal("1000"), new BigDecimal("2000"),
                LocalDate.of(2027, 2, 1),
                "<b>Căn cứ</b> & \"quyết định\" 'số 1'",
                Instant.parse("2026-12-23T01:00:00Z"));
        String html = RateAnnouncementFormatter.html(hostile, TODAY);
        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("<b>Căn cứ</b>"));
        assertTrue(html.contains("&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt; &amp; &#39;test&#39;"));
        assertTrue(html.contains("&lt;b&gt;Căn cứ&lt;/b&gt; &amp; &quot;quyết định&quot; &#39;số 1&#39;"));
    }

    private static final class MockService implements FeeRateAnnouncementService {
        volatile List<FeeRateAnnouncementView> rows;
        volatile FeeRateAnnouncementResult<List<FeeRateAnnouncementView>> listFailure;
        volatile boolean blockList;
        volatile long blockDetailId = -1L;
        volatile CountDownLatch listEntered = new CountDownLatch(1);
        volatile CountDownLatch releaseList = new CountDownLatch(1);
        final CountDownLatch detailEntered = new CountDownLatch(1);
        final CountDownLatch releaseDetail = new CountDownLatch(1);
        final AtomicInteger listCalls = new AtomicInteger();
        final AtomicInteger detailCalls = new AtomicInteger();
        final AtomicBoolean anyOnFxThread = new AtomicBoolean();

        MockService(List<FeeRateAnnouncementView> rows) {
            this.rows = List.copyOf(rows);
        }

        void resetListLatch() {
            listEntered = new CountDownLatch(1);
            releaseList = new CountDownLatch(1);
        }

        void releaseAll() {
            releaseList.countDown();
            releaseDetail.countDown();
        }

        @Override
        public FeeRateAnnouncementResult<List<FeeRateAnnouncementView>> listAnnouncements() {
            listCalls.incrementAndGet();
            anyOnFxThread.compareAndSet(false, Platform.isFxApplicationThread());
            if (blockList) {
                listEntered.countDown();
                try {
                    releaseList.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (listFailure != null) {
                return listFailure;
            }
            return FeeRateAnnouncementResult.success(rows);
        }

        @Override
        public FeeRateAnnouncementResult<FeeRateAnnouncementView> getAnnouncement(long announcementId) {
            detailCalls.incrementAndGet();
            anyOnFxThread.compareAndSet(false, Platform.isFxApplicationThread());
            if (announcementId == blockDetailId) {
                detailEntered.countDown();
                try {
                    releaseDetail.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return rows.stream()
                    .filter(r -> r.announcementId() == announcementId)
                    .findFirst()
                    .map(FeeRateAnnouncementResult::success)
                    .orElseGet(() -> FeeRateAnnouncementResult.failure(Status.NOT_FOUND, "Không tìm thấy thông báo."));
        }
    }
}
