package com.bluemoon.controllers;

import com.bluemoon.models.Account;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;
import com.bluemoon.services.AccessDeniedException;
import com.bluemoon.services.AuthorizationService;
import com.bluemoon.services.FeeRateAnnouncementService;
import com.bluemoon.services.RateAnnouncementExportService;
import com.bluemoon.services.RateAnnouncementFormatter;
import com.bluemoon.services.SessionContext;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/**
 * CR-024 / US-024 read-only JavaFX screen for building-wide fee-rate announcements.
 * ADMIN/ACCOUNTANT can view, preview printable text, and export HTML via {@link RateAnnouncementExportService}.
 * RESIDENT gets read-only list and detail only (no export, no preview button, no fee admin, no household PII).
 * All service and export I/O runs off the FX thread; stale callbacks after selection change, logout,
 * session replacement, or module disposal are suppressed.
 */
public final class RateAnnouncementController {
    @FunctionalInterface
    public interface FileSelector {
        Optional<Path> choose(String suggestedName);
    }

    static final String DENIED = "Bạn không có quyền xem thông báo thay đổi biểu phí.";
    static final String SESSION_INVALIDATED = "Phiên đăng nhập đã thay đổi hoặc hết hạn. Vui lòng đăng nhập lại.";
    static final String EMPTY_STATE = "Chưa có thông báo thay đổi biểu phí nào.";
    static final String LOADING_STATE = "Đang tải danh sách thông báo...";
    static final String SYSTEM_ERROR = "Không thực hiện được. Vui lòng thử lại sau.";
    static final String SUBTITLE_RESIDENT = "Chế độ chỉ đọc — Thông tin biểu phí chung của tòa nhà.";
    static final String SUBTITLE_STAFF = "Xem danh sách, chi tiết và xuất bản in HTML để niêm yết thủ công.";

    private final FeeRateAnnouncementService service;
    private final RateAnnouncementExportService exporter;
    private final AuthorizationService authorization;
    private final Clock clock;
    private final Executor executor;
    private final boolean ownsExecutor;
    private final FileSelector selector;
    private final Account boundAccount;
    private final long boundSessionId;
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper();
    private final Set<Task<?>> tasks = new HashSet<>();
    private final Set<Task<?>> exportTasks = new HashSet<>();
    private final Label tablePlaceholder = new Label(EMPTY_STATE);

    private AutoCloseable sessionSubscription;
    private boolean disposed;
    private boolean sessionInvalidated;
    private boolean updatingSelection;
    private long listRequest;
    private long detailRequest;
    private long exportRequest;
    private FeeRateAnnouncementView currentDetail;

    @FXML private Label roleSubtitleLabel;
    @FXML private ProgressIndicator loadingIndicator;
    @FXML private Button refreshButton;
    @FXML private Button previewHtmlButton;
    @FXML private Button exportHtmlButton;
    @FXML private TableView<FeeRateAnnouncementView> announcementTable;
    @FXML private TableColumn<FeeRateAnnouncementView, String> feeColumn;
    @FXML private TableColumn<FeeRateAnnouncementView, String> oldRateColumn;
    @FXML private TableColumn<FeeRateAnnouncementView, String> newRateColumn;
    @FXML private TableColumn<FeeRateAnnouncementView, String> effectiveDateColumn;
    @FXML private TableColumn<FeeRateAnnouncementView, String> publishedAtColumn;
    @FXML private TableColumn<FeeRateAnnouncementView, String> statusColumn;
    @FXML private VBox detailContent;
    @FXML private Label detailFeeName;
    @FXML private Label detailMethod;
    @FXML private Label detailOldRate;
    @FXML private Label detailNewRate;
    @FXML private Label detailDifference;
    @FXML private Label detailEffectiveDate;
    @FXML private Label detailPublishedAt;
    @FXML private Label detailReason;
    @FXML private Label detailEmptyLabel;
    @FXML private VBox previewSection;
    @FXML private Button closePreviewButton;
    @FXML private TextArea htmlPreviewArea;
    @FXML private Label messageLabel;

