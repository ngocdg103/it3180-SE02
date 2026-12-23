package com.bluemoon.controllers;

import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import com.bluemoon.models.UtilityConfirmFullRequest;
import com.bluemoon.models.UtilityField;
import com.bluemoon.models.UtilityFilter;
import com.bluemoon.models.UtilityFullConfirmation;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityPage;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityRecordRequest;
import com.bluemoon.models.UtilityResult;
import com.bluemoon.models.UtilityResult.ConflictReason;
import com.bluemoon.models.UtilityResult.Status;
import com.bluemoon.models.UtilityStatus;
import com.bluemoon.services.SessionContext;
import com.bluemoon.services.UtilityService;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * US-023 JavaFX UI controller for utility obligation recording and separate full-payment
 * confirmation.
 *
 * <p>Implements the frozen PR #115 / PR #124 Rev 5 contract:
 * <ul>
 *   <li>ACCOUNTANT read/write; ADMIN read-only; RESIDENT/unauthenticated zero service calls.</li>
 *   <li>Off-FX execution via {@link Task} with safe {@code activeReadTask} busy accounting.</li>
 *   <li>Original-session binding via {@link SessionContext#sessionIdFor(Account)} and immediate
 *       invalidation/stale-callback suppression on logout, role switch, or same-user relogin.</li>
 *   <li>Strict Rev 5 mutation outcome state machine (PR #124 Rev 5 Rows 7–8): allocates one
 *       {@link UUID} before the first invocation; treats contractually definitive first-attempt
 *       non-commit rejections (including {@code SYSTEM_ERROR}/{@code AUDIT_ERROR} with completed
 *       rollback) as clearing pending; enters {@code UNKNOWN_PENDING} on {@code UNKNOWN},
 *       {@code null}, malformed/unrelated {@code SUCCESS}, or unexpected non-
 *       {@code AccessDeniedException}; never allows Discard or new-mutation/household-change
 *       bypasses; retains unresolved pending identity across any definitive retry rejection; and
 *       reconciles strictly on authoritative matching {@code SUCCESS}.</li>
 * </ul>
 */
public final class UtilityController implements AutoCloseable {
    static final int DEFAULT_PAGE_SIZE = 50;
    private static final DateTimeFormatter BANGKOK_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Bangkok"));

    enum ProviderFilter {
        ALL("Tất cả nhà cung cấp", null),
        PWR_DEMO("Điện (PWR_DEMO)", UtilityProvider.PWR_DEMO),
        WATER_DEMO("Nước (WATER_DEMO)", UtilityProvider.WATER_DEMO),
        NET_DEMO("Internet (NET_DEMO)", UtilityProvider.NET_DEMO);

        private final String label;
        private final UtilityProvider value;

        ProviderFilter(String label, UtilityProvider value) {
            this.label = label;
            this.value = value;
        }

        UtilityProvider provider() {
            return value;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    enum StatusFilter {
        ALL("Tất cả trạng thái", null),
        UNPAID("Chưa xác nhận thu (UNPAID)", UtilityStatus.UNPAID),
        PAID("Đã xác nhận thu đủ (PAID)", UtilityStatus.PAID);

        private final String label;
        private final UtilityStatus value;

        StatusFilter(String label, UtilityStatus value) {
            this.label = label;
            this.value = value;
        }

        UtilityStatus status() {
            return value;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    interface DialogPrompter {
        Optional<UtilityRecordRequest> promptRegister();
        Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row);
    }

    private static final DialogPrompter DEFAULT_PROMPTER = new DialogPrompter() {
        @Override
        public Optional<UtilityRecordRequest> promptRegister() {
            return UtilityDialogs.promptRegister();
        }

        @Override
        public Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
            return UtilityDialogs.promptConfirmFull(row);
        }
    };

    private record PendingUtilityMutation(
            String actionName,
            Object request,
            UUID requestId,
            Function<UtilityService, UtilityResult<UtilityObligationView>> executor) {
    }

    private final Supplier<UtilityService> serviceFactory;
    private final DialogPrompter prompter;
    private final int pageSize;
    private final Account boundAccount;
    private final long boundSessionId;
    private final boolean canMutate;

    private final VBox root = new VBox(10);
    private final Label titleLabel = new Label("Thu hộ tiện ích (US-023)");
    private final Label roleBadgeLabel = new Label();
    private final Label messageLabel = new Label("Nhấn Làm mới để tải danh sách nghĩa vụ thu hộ.");
    private final Label placeholderLabel = new Label("Chưa tải dữ liệu nghĩa vụ thu hộ.");
    private final Label pageInfoLabel = new Label("Trang 1 / 0 bản ghi");

    private final ComboBox<ProviderFilter> providerFilterBox = new ComboBox<>();
    private final TextField periodFilterField = new TextField();
    private final TextField householdFilterField = new TextField();
    private final ComboBox<StatusFilter> statusFilterBox = new ComboBox<>();
    private final Button refreshButton = new Button("Làm mới");
    private final Button clearFilterButton = new Button("Xóa bộ lọc");
    private final Button prevPageButton = new Button("Trang trước");
    private final Button nextPageButton = new Button("Trang sau");

    private final Button registerButton = new Button("Ghi nhận nghĩa vụ");
    private final Button confirmFullButton = new Button("Xác nhận thu đủ");
    private final Button retryPendingButton = new Button("Thử lại cùng mã yêu cầu");
    private final ProgressIndicator progress = new ProgressIndicator();

    private final TableView<UtilityObligationView> table = new TableView<>();
    private final Label detailObligationLabel = new Label("Chọn một nghĩa vụ để xem chi tiết.");
    private final Label detailConfirmationLabel = new Label("Chưa có xác nhận thu (nghĩa vụ chưa thu).");
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(false);

    private AutoCloseable sessionSubscription;
    private UtilityService currentService;
    private Task<?> activeReadTask;
    private boolean mutationInFlight;
    private PendingUtilityMutation pendingMutation;
    private int currentPage;
    private long totalCount;
    private boolean hasNextPage;
    private long viewGeneration;
    private volatile boolean closed;

    public UtilityController(Supplier<UtilityService> serviceFactory) {
        this(serviceFactory, DEFAULT_PROMPTER, DEFAULT_PAGE_SIZE);
    }

    UtilityController(Supplier<UtilityService> serviceFactory, DialogPrompter prompter) {
        this(serviceFactory, prompter, DEFAULT_PAGE_SIZE);
    }

    UtilityController(Supplier<UtilityService> serviceFactory, DialogPrompter prompter, int pageSize) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("FX thread required");
        }
        this.serviceFactory = Objects.requireNonNull(serviceFactory, "serviceFactory");
        this.prompter = Objects.requireNonNull(prompter, "prompter");
        this.pageSize = Math.max(1, Math.min(100, pageSize));

        Account live = SessionContext.getCurrentUser().orElse(null);
        long liveSessionId = live == null ? -1L : SessionContext.sessionIdFor(live);
        this.boundAccount = live;
        this.boundSessionId = liveSessionId;
        this.canMutate = isAccountant(live);

        configureControls();

        if (!isAuthorizedViewer(live) || liveSessionId <= 0L) {
            closed = true;
            roleBadgeLabel.setText("Không có quyền");
            setControlsDisabled(true);
            messageLabel.setText("Bạn không có quyền truy cập chức năng thu hộ tiện ích.");
        } else {
            this.currentService = Objects.requireNonNull(this.serviceFactory.get(), "service");
            roleBadgeLabel.setText(canMutate
                    ? "Quyền: ACCOUNTANT (Đọc & Ghi)"
                    : "Quyền: ADMIN (Chỉ xem)");
            this.sessionSubscription = SessionContext.addListener(this::onSessionChanged);
            updateActionStates();
        }
    }

    public Parent view() {
        return root;
    }

    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    private void configureControls() {
        root.setPadding(new Insets(16));
        titleLabel.setId("utilityTitle");
        roleBadgeLabel.setId("utilityRoleBadge");
        messageLabel.setId("utilityMessage");
        messageLabel.setWrapText(true);
        pageInfoLabel.setId("utilityPageInfo");

        providerFilterBox.setId("utilityProviderFilter");
        providerFilterBox.getItems().setAll(ProviderFilter.values());
        providerFilterBox.setValue(ProviderFilter.ALL);

        periodFilterField.setId("utilityPeriodFilter");
        periodFilterField.setPromptText("YYYY-MM");
        periodFilterField.setPrefWidth(100);

        householdFilterField.setId("utilityHouseholdFilter");
        householdFilterField.setPromptText("Mã hộ (<=20)");
        householdFilterField.setPrefWidth(130);

        statusFilterBox.setId("utilityStatusFilter");
        statusFilterBox.getItems().setAll(StatusFilter.values());
        statusFilterBox.setValue(StatusFilter.ALL);

        refreshButton.setId("utilityRefreshButton");
        clearFilterButton.setId("utilityClearFilterButton");
        prevPageButton.setId("utilityPrevPageButton");
        nextPageButton.setId("utilityNextPageButton");
        registerButton.setId("utilityRegisterButton");
        confirmFullButton.setId("utilityConfirmFullButton");
        retryPendingButton.setId("utilityRetryPendingButton");
        progress.setId("utilityProgress");
        progress.setPrefSize(20, 20);
        progress.setVisible(false);

        refreshButton.setOnAction(e -> requestLoadPage(0));
        clearFilterButton.setOnAction(e -> clearFiltersAndReload());
        prevPageButton.setOnAction(e -> {
            if (currentPage > 0) {
                requestLoadPage(currentPage - 1);
            }
        });
        nextPageButton.setOnAction(e -> {
            if (hasNextPage) {
                requestLoadPage(currentPage + 1);
            }
        });
        registerButton.setOnAction(e -> handleRegister());
        confirmFullButton.setOnAction(e -> handleConfirmFull());
        retryPendingButton.setOnAction(e -> retryPendingMutation());

        if (!canMutate) {
            for (Button btn : List.of(registerButton, confirmFullButton, retryPendingButton)) {
                btn.setVisible(false);
                btn.setManaged(false);
            }
        } else {
            retryPendingButton.setVisible(false);
            retryPendingButton.setManaged(false);
        }

        configureTable();

        detailObligationLabel.setId("utilityDetailObligation");
        detailObligationLabel.setWrapText(true);
        detailConfirmationLabel.setId("utilityDetailConfirmation");
        detailConfirmationLabel.setWrapText(true);

        HBox headerRow = new HBox(12, titleLabel, roleBadgeLabel);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        HBox filterRow = new HBox(8, providerFilterBox, periodFilterField, householdFilterField,
                statusFilterBox, refreshButton, clearFilterButton, progress);
        filterRow.setAlignment(Pos.CENTER_LEFT);
        HBox actionRow = new HBox(8, registerButton, confirmFullButton, retryPendingButton);
        actionRow.setAlignment(Pos.CENTER_LEFT);
        HBox pageRow = new HBox(8, prevPageButton, nextPageButton, pageInfoLabel);
        pageRow.setAlignment(Pos.CENTER_LEFT);

        VBox detailBox = new VBox(6);
        detailBox.setPadding(new Insets(10));
        detailBox.setStyle("-fx-border-color: #cbd5e1; -fx-border-radius: 4;");
        GridPane detailGrid = new GridPane();
        detailGrid.setHgap(12);
        detailGrid.setVgap(6);
        Label oblHeader = new Label("Nghĩa vụ thu hộ:");
        oblHeader.setStyle("-fx-font-weight: bold;");
        Label confHeader = new Label("Xác nhận thu đủ (tách biệt):");
        confHeader.setStyle("-fx-font-weight: bold;");
        detailGrid.addRow(0, oblHeader, detailObligationLabel);
        detailGrid.addRow(1, confHeader, detailConfirmationLabel);
        detailBox.getChildren().addAll(detailGrid);

        VBox.setVgrow(table, Priority.ALWAYS);
        root.getChildren().addAll(headerRow, filterRow, actionRow, messageLabel, table, pageRow,
                new Separator(), detailBox);
    }

    private void configureTable() {
        table.setId("utilityTable");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(placeholderLabel);
        table.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            updateDetailPanel(n);
            updateActionStates();
        });

        TableColumn<UtilityObligationView, Number> idCol = new TableColumn<>("ID");
        idCol.setCellValueFactory(c -> new SimpleLongProperty(c.getValue().obligationId()));
        TableColumn<UtilityObligationView, String> providerCol = new TableColumn<>("Nhà cung cấp");
        providerCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().provider().name()));
        TableColumn<UtilityObligationView, String> invoiceCol = new TableColumn<>("Mã hóa đơn ngoài");
        invoiceCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().externalInvoiceNumber()));
        TableColumn<UtilityObligationView, String> hoCol = new TableColumn<>("Mã hộ");
        hoCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().maHo()));
        TableColumn<UtilityObligationView, String> aptCol = new TableColumn<>("Căn hộ ghi nhận");
        aptCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().entryApartmentCode()));
        TableColumn<UtilityObligationView, String> periodCol = new TableColumn<>("Kỳ thu");
        periodCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().period()));
        TableColumn<UtilityObligationView, String> amountCol = new TableColumn<>("Số tiền (VND)");
        amountCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString()));
        TableColumn<UtilityObligationView, String> statusCol = new TableColumn<>("Trạng thái");
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().status() == UtilityStatus.PAID
                        ? "Đã xác nhận thu đủ"
                        : "Chưa xác nhận thu"));
        TableColumn<UtilityObligationView, Number> versionCol = new TableColumn<>("Phiên bản");
        versionCol.setCellValueFactory(c -> new SimpleLongProperty(c.getValue().version()));

        table.getColumns().setAll(List.of(
                idCol, providerCol, invoiceCol, hoCol, aptCol, periodCol, amountCol, statusCol, versionCol));
    }

    private void updateDetailPanel(UtilityObligationView row) {
        if (row == null) {
            detailObligationLabel.setText("Chọn một nghĩa vụ để xem chi tiết.");
            detailConfirmationLabel.setText("Chưa có xác nhận thu (nghĩa vụ chưa thu).");
            return;
        }
        detailObligationLabel.setText(String.format(
                "#%d | %s | HĐ: %s | Hộ: %s | Căn hộ ghi nhận: %s | Kỳ: %s | %s VND | v%d | Tạo lúc: %s (user #%d)",
                row.obligationId(), row.provider().name(), row.externalInvoiceNumber(), row.maHo(),
                row.entryApartmentCode(), row.period(),
                row.amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                row.version(), formatBangkok(row.createdAt()), row.createdBy()));
        Optional<UtilityFullConfirmation> confOpt = row.fullConfirmation();
        if (confOpt.isEmpty() || row.status() == UtilityStatus.UNPAID) {
            detailConfirmationLabel.setText("Chưa có xác nhận thu (nghĩa vụ chưa thu).");
        } else {
            UtilityFullConfirmation conf = confOpt.get();
            detailConfirmationLabel.setText(String.format(
                    "Mã XN #%d | Số tiền: %s VND | Lúc: %s (user #%d) — "
                            + "Thời điểm xác nhận trên ứng dụng, không phải chứng từ thanh toán ngân hàng.",
                    conf.confirmationId(),
                    conf.confirmedAmount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                    formatBangkok(conf.confirmedAt()),
                    conf.confirmedBy()));
        }
    }

    private void clearFiltersAndReload() {
        if (closed || mutationInFlight || pendingMutation != null) {
            return;
        }
        providerFilterBox.setValue(ProviderFilter.ALL);
        periodFilterField.clear();
        householdFilterField.clear();
        statusFilterBox.setValue(StatusFilter.ALL);
        requestLoadPage(0);
    }

    private void requestLoadPage(int targetPage) {
        if (closed || mutationInFlight || pendingMutation != null) {
            return;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return;
        }
        clearFieldHighlights();

        String rawPeriod = periodFilterField.getText();
        String period = (rawPeriod == null || rawPeriod.trim().isEmpty()) ? null : rawPeriod.trim();
        if (period != null && !UtilityDialogs.isValidPeriod(period)) {
            highlightField(UtilityField.PERIOD);
            messageLabel.setText(formatFailure(Status.VALIDATION_ERROR, ConflictReason.NONE, UtilityField.PERIOD));
            return;
        }

        String rawMaHo = householdFilterField.getText();
        String maHo = (rawMaHo == null || rawMaHo.trim().isEmpty()) ? null : rawMaHo.trim();
        if (maHo != null && maHo.length() > UtilityDialogs.MAX_HOUSEHOLD_LENGTH) {
            highlightField(UtilityField.HOUSEHOLD);
            messageLabel.setText(formatFailure(Status.VALIDATION_ERROR, ConflictReason.NONE, UtilityField.HOUSEHOLD));
            return;
        }

        UtilityProvider provider = providerFilterBox.getValue() == null
                ? null : providerFilterBox.getValue().provider();
        UtilityStatus status = statusFilterBox.getValue() == null
                ? null : statusFilterBox.getValue().status();
        UtilityFilter filter = new UtilityFilter(provider, period, maHo, status, Math.max(0, targetPage), pageSize);

        cancelActiveReadTask();
        long capturedGen = ++viewGeneration;
        UtilityService serviceForCall = currentService;
        if (serviceForCall == null) {
            return;
        }

        setBusy(true);
        placeholderLabel.setText("Đang tải danh sách nghĩa vụ thu hộ...");
        messageLabel.setText("Đang tải trang " + (filter.page() + 1) + "...");

        Task<UtilityResult<UtilityPage<UtilityObligationView>>> task = new Task<>() {
            @Override
            protected UtilityResult<UtilityPage<UtilityObligationView>> call() {
                return serviceForCall.listByProviderPeriodHousehold(filter);
            }
        };
        activeReadTask = task;

        task.setOnSucceeded(e -> {
            if (activeReadTask == task) {
                activeReadTask = null;
                setBusy(false);
            }
            if (closed || capturedGen != viewGeneration || !isLiveAuthorizedSession()) {
                if (!isLiveAuthorizedSession() && !closed) {
                    invalidateOnUnauthorizedSession();
                }
                return;
            }
            handleListResult(task.getValue());
        });

        task.setOnFailed(e -> {
            if (activeReadTask == task) {
                activeReadTask = null;
                setBusy(false);
            }
            if (closed || capturedGen != viewGeneration || !isLiveAuthorizedSession()) {
                if (!isLiveAuthorizedSession() && !closed) {
                    invalidateOnUnauthorizedSession();
                }
                return;
            }
            Throwable ex = task.getException();
            if (ex != null && ex.getClass().getSimpleName().equals("AccessDeniedException")) {
                invalidateOnUnauthorizedSession();
                return;
            }
            clearTableOnError("Không thể tải dữ liệu nguồn.");
            messageLabel.setText(formatFailure(Status.SYSTEM_ERROR, ConflictReason.NONE, UtilityField.NONE));
            updateActionStates();
        });

        task.setOnCancelled(e -> {
            if (activeReadTask == task) {
                activeReadTask = null;
                setBusy(false);
            }
            updateActionStates();
        });

        startWorker(task, "us023-ui-list");
    }

    private void handleListResult(UtilityResult<UtilityPage<UtilityObligationView>> result) {
        if (result == null || result.status() != Status.SUCCESS || result.payload() == null) {
            Status st = result == null ? Status.SYSTEM_ERROR : result.status();
            ConflictReason cr = result == null ? ConflictReason.NONE : result.conflictReason();
            UtilityField fl = result == null ? UtilityField.NONE : result.field();
            clearTableOnError(st == Status.INCOMPLETE_DATA
                    ? "Nguồn dữ liệu thu hộ chưa đầy đủ hoặc không nhất quán."
                    : "Không tải được danh sách nghĩa vụ thu hộ.");
            highlightField(fl);
            messageLabel.setText(formatFailure(st, cr, fl));
            updateActionStates();
            return;
        }

        UtilityPage<UtilityObligationView> page = result.payload();
        currentPage = page.page();
        totalCount = page.totalCount();
        hasNextPage = page.hasNext();
        table.getSelectionModel().clearSelection();
        table.setItems(FXCollections.observableArrayList(page.items()));
        updateDetailPanel(null);
        pageInfoLabel.setText("Trang " + (currentPage + 1) + " / " + totalCount + " bản ghi");

        if (page.items().isEmpty()) {
            if (totalCount == 0L) {
                placeholderLabel.setText("Không có nghĩa vụ thu hộ phù hợp.");
                messageLabel.setText("Đã tải xong: 0 bản ghi.");
            } else {
                placeholderLabel.setText("Trang vượt quá số lượng kết quả hiện tại.");
                messageLabel.setText("Trang " + (currentPage + 1) + " không có bản ghi (tổng " + totalCount + ").");
            }
        } else {
            messageLabel.setText("Đã tải " + page.items().size() + " bản ghi (tổng " + totalCount + ").");
        }
        updateActionStates();
    }

    private void clearTableOnError(String placeholder) {
        table.getSelectionModel().clearSelection();
        table.getItems().clear();
        totalCount = 0L;
        hasNextPage = false;
        pageInfoLabel.setText("Trang " + (currentPage + 1) + " / --");
        placeholderLabel.setText(placeholder);
        updateDetailPanel(null);
    }

    private void handleRegister() {
        if (!canStartMutation(false)) {
            return;
        }
        Optional<UtilityRecordRequest> reqOpt = prompter.promptRegister();
        reqOpt.ifPresent(req -> {
            if (req.requestId() == null) {
                messageLabel.setText("Thiếu mã yêu cầu (UUID) hợp lệ trước khi gửi.");
                return;
            }
            executeMutation("Ghi nhận nghĩa vụ", req, req.requestId(), svc -> svc.recordObligation(req));
        });
    }

    private void handleConfirmFull() {
        if (!canStartMutation(true)) {
            return;
        }
        UtilityObligationView selected = table.getSelectionModel().getSelectedItem();
        if (selected.status() != UtilityStatus.UNPAID) {
            messageLabel.setText("Nghĩa vụ này đã được xác nhận thu đủ.");
            return;
        }
        Optional<UtilityConfirmFullRequest> reqOpt = prompter.promptConfirmFull(selected);
        reqOpt.ifPresent(req -> {
            if (req.requestId() == null) {
                messageLabel.setText("Thiếu mã yêu cầu (UUID) hợp lệ trước khi gửi.");
                return;
            }
            executeMutation("Xác nhận thu đủ", req, req.requestId(), svc -> svc.confirmFullReceipt(req));
        });
    }

    private boolean canStartMutation(boolean requiresSelection) {
        if (closed || !canMutate || busy.get() || pendingMutation != null) {
            return false;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return false;
        }
        return !requiresSelection || table.getSelectionModel().getSelectedItem() != null;
    }

    private void retryPendingMutation() {
        if (closed || !canMutate || busy.get() || pendingMutation == null) {
            return;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return;
        }
        PendingUtilityMutation pending = pendingMutation;
        executeMutation(pending.actionName(), pending.request(), pending.requestId(), pending.executor());
    }

    private void executeMutation(
            String actionName,
            Object request,
            UUID requestId,
            Function<UtilityService, UtilityResult<UtilityObligationView>> executor) {
        if (closed || !canMutate || currentService == null) {
            return;
        }
        clearFieldHighlights();
        cancelActiveReadTask();
        long capturedGen = viewGeneration;
        UtilityService serviceForCall = currentService;
        mutationInFlight = true;
        setBusy(true);
        messageLabel.setText("Đang thực hiện: " + actionName + "...");

        Task<UtilityResult<UtilityObligationView>> task = new Task<>() {
            @Override
            protected UtilityResult<UtilityObligationView> call() {
                return executor.apply(serviceForCall);
            }
        };

        task.setOnSucceeded(e -> {
            mutationInFlight = false;
            setBusy(false);
            if (closed || capturedGen != viewGeneration || !isLiveAuthorizedSession()) {
                if (!isLiveAuthorizedSession() && !closed) {
                    invalidateOnUnauthorizedSession();
                }
                return;
            }
            handleMutationResult(actionName, request, requestId, executor, task.getValue());
        });

        task.setOnFailed(e -> {
            mutationInFlight = false;
            setBusy(false);
            if (closed || capturedGen != viewGeneration || !isLiveAuthorizedSession()) {
                if (!isLiveAuthorizedSession() && !closed) {
                    invalidateOnUnauthorizedSession();
                }
                return;
            }
            Throwable ex = task.getException();
            if (ex != null && ex.getClass().getSimpleName().equals("AccessDeniedException")) {
                invalidateOnUnauthorizedSession();
                return;
            }
            pendingMutation = new PendingUtilityMutation(actionName, request, requestId, executor);
            messageLabel.setText(formatFailure(Status.UNKNOWN, ConflictReason.NONE, UtilityField.REQUEST_ID));
            updateActionStates();
        });

        startWorker(task, "us023-ui-mutate");
    }

    /**
     * Explicit Rev 5 reconciliation decision policy (PR #124 {@code d09045b} Rows 7–8).
     *
     * <p>For a first attempt ({@code wasPending == false}):
     * <ul>
     *   <li>Authoritative matching {@code SUCCESS} succeeds without creating pending state.</li>
     *   <li>Contractually definitive non-commit rejections ({@code VALIDATION_ERROR},
     *       {@code NOT_FOUND}, {@code CONFLICT}, {@code INCOMPLETE_DATA}, and
     *       {@code SYSTEM_ERROR}/{@code AUDIT_ERROR} with completed rollback) keep pending empty.</li>
     *   <li>{@code UNKNOWN}, {@code null}, malformed/missing/unrelated {@code SUCCESS}, and
     *       unexpected non-{@code AccessDeniedException} (handled in {@code setOnFailed}) represent
     *       uncertain completion, enter {@code UNKNOWN_PENDING}, and retain the exact
     *       {@code (UUID, immutable DTO)}.</li>
     * </ul>
     *
     * <p>For a retry of a previously unresolved ambiguous request ({@code wasPending == true}):
     * <ul>
     *   <li><b>Only</b> an authoritative, well-formed, request-matching {@code SUCCESS} clears
     *       {@code PendingUtilityMutation}. Any other status (including definitive retry rejections
     *       such as {@code SYSTEM_ERROR}, {@code AUDIT_ERROR}, {@code VALIDATION_ERROR},
     *       {@code NOT_FOUND}, {@code CONFLICT} / {@code IDEMPOTENCY_PAYLOAD_MISMATCH},
     *       {@code INCOMPLETE_DATA}, {@code UNKNOWN}, {@code null}, or malformed/unrelated
     *       {@code SUCCESS}) retains the exact original {@code (UUID, immutable DTO)}.</li>
     * </ul>
     */
    static boolean shouldRetainPending(
            boolean wasPending,
            Object request,
            UtilityResult<UtilityObligationView> result) {
        if (result == null) {
            return true;
        }
        if (result.status() == Status.SUCCESS) {
            return !isAuthoritativeSuccess(request, result);
        }
        if (wasPending) {
            return true;
        }
        return result.status() == Status.UNKNOWN;
    }

    static boolean isAuthoritativeSuccess(Object request, UtilityResult<UtilityObligationView> result) {
        if (result == null
                || result.status() != Status.SUCCESS
                || result.payload() == null
                || result.conflictReason() != ConflictReason.NONE
                || result.field() != UtilityField.NONE) {
            return false;
        }
        UtilityObligationView row = result.payload();
        if (row.obligationId() <= 0L || row.provider() == null || row.status() == null
                || row.amount() == null || row.entryApartmentCode() == null) {
            return false;
        }
        boolean confConsistent = row.status() == UtilityStatus.PAID
                ? (row.fullConfirmation().isPresent()
                        && row.fullConfirmation().get().obligationId() == row.obligationId()
                        && row.fullConfirmation().get().confirmedAmount().compareTo(row.amount()) == 0)
                : row.fullConfirmation().isEmpty();
        if (!confConsistent) {
            return false;
        }
        if (request instanceof UtilityRecordRequest rec) {
            return row.provider() == rec.provider()
                    && Objects.equals(row.externalInvoiceNumber(), rec.externalInvoiceNumber())
                    && Objects.equals(row.maHo(), rec.maHo())
                    && Objects.equals(row.period(), rec.period())
                    && row.amount().compareTo(rec.amount()) == 0;
        }
        if (request instanceof UtilityConfirmFullRequest conf) {
            return row.obligationId() == conf.obligationId()
                    && row.status() == UtilityStatus.PAID
                    && row.fullConfirmation().isPresent()
                    && row.fullConfirmation().get().confirmedAmount().compareTo(row.amount()) == 0;
        }
        return false;
    }

    private void handleMutationResult(
            String actionName,
            Object request,
            UUID requestId,
            Function<UtilityService, UtilityResult<UtilityObligationView>> executor,
            UtilityResult<UtilityObligationView> result) {
        boolean wasPending = pendingMutation != null;
        if (shouldRetainPending(wasPending, request, result)) {
            pendingMutation = new PendingUtilityMutation(actionName, request, requestId, executor);
            if (result == null) {
                messageLabel.setText(formatFailure(Status.UNKNOWN, ConflictReason.NONE, UtilityField.REQUEST_ID));
            } else if (result.status() == Status.SUCCESS) {
                messageLabel.setText("Phản hồi SUCCESS không hợp lệ hoặc không khớp yêu cầu gốc. "
                        + "Giữ nguyên mã yêu cầu và vui lòng thử lại cùng mã yêu cầu.");
            } else {
                highlightField(result.field());
                messageLabel.setText(formatFailure(result.status(), result.conflictReason(), result.field())
                        + " Yêu cầu gốc chưa được đối soát dứt điểm; vui lòng giữ nguyên và thử lại cùng mã yêu cầu.");
            }
            updateActionStates();
            return;
        }

        pendingMutation = null;
        if (result.status() == Status.SUCCESS) {
            UtilityObligationView row = result.payload();
            table.getSelectionModel().clearSelection();
            updateDetailPanel(row);
            messageLabel.setText(actionName + " thành công: #" + row.obligationId()
                    + " (" + row.status().name() + ", căn hộ ghi nhận " + row.entryApartmentCode() + ").");
            updateActionStates();
            requestLoadPage(currentPage);
            return;
        }

        if (result.conflictReason() == ConflictReason.STALE_VERSION
                || result.conflictReason() == ConflictReason.ALREADY_CONFIRMED) {
            table.getSelectionModel().clearSelection();
            updateDetailPanel(null);
        }
        highlightField(result.field());
        messageLabel.setText(formatFailure(result.status(), result.conflictReason(), result.field()));
        updateActionStates();
    }

    private void highlightField(UtilityField field) {
        if (field == UtilityField.PERIOD) {
            periodFilterField.setStyle("-fx-border-color: #b91c1c;");
        } else if (field == UtilityField.HOUSEHOLD) {
            householdFilterField.setStyle("-fx-border-color: #b91c1c;");
        }
    }

    private void clearFieldHighlights() {
        periodFilterField.setStyle("");
        householdFilterField.setStyle("");
    }

    private void onSessionChanged(Optional<Account> ignored) {
        Runnable update = () -> {
            if (!closed && !isLiveAuthorizedSession()) {
                invalidateOnUnauthorizedSession();
            }
        };
        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    private void invalidateOnUnauthorizedSession() {
        closed = true;
        viewGeneration++;
        cancelActiveReadTask();
        mutationInFlight = false;
        pendingMutation = null;
        currentService = null;
        table.getSelectionModel().clearSelection();
        table.getItems().clear();
        periodFilterField.clear();
        householdFilterField.clear();
        updateDetailPanel(null);
        unsubscribeSession();
        setBusy(false);
        setControlsDisabled(true);
        messageLabel.setText("Phiên đăng nhập đã thay đổi hoặc hết hạn. Dữ liệu thu hộ đã được xóa.");
    }

    private boolean isLiveAuthorizedSession() {
        if (boundAccount == null || boundSessionId <= 0L) {
            return false;
        }
        Account live = SessionContext.currentAccountForSession(boundSessionId).orElse(null);
        return isAuthorizedViewer(live)
                && live.userId() == boundAccount.userId()
                && live.username().equals(boundAccount.username())
                && live.role() == boundAccount.role();
    }

    private static boolean isAuthorizedViewer(Account account) {
        return account != null && (account.role() == Role.ACCOUNTANT || account.role() == Role.ADMIN);
    }

    private static boolean isAccountant(Account account) {
        return account != null && account.role() == Role.ACCOUNTANT;
    }

    private void updateActionStates() {
        boolean disabledAll = closed;
        boolean running = busy.get();
        boolean hasPending = pendingMutation != null;
        UtilityObligationView selected = table.getSelectionModel().getSelectedItem();
        boolean canConfirmSelected = selected != null && selected.status() == UtilityStatus.UNPAID;

        providerFilterBox.setDisable(disabledAll || mutationInFlight || hasPending);
        periodFilterField.setDisable(disabledAll || mutationInFlight || hasPending);
        householdFilterField.setDisable(disabledAll || mutationInFlight || hasPending);
        statusFilterBox.setDisable(disabledAll || mutationInFlight || hasPending);
        refreshButton.setDisable(disabledAll || mutationInFlight || hasPending);
        clearFilterButton.setDisable(disabledAll || mutationInFlight || hasPending);
        prevPageButton.setDisable(disabledAll || mutationInFlight || hasPending || running || currentPage <= 0);
        nextPageButton.setDisable(disabledAll || mutationInFlight || hasPending || running || !hasNextPage);

        registerButton.setDisable(disabledAll || !canMutate || running || hasPending);
        confirmFullButton.setDisable(disabledAll || !canMutate || running || hasPending || !canConfirmSelected);

        boolean showPending = canMutate && hasPending && !disabledAll;
        retryPendingButton.setVisible(showPending);
        retryPendingButton.setManaged(showPending);
        retryPendingButton.setDisable(running);
    }

    private void setControlsDisabled(boolean disable) {
        root.setDisable(disable);
    }

    private void setBusy(boolean value) {
        busy.set(value);
        progress.setVisible(value);
        updateActionStates();
    }

    private void cancelActiveReadTask() {
        Task<?> task = activeReadTask;
        activeReadTask = null;
        if (task != null) {
            task.cancel(true);
        }
    }

    private void unsubscribeSession() {
        AutoCloseable sub = sessionSubscription;
        sessionSubscription = null;
        if (sub != null) {
            try {
                sub.close();
            } catch (Exception ignored) {
                // Best-effort unsubscribe.
            }
        }
    }

    private static void startWorker(Task<?> task, String name) {
        Thread worker = new Thread(task, name);
        worker.setDaemon(true);
        worker.start();
    }

    private static String formatBangkok(Instant instant) {
        return instant == null ? "—" : BANGKOK_FMT.format(instant);
    }

    static String formatFailure(Status status, ConflictReason reason, UtilityField field) {
        String code = "utility." + status.name()
                + (reason != ConflictReason.NONE ? "." + reason.name() : "")
                + " (" + field.name() + ")";
        return switch (status) {
            case VALIDATION_ERROR -> "Dữ liệu đầu vào không hợp lệ [" + code + "].";
            case NOT_FOUND -> "Không tìm thấy nghĩa vụ hoặc hộ gia đình [" + code + "].";
            case CONFLICT -> switch (reason) {
                case PAYLOAD_MISMATCH ->
                        "Mã hóa đơn đã tồn tại với nội dung khác (hộ/kỳ/số tiền) [" + code + "].";
                case ALREADY_CONFIRMED ->
                        "Nghĩa vụ này đã được xác nhận thu đủ trước đó [" + code + "].";
                case STALE_VERSION ->
                        "Dữ liệu nghĩa vụ đã thay đổi. Vui lòng làm mới danh sách [" + code + "].";
                case IDEMPOTENCY_PAYLOAD_MISMATCH ->
                        "Mã yêu cầu trùng nhưng nội dung khác; vui lòng kiểm tra và thử lại đúng yêu cầu gốc [" + code + "].";
                case NONE -> "Xung đột dữ liệu thu hộ [" + code + "].";
            };
            case INCOMPLETE_DATA -> "Nguồn dữ liệu thu hộ chưa đầy đủ hoặc không nhất quán [" + code + "].";
            case AUDIT_ERROR -> "Lỗi ghi nhật ký kiểm toán (lần gọi hiện tại không ghi dữ liệu) [" + code + "].";
            case UNKNOWN -> "Không xác định được kết quả lưu. Vui lòng thử lại với cùng mã yêu cầu [" + code + "].";
            case SYSTEM_ERROR -> "Lỗi hệ thống nội bộ (lần gọi hiện tại không ghi dữ liệu) [" + code + "].";
            case SUCCESS -> "Thành công.";
        };
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        viewGeneration++;
        cancelActiveReadTask();
        mutationInFlight = false;
        pendingMutation = null;
        currentService = null;
        table.getSelectionModel().clearSelection();
        table.getItems().clear();
        updateDetailPanel(null);
        unsubscribeSession();
        setBusy(false);
        setControlsDisabled(true);
    }
}
