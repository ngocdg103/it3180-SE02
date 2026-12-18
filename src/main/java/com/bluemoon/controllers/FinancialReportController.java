package com.bluemoon.controllers;

import com.bluemoon.models.Account;
import com.bluemoon.models.ChargeStatus;
import com.bluemoon.models.Role;
import com.bluemoon.services.SessionContext;
import com.bluemoon.views.FinancialReportGateway;
import com.bluemoon.views.FinancialReportGateway.DetailRow;
import com.bluemoon.views.FinancialReportGateway.Outcome;
import com.bluemoon.views.FinancialReportGateway.PeriodsResult;
import com.bluemoon.views.FinancialReportGateway.Report;
import com.bluemoon.views.FinancialReportGateway.Result;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * US-016 read-only single-period financial report UI controller (WBS 2.4.2.2.2).
 *
 * <p>Requires an injected {@link FinancialReportGateway} (never a fake production default), runs
 * all gateway calls off the JavaFX application thread, enforces strict {@code YYYY-MM} without
 * auto-selecting a latest period, clears stale summary/detail data on input change/error/logout/
 * close, and contains no export, write, cancel, or refund workflows. Not registered in
 * {@code ProductionModules}.
 */
public final class FinancialReportController implements AutoCloseable {
    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final DateTimeFormatter AS_OF_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);

    private final FinancialReportGateway gateway;
    private final Account boundAccount;
    private final long boundSessionId;

    private final VBox root = new VBox(12);
    private final TextField periodInput = new TextField();
    private final ComboBox<String> periodPicker = new ComboBox<>();
    private final Button loadButton = new Button("Xem báo cáo");
    private final Button resetButton = new Button("Đặt lại");
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Label message = new Label("Nhập kỳ thu (YYYY-MM) hoặc chọn từ danh sách kỳ đã phát hành.");
    private final Label header = new Label("Kỳ thu: —");
    private final Label totalBilled = new Label("Tổng phải thu: —");
    private final Label totalPaid = new Label("Tổng đã thu: —");
    private final Label totalDebt = new Label("Tổng công nợ: —");
    private final Label totalSurplus = new Label("Tổng nộp thừa: —");
    private final Label collectionRate = new Label("Tỷ lệ thu: —");
    private final Label invoiceCount = new Label("Số hóa đơn: —");
    private final Label settledCount = new Label("Số hóa đơn đã tất toán: —");
    private final TableView<DetailRow> detailTable = new TableView<>();

    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(false);
    private AutoCloseable sessionSubscription;
    private Task<Result> activeReportTask;
    private Task<PeriodsResult> activePeriodsTask;
    private long reportGeneration;
    private long periodsGeneration;
    private boolean suppressingFilterEvents;
    private volatile boolean closed;

    public FinancialReportController(FinancialReportGateway gateway) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("FX thread required");
        }
        this.gateway = Objects.requireNonNull(gateway, "gateway");

        Account live = SessionContext.getCurrentUser().orElse(null);
        long liveSessionId = live == null ? -1L : SessionContext.sessionIdFor(live);
        this.boundAccount = live;
        this.boundSessionId = liveSessionId;

        configureControls();

        if (!isAuthorizedAccount(live) || liveSessionId <= 0L) {
            closed = true;
            clearReportDisplay();
            root.setDisable(true);
            message.setText("Bạn không có quyền xem báo cáo thu phí/công nợ hoặc chưa đăng nhập.");
        } else {
            this.sessionSubscription = SessionContext.addListener(this::onSessionChanged);
            loadAvailablePeriodsAsync();
        }
    }

    private void configureControls() {
        periodInput.setId("financialReportPeriodInput");
        periodPicker.setId("financialReportPeriodPicker");
        loadButton.setId("financialReportLoad");
        resetButton.setId("financialReportReset");
        progress.setId("financialReportProgress");
        message.setId("financialReportMessage");
        header.setId("financialReportHeader");
        totalBilled.setId("financialReportTotalBilled");
        totalPaid.setId("financialReportTotalPaid");
        totalDebt.setId("financialReportTotalDebt");
        totalSurplus.setId("financialReportTotalSurplus");
        collectionRate.setId("financialReportCollectionRate");
        invoiceCount.setId("financialReportInvoiceCount");
        settledCount.setId("financialReportSettledCount");
        detailTable.setId("financialReportDetailTable");

        periodInput.setPromptText("Kỳ thu (YYYY-MM, bắt buộc)");
        periodInput.setPrefWidth(220);
        periodPicker.setPromptText("Chọn kỳ đã phát hành...");
        periodPicker.setEditable(false);
        periodPicker.setPrefWidth(210);

        progress.setMaxSize(24, 24);
        progress.visibleProperty().bind(busy);
        progress.managedProperty().bind(busy);
        loadButton.disableProperty().bind(busy);
        resetButton.disableProperty().bind(busy);

        message.setWrapText(true);
        header.setWrapText(true);

        // Exactly 12 PII-free detail columns per US-016 baseline, non-sortable to preserve (apartmentCode, invoiceId) order.
        addColumn(detailTable, "Mã hóa đơn", DetailRow::invoiceId);
        addColumn(detailTable, "Mã hộ", DetailRow::householdCode);
        addColumn(detailTable, "Căn hộ", DetailRow::apartmentCode);
        addColumn(detailTable, "Diện tích (m²)", d -> d.snapshotArea().stripTrailingZeros().toPlainString());
        addColumn(detailTable, "Số nhân khẩu", d -> Integer.toString(d.snapshotResidentCount()));
        addColumn(detailTable, "Phải thu (VNĐ)", d -> formatVnd(d.billed()));
        addColumn(detailTable, "Đã thu (VNĐ)", d -> formatVnd(d.paid()));
        addColumn(detailTable, "Còn thiếu (+/-)", d -> formatSignedVnd(d.signedRemaining()));
        addColumn(detailTable, "Công nợ (VNĐ)", d -> formatVnd(d.debt()));
        addColumn(detailTable, "Nộp thừa (VNĐ)", d -> formatVnd(d.surplus()));
        addColumn(detailTable, "Trạng thái", d -> formatStatus(d.storedStatus()));
        addColumn(detailTable, "Lần nộp cuối", d -> d.lastPaidOn() == null ? "—" : d.lastPaidOn().toString());
        detailTable.setPlaceholder(new Label("Chưa có dữ liệu hóa đơn cho kỳ đã chọn."));
        detailTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        detailTable.setPrefHeight(280);

        var title = new Label("Báo cáo thu phí / công nợ một kỳ");
        title.getStyleClass().add("bm-h2");
        var subtitle = new Label("Chỉ đọc theo snapshot hóa đơn đã phát hành và phiếu thu đã xác nhận — không cấn trừ công nợ giữa các hộ.");
        subtitle.getStyleClass().add("bm-small");

        var filterPane = new FlowPane(8, 8, periodInput, periodPicker, loadButton, resetButton);
        filterPane.setAlignment(Pos.CENTER_LEFT);
        var statusRow = new HBox(8, progress, message);
        statusRow.setAlignment(Pos.CENTER_LEFT);
        var kpiRow1 = new FlowPane(16, 8, totalBilled, totalPaid, totalDebt, totalSurplus);
        var kpiRow2 = new FlowPane(16, 8, collectionRate, invoiceCount, settledCount);
        var summaryCard = new VBox(8, header, kpiRow1, kpiRow2);
        summaryCard.getStyleClass().add("bm-card");

        root.getStyleClass().addAll("bm-ui", "bm-app");
        root.setStyle("-fx-padding: 20;");
        root.getChildren().addAll(
                title,
                subtitle,
                filterPane,
                statusRow,
                summaryCard,
                new Label("Chi tiết hóa đơn theo kỳ (thứ tự căn hộ → mã hóa đơn)"),
                detailTable);
        VBox.setVgrow(detailTable, Priority.ALWAYS);

        periodInput.textProperty().addListener((o, a, b) -> onPeriodInputChanged());
        periodPicker.valueProperty().addListener((o, a, selected) -> onPeriodPicked(selected));

        loadButton.setOnAction(e -> load());
        resetButton.setOnAction(e -> reset());
    }

    public Parent view() {
        return root;
    }

    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    public boolean isClosed() {
        return closed;
    }

    private void loadAvailablePeriodsAsync() {
        final long token = ++periodsGeneration;
        Task<PeriodsResult> task = new Task<>() {
            @Override
            protected PeriodsResult call() {
                return gateway.listAvailablePeriods();
            }
        };
        activePeriodsTask = task;

        task.setOnSucceeded(e -> {
            if (activePeriodsTask == task) {
                activePeriodsTask = null;
            }
            if (closed || token != periodsGeneration || !isLiveSessionStillValid()) {
                return;
            }
            PeriodsResult res = task.getValue();
            if (res == null || res.outcome() != Outcome.SUCCESS) {
                return;
            }
            suppressingFilterEvents = true;
            try {
                // Populate real periods without auto-selecting any default/latest period.
                periodPicker.getItems().setAll(res.periods());
                periodPicker.setValue(null);
            } finally {
                suppressingFilterEvents = false;
            }
        });

        task.setOnFailed(e -> {
            if (activePeriodsTask == task) {
                activePeriodsTask = null;
            }
        });

        Thread worker = new Thread(task, "financial-report-periods-ui");
        worker.setDaemon(true);
        worker.start();
    }

    private void onPeriodPicked(String selected) {
        if (closed || suppressingFilterEvents || selected == null) {
            return;
        }
        suppressingFilterEvents = true;
        try {
            periodInput.setText(selected);
        } finally {
            suppressingFilterEvents = false;
        }
        onPeriodInputChanged();
    }

    private void onPeriodInputChanged() {
        if (closed || suppressingFilterEvents) {
            return;
        }
        invalidateInFlightReport();
        clearReportDisplay();
        message.setText("Kỳ thu đã thay đổi. Chọn Xem báo cáo để tải dữ liệu.");
    }

    private void reset() {
        if (closed || busy.get()) {
            return;
        }
        if (!isLiveSessionStillValid()) {
            handleSessionInvalidated();
            return;
        }
        invalidateInFlightReport();
        suppressingFilterEvents = true;
        try {
            periodInput.clear();
            periodPicker.setValue(null);
        } finally {
            suppressingFilterEvents = false;
        }
        clearReportDisplay();
        message.setText("Nhập kỳ thu (YYYY-MM) hoặc chọn từ danh sách kỳ đã phát hành.");
    }

    private void load() {
        if (closed || busy.get()) {
            return;
        }
        if (!isLiveSessionStillValid()) {
            handleSessionInvalidated();
            return;
        }
        clearReportDisplay();

        String rawPeriod = periodInput.getText();
        if (!FinancialReportGateway.isValidPeriod(rawPeriod)) {
            message.setText("Kỳ thu bắt buộc theo đúng định dạng YYYY-MM (năm 1000–9999, tháng 01–12, không khoảng trắng thừa).");
            return;
        }

        final long token = ++reportGeneration;
        busy.set(true);
        message.setText("Đang tải báo cáo thu phí/công nợ kỳ " + rawPeriod + "...");

        Task<Result> task = new Task<>() {
            @Override
            protected Result call() {
                return gateway.summarizePeriod(rawPeriod);
            }
        };
        activeReportTask = task;

        task.setOnSucceeded(e -> {
            if (activeReportTask == task) {
                activeReportTask = null;
            }
            if (closed || token != reportGeneration) {
                if (activeReportTask == null) {
                    busy.set(false);
                }
                return;
            }
            busy.set(false);
            if (!isLiveSessionStillValid()) {
                handleSessionInvalidated();
                return;
            }
            applyResult(task.getValue());
        });

        task.setOnFailed(e -> {
            if (activeReportTask == task) {
                activeReportTask = null;
            }
            if (closed || token != reportGeneration) {
                if (activeReportTask == null) {
                    busy.set(false);
                }
                return;
            }
            busy.set(false);
            if (!isLiveSessionStillValid()) {
                handleSessionInvalidated();
                return;
            }
            showFailure("Không thể tải báo cáo thu phí/công nợ do lỗi hệ thống. Vui lòng thử lại.");
        });

        task.setOnCancelled(e -> {
            if (activeReportTask == task) {
                activeReportTask = null;
                busy.set(false);
            }
        });

        Thread worker = new Thread(task, "financial-report-ui");
        worker.setDaemon(true);
        worker.start();
    }

    private void applyResult(Result result) {
        if (result == null) {
            showFailure("Không thể tải báo cáo thu phí/công nợ do lỗi hệ thống. Vui lòng thử lại.");
            return;
        }
        switch (result.outcome()) {
            case SUCCESS -> renderReport(result.report());
            case VALIDATION_ERROR -> showFailure(
                    "Kỳ thu không hợp lệ. Vui lòng nhập đúng định dạng YYYY-MM (năm 1000–9999, tháng 01–12).");
            case NOT_FOUND -> showFailure(
                    "Không tìm thấy kỳ thu đã phát hành tương ứng.");
            case INCOMPLETE_DATA -> showFailure(
                    "Dữ liệu hóa đơn/phiếu thu chưa đủ căn cứ đối soát hoặc không nhất quán; không thể lập báo cáo.");
            case DENIED -> showFailure(
                    "Bạn không có quyền xem báo cáo thu phí/công nợ hoặc phiên đăng nhập đã thay đổi.");
            case BUSY -> showFailure(
                    "Hệ thống đang bận truy xuất dữ liệu. Vui lòng thử lại sau.");
            case SYSTEM_ERROR -> showFailure(
                    "Không thể tải báo cáo thu phí/công nợ do lỗi hệ thống. Vui lòng thử lại.");
        }
    }

    private void renderReport(Report report) {
        header.setText("Kỳ thu: " + report.kyThu() + " | Snapshot: " + formatAsOf(report.asOf()));
        totalBilled.setText("Tổng phải thu: " + formatVnd(report.billed()) + " VNĐ");
        totalPaid.setText("Tổng đã thu: " + formatVnd(report.paid()) + " VNĐ");
        totalDebt.setText("Tổng công nợ: " + formatVnd(report.debt()) + " VNĐ");
        totalSurplus.setText("Tổng nộp thừa: " + formatVnd(report.surplus()) + " VNĐ");
        if (report.noBilling()) {
            collectionRate.setText("Tỷ lệ thu: 0.00% (không phát sinh phải thu)");
        } else {
            collectionRate.setText("Tỷ lệ thu: " + report.collectionRate().toPlainString() + "%");
        }
        invoiceCount.setText("Số hóa đơn: " + report.invoiceCount());
        settledCount.setText("Số hóa đơn đã tất toán: " + report.settledInvoiceCount());
        detailTable.getItems().setAll(report.details());

        if (report.invoiceCount() == 0L) {
            message.setText("Kỳ thu hợp lệ nhưng chưa phát sinh hóa đơn nào.");
        } else if (report.noBilling()) {
            message.setText("Đã tải báo cáo kỳ " + report.kyThu() + " (không phát sinh phải thu).");
        } else {
            message.setText("Đã tải báo cáo kỳ " + report.kyThu() + ".");
        }
    }

    private void showFailure(String text) {
        clearReportDisplay();
        message.setText(text);
    }

    private void clearReportDisplay() {
        header.setText("Kỳ thu: —");
        totalBilled.setText("Tổng phải thu: —");
        totalPaid.setText("Tổng đã thu: —");
        totalDebt.setText("Tổng công nợ: —");
        totalSurplus.setText("Tổng nộp thừa: —");
        collectionRate.setText("Tỷ lệ thu: —");
        invoiceCount.setText("Số hóa đơn: —");
        settledCount.setText("Số hóa đơn đã tất toán: —");
        detailTable.getItems().clear();
    }

    private void invalidateInFlightReport() {
        ++reportGeneration;
        Task<Result> current = activeReportTask;
        activeReportTask = null;
        if (current != null) {
            current.cancel(true);
        }
        busy.set(false);
    }

    private void invalidateInFlightPeriods() {
        ++periodsGeneration;
        Task<PeriodsResult> current = activePeriodsTask;
        activePeriodsTask = null;
        if (current != null) {
            current.cancel(true);
        }
    }

    private void onSessionChanged(Optional<Account> updated) {
        if (closed) {
            return;
        }
        if (isSessionStillValid(updated)) {
            return;
        }
        if (Platform.isFxApplicationThread()) {
            handleSessionInvalidated();
        } else {
            Platform.runLater(this::handleSessionInvalidated);
        }
    }

    private void handleSessionInvalidated() {
        if (closed) {
            return;
        }
        teardown("Phiên đăng nhập đã thay đổi hoặc đăng xuất. Dữ liệu báo cáo đã được xóa.");
    }

    private boolean isLiveSessionStillValid() {
        return isSessionStillValid(SessionContext.getCurrentUser());
    }

    private boolean isSessionStillValid(Optional<Account> updated) {
        if (boundAccount == null || boundSessionId <= 0L || updated.isEmpty()) {
            return false;
        }
        Account live = updated.get();
        long liveSessionId = SessionContext.sessionIdFor(live);
        return liveSessionId == boundSessionId
                && live.userId() == boundAccount.userId()
                && live.username().equals(boundAccount.username())
                && live.role() == boundAccount.role()
                && isAuthorizedAccount(live);
    }

    private static boolean isAuthorizedAccount(Account account) {
        return account != null && (account.role() == Role.ADMIN || account.role() == Role.ACCOUNTANT);
    }

    private void teardown(String finalMessage) {
        closed = true;
        unsubscribe();
        invalidateInFlightReport();
        invalidateInFlightPeriods();
        suppressingFilterEvents = true;
        try {
            periodInput.clear();
            periodPicker.setValue(null);
            periodPicker.getItems().clear();
        } finally {
            suppressingFilterEvents = false;
        }
        clearReportDisplay();
        message.setText(finalMessage);
        root.setDisable(true);
    }

    private void unsubscribe() {
        AutoCloseable sub = sessionSubscription;
        sessionSubscription = null;
        if (sub != null) {
            try {
                sub.close();
            } catch (Exception ignored) {
                // Best-effort unsubscribe on close.
            }
        }
    }

    public void dispose() {
        close();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        unsubscribe();
        Runnable fxTeardown = () -> {
            invalidateInFlightReport();
            invalidateInFlightPeriods();
            suppressingFilterEvents = true;
            try {
                periodInput.clear();
                periodPicker.setValue(null);
                periodPicker.getItems().clear();
            } finally {
                suppressingFilterEvents = false;
            }
            clearReportDisplay();
            message.setText("Màn hình báo cáo đã đóng.");
            root.setDisable(true);
        };
        if (Platform.isFxApplicationThread()) {
            fxTeardown.run();
        } else {
            Platform.runLater(fxTeardown);
        }
    }

    private static <T> void addColumn(TableView<T> table, String title, Function<T, String> extractor) {
        var col = new TableColumn<T, String>(title);
        col.setSortable(false);
        col.setCellValueFactory(cell -> new SimpleStringProperty(extractor.apply(cell.getValue())));
        table.getColumns().add(col);
    }

    static String formatStatus(ChargeStatus status) {
        return switch (status) {
            case CHUA_DONG -> "Chưa đóng";
            case DONG_THIEU -> "Đóng thiếu";
            case DA_DONG_DU -> "Đã đóng đủ";
            case DONG_THUA -> "Đóng thừa";
        };
    }

    static String formatSignedVnd(BigDecimal amount) {
        if (amount.signum() < 0) {
            return "-" + formatVnd(amount.negate());
        }
        return formatVnd(amount);
    }

    static String formatVnd(BigDecimal amount) {
        String digits = amount.toPlainString();
        int len = digits.length();
        if (len <= 3) {
            return digits;
        }
        var out = new StringBuilder(len + (len - 1) / 3);
        int firstGroup = len % 3;
        if (firstGroup == 0) {
            firstGroup = 3;
        }
        out.append(digits, 0, firstGroup);
        for (int i = firstGroup; i < len; i += 3) {
            out.append(',').append(digits, i, i + 3);
        }
        return out.toString();
    }

    private static String formatAsOf(Instant instant) {
        return AS_OF_FORMAT.format(instant) + " ICT";
    }
}