    public RateAnnouncementController(FeeRateAnnouncementService service,
                                      RateAnnouncementExportService exporter,
                                      AuthorizationService authorization,
                                      Clock clock,
                                      Supplier<Window> owner) {
        this(service, exporter, authorization, clock, defaultExecutor(), true, name -> choose(owner, name));
    }

    /** Test seam for deterministic executors and file chooser injection. */
    RateAnnouncementController(FeeRateAnnouncementService service,
                               RateAnnouncementExportService exporter,
                               AuthorizationService authorization,
                               Clock clock,
                               Executor executor,
                               boolean ownsExecutor,
                               FileSelector selector) {
        this.service = Objects.requireNonNull(service, "service");
        this.exporter = Objects.requireNonNull(exporter, "exporter");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.ownsExecutor = ownsExecutor;
        this.selector = Objects.requireNonNull(selector, "selector");
        this.boundAccount = SessionContext.getCurrentUser().orElse(null);
        this.boundSessionId = boundAccount == null ? -1L : SessionContext.sessionIdFor(boundAccount);
    }

    public static Parent load(RateAnnouncementController controller) {
        var loader = new FXMLLoader(RateAnnouncementController.class.getResource("/com/bluemoon/views/RateAnnouncementView.fxml"));
        loader.setControllerFactory(type -> controller);
        try {
            return loader.load();
        } catch (IOException failure) {
            controller.dispose();
            throw new UncheckedIOException(failure);
        }
    }

    public ReadOnlyBooleanProperty busyProperty() {
        return busy.getReadOnlyProperty();
    }

    @FXML private void initialize() {
        feeColumn.setCellValueFactory(row -> new SimpleStringProperty(row.getValue().feeTypeName()));
        oldRateColumn.setCellValueFactory(row -> new SimpleStringProperty(RateAnnouncementFormatter.oldRateTableLabel(row.getValue())));
        newRateColumn.setCellValueFactory(row -> new SimpleStringProperty(RateAnnouncementFormatter.formatRate(row.getValue().newRate())));
        effectiveDateColumn.setCellValueFactory(row -> new SimpleStringProperty(RateAnnouncementFormatter.formatDate(row.getValue().effectiveDate())));
        publishedAtColumn.setCellValueFactory(row -> new SimpleStringProperty(RateAnnouncementFormatter.formatPublishedAt(row.getValue().publishedAt())));
        statusColumn.setCellValueFactory(row -> new SimpleStringProperty(
                RateAnnouncementFormatter.effectiveStatus(row.getValue(), announcementTable.getItems(), today())));
        announcementTable.setPlaceholder(tablePlaceholder);

        announcementTable.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> {
            if (updatingSelection || disposed) {
                return;
            }
            if (newValue == null) {
                ++detailRequest;
                clearDetail();
                return;
            }
            loadDetail(newValue.announcementId());
        });

        refreshButton.setOnAction(event -> reload());
        previewHtmlButton.setOnAction(event -> togglePreview());
        exportHtmlButton.setOnAction(event -> exportSelected());
        closePreviewButton.setOnAction(event -> hidePreview());

        sessionSubscription = SessionContext.addListener(this::onSessionChanged);
        clearDetail();
        hidePreview();
        updateControls();

