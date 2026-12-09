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
 * Contract: #38 + docs/design/s2-us004-completion-contract.md (#48). DINH_CHINH goes through correct() with the
 * S2-004-01 allowlist, a new person through register() (one transaction), and the verification banner comes
 * from verification(id): a synthetic test BASELINE is never shown as a BQT verification.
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
    private final Label correctionDetail = new Label(), verification = new Label();
    private final Button register = new Button("Đăng ký cư dân mới…");
    private final ComboBox<ResidenceEventType> correctedType = new ComboBox<>();
    private final TextField source = new TextField();
    private volatile ResidentResult<ResidenceVerification> verified; // read with the history it was loaded with
    private Dialog<ButtonType> registration;
    private Button registrationSave;
    private Dialog<ButtonType> reconcile;
    private Button reconcileSave;
    private Runnable reconcileCheck;
    private boolean reconcileLocked;
    private javafx.event.EventHandler<javafx.event.ActionEvent> reconcileSubmit;
    private final Label reconcileMessage = new Label();
    private final Label historyEmpty = new Label("Chọn một cư dân để xem lịch sử biến động.");
    private final ProgressIndicator spinner = new ProgressIndicator();
    private final Button reload = new Button("Tải lại"), retry = new Button("Thử lại"), submit = new Button("Ghi nhận biến động");
    private final ComboBox<ResidenceEventType> event = new ComboBox<>();
    private final DatePicker date = new DatePicker();
    private final TextField target = new TextField(), note = new TextField();
    private final ComboBox<ResidenceStatus> newStatus = new ComboBox<>();
    private final ComboBox<Resident> replacement = new ComboBox<>();
    private final Label candidatesHint = new Label();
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

    /** Banner from verification(id) (AC12): only VERIFIED_BQT is called a BQT verification. */
    private static String verificationText(ResidentResult<ResidenceVerification> v) {
        if (v == null || !v.isSuccess()) return "Chưa xác minh: " + (v == null ? "không đọc được trạng thái xác minh." : v.message());
        var data = v.data().orElseThrow();
        return switch (data.status()) {
            case VERIFIED_BQT -> "Đã xác minh: mốc BASELINE có chứng cứ BQT (" + Objects.toString(data.evidenceReference(), "") + ").";
            case SYNTHETIC_TEST_ONLY -> "Dữ liệu MÔ PHỎNG, chỉ dùng kiểm thử: KHÔNG phải xác minh BQT.";
            case UNVERIFIED -> "Chưa xác minh: chưa có chứng cứ BQT hợp lệ cho mốc BASELINE.";
            case NOT_REQUIRED_NEW_RESIDENT -> "Cư dân mới, đăng ký bằng sự kiện ban đầu: không cần mốc BQT.";
        };
    }

    /** Only VERIFIED_BQT / NOT_REQUIRED_NEW_RESIDENT look normal; synthetic and unverified stand out as warnings. */
    private void showVerification() {
        var v = verified;
        verification.setText(verificationText(v));
        boolean trusted = v != null && v.isSuccess() && (v.data().orElseThrow().status() == ResidenceVerificationStatus.VERIFIED_BQT
                || v.data().orElseThrow().status() == ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT);
        verification.setStyle(trusted ? "-fx-text-fill: #067647;" : "-fx-text-fill: #B54708; -fx-font-weight: bold;");
    }

    /** Starts a correction from the original row; the ADMIN changes only allowlisted fields (S2-004-01). */
    private void prefillCorrection(ResidenceChange original) {
        correctedType.setValue(correctedType.getItems().contains(original.loaiSuKien()) ? original.loaiSuKien() : null);
        date.setValue(original.ngayHieuLuc());
        source.setText(Objects.toString(original.maHoNguon(), ""));
        target.setText(Objects.toString(original.maHoDich(), ""));
    }

    public Parent view() { return root; }

    private void build() {
        root.getStyleClass().add("residence-change");
        root.setPadding(new Insets(4));
        var title = new Label("Biến động cư trú — Hộ " + maHo);
        title.getStyleClass().add("bm-page-title");
        reload.setId("residenceReload");
        reload.setOnAction(e -> loadMembers(selected() == null ? null : selected().maNhanKhau()));
        register.setId("residenceRegister");
        register.setOnAction(e -> showRegistration());
        spinner.setId("residenceSpinner"); spinner.setPrefSize(22, 22); spinner.setVisible(false);
        var header = new HBox(12, title, spacer(), spinner, register, reload);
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
            if (now != null && event.getValue() == ResidenceEventType.DINH_CHINH) prefillCorrection(now);
            refreshForm();
        });
        current.setId("residenceCurrentStatus");
        verification.setId("residenceVerification"); verification.setWrapText(true);
        verification.managedProperty().bind(verification.textProperty().isNotEmpty());
        correctionDetail.setId("residenceCorrectionDetail"); correctionDetail.setWrapText(true);
        correctionDetail.managedProperty().bind(correctionDetail.textProperty().isNotEmpty());

        event.setId("residenceEvent"); date.setId("residenceDate"); target.setId("residenceTarget");
        correctedType.setId("residenceCorrectedType"); source.setId("residenceSource"); source.setPromptText("Mã hộ nguồn");
        correctedType.getItems().setAll(Arrays.stream(ResidenceEventType.values())
                .filter(t -> t != ResidenceEventType.BASELINE && t != ResidenceEventType.DINH_CHINH).toList());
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
        for (var control : List.<Region>of(event, date, target, newStatus, replacement, note, correctedType, source)) { control.setMaxWidth(Double.MAX_VALUE); }
        event.setOnAction(e -> {
            var picked = history.getSelectionModel().getSelectedItem();
            if (event.getValue() == ResidenceEventType.DINH_CHINH && picked != null) prefillCorrection(picked);
            refreshForm();
        });
        event.valueProperty().addListener((o, a, b) -> loadCandidates());
        date.valueProperty().addListener((o, a, b) -> loadCandidates());
        candidatesHint.setId("residenceCandidatesHint"); candidatesHint.setWrapText(true); candidatesHint.setStyle("-fx-text-fill: #B54708;");
        candidatesHint.managedProperty().bind(candidatesHint.textProperty().isNotEmpty());
        form.setHgap(12); form.setVgap(4);
        var labels = new ColumnConstraints(); labels.setMinWidth(170);
        var inputs = new ColumnConstraints(); inputs.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().addAll(labels, inputs);
        row("loai_su_kien", "Loại sự kiện", event, 0);
        row("dinh_chinh", "Sự kiện được đính chính", correction, 2);
        row("loai_dung", "Loại biến động đúng", correctedType, 4);
        row("ngay_hieu_luc", "Ngày hiệu lực", date, 6);
        row("ma_ho_nguon", "Hộ nguồn", source, 8);
        row("ma_ho_dich", "Hộ chuyển đến / hộ đích", target, 10);
        row("trang_thai_moi", "Trạng thái khi chuyển đến", newStatus, 12);
        row("ma_chu_ho_moi", "Chủ hộ thay thế", new VBox(2, replacement, candidatesHint), 14);
        row("ghi_chu", "Ghi chú / lý do", note, 16);
        submit.setId("recordResidenceChange"); submit.getStyleClass().add("primary-button");
        submit.setOnAction(e -> confirm());
        message.setId("residenceFormMessage"); message.setWrapText(true);
        var right = new VBox(8, section("Lịch sử biến động"), current, verification, history, correctionDetail, section("Ghi nhận biến động mới"), form,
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
        // The BASELINE row only marks the migration point; whether it is BQT-verified is the banner's job (AC12).
        var text = c.loaiSuKien() == ResidenceEventType.BASELINE ? "Mốc BASELINE (migration)" : c.loaiSuKien().label();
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

    private void loadMembers(Long keep) {
        lastLoad = () -> loadMembers(keep);
        run(() -> residents.getHousehold(maHo), result -> {
            members.getItems().clear();
            if (!result.isSuccess()) { fail(result.message()); return; }
            status.setText(result.message());
            members.getItems().setAll(result.data().orElseThrow().members());
            var again = keep == null ? null : members.getItems().stream()
                    .filter(r -> r.maNhanKhau() == keep).findFirst().orElse(null);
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
        run(() -> {
            var result = residence.history(resident.maNhanKhau());
            verified = residence.verification(resident.maNhanKhau());
            return result;
        }, result -> {
            if (result.fieldErrors().containsKey("baseline")) { // contract #38/#48: missing or untrusted BASELINE
                current.setText("Lịch sử chưa xác minh: " + result.fieldErrors().get("baseline"));
                showVerification();
                historyEmpty.setText("Thiếu mốc BASELINE có chứng cứ; không ghi biến động được cho cư dân này.");
                status.setText(notice != null ? notice : result.message());
                notice = null;
                return;
            }
            if (!result.isSuccess()) { // other validation errors are not "unverified" and retrying will not help
                if (result.status() == ResidentResult.Status.SYSTEM_ERROR) fail(result.message()); else status.setText(result.message());
                historyEmpty.setText(result.message());
                return;
            }
            loaded = result.data().orElseThrow();
            status.setText(notice != null ? notice : result.message());
            notice = null;
            current.setText("Trạng thái hiện tại: " + loaded.trangThaiHienTai().label());
            showVerification();
            history.getItems().setAll(loaded.events());
            historyEmpty.setText("Chưa có biến động nào được ghi nhận.");
            event.getItems().setAll(loaded.trangThaiHienTai().allowedEvents());
            refreshForm(); // the replacement list comes from headCandidates() once event and date are chosen (AC14)
        });
    }

    private void clearHistory(String placeholder) {
        loaded = null;
        history.getItems().clear(); historyEmpty.setText(placeholder); current.setText(""); correctionDetail.setText(""); verification.setText("");
        event.getItems().clear(); replacement.getItems().clear();
        clearForm();
    }

    private void clearForm() {
        event.setValue(null); date.setValue(null); target.clear(); newStatus.setValue(null); correctedType.setValue(null); source.clear();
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
        boolean correcting = type == ResidenceEventType.DINH_CHINH;
        correctedType.setDisable(!correcting);
        source.setDisable(!correcting);
        target.setDisable(type == null || !(correcting || type.needsTargetHousehold()));
        newStatus.setDisable(type != ResidenceEventType.CHUYEN_DEN);
        replacement.setDisable(type == null || correcting || !type.headLeaves() || loaded == null || !loaded.resident().isHead());
        var picked = history.getSelectionModel().getSelectedItem();
        correction.setText(type != ResidenceEventType.DINH_CHINH ? "—"
                : picked == null ? "Chọn dòng cần đính chính trong bảng lịch sử."
                : "#" + picked.id() + " · " + picked.loaiSuKien().label() + " · " + picked.ngayHieuLuc());
        members.setDisable(busy);
        reload.setDisable(busy);
        register.setDisable(busy || !authorization.canAccess(Permission.RESIDENT_PROFILE_CREATE));
        if (registrationSave != null) registrationSave.setDisable(busy);
        if (reconcileCheck != null) reconcileCheck.run();
        if (loaded != null && !canRecord) { message.setText("Chỉ ADMIN được ghi nhận biến động cư trú."); }
    }

    /**
     * AC14, record path: only Service headCandidates() are offered, never preselected, reloaded whenever the event or
     * date changes. The list is advisory: record() rechecks eligibility and versions under locks.
     */
    private void loadCandidates() {
        replacement.setValue(null);
        replacement.getItems().clear();
        candidatesHint.setText("");
        var type = event.getValue();
        var day = date.getValue();
        if (busy || loaded == null || type == null || day == null || type == ResidenceEventType.DINH_CHINH || !type.headLeaves()
                || !loaded.resident().isHead() || !authorization.canAccess(Permission.RESIDENT_PROFILE_UPDATE)) return;
        var who = loaded.resident().maNhanKhau();
        run(() -> residence.headCandidates(who, type, day.toString()), result -> {
            status.setText(result.message());
            if (loaded == null || loaded.resident().maNhanKhau() != who || event.getValue() != type || !day.equals(date.getValue())) return;
            if (!result.isSuccess()) { message.setText(withUnplacedErrors(result, errors)); return; }
            var ids = result.data().orElseThrow();
            var offered = members.getItems().stream().filter(r -> ids.contains(r.maNhanKhau())).toList();
            replacement.getItems().setAll(offered);
            if (offered.size() < ids.size()) candidatesHint.setText("Danh sách thành viên đã thay đổi. Bấm \"Tải lại\" để xem người thay chủ hộ.");
            else if (ids.isEmpty()) candidatesHint.setText("Không có người đủ điều kiện thay chủ hộ. Chỉ ghi được nếu sau sự kiện hộ không còn ai cư trú.");
        });
    }

    private ResidenceChangeForm readForm() {
        var type = event.getValue();
        return new ResidenceChangeForm(loaded.resident().maNhanKhau(), type,
                date.getValue() == null ? "" : date.getValue().toString(),
                target.isDisabled() ? null : target.getText(),
                newStatus.isDisabled() ? null : newStatus.getValue(),
                replacement.isDisabled() || replacement.getValue() == null ? null : replacement.getValue().maNhanKhau(),
                null, note.getText()); // corrections go through correct(), never record(DINH_CHINH)
        // ponytail: no expectedVersions, #48 has no resident-version read for the UI (ResidentUpdateService.get is US-003 #49).
        // record() still rechecks versions under locks; send them once #49 is composed so edits before the request are caught.
    }

    private ResidenceCorrectionForm readCorrection(ResidenceChange original) {
        return new ResidenceCorrectionForm(original.id(), correctedType.getValue(),
                date.getValue() == null ? "" : date.getValue().toString(), source.getText(), target.getText(),
                note.getText(), null); // heads are confirmed per affected household after previewCorrection (AC16)
    }

    private void confirm() {
        if (closed || busy || loaded == null || event.getValue() == null) return;
        if (!authorization.canAccess(Permission.RESIDENT_PROFILE_UPDATE)) { refreshForm(); return; }
        errors.values().forEach(l -> l.setText(""));
        boolean correcting = event.getValue() == ResidenceEventType.DINH_CHINH;
        var original = history.getSelectionModel().getSelectedItem();
        if (correcting && original == null) { errors.get("dinh_chinh").setText("Chọn dòng cần đính chính trong bảng lịch sử."); return; }
        var dateError = dateError(date.getValue(), correcting);
        if (dateError != null) { errors.get("ngay_hieu_luc").setText(dateError); return; }
        if (correcting) { preview(original, readCorrection(original)); return; } // the preview dialog is the confirmation
        var payload = readForm();
        var text = "Ghi nhận \"" + payload.loaiSuKien().label() + "\" cho " + loaded.resident().hoTen()
                + (payload.ngayHieuLuc().isEmpty() ? "" : ", hiệu lực " + DAY.format(date.getValue()))
                + "?\nLịch sử không thể xóa; nếu sai cần ghi sự kiện đính chính.";
        Supplier<ResidentResult<ResidenceChange>> action = () -> residence.record(payload);
        confirmation = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        confirmation.setHeaderText(null); confirmation.setTitle("Xác nhận biến động cư trú");
        if (root.getScene() != null) confirmation.initOwner(root.getScene().getWindow());
        confirmation.setOnHidden(e -> {
            var answer = confirmation.getResult(); confirmation = null;
            if (!closed && answer == ButtonType.OK) submit(action);
        });
        confirmation.show();
    }

    // ---- correction (AC10/15/16/17): previewCorrection, explicit per-household confirmation, then correct() ----

    private void preview(ResidenceChange original, ResidenceCorrectionForm base) {
        run(() -> residence.previewCorrection(base), result -> {
            if (!result.isSuccess()) {
                var text = withUnplacedErrors(result, errors);
                if (reconcile != null) { reconcileLocked = true; reconcileMessage.setText(text); } else message.setText(text); // old preview stays unconfirmable
                refreshForm();
                return;
            }
            showReconciliation(original, base, result.data().orElseThrow());
        });
    }

    /**
     * One block per affected household: before/after members, current head and whether it stays eligible. The server
     * computes everything; the ADMIN only picks among eligibleReplacementHeads and confirms each household. Nothing is
     * sent while any household is unconfirmed, unchosen or has no eligible candidate (no partial commit, AC16).
     */
    private void showReconciliation(ResidenceChange original, ResidenceCorrectionForm base, ResidenceCorrectionPreview preview) {
        if (reconcile == null) {
            reconcile = new Dialog<>();
            reconcile.setTitle("Xem trước đính chính #" + original.id());
            reconcile.setResizable(true);
            var saveType = new ButtonType("Xác nhận đính chính", ButtonBar.ButtonData.OK_DONE);
            var reloadType = new ButtonType("Tải lại preview", ButtonBar.ButtonData.OTHER);
            reconcile.getDialogPane().getButtonTypes().addAll(saveType, reloadType, ButtonType.CANCEL);
            reconcileSave = (Button) reconcile.getDialogPane().lookupButton(saveType);
            reconcileSave.setId("reconcileSave");
            var reloadButton = (Button) reconcile.getDialogPane().lookupButton(reloadType);
            reloadButton.setId("reconcileReload");
            reloadButton.addEventFilter(javafx.event.ActionEvent.ACTION, e -> { e.consume(); reconcileMessage.setText(""); preview(original, base); });
            reconcileMessage.setId("reconcileMessage"); reconcileMessage.setWrapText(true); reconcileMessage.setStyle("-fx-text-fill: #B42318;");
            if (root.getScene() != null) reconcile.initOwner(root.getScene().getWindow());
            reconcile.setOnCloseRequest(e -> { if (busy) e.consume(); });
            reconcile.setOnHidden(e -> { reconcile = null; reconcileSave = null; reconcileCheck = null; reconcileSubmit = null; reconcileMessage.setText(""); refreshForm(); });
        }
        var names = new HashMap<Long, String>();
        members.getItems().forEach(r -> names.put(r.maNhanKhau(), r.hoTen()));
        preview.households().forEach(h -> h.beforeMembers().forEach(m -> names.put(m.resident().maNhanKhau(), m.resident().hoTen())));
        Function<Long, String> name = id -> id == null ? "—" : names.getOrDefault(id, "#" + id) + " (#" + id + ")";
        var blocks = new VBox(12);
        var checks = new ArrayList<Runnable>(); // each clears ok[0] when its household is not ready
        var ok = new boolean[1];
        var chosen = new LinkedHashMap<String, Supplier<Long>>();
        var confirmed = new LinkedHashMap<String, CheckBox>();
        for (var h : preview.households()) {
            var head = h.beforeMembers().stream().filter(m -> m.resident().isHead()).map(m -> m.resident().maNhanKhau()).findFirst().orElse(null);
            var box = new VBox(4);
            box.setId("reconcile_" + h.household());
            box.setStyle("-fx-border-color: #D0D5DD; -fx-border-radius: 6; -fx-padding: 8;");
            box.getChildren().add(section("Hộ " + h.household()));
            box.getChildren().add(wrapped("Trước: " + (h.beforeMembers().isEmpty() ? "(không có người)" : String.join(", ", h.beforeMembers().stream()
                    .map(m -> name.apply(m.resident().maNhanKhau()) + (m.resident().isHead() ? " – chủ hộ" : "")).toList()))));
            box.getChildren().add(wrapped("Sau: " + (h.afterMembers().isEmpty() ? "(không còn người)" : String.join(", ", h.afterMembers().stream()
                    .map(m -> name.apply(m.residentId()) + " · " + m.status().label()).toList()))));
            box.getChildren().add(wrapped("Chủ hộ hiện tại: " + name.apply(head)));
            var state = new Label();
            state.setId("reconcileState_" + h.household()); state.setWrapText(true);
            box.getChildren().add(state);
            boolean empty = h.afterMembers().isEmpty();
            boolean blocked = false;
            if (h.retainedHead() != null) {
                state.setText("Chủ hộ còn hợp lệ, giữ nguyên: " + name.apply(h.retainedHead()) + ".");
                chosen.put(h.household(), h::retainedHead);
            } else if (empty) {
                state.setText("Hộ không còn người sau đính chính: không có chủ hộ.");
                chosen.put(h.household(), () -> null);
            } else if (h.eligibleReplacementHeads().isEmpty()) {
                state.setText("Chủ hộ hiện tại không còn hợp lệ và không có ứng viên hợp lệ: không thể đính chính.");
                state.setStyle("-fx-text-fill: #B42318; -fx-font-weight: bold;");
                blocked = true;
            } else {
                state.setText("Chủ hộ hiện tại không còn hợp lệ: chọn người thay trong danh sách ứng viên hợp lệ.");
                state.setStyle("-fx-text-fill: #B54708;");
                var pick = new ComboBox<Long>();
                pick.setId("reconcileHead_" + h.household());
                pick.setPromptText("Chọn chủ hộ thay thế");
                pick.getItems().setAll(h.eligibleReplacementHeads()); // never preselected
                pick.setConverter(new javafx.util.StringConverter<>() {
                    @Override public String toString(Long id) { return id == null ? "" : name.apply(id); }
                    @Override public Long fromString(String text) { return null; }
                });
                pick.valueProperty().addListener((o, a, b) -> reconcileCheck.run());
                box.getChildren().add(pick);
                chosen.put(h.household(), pick::getValue);
                checks.add(() -> { if (pick.getValue() == null) ok[0] = false; });
            }
            var check = new CheckBox("Tôi đã xem trước/sau và xác nhận hộ " + h.household());
            check.setId("reconcileConfirm_" + h.household());
            check.setDisable(blocked);
            check.selectedProperty().addListener((o, a, b) -> reconcileCheck.run());
            confirmed.put(h.household(), check);
            box.getChildren().add(check);
            if (blocked) checks.add(() -> ok[0] = false);
            checks.add(() -> { if (!check.isSelected()) ok[0] = false; });
            blocks.getChildren().add(box);
        }
        reconcileCheck = () -> {
            ok[0] = true;
            checks.forEach(Runnable::run);
            if (reconcileSave != null) reconcileSave.setDisable(busy || reconcileLocked || !ok[0]);
        };
        reconcileLocked = false;
        var scroll = new ScrollPane(blocks); scroll.setFitToWidth(true); scroll.setPrefViewportHeight(360);
        reconcile.getDialogPane().setContent(new VBox(10,
                wrapped("Sự kiện gốc #" + original.id() + " (" + original.loaiSuKien().label() + ") giữ nguyên; đính chính thành \""
                        + (base.correctedEventType() == null ? "—" : base.correctedEventType().label()) + "\", hiệu lực "
                        + base.effectiveDate() + ". Hóa đơn đã phát hành không thay đổi."),
                scroll, reconcileMessage));
        reconcile.getDialogPane().setPrefWidth(640);
        reconcile.getDialogPane().applyCss(); // build the ScrollPane skin now so the new blocks are in the scene graph
        if (reconcile.isShowing()) reconcile.getDialogPane().getScene().getWindow().sizeToScene(); else reconcile.show(); // size to the content
        if (reconcileSubmit != null) reconcileSave.removeEventFilter(javafx.event.ActionEvent.ACTION, reconcileSubmit); // reloaded preview
        reconcileSave.addEventFilter(javafx.event.ActionEvent.ACTION, reconcileSubmit = e -> {
            e.consume();
            reconcileCheck.run();
            if (reconcileSave.isDisabled()) return;
            var map = new LinkedHashMap<String, ResidenceHeadConfirmation>(); // keys = ALL affected households
            for (var h : preview.households())
                map.put(h.household(), new ResidenceHeadConfirmation(h.beforeMembers(), chosen.get(h.household()) == null ? null
                        : chosen.get(h.household()).get(), confirmed.get(h.household()).isSelected()));
            var payload = new ResidenceCorrectionForm(base.correctsEventId(), base.correctedEventType(), base.effectiveDate(),
                    base.sourceHousehold(), base.targetHousehold(), base.reason(), null, map);
            var who = loaded.resident().maNhanKhau();
            run(() -> residence.correct(payload), result -> {
                if (result.isSuccess()) {
                    reconcile.close();
                    notice = result.message();
                    clearForm();
                    loadMembers(who);
                    return;
                }
                // never resend an old confirmation: stale versions, changed members or ineligible picks need a fresh preview
                reconcileLocked = true;
                confirmed.values().forEach(c -> c.setDisable(true));
                reconcileMessage.setText(withUnplacedErrors(result, errors)
                        + (result.status() == ResidentResult.Status.SYSTEM_ERROR ? " Không có thay đổi nào được ghi." : "")
                        + " Bấm \"Tải lại preview\" để xem dữ liệu mới rồi xác nhận lại.");
                reconcileCheck.run();
            });
        });
        reconcileCheck.run();
    }

    private static Label wrapped(String text) { var l = new Label(text); l.setWrapText(true); return l; }

    /**
     * US-004-S2-AC03 shown before sending: never after today (Asia/Bangkok); a new event not before the latest one.
     * A correction may move a past event's date (S2-004-01), so its chain is checked by the Service replay instead.
     */
    private String dateError(LocalDate day, boolean correcting) {
        if (day == null) return null; // missing date: the Service reports it as a field error
        if (day.isAfter(LocalDate.now(ZoneId.of("Asia/Bangkok")))) return "Ngày hiệu lực không được sau hôm nay.";
        if (correcting) return null;
        return loaded.events().stream().map(ResidenceChange::ngayHieuLuc).max(Comparator.naturalOrder())
                .filter(day::isBefore)
                .map(last -> "Ngày hiệu lực không được trước sự kiện cuối (" + DAY.format(last) + ").")
                .orElse(null);
    }

    private void submit(Supplier<ResidentResult<ResidenceChange>> action) {
        errors.values().forEach(l -> l.setText(""));
        var who = loaded.resident().maNhanKhau();
        run(action, result -> {
            message.setText(withUnplacedErrors(result, errors));
            if (!result.isSuccess()) {
                refreshForm();
                // stale version or a changed status: the old pick is void, reload candidates so the ADMIN re-chooses
                if (!replacement.isDisabled() && result.fieldErrors().keySet().stream()
                        .anyMatch(k -> k.equals(ResidenceErrors.VERSION) || k.equals(ResidenceErrors.ELIGIBILITY) || k.equals("ma_chu_ho_moi"))) loadCandidates();
                return;
            }
            notice = result.message();
            clearForm();
            loadMembers(who); // the resident may have left this household (CHUYEN_HO / CHUYEN_DI)
        });
    }

    /** Puts each fieldError under its field; keys without a field (eligibility, baseline, request_id…) join the message. */
    private static String withUnplacedErrors(ResidentResult<?> result, Map<String, Label> fields) {
        var text = new StringBuilder(Objects.toString(result.message(), ""));
        result.fieldErrors().forEach((key, value) -> {
            if (fields.containsKey(key)) fields.get(key).setText(value);
            else if (!value.equals(result.message())) text.append(text.length() == 0 ? "" : " ").append(value);
        });
        return text.toString();
    }

    // ---- new person (AC11): US-002 validation + initial event in one register() transaction ----------------

    private void showRegistration() {
        if (closed || busy || registration != null || !authorization.canAccess(Permission.RESIDENT_PROFILE_CREATE)) return;
        var requestId = UUID.randomUUID().toString(); // kept for every retry of this dialog (idempotent register)
        var fieldErrors = new LinkedHashMap<String, Label>();
        var grid = new GridPane(); grid.setHgap(12); grid.setVgap(4);
        var name = new TextField(); var birth = new TextField(); var cccd = new TextField(); var reason = new TextField();
        var gender = new ComboBox<Gender>(); gender.getItems().setAll(Gender.values());
        var relation = new ComboBox<RelationToHead>(); relation.getItems().setAll(RelationToHead.values());
        var kind = new ComboBox<ResidenceEventType>();
        kind.getItems().setAll(ResidenceEventType.SINH, ResidenceEventType.TAM_TRU, ResidenceEventType.CHUYEN_DEN);
        var day = new DatePicker(); day.setConverter(date.getConverter()); day.setPromptText("dd/mm/yyyy");
        birth.setPromptText("YYYY-MM-DD");
        name.setId("registerName"); birth.setId("registerBirth"); cccd.setId("registerCccd"); reason.setId("registerReason");
        gender.setId("registerGender"); relation.setId("registerRelation"); kind.setId("registerEvent"); day.setId("registerDate");
        int i = 0;
        for (var entry : List.<Object[]>of(new Object[] {"loai_su_kien", "Sự kiện ban đầu", kind},
                new Object[] {"ngay_hieu_luc", "Ngày hiệu lực (= ngày chuyển đến)", day}, new Object[] {"ho_ten", "Họ tên", name},
                new Object[] {"ngay_sinh", "Ngày sinh (YYYY-MM-DD)", birth}, new Object[] {"gioi_tinh", "Giới tính", gender},
                new Object[] {"so_cccd", "CCCD", cccd}, new Object[] {"quan_he_chu_ho", "Quan hệ với chủ hộ", relation},
                new Object[] {"ghi_chu", "Lý do", reason})) {
            var error = new Label(); error.setId("registerError_" + entry[0]); error.setWrapText(true);
            error.setStyle("-fx-text-fill: #B42318;"); error.managedProperty().bind(error.textProperty().isNotEmpty());
            fieldErrors.put((String) entry[0], error);
            grid.add(new Label((String) entry[1]), 0, i); grid.add((Node) entry[2], 1, i); grid.add(error, 1, i + 1);
            i += 2;
        }
        fieldErrors.put("ngay_chuyen_den", fieldErrors.get("ngay_hieu_luc")); // US-002 key for the same date
        var formMessage = new Label(); formMessage.setId("registerMessage"); formMessage.setWrapText(true);
        registration = new Dialog<>();
        registration.setTitle("Đăng ký cư dân mới — Hộ " + maHo);
        registration.getDialogPane().setContent(new VBox(10, new Label("Tạo hồ sơ (kiểm tra US-002) và sự kiện ban đầu trong cùng một giao dịch."),
                grid, formMessage));
        var saveType = new ButtonType("Đăng ký", ButtonBar.ButtonData.OK_DONE);
        registration.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        registrationSave = (Button) registration.getDialogPane().lookupButton(saveType);
        registrationSave.setId("registerSave");
        if (root.getScene() != null) registration.initOwner(root.getScene().getWindow());
        registrationSave.addEventFilter(javafx.event.ActionEvent.ACTION, e -> {
            e.consume();
            fieldErrors.values().forEach(l -> l.setText(""));
            var effective = day.getValue() == null ? "" : day.getValue().toString();
            var form = new ResidenceNewResidentForm(requestId, new ResidentForm(maHo, name.getText(), birth.getText(), gender.getValue(),
                    cccd.getText(), relation.getValue(), effective), kind.getValue(), effective, reason.getText());
            run(() -> residence.register(form), result -> {
                formMessage.setText(withUnplacedErrors(result, fieldErrors));
                if (!result.isSuccess()) return;
                notice = result.message();
                var created = result.data().orElseThrow().maNhanKhau();
                registration.close();
                loadMembers(created);
            });
        });
        registration.setOnCloseRequest(e -> { if (busy) e.consume(); });
        registration.setOnHidden(e -> { registration = null; registrationSave = null; refreshForm(); });
        registration.show();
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
        if (registration != null) { registration.setOnHidden(null); registration.close(); registration = null; }
        if (reconcile != null) { reconcile.setOnHidden(null); reconcile.close(); reconcile = null; }
        members.getItems().clear(); history.getItems().clear();
        busyChanged.accept(false);
    }
}
