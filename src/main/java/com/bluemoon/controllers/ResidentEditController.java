package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Modal US-003 editor. No repository, SQL, or production mock is constructed here. */
public final class ResidentEditController implements AutoCloseable {
    private final ResidentUpdateService service;
    private final AuthorizationService authorization = new RoleBasedAuthorizationService(null);
    private final Consumer<Boolean> busyChanged;
    private final Consumer<String> saved;
    private final String household;
    private final Dialog<ButtonType> dialog = new Dialog<>();
    private final GridPane form = new GridPane();
    private final Map<String, Label> errors = new LinkedHashMap<>();
    private final TextField name = new TextField(), birth = new TextField(), cccd = new TextField();
    private final ComboBox<Gender> gender = new ComboBox<>();
    private final ComboBox<Resident> replacement = new ComboBox<>();
    private final CheckBox confirm = new CheckBox("Xác nhận đổi chủ hộ");
    private final Label message = new Label(), identity = new Label();
    private final Button save, reload;
    private ResidentSnapshot snapshot, replacementSnapshot;
    private Task<?> task;
    private long residentId;
    private boolean busy, closed;

    public ResidentEditController(ResidentUpdateService service, String household,
                                  Consumer<Boolean> busyChanged, Consumer<String> saved) {
        this.service = Objects.requireNonNull(service); this.household = Objects.requireNonNull(household);
        this.busyChanged = Objects.requireNonNull(busyChanged); this.saved = Objects.requireNonNull(saved);
        dialog.setTitle("Cập nhật nhân khẩu"); dialog.setResizable(true);
        dialog.getDialogPane().getStyleClass().addAll("bm-ui", "bm-module-host");
        dialog.getDialogPane().setMinWidth(640); dialog.getDialogPane().setPrefWidth(760);
        dialog.getDialogPane().getStylesheets().add(Objects.requireNonNull(getClass().getResource(
                "/com/bluemoon/views/bluemoon-theme.css")).toExternalForm());
        form.setHgap(12); form.setVgap(6);
        var labels = new ColumnConstraints(); labels.setPercentWidth(40);
        var inputs = new ColumnConstraints(); inputs.setPercentWidth(60); form.getColumnConstraints().addAll(labels,inputs);
        gender.setMaxWidth(Double.MAX_VALUE); replacement.setMaxWidth(Double.MAX_VALUE);
        name.setId("editResidentName"); birth.setId("editResidentBirth"); cccd.setId("editResidentCccd");
        gender.setId("editResidentGender"); gender.getItems().setAll(Gender.values());
        row("ho_ten", "Họ tên", name, 0); row("ngay_sinh", "Ngày sinh (YYYY-MM-DD)", birth, 2);
        row("gioi_tinh", "Giới tính", gender, 4); row("so_cccd", "CCCD/CMND", cccd, 6);
        replacement.setId("editResidentReplacement");
        replacement.setConverter(new StringConverter<>() {
            public String toString(Resident value) { return value == null ? "" : value.hoTen() + " (#" + value.maNhanKhau() + ")"; }
            public Resident fromString(String value) { return null; }
        });
        row("replacement_head", "Chủ hộ thay thế (nếu đổi)", replacement, 8);
        errors.put("eligibility",errors.get("replacement_head"));
        confirm.setId("editResidentConfirm"); form.add(confirm, 1, 10);
        replacement.setOnAction(e -> { replacementSnapshot = null; confirm.setSelected(false); });
        message.setId("editResidentMessage"); message.setWrapText(true); identity.setWrapText(true);
        var scroll = new ScrollPane(form); scroll.setFitToWidth(true); scroll.setPrefViewportHeight(410);
        dialog.getDialogPane().setContent(new VBox(12, identity, scroll, message));
        var saveType = new ButtonType("Lưu thay đổi", ButtonBar.ButtonData.OK_DONE);
        var reloadType = new ButtonType("Đọc lại hồ sơ", ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, reloadType, ButtonType.CANCEL);
        save = (Button) dialog.getDialogPane().lookupButton(saveType); save.setId("saveResidentEdit");
        save.getStyleClass().add("primary-button");
        reload = (Button) dialog.getDialogPane().lookupButton(reloadType); reload.setId("reloadResidentEdit");
        save.addEventFilter(ActionEvent.ACTION, e -> { e.consume(); submit(); });
        reload.addEventFilter(ActionEvent.ACTION, e -> { e.consume(); if(!busy) load(residentId); });
        dialog.setOnCloseRequest(e -> { if(busy) e.consume(); });
        dialog.setOnHidden(e -> close());
    }