        if (!isSessionValid() || !canView()) {
            deny(DENIED);
            return;
        }
        reload();
    }

    private LocalDate today() {
        return clock.instant().atZone(RateAnnouncementFormatter.BUSINESS_ZONE).toLocalDate();
    }

    private boolean isSessionValid() {
        if (sessionInvalidated || boundAccount == null || boundSessionId <= 0L) {
            return false;
        }
        Optional<Account> live = SessionContext.currentAccountForSession(boundSessionId);
        return live.isPresent()
                && live.get().userId() == boundAccount.userId()
                && live.get().username().equals(boundAccount.username())
                && live.get().role() == boundAccount.role();
    }

    private boolean canView() {
        return authorization.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW);
    }

    private boolean canExport() {
        return isSessionValid() && authorization.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT);
    }

    private void onSessionChanged(Optional<Account> ignored) {
        if (disposed) {
            return;
        }
        Runnable check = () -> {
            if (disposed) {
                return;
            }
            if (!isSessionValid()) {
                handleSessionInvalidated();
            }
        };
        if (Platform.isFxApplicationThread()) {
            check.run();
        } else {
            Platform.runLater(check);
        }
    }

    private void handleSessionInvalidated() {
        if (sessionInvalidated) {
            return;
        }
        sessionInvalidated = true;
        clearForDenied(SESSION_INVALIDATED);
    }

    private void deny(String msg) {
        clearForDenied(msg);
    }

    private void clearForDenied(String msg) {
        ++listRequest;
        ++detailRequest;
        ++exportRequest;
        updatingSelection = true;
        announcementTable.getItems().clear();
        updatingSelection = false;
        clearDetail();
        hidePreview();
        tablePlaceholder.setText(msg);
        message(msg);
        updateControls();
    }

    private void reload() {
        if (disposed) {
            return;
        }
        if (!isSessionValid()) {
            handleSessionInvalidated();
            return;
        }
        if (!canView()) {
            deny(DENIED);
            return;
        }
        long req = ++listRequest;
        ++detailRequest;
        updatingSelection = true;
        announcementTable.getItems().clear();
        updatingSelection = false;
        clearDetail();
        hidePreview();
        tablePlaceholder.setText(LOADING_STATE);
        message("");
        updateControls();

        run(service::listAnnouncements, result -> {
            if (req != listRequest) {
                return;
            }
            if (!result.isSuccess()) {
                tablePlaceholder.setText("Không tải được thông báo biểu phí.");
                message(result.message().isBlank() ? SYSTEM_ERROR : result.message());
                updateControls();
                return;
            }
            List<FeeRateAnnouncementView> rows = result.data().orElse(List.of());
            updatingSelection = true;
            announcementTable.getItems().setAll(rows);
            updatingSelection = false;
            if (rows.isEmpty()) {
                tablePlaceholder.setText(EMPTY_STATE);
                message(EMPTY_STATE);
                updateControls();
                return;
            }
            announcementTable.getSelectionModel().select(0);
            updateControls();
        }, failure -> {
            if (req != listRequest) {
                return;
            }
            tablePlaceholder.setText("Không tải được thông báo biểu phí.");
            failed(failure);
            updateControls();
        });
    }

    private void loadDetail(long announcementId) {
        if (disposed) {
            return;
        }
        if (!isSessionValid()) {
            handleSessionInvalidated();
            return;
        }
        if (!canView()) {
            deny(DENIED);
            return;
        }
        long req = ++detailRequest;
        clearDetail();
        message("");
        updateControls();

        run(() -> service.getAnnouncement(announcementId), result -> {
            if (req != detailRequest) {
                return;
            }
            if (!result.isSuccess() || result.data().isEmpty()) {
                clearDetail();
                message(result.message().isBlank() ? SYSTEM_ERROR : result.message());
                updateControls();
                return;
            }
            showDetail(result.data().get());
            updateControls();
        }, failure -> {
            if (req != detailRequest) {
                return;
            }
            clearDetail();
            failed(failure);
            updateControls();
        });
    }

    private void showDetail(FeeRateAnnouncementView item) {
        currentDetail = item;
        LocalDate now = today();
        String status = RateAnnouncementFormatter.effectiveStatus(item, announcementTable.getItems(), now);
        detailFeeName.setText(item.feeTypeName() + " (" + item.feeTypeCode() + ")");
        detailMethod.setText(RateAnnouncementFormatter.calculationMethodLabel(item.calculationMethod()));
        detailOldRate.setText(RateAnnouncementFormatter.oldRateDetailLabel(item));
        detailNewRate.setText(RateAnnouncementFormatter.formatRateWithUnit(item.newRate(), item.calculationMethod()));
        detailDifference.setText(RateAnnouncementFormatter.differenceLabel(item));
        detailEffectiveDate.setText(RateAnnouncementFormatter.formatDate(item.effectiveDate()) + " — " + status);
        detailPublishedAt.setText(RateAnnouncementFormatter.formatPublishedAt(item.publishedAt()));
        detailReason.setText(RateAnnouncementFormatter.reasonLabel(item));
        if (previewSection.isVisible() && canExport()) {
            htmlPreviewArea.setText(RateAnnouncementFormatter.previewText(item, now));
            detailContent.setVisible(false);
            detailContent.setManaged(false);
            detailEmptyLabel.setVisible(false);
            detailEmptyLabel.setManaged(false);
        } else {
            detailContent.setVisible(true);
            detailContent.setManaged(true);
            detailEmptyLabel.setVisible(false);
            detailEmptyLabel.setManaged(false);
        }
    }

    private void clearDetail() {
        currentDetail = null;
        detailFeeName.setText("");
        detailMethod.setText("");
        detailOldRate.setText("");
        detailNewRate.setText("");
        detailDifference.setText("");
        detailEffectiveDate.setText("");
        detailPublishedAt.setText("");
        detailReason.setText("");
        detailContent.setVisible(false);
        detailContent.setManaged(false);
        detailEmptyLabel.setVisible(true);
        detailEmptyLabel.setManaged(true);
        if (previewSection.isVisible()) {
            htmlPreviewArea.clear();
            return;
        }
        detailContent.setVisible(false);
        detailContent.setManaged(false);
        detailEmptyLabel.setVisible(true);
        detailEmptyLabel.setManaged(true);
    }

    private void togglePreview() {
        if (disposed) {
            return;
        }
        if (!isSessionValid()) {
            handleSessionInvalidated();
            return;
        }
        if (!canExport()) {
            message(DENIED);
            updateControls();
            return;
        }
        if (previewSection.isVisible()) {
            hidePreview();
            return;
        }
        if (currentDetail == null) {
            message("Vui lòng chọn một thông báo để xem trước bản in.");
            return;
        }
        htmlPreviewArea.setText(RateAnnouncementFormatter.previewText(currentDetail, today()));
        detailContent.setVisible(false);
        detailContent.setManaged(false);
        detailEmptyLabel.setVisible(false);
        detailEmptyLabel.setManaged(false);
        previewSection.setVisible(true);
        previewSection.setManaged(true);
    }

    private void hidePreview() {
        htmlPreviewArea.clear();
        previewSection.setVisible(false);
        previewSection.setManaged(false);
        boolean hasDetail = currentDetail != null;
        detailContent.setVisible(hasDetail);
        detailContent.setManaged(hasDetail);
        detailEmptyLabel.setVisible(!hasDetail);
        detailEmptyLabel.setManaged(!hasDetail);
    }

    private void exportSelected() {
        if (disposed || busy.get()) {
            return;
        }
        if (!isSessionValid()) {
            handleSessionInvalidated();
            return;
        }
        if (!canExport()) {
            message(DENIED);
            updateControls();
            return;
        }
        FeeRateAnnouncementView selected = currentDetail;
        if (selected == null) {
            message("Vui lòng chọn một thông báo để xuất bản in.");
            return;
        }
        String suggested = "thong-bao-don-gia-"
                + selected.feeTypeCode().toLowerCase(Locale.ROOT)
                + "-" + selected.effectiveDate() + ".html";
        Optional<Path> path = selector.choose(suggested);
        if (path.isEmpty()) {
            message("Đã hủy xuất bản in.");
            return;
        }
        long req = ++exportRequest;
        Path target = path.get();
        run(() -> exporter.export(selected, target), result -> {
            if (req != exportRequest) {
                return;
            }
            message(result.message().isBlank() ? SYSTEM_ERROR : result.message());
            updateControls();
        }, failure -> {
            if (req != exportRequest) {
                return;
            }
            failed(failure);
            updateControls();
        }, false);
    }

    private void updateControls() {
        boolean valid = isSessionValid();
        boolean view = valid && canView();
        boolean export = valid && canExport();
        boolean hasDetail = currentDetail != null;
        boolean loading = busy.get();

        roleSubtitleLabel.setText(export ? SUBTITLE_STAFF : (view ? SUBTITLE_RESIDENT : ""));
        announcementTable.setDisable(!view);
        refreshButton.setDisable(loading || !view);
        previewHtmlButton.setVisible(export);
        previewHtmlButton.setManaged(export);
        previewHtmlButton.setDisable(loading || !export || !hasDetail);
        exportHtmlButton.setVisible(export);
        exportHtmlButton.setManaged(export);
        exportHtmlButton.setDisable(loading || !export || !hasDetail);
        if (!export) {
            hidePreview();
        }
    }

    private void message(String text) {
        messageLabel.setText(text == null ? "" : text);
    }

    private void loading(boolean value) {
        loadingIndicator.setVisible(value);
        loadingIndicator.setManaged(value);
    }

    private void failed(Throwable failure) {
        if (failure instanceof AccessDeniedException) {
            if (!isSessionValid()) {
                handleSessionInvalidated();
            } else {
                deny(DENIED);
            }
        } else {
            message(SYSTEM_ERROR);
        }
    }

    private <T> void run(Callable<T> call, Consumer<T> onSuccess, Consumer<Throwable> onFailure) {
        run(call, onSuccess, onFailure, true);
    }

    private <T> void run(Callable<T> call, Consumer<T> onSuccess, Consumer<Throwable> onFailure, boolean cancellable) {
        if (disposed) {
            return;
        }
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return call.call();
            }
        };
        tasks.add(task);
        if (!cancellable) {
            exportTasks.add(task);
        }
        busy.set(true);
        loading(true);
        updateControls();
        task.setOnSucceeded(event -> {
            finish(task);
            if (disposed) {
                return;
            }
            if (!isSessionValid()) {
                handleSessionInvalidated();
                return;
            }
            if (!canView()) {
                deny(DENIED);
                return;
            }
            onSuccess.accept(task.getValue());
        });
        task.setOnFailed(event -> {
            finish(task);
            if (disposed) {
                return;
            }
            if (!isSessionValid()) {
                handleSessionInvalidated();
                return;
            }
            onFailure.accept(task.getException());
        });
        task.setOnCancelled(event -> finish(task));
        try {
            executor.execute(task);
        } catch (RejectedExecutionException rejected) {
            finish(task);
            if (!disposed) {
                onFailure.accept(rejected);
            }
        }
    }

    private void finish(Task<?> task) {
        exportTasks.remove(task);
        if (tasks.remove(task)) {
            boolean stillBusy = !tasks.isEmpty();
            busy.set(stillBusy);
            loading(stillBusy);
            if (!disposed) {
                updateControls();
            }
        }
    }

    /** FX thread only, idempotent. Closes SessionContext subscription and drops pending callbacks. */
    public void dispose() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Rate announcement lifecycle requires the JavaFX thread");
        }
        if (disposed) {
            return;
        }
        disposed = true;
        ++listRequest;
        ++detailRequest;
        ++exportRequest;
        if (sessionSubscription != null) {
            try {
                sessionSubscription.close();
            } catch (Exception ignored) {
                // listener cleanup must not break disposal
            }
            sessionSubscription = null;
        }
        for (Task<?> task : List.copyOf(tasks)) {
            if (!exportTasks.contains(task)) {
                task.cancel(true);
            }
        }
        if (ownsExecutor && executor instanceof ExecutorService pool) {
            pool.shutdown();
        }
    }

    private static Executor defaultExecutor() {
        return Executors.newSingleThreadExecutor(job -> {
            var thread = new Thread(job, "rate-announcement-worker");
            thread.setDaemon(true);
            return thread;
        });
    }

    private static Optional<Path> choose(Supplier<Window> owner, String suggestedName) {
        var chooser = new FileChooser();
        chooser.setTitle("Xuất thông báo thay đổi đơn giá");
        chooser.setInitialFileName(suggestedName);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Trang HTML (in được)", "*.html"));
        var file = chooser.showSaveDialog(owner == null ? null : owner.get());
        return Optional.ofNullable(file).map(java.io.File::toPath);
    }
}
