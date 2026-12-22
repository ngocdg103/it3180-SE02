package com.bluemoon.dao;

import static org.junit.jupiter.api.Assertions.*;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import com.bluemoon.services.AgencyReportResult.Status;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgencyReportDAOTest {
    @TempDir Path temp;
    AgencyReportSyntheticSource source() throws Exception {
        Path fixture = temp.resolve("fixture.sql"); Files.writeString(fixture, "-- synthetic only\n");
        String sha = HexFormat.of().formatHex(AgencyReportSyntheticSource.digest().digest(Files.readAllBytes(fixture)));
        return AgencyReportSyntheticSource.verify("agency_unit_test", "SYNTHETIC_TEST_ONLY:UNIT", fixture, sha,
                Set.of(1L), Set.of("H1"), true);
    }
    AgencyReportScope scope() { return new AgencyReportScope(List.of("H1"), List.of(ResidenceStatus.THUONG_TRU)); }
    @Test void manifestRequiresPinnedFixtureAndExplicitIsolation() throws Exception {
        var good = source(); Path fixture = temp.resolve("fixture.sql");
        assertThrows(IOException.class, () -> AgencyReportSyntheticSource.verify(good.catalog(), good.reference(), fixture,
                good.hash(), Set.of(1L), Set.of("H1"), false));
        Files.writeString(fixture, "changed");
        assertThrows(IOException.class, () -> AgencyReportSyntheticSource.verify(good.catalog(), good.reference(), fixture,
                good.hash(), Set.of(1L), Set.of("H1"), true));
        assertEquals("AgencyReportSyntheticSource[redacted]", good.toString());
    }
    @Test void wrongCatalogClosesWithoutResidentIo() throws Exception {
        var closed = new AtomicBoolean(); var queries = new AtomicInteger();
        Connection c = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Connection.class}, (p,m,a) -> {
            if (m.getName().equals("getCatalog")) { return "production"; }
            if (m.getName().equals("close")) { closed.set(true); return null; }
            queries.incrementAndGet(); throw new AssertionError("Unexpected database operation");
        });
        var result = new AgencyReportDAO(w -> c, source()).snapshot(scope(), new AgencyReportWork());
        assertEquals(Status.INCOMPLETE_DATA, result.status()); assertNull(result.payload());
        assertTrue(closed.get()); assertEquals(0, queries.get());
    }
    @Test void cancelledOrExpiredWorkNeverAcquiresConnection() throws Exception {
        var acquisitions = new AtomicInteger();
        var dao = new AgencyReportDAO(w -> { acquisitions.incrementAndGet(); throw new SQLException(); }, source());
        var cancelled = new AgencyReportWork(); cancelled.cancel();
        assertEquals(Status.TIMEOUT, dao.snapshot(scope(), cancelled).status());
        var nanos = new AtomicLong(); var expired = new AgencyReportWork(nanos::get);
        nanos.set(30_000_000_001L);
        assertEquals(Status.TIMEOUT, dao.snapshot(scope(), expired).status());
        assertEquals(0, acquisitions.get());
    }
    @Test void sqlErrorsDoNotExposeDriverPayload() throws Exception {
        var dao = new AgencyReportDAO(w -> { throw new SQLException("SECRET name path SQL password"); }, source());
        var result = dao.snapshot(scope(), new AgencyReportWork());
        assertEquals(Status.SYSTEM_ERROR, result.status()); assertNull(result.payload());
        assertFalse(result.toString().contains("SECRET"));
    }
    @Test void wrappedSocketAcquisitionTimeoutHasSafeTimeoutOutcome() throws Exception {
        var dao=new AgencyReportDAO(w->{throw new SQLException("private driver details","08S01",new java.net.SocketTimeoutException());},source());
        var result=dao.snapshot(scope(),new AgencyReportWork());
        assertEquals(Status.TIMEOUT,result.status());assertNull(result.payload());
        assertFalse(result.toString().contains("private"));
    }
    @Test void nullInputFailsWithoutIo() throws Exception {
        var dao = new AgencyReportDAO(w -> { fail("No I/O"); return null; }, source());
        assertEquals(Status.VALIDATION_ERROR, dao.snapshot(null, new AgencyReportWork()).status());
        assertEquals(Status.VALIDATION_ERROR, dao.snapshot(scope(), null).status());
    }
    @Test void scratchExactBoundaryAcceptedAndPlusOneRefusedBeforeGrowth() {
        var budget = new AgencyReportDAO.Budget(); budget.reserve(16_777_216L);
        assertEquals(16_777_216L, budget.used);
        var error = assertThrows(AgencyReportDAO.Refusal.class, () -> budget.reserve(1));
        assertEquals(Status.RESOURCE_LIMIT, error.status); assertEquals(16_777_216L, budget.used);
    }
}
