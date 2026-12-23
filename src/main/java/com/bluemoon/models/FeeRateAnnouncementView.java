package com.bluemoon.models;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * CR-024 / US-024 immutable resident-facing fee rate change announcement DTO.
 * Excludes internal actor identifiers, household PII, and credentials.
 */
public record FeeRateAnnouncementView(
        long announcementId,
        long feeRateId,
        String feeTypeCode,
        String feeTypeName,
        ChargeMethod calculationMethod,
        BigDecimal oldRate,
        BigDecimal newRate,
        LocalDate effectiveDate,
        String reason,
        Instant publishedAt) {
    public FeeRateAnnouncementView {
        if (announcementId <= 0 || feeRateId <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        if (feeTypeCode == null || feeTypeCode.isBlank() || feeTypeCode.length() > 20
                || feeTypeName == null || feeTypeName.isBlank() || feeTypeName.length() > 100) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(calculationMethod, "calculationMethod");
        if (oldRate != null && oldRate.signum() <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        if (newRate == null || newRate.signum() <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(effectiveDate, "effectiveDate");
        if (reason != null && reason.length() > 255) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        Objects.requireNonNull(publishedAt, "publishedAt");
    }
}
