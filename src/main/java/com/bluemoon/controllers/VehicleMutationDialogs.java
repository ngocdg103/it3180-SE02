package com.bluemoon.controllers;

import com.bluemoon.models.VehicleCorrectRequest;
import com.bluemoon.models.VehicleCorrectionReason;
import com.bluemoon.models.VehicleEndRequest;
import com.bluemoon.models.VehiclePlate;
import com.bluemoon.models.VehicleRegisterRequest;
import com.bluemoon.models.VehicleTransferRequest;
import com.bluemoon.models.VehicleType;
import com.bluemoon.models.VehicleViewRow;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.UUID;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

/**
 * Package-private JavaFX dialogs, Asia/Bangkok temporal conversion, and client validation helpers
 * for US-022 vehicle lifecycle mutations.
 */
final class VehicleMutationDialogs {
    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Bangkok");
    static final DateTimeFormatter DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(BUSINESS_ZONE);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm[:ss]");

    private VehicleMutationDialogs() {
    }

    static Instant toBangkokInstant(LocalDate date, String timeText) {
        if (date == null) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        LocalTime time = LocalTime.MIDNIGHT;
        if (timeText != null && !timeText.isBlank()) {
            try {
                time = LocalTime.parse(timeText.trim(), TIME_FORMAT);
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("VALIDATION_ERROR", ex);
            }
        }
        return LocalDateTime.of(date, time).atZone(BUSINESS_ZONE).toInstant();
    }

    static String formatBangkok(Instant instant) {
        return instant == null ? "Không giới hạn" : DISPLAY_FORMAT.format(instant);
    }

    static String reasonLabel(VehicleCorrectionReason reason) {
        return switch (reason) {
            case PLATE_TYPO -> "Sửa lỗi nhập biển số (PLATE_TYPO)";
            case TYPE_MISCLASSIFIED -> "Điều chỉnh loại xe (TYPE_MISCLASSIFIED)";
            case HOUSEHOLD_CORRECTION -> "Điều chỉnh mã hộ (HOUSEHOLD_CORRECTION)";
            case INTERVAL_CORRECTION -> "Điều chỉnh khoảng hiệu lực (INTERVAL_CORRECTION)";
        };
    }

