package com.bluemoon.controllers;

import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import com.bluemoon.services.SessionContext;
import com.bluemoon.views.ContributionReportGateway;
import com.bluemoon.views.ContributionReportGateway.DetailRow;
import com.bluemoon.views.ContributionReportGateway.Filter;
import com.bluemoon.views.ContributionReportGateway.HouseholdGroup;
import com.bluemoon.views.ContributionReportGateway.Outcome;
import com.bluemoon.views.ContributionReportGateway.Report;
import com.bluemoon.views.ContributionReportGateway.Result;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.Button;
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
 * US-020 read-only contribution report UI controller (WBS 2.4.4.2.2).
 *
 * <p>Requires an injected {@link ContributionReportGateway} (never a fake production default), runs
 * all gateway calls off the JavaFX application thread, enforces strict ISO date validation, clears
 * stale data on filter change/error/logout/close, and binds lifetime to the active
 * {@link SessionContext} session id. Contains no export, write, cancel, or refund workflows and is
 * not registered in {@code ProductionModules}.
 */
public final class ContributionReportController implements AutoCloseable {
    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final String CAMPAIGN_CODE_PATTERN = "[A-Za-z0-9_-]{1,20}";
    private static final DateTimeFormatter STRICT_ISO_DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter AS_OF_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);

    private final ContributionReportGateway gateway;
    private final Clock clock;
    private final Account boundAccount;
    private final long boundSessionId;

    private final VBox root = new VBox(12);
    private final TextField campaignCode = new TextField();
    private final TextField fromDate = new TextField();
    private final TextField toDate = new TextField();
    private final TextField householdCode = new TextField();
    private final Button loadButton = new Button("Xem báo cáo");
    private final Button resetButton = new Button("Đặt lại");
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Label message = new Label("Nhập mã đợt để xem báo cáo đóng góp.");
    private final Label header = new Label("Đợt đóng góp: —");
    private final Label totalAmount = new Label("Tổng tiền: —");
    private final Label transactionCount = new Label("Số giao dịch: —");
    private final Label householdCount = new Label("Số hộ đóng góp: —");
    private final TableView<HouseholdGroup> householdTable = new TableView<>();
    private final TableView<DetailRow> detailTable = new TableView<>();

    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(false);
    private AutoCloseable sessionSubscription;
    private Task<Result> activeTask;
    private long generation;
    private boolean suppressingFilterEvents;
    private volatile boolean closed;

    public ContributionReportController(ContributionReportGateway gateway) {
        this(gateway, Clock.system(ZONE));
    }

    public ContributionReportController(ContributionReportGateway gateway, Clock clock) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("FX thread required");
        }
        this.gateway = Objects.requireNonNull(gateway, "gateway");
        this.clock = Objects.requireNonNull(clock, "clock").withZone(ZONE);

        Account live = SessionContext.getCurrentUser().orElse(null);
        long liveSessionId = live == null ? -1L : SessionContext.sessionIdFor(live);
        this.boundAccount = live;
        this.boundSessionId = liveSessionId;

        configureControls();

        if (!isAuthorizedAccount(live) || liveSessionId <= 0L) {
            closed = true;
            clearReportDisplay();
            root.setDisable(true);
            message.setText("Bạn không có quyền xem báo cáo đóng góp hoặc chưa đăng nhập.");
        } else {
            this.sessionSubscription = SessionContext.addListener(this::onSessionChanged);
        }
    }

    private void configureControls() {
        campaignCode.setId("reportCampaignCode");
        fromDate.setId("reportFromDate");
        toDate.setId("reportToDate");
        householdCode.setId("reportHouseholdCode");
        loadButton.setId("reportLoad");
        resetButton.setId("reportReset");
        progress.setId("reportProgress");
        message.setId("reportMessage");
        header.setId("reportHeader");
        totalAmount.setId("reportTotalAmount");
        transactionCount.setId("reportTransactionCount");
        householdCount.setId("reportHouseholdCount");
        householdTable.setId("reportHouseholdTable");
        detailTable.setId("reportDetailTable");

        campaignCode.setPromptText("Mã đợt (bắt buộc, phân biệt hoa thường)");
        fromDate.setPromptText("Từ ngày (yyyy-MM-dd)");
        toDate.setPromptText("Đến ngày (yyyy-MM-dd)");
        householdCode.setPromptText("Mã hộ (tùy chọn)");

        progress.setMaxSize(24, 24);
        progress.visibleProperty().bind(busy);
        progress.managedProperty().bind(busy);
        loadButton.disableProperty().bind(busy);
        resetButton.disableProperty().bind(busy);

        message.setWrapText(true);
        header.setWrapText(true);

        addColumn(householdTable, "Mã hộ", HouseholdGroup::householdCode);
        addColumn(householdTable, "Số giao dịch", g -> Long.toString(g.transactionCount()));
        addColumn(householdTable, "Tổng tiền (VNĐ)", g -> formatVnd(g.totalAmountVnd()));
        householdTable.setPlaceholder(new Label("Chưa có dữ liệu nhóm hộ."));
        householdTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        householdTable.setPrefHeight(160);

        addColumn(detailTable, "Mã giao dịch (UUID)", d -> d.requestId().toString());
        addColumn(detailTable, "Mã đợt", DetailRow::campaignCode);
        addColumn(detailTable, "Mã hộ", DetailRow::householdCode);
        addColumn(detailTable, "Ngày nộp", d -> d.paidOn().toString());
        addColumn(detailTable, "Số tiền (VNĐ)", d -> formatVnd(d.amount()));
        detailTable.setPlaceholder(new Label("Chưa có giao dịch chi tiết."));
        detailTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        detailTable.setPrefHeight(220);

        var filterPane = new FlowPane(8, 8, campaignCode, fromDate, toDate, householdCode, loadButton, resetButton);
        var statusRow = new HBox(8, message, progress);
        var totalsRow = new HBox(20, totalAmount, transactionCount, householdCount);

        root.setStyle("-fx-padding: 20;");
        root.getChildren().addAll(
                new Label("Báo cáo đóng góp theo đợt"),
                filterPane,
                statusRow,
                header,
                totalsRow,
                new Label("Tổng hợp theo hộ"),
                householdTable,
                new Label("Danh sách giao dịch chi tiết"),
                detailTable);
        VBox.setVgrow(detailTable, Priority.ALWAYS);

        campaignCode.textProperty().addListener((o, a, b) -> onFilterChanged());
        fromDate.textProperty().addListener((o, a, b) -> onFilterChanged());
        toDate.textProperty().addListener((o, a, b) -> onFilterChanged());
        householdCode.textProperty().addListener((o, a, b) -> onFilterChanged());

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

    private void onFilterChanged() {
        if (closed || suppressingFilterEvents) {
            return;
        }
        invalidateInFlight();
        clearReportDisplay();
        message.setText("Bộ lọc đã thay đổi. Chọn Xem báo cáo để tải dữ liệu.");
    }

    private void reset() {
        if (closed || busy.get()) {
            return;
        }
        if (!isLiveSessionStillValid()) {
            handleSessionInvalidated();
            return;
        }
        invalidateInFlight();
        suppressingFilterEvents = true;
        try {
            campaignCode.clear();
            fromDate.clear();
            toDate.clear();
            householdCode.clear();
        } finally {
            suppressingFilterEvents = false;
        }
        clearReportDisplay();
        message.setText("Nhập mã đợt để xem báo cáo đóng góp.");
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

        final Filter filter;
        try {
            filter = parseAndValidateFilter();
        } catch (IllegalArgumentException invalid) {
            message.setText(invalid.getMessage());
            return;
        }

        final long token = ++generation;
        busy.set(true);
        message.setText("Đang tải báo cáo đóng góp...");

        Task<Result> task = new Task<>() {
            @Override
            protected Result call() {
                return gateway.summarizeCampaign(filter);
            }
        };
        activeTask = task;

        task.setOnSucceeded(e -> {
            if (activeTask == task) {
                activeTask = null;
            }
            if (closed || token != generation) {
                if (activeTask == null) {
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
            if (activeTask == task) {
                activeTask = null;
            }
            if (closed || token != generation) {
                if (activeTask == null) {
                    busy.set(false);
                }
                return;
            }
            busy.set(false);
            if (!isLiveSessionStillValid()) {
                handleSessionInvalidated();
                return;
            }
            showFailure("Không thể tải báo cáo đóng góp do lỗi hệ thống. Vui lòng thử lại.");
        });

        task.setOnCancelled(e -> {
            if (activeTask == task) {
                activeTask = null;
                busy.set(false);
            }
        });

        Thread worker = new Thread(task, "contribution-report-ui");
        worker.setDaemon(true);
        worker.start();
    }

    private Filter parseAndValidateFilter() {
        String code = campaignCode.getText();
        if (code == null || !code.matches(CAMPAIGN_CODE_PATTERN)) {
            throw new IllegalArgumentException(
                    "Mã đợt bắt buộc, dài 1–20 ký tự [A-Za-z0-9_-], không có khoảng trắng.");
        }

        String rawFrom = fromDate.getText();
        String rawTo = toDate.getText();
        boolean hasFrom = rawFrom != null && !rawFrom.isEmpty();
        boolean hasTo = rawTo != null && !rawTo.isEmpty();
        if (hasFrom != hasTo) {
            throw new IllegalArgumentException(
                    "Khoảng ngày phải nhập đầy đủ cả Từ ngày và Đến ngày (yyyy-MM-dd), hoặc để trống cả hai.");
        }

        LocalDate parsedFrom = null;
        LocalDate parsedTo = null;
        if (hasFrom) {
            parsedFrom = parseStrictIsoDate(rawFrom, "Từ ngày");
            parsedTo = parseStrictIsoDate(rawTo, "Đến ngày");
            LocalDate today = LocalDate.now(clock);
            if (parsedFrom.isAfter(parsedTo)) {
                throw new IllegalArgumentException("Từ ngày không được lớn hơn Đến ngày.");
            }
            if (parsedTo.isAfter(today)) {
                throw new IllegalArgumentException("Đến ngày không được sau ngày hiện tại.");
            }
        }

        String rawHousehold = householdCode.getText();
        String parsedHousehold = null;
        if (rawHousehold != null && !rawHousehold.isEmpty()) {
            if (rawHousehold.isBlank() || rawHousehold.length() > 20 || !rawHousehold.equals(rawHousehold.strip())) {
                throw new IllegalArgumentException("Mã hộ tối đa 20 ký tự và không có khoảng trắng đầu/cuối.");
            }
            parsedHousehold = rawHousehold;
        }

        return new Filter(code, parsedFrom, parsedTo, parsedHousehold);
    }

    private static LocalDate parseStrictIsoDate(String raw, String fieldLabel) {
        if (!raw.equals(raw.strip())) {
            throw new IllegalArgumentException(fieldLabel + " không được chứa khoảng trắng thừa (định dạng yyyy-MM-dd).");
        }
        try {
            LocalDate parsed = LocalDate.parse(raw, STRICT_ISO_DATE);
            if (parsed.getYear() < 1000 || parsed.getYear() > 9999) {
                throw new IllegalArgumentException(fieldLabel + " phải nằm trong phạm vi năm 1000–9999.");
            }
            return parsed;
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(fieldLabel + " không hợp lệ. Vui lòng nhập đúng định dạng yyyy-MM-dd.");
        }
    }

    private void applyResult(Result result) {
        if (result == null) {
            showFailure("Không thể tải báo cáo đóng góp do lỗi hệ thống. Vui lòng thử lại.");
            return;
        }
        switch (result.outcome()) {
            case SUCCESS -> renderReport(result.report());
            case VALIDATION_ERROR -> showFailure(
                    "Bộ lọc không hợp lệ. Kiểm tra mã đợt, khoảng ngày trong phạm vi đợt và mã hộ.");
            case NOT_FOUND -> showFailure("Không tìm thấy đợt đóng góp hoặc mã hộ tương ứng.");
            case INCOMPLETE_DATA -> showFailure(
                    "Dữ liệu đóng góp chưa đủ căn cứ đối soát hoặc không hợp lệ; không thể lập báo cáo.");
            case DENIED -> showFailure(
                    "Bạn không có quyền xem báo cáo đóng góp hoặc phiên đăng nhập đã thay đổi.");
            case SYSTEM_ERROR -> showFailure(
                    "Không thể tải báo cáo đóng góp do lỗi hệ thống. Vui lòng thử lại.");
        }
    }

    private void renderReport(Report report) {
        var campaign = report.campaign();
        String householdText = report.householdFilter() == null ? "Tất cả" : report.householdFilter();
        header.setText("Đợt: " + campaign.code() + " — " + campaign.name()
                + " (" + campaign.startsOn() + " .. " + campaign.endsOn() + ")"
                + " | Áp dụng: " + report.effectiveFrom() + " .. " + report.effectiveTo()
                + " | Hộ: " + householdText
                + " | Snapshot: " + formatAsOf(report.asOf()));
        totalAmount.setText("Tổng tiền: " + formatVnd(report.totalAmountVnd()) + " VNĐ");
        transactionCount.setText("Số giao dịch: " + report.transactionCount());
        householdCount.setText("Số hộ đóng góp: " + report.contributingHouseholdCount());
        householdTable.getItems().setAll(report.households());
        detailTable.getItems().setAll(report.details());
        if (report.transactionCount() == 0L) {
            message.setText("Không có giao dịch đóng góp nào khớp bộ lọc.");
        } else {
            message.setText("Đã tải báo cáo đóng góp.");
        }
    }

    private void showFailure(String text) {
        clearReportDisplay();
        message.setText(text);
    }

    private void clearReportDisplay() {
        header.setText("Đợt đóng góp: —");
        totalAmount.setText("Tổng tiền: —");
        transactionCount.setText("Số giao dịch: —");
        householdCount.setText("Số hộ đóng góp: —");
        householdTable.getItems().clear();
        detailTable.getItems().clear();
    }

    private void invalidateInFlight() {
        ++generation;
        Task<Result> current = activeTask;
        activeTask = null;
        if (current != null) {
            current.cancel(true);
        }
        busy.set(false);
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
        invalidateInFlight();
        suppressingFilterEvents = true;
        try {
            campaignCode.clear();
            fromDate.clear();
            toDate.clear();
            householdCode.clear();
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

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        unsubscribe();
        Runnable fxTeardown = () -> {
            invalidateInFlight();
            suppressingFilterEvents = true;
            try {
                campaignCode.clear();
                fromDate.clear();
                toDate.clear();
                householdCode.clear();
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
        col.setCellValueFactory(cell -> new SimpleStringProperty(extractor.apply(cell.getValue())));
        table.getColumns().add(col);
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
