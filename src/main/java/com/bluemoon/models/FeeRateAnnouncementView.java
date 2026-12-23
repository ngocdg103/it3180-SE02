package com.bluemoon.models;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Canonical CR-024 / US-024 immutable read DTO for a building-wide fee-rate announcement.
 *
 * <p>Contains tariff metadata only (no internal actor IDs, household PII, or credentials).
 * {@code oldRate} is an immutable chronological predecessor snapshot captured at publication time
 * ({@code null} for initial pricing; never presented as zero and never retroactively rewritten
 * if an out-of-order rate is later inserted).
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
        Instant publishedAt
) {
    public FeeRateAnnouncementView {
        if (announcementId <= 0) { throw new IllegalArgumentException("announcementId must be positive"); }
        if (feeRateId <= 0) { throw new IllegalArgumentException("feeRateId must be positive"); }
        if (feeTypeCode == null || feeTypeCode.isBlank()) { throw new IllegalArgumentException("feeTypeCode is required"); }
        if (feeTypeName == null || feeTypeName.isBlank()) { throw new IllegalArgumentException("feeTypeName is required"); }
        Objects.requireNonNull(calculationMethod, "calculationMethod");
        Objects.requireNonNull(newRate, "newRate");
        if (newRate.signum() <= 0) { throw new IllegalArgumentException("newRate must be positive"); }
        if (oldRate != null && oldRate.signum() <= 0) { throw new IllegalArgumentException("oldRate must be positive when present"); }
        Objects.requireNonNull(effectiveDate, "effectiveDate");
        Objects.requireNonNull(publishedAt, "publishedAt");
        feeTypeCode = feeTypeCode.trim();
        feeTypeName = feeTypeName.trim();
    }

    public boolean isInitialRate() {
        return oldRate == null;
    }
}
