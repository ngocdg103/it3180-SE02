package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.dao.AgencyReportSourceSnapshot;
import com.bluemoon.models.*;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AgencyReportJdbcAuditTest {
    private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
    private static final Account ADMIN = new Account(1L, "admin", "Admin", Role.ADMIN);

    @AfterEach
    void clearSession() {
        SessionContext.clear();
    }

    @Test
    void mysqlFactoryRejectsCompetingUrlTimeoutOrMultiQueryParams() {
        assertThrows(IllegalArgumentException.class, () -> AgencyReportJdbcAudit.validateUrl(
                "jdbc:mysql://127.0.0.1:3306/db_test?connectTimeout=60000"));
        assertThrows(IllegalArgumentException.class, () -> AgencyReportJdbcAudit.validateUrl(
                "jdbc:mysql://127.0.0.1:3306/db_test?socketTimeout=60000"));
        assertThrows(IllegalArgumentException.class, () -> AgencyReportJdbcAudit.validateUrl(
                "jdbc:mysql://127.0.0.1:3306/db_test?autoReconnect=true"));
        assertThrows(IllegalArgumentException.class, () -> AgencyReportJdbcAudit.validateUrl(
                "jdbc:mysql://127.0.0.1:3306/db_test?allowMultiQueries=true"));
        assertDoesNotThrow(() -> AgencyReportJdbcAudit.validateUrl(
                "jdbc:mysql://127.0.0.1:3306/db_test?useSSL=false"));
    }

    @Test
    void appendThrowsNotWrittenWhenConnectionFailsBeforeExecute() {
        var jdbc = new AgencyReportJdbcAudit(timeoutMs -> {
            assertTrue(timeoutMs > 0 && timeoutMs <= AgencyReportJdbcAudit.MAX_TIMEOUT_MILLIS);
            throw new SQLException("connect refused");
        });
        SessionContext.setCurrentUser(ADMIN);
        var guard = new AgencyReportSessionGuard(new RoleBasedAuthorizationService(null));
        var lease = guard.capture();
        var audit = new AgencyReportAudit(jdbc, jdbc, guard, Clock.fixed(NOW, ZoneOffset.UTC));
        var result = audit.append(lease, UUID.randomUUID(), AuditOutcome.STARTED, 2, null, new AgencyReportWork());
        assertEquals(AgencyReportResult.Status.AUDIT_ERROR, result.status());
        assertEquals(AgencyReportResult.Field.AUDIT, result.field());
    }

    @Test
    void appendReturnsUnknownWhenExecuteUpdateFailsAmbiguously() {
        var jdbc = new AgencyReportJdbcAudit(timeoutMs -> fakeConnection(new ArrayList<>(), true, false));
        SessionContext.setCurrentUser(ADMIN);
        var guard = new AgencyReportSessionGuard(new RoleBasedAuthorizationService(null));
        var lease = guard.capture();
        var audit = new AgencyReportAudit(jdbc, jdbc, guard, Clock.fixed(NOW, ZoneOffset.UTC));
        var result = audit.append(lease, UUID.randomUUID(), AuditOutcome.SUCCESS, 1, null, new AgencyReportWork());
        assertEquals(AgencyReportResult.Status.UNKNOWN, result.status());
        assertEquals(AgencyReportResult.Field.AUDIT, result.field());
    }

    @Test
    void appendAndLookupReconcileRequestStatesWithoutResidentData() throws Exception {
        var stored = new ArrayList<Map<Integer, Object>>();
        var jdbc = new AgencyReportJdbcAudit(timeoutMs -> fakeConnection(stored, false, false));
        SessionContext.setCurrentUser(ADMIN);
        var guard = new AgencyReportSessionGuard(new RoleBasedAuthorizationService(null));
        var audit = new AgencyReportAudit(jdbc, jdbc, guard, Clock.fixed(NOW, ZoneOffset.UTC));
        var row = new AgencyReportRow(101L, "Nguyen Van A", "H01", "P101", ResidenceStatus.THUONG_TRU);
        var snapshot = new AgencyReportSourceSnapshot(List.of(row), NOW, "fp-101");
        var scope = new AgencyReportScope(List.of("H01"), List.of(ResidenceStatus.THUONG_TRU));
        var service = new AgencyReportServiceImpl((s, w) -> AgencyReportResult.success(snapshot), guard, audit);

        var preview = service.preview(scope);
        assertEquals(AgencyReportResult.Status.SUCCESS, preview.status());
        UUID requestId = UUID.randomUUID();
        var export = service.exportResidentsWithScope(new AgencyReportRequest(
                preview.payload().previewToken(), List.of(101L), requestId));
        assertEquals(AgencyReportResult.Status.SUCCESS, export.status());
        assertEquals(2, stored.size());
        assertEquals("STARTED", stored.get(0).get(8));
        assertEquals("SUCCESS", stored.get(1).get(8));
        for (var params : stored) {
            assertEquals("AGENCY_REPORT_GENERATE", params.get(5));
            assertEquals(AgencyReportLimits.REFERENCE, params.get(7));
            String afterJson = String.valueOf(params.get(10));
            assertTrue(afterJson.contains(requestId.toString()));
            assertFalse(afterJson.contains("Nguyen Van A"));
            assertFalse(afterJson.contains("H01"));
            assertFalse(afterJson.contains("fp-101"));
        }

        // Durable lookup reports SUCCESS for the completed requestId across new service instances.
        assertEquals(AgencyReportAudit.RequestState.SUCCESS, jdbc.find(requestId, new AgencyReportWork()));
        assertEquals(AgencyReportAudit.RequestState.ABSENT, jdbc.find(UUID.randomUUID(), new AgencyReportWork()));
        export.payload().close();
        service.close();
    }

    @Test
    void lookupMapsStartedFailedAndUnknownStates() throws Exception {
        var stored = new ArrayList<Map<Integer, Object>>();
        var jdbc = new AgencyReportJdbcAudit(timeoutMs -> fakeConnection(stored, false, false));
        UUID reqStarted = UUID.randomUUID();
        UUID reqFailed = UUID.randomUUID();
        stored.add(Map.of(5, "AGENCY_REPORT_GENERATE", 7, AgencyReportLimits.REFERENCE,
                8, "STARTED", 10, "{\"request_id\":\"" + reqStarted + "\"}"));
        stored.add(Map.of(5, "AGENCY_REPORT_GENERATE", 7, AgencyReportLimits.REFERENCE,
                8, "STARTED", 10, "{\"request_id\":\"" + reqFailed + "\"}"));
        stored.add(Map.of(5, "AGENCY_REPORT_GENERATE", 7, AgencyReportLimits.REFERENCE,
                8, "FAILED", 10, "{\"request_id\":\"" + reqFailed + "\"}"));

        assertEquals(AgencyReportAudit.RequestState.STARTED, jdbc.find(reqStarted, new AgencyReportWork()));
        assertEquals(AgencyReportAudit.RequestState.FAILED, jdbc.find(reqFailed, new AgencyReportWork()));

        var expired = new AgencyReportWork();
        expired.cancel();
        assertThrows(SQLException.class, () -> jdbc.find(reqStarted, expired));
    }

    private static Connection fakeConnection(List<Map<Integer, Object>> stored, boolean failExecute, boolean failLookup) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "setAutoCommit", "setReadOnly", "close" -> null;
                    case "prepareStatement" -> fakeStatement(String.valueOf(args[0]), stored, failExecute, failLookup);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PreparedStatement fakeStatement(String sql, List<Map<Integer, Object>> stored,
                                                   boolean failExecute, boolean failLookup) {
        var bound = new HashMap<Integer, Object>();
        return (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                new Class<?>[] { PreparedStatement.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "setQueryTimeout" -> {
                        int seconds = (Integer) args[0];
                        assertTrue(seconds >= 1 && seconds <= AgencyReportJdbcAudit.MAX_STATEMENT_TIMEOUT_SECONDS);
                        yield null;
                    }
                    case "setFetchSize", "close" -> null;
                    case "setObject", "setLong", "setString" -> { bound.put((Integer) args[0], args[1]); yield null; }
                    case "executeUpdate" -> {
                        if (failExecute) { throw new SQLException("ambiguous write failure"); }
                        stored.add(new HashMap<>(bound));
                        yield 1;
                    }
                    case "executeQuery" -> {
                        if (failLookup) { throw new SQLException("lookup failed"); }
                        String reqId = String.valueOf(bound.get(3));
                        var matches = stored.stream()
                                .filter(r -> String.valueOf(r.get(10)).contains(reqId))
                                .map(r -> String.valueOf(r.get(8)))
                                .toList();
                        yield fakeResultSet(matches);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static ResultSet fakeResultSet(List<String> outcomes) {
        var index = new AtomicInteger(-1);
        return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(), new Class<?>[] { ResultSet.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> index.incrementAndGet() < outcomes.size();
                    case "getString" -> outcomes.get(index.get());
                    case "close" -> null;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
