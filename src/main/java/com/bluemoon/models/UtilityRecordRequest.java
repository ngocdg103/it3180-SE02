package com.bluemoon.models;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** US-023 manual utility obligation creation request (U-Q4, F2 1–50 Unicode code points). */
public record UtilityRecordRequest(
        UUID requestId,
        UtilityProvider provider,
        String externalInvoiceNumber,
        String maHo,
        String period,
        BigDecimal amount) {
    public static final int MAX_INVOICE_CODE_POINTS = 50;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999999999999.00");

    public UtilityRecordRequest {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(provider, "provider");
        externalInvoiceNumber = normalizeInvoiceKey(externalInvoiceNumber);
        if (maHo == null || maHo.isBlank() || maHo.length() > 20
                || period == null || !period.matches("^[0-9]{4}-(0[1-9]|1[0-2])$")) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        amount = BillingMoney.requireWholeVnd(amount, "amount");
        if (amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }

    /**
     * Trims surrounding Unicode whitespace/space separators only; preserves case, leading zeros,
     * and internal spaces; validates 1..50 Unicode code points (distinct from UTF-16 code units).
     */
    public static String normalizeInvoiceKey(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        int start = 0;
        int end = raw.length();
        while (start < end) {
            int cp = raw.codePointAt(start);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) { break; }
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = raw.codePointBefore(end);
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp)) { break; }
            end -= Character.charCount(cp);
        }
        String trimmed = raw.substring(start, end);
        int codePoints = trimmed.codePointCount(0, trimmed.length());
        if (codePoints < 1 || codePoints > MAX_INVOICE_CODE_POINTS) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        // QA-US023-BLK-02: reject internal ISO control characters (NUL, tab, newline, DEL, C1 controls).
        if (trimmed.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        return trimmed;
    }
}
