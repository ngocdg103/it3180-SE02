package com.bluemoon.controllers;

import com.bluemoon.models.UtilityConfirmFullRequest;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityRecordRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;

/**
 * Package-private US-023 dialogs and client-side validation helpers.
 *
 * <p>Enforces the frozen US-023 business rules before dispatching any Service call:
 * closed synthetic provider allowlist, Unicode whitespace trim with 1..50 code-point invoice
 * identity (preserving case, internal spaces, and leading zeros), strict {@code YYYY-MM} period,
 * and exact positive whole-VND {@link BigDecimal} amounts (max 17 integer digits, scale 2).
 */
final class UtilityDialogs {
    static final BigDecimal MIN_AMOUNT = BigDecimal.ONE;
    static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999999");
    static final int MAX_INVOICE_CODE_POINTS = 50;
    static final int MAX_HOUSEHOLD_LENGTH = 20;
    private static final Pattern PERIOD_PATTERN = Pattern.compile("^\\d{4}-(0[1-9]|1[0-2])$");
    private static final Pattern PLAIN_DECIMAL_PATTERN = Pattern.compile("^\\d+(\\.\\d+)?$");

    private UtilityDialogs() {
    }

    static Optional<UtilityRecordRequest> promptRegister() {
        Dialog<UtilityRecordRequest> dialog = new Dialog<>();
        dialog.setTitle("Ghi nhận nghĩa vụ thu hộ (US-023)");
        dialog.setHeaderText("Nhập thủ công một hóa đơn thu hộ. Hành động này chỉ tạo nghĩa vụ CHƯA THU (UNPAID).");

        ButtonType submitType = new ButtonType("Ghi nhận nghĩa vụ", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(submitType, ButtonType.CANCEL);

        ComboBox<UtilityProvider> providerBox = new ComboBox<>();
        providerBox.getItems().setAll(UtilityProvider.values());
        providerBox.setValue(UtilityProvider.PWR_DEMO);

        TextField invoiceField = new TextField();
        invoiceField.setPromptText("VD: 000Ab-01 (giữ hoa/thường & số 0 đầu)");
        TextField householdField = new TextField();
        householdField.setPromptText("VD: H-DEMO");
        TextField periodField = new TextField();
        periodField.setPromptText("YYYY-MM (VD: 2027-01)");
        TextField amountField = new TextField();
        amountField.setPromptText("VND nguyên dương (VD: 250000)");
        Label errorLabel = new Label();
        errorLabel.setStyle("-fx-text-fill: #b91c1c;");
        errorLabel.setWrapText(true);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12));
        grid.addRow(0, new Label("Nhà cung cấp:"), providerBox);
        grid.addRow(1, new Label("Mã hóa đơn ngoài:"), invoiceField);
        grid.addRow(2, new Label("Mã hộ gia đình:"), householdField);
        grid.addRow(3, new Label("Kỳ thu (YYYY-MM):"), periodField);
        grid.addRow(4, new Label("Số tiền (VND):"), amountField);
        grid.add(errorLabel, 0, 5, 2, 1);
        dialog.getDialogPane().setContent(grid);

        dialog.getDialogPane().lookupButton(submitType).addEventFilter(
                javafx.event.ActionEvent.ACTION, event -> {
                    Optional<String> err = validateRegisterInputs(
                            providerBox.getValue(),
                            invoiceField.getText(),
                            householdField.getText(),
                            periodField.getText(),
                            amountField.getText());
                    if (err.isPresent()) {
                        errorLabel.setText(err.get());
                        event.consume();
                    }
                });

