package com.bluemoon.services;

import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UtilityContractTest {
    private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");

    @AfterEach
    void clear() {
        SessionContext.clear();
    }

    @Test
    void invoiceKeyNormalizesOuterUnicodeWhitespaceAndEnforces1To50CodePoints() {
        assertEquals("000Ab-01", UtilityRecordRequest.normalizeInvoiceKey(" \u00A0000Ab-01\u3000 "));
        assertEquals("A B", UtilityRecordRequest.normalizeInvoiceKey(" A B "));
        assertEquals("a", UtilityRecordRequest.normalizeInvoiceKey("a"));
        String fiftySupplementary = "\uD83D\uDE00".repeat(50); // 100 UTF-16 code units, 50 Unicode code points!
        assertEquals(100, fiftySupplementary.length());
        assertEquals(fiftySupplementary, UtilityRecordRequest.normalizeInvoiceKey(fiftySupplementary));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey(""));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("   "));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("\uD83D\uDE00".repeat(51)));
        // QA-US023-BLK-02: reject internal ISO control characters (NUL, tab, newline, DEL, C1).
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("A\u0000B"));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("A\tB"));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("A\nB"));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("A\rB"));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("A\u007FB"));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("A\u0085B"));
        assertThrows(IllegalArgumentException.class, () -> UtilityRecordRequest.normalizeInvoiceKey("A\u009FB"));
    }

    @Test
    void recordRequestAndObligationViewEnforceWholeVndAndConfirmationInvariants() {
        var req = new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.PWR_DEMO,
                "000Ab-01", "H-DEMO", "2027-01", new BigDecimal("250000.00"));
        assertEquals(new BigDecimal("250000.00"), req.amount());
        assertThrows(IllegalArgumentException.class, () -> new UtilityRecordRequest(
                UUID.randomUUID(), UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "2027-01", BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new UtilityRecordRequest(
                UUID.randomUUID(), UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "2027-01", new BigDecimal("100.50")));

        // PAID without confirmation fails closed (INCOMPLETE_DATA)
        assertThrows(IllegalArgumentException.class, () -> new UtilityObligationView(
                1, UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "P0001", "2027-01",
                new BigDecimal("250000.00"), UtilityStatus.PAID, 1, 2, NOW, Optional.empty()));
    }

    @Test
    void filterBoundsResultInvariantsAndRbacMatrix() {
        var filter = new UtilityFilter(null, null, null, null, 0, UtilityFilter.DEFAULT_PAGE_SIZE);
        assertEquals(50, filter.pageSize());
        assertThrows(IllegalArgumentException.class, () -> new UtilityFilter(null, null, null, null, 0, 101));
        assertThrows(IllegalArgumentException.class, () -> new UtilityFilter(null, "2027-13", null, null, 0, 10));

        var ok = UtilityResult.success(new UtilityPage<UtilityObligationView>(List.of(), 0, 50, 0, false));
        assertEquals(UtilityResult.Status.SUCCESS, ok.status());
        assertThrows(IllegalArgumentException.class, () -> new UtilityResult<>(
                UtilityResult.Status.CONFLICT, "bad", UtilityResult.ConflictReason.PAYLOAD_MISMATCH, UtilityField.INVOICE_NUMBER));

        var authz = new RoleBasedAuthorizationService(null);
        SessionContext.setCurrentUser(new Account(2, "acc", "Accountant", Role.ACCOUNTANT));
        assertTrue(authz.canAccess(Permission.UTILITY_VIEW));
        assertTrue(authz.canAccess(Permission.UTILITY_OBLIGATION_CREATE));
        assertTrue(authz.canAccess(Permission.UTILITY_FULL_CONFIRM));

        SessionContext.setCurrentUser(new Account(1, "admin", "Admin", Role.ADMIN));
        assertTrue(authz.canAccess(Permission.UTILITY_VIEW));
        assertFalse(authz.canAccess(Permission.UTILITY_OBLIGATION_CREATE));
        assertFalse(authz.canAccess(Permission.UTILITY_FULL_CONFIRM));

        SessionContext.setCurrentUser(new Account(3, "res", "Resident", Role.RESIDENT));
        assertFalse(authz.canAccess(Permission.UTILITY_VIEW));
    }
}
