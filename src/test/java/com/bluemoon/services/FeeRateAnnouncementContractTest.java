package com.bluemoon.services;

import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FeeRateAnnouncementContractTest {
    private static final Instant NOW = Instant.parse("2026-12-23T05:00:00Z");

    @AfterEach
    void clear() {
        SessionContext.clear();
    }

    @Test
    void immutableAnnouncementDtoAllowsNullOldRateAndRejectsInvalidAmounts() {
        var initial = new FeeRateAnnouncementView(1L, 10L, "PHI_QL", "Phí quản lý",
                ChargeMethod.THEO_DIEN_TICH, null, new BigDecimal("7000.00"),
                LocalDate.of(2027, 1, 1), "Đơn giá khởi tạo", NOW);
        assertNull(initial.oldRate());
        assertEquals(new BigDecimal("7000.00"), initial.newRate());

        assertThrows(IllegalArgumentException.class, () -> new FeeRateAnnouncementView(
                1L, 10L, "PHI_QL", "Phí quản lý", ChargeMethod.THEO_DIEN_TICH,
                BigDecimal.ZERO, new BigDecimal("7000.00"), LocalDate.of(2027, 1, 1), null, NOW));
        assertThrows(IllegalArgumentException.class, () -> new FeeRateAnnouncementView(
                1L, 10L, "PHI_QL", "Phí quản lý", ChargeMethod.THEO_DIEN_TICH,
                null, BigDecimal.ZERO, LocalDate.of(2027, 1, 1), null, NOW));
    }

    @Test
    void rbacAllowsAllAuthenticatedToViewAndRestrictsExportToStaff() {
        var authz = new RoleBasedAuthorizationService(null);
        // Unauthenticated denied
        assertFalse(authz.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW));
        assertFalse(authz.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT));

        // RESIDENT: VIEW allowed, EXPORT denied
        SessionContext.setCurrentUser(new Account(3L, "res1", "Cư dân 1", Role.RESIDENT));
        assertTrue(authz.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW));
        assertFalse(authz.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT));

        // ACCOUNTANT & ADMIN: both allowed
        SessionContext.setCurrentUser(new Account(2L, "acc1", "Kế toán", Role.ACCOUNTANT));
        assertTrue(authz.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW));
        assertTrue(authz.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT));

        SessionContext.setCurrentUser(new Account(1L, "admin", "BQT", Role.ADMIN));
        assertTrue(authz.canAccess(Permission.RATE_ANNOUNCEMENT_VIEW));
        assertTrue(authz.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT));
    }
}
