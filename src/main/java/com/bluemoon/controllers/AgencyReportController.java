package com.bluemoon.controllers;

import com.bluemoon.models.Account;
import com.bluemoon.models.AgencyReportDocument;
import com.bluemoon.models.AgencyReportLimits;
import com.bluemoon.models.AgencyReportPreview;
import com.bluemoon.models.AgencyReportRequest;
import com.bluemoon.models.AgencyReportRow;
import com.bluemoon.models.AgencyReportScope;
import com.bluemoon.models.ResidenceStatus;
import com.bluemoon.models.Role;
import com.bluemoon.services.AgencyReportResult;
import com.bluemoon.services.AgencyReportResult.Field;
import com.bluemoon.services.AgencyReportResult.Status;
import com.bluemoon.services.AgencyReportService;
import com.bluemoon.services.SessionContext;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * US-017 JavaFX UI controller for synthetic-demo agency resident reporting.
 *
 * <p>Uses the injected {@link AgencyReportService} factory, runs all service calls off the JavaFX
 * application thread, displays only the five approved resident fields, enforces explicit scope and
 * resident selection, fences stale results and session changes, and presents internal HTML via a
 * controlled non-network viewer without file/export/external transmission. Not registered in
 * {@code ProductionModules}.
 */
public final class AgencyReportController implements AutoCloseable {
    private static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final DateTimeFormatter AS_OF_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZONE);

    private final Supplier<AgencyReportService> serviceFactory;
    private final Account boundAccount;
    private final long boundSessionId;

    private final VBox root = new VBox(12);
    private final Label bannerLabel = new Label(
            "SYNTHETIC DEMO — Báo cáo nội bộ cung cấp thông tin cho cơ quan chức năng");
    private final Label receiverLabel = new Label("Đơn vị nhận: " + AgencyReportLimits.RECEIVER);
    private final Label unitLabel = new Label("Đơn vị lập: " + AgencyReportLimits.UNIT);
    private final Label referenceLabel = new Label("Mã tham chiếu: " + AgencyReportLimits.REFERENCE);
    private final Label purposeLabel = new Label("Mục đích: " + AgencyReportLimits.PURPOSE);

    private final TextField householdInput = new TextField();
    private final Map<ResidenceStatus, CheckBox> statusChecks = new EnumMap<>(ResidenceStatus.class);
    private final Button previewButton = new Button("Xem trước");
    private final Button selectAllButton = new Button("Chọn tất cả");
    private final Button clearSelectionButton = new Button("Bỏ chọn");
    private final Button confirmButton = new Button("Tạo báo cáo nội bộ");
    private final Button closeReportButton = new Button("Đóng báo cáo");
    private final Button resetButton = new Button("Đặt lại");
    private final ProgressIndicator progress = new ProgressIndicator();

    private final Label messageLabel = new Label(
            "Nhập mã hộ (cách nhau bởi dấu phẩy) và chọn trạng thái cư trú để xem trước.");
    private final Label previewMetaLabel = new Label("Chưa có dữ liệu xem trước.");
    private final Label selectionCountLabel = new Label("Đã chọn: 0");
    private final TableView<PreviewRowItem> previewTable = new TableView<>();
    private final AgencyReportInternalViewer internalViewer = new AgencyReportInternalViewer();

    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper(false);
    private AutoCloseable sessionSubscription;
    private AgencyReportService currentService;
    private AgencyReportPreview activePreview;
    private AgencyReportDocument activeDocument;
    private Task<?> activeTask;
    private long viewGeneration;
    private boolean suppressingFilterEvents;
    private volatile boolean blocked;
    private volatile boolean closed;

    public AgencyReportController(Supplier<AgencyReportService> serviceFactory) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("FX thread required");
        }
        this.serviceFactory = Objects.requireNonNull(serviceFactory, "serviceFactory");

        Account live = SessionContext.getCurrentUser().orElse(null);
        long liveSessionId = live == null ? -1L : SessionContext.sessionIdFor(live);
        this.boundAccount = live;
        this.boundSessionId = liveSessionId;

        configureControls();

        if (!isAuthorizedAccount(live) || liveSessionId <= 0L) {
            closed = true;
            clearPreviewAndViewer();
            setControlsDisabled(true);
            messageLabel.setText("Bạn không có quyền truy cập báo cáo cơ quan chức năng (chỉ ADMIN).");
        } else {
            this.currentService = Objects.requireNonNull(serviceFactory.get(), "service");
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
        bannerLabel.setId("agencyReportBanner");
        receiverLabel.setId("agencyReportReceiver");
        unitLabel.setId("agencyReportUnit");
        referenceLabel.setId("agencyReportReference");
        purposeLabel.setId("agencyReportPurpose");

        householdInput.setId("agencyReportHouseholdInput");
        householdInput.setPromptText("VD: HO-001, HO-002");
        householdInput.setPrefWidth(280);
        householdInput.textProperty().addListener((obs, oldVal, newVal) -> onFilterChanged());

        FlowPane statusPane = new FlowPane(10, 6);
        for (ResidenceStatus status : ResidenceStatus.values()) {
            CheckBox check = new CheckBox(status.label());
            check.setId("agencyReportStatus_" + status.name());
            check.setSelected(false);
            check.selectedProperty().addListener((obs, oldVal, newVal) -> onFilterChanged());
            statusChecks.put(status, check);
            statusPane.getChildren().add(check);
        }

        previewButton.setId("agencyReportPreviewButton");
        selectAllButton.setId("agencyReportSelectAllButton");
        clearSelectionButton.setId("agencyReportClearSelectionButton");
        confirmButton.setId("agencyReportConfirmButton");
        closeReportButton.setId("agencyReportCloseReportButton");
        resetButton.setId("agencyReportResetButton");
        progress.setId("agencyReportProgress");
        progress.setPrefSize(20, 20);
        progress.setVisible(false);

        messageLabel.setId("agencyReportMessage");
        messageLabel.setWrapText(true);
        previewMetaLabel.setId("agencyReportPreviewMeta");
        selectionCountLabel.setId("agencyReportSelectionCount");

        previewButton.setOnAction(e -> requestPreview());
        selectAllButton.setOnAction(e -> setAllSelected(true));
        clearSelectionButton.setOnAction(e -> setAllSelected(false));
        confirmButton.setOnAction(e -> requestConfirmReport());
        closeReportButton.setOnAction(e -> closeActiveDocumentOnly());
        resetButton.setOnAction(e -> resetView());

        configurePreviewTable();

        VBox metadataBox = new VBox(4, bannerLabel, receiverLabel, unitLabel, referenceLabel, purposeLabel);
        HBox householdRow = new HBox(8, new Label("Mã hộ:"), householdInput);
        householdRow.setAlignment(Pos.CENTER_LEFT);
        HBox actionRow = new HBox(8, previewButton, selectAllButton, clearSelectionButton,
                confirmButton, closeReportButton, resetButton, progress);
        actionRow.setAlignment(Pos.CENTER_LEFT);
        HBox metaRow = new HBox(16, previewMetaLabel, selectionCountLabel);
        metaRow.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(previewTable, Priority.SOMETIMES);
        VBox.setVgrow(internalViewer.view(), Priority.ALWAYS);
        root.getChildren().addAll(
                metadataBox,
                householdRow,
                new Label("Trạng thái cư trú:"),
                statusPane,
                actionRow,
                messageLabel,
                metaRow,
                previewTable,
                internalViewer.view());
    }

    private void configurePreviewTable() {
        previewTable.setId("agencyReportPreviewTable");
        previewTable.setEditable(true);
        previewTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        previewTable.setPlaceholder(new Label("Chưa có dữ liệu xem trước."));

        TableColumn<PreviewRowItem, Boolean> selectCol = new TableColumn<>("Chọn");
        selectCol.setCellValueFactory(c -> c.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        selectCol.setEditable(true);
        selectCol.setMaxWidth(70);

        TableColumn<PreviewRowItem, Number> codeCol = new TableColumn<>("Mã cư dân");
        codeCol.setCellValueFactory(c -> new SimpleLongProperty(c.getValue().row().residentCode()));
        TableColumn<PreviewRowItem, String> nameCol = new TableColumn<>("Họ và tên");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().row().fullName()));
        TableColumn<PreviewRowItem, String> householdCol = new TableColumn<>("Mã hộ");
        householdCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().row().householdCode()));
        TableColumn<PreviewRowItem, String> apartmentCol = new TableColumn<>("Mã căn hộ");
        apartmentCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().row().apartmentCode()));
        TableColumn<PreviewRowItem, ResidenceStatus> statusCol = new TableColumn<>("Trạng thái cư trú");
        statusCol.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().row().status()));

        previewTable.getColumns().setAll(List.of(selectCol, codeCol, nameCol, householdCol, apartmentCol, statusCol));
    }

    private void onFilterChanged() {
        if (suppressingFilterEvents || closed || blocked) {
            return;
        }
        invalidateCurrentWorkAndData(true);
        if (!blocked && !closed) {
            messageLabel.setText("Bộ lọc đã thay đổi. Vui lòng nhấn Xem trước.");
        }
    }

    private void resetView() {
        if (closed || blocked) {
            return;
        }
        suppressingFilterEvents = true;
        try {
            householdInput.clear();
            for (CheckBox check : statusChecks.values()) {
                check.setSelected(false);
            }
        } finally {
            suppressingFilterEvents = false;
        }
        invalidateCurrentWorkAndData(true);
        if (!blocked && !closed) {
            messageLabel.setText("Đã đặt lại bộ lọc. Vui lòng nhập phạm vi mới.");
        }
    }

    private void requestPreview() {
        if (closed || blocked || busy.get()) {
            return;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return;
        }

        AgencyReportScope scope = parseScopeOrShowError();
        if (scope == null) {
            return;
        }

        invalidateCurrentWorkAndData(false);
        if (blocked || closed || currentService == null) {
            return;
        }

        long capturedGen = viewGeneration;
        AgencyReportService serviceForCall = currentService;
        setBusy(true);
        messageLabel.setText("Đang tải dữ liệu xem trước...");

        Task<AgencyReportResult<AgencyReportPreview>> task = new Task<>() {
            @Override
            protected AgencyReportResult<AgencyReportPreview> call() {
                return serviceForCall.preview(scope);
            }
        };
        activeTask = task;

        task.setOnSucceeded(event -> {
            if (activeTask == task) {
                activeTask = null;
            }
            setBusy(false);
            if (closed || blocked || capturedGen != viewGeneration || !isLiveAuthorizedSession()) {
                if (!isLiveAuthorizedSession() && !closed) {
                    invalidateOnUnauthorizedSession();
                }
                return;
            }
            handlePreviewResult(task.getValue());
        });

        task.setOnFailed(event -> {
            if (activeTask == task) {
                activeTask = null;
            }
            setBusy(false);
            if (closed || blocked || capturedGen != viewGeneration) {
                return;
            }
            clearPreviewAndViewer();
            messageLabel.setText(formatSafeFailure(Status.SYSTEM_ERROR, Field.SOURCE));
            updateActionStates();
        });

        task.setOnCancelled(event -> {
            if (activeTask == task) {
                activeTask = null;
            }
            setBusy(false);
            updateActionStates();
        });

        startWorker(task, "us017-ui-preview");
    }

    private void handlePreviewResult(AgencyReportResult<AgencyReportPreview> result) {
        if (result == null) {
            clearPreviewAndViewer();
            messageLabel.setText(formatSafeFailure(Status.SYSTEM_ERROR, Field.SOURCE));
            updateActionStates();
            return;
        }
        if (result.status() != Status.SUCCESS) {
            clearPreviewAndViewer();
            messageLabel.setText(formatSafeFailure(result.status(), result.field()));
            if (result.status() == Status.CLEANUP_ERROR) {
                enterBlockedState();
            }
            updateActionStates();
            return;
        }

        AgencyReportPreview preview = result.payload();
        activePreview = preview;
        List<PreviewRowItem> items = new ArrayList<>(preview.rows().size());
        for (AgencyReportRow row : preview.rows()) {
            PreviewRowItem item = new PreviewRowItem(row);
            item.selectedProperty().addListener((obs, oldVal, newVal) -> updateSelectionCountAndActions());
            items.add(item);
        }
        previewTable.setItems(FXCollections.observableArrayList(items));
        previewMetaLabel.setText("Thời điểm: " + AS_OF_FORMAT.format(preview.asOf())
                + " | Số dòng: " + preview.count());

        if (!preview.canConfirm()) {
            messageLabel.setText("Không có cư dân phù hợp (0 bản ghi). Không thể tạo báo cáo.");
        } else {
            messageLabel.setText("Đã tải xem trước. Vui lòng chọn rõ cư dân cần đưa vào báo cáo.");
        }
        updateSelectionCountAndActions();
    }

    private void requestConfirmReport() {
        if (closed || blocked || busy.get() || activePreview == null || !activePreview.canConfirm()) {
            return;
        }
        if (!isLiveAuthorizedSession()) {
            invalidateOnUnauthorizedSession();
            return;
        }

        List<Long> selectedIds = selectedResidentIds();
        if (selectedIds.isEmpty()) {
            messageLabel.setText("Vui lòng chọn ít nhất một cư dân trước khi tạo báo cáo.");
            updateActionStates();
            return;
        }
        if (selectedIds.size() > AgencyReportLimits.MAX_REQUEST_IDS) {
            messageLabel.setText(formatSafeFailure(Status.RESOURCE_LIMIT, Field.SELECTION));
            updateActionStates();
            return;
        }

        AgencyReportRequest request;
        try {
            request = new AgencyReportRequest(activePreview.previewToken(), selectedIds, UUID.randomUUID());
        } catch (IllegalArgumentException invalid) {
            messageLabel.setText(formatSafeFailure(Status.VALIDATION_ERROR, Field.SELECTION));
            return;
        }

        closeActiveDocumentOnly();
        if (blocked || closed || currentService == null) {
            return;
        }
        long capturedGen = viewGeneration;
        AgencyReportService serviceForCall = currentService;
        setBusy(true);
        messageLabel.setText("Đang tạo báo cáo nội bộ...");
        var cancelCleanupFailed = new java.util.concurrent.atomic.AtomicBoolean(false);

        Task<AgencyReportResult<AgencyReportDocument>> task = new Task<>() {
            @Override
            protected AgencyReportResult<AgencyReportDocument> call() {
                AgencyReportResult<AgencyReportDocument> result = serviceForCall.exportResidentsWithScope(request);
                if (isCancelled() && result != null && result.payload() != null) {
                    if (!closeDocumentSafely(result.payload())) {
                        cancelCleanupFailed.set(true);
                        notifyCleanupFailureOnFxThread();
                    }
                }
                return result;
            }
        };
        activeTask = task;

        task.setOnSucceeded(event -> {
            if (activeTask == task) {
                activeTask = null;
            }
            setBusy(false);
            AgencyReportResult<AgencyReportDocument> result = task.getValue();
            if (closed || blocked || capturedGen != viewGeneration || !isLiveAuthorizedSession()) {
                if (result != null && result.payload() != null) {
                    if (!closeDocumentSafely(result.payload())) {
                        enterBlockedState();
                        return;
                    }
                }
                if (!isLiveAuthorizedSession() && !closed) {
                    invalidateOnUnauthorizedSession();
                }
                return;
            }
            handleConfirmResult(result);
        });

        task.setOnFailed(event -> {
            if (activeTask == task) {
                activeTask = null;
            }
            setBusy(false);
            if (closed || blocked || capturedGen != viewGeneration) {
                return;
            }
            internalViewer.clear();
            messageLabel.setText(formatSafeFailure(Status.SYSTEM_ERROR, Field.DOCUMENT));
            updateActionStates();
        });

        task.setOnCancelled(event -> {
            if (activeTask == task) {
                activeTask = null;
            }
            setBusy(false);
            if (cancelCleanupFailed.get() && !blocked) {
                enterBlockedState();
            } else {
                updateActionStates();
            }
        });

        startWorker(task, "us017-ui-confirm");
    }

    private void handleConfirmResult(AgencyReportResult<AgencyReportDocument> result) {
        if (result == null) {
            internalViewer.clear();
            messageLabel.setText(formatSafeFailure(Status.SYSTEM_ERROR, Field.DOCUMENT));
            updateActionStates();
            return;
        }
        if (result.status() != Status.SUCCESS) {
            internalViewer.clear();
            if (result.status() == Status.STALE_PREVIEW) {
                clearPreviewAndViewer();
            }
            messageLabel.setText(formatSafeFailure(result.status(), result.field()));
            if (result.status() == Status.CLEANUP_ERROR) {
                enterBlockedState();
            }
            updateActionStates();
            return;
        }

        AgencyReportDocument doc = result.payload();
        if (!isLiveAuthorizedSession() || closed || blocked) {
            if (!closeDocumentSafely(doc)) {
                enterBlockedState();
                return;
            }
            if (!isLiveAuthorizedSession() && !closed) {
                invalidateOnUnauthorizedSession();
            }
            return;
        }

        activeDocument = doc;
        final boolean[] presented = {false};
        try {
            doc.present(html -> presented[0] = internalViewer.displayHtml(
                    html, doc.count(), doc.asOf(), doc.utf8Bytes()));
        } catch (RuntimeException ex) {
            if (closeActiveDocumentOnly()) {
                messageLabel.setText(formatSafeFailure(Status.SYSTEM_ERROR, Field.DOCUMENT));
                updateActionStates();
            }
            return;
        }

        if (!presented[0]) {
            if (closeActiveDocumentOnly()) {
                messageLabel.setText(formatSafeFailure(Status.INCOMPLETE_DATA, Field.DOCUMENT));
                updateActionStates();
            }
        } else {
            messageLabel.setText("Đã tạo báo cáo nội bộ (" + doc.count() + " cư dân).");
            updateActionStates();
        }
    }

    private AgencyReportScope parseScopeOrShowError() {
        String raw = householdInput.getText();
        if (raw == null || raw.isBlank()) {
            clearPreviewAndViewer();
            messageLabel.setText(formatSafeFailure(Status.VALIDATION_ERROR, Field.SCOPE));
            return null;
        }

        String[] parts = raw.split("[,;\\s]+");
        List<String> households = new ArrayList<>();
        var seenHouseholds = new HashSet<String>();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!AgencyReportLimits.validCode(part, 20) || !seenHouseholds.add(part)) {
                clearPreviewAndViewer();
                messageLabel.setText(formatSafeFailure(Status.VALIDATION_ERROR, Field.SCOPE));
                return null;
            }
            households.add(part);
        }
        if (households.isEmpty()) {
            clearPreviewAndViewer();
            messageLabel.setText(formatSafeFailure(Status.VALIDATION_ERROR, Field.SCOPE));
            return null;
        }

        List<ResidenceStatus> statuses = new ArrayList<>();
        for (Map.Entry<ResidenceStatus, CheckBox> entry : statusChecks.entrySet()) {
            if (entry.getValue().isSelected()) {
                statuses.add(entry.getKey());
            }
        }
        if (statuses.isEmpty()) {
            clearPreviewAndViewer();
            messageLabel.setText(formatSafeFailure(Status.VALIDATION_ERROR, Field.SCOPE));
            return null;
        }

        try {
            return new AgencyReportScope(households, statuses);
        } catch (IllegalArgumentException invalid) {
            clearPreviewAndViewer();
            messageLabel.setText(formatSafeFailure(Status.VALIDATION_ERROR, Field.SCOPE));
            return null;
        }
    }

    private void invalidateCurrentWorkAndData(boolean rotateService) {
        viewGeneration++;
        cancelActiveTask();
        boolean docClosed = closeActiveDocumentOnly();
        clearPreviewAndViewer();
        if (!docClosed || blocked) {
            return;
        }
        if (rotateService && currentService != null) {
            AgencyReportResult<Boolean> closeResult = safeCloseService(currentService);
            if (closeResult.status() == Status.CLEANUP_ERROR) {
                currentService = null;
                enterBlockedState();
                return;
            }
            currentService = Objects.requireNonNull(serviceFactory.get(), "service");
        }
        updateActionStates();
    }

    private boolean closeActiveDocumentOnly() {
        AgencyReportDocument doc = activeDocument;
        activeDocument = null;
        internalViewer.clear();
        if (doc != null && !closeDocumentSafely(doc)) {
            enterBlockedState();
            return false;
        }
        updateActionStates();
        return true;
    }

    private static boolean closeDocumentSafely(AgencyReportDocument doc) {
        try {
            doc.close();
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private void clearPreviewAndViewer() {
        activePreview = null;
        previewTable.getItems().clear();
        previewMetaLabel.setText("Chưa có dữ liệu xem trước.");
        selectionCountLabel.setText("Đã chọn: 0");
        internalViewer.clear();
    }

    private void setAllSelected(boolean selected) {
        if (closed || blocked || activePreview == null || !activePreview.canConfirm()) {
            return;
        }
        for (PreviewRowItem item : previewTable.getItems()) {
            item.selectedProperty().set(selected);
        }
        updateSelectionCountAndActions();
    }

    private List<Long> selectedResidentIds() {
        List<Long> ids = new ArrayList<>();
        for (PreviewRowItem item : previewTable.getItems()) {
            if (item.selectedProperty().get()) {
                ids.add(item.row().residentCode());
            }
        }
        return ids;
    }

    private void updateSelectionCountAndActions() {
        int total = previewTable.getItems().size();
        int selected = 0;
        for (PreviewRowItem item : previewTable.getItems()) {
            if (item.selectedProperty().get()) {
                selected++;
            }
        }
        selectionCountLabel.setText(total == 0 ? "Đã chọn: 0" : "Đã chọn: " + selected + " / " + total);
        updateActionStates();
    }

    private void updateActionStates() {
        boolean disabledAll = closed || blocked;
        boolean running = busy.get();
        boolean canSelect = !disabledAll && !running && activePreview != null && activePreview.canConfirm();
        int selectedCount = 0;
        for (PreviewRowItem item : previewTable.getItems()) {
            if (item.selectedProperty().get()) {
                selectedCount++;
            }
        }

        householdInput.setDisable(disabledAll);
        for (CheckBox check : statusChecks.values()) {
            check.setDisable(disabledAll);
        }
        previewButton.setDisable(disabledAll || running);
        selectAllButton.setDisable(!canSelect);
        clearSelectionButton.setDisable(!canSelect || selectedCount == 0);
        confirmButton.setDisable(!canSelect || selectedCount == 0);
        closeReportButton.setDisable(disabledAll || (activeDocument == null && !internalViewer.hasContent()));
        resetButton.setDisable(disabledAll);
    }

    private void setControlsDisabled(boolean disable) {
        root.setDisable(disable);
    }

    private void setBusy(boolean value) {
        busy.set(value);
        progress.setVisible(value);
        updateActionStates();
    }

    private void notifyCleanupFailureOnFxThread() {
        Runnable block = () -> {
            if (!blocked) {
                enterBlockedState();
            }
        };
        if (Platform.isFxApplicationThread()) {
            block.run();
        } else {
            Platform.runLater(block);
        }
    }

    private void enterBlockedState() {
        blocked = true;
        viewGeneration++;
        cancelActiveTask();
        closeActiveDocumentOnly();
        clearPreviewAndViewer();
        setControlsDisabled(true);
        messageLabel.setText(formatSafeFailure(Status.CLEANUP_ERROR, Field.DOCUMENT));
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
        cancelActiveTask();
        boolean docClosed = closeActiveDocumentOnly();
        clearPreviewAndViewer();
        boolean serviceCleanupFailed = false;
        if (currentService != null) {
            AgencyReportResult<Boolean> closeResult = safeCloseService(currentService);
            currentService = null;
            serviceCleanupFailed = closeResult.status() == Status.CLEANUP_ERROR;
        }
        unsubscribeSession();
        setBusy(false);
        setControlsDisabled(true);
        if (!docClosed || serviceCleanupFailed) {
            blocked = true;
            messageLabel.setText(formatSafeFailure(Status.CLEANUP_ERROR, Field.DOCUMENT));
        } else {
            messageLabel.setText("Phiên đăng nhập đã thay đổi hoặc hết hạn. Dữ liệu báo cáo đã được xóa.");
        }
    }

    private boolean isLiveAuthorizedSession() {
        if (boundAccount == null || boundSessionId <= 0L) {
            return false;
        }
        Account live = SessionContext.currentAccountForSession(boundSessionId).orElse(null);
        return isAuthorizedAccount(live)
                && live.userId() == boundAccount.userId()
                && live.username().equals(boundAccount.username());
    }

    private static boolean isAuthorizedAccount(Account account) {
        return account != null && account.role() == Role.ADMIN;
    }

    private void cancelActiveTask() {
        Task<?> task = activeTask;
        activeTask = null;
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

    private static AgencyReportResult<Boolean> safeCloseService(AgencyReportService service) {
        try {
            AgencyReportResult<Boolean> result = service.close();
            return result == null ? AgencyReportResult.failure(Status.CLEANUP_ERROR, Field.DOCUMENT) : result;
        } catch (RuntimeException ex) {
            return AgencyReportResult.failure(Status.CLEANUP_ERROR, Field.DOCUMENT);
        }
    }

    private static void startWorker(Task<?> task, String name) {
        Thread worker = new Thread(task, name);
        worker.setDaemon(true);
        worker.start();
    }

    private static String formatSafeFailure(Status status, Field field) {
        String code = "agencyReport." + status.name() + " (" + field.name() + ")";
        return switch (status) {
            case VALIDATION_ERROR -> "Dữ liệu đầu vào không hợp lệ [" + code + "].";
            case NOT_FOUND -> "Không tìm thấy hộ gia đình hoặc dữ liệu trong phạm vi [" + code + "].";
            case INCOMPLETE_DATA -> "Dữ liệu nguồn chưa đầy đủ hoặc chưa được xác minh [" + code + "].";
            case STALE_PREVIEW -> "Dữ liệu nguồn đã thay đổi. Vui lòng xem trước lại [" + code + "].";
            case RESOURCE_LIMIT -> "Vượt quá giới hạn tài nguyên cho phép (tối đa 1000 dòng / 4 MiB) [" + code + "].";
            case TIMEOUT -> "Quá thời gian xử lý (30 giây). Vui lòng thử lại [" + code + "].";
            case BUSY -> "Hệ thống đang xử lý tác vụ khác hoặc trùng mã yêu cầu [" + code + "].";
            case AUDIT_ERROR -> "Không thể ghi nhật ký kiểm toán. Báo cáo không được tạo [" + code + "].";
            case IO_ERROR -> "Lỗi đọc dữ liệu hoặc hiển thị nội bộ [" + code + "].";
            case CLEANUP_ERROR -> "Lỗi thu hồi tài liệu tạm. Màn hình đã bị khóa; vui lòng đóng cửa sổ [" + code + "].";
            case UNKNOWN -> "Trạng thái xử lý chưa xác định; không tạo báo cáo [" + code + "].";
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
        cancelActiveTask();
        boolean docClosed = closeActiveDocumentOnly();
        clearPreviewAndViewer();
        boolean serviceCleanupFailed = false;
        if (currentService != null) {
            AgencyReportResult<Boolean> result = safeCloseService(currentService);
            currentService = null;
            serviceCleanupFailed = result.status() == Status.CLEANUP_ERROR;
        }
        if (!docClosed || serviceCleanupFailed) {
            blocked = true;
            messageLabel.setText(formatSafeFailure(Status.CLEANUP_ERROR, Field.DOCUMENT));
        }
        unsubscribeSession();
        setBusy(false);
        setControlsDisabled(true);
    }

    public static final class PreviewRowItem {
        private final AgencyReportRow row;
        private final BooleanProperty selected = new SimpleBooleanProperty(false);

        PreviewRowItem(AgencyReportRow row) {
            this.row = Objects.requireNonNull(row);
        }

        public AgencyReportRow row() {
            return row;
        }

        public BooleanProperty selectedProperty() {
            return selected;
        }
    }
}
