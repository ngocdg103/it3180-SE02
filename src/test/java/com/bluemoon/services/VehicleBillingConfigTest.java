package com.bluemoon.services;

import com.bluemoon.dao.VehicleBillingConfig;
import com.bluemoon.models.VehicleType;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** US-022 QA-CFG-01 deterministic configuration boundary & fail-closed tests. */
class VehicleBillingConfigTest {
    @Test
    void activationPeriodAndFeatureFlagControlActiveState() {
        var cfg = new VehicleBillingConfig(
                YearMonth.of(2027, 1), true, "US022-SYNTH-2027-01",
                Map.of(VehicleType.MOTO, "GUI_XE_MOTO", VehicleType.CAR, "GUI_XE_CAR"),
                List.of("PHI_GUI_XE"));
        assertFalse(cfg.isActiveFor(YearMonth.of(2026, 12)));
        assertTrue(cfg.isActiveFor(YearMonth.of(2027, 1)));
        assertTrue(cfg.isActiveFor(YearMonth.of(2027, 2)));
        assertTrue(cfg.isCompleteForActivePeriod());
        assertEquals(List.of("PHI_GUI_XE"), cfg.legacyReplacementCodes());

        var disabled = new VehicleBillingConfig(
                YearMonth.of(2027, 1), false, "US022-SYNTH-2027-01",
                Map.of(VehicleType.MOTO, "GUI_XE_MOTO", VehicleType.CAR, "GUI_XE_CAR"),
                List.of("PHI_GUI_XE"));
        assertFalse(disabled.isActiveFor(YearMonth.of(2027, 1)));
    }

    @Test
    void missingOrDuplicateTypeToFeeMappingFailsCompletenessCheck() {
        var missingCar = new VehicleBillingConfig(
                YearMonth.of(2027, 1), true, "US022-SYNTH-2027-01",
                Map.of(VehicleType.MOTO, "GUI_XE_MOTO"), List.of("PHI_GUI_XE"));
        assertFalse(missingCar.isCompleteForActivePeriod());

        var duplicateCode = new VehicleBillingConfig(
                YearMonth.of(2027, 1), true, "US022-SYNTH-2027-01",
                Map.of(VehicleType.MOTO, "GUI_XE_MOTO", VehicleType.CAR, "GUI_XE_MOTO"), List.of("PHI_GUI_XE"));
        assertFalse(duplicateCode.isCompleteForActivePeriod());
    }
}
