package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Real restricted Service/DAO/audit path; official disposable fixture only. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST", matches="1")
@EnabledIfEnvironmentVariable(named="BLUEMOON_US023_IT_ISOLATED", matches="1")
@Timeout(40)
class UtilityServiceMySqlIT {
    @AfterEach void clear() { FeeCategorySessionFixture.use(null); }

    @Test void restrictedServicePersistsAtomicAuditAndImmutableReceipts() throws Exception {
        var connections = new DatabaseConnection(DatabaseConfig.load());
        try (var connection = connections.getConnection()) {
            TrustedFixtureGuard.verify(connection);
        }
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var service = new UtilityServiceImpl(new UtilityDAO(connections),
                new RoleBasedAuthorizationService(null), Clock.fixed(Instant.parse("2030-01-02T00:00:00Z"), ZoneOffset.UTC));
        var request = new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.WATER_DEMO,
                "000Service-" + UUID.randomUUID(), "H-DEMO", "2030-01", new BigDecimal("250000.00"));
        var created = service.recordObligation(request);
        assertEquals(UtilityResult.Status.SUCCESS, created.status());
        assertEquals(UtilityStatus.UNPAID, created.payload().status());
        var confirmed = service.confirmFullReceipt(new UtilityConfirmFullRequest(UUID.randomUUID(),
                created.payload().obligationId(), 0));
        assertEquals(UtilityResult.Status.SUCCESS, confirmed.status());
        assertEquals(UtilityStatus.PAID, confirmed.payload().status());
        assertEquals(1, confirmed.payload().version());
        var replay = service.recordObligation(request);
        assertEquals(UtilityResult.Status.SUCCESS, replay.status());
        assertEquals(UtilityStatus.UNPAID, replay.payload().status());
        assertEquals(0, replay.payload().version());
        var current = service.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), request.provider(),
                request.externalInvoiceNumber(), request.maHo(), request.period(), request.amount()));
        assertEquals(UtilityResult.Status.SUCCESS, current.status());
        assertEquals(UtilityStatus.PAID, current.payload().status());
        try (var connection = connections.getConnection(); var query = connection.prepareStatement(
                "SELECT action,after_data FROM audit_logs WHERE object_id=? AND action IN ('UTILITY_OBLIGATION_CREATE','UTILITY_FULL_CONFIRM')")) {
            query.setString(1, Long.toString(created.payload().obligationId()));
            query.setQueryTimeout(5);
            try (var rows = query.executeQuery()) {
                int count = 0;
                while (rows.next()) {
                    count++;
                    assertTrue(rows.getString(2).contains("request_id"));
                    assertFalse(rows.getString(2).contains(request.externalInvoiceNumber()));
                    assertFalse(rows.getString(2).contains("provider_code"));
                }
                assertEquals(2, count);
            }
        }
    }
}
