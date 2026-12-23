package com.bluemoon.controllers;

import com.bluemoon.models.Account;
import com.bluemoon.models.Role;
import com.bluemoon.models.VehicleCorrectRequest;
import com.bluemoon.models.VehicleEndRequest;
import com.bluemoon.models.VehicleField;
import com.bluemoon.models.VehiclePlate;
import com.bluemoon.models.VehicleRegisterRequest;
import com.bluemoon.models.VehicleResult;
import com.bluemoon.models.VehicleResult.ConflictReason;
import com.bluemoon.models.VehicleResult.Status;
import com.bluemoon.models.VehicleTransferRequest;
import com.bluemoon.models.VehicleType;
import com.bluemoon.models.VehicleViewRow;
import com.bluemoon.services.SessionContext;
import com.bluemoon.services.VehicleService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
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
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * US-022 JavaFX UI controller for household-scoped vehicle registry management.
 *
 * <p>Consumes the approved {@link VehicleService} port off the JavaFX application thread, enforces
 * ADMIN-write / ACCOUNTANT-read-only RBAC, preserves immutable revision targets and exact
 * {@code UNKNOWN} retry payloads, and fences stale callbacks on session invalidation or disposal.
 */
public final class VehicleController implements AutoCloseable {
    enum TypeFilter {
        ALL("Tất cả loại xe"),
        MOTO("Xe máy (MOTO)"),
        CAR("Ô tô (CAR)");

        private final String label;

        TypeFilter(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    enum StatusFilter {
        ALL("Tất cả hiệu lực"),
        ACTIVE("Đang hiệu lực"),
        ENDED("Đã kết thúc"),
        FUTURE("Chưa hiệu lực");

        private final String label;

        StatusFilter(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    interface DialogPrompter {
        Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo);
        Optional<VehicleEndRequest> promptEnd(VehicleViewRow row);
        Optional<VehicleTransferRequest> promptTransfer(VehicleViewRow row);
        Optional<VehicleCorrectRequest> promptCorrect(VehicleViewRow row);
    }

    private static final DialogPrompter DEFAULT_PROMPTER = new DialogPrompter() {
        @Override
        public Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo) {
            return VehicleMutationDialogs.promptRegister(defaultMaHo);
        }

        @Override
        public Optional<VehicleEndRequest> promptEnd(VehicleViewRow row) {
            return VehicleMutationDialogs.promptEnd(row);
        }

        @Override
        public Optional<VehicleTransferRequest> promptTransfer(VehicleViewRow row) {
            return VehicleMutationDialogs.promptTransfer(row);
        }

        @Override
        public Optional<VehicleCorrectRequest> promptCorrect(VehicleViewRow row) {
            return VehicleMutationDialogs.promptCorrect(row);
        }
    };

    private record PendingMutation(String actionName, Object request,
            Function<VehicleService, VehicleResult<VehicleViewRow>> executor) {
    }

    private final Supplier<VehicleService> serviceFactory;
    private final DialogPrompter prompter;
    private final Account boundAccount;
    private final long boundSessionId;
    private final boolean canMutate;

    private final VBox root = new VBox(10);
    private final Label titleLabel = new Label("Quản lý phương tiện cư dân (US-022)");
    private final Label roleBadgeLabel = new Label();
    private final Label messageLabel = new Label("Nhập mã hộ để tải danh sách phương tiện.");
    private final Label placeholderLabel = new Label("Nhập mã hộ và nhấn Tải danh sách.");

    private final TextField householdInput = new TextField();
    private final TextField plateSearchField = new TextField();
    private final ComboBox<TypeFilter> typeFilterBox = new ComboBox<>();
    private final ComboBox<StatusFilter> statusFilterBox = new ComboBox<>();

    private final Button loadButton = new Button("Tải danh sách");
    private final Button clearFilterButton = new Button("Xóa bộ lọc");
    private final Button registerButton = new Button("Đăng ký xe");
    private final Button endButton = new Button("Kết thúc hiệu lực");
    private final Button transferButton = new Button("Chuyển hộ");
    private final Button correctButton = new Button("Điều chỉnh thông tin");
    private final Button retryPendingButton = new Button("Thử lại cùng mã yêu cầu");
    private final ProgressIndicator progress = new ProgressIndicator();

    private final TableView<VehicleViewRow> vehicleTable = new TableView<>();
    private final List<VehicleViewRow> allRows = new ArrayList<>();
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(false);

    private AutoCloseable sessionSubscription;
    private VehicleService currentService;
    private Task<?> activeReadTask;
    private boolean mutationInFlight;
    private PendingMutation pendingMutation;
    private long viewGeneration;
    private volatile boolean closed;

    public VehicleController(Supplier<VehicleService> serviceFactory) {
        this(serviceFactory, DEFAULT_PROMPTER);
    }

    VehicleController(Supplier<VehicleService> serviceFactory, DialogPrompter prompter) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("FX thread required");
        }
        this.serviceFactory = Objects.requireNonNull(serviceFactory, "serviceFactory");
        this.prompter = Objects.requireNonNull(prompter, "prompter");

