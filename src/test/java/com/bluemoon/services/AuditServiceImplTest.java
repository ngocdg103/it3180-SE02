package com.bluemoon.services;

import com.bluemoon.config.AppShellDatabaseFixture;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditQuery;
import com.bluemoon.models.Role;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

/** The DAO points at an unreachable server: any DB access would turn into SYSTEM_ERROR, not the asserted result. */
class AuditServiceImplTest {
    private final AuditService service = new AuditServiceImpl(dao(), new RoleBasedAuthorizationService(null));

    private static AuditLogDAO dao() {
        try { return new AuditLogDAO(AppShellDatabaseFixture.unavailable()); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    @AfterEach void logout() { SessionContext.clear(); }

    @ParameterizedTest @EnumSource(value = Role.class, names = {"ACCOUNTANT", "RESIDENT"})
    void ac02NonAdminIsDeniedBeforeAnyRead(Role role) {
        SessionContext.setCurrentUser(new Account(5, "u", "U", role));
        assertThrows(AccessDeniedException.class, () -> service.search(AuditQuery.firstPage(null, null, null)));
    }

    @Test void ac02NoSessionIsDenied() {
        assertThrows(AccessDeniedException.class, () -> service.search(AuditQuery.firstPage(null, null, null)));
    }

    @Test void ac03ReversedDateRangeIsAValidationError() {
        SessionContext.setCurrentUser(new Account(1, "admin", "Admin", Role.ADMIN));
        var result = service.search(AuditQuery.firstPage(null, LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 8)));
        assertEquals(AuditLogResult.Status.VALIDATION_ERROR, result.status());
        assertTrue(result.fieldErrors().containsKey("date_range"));
    }

    @Test void invalidPagingIsAValidationError() {
        SessionContext.setCurrentUser(new Account(1, "admin", "Admin", Role.ADMIN));
        assertEquals(AuditLogResult.Status.VALIDATION_ERROR, service.search(new AuditQuery(null, null, null, 0, 20)).status());
        assertEquals(AuditLogResult.Status.VALIDATION_ERROR, service.search(new AuditQuery(null, null, null, 1, 101)).status());
    }

    @Test void databaseFailureIsASystemErrorNotAnEmptyList() {
        SessionContext.setCurrentUser(new Account(1, "admin", "Admin", Role.ADMIN));
        assertEquals(AuditLogResult.Status.SYSTEM_ERROR, service.search(AuditQuery.firstPage(null, null, null)).status());
    }
}