        dialog.setResultConverter(btn -> {
            if (btn != submitType) {
                return null;
            }
            return buildRecordRequest(
                    UUID.randomUUID(),
                    providerBox.getValue(),
                    invoiceField.getText(),
                    householdField.getText(),
                    periodField.getText(),
                    amountField.getText());
        });
        return dialog.showAndWait();
    }

    static Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
        Objects.requireNonNull(row, "row");
        Dialog<UtilityConfirmFullRequest> dialog = new Dialog<>();
        dialog.setTitle("Xác nhận thu đủ nghĩa vụ (US-023)");
        dialog.setHeaderText(
                "Xác nhận thu đủ toàn bộ số tiền đúng bằng nghĩa vụ. "
                        + "Đây là ghi nhận trên ứng dụng, KHÔNG phải chứng từ thanh toán ngân hàng.");

        ButtonType confirmType = new ButtonType("Xác nhận thu đủ", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirmType, ButtonType.CANCEL);

        Label amountLabel = new Label(row.amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString() + " VND");
        amountLabel.setStyle("-fx-font-weight: bold;");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12));
        grid.addRow(0, new Label("Mã nghĩa vụ:"), new Label("#" + row.obligationId() + " (v" + row.version() + ")"));
        grid.addRow(1, new Label("Nhà cung cấp:"), new Label(row.provider().name()));
        grid.addRow(2, new Label("Mã hóa đơn ngoài:"), new Label(row.externalInvoiceNumber()));
        grid.addRow(3, new Label("Mã hộ / Căn hộ ghi nhận:"), new Label(row.maHo() + " / " + row.entryApartmentCode()));
        grid.addRow(4, new Label("Kỳ thu:"), new Label(row.period()));
        grid.addRow(5, new Label("Số tiền thu đủ (chỉ đọc):"), amountLabel);
        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(btn -> {
            if (btn != confirmType) {
                return null;
            }
            return new UtilityConfirmFullRequest(
                    UUID.randomUUID(),
                    row.obligationId(),
                    row.version());
        });
        return dialog.showAndWait();
    }

    static Optional<String> validateRegisterInputs(
            UtilityProvider provider,
            String rawInvoice,
            String rawMaHo,
            String rawPeriod,
            String rawAmount) {
        if (provider == null) {
            return Optional.of("Vui lòng chọn nhà cung cấp hợp lệ (PWR_DEMO, WATER_DEMO, NET_DEMO).");
        }
        String invoice = trimUnicodeWhitespace(rawInvoice);
        if (invoice.isEmpty()) {
            return Optional.of("Mã hóa đơn ngoài không được để trống.");
        }
        if (containsControlChar(invoice)) {
            return Optional.of("Mã hóa đơn ngoài không được chứa ký tự điều khiển.");
        }
        int cpCount = invoice.codePointCount(0, invoice.length());
        if (cpCount < 1 || cpCount > MAX_INVOICE_CODE_POINTS) {
            return Optional.of("Mã hóa đơn ngoài phải có độ dài 1.." + MAX_INVOICE_CODE_POINTS + " ký tự Unicode.");
        }
        String maHo = rawMaHo == null ? "" : rawMaHo.trim();
        if (maHo.isEmpty() || maHo.length() > MAX_HOUSEHOLD_LENGTH) {
            return Optional.of("Mã hộ gia đình không hợp lệ (1.." + MAX_HOUSEHOLD_LENGTH + " ký tự).");
        }
        if (!isValidPeriod(rawPeriod)) {
            return Optional.of("Kỳ thu phải đúng định dạng YYYY-MM (tháng 01..12).");
        }
        if (parsePositiveWholeVnd(rawAmount).isEmpty()) {
            return Optional.of("Số tiền phải là VND nguyên dương, tối đa 17 chữ số (không dùng ký hiệu khoa học).");
        }
        return Optional.empty();
    }

    static UtilityRecordRequest buildRecordRequest(
            UUID requestId,
            UtilityProvider provider,
            String rawInvoice,
            String rawMaHo,
            String rawPeriod,
            String rawAmount) {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(provider, "provider");
        String invoice = trimUnicodeWhitespace(rawInvoice);
        if (containsControlChar(invoice)) {
            throw new IllegalArgumentException("Invalid invoice control character");
        }
        String maHo = rawMaHo == null ? "" : rawMaHo.trim();
        String period = rawPeriod == null ? "" : rawPeriod.trim();
        BigDecimal amount = parsePositiveWholeVnd(rawAmount)
                .orElseThrow(() -> new IllegalArgumentException("Invalid whole-VND amount"));
        return new UtilityRecordRequest(requestId, provider, invoice, maHo, period, amount);
    }

    /**
     * Deterministic trim of leading and trailing Unicode whitespace/space separators only.
     * Preserves case, internal whitespace, and leading zeros.
     */
    static String trimUnicodeWhitespace(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        int start = 0;
        int end = input.length();
        while (start < end) {
            int cp = input.codePointAt(start);
            if (!isUnicodeTrimSpace(cp)) {
                break;
            }
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = input.codePointBefore(end);
            if (!isUnicodeTrimSpace(cp)) {
                break;
            }
            end -= Character.charCount(cp);
        }
        return input.substring(start, end);
    }

    private static boolean isUnicodeTrimSpace(int codePoint) {
        return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint);
    }

    static boolean containsControlChar(String value) {
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            if (Character.isISOControl(cp)) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    static boolean isValidPeriod(String rawPeriod) {
        if (rawPeriod == null) {
            return false;
        }
        return PERIOD_PATTERN.matcher(rawPeriod.trim()).matches();
    }

    static Optional<BigDecimal> parsePositiveWholeVnd(String rawAmount) {
        if (rawAmount == null) {
            return Optional.empty();
        }
        String trimmed = rawAmount.trim();
        if (trimmed.isEmpty() || !PLAIN_DECIMAL_PATTERN.matcher(trimmed).matches()) {
            return Optional.empty();
        }
        final BigDecimal value;
        try {
            value = new BigDecimal(trimmed);
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
        if (value.stripTrailingZeros().scale() > 0) {
            return Optional.empty();
        }
        if (value.compareTo(MIN_AMOUNT) < 0 || value.compareTo(MAX_AMOUNT) > 0) {
            return Optional.empty();
        }
        return Optional.of(value.setScale(2, RoundingMode.UNNECESSARY));
    }
}
