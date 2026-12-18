package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.dao.FinanceReportRepository.*;
import com.bluemoon.models.*;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import static com.bluemoon.services.FinanceReportService.*;
import static com.bluemoon.services.FinanceReportServiceTest.*;
import static org.junit.jupiter.api.Assertions.*;

class FinanceReportContractTest {
    @BeforeEach void login() { SessionContext.setCurrentUser(actor(Role.ADMIN)); }
    @AfterEach void logout() { SessionContext.clear(); }
    @FunctionalInterface interface PeriodRead { List<String> run() throws SQLException,FinanceReportException; }
    static FinanceReportService periods(PeriodRead read) {
        return new FinanceReportServiceImpl(new FinanceReportRepository() {
            public List<String> listIssuedPeriods() throws SQLException,FinanceReportException { return read.run(); }
            public PeriodSnapshot readPeriodSnapshot(String period) { throw new AssertionError("Report must not be read by period listing"); }
        });
    }
    @Test void guardedPeriodListingCopiesRealOrderedChoicesAndAcceptsVerifiedEmpty() {
        var choices=new ArrayList<>(List.of("2026-12","2026-11")); var calls=new AtomicInteger();
        var result=periods(() -> { calls.incrementAndGet(); return choices; }).listIssuedPeriods(); choices.clear();
        assertEquals(Outcome.SUCCESS,result.outcome()); assertEquals(List.of("2026-12","2026-11"),result.periods());
        assertEquals(1,calls.get()); assertThrows(UnsupportedOperationException.class,() -> result.periods().clear());
        assertEquals(List.of(),periods(List::of).listIssuedPeriods().periods());
    }
    @Test void malformedMissingDuplicateOrUnorderedChoicesFailClosed() {
        for(List<String> choices:Arrays.<List<String>>asList(null,List.of("2026-13"),Arrays.asList("2026-12",null),
                List.of("2026-11","2026-12"),List.of("2026-12","2026-12"))) {
            var result=periods(() -> choices).listIssuedPeriods(); assertEquals(Outcome.INCOMPLETE_DATA,result.outcome()); assertNull(result.periods());
        }
    }
    @Test void periodListingDeniesBeforeIoAndFencesChangedSessionAndSqlFailure() {
        SessionContext.clear(); var denied=periods(() -> { fail("Read before guard"); return null; }).listIssuedPeriods();
        assertEquals(Outcome.DENIED,denied.outcome()); assertNull(denied.periods());
        SessionContext.setCurrentUser(actor(Role.RESIDENT)); assertEquals(Outcome.DENIED,periods(List::of).listIssuedPeriods().outcome());
        SessionContext.setCurrentUser(actor(Role.ADMIN));
        var stale=periods(() -> { SessionContext.setCurrentUser(actor(Role.ADMIN)); return List.of("2026-12"); }).listIssuedPeriods();
        assertEquals(Outcome.DENIED,stale.outcome()); assertNull(stale.periods());
        var failure=periods(() -> { throw new SQLException("secret"); }).listIssuedPeriods();
        assertEquals(Outcome.SYSTEM_ERROR,failure.outcome()); assertNull(failure.periods()); assertFalse(failure.toString().contains("secret"));
    }
    @Test void resultInvariantsForbidPartialPayloadsOnEveryFailureOutcome() {
        var report=fixture(); assertThrows(IllegalArgumentException.class,() -> new Result(Outcome.SUCCESS,null));
        assertThrows(IllegalArgumentException.class,() -> new PeriodsResult(Outcome.SUCCESS,null));
        for(var outcome:Outcome.values()) if(outcome!=Outcome.SUCCESS) {
            assertNull(new Result(outcome,null).report()); assertNull(new PeriodsResult(outcome,null).periods());
            assertThrows(IllegalArgumentException.class,() -> new Result(outcome,report));
            assertThrows(IllegalArgumentException.class,() -> new PeriodsResult(outcome,List.of()));
        }
    }
    @Test void fakeRepositoryReadsOnlyChosenPeriodAndDoesNotAlterSource() {
        var source=new HashMap<String,PeriodSnapshot>(); source.put(PERIOD,fixture()); source.put("2025-01",snapshot("2025-01",List.of()));
        var before=new HashMap<>(source); var calls=new AtomicInteger();
        assertEquals(Outcome.SUCCESS,service(period -> { calls.incrementAndGet(); return source.get(period); }).summarizePeriod(PERIOD).outcome());
        assertEquals(1,calls.get()); assertEquals(before,source);
    }
    @Test void sourceDtoRemainsImmutableAndExposesOnlyApprovedDetailFields() {
        var rows=new ArrayList<>(fixture().details()); var source=snapshot(PERIOD,rows); rows.clear();
        assertEquals(3,source.invoiceCount()); assertThrows(UnsupportedOperationException.class,() -> source.details().clear());
        assertEquals(Set.of("invoiceId","householdCode","apartmentCode","snapshotArea","snapshotResidentCount",
                "billed","paid","signedRemaining","debt","surplus","storedStatus","lastPaidOn"),
                Arrays.stream(DetailRow.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).collect(java.util.stream.Collectors.toSet()));
    }
}