    public void show(javafx.stage.Window owner, long residentId) {
        this.residentId = residentId;
        dialog.initOwner(owner); dialog.show(); busyChanged.accept(true); load(residentId);
    }
    private void row(String key, String label, javafx.scene.Node input, int index) {
        var error = new Label(); error.setId("editResidentError_" + key); error.setWrapText(true);
        error.getStyleClass().add("field-error"); errors.put(key, error);
        error.setStyle("-fx-text-fill: -bm-danger;");
        var title = new Label(label); title.setWrapText(true);
        form.add(title, 0, index); form.add(input, 1, index); form.add(error, 1, index + 1);
    }
    private void load(long id) {
        snapshot = null; clearErrors(); replacement.getItems().clear(); replacementSnapshot = null; confirm.setSelected(false);
        run(() -> service.get(id), result -> {
            message.setText(result.message());
            if(!result.isSuccess()) return;
            var read = result.data().orElseThrow(); var resident = read.resident();
            if(!household.equals(resident.maHo())) { message.setText("Nhân khẩu đã chuyển hộ. Vui lòng mở lại danh sách."); return; }
            snapshot = read;
            identity.setText("Mã nhân khẩu: " + id + " · Hộ: " + resident.maHo() + " · Chuyển đến: " + resident.ngayChuyenDen()
                    + " · Quan hệ: " + resident.quanHeChuHo());
            name.setText(resident.hoTen()); birth.setText(resident.ngaySinh().toString());
            cccd.setText(resident.soCccd()); gender.setValue(resident.gioiTinh());
            if(resident.isHead()) loadCandidates();
        });
    }
    private void loadCandidates() {
        run(() -> service.getHousehold(household), result -> {
            if(result.isSuccess()) {
                replacement.getItems().setAll(result.data().orElseThrow().members().stream()
                        .filter(r -> r.maNhanKhau() != snapshot.resident().maNhanKhau()).toList());
                message.setText("Đã tải hồ sơ. Bạn có thể cập nhật thông tin cá nhân.");
            }
            else message.setText(result.message());
        });
    }
    private void submit() {
        if(closed || busy || snapshot == null) return;
        if(!authorization.canAccess(Permission.RESIDENT_PROFILE_UPDATE)) { message.setText("Bạn không có quyền cập nhật nhân khẩu."); refresh(); return; }
        clearErrors();
        var target = replacement.getValue();
        if(target != null && replacementSnapshot == null) {
            // Read a real version for the replacement, then require a separate explicit confirmation.
            run(() -> service.get(target.maNhanKhau()), result -> {
                message.setText(result.message());
                if(result.isSuccess()) {
                    replacementSnapshot = result.data().orElseThrow(); confirm.setSelected(false);
                    message.setText("Đã đọc hồ sơ người thay. Hãy xác nhận đổi chủ hộ và nhấn Lưu thay đổi.");
                }
            }); return;
        }
        if(target != null && !confirm.isSelected()) { errors.get("replacement_head").setText("Vui lòng xác nhận đổi chủ hộ."); return; }
        var payload = new ResidentEditForm(snapshot.resident().maNhanKhau(), snapshot.version(), name.getText(), birth.getText(),
                gender.getValue(), cccd.getText(), target == null ? null : target.maNhanKhau(),
                replacementSnapshot == null ? null : replacementSnapshot.version(), target != null && confirm.isSelected());
        run(() -> service.update(payload), result -> {
            message.setText(result.message()); result.fieldErrors().forEach((key,value) -> { if(errors.containsKey(key)) errors.get(key).setText(value); });
            if(result.isSuccess()) { var notice = result.message(); close(); saved.accept(notice); }
            // Keep every input and the original version on validation, stale, or service failure.
        });
    }
    private void clearErrors() { errors.values().forEach(e -> e.setText("")); }
    private void refresh() {
        boolean editable = snapshot != null && authorization.canAccess(Permission.RESIDENT_PROFILE_UPDATE);
        form.setDisable(busy || !editable); save.setDisable(busy || !editable);
        reload.setDisable(busy || !authorization.canAccess(Permission.RESIDENT_PROFILE_VIEW));
        replacement.setDisable(busy || snapshot == null || !snapshot.resident().isHead());
        confirm.setDisable(busy || replacementSnapshot == null);
        dialog.getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(busy);
    }
    private <T> void run(Supplier<ResidentResult<T>> operation, Consumer<ResidentResult<T>> completed) {
        if(closed || busy) return;
        busy = true; message.setText("Đang xử lý nhân khẩu…"); refresh();
        var next = new Task<ResidentResult<T>>() { protected ResidentResult<T> call() { return operation.get(); } }; task = next;
        next.setOnSucceeded(e -> {
            if(closed) return; busy = false;
            if(next.getValue() == null) failure(); else completed.accept(next.getValue());
            if(!closed) refresh();
        });
        next.setOnFailed(e -> { if(!closed) { busy = false; failure(); refresh(); } });
        var worker = new Thread(next, "resident-edit-worker"); worker.setDaemon(true); worker.start();
    }
    private void failure() { message.setText("Không cập nhật được nhân khẩu. Dữ liệu đã nhập được giữ lại; vui lòng thử lại."); }
    @Override public void close() {
        if(closed) return; closed = true; busy = false;
        if(task != null) task.cancel(true);
        dialog.setOnCloseRequest(null); dialog.close(); snapshot = null; replacementSnapshot = null;
        name.clear(); birth.clear(); cccd.clear(); replacement.getItems().clear(); busyChanged.accept(false);
    }
}
