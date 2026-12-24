package com.bluemoon.controllers;

import com.bluemoon.models.Permission;
import com.bluemoon.services.AccessDeniedException;
import com.bluemoon.services.HouseholdImportResult;
import com.bluemoon.services.HouseholdImportRowError;
import com.bluemoon.services.HouseholdImportService;
import com.bluemoon.views.HouseholdNavigator;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * JavaFX UI controller for ADMIN-only household Excel (.xlsx) bulk import (Task 22239).
 *
 * <p>Delegates all Excel parsing, validation, transactions and DAO writes to {@link HouseholdImportService}.
 * All service calls execute off the JavaFX application thread via {@link Task}.
 */
public final class HouseholdImportController {
    private static final String DEFAULT_TEMPLATE_NAME = "bluemoon-household-import-template.xlsx";
    private static final String DENIED_MESSAGE = "Bạn không có quyền thực hiện chức năng này.";
    private static final String SYSTEM_ERROR_MESSAGE = "Lỗi hệ thống, vui lòng thử lại sau.";

    private final HouseholdImportService importService;
    private final HouseholdNavigator navigator;
    private final Consumer<String> onClosed;
    private final Supplier<Optional<Path>> openFileChooser;
    private final Supplier<Optional<Path>> saveTemplateChooser;
    private final Predicate<Path> confirmImport;
    private final Runnable closeWindow;

    @FXML private Label title;
    @FXML private Label selectedFileLabel;
    @FXML private Label message;
    @FXML private Label totalRowsLabel;
    @FXML private Label importedCountLabel;
    @FXML private Label failedCountLabel;
    @FXML private ProgressIndicator progress;
    @FXML private Button templateButton;
    @FXML private Button chooseFileButton;
    @FXML private Button closeButton;
    @FXML private TableView<HouseholdImportRowError> errorsTable;
    @FXML private TableColumn<HouseholdImportRowError, Object> rowColumn;
    @FXML private TableColumn<HouseholdImportRowError, Object> columnColumn;
    @FXML private TableColumn<HouseholdImportRowError, Object> valueColumn;
    @FXML private TableColumn<HouseholdImportRowError, Object> errorColumn;

    private boolean busy;
    private boolean active = true;
    private boolean refreshOnClose;
    private String refreshNotice;
    private Task<?> running;

    public HouseholdImportController(
            HouseholdImportService importService,
            HouseholdNavigator navigator,
            Consumer<String> onClosed,
            Supplier<Window> ownerWindow
    ) {
        this(
                importService,
                navigator,
                onClosed,
                () -> chooseXlsxToOpen(ownerWindow.get()),
                () -> chooseXlsxToSave(ownerWindow.get()),
                path -> showConfirmDialog(ownerWindow.get(), path),
                () -> {
                    Window window = ownerWindow.get();
                    if (window != null) {
                        window.hide();
                    }
                }
        );
    }

    /** Test seam allowing deterministic chooser/confirmation stubs without native OS dialogs. */
    HouseholdImportController(
            HouseholdImportService importService,
            HouseholdNavigator navigator,
            Consumer<String> onClosed,
            Supplier<Optional<Path>> openFileChooser,
            Supplier<Optional<Path>> saveTemplateChooser,
            Predicate<Path> confirmImport,
            Runnable closeWindow
    ) {
        this.importService = Objects.requireNonNull(importService, "importService");
        this.navigator = Objects.requireNonNull(navigator, "navigator");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        this.openFileChooser = Objects.requireNonNull(openFileChooser, "openFileChooser");
        this.saveTemplateChooser = Objects.requireNonNull(saveTemplateChooser, "saveTemplateChooser");
        this.confirmImport = Objects.requireNonNull(confirmImport, "confirmImport");
        this.closeWindow = Objects.requireNonNull(closeWindow, "closeWindow");
    }