        Account live = SessionContext.getCurrentUser().orElse(null);
        long liveSessionId = live == null ? -1L : SessionContext.sessionIdFor(live);
        this.boundAccount = live;
        this.boundSessionId = liveSessionId;
        this.canMutate = isAdmin(live);

        configureControls();

        if (!isAuthorizedViewer(live) || liveSessionId <= 0L) {
            closed = true;
            roleBadgeLabel.setText("Không có quyền");
            setControlsDisabled(true);
            messageLabel.setText("Bạn không có quyền truy cập quản lý phương tiện.");
        } else {
            this.currentService = Objects.requireNonNull(this.serviceFactory.get(), "service");
            roleBadgeLabel.setText(canMutate ? "Quyền: ADMIN (Đọc & Ghi)" : "Quyền: ACCOUNTANT (Chỉ xem)");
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
        titleLabel.setId("vehicleTitle");
        roleBadgeLabel.setId("vehicleRoleBadge");
        messageLabel.setId("vehicleMessage");
        messageLabel.setWrapText(true);

        householdInput.setId("vehicleHouseholdInput");
        householdInput.setPromptText("Mã hộ (VD: HO-SYN-01)");
        householdInput.setPrefWidth(180);

        plateSearchField.setId("vehiclePlateSearch");
        plateSearchField.setPromptText("Lọc biển số...");
        plateSearchField.setPrefWidth(170);
        plateSearchField.textProperty().addListener((obs, o, n) -> applyClientFilters());

        typeFilterBox.setId("vehicleTypeFilter");
        typeFilterBox.getItems().setAll(TypeFilter.values());
        typeFilterBox.setValue(TypeFilter.ALL);
        typeFilterBox.valueProperty().addListener((obs, o, n) -> applyClientFilters());

        statusFilterBox.setId("vehicleStatusFilter");
        statusFilterBox.getItems().setAll(StatusFilter.values());
        statusFilterBox.setValue(StatusFilter.ALL);
        statusFilterBox.valueProperty().addListener((obs, o, n) -> applyClientFilters());

        loadButton.setId("vehicleLoadButton");
        clearFilterButton.setId("vehicleClearFilterButton");
        registerButton.setId("vehicleRegisterButton");
        endButton.setId("vehicleEndButton");
        transferButton.setId("vehicleTransferButton");
        correctButton.setId("vehicleCorrectButton");
        retryPendingButton.setId("vehicleRetryPendingButton");
        progress.setId("vehicleProgress");
        progress.setPrefSize(20, 20);
        progress.setVisible(false);

        loadButton.setOnAction(e -> requestLoadHousehold());
        clearFilterButton.setOnAction(e -> clearClientFilters());
        registerButton.setOnAction(e -> handleRegister());
        endButton.setOnAction(e -> handleEnd());
        transferButton.setOnAction(e -> handleTransfer());
        correctButton.setOnAction(e -> handleCorrect());
        retryPendingButton.setOnAction(e -> retryPendingMutation());

        if (!canMutate) {
            for (Button btn : List.of(registerButton, endButton, transferButton, correctButton,
                    retryPendingButton)) {
                btn.setVisible(false);
                btn.setManaged(false);
            }
        } else {
            retryPendingButton.setVisible(false);
            retryPendingButton.setManaged(false);
        }

        configureTable();

        HBox headerRow = new HBox(12, titleLabel, roleBadgeLabel);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        HBox filterRow = new HBox(8, new Label("Mã hộ:"), householdInput, loadButton,
                plateSearchField, typeFilterBox, statusFilterBox, clearFilterButton, progress);
        filterRow.setAlignment(Pos.CENTER_LEFT);
        HBox actionRow = new HBox(8, registerButton, endButton, transferButton, correctButton,
                retryPendingButton);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(vehicleTable, Priority.ALWAYS);
        root.getChildren().addAll(headerRow, filterRow, actionRow, messageLabel, vehicleTable);
    }

