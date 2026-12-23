package com.bluemoon.services;

import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FeeRateAnnouncementContractTest {

    @Test
    void announcementViewEnforcesInvariantsAndAllowsNullOldRate() {
        var initial = new FeeRateAnnouncementView(
                1L, 10L, "PHI_DV", "Phi dich vu", ChargeMethod.THEO_DIEN_TICH,
                null, new BigDecimal("7000.00"), LocalDate.of(2026, 1, 1),
                "Ap dung ban dau", Instant.parse("2025-12-20T00:00:00Z")
        );
        assertTrue(initial.isInitialRate());
        assertNull(initial.oldRate());

        assertThrows(IllegalArgumentException.class, () -> new FeeRateAnnouncementView(
                0L, 10L, "PHI_DV", "Phi dich vu", ChargeMethod.THEO_DIEN_TICH,
                null, new BigDecimal("7000.00"), LocalDate.of(2026, 1, 1),
                null, Instant.now()
        ));
        assertThrows(IllegalArgumentException.class, () -> new FeeRateAnnouncementView(
                1L, 10L, "PHI_DV", "Phi dich vu", ChargeMethod.THEO_DIEN_TICH,
                BigDecimal.ZERO, new BigDecimal("7000.00"), LocalDate.of(2026, 1, 1),
                null, Instant.now()
        ));
    }

    @Test
    void resultWrapperAndPermissionsMatchCanonicalContract() {
        var ok = FeeRateAnnouncementResult.success(List.of());
        assertTrue(ok.isSuccess());
        assertTrue(ok.data().isPresent());

        var denied = FeeRateAnnouncementResult.<List<FeeRateAnnouncementView>>failure(
                FeeRateAnnouncementResult.Status.DENIED, "Denied");
        assertFalse(denied.isSuccess());
        assertTrue(denied.data().isEmpty());

        assertNotNull(Permission.valueOf("RATE_ANNOUNCEMENT_VIEW"));
        assertNotNull(Permission.valueOf("RATE_ANNOUNCEMENT_EXPORT"));
    }
}