    @FXML
    private void initialize() {
        rowColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().rowNumber()));
        columnColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().column()));
        valueColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().value()));
        errorColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().errorMessage()));
        errorsTable.setPlaceholder(new Label("Chưa có lỗi dữ liệu."));
        resetSummary();
        if (!navigator.can(Permission.HOUSEHOLD_CREATE)) {
            denyAccess();
        } else {
            message.setText("Sẵn sàng tải tệp mẫu hoặc chọn tệp .xlsx để nhập.");
        }
    }

    @FXML
    private void downloadTemplate() {
        if (busy || !active) {
            return;
        }
        if (!navigator.can(Permission.HOUSEHOLD_CREATE)) {
            denyAccess();
            return;
        }
        Optional<Path> target = saveTemplateChooser.get();
        if (target == null || target.isEmpty()) {
            message.setText("Đã hủy tải tệp mẫu.");
            return;
        }
        Path destination = target.get();
        execute(() -> importService.writeTemplate(destination), result -> {
            message.setText(result.message());
            if (result.isSuccess()) {
                selectedFileLabel.setText(fileDisplayName(destination));
            }
        });
    }

    @FXML
    private void chooseFile() {
        if (busy || !active) {
            return;
        }
        if (!navigator.can(Permission.HOUSEHOLD_CREATE)) {
            denyAccess();
            return;
        }
        Optional<Path> chosen = openFileChooser.get();
        if (chosen == null || chosen.isEmpty()) {
            message.setText("Đã hủy chọn tệp Excel.");
            return;
        }
        Path file = chosen.get();
        selectedFileLabel.setText(fileDisplayName(file));
        if (!confirmImport.test(file)) {
            message.setText("Đã hủy nhập dữ liệu từ tệp đã chọn.");
            return;
        }
        resetSummary();
        execute(() -> importService.importHouseholds(file), this::applyImportResult);
    }

    @FXML
    private void close() {
        requestClose();
    }

    public boolean requestClose() {
        if (busy) {
            return false;
        }
        String notice = refreshOnClose ? refreshNotice : null;
        deactivate();
        closeWindow.run();
        onClosed.accept(notice);
        return true;
    }

    public void deactivate() {
        active = false;
        if (running != null) {
            running.cancel(true);
            running = null;
        }
        busy = false;
        navigator.busy(false);
        clearData();
    }

    public boolean isBusy() {
        return busy;
    }

    private void applyImportResult(HouseholdImportResult result) {
        message.setText(result.message());
        totalRowsLabel.setText(Integer.toString(result.totalRows()));
        importedCountLabel.setText(Integer.toString(result.importedCount()));
        failedCountLabel.setText(Integer.toString(result.failedCount()));
        errorsTable.getItems().setAll(result.errors());
        if (result.isSuccess() || result.importedCount() > 0) {
            refreshOnClose = true;
            refreshNotice = result.message();
        }
    }

    private void execute(Supplier<HouseholdImportResult> operation, Consumer<HouseholdImportResult> completed) {
        if (busy || !active) {
            return;
        }
        setBusy(true);
        message.setText("Đang xử lý…");
        Task<HouseholdImportResult> task = new Task<>() {
            @Override
            protected HouseholdImportResult call() {
                return operation.get();
            }
        };
        running = task;
        task.setOnSucceeded(event -> {
            if (!active) {
                return;
            }
            running = null;
            setBusy(false);
            HouseholdImportResult result = task.getValue();
            if (result == null) {
                message.setText(SYSTEM_ERROR_MESSAGE);
                return;
            }
            completed.accept(result);
        });
        task.setOnFailed(event -> {
            if (!active) {
                return;
            }
            running = null;
            setBusy(false);
            if (task.getException() instanceof AccessDeniedException) {
                denyAccess();
            } else {
                message.setText(SYSTEM_ERROR_MESSAGE);
            }
        });
        task.setOnCancelled(event -> {
            if (!active) {
                return;
            }
            running = null;
            setBusy(false);
            message.setText("Đã hủy thao tác.");
        });
        Thread worker = new Thread(task, "bluemoon-household-import");
        worker.setDaemon(true);
        worker.start();
    }

    private void setBusy(boolean value) {
        busy = value;
        navigator.busy(value);
        progress.setVisible(value);
        progress.setManaged(value);
        boolean allowActions = !value && navigator.can(Permission.HOUSEHOLD_CREATE);
        templateButton.setDisable(!allowActions);
        chooseFileButton.setDisable(!allowActions);
        closeButton.setDisable(value);
    }

    private void denyAccess() {
        clearData();
        templateButton.setDisable(true);
        chooseFileButton.setDisable(true);
        message.setText(DENIED_MESSAGE);
    }

    private void resetSummary() {
        totalRowsLabel.setText("0");
        importedCountLabel.setText("0");
        failedCountLabel.setText("0");
        errorsTable.getItems().clear();
    }

    private void clearData() {
        resetSummary();
        selectedFileLabel.setText("Chưa chọn tệp");
    }

    private static String fileDisplayName(Path path) {
        Path fileName = path.getFileName();
        return fileName == null ? path.toString() : fileName.toString();
    }

    private static Optional<Path> chooseXlsxToOpen(Window owner) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Chọn tệp Excel hộ gia đình (.xlsx)");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel Workbook (*.xlsx)", "*.xlsx"));
        File file = chooser.showOpenDialog(owner);
        return file == null ? Optional.empty() : Optional.of(file.toPath());
    }

    private static Optional<Path> chooseXlsxToSave(Window owner) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Lưu tệp mẫu nhập Excel (.xlsx)");
        chooser.setInitialFileName(DEFAULT_TEMPLATE_NAME);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel Workbook (*.xlsx)", "*.xlsx"));
        File file = chooser.showSaveDialog(owner);
        return file == null ? Optional.empty() : Optional.of(file.toPath());
    }

    private static boolean showConfirmDialog(Window owner, Path file) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        if (owner != null) {
            alert.initOwner(owner);
        }
        alert.setTitle("Xác nhận nhập dữ liệu Excel");
        alert.setHeaderText("Bắt đầu nhập dữ liệu hộ gia đình?");
        String sizeText = "";
        try {
            if (Files.exists(file)) {
                sizeText = " (" + Files.size(file) + " bytes)";
            }
        } catch (IOException ignored) {
            sizeText = "";
        }
        alert.setContentText("Tệp: " + fileDisplayName(file) + sizeText
                + "\nDữ liệu sẽ được kiểm tra và xử lý bởi hệ thống ở chế độ nền.");
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }
}
