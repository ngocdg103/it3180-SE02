package com.bluemoon.dao;

import com.bluemoon.models.VehicleType;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * US-022 QA-CFG-01: Transaction-consistent vehicle billing configuration loaded after fence acquisition.
 * No synthetic prices or activation settings are hardcoded in production logic.
 */
public record VehicleBillingConfig(
        YearMonth activationPeriod,
        boolean featureEnabled,
        String configVersion,
        Map<VehicleType, String> typeToFeeCode,
        List<String> legacyReplacementCodes) {
    public VehicleBillingConfig {
        Objects.requireNonNull(activationPeriod, "activationPeriod");
        if (configVersion == null || configVersion.isBlank() || configVersion.length() > 40) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        typeToFeeCode = Map.copyOf(Objects.requireNonNull(typeToFeeCode, "typeToFeeCode"));
        legacyReplacementCodes = List.copyOf(Objects.requireNonNull(legacyReplacementCodes, "legacyReplacementCodes"));
    }

    public boolean isActiveFor(YearMonth period) {
        Objects.requireNonNull(period, "period");
        return featureEnabled && !period.isBefore(activationPeriod);
    }

    public boolean isCompleteForActivePeriod() {
        return typeToFeeCode.containsKey(VehicleType.MOTO)
                && typeToFeeCode.containsKey(VehicleType.CAR)
                && !typeToFeeCode.get(VehicleType.MOTO).isBlank()
                && !typeToFeeCode.get(VehicleType.CAR).isBlank()
                && !typeToFeeCode.get(VehicleType.MOTO).equals(typeToFeeCode.get(VehicleType.CAR));
    }
}
