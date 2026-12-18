package com.bluemoon.controllers;

import com.bluemoon.models.ChargeStatus;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.views.FinancialReportGateway;
import com.bluemoon.views.FinancialReportGateway.DetailRow;
import com.bluemoon.views.FinancialReportGateway.Outcome;
import com.bluemoon.views.FinancialReportGateway.PeriodsResult;
import com.bluemoon.views.FinancialReportGateway.Report;
import com.bluemoon.views.FinancialReportGateway.Result;
import java.awt.image.BufferedImage;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JavaFX UI, mock gateway contract, strict YYYY-MM validation, off-FX worker, and session-lifecycle
 * tests for US-016 (WBS 2.4.2.2.2). Uses injected mock gateways only; no production wiring or US-016 DONE claim.
 */
class FinancialReportUiTest {
    private static final Instant AS_OF = Instant.parse("2026-12-18T05:00:00Z"); // 2026-12-18 12:00:00 ICT
    private FinancialReportController ui;
    private Scene scene;

    @BeforeAll
    static void startFx() throws Exception {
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
            var toClose = ui;
            ui = null;
            fx(toClose::close);
        }
        scene = null;
        FeeCategorySessionFixture.use(null);
    }

    @Test
    void gatewayDtosEnforceExact12PiiFreeFieldsAndUs008Us009Invariants() {
        var components = DetailRow.class.getRecordComponents();
        assertEquals(12, components.length, "DetailRow must have exactly 12 fields");
        var names = List.of(components).stream().map(RecordComponent::getName).toList();
        assertEquals(List.of(
                "invoiceId", "householdCode", "apartmentCode", "snapshotArea", "snapshotResidentCount",
                "billed", "paid", "signedRemaining", "debt", "surplus", "storedStatus", "lastPaidOn"), names);
        for (String pii : List.of("owner", "tenChuHo", "payer", "nguoiNop", "note", "ghiChu", "cccd", "phone", "sdt")) {
            assertFalse(names.contains(pii), "DetailRow must not include PII field " + pii);
        }

        // F16-T01 fixture rows (ordered by apartmentCode then invoiceId)
        Report f16 = fixtureF16T01Report();
        assertEquals(3L, f16.invoiceCount());
        assertEquals(1L, f16.settledInvoiceCount());
        assertFalse(f16.noBilling());

        // Zero-billed row allows CHUA_DONG and DA_DONG_DU, rejects DONG_THIEU/DONG_THUA or paid > 0
        var zeroDaDongDu = new DetailRow("INV-Z", "HO-Z", "P103", new BigDecimal("50"), 1,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                ChargeStatus.DA_DONG_DU, null);
        assertEquals(ChargeStatus.DA_DONG_DU, zeroDaDongDu.storedStatus());

        assertThrows(IllegalArgumentException.class, () -> new DetailRow("INV-Z2", "HO-Z", "P103", new BigDecimal("50"), 1,
                BigDecimal.ZERO, new BigDecimal("100"), new BigDecimal("-100"), BigDecimal.ZERO, new BigDecimal("100"),
                ChargeStatus.DONG_THUA, LocalDate.of(2026, 12, 1)));
        assertThrows(IllegalArgumentException.class, () -> new DetailRow("INV-Z3", "HO-Z", "P103", new BigDecimal("50"), 1,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                ChargeStatus.DONG_THIEU, null));

        // Reject netted debt (1500 - 200 = 1300 instead of 1500)
        assertThrows(IllegalArgumentException.class, () -> new Report(
                "2026-12", AS_OF, 3L, 1L,
                new BigDecimal("3000"), new BigDecimal("1700"), new BigDecimal("1300"), new BigDecimal("200"),
                new BigDecimal("56.67"), f16.details()));

        // Reject unsorted details (P102 before P101)
        assertThrows(IllegalArgumentException.class, () -> new Report(
                "2026-12", AS_OF, 3L, 1L,
                new BigDecimal("3000"), new BigDecimal("1700"), new BigDecimal("1500"), new BigDecimal("200"),
                new BigDecimal("56.67"), List.of(f16.details().get(1), f16.details().get(0), f16.details().get(2))));

        // Reject non-SUCCESS carrying Report, and non-SUCCESS carrying periods
        assertThrows(IllegalArgumentException.class, () -> new Result(Outcome.NOT_FOUND, f16));
        assertThrows(IllegalArgumentException.class, () -> new Result(Outcome.SUCCESS, null));
        assertThrows(IllegalArgumentException.class, () -> new PeriodsResult(Outcome.SYSTEM_ERROR, List.of("2026-12")));
    }

    @Test
    void f16T01AndF16T02RenderSummary12ColumnsOrderOverpaymentAndFollowUpPaymentOffFx() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var calls = new AtomicInteger();
        var nextReport = new AtomicReference<>(fixtureF16T01Report());

        open(new FinancialReportGateway() {
            @Override
            public Result summarizePeriod(String kyThu) {
                assertFalse(Platform.isFxApplicationThread(), "Gateway call must be off FX thread");
                calls.incrementAndGet();
                return new Result(Outcome.SUCCESS, nextReport.get());
            }

            @Override
            public PeriodsResult listAvailablePeriods() {
                assertFalse(Platform.isFxApplicationThread(), "Period list call must be off FX thread");
                return new PeriodsResult(Outcome.SUCCESS, List.of("2026-11", "2026-12"));
            }
        });

        waitPeriodsLoaded(2);
        // Must NEVER auto-select latest period (2026-12) or load automatically on open
        fx(() -> {
            assertEquals("", this.<TextField>node("PeriodInput").getText());
            assertNull(this.<ComboBox<String>>node("PeriodPicker").getValue());
        });
        assertEquals(0, calls.get());

        // Select from real period list and load F16-T01
        fx(() -> {
            this.<ComboBox<String>>node("PeriodPicker").getSelectionModel().select("2026-12");
            assertEquals("2026-12", this.<TextField>node("PeriodInput").getText());
            this.<Button>node("Load").fire();
        });
        waitIdle();
        assertEquals(1, calls.get());

        fx(() -> {
            assertEquals("Tổng phải thu: 3,000 VNĐ", this.<Label>node("TotalBilled").getText());
            assertEquals("Tổng đã thu: 1,700 VNĐ", this.<Label>node("TotalPaid").getText());
            assertEquals("Tổng công nợ: 1,500 VNĐ", this.<Label>node("TotalDebt").getText());
            assertEquals("Tổng nộp thừa: 200 VNĐ", this.<Label>node("TotalSurplus").getText());
            assertEquals("Tỷ lệ thu: 56.67%", this.<Label>node("CollectionRate").getText());
            assertEquals("Số hóa đơn: 3", this.<Label>node("InvoiceCount").getText());
            assertEquals("Số hóa đơn đã tất toán: 1", this.<Label>node("SettledCount").getText());

            TableView<DetailRow> table = node("DetailTable");
            assertEquals(12, table.getColumns().size(), "UI detail table must render exactly 12 columns");
            for (TableColumn<DetailRow, ?> col : table.getColumns()) {
                assertFalse(col.isSortable(), "Column sorting must stay disabled to preserve approved order");
            }
            assertEquals(List.of("INV-A1", "INV-B1", "INV-C1"),
                    table.getItems().stream().map(DetailRow::invoiceId).toList());
            assertEquals(List.of("P101", "P102", "P103"),
                    table.getItems().stream().map(DetailRow::apartmentCode).toList());

            // Assert zero export PDF/CSV buttons exist anywhere in the view
            assertNoExportOrWriteControls(ui.view());
        });

        captureScreenshotIfRequested("01-f16-t01-loaded.png");

        // F16-T02: Single overpaid invoice paid in 2027-01 for 2026-12 period -> rate 120.00% (>100%)
        var rowA = new DetailRow("INV-A1", "HO-01", "P101", new BigDecimal("80.5"), 3,
                new BigDecimal("1000"), new BigDecimal("1200"), new BigDecimal("-200"),
                BigDecimal.ZERO, new BigDecimal("200"), ChargeStatus.DONG_THUA, LocalDate.of(2027, 1, 5));
        nextReport.set(new Report("2026-12", AS_OF, 1L, 1L,
                new BigDecimal("1000"), new BigDecimal("1200"), BigDecimal.ZERO, new BigDecimal("200"),
                new BigDecimal("120.00"), List.of(rowA)));

        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-12");
            this.<Button>node("Load").fire();
        });
        waitIdle();

        fx(() -> {
            assertEquals("Tỷ lệ thu: 120.00%", this.<Label>node("CollectionRate").getText());
            assertEquals("Tổng công nợ: 0 VNĐ", this.<Label>node("TotalDebt").getText());
            assertEquals("Tổng nộp thừa: 200 VNĐ", this.<Label>node("TotalSurplus").getText());
        });
    }

    @Test
    void f16T05AndT06AndT07AndT11ValidateStrictPeriodNoBillingZeroAndDistinguishEmptyVsErrors() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var calls = new AtomicInteger();
        var nextResult = new AtomicReference<Result>(new Result(Outcome.SUCCESS, fixtureF16T01Report()));

        open(kyThu -> {
            calls.incrementAndGet();
            return nextResult.get();
        });

        // First load F16-T01 so stale display exists if subsequent validation/error fails to clear
        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-12");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        assertEquals(1, calls.get());

        // F16-T05: Strict YYYY-MM rejects empty, spaces, 2-digit year, bad month, yyyy-M, full date without gateway call
        for (String bad : List.of("", "   ", " 2026-12", "2026-12 ", "2026-13", "2026-00", "26-12", "0999-12", "2026-1", "2026/12", "2026-12-01")) {
            fx(() -> {
                this.<TextField>node("PeriodInput").setText(bad);
                this.<Button>node("Load").fire();
                assertFalse(ui.busyProperty().get());
                assertEquals("Tổng phải thu: —", this.<Label>node("TotalBilled").getText());
                assertTrue(this.<TableView<DetailRow>>node("DetailTable").getItems().isEmpty());
                assertTrue(this.<Label>node("Message").getText().contains("YYYY-MM"));
            });
        }
        assertEquals(1, calls.get(), "Malformed periods must never reach gateway");

        captureScreenshotIfRequested("04-validation-error.png");

        // F16-T11: Valid issued empty period -> SUCCESS 0/empty
        nextResult.set(new Result(Outcome.SUCCESS, new Report(
                "2026-11", AS_OF, 0L, 0L,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("0.00"), List.of())));
        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-11");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        fx(() -> {
            assertEquals("Tổng phải thu: 0 VNĐ", this.<Label>node("TotalBilled").getText());
            assertEquals("Tổng đã thu: 0 VNĐ", this.<Label>node("TotalPaid").getText());
            assertEquals("Tổng công nợ: 0 VNĐ", this.<Label>node("TotalDebt").getText());
            assertEquals("Tổng nộp thừa: 0 VNĐ", this.<Label>node("TotalSurplus").getText());
            assertEquals("Tỷ lệ thu: 0.00% (không phát sinh phải thu)", this.<Label>node("CollectionRate").getText());
            assertEquals("Số hóa đơn: 0", this.<Label>node("InvoiceCount").getText());
            assertEquals("Số hóa đơn đã tất toán: 0", this.<Label>node("SettledCount").getText());
            assertTrue(this.<TableView<DetailRow>>node("DetailTable").getItems().isEmpty());
            assertTrue(this.<Label>node("Message").getText().contains("chưa phát sinh hóa đơn"));
        });
        captureScreenshotIfRequested("02-empty-valid-period.png");

        // F16-T07: Non-empty period with only B=0, P=0 invoices -> "0.00% (không phát sinh phải thu)"
        var zeroRow = new DetailRow("INV-Z1", "HO-01", "P101", new BigDecimal("60"), 2,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                ChargeStatus.CHUA_DONG, null);
        nextResult.set(new Result(Outcome.SUCCESS, new Report(
                "2026-10", AS_OF, 1L, 0L,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("0.00"), List.of(zeroRow))));
        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-10");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        fx(() -> {
            assertEquals("Tỷ lệ thu: 0.00% (không phát sinh phải thu)", this.<Label>node("CollectionRate").getText());
            assertEquals("Số hóa đơn: 1", this.<Label>node("InvoiceCount").getText());
        });

        // F16-T06 / NOT_FOUND / BUSY / DENIED / SYSTEM_ERROR must clear old totals & show NO fake zeros
        for (Outcome outcome : List.of(Outcome.NOT_FOUND, Outcome.INCOMPLETE_DATA, Outcome.BUSY, Outcome.DENIED, Outcome.SYSTEM_ERROR)) {
            // Re-seed valid display before testing each error outcome
            nextResult.set(new Result(Outcome.SUCCESS, fixtureF16T01Report()));
            fx(() -> {
                this.<TextField>node("PeriodInput").setText("2026-12");
                this.<Button>node("Load").fire();
            });
            waitIdle();

            nextResult.set(new Result(outcome, null));
            fx(() -> {
                this.<TextField>node("PeriodInput").setText("2025-01");
                this.<Button>node("Load").fire();
            });
            waitIdle();

            fx(() -> {
                assertEquals("Kỳ thu: —", this.<Label>node("Header").getText());
                assertEquals("Tổng phải thu: —", this.<Label>node("TotalBilled").getText());
                assertEquals("Tổng đã thu: —", this.<Label>node("TotalPaid").getText());
                assertEquals("Tổng công nợ: —", this.<Label>node("TotalDebt").getText());
                assertEquals("Tổng nộp thừa: —", this.<Label>node("TotalSurplus").getText());
                assertEquals("Tỷ lệ thu: —", this.<Label>node("CollectionRate").getText());
                assertEquals("Số hóa đơn: —", this.<Label>node("InvoiceCount").getText());
                assertEquals("Số hóa đơn đã tất toán: —", this.<Label>node("SettledCount").getText());
                assertTrue(this.<TableView<DetailRow>>node("DetailTable").getItems().isEmpty());
            });
            if (outcome == Outcome.INCOMPLETE_DATA) {
                captureScreenshotIfRequested("03-incomplete-data-error.png");
            }
        }
    }

    @Test
    void f16T08Formats20DigitBigDecimalWithoutOverflowOrRounding() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var huge1 = new BigDecimal("9999999999999999999"); // 19 digits
        var huge2 = new BigDecimal("1");
        var sum20 = new BigDecimal("10000000000000000000"); // 20 digits
        var r1 = new DetailRow("INV-1", "HO-1", "P101", new BigDecimal("70"), 2,
                huge1, huge1, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                ChargeStatus.DA_DONG_DU, LocalDate.of(2026, 12, 10));
        var r2 = new DetailRow("INV-2", "HO-2", "P102", new BigDecimal("70"), 2,
                huge2, BigDecimal.ZERO, huge2, huge2, BigDecimal.ZERO,
                ChargeStatus.CHUA_DONG, null);
        var report = new Report("2026-12", AS_OF, 2L, 1L,
                sum20, huge1, huge2, BigDecimal.ZERO, new BigDecimal("100.00"), List.of(r1, r2));

        open(kyThu -> new Result(Outcome.SUCCESS, report));
        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-12");
            this.<Button>node("Load").fire();
        });
        waitIdle();

        fx(() -> {
            assertEquals("Tổng phải thu: 10,000,000,000,000,000,000 VNĐ", this.<Label>node("TotalBilled").getText());
            assertEquals("Tổng đã thu: 9,999,999,999,999,999,999 VNĐ", this.<Label>node("TotalPaid").getText());
            assertEquals("Tổng công nợ: 1 VNĐ", this.<Label>node("TotalDebt").getText());
        });
    }

    @Test
    void f16T09AndT10AndT12EnforceRbacSafeErrorsLoadingDoubleSubmitAndSessionDisposeDiscard() throws Exception {
        var calls = new AtomicInteger();

        // Off-FX constructor rejected; null gateway rejected
        FeeCategorySessionFixture.use(Role.ADMIN);
        assertThrows(IllegalStateException.class, () -> new FinancialReportController(p -> new Result(Outcome.DENIED, null)));
        fx(() -> assertThrows(NullPointerException.class, () -> new FinancialReportController(null)));

        // No session & RESIDENT denied before calling gateway
        for (Role deniedRole : new Role[]{null, Role.RESIDENT}) {
            FeeCategorySessionFixture.use(deniedRole);
            fx(() -> {
                ui = new FinancialReportController(p -> {
                    calls.incrementAndGet();
                    return new Result(Outcome.SUCCESS, fixtureF16T01Report());
                });
                scene = new Scene(ui.view(), 1150, 720);
                assertTrue(ui.isClosed());
                assertTrue(ui.view().isDisabled());
                this.<TextField>node("PeriodInput").setText("2026-12");
                this.<Button>node("Load").fire();
                assertEquals("Tổng phải thu: —", this.<Label>node("TotalBilled").getText());
            });
            fx(ui::close);
            ui = null;
        }
        assertEquals(0, calls.get());

        // Safe error message on unchecked SQL/secret exception
        FeeCategorySessionFixture.use(Role.ADMIN);
        open(kyThu -> {
            throw new RuntimeException("SQL SELECT password_hash FROM users root_pw=TopSecret123!");
        });
        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-12");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        fx(() -> {
            String msg = this.<Label>node("Message").getText();
            assertFalse(msg.contains("TopSecret"));
            assertFalse(msg.contains("password_hash"));
            assertFalse(msg.contains("SELECT"));
            assertTrue(msg.contains("lỗi hệ thống"));
        });
        fx(ui::close);
        ui = null;

        // Loading state blocks double-submit, and rapid period change discards stale response
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var slowCalls = new AtomicInteger();
        open(kyThu -> {
            slowCalls.incrementAndGet();
            entered.countDown();
            try {
                assertTrue(release.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException ex) {
                return new Result(Outcome.SYSTEM_ERROR, null);
            }
            return new Result(Outcome.SUCCESS, fixtureF16T01Report());
        });

        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-12");
            this.<Button>node("Load").fire();
            assertTrue(ui.busyProperty().get());
            assertTrue(this.<ProgressIndicator>node("Progress").isVisible());
            assertTrue(this.<Button>node("Load").isDisabled());
            assertTrue(this.<Button>node("Reset").isDisabled());
            // Second fire while busy must be ignored
            this.<Button>node("Load").fire();
        });
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertEquals(1, slowCalls.get());

        // Rapidly change period input while worker is still blocked -> clears & invalidates in-flight task
        fx(() -> this.<TextField>node("PeriodInput").setText("2026-11"));
        release.countDown();
        waitIdle();
        fx(() -> {
            assertEquals("Tổng phải thu: —", this.<Label>node("TotalBilled").getText());
            assertTrue(this.<TableView<DetailRow>>node("DetailTable").getItems().isEmpty());
        });
        fx(ui::close);
        ui = null;

        // Logout / same-user relogin / role change while worker is in-flight clears & discards response
        for (String trigger : List.of("LOGOUT", "SAME_USER_RELOGIN", "ROLE_CHANGE")) {
            FeeCategorySessionFixture.use(Role.ADMIN);
            var inFlightEntered = new CountDownLatch(1);
            var inFlightRelease = new CountDownLatch(1);
            open(kyThu -> {
                inFlightEntered.countDown();
                try {
                    assertTrue(inFlightRelease.await(10, TimeUnit.SECONDS));
                } catch (InterruptedException ex) {
                    return new Result(Outcome.SYSTEM_ERROR, null);
                }
                return new Result(Outcome.SUCCESS, fixtureF16T01Report());
            });
            fx(() -> {
                this.<TextField>node("PeriodInput").setText("2026-12");
                this.<Button>node("Load").fire();
            });
            assertTrue(inFlightEntered.await(5, TimeUnit.SECONDS));

            switch (trigger) {
                case "LOGOUT" -> FeeCategorySessionFixture.use(null);
                case "SAME_USER_RELOGIN" -> FeeCategorySessionFixture.use(Role.ADMIN);
                case "ROLE_CHANGE" -> FeeCategorySessionFixture.use(Role.ACCOUNTANT);
            }
            inFlightRelease.countDown();
            waitIdle();
            fx(() -> {
                assertTrue(ui.isClosed(), "View must close on " + trigger);
                assertTrue(ui.view().isDisabled());
                assertEquals("Tổng phải thu: —", this.<Label>node("TotalBilled").getText());
                assertTrue(this.<TableView<DetailRow>>node("DetailTable").getItems().isEmpty());
            });
            fx(ui::close);
            ui = null;
        }

        // Safe dispose() from background thread while worker in-flight discards late result
        FeeCategorySessionFixture.use(Role.ADMIN);
        var bgEntered = new CountDownLatch(1);
        var bgRelease = new CountDownLatch(1);
        open(kyThu -> {
            bgEntered.countDown();
            try {
                assertTrue(bgRelease.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException ex) {
                return new Result(Outcome.SYSTEM_ERROR, null);
            }
            return new Result(Outcome.SUCCESS, fixtureF16T01Report());
        });
        fx(() -> {
            this.<TextField>node("PeriodInput").setText("2026-12");
            this.<Button>node("Load").fire();
        });
        assertTrue(bgEntered.await(5, TimeUnit.SECONDS));
        ui.dispose(); // off-FX thread dispose
        bgRelease.countDown();
        waitIdle();
        fx(() -> {
            assertTrue(ui.isClosed());
            assertTrue(ui.view().isDisabled());
            assertEquals("Tổng phải thu: —", this.<Label>node("TotalBilled").getText());
            assertTrue(this.<TableView<DetailRow>>node("DetailTable").getItems().isEmpty());
        });
    }

    private static Report fixtureF16T01Report() {
        var rowA = new DetailRow("INV-A1", "HO-01", "P101", new BigDecimal("80.5"), 3,
                new BigDecimal("1000"), new BigDecimal("1200"), new BigDecimal("-200"),
                BigDecimal.ZERO, new BigDecimal("200"), ChargeStatus.DONG_THUA, LocalDate.of(2026, 12, 15));
        var rowB = new DetailRow("INV-B1", "HO-02", "P102", new BigDecimal("65.0"), 2,
                new BigDecimal("2000"), new BigDecimal("500"), new BigDecimal("1500"),
                new BigDecimal("1500"), BigDecimal.ZERO, ChargeStatus.DONG_THIEU, LocalDate.of(2026, 12, 10));
        var rowC = new DetailRow("INV-C1", "HO-03", "P103", new BigDecimal("55.0"), 1,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, ChargeStatus.CHUA_DONG, null);
        return new Report("2026-12", AS_OF, 3L, 1L,
                new BigDecimal("3000"), new BigDecimal("1700"), new BigDecimal("1500"), new BigDecimal("200"),
                new BigDecimal("56.67"), List.of(rowA, rowB, rowC));
    }

    private static void assertNoExportOrWriteControls(Parent root) {
        var queue = new ArrayList<Node>();
        queue.add(root);
        while (!queue.isEmpty()) {
            Node n = queue.remove(0);
            if (n instanceof Labeled labeled && labeled.getText() != null) {
                String lower = labeled.getText().toLowerCase();
                for (String forbidden : Set.of("export", "xuất", "pdf", "csv", "hoàn tiền", "refund", "hủy", "xóa hóa đơn")) {
                    assertFalse(lower.contains(forbidden), "Unexpected export/write control text: " + labeled.getText());
                }
            }
            if (n instanceof Parent p) {
                queue.addAll(p.getChildrenUnmodifiable());
            }
        }
    }

    private void open(FinancialReportGateway gateway) throws Exception {
        fx(() -> {
            ui = new FinancialReportController(gateway);
            scene = new Scene(ui.view(), 1240, 740);
            var css = FinancialReportController.class.getResource("/com/bluemoon/views/bluemoon-theme.css");
            if (css != null) {
                scene.getStylesheets().add(css.toExternalForm());
            }
        });
    }

    private void waitPeriodsLoaded(int expectedCount) throws Exception {
        waitUntil(() -> {
            var count = new AtomicInteger();
            fx(() -> count.set(this.<ComboBox<String>>node("PeriodPicker").getItems().size()));
            return count.get() == expectedCount;
        });
    }

    private void waitIdle() throws Exception {
        waitUntil(() -> {
            var idle = new AtomicBoolean();
            fx(() -> idle.set(!ui.busyProperty().get()));
            return idle.get();
        });
    }

    private static void waitUntil(Check condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (condition.ok()) {
                return;
            }
            Thread.sleep(20);
        }
        fail("Condition did not settle within timeout");
    }

    private void captureScreenshotIfRequested(String fileName) throws Exception {
        String dir = System.getProperty("us016.capture.dir");
        if (dir == null || dir.isBlank()) {
            return;
        }
        Path outDir = Path.of(dir);
        Files.createDirectories(outDir);
        Path target = outDir.resolve(fileName);
        fx(() -> {
            ui.view().applyCss();
            ui.view().layout();
            WritableImage img = scene.snapshot(null);
            int w = (int) img.getWidth();
            int h = (int) img.getHeight();
            BufferedImage buf = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            PixelReader reader = img.getPixelReader();
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    buf.setRGB(x, y, reader.getArgb(x, y));
                }
            }
            try {
                ImageIO.write(buf, "png", target.toFile());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private <T extends Node> T node(String suffix) {
        Node found = scene.lookup("#financialReport" + suffix);
        assertNotNull(found, "Missing node #financialReport" + suffix);
        return (T) found;
    }

    private static void fx(Runnable action) throws Exception {
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
        done.get(10, TimeUnit.SECONDS);
    }

    @FunctionalInterface
    private interface Check {
        boolean ok() throws Exception;
    }
}
