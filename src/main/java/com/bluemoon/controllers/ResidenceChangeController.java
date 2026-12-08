package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * US-004 UI (WBS 2.1.2.2.2): pick a resident of one household, see their residence history, record an event.
 * UI only: the ResidenceService decides transitions, dates, head replacement and atomicity; the UI shows
 * its message/fieldErrors and keeps the input. No repository, SQL or production mock is created here.
 */
public final class ResidenceChangeController implements AutoCloseable {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("Asia/Bangkok"));
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final ResidenceService residence;
    private final ResidentService residents;
    private final String maHo;
    private final Consumer<Boolean> busyChanged;
    private final AuthorizationService authorization = new RoleBasedAuthorizationService(null);

    private final VBox root = new VBox(14);
    private final ListView<Resident> members = new ListView<>();
    private final TableView<ResidenceChange> history = new TableView<>();
    private final Label current = new Label(), status = new Label(), message = new Label(), correction = new Label();
    private final Label correctionDetail = new Label();
    private final Label historyEmpty = new Label("Chọn một cư dân để xem lịch sử biến động.");
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final Button reload = new Button("Tải lại"), retry = new Button("Thử lại"), submit = new Button("Ghi nhận biến động");
    private final ComboBox<ResidenceEventType> event = new ComboBox<>();
    private final DatePicker date = new DatePicker();
    private final TextField target = new TextField(), note = new TextField();
    private final ComboBox<ResidenceStatus> newStatus = new ComboBox<>();
    private final ComboBox<Resident> replacement = new ComboBox<>();
    private final GridPane form = new GridPane();
    private final Map<String, Label> errors = new LinkedHashMap<>();
    private ResidenceHistory loaded;
    private String notice; // success message kept across the reload that follows a save
    private Runnable lastLoad;
    private Alert confirmation;
    private Task<?> task;
    private boolean busy, closed;

    public ResidenceChangeController(ResidenceService residence, ResidentService residents, String maHo,
                                     Consumer<Boolean> busyChanged) {
        this.residence = Objects.requireNonNull(residence);
        this.residents = Objects.requireNonNull(residents);
        this.maHo = Objects.requireNonNull(maHo);
        this.busyChanged = Objects.requireNonNull(busyChanged);
        build();
        loadMembers(null);
    }

    public Parent view() { return root; }

    private void build() {
        root.getStyleClass().add("residence-change");
        root.setPadding(new Insets(4));
        var title = new Label("Biến động cư trú — Hộ " + maHo);
        title.getStyleClass().add("bm-page-title");
        reload.setId("residenceReload");
        reload.setOnAction(e -> loadMembers(selected()));
        spinner.setId("residenceSpinner"); spinner.setPrefSize(22, 22); spinner.setVisible(false);
        var header = new HBox(12, title, spacer(), spinner, reload);
        header.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        members.setId("residenceMembers");
        members.setPlaceholder(new Label("Hộ chưa có nhân khẩu."));
        members.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(Resident r, boolean empty) {
                super.updateItem(r, empty);
                setText(empty || r == null ? null : r.hoTen() + (r.isHead() ? " (chủ hộ)" : "") + " · #" + r.maNhanKhau());
            }
        });
        members.getSelectionModel().selectedItemProperty().addListener((o, old, now) -> { if (now != null && !busy) loadHistory(now); });
        members.setPrefWidth(280);
        var left = new VBox(8, section("Cư dân của hộ"), members);
        VBox.setVgrow(members, Priority.ALWAYS);

        history.setId("residenceHistory");
        history.setPlaceholder(historyEmpty);
        historyEmpty.setWrapText(true);
        column("Ngày hiệu lực", c -> DAY.format(c.ngayHieuLuc()));
        column("Sự kiện", this::eventText);
        column("Trạng thái", c -> (c.trangThaiTruoc() == null ? "—" : c.trangThaiTruoc().label()) + " → " + c.trangThaiSau().label());
        column("Hộ", c -> c.maHoNguon() == null && c.maHoDich() == null ? "—"
                : Objects.toString(c.maHoNguon(), "—") + " → " + Objects.toString(c.maHoDich(), "—"));
        column("Ghi chú", c -> Objects.toString(c.ghiChu(), ""));
        column("Ghi nhận", c -> TIME.format(c.recordedAt()) + " · " + Objects.toString(c.recordedBy(), ""));
        history.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        history.setPrefHeight(230); history.setMinHeight(190);
        history.getSelectionModel().selectedItemProperty().addListener((o, old, now) -> {
            correctionDetail.setText(now == null ? "" : correctionDetail(now));
            refreshForm();
        });
        current.setId("residenceCurrentStatus");
        correctionDetail.setId("residenceCorrectionDetail"); correctionDetail.setWrapText(true);
        correctionDetail.managedProperty().bind(correctionDetail.textProperty().isNotEmpty());

        event.setId("residenceEvent"); date.setId("residenceDate"); target.setId("residenceTarget");
        newStatus.setId("residenceNewStatus"); replacement.setId("residenceReplacement"); note.setId("residenceNote");
        correction.setId("residenceCorrection"); correction.setWrapText(true);
        newStatus.getItems().setAll(ResidenceStatus.THUONG_TRU, ResidenceStatus.TAM_TRU);
        replacement.setConverter(new javafx.util.StringConverter<>() {
            public String toString(Resident r) { return r == null ? "" : r.hoTen() + " · #" + r.maNhanKhau(); }
            public Resident fromString(String s) { return null; }
        });
        date.setPromptText("dd/mm/yyyy"); target.setPromptText("Mã hộ đích");
        date.setConverter(new javafx.util.StringConverter<>() {
            public String toString(java.time.LocalDate d) { return d == null ? "" : DAY.format(d); }
            public java.time.LocalDate fromString(String s) {
                try { return s == null || s.isBlank() ? null : java.time.LocalDate.parse(s.trim(), DAY); }
                catch (java.time.format.DateTimeParseException invalid) { return null; }
            }
        });
        for (var control : List.<Region>of(event, date, target, newStatus, replacement, note)) { control.setMaxWidth(Double.MAX_VALUE); }
        event.setOnAction(e -> refreshForm());
        form.setHgap(12); form.setVgap(4);
        var labels = new ColumnConstraints(); labels.setMinWidth(170);
        var inputs = new ColumnConstraints(); inputs.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().addAll(labels, inputs);
        row("loai_su_kien", "Loại sự kiện", event, 0);
        row("ngay_hieu_luc", "Ngày hiệu lực", date, 2);
        row("ma_ho_dich", "Hộ chuyển đến", target, 4);
        row("trang_thai_moi", "Trạng thái khi chuyển đến", newStatus, 6);
        row("ma_chu_ho_moi", "Chủ hộ thay thế", replacement, 8);
        row("dinh_chinh", "Sự kiện được đính chính", correction, 10);
        row("ghi_chu", "Ghi chú", note, 12);
        submit.setId("recordResidenceChange"); submit.getStyleClass().add("primary-button");
        submit.setOnAction(e -> confirm());
        message.setId("residenceFormMessage"); message.setWrapText(true);
        var right = new VBox(8, section("Lịch sử biến động"), current, history, correctionDetail, section("Ghi nhận biến động mới"), form,
                new HBox(12, submit, message));
        HBox.setHgrow(right, Priority.ALWAYS);

        status.setId("residenceStatus"); status.setWrapText(true);
        retry.setId("residenceRetry"); retry.setVisible(false); retry.managedProperty().bind(retry.visibleProperty());
        retry.setOnAction(e -> { if (lastLoad != null) lastLoad.run(); });
        root.getChildren().addAll(header, new HBox(18, left, right), new HBox(10, status, retry));
        refreshForm();
    }

    private static Region spacer() { var r = new Region(); HBox.setHgrow(r, Priority.ALWAYS); return r; }

    private static Label section(String text) { var l = new Label(text); l.getStyleClass().add("bm-step-title"); return l; }

    private void column(String title, Function<ResidenceChange, Object> value) {
        var column = new TableColumn<ResidenceChange, Object>(title);
        column.setCellValueFactory(row -> new ReadOnlyObjectWrapper<>(value.apply(row.getValue())));
        history.getColumns().add(column);
    }

    private void row(String key, String title, Node input, int index) {
        var error = new Label(); error.setId("residenceError_" + key); error.setWrapText(true);
        error.getStyleClass().add("field-error"); error.setStyle("-fx-text-fill: #B42318;");
        error.managedProperty().bind(error.textProperty().isNotEmpty()); // empty errors take no space
        errors.put(key, error);
        form.add(new Label(title), 0, index); form.add(input, 1, index); form.add(error, 1, index + 1);
    }

    private Resident selected() { return members.getSelectionModel().getSelectedItem(); }

    /**
     * A row with correctsEventId is a correction (AC08/AC10): it carries the corrected values and links the
     * original, which stays unchanged and is marked as corrected.
     */
    private String eventText(ResidenceChange c) {
        var text = c.loaiSuKien().label();
        if (c.correctsEventId() != null) {
            text = "Đính chính #" + c.correctsEventId() + (c.loaiSuKien() == ResidenceEventType.DINH_CHINH ? "" : ": " + text);
        }
        var by = loaded == null ? List.<Long>of() : loaded.events().stream()
                .filter(o -> Objects.equals(o.correctsEventId(), c.id())).map(ResidenceChange::id).toList();
        return by.isEmpty() ? text : text + " (đã đính chính bởi #" + by.get(0) + ")";
    }

    /** Before/after of a selected correction row; empty for any other row. */
    private String correctionDetail(ResidenceChange c) {
        if (c.correctsEventId() == null || loaded == null) return "";
        var original = loaded.events().stream().filter(o -> o.id() == c.correctsEventId()).findFirst();
        return "Trước (#" + c.correctsEventId() + "): " + original.map(this::describe).orElse("không có trong lịch sử đã tải")
                + "\nSau (#" + c.id() + "): " + describe(c);
    }

    private String describe(ResidenceChange c) {
        return c.loaiSuKien().label() + " · " + DAY.format(c.ngayHieuLuc()) + " · hộ "
                + Objects.toString(c.maHoNguon(), "—") + " → " + Objects.toString(c.maHoDich(), "—")
                + (c.ghiChu() == null || c.ghiChu().isBlank() ? "" : " · lý do: " + c.ghiChu());
    }

    // ---- loading -------------------------------------------------------------------------------------------

    private void loadMembers(Resident keep) {
        lastLoad = () -> loadMembers(keep);
        run(() -> residents.getHousehold(maHo), result -> {
            members.getItems().clear();
            if (!result.isSuccess()) { fail(result.message()); return; }
            status.setText(result.message());
            members.getItems().setAll(result.data().orElseThrow().members());
            var again = keep == null ? null : members.getItems().stream()
                    .filter(r -> r.maNhanKhau() == keep.maNhanKhau()).findFirst().orElse(null);
            if (again != null) { members.getSelectionModel().select(again); } // listener loads the history
            else {
                clearHistory(keep == null ? "Chọn một cư dân để xem lịch sử biến động."
                        : "Cư dân đã chuyển khỏi hộ " + maHo + ".");
                if (notice != null) { status.setText(notice); notice = null; }
            }
        });
    }

    private void loadHistory(Resident resident) {
        lastLoad = () -> loadHistory(resident);
        clearHistory("Đang tải lịch sử…");
        run(() -> residence.history(resident.maNhanKhau()), result -> {
            if (result.status() == ResidentResult.Status.VALIDATION_ERROR) { // contract #38: no BQT-confirmed BASELINE yet
                current.setText("Lịch sử chưa xác minh: " + result.message());
                historyEmpty.setText("Chưa có mốc BASELINE do BQT xác nhận; không ghi biến động được cho cư dân này.");
                status.setText(notice != null ? notice : result.message());
                notice = null;
                return;
            }
            if (!result.isSuccess()) { fail(result.message()); historyEmpty.setText(result.message()); return; }
            loaded = result.data().orElseThrow();
            status.setText(notice != null ? notice : result.message());
            notice = null;
            var events = loaded.events();
            var oldest = events.isEmpty() ? null : events.get(events.size() - 1);
            current.setText("Trạng thái hiện tại: " + loaded.trangThaiHienTai().label()
                    + (oldest != null && oldest.loaiSuKien() == ResidenceEventType.BASELINE
                    ? " · đã xác minh từ mốc BQT " + DAY.format(oldest.ngayHieuLuc()) : ""));
            history.getItems().setAll(loaded.events());
            historyEmpty.setText("Chưa có biến động nào được ghi nhận.");
            event.getItems().setAll(loaded.trangThaiHienTai().allowedEvents());
            replacement.getItems().setAll(members.getItems().stream()
                    .filter(r -> r.maNhanKhau() != resident.maNhanKhau()).toList());
            refreshForm();
        });
    }

    private void clearHistory(String placeholder) {
        loaded = null;
        history.getItems().clear(); historyEmpty.setText(placeholder); current.setText(""); correctionDetail.setText("");
        event.getItems().clear(); replacement.getItems().clear();
        clearForm();
    }

    private void clearForm() {
        event.setValue(null); date.setValue(null); target.clear(); newStatus.setValue(null);
        replacement.setValue(null); note.clear(); message.setText("");
        errors.values().forEach(l -> l.setText(""));
        refreshForm();
    }

    // ---- form ----------------------------------------------------------------------------------------------

    private void refreshForm() {
        boolean canRecord = authorization.canAccess(Permission.RESIDENT_PROFILE_UPDATE);
        var type = event.getValue();
        boolean ready = !busy && loaded != null && canRecord;
        form.setDisable(!ready);
        submit.setDisable(!ready || type == null || loaded.trangThaiHienTai().allowedEvents().isEmpty());
        target.setDisable(type == null || !type.needsTargetHousehold());
        newStatus.setDisable(type != ResidenceEventType.CHUYEN_DEN);
        replacement.setDisable(type == null || !type.headLeaves() || loaded == null || !loaded.resident().isHead());
        var picked = history.getSelectionModel().getSelectedItem();
        correction.setText(type != ResidenceEventType.DINH_CHINH ? "—"
                : picked == null ? "Chọn dòng cần đính chính trong bảng lịch sử."
                : "#" + picked.id() + " · " + picked.loaiSuKien().label() + " · " + picked.ngayHieuLuc());
        members.setDisable(busy);
        reload.setDisable(busy);
        if (loaded != null && !canRecord) { message.setText("Chỉ ADMIN được ghi nhận biến động cư trú."); }
    }

    private ResidenceChangeForm readForm() {
        var type = event.getValue();
        var picked = history.getSelectionModel().getSelectedItem();
        return new ResidenceChangeForm(loaded.resident().maNhanKhau(), type,
                date.getValue() == null ? "" : date.getValue().toString(),
                target.isDisabled() ? null : target.getText(),
                newStatus.isDisabled() ? null : newStatus.getValue(),
                replacement.isDisabled() || replacement.getValue() == null ? null : replacement.getValue().maNhanKhau(),
                type == ResidenceEventType.DINH_CHINH && picked != null ? picked.id() : null,
                note.getText());
    }

    private void confirm() {
        if (closed || busy || loaded == null || event.getValue() == null) return;
        if (!authorization.canAccess(Permission.RESIDENT_PROFILE_UPDATE)) { refreshForm(); return; }
        errors.values().forEach(l -> l.setText(""));
        var dateError = dateError(date.getValue());
        if (dateError != null) { errors.get("ngay_hieu_luc").setText(dateError); return; }
        var payload = readForm();
        var text = "Ghi nhận \"" + payload.loaiSuKien().label() + "\" cho " + loaded.resident().hoTen()
                + (payload.ngayHieuLuc().isEmpty() ? "" : ", hiệu lực " + DAY.format(date.getValue()))
                + "?\nLịch sử không thể xóa; nếu sai cần ghi sự kiện đính chính.";
        confirmation = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        confirmation.setHeaderText(null); confirmation.setTitle("Xác nhận biến động cư trú");
        if (root.getScene() != null) confirmation.initOwner(root.getScene().getWindow());
        confirmation.setOnHidden(e -> {
            var answer = confirmation.getResult(); confirmation = null;
            if (!closed && answer == ButtonType.OK) submit(payload);
        });
        confirmation.show();
    }

    /**
     * US-004-S2-AC03 shown before sending, for every event type including DINH_CHINH: not after today
     * (Asia/Bangkok), not before the latest event. What a correction may change is not specified yet, so the UI
     * grants it no exception; the Service still decides.
     */
    private String dateError(LocalDate day) {
        if (day == null) return null; // missing date: the Service reports it as a field error
        if (day.isAfter(LocalDate.now(ZoneId.of("Asia/Bangkok")))) return "Ngày hiệu lực không được sau hôm nay.";
        return loaded.events().stream().map(ResidenceChange::ngayHieuLuc).max(Comparator.naturalOrder())
                .filter(day::isBefore)
                .map(last -> "Ngày hiệu lực không được trước sự kiện cuối (" + DAY.format(last) + ").")
                .orElse(null);
    }

    private void submit(ResidenceChangeForm payload) {
        errors.values().forEach(l -> l.setText(""));
        var who = loaded.resident();
        run(() -> residence.record(payload), result -> {
            message.setText(result.message());
            if (!result.isSuccess()) {
                result.fieldErrors().forEach((key, text) -> { if (errors.containsKey(key)) errors.get(key).setText(text); });
                refreshForm();
                return;
            }
            notice = result.message();
            clearForm();
            loadMembers(who); // the resident may have left this household (CHUYEN_HO / CHUYEN_DI)
        });
    }

    // ---- async plumbing ------------------------------------------------------------------------------------

    private <T> void run(Supplier<ResidentResult<T>> operation, Consumer<ResidentResult<T>> completed) {
        if (closed || busy) return;
        setBusy(true);
        status.setText("Đang tải/xử lý…");
        retry.setVisible(false);
        Task<ResidentResult<T>> next = new Task<>() { @Override protected ResidentResult<T> call() { return operation.get(); } };
        task = next;
        next.setOnSucceeded(e -> {
            if (closed) return;
            setBusy(false);
            if (next.getValue() == null) fail(null); else completed.accept(next.getValue());
        });
        next.setOnFailed(e -> {
            if (closed) return;
            setBusy(false);
            if (next.getException() instanceof AccessDeniedException denied) { status.setText(denied.getMessage()); historyEmpty.setText(denied.getMessage()); retry.setVisible(false); }
            else fail(null);
        });
        var worker = new Thread(next, "residence-ui-worker");
        worker.setDaemon(true);
        worker.start();
    }

    private void setBusy(boolean value) {
        busy = value;
        spinner.setVisible(value);
        refreshForm();
        busyChanged.accept(!closed && value);
    }

    private void fail(String text) {
        status.setText(text != null ? text : "Không tải/xử lý được. Vui lòng thử lại hoặc kiểm tra quyền truy cập.");
        retry.setVisible(lastLoad != null);
    }

    @Override public void close() {
        if (closed) return;
        closed = true; busy = false;
        if (task != null) task.cancel(true);
        if (confirmation != null) { confirmation.setOnHidden(null); confirmation.close(); confirmation = null; }
        members.getItems().clear(); history.getItems().clear();
        busyChanged.accept(false);
    }
}