    static Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo) {
        Dialog<VehicleRegisterRequest> dialog = new Dialog<>();
        dialog.setTitle("Đăng ký phương tiện");
        dialog.setHeaderText("Nhập thông tin phương tiện mới (giờ Asia/Bangkok)");
        ButtonType confirmType = new ButtonType("Xác nhận đăng ký", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirmType, ButtonType.CANCEL);

        TextField plateField = new TextField();
        plateField.setPromptText("VD: 29A-123.45");
        Label canonicalPreview = new Label("Biển chuẩn: —");
        ComboBox<VehicleType> typeBox = new ComboBox<>();
        typeBox.getItems().setAll(VehicleType.values());
        typeBox.setValue(VehicleType.MOTO);
        TextField householdField = new TextField(defaultMaHo == null ? "" : defaultMaHo);
        DatePicker fromDate = new DatePicker(LocalDate.now(BUSINESS_ZONE));
        TextField fromTime = new TextField("00:00:00");
        DatePicker toDate = new DatePicker();
        TextField toTime = new TextField();
        toTime.setPromptText("HH:mm:ss (tùy chọn)");
        Label errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: #b91c1c;");

        plateField.textProperty().addListener((obs, o, n) -> updateCanonicalPreview(n, canonicalPreview));

        GridPane grid = formGrid();
        grid.addRow(0, new Label("Biển số hiển thị:"), plateField);
        grid.addRow(1, new Label(""), canonicalPreview);
        grid.addRow(2, new Label("Loại xe:"), typeBox);
        grid.addRow(3, new Label("Mã hộ:"), householdField);
        grid.addRow(4, new Label("Hiệu lực từ:"), fromDate);
        grid.addRow(5, new Label("Giờ bắt đầu:"), fromTime);
        grid.addRow(6, new Label("Hiệu lực đến (tùy chọn):"), toDate);
        grid.addRow(7, new Label("Giờ kết thúc:"), toTime);
        dialog.getDialogPane().setContent(new VBox(8, grid, errorLabel));

        final VehicleRegisterRequest[] built = {null};
        dialog.getDialogPane().lookupButton(confirmType).addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            try {
                Instant validFrom = toBangkokInstant(fromDate.getValue(), fromTime.getText());
                Instant validTo = toDate.getValue() == null
                        ? null
                        : toBangkokInstant(toDate.getValue(), toTime.getText());
                built[0] = new VehicleRegisterRequest(
                        UUID.randomUUID(),
                        plateField.getText(),
                        typeBox.getValue(),
                        householdField.getText() == null ? "" : householdField.getText().trim(),
                        validFrom,
                        validTo);
            } catch (IllegalArgumentException ex) {
                errorLabel.setText("Dữ liệu không hợp lệ. Kiểm tra biển số, mã hộ và khoảng hiệu lực.");
                ev.consume();
            }
        });
        dialog.setResultConverter(bt -> bt == confirmType ? built[0] : null);
        return dialog.showAndWait();
    }

    static Optional<VehicleEndRequest> promptEnd(VehicleViewRow row) {
        Dialog<VehicleEndRequest> dialog = new Dialog<>();
        dialog.setTitle("Kết thúc hiệu lực phương tiện");
        dialog.setHeaderText(buildTargetSummary("Kết thúc hiệu lực", row));
        ButtonType confirmType = new ButtonType("Xác nhận kết thúc", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirmType, ButtonType.CANCEL);

        DatePicker endDate = new DatePicker(LocalDate.now(BUSINESS_ZONE));
        TextField endTime = new TextField("00:00:00");
        Label errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: #b91c1c;");

        GridPane grid = formGrid();
        grid.addRow(0, new Label("Ngày kết thúc:"), endDate);
        grid.addRow(1, new Label("Giờ kết thúc:"), endTime);
        dialog.getDialogPane().setContent(new VBox(8, grid, errorLabel));

        final VehicleEndRequest[] built = {null};
        dialog.getDialogPane().lookupButton(confirmType).addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            try {
                Instant endAt = toBangkokInstant(endDate.getValue(), endTime.getText());
                if (!endAt.isAfter(row.membershipRevision().validFrom())) {
                    throw new IllegalArgumentException("VALIDATION_ERROR");
                }
                built[0] = new VehicleEndRequest(
                        UUID.randomUUID(),
                        row.identity().vehicleId(),
                        row.identity().vehicleVersion(),
                        row.identity().identityRevisionId(),
                        row.membershipRevision().membershipRevisionId(),
                        endAt);
            } catch (IllegalArgumentException ex) {
                errorLabel.setText("Thời điểm kết thúc phải sau thời điểm bắt đầu hiệu lực.");
                ev.consume();
            }
        });
        dialog.setResultConverter(bt -> bt == confirmType ? built[0] : null);
        return dialog.showAndWait();
    }

    static Optional<VehicleTransferRequest> promptTransfer(VehicleViewRow row) {
        Dialog<VehicleTransferRequest> dialog = new Dialog<>();
        dialog.setTitle("Chuyển hộ phương tiện");
        dialog.setHeaderText(buildTargetSummary("Chuyển hộ", row));
        ButtonType confirmType = new ButtonType("Xác nhận chuyển hộ", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirmType, ButtonType.CANCEL);

        TextField targetHouseholdField = new TextField();
        targetHouseholdField.setPromptText("Mã hộ đích (khác " + row.membershipRevision().maHo() + ")");
        DatePicker effectiveDate = new DatePicker(LocalDate.now(BUSINESS_ZONE));
        TextField effectiveTime = new TextField("00:00:00");
        Label errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: #b91c1c;");

        GridPane grid = formGrid();
        grid.addRow(0, new Label("Mã hộ đích:"), targetHouseholdField);
        grid.addRow(1, new Label("Ngày hiệu lực:"), effectiveDate);
        grid.addRow(2, new Label("Giờ hiệu lực:"), effectiveTime);
        dialog.getDialogPane().setContent(new VBox(8, grid, errorLabel));

        final VehicleTransferRequest[] built = {null};
        dialog.getDialogPane().lookupButton(confirmType).addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            try {
                String targetMaHo = targetHouseholdField.getText() == null ? "" : targetHouseholdField.getText().trim();
                if (targetMaHo.equals(row.membershipRevision().maHo())) {
                    throw new IllegalArgumentException("VALIDATION_ERROR");
                }
                Instant effectiveAt = toBangkokInstant(effectiveDate.getValue(), effectiveTime.getText());
                built[0] = new VehicleTransferRequest(
                        UUID.randomUUID(),
                        row.identity().vehicleId(),
                        row.identity().vehicleVersion(),
                        row.identity().identityRevisionId(),
                        row.membershipRevision().membershipRevisionId(),
                        targetMaHo,
                        effectiveAt);
            } catch (IllegalArgumentException ex) {
                errorLabel.setText("Mã hộ đích không hợp lệ hoặc trùng hộ hiện tại.");
                ev.consume();
            }
        });
        dialog.setResultConverter(bt -> bt == confirmType ? built[0] : null);
        return dialog.showAndWait();
    }

    static Optional<VehicleCorrectRequest> promptCorrect(VehicleViewRow row) {
        Dialog<VehicleCorrectRequest> dialog = new Dialog<>();
        dialog.setTitle("Điều chỉnh thông tin phương tiện");
        dialog.setHeaderText(buildTargetSummary("Điều chỉnh có phiên bản", row));
        ButtonType confirmType = new ButtonType("Xác nhận điều chỉnh", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirmType, ButtonType.CANCEL);

        TextField plateField = new TextField(row.identity().rawPlate());
        Label canonicalPreview = new Label("Biển chuẩn: " + row.identity().canonicalPlate());
        ComboBox<VehicleType> typeBox = new ComboBox<>();
        typeBox.getItems().setAll(VehicleType.values());
        typeBox.setValue(row.typeRevision().type());
        TextField householdField = new TextField(row.membershipRevision().maHo());

        LocalDateTime fromLdt = LocalDateTime.ofInstant(row.membershipRevision().validFrom(), BUSINESS_ZONE);
        DatePicker fromDate = new DatePicker(fromLdt.toLocalDate());
        TextField fromTime = new TextField(fromLdt.toLocalTime().toString());

        DatePicker toDate = new DatePicker();
        TextField toTime = new TextField();
        if (row.membershipRevision().validTo() != null) {
            LocalDateTime toLdt = LocalDateTime.ofInstant(row.membershipRevision().validTo(), BUSINESS_ZONE);
            toDate.setValue(toLdt.toLocalDate());
            toTime.setText(toLdt.toLocalTime().toString());
        }

        ComboBox<VehicleCorrectionReason> reasonBox = new ComboBox<>();
        reasonBox.getItems().setAll(VehicleCorrectionReason.values());
        reasonBox.setEditable(false);
        reasonBox.setPromptText("Chọn lý do điều chỉnh...");
        reasonBox.setCellFactory(list -> reasonCell());
        reasonBox.setButtonCell(reasonCell());

        Label errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: #b91c1c;");
        plateField.textProperty().addListener((obs, o, n) -> updateCanonicalPreview(n, canonicalPreview));

        GridPane grid = formGrid();
        grid.addRow(0, new Label("Biển số hiển thị:"), plateField);
        grid.addRow(1, new Label(""), canonicalPreview);
        grid.addRow(2, new Label("Loại xe:"), typeBox);
        grid.addRow(3, new Label("Mã hộ:"), householdField);
        grid.addRow(4, new Label("Hiệu lực từ:"), fromDate);
        grid.addRow(5, new Label("Giờ bắt đầu:"), fromTime);
        grid.addRow(6, new Label("Hiệu lực đến (tùy chọn):"), toDate);
        grid.addRow(7, new Label("Giờ kết thúc:"), toTime);
        grid.addRow(8, new Label("Lý do điều chỉnh:"), reasonBox);
        dialog.getDialogPane().setContent(new VBox(8, grid, errorLabel));

        final VehicleCorrectRequest[] built = {null};
        dialog.getDialogPane().lookupButton(confirmType).addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            try {
                Instant validFrom = toBangkokInstant(fromDate.getValue(), fromTime.getText());
                Instant validTo = toDate.getValue() == null
                        ? null
                        : toBangkokInstant(toDate.getValue(), toTime.getText());
                built[0] = new VehicleCorrectRequest(
                        UUID.randomUUID(),
                        row.identity().vehicleId(),
                        row.identity().vehicleVersion(),
                        row.identity().identityRevisionId(),
                        row.typeRevision().typeRevisionId(),
                        row.membershipRevision().membershipRevisionId(),
                        plateField.getText(),
                        typeBox.getValue(),
                        householdField.getText() == null ? "" : householdField.getText().trim(),
                        validFrom,
                        validTo,
                        reasonBox.getValue());
            } catch (IllegalArgumentException | NullPointerException ex) {
                errorLabel.setText("Vui lòng kiểm tra biển số, hộ, khoảng thời gian và chọn lý do điều chỉnh.");
                ev.consume();
            }
        });
        dialog.setResultConverter(bt -> bt == confirmType ? built[0] : null);
        return dialog.showAndWait();
    }

    private static ListCell<VehicleCorrectionReason> reasonCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(VehicleCorrectionReason item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : reasonLabel(item));
            }
        };
    }

    private static void updateCanonicalPreview(String raw, Label label) {
        try {
            label.setText("Biển chuẩn: " + VehiclePlate.canonicalize(raw));
        } catch (IllegalArgumentException ex) {
            label.setText("Biển chuẩn: không hợp lệ");
        }
    }

    private static String buildTargetSummary(String action, VehicleViewRow row) {
        return action + " — Mã xe #" + row.identity().vehicleId()
                + " | Biển số: " + row.identity().rawPlate()
                + " (" + row.identity().canonicalPlate() + ")"
                + "\nHộ: " + row.membershipRevision().maHo()
                + " | Khoảng: [" + formatBangkok(row.membershipRevision().validFrom())
                + ", " + formatBangkok(row.membershipRevision().validTo()) + ")"
                + "\nPhiên bản: v" + row.identity().vehicleVersion()
                + " | Rev(id=" + row.identity().identityRevisionId()
                + ", type=" + row.typeRevision().typeRevisionId()
                + ", mem=" + row.membershipRevision().membershipRevisionId() + ")";
    }

    private static GridPane formGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(10));
        return grid;
    }
}