    private void configureTable() {
        vehicleTable.setId("vehicleTable");
        vehicleTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        vehicleTable.setPlaceholder(placeholderLabel);
        vehicleTable.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateActionStates());

        TableColumn<VehicleViewRow, Number> idCol = new TableColumn<>("Mã xe");
        idCol.setCellValueFactory(c -> new SimpleLongProperty(c.getValue().identity().vehicleId()));
        TableColumn<VehicleViewRow, String> rawPlateCol = new TableColumn<>("Biển số");
        rawPlateCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().identity().rawPlate()));
        TableColumn<VehicleViewRow, String> canonicalCol = new TableColumn<>("Biển chuẩn");
        canonicalCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().identity().canonicalPlate()));
        TableColumn<VehicleViewRow, String> typeCol = new TableColumn<>("Loại xe");
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().typeRevision().type().name()));
        TableColumn<VehicleViewRow, String> householdCol = new TableColumn<>("Mã hộ");
        householdCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().membershipRevision().maHo()));
        TableColumn<VehicleViewRow, String> fromCol = new TableColumn<>("Hiệu lực từ");
        fromCol.setCellValueFactory(c -> new SimpleStringProperty(
                VehicleMutationDialogs.formatBangkok(c.getValue().membershipRevision().validFrom())));
        TableColumn<VehicleViewRow, String> toCol = new TableColumn<>("Hiệu lực đến");
        toCol.setCellValueFactory(c -> new SimpleStringProperty(
                VehicleMutationDialogs.formatBangkok(c.getValue().membershipRevision().validTo())));
        TableColumn<VehicleViewRow, String> revCol = new TableColumn<>("Phiên bản");
        revCol.setCellValueFactory(c -> new SimpleStringProperty(
                "v" + c.getValue().identity().vehicleVersion()
                        + " (id:" + c.getValue().identity().identityRevisionId()
                        + "/t:" + c.getValue().typeRevision().typeRevisionId()
                        + "/m:" + c.getValue().membershipRevision().membershipRevisionId() + ")"));

        vehicleTable.getColumns().setAll(List.of(
                idCol, rawPlateCol, canonicalCol, typeCol, householdCol, fromCol, toCol, revCol));
    }

    private void requestLoadHousehold() {
        if (closed || mutationInFlight) {
            return;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return;
        }
        clearFieldHighlights();

        String rawMaHo = householdInput.getText();
        String maHo = rawMaHo == null ? "" : rawMaHo.trim();
        if (maHo.isEmpty() || maHo.length() > 20) {
            highlightField(VehicleField.HOUSEHOLD);
            messageLabel.setText(formatFailure(Status.VALIDATION_ERROR, ConflictReason.NONE, VehicleField.HOUSEHOLD));
            return;
        }

        cancelActiveReadTask();
        long capturedGen = ++viewGeneration;
        VehicleService serviceForCall = currentService;
        if (serviceForCall == null) {
            return;
        }

        setBusy(true);
        placeholderLabel.setText("Đang tải danh sách phương tiện...");
        messageLabel.setText("Đang tải danh sách phương tiện cho hộ " + maHo + "...");

        Task<VehicleResult<List<VehicleViewRow>>> task = new Task<>() {
            @Override
            protected VehicleResult<List<VehicleViewRow>> call() {
                return serviceForCall.listByHousehold(maHo);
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
            handleListResult(maHo, task.getValue());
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
            allRows.clear();
            vehicleTable.getItems().clear();
            placeholderLabel.setText("Không thể tải dữ liệu nguồn.");
            messageLabel.setText(formatFailure(Status.SYSTEM_ERROR, ConflictReason.NONE, VehicleField.NONE));
            updateActionStates();
        });

        task.setOnCancelled(e -> {
            if (activeReadTask == task) {
                activeReadTask = null;
                setBusy(false);
            }
            updateActionStates();
        });

        startWorker(task, "us022-ui-list");
    }

    private void handleListResult(String maHo, VehicleResult<List<VehicleViewRow>> result) {
        if (result == null) {
            allRows.clear();
            vehicleTable.getItems().clear();
            placeholderLabel.setText("Không thể tải dữ liệu nguồn.");
            messageLabel.setText(formatFailure(Status.SYSTEM_ERROR, ConflictReason.NONE, VehicleField.NONE));
            updateActionStates();
            return;
        }
        if (result.status() != Status.SUCCESS) {
            allRows.clear();
            vehicleTable.getItems().clear();
            placeholderLabel.setText(result.status() == Status.INCOMPLETE_DATA
                    ? "Nguồn dữ liệu chưa đầy đủ."
                    : "Không tải được danh sách phương tiện.");
            highlightField(result.field());
            messageLabel.setText(formatFailure(result.status(), result.conflictReason(), result.field()));
            updateActionStates();
            return;
        }

        allRows.clear();
        allRows.addAll(result.payload());
        applyClientFilters();
        if (allRows.isEmpty()) {
            placeholderLabel.setText("Hộ " + maHo + " chưa có phương tiện nào (0 bản ghi).");
            messageLabel.setText("Đã tải danh sách hộ " + maHo + ": 0 phương tiện.");
        } else {
            messageLabel.setText("Đã tải " + allRows.size() + " phương tiện cho hộ " + maHo + ".");
        }
        updateActionStates();
    }

    private void applyClientFilters() {
        String query = plateSearchField.getText() == null ? "" : plateSearchField.getText().trim();
        String normQuery = normalizeForFilter(query);
        TypeFilter typeFilter = typeFilterBox.getValue() == null ? TypeFilter.ALL : typeFilterBox.getValue();
        StatusFilter statusFilter = statusFilterBox.getValue() == null ? StatusFilter.ALL : statusFilterBox.getValue();
        Instant now = Instant.now();

        List<VehicleViewRow> filtered = new ArrayList<>();
        for (VehicleViewRow row : allRows) {
            if (!matchesPlate(row, query, normQuery)) {
                continue;
            }
            if (typeFilter == TypeFilter.MOTO && row.typeRevision().type() != VehicleType.MOTO) {
                continue;
            }
            if (typeFilter == TypeFilter.CAR && row.typeRevision().type() != VehicleType.CAR) {
                continue;
            }
            if (!matchesStatus(row, statusFilter, now)) {
                continue;
            }
            filtered.add(row);
        }
        vehicleTable.setItems(FXCollections.observableArrayList(filtered));
        if (!allRows.isEmpty() && filtered.isEmpty()) {
            placeholderLabel.setText("Không có phương tiện khớp bộ lọc hiện tại.");
        }
        updateActionStates();
    }

    private static boolean matchesPlate(VehicleViewRow row, String rawQuery, String normQuery) {
        if (rawQuery.isEmpty()) {
            return true;
        }
        String raw = row.identity().rawPlate().toLowerCase(Locale.ROOT);
        String canonical = row.identity().canonicalPlate();
        return raw.contains(rawQuery.toLowerCase(Locale.ROOT))
                || (!normQuery.isEmpty() && canonical.contains(normQuery));
    }

    private static String normalizeForFilter(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ' || c == '.' || c == '-') {
                continue;
            }
            sb.append(Character.toUpperCase(c));
        }
        return sb.toString();
    }

    private static boolean matchesStatus(VehicleViewRow row, StatusFilter filter, Instant now) {
        if (filter == StatusFilter.ALL) {
            return true;
        }
        Instant from = row.membershipRevision().validFrom();
        Instant to = row.membershipRevision().validTo();
        return switch (filter) {
            case ACTIVE -> !now.isBefore(from) && (to == null || now.isBefore(to));
            case ENDED -> to != null && !now.isBefore(to);
            case FUTURE -> now.isBefore(from);
            case ALL -> true;
        };
    }

    private void clearClientFilters() {
        plateSearchField.clear();
        typeFilterBox.setValue(TypeFilter.ALL);
        statusFilterBox.setValue(StatusFilter.ALL);
    }

    private void handleRegister() {
        if (!canStartMutation(false)) {
            return;
        }
        String defaultMaHo = householdInput.getText() == null ? "" : householdInput.getText().trim();
        Optional<VehicleRegisterRequest> req = prompter.promptRegister(defaultMaHo);
        req.ifPresent(r -> executeMutation("Đăng ký xe", r, svc -> svc.register(r)));
    }

    private void handleEnd() {
        if (!canStartMutation(true)) {
            return;
        }
        VehicleViewRow selected = vehicleTable.getSelectionModel().getSelectedItem();
        Optional<VehicleEndRequest> req = prompter.promptEnd(selected);
        req.ifPresent(r -> executeMutation("Kết thúc hiệu lực", r, svc -> svc.endMembership(r)));
    }

    private void handleTransfer() {
        if (!canStartMutation(true)) {
            return;
        }
        VehicleViewRow selected = vehicleTable.getSelectionModel().getSelectedItem();
        Optional<VehicleTransferRequest> req = prompter.promptTransfer(selected);
        req.ifPresent(r -> executeMutation("Chuyển hộ", r, svc -> svc.transfer(r)));
    }

    private void handleCorrect() {
        if (!canStartMutation(true)) {
            return;
        }
        VehicleViewRow selected = vehicleTable.getSelectionModel().getSelectedItem();
        Optional<VehicleCorrectRequest> req = prompter.promptCorrect(selected);
        req.ifPresent(r -> executeMutation("Điều chỉnh", r, svc -> svc.correct(r)));
    }

    private boolean canStartMutation(boolean requiresSelection) {
        if (closed || !canMutate || busy.get() || pendingMutation != null) {
            return false;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return false;
        }
        return !requiresSelection || vehicleTable.getSelectionModel().getSelectedItem() != null;
    }

    private void retryPendingMutation() {
        if (closed || !canMutate || busy.get() || pendingMutation == null) {
            return;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return;
        }
        PendingMutation pending = pendingMutation;
        executeMutation(pending.actionName(), pending.request(), pending.executor());
    }

    private void executeMutation(String actionName, Object request,
            Function<VehicleService, VehicleResult<VehicleViewRow>> executor) {
        if (closed || !canMutate || currentService == null) {
            return;
        }
        clearFieldHighlights();
        cancelActiveReadTask();
        long capturedGen = viewGeneration;
        VehicleService serviceForCall = currentService;
        mutationInFlight = true;
        setBusy(true);
        messageLabel.setText("Đang thực hiện: " + actionName + "...");

        Task<VehicleResult<VehicleViewRow>> task = new Task<>() {
            @Override
            protected VehicleResult<VehicleViewRow> call() {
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
            handleMutationResult(actionName, request, executor, task.getValue());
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
            pendingMutation = new PendingMutation(actionName, request, executor);
            messageLabel.setText(formatFailure(Status.UNKNOWN, ConflictReason.NONE, VehicleField.REQUEST_ID));
            updateActionStates();
        });

        startWorker(task, "us022-ui-mutate");
    }

    /**
     * Explicit reconciliation decision policy (PR #119 review 6464495086).
     *
     * <p>When a fresh mutation returns {@code UNKNOWN} (or {@code null} / non-auth exception), its
     * outcome is ambiguous and {@code PendingMutation} is entered. While reconciliation is pending,
     * only {@link Status#SUCCESS} authoritatively proves the original request's outcome via its
     * immutable ledger replay; non-success responses (including {@code SYSTEM_ERROR},
     * {@code CONFLICT/IDEMPOTENCY_PAYLOAD_MISMATCH}, {@code CONFLICT/MUTATION_CAPABILITY_DISABLED},
     * and any pre-claim or non-ledger failure) do not establish that the original request rolled
     * back, so {@code PendingMutation} is retained until {@code SUCCESS} or session/close cleanup.
     */
    static boolean shouldRetainPending(boolean wasPending, VehicleResult<VehicleViewRow> result) {
        if (result == null || result.status() == Status.UNKNOWN) {
            return true;
        }
        return wasPending && result.status() != Status.SUCCESS;
    }

    private void handleMutationResult(String actionName, Object request,
            Function<VehicleService, VehicleResult<VehicleViewRow>> executor,
            VehicleResult<VehicleViewRow> result) {
        boolean wasPending = pendingMutation != null;
        if (shouldRetainPending(wasPending, result)) {
            pendingMutation = new PendingMutation(actionName, request, executor);
            if (result == null) {
                messageLabel.setText(formatFailure(Status.UNKNOWN, ConflictReason.NONE, VehicleField.REQUEST_ID));
            } else {
                highlightField(result.field());
                messageLabel.setText(formatFailure(result.status(), result.conflictReason(), result.field())
                        + (result.status() == Status.UNKNOWN
                        ? ""
                        : " Yêu cầu gốc chưa được đối soát dứt điểm; vui lòng giữ nguyên và thử lại cùng mã yêu cầu."));
            }
            updateActionStates();
            return;
        }

        pendingMutation = null;
        if (result.status() == Status.SUCCESS) {
            VehicleViewRow row = result.payload();
            String maHo = row.membershipRevision().maHo();
            vehicleTable.getSelectionModel().clearSelection();
            if (householdInput.getText() == null || householdInput.getText().isBlank()) {
                householdInput.setText(maHo);
            }
            messageLabel.setText(actionName + " thành công: " + row.identity().rawPlate()
                    + " (v" + row.identity().vehicleVersion() + ", hộ " + maHo + ").");
            updateActionStates();
            requestLoadHousehold();
            return;
        }

        if (result.conflictReason() == ConflictReason.STALE_VERSION
                || result.conflictReason() == ConflictReason.STALE_REVISION) {
            vehicleTable.getSelectionModel().clearSelection();
        }
        highlightField(result.field());
        messageLabel.setText(formatFailure(result.status(), result.conflictReason(), result.field()));
        updateActionStates();
    }

    private void highlightField(VehicleField field) {
        if (field == VehicleField.HOUSEHOLD) {
            householdInput.setStyle("-fx-border-color: #b91c1c;");
        }
    }

    private void clearFieldHighlights() {
        householdInput.setStyle("");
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
        allRows.clear();
        vehicleTable.getItems().clear();
        householdInput.clear();
        plateSearchField.clear();
        unsubscribeSession();
        setBusy(false);
        setControlsDisabled(true);
        messageLabel.setText("Phiên đăng nhập đã thay đổi hoặc hết hạn. Dữ liệu phương tiện đã được xóa.");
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
        return account != null && (account.role() == Role.ADMIN || account.role() == Role.ACCOUNTANT);
    }

    private static boolean isAdmin(Account account) {
        return account != null && account.role() == Role.ADMIN;
    }

    private void updateActionStates() {
        boolean disabledAll = closed;
        boolean running = busy.get();
        boolean hasPending = pendingMutation != null;
        boolean hasSelection = vehicleTable.getSelectionModel().getSelectedItem() != null;

        householdInput.setDisable(disabledAll || mutationInFlight || hasPending);
        loadButton.setDisable(disabledAll || mutationInFlight || hasPending);
        plateSearchField.setDisable(disabledAll || mutationInFlight);
        typeFilterBox.setDisable(disabledAll || mutationInFlight);
        statusFilterBox.setDisable(disabledAll || mutationInFlight);
        clearFilterButton.setDisable(disabledAll || mutationInFlight);

        registerButton.setDisable(disabledAll || !canMutate || running || hasPending);
        endButton.setDisable(disabledAll || !canMutate || running || hasPending || !hasSelection);
        transferButton.setDisable(disabledAll || !canMutate || running || hasPending || !hasSelection);
        correctButton.setDisable(disabledAll || !canMutate || running || hasPending || !hasSelection);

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

    static String formatFailure(Status status, ConflictReason reason, VehicleField field) {
        String code = "vehicle." + status.name()
                + (reason != ConflictReason.NONE ? "." + reason.name() : "")
                + " (" + field.name() + ")";
        return switch (status) {
            case VALIDATION_ERROR -> "Dữ liệu đầu vào không hợp lệ [" + code + "].";
            case NOT_FOUND -> "Không tìm thấy hộ gia đình hoặc phương tiện [" + code + "].";
            case CONFLICT -> switch (reason) {
                case DUPLICATE_PLATE_INTERVAL, OVERLAPPING_INTERVAL ->
                        "Biển số trùng khoảng hiệu lực với bản ghi khác [" + code + "].";
                case STALE_VERSION, STALE_REVISION ->
                        "Dữ liệu phương tiện đã thay đổi. Vui lòng tải lại danh sách [" + code + "].";
                case FROZEN_ISSUED_CUTOFF ->
                        "Không thể thay đổi dữ liệu tại kỳ thu phí đã phát hành hóa đơn [" + code + "].";
                case IDEMPOTENCY_PAYLOAD_MISMATCH ->
                        "Mã yêu cầu đã tồn tại với nội dung khác; vui lòng tạo yêu cầu mới [" + code + "].";
                case MUTATION_CAPABILITY_DISABLED ->
                        "Chức năng cập nhật phương tiện hiện đang khóa theo cấu hình hệ thống [" + code + "].";
                case NONE -> "Xung đột dữ liệu [" + code + "].";
            };
            case INCOMPLETE_DATA -> "Dữ liệu hoặc cấu hình nguồn chưa đầy đủ [" + code + "].";
            case AUDIT_ERROR -> "Không thể ghi nhật ký kiểm toán; thay đổi đã được hoàn tác [" + code + "].";
            case UNKNOWN -> "Không xác định được kết quả lưu. Vui lòng thử lại với cùng mã yêu cầu [" + code + "].";
            case SYSTEM_ERROR -> "Lỗi hệ thống nội bộ [" + code + "].";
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
        allRows.clear();
        vehicleTable.getItems().clear();
        unsubscribeSession();
        setBusy(false);
        setControlsDisabled(true);
    }
}
