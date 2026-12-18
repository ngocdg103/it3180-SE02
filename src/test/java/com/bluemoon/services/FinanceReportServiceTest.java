package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.dao.FinanceReportRepository.*;
import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static com.bluemoon.services.FinanceReportService.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class FinanceReportServiceTest {
    static final String PERIOD="2026-12";
    static final Instant AS_OF=Instant.parse("2027-02-01T03:00:00Z");
    static BigDecimal n(String value) { return new BigDecimal(value); }
    static Account actor(Role role) { return new Account(10,"staff","Test",role); }
    static DetailRow row(String id,String apartment,String billed,String paid,ChargeStatus status) {
        var b=n(billed); var p=n(paid); var remaining=b.subtract(p);
        return new DetailRow(id,"H"+apartment,apartment,n("75.25"),3,b,p,remaining,
                remaining.max(BigDecimal.ZERO),remaining.negate().max(BigDecimal.ZERO),status,
                p.signum()==0?null:LocalDate.of(2027,1,3));
    }
    static PeriodSnapshot snapshot(String period,List<DetailRow> rows) {
        BigDecimal b=BigDecimal.ZERO,p=BigDecimal.ZERO,d=BigDecimal.ZERO,s=BigDecimal.ZERO;
        int settled=0;
        for(var row:rows) {
            b=b.add(row.billed()); p=p.add(row.paid()); d=d.add(row.debt()); s=s.add(row.surplus());
            if(row.storedStatus()==ChargeStatus.DA_DONG_DU||row.storedStatus()==ChargeStatus.DONG_THUA) settled++;
        }
        return new PeriodSnapshot(period,AS_OF,rows.size(),settled,b,p,d,s,
                FinanceReportRepository.computeCollectionRate(b,p),b.signum()==0,rows);
    }
    static PeriodSnapshot fixture() {
        return snapshot(PERIOD,List.of(row("A","P01","1000","1200",ChargeStatus.DONG_THUA),
                row("B","P02","2000","500",ChargeStatus.DONG_THIEU),row("C","P03","0","0",ChargeStatus.CHUA_DONG)));
    }
    @FunctionalInterface interface Read { PeriodSnapshot run(String period) throws SQLException,FinanceReportException; }
    static FinanceReportRepository repository(Read read) {
        return new FinanceReportRepository() {
            public List<String> listIssuedPeriods() { throw new AssertionError("Independent period read is forbidden during summarize"); }
            public PeriodSnapshot readPeriodSnapshot(String period) throws SQLException,FinanceReportException { return read.run(period); }
        };
    }
    static FinanceReportServiceImpl service(Read read) { return new FinanceReportServiceImpl(repository(read)); }
    static void refused(FinanceReportService.Outcome expected,FinanceReportService.Result result) {
        assertEquals(expected,result.outcome()); assertNull(result.report());
    }
    static void money(String expected,BigDecimal actual) { assertEquals(0,n(expected).compareTo(actual)); }
    @BeforeEach void login() { SessionContext.setCurrentUser(actor(Role.ACCOUNTANT)); }
    @AfterEach void logout() { SessionContext.clear(); }

    @Test void F16_T01_exactTotalsDetailsAndNoCrossInvoiceNetting() {
        var result=service(period -> fixture()).summarizePeriod(PERIOD); assertEquals(SUCCESS,result.outcome());
        var report=result.report();
        money("3000",report.totalBilled()); money("1700",report.totalPaid()); money("1500",report.totalDebt());
        money("200",report.totalSurplus()); assertEquals(n("56.67"),report.collectionRatePercent());
        assertEquals(3,report.invoiceCount()); assertEquals(1,report.settledInvoiceCount());
        assertEquals(AS_OF,report.asOf()); assertFalse(report.zeroReceivable());
        assertEquals(report.totalBilled().subtract(report.totalPaid()),report.totalDebt().subtract(report.totalSurplus()));
        assertEquals(List.of("A","B","C"),report.details().stream().map(DetailRow::invoiceId).toList());
        money("-200",report.details().get(0).signedRemaining());
        assertEquals(n("75.25"),report.details().get(0).snapshotArea());
        assertEquals(3,report.details().get(0).snapshotResidentCount()); assertNull(report.details().get(2).lastPaidOn());
    }
    @Test void F16_T02_overpaymentAndNextMonthPaymentRetainInvoicePeriod() {
        var report=service(period -> snapshot(period,List.of(fixture().details().get(0)))).summarizePeriod(PERIOD).report();
        assertEquals(n("120.00"),report.collectionRatePercent()); money("1200",report.totalPaid());
        money("0",report.totalDebt()); money("200",report.totalSurplus());
        assertEquals(LocalDate.of(2027,1,3),report.details().get(0).lastPaidOn()); assertEquals(PERIOD,report.kyThu());
    }
    @Test void F16_T03_repeatedReadDoesNotDuplicateOrMixOtherLedgers() {
        var calls=new AtomicInteger(); var source=fixture();
        var service=service(period -> { calls.incrementAndGet(); return source; });
        assertEquals(service.summarizePeriod(PERIOD),service.summarizePeriod(PERIOD)); assertEquals(2,calls.get());
        // No contribution/credit input or side endpoint exists in the ACKed report projection.
        money("1700",service.summarizePeriod(PERIOD).report().totalPaid());
    }
    @Test void F16_T04_oneSnapshotReadNoSeparateCountOrPeriodLookup() {
        var calls=new AtomicInteger(); var canonical=fixture(); var source=new AtomicReference<>(canonical);
        var result=service(period -> {
            assertEquals(PERIOD,period); calls.incrementAndGet(); var old=source.get();
            source.set(snapshot(PERIOD,List.of())); return old;
        }).summarizePeriod(PERIOD);
        assertEquals(1,calls.get()); assertEquals(3,result.report().invoiceCount()); money("3000",result.report().totalBilled());
        assertSame(canonical,result.report(),"Return the canonical validated immutable snapshot without rebuilding financial DTOs");
        assertThrows(UnsupportedOperationException.class,() -> result.report().details().clear());
    }
    @Test void F16_T05_strictPeriodRejectsWithoutIoAndDoesNotDefaultLatest() {
        var calls=new AtomicInteger(); var service=service(period -> { calls.incrementAndGet(); return fixture(); });
        for(String period:Arrays.asList(null,""," ","2026-13","2026-00","26-12","2026-1","2026-12 ",
                " 2026-12","0999-12","0000-01","10000-01","２０２６-１２","2026-12\n","2026-12';--"))
            refused(VALIDATION_ERROR,service.summarizePeriod(period));
        assertEquals(0,calls.get());
        for(String valid:List.of("1000-01","9999-12")) {
            refused(NOT_FOUND,service(period -> { assertEquals(valid,period); throw new FinanceReportException(FinanceReportException.Reason.NOT_FOUND); }).summarizePeriod(valid));
        }
    }
    @Test void F16_T06_nullWrongPeriodAndUnreconciledSourceRefuseWholeReport() {
        refused(INCOMPLETE_DATA,service(period -> null).summarizePeriod(PERIOD));
        refused(INCOMPLETE_DATA,service(period -> snapshot("2025-01",List.of())).summarizePeriod(PERIOD));
        refused(INCOMPLETE_DATA,service(period -> { throw new FinanceReportException(FinanceReportException.Reason.INCOMPLETE_DATA); }).summarizePeriod(PERIOD));
        refused(INCOMPLETE_DATA,service(period -> { throw new IllegalArgumentException("Invalid source projection secret"); }).summarizePeriod(PERIOD));
    }
    @Test void F16_T07_zeroBillingKeepsStoredStatusWithoutReclassifying() {
        for(var status:List.of(ChargeStatus.CHUA_DONG,ChargeStatus.DA_DONG_DU)) {
            var report=service(period -> snapshot(period,List.of(row("Z","P01","0","0",status)))).summarizePeriod(PERIOD).report();
            assertTrue(report.zeroReceivable()); assertEquals(n("0.00"),report.collectionRatePercent());
            assertEquals(status==ChargeStatus.DA_DONG_DU?1:0,report.settledInvoiceCount());
            assertEquals(status,report.details().get(0).storedStatus());
        }
        refused(INCOMPLETE_DATA,service(period -> snapshot(period,List.of(row("Z","P01","0","1",ChargeStatus.DONG_THUA)))).summarizePeriod(PERIOD));
    }
    @Test void F16_T08_aggregateBeyondStoragePrecisionIsExact() {
        var rows=new ArrayList<DetailRow>();
        for(int i=0;i<1001;i++) rows.add(row("I"+i,String.format(Locale.ROOT,"P%04d",i),"99999999999999999","0",ChargeStatus.CHUA_DONG));
        var report=service(period -> snapshot(period,rows)).summarizePeriod(PERIOD).report();
        money("100099999999999998999",report.totalBilled()); assertEquals(report.totalBilled(),report.totalDebt());
        assertEquals(1001,report.invoiceCount());
    }
    @Test void rateUsesHalfUpAtExactHalfBoundary() {
        var report=service(period -> snapshot(period,List.of(row("I","P01","32","1",ChargeStatus.DONG_THIEU)))).summarizePeriod(PERIOD).report();
        assertEquals(n("3.13"),report.collectionRatePercent());
    }
    @Test void F16_T09_rolesCheckedBeforeValidationIoAndStaffShareScope() {
        var calls=new AtomicInteger(); var service=service(period -> { calls.incrementAndGet(); return fixture(); });
        SessionContext.clear(); refused(DENIED,service.summarizePeriod(null));
        SessionContext.setCurrentUser(actor(Role.RESIDENT)); refused(DENIED,service.summarizePeriod(PERIOD)); assertEquals(0,calls.get());
        SessionContext.setCurrentUser(actor(Role.ADMIN)); var admin=service.summarizePeriod(PERIOD);
        SessionContext.setCurrentUser(actor(Role.ACCOUNTANT)); assertEquals(admin,service.summarizePeriod(PERIOD)); assertEquals(2,calls.get());
    }
    @Test void F16_T09_errorsAreTypedSafeAndNeverRetried() {
        for(int code:List.of(1205,1213,1045)) {
            var calls=new AtomicInteger(); var result=service(period -> {
                calls.incrementAndGet(); throw new SQLException("SQL password=secret CCCD=012345678901","HY000",code);
            }).summarizePeriod(PERIOD);
            refused(code==1045?SYSTEM_ERROR:BUSY,result); assertEquals(1,calls.get()); assertFalse(result.toString().contains("secret"));
        }
        for(var reason:FinanceReportException.Reason.values()) {
            refused(switch(reason){case INVALID_PERIOD->VALIDATION_ERROR;case NOT_FOUND->NOT_FOUND;case INCOMPLETE_DATA->INCOMPLETE_DATA;},
                    service(period -> { throw new FinanceReportException(reason); }).summarizePeriod(PERIOD));
        }
        refused(SYSTEM_ERROR,service(period -> { throw new ArithmeticException("exact math secret"); }).summarizePeriod(PERIOD));
        refused(SYSTEM_ERROR,service(period -> { throw new IllegalStateException("secret"); }).summarizePeriod(PERIOD));
    }
    @Test void F16_T10_sameUserReloginDuringBlockedReadRejectsOldResponse() throws Exception {
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        var service=service(period -> {
            entered.countDown();
            try { if(!release.await(5,TimeUnit.SECONDS)) throw new SQLException("timeout"); }
            catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new SQLException(interrupted); }
            return fixture();
        });
        var executor=Executors.newSingleThreadExecutor();
        try {
            var pending=executor.submit(() -> service.summarizePeriod(PERIOD)); assertTrue(entered.await(5,TimeUnit.SECONDS));
            SessionContext.clear(); SessionContext.setCurrentUser(actor(Role.ACCOUNTANT)); release.countDown();
            refused(DENIED,pending.get(5,TimeUnit.SECONDS));
        } finally { release.countDown(); executor.shutdownNow(); }
    }
    @Test void F16_T10_principalRoleAndFailedResponseChangesAreFenced() {
        for(var next:Arrays.asList(null,actor(Role.RESIDENT),actor(Role.ADMIN),new Account(20,"other","Other",Role.ACCOUNTANT)))
            for(boolean failure:List.of(false,true)) {
                SessionContext.setCurrentUser(actor(Role.ACCOUNTANT));
                refused(DENIED,service(period -> {
                    if(next==null) SessionContext.clear(); else SessionContext.setCurrentUser(next);
                    if(failure) throw new SQLException("secret"); return fixture();
                }).summarizePeriod(PERIOD));
            }
    }
    @Test void permissionCheckedWithDebtReportPermissionAndRecheckedAfterRead() {
        var allowed=new AtomicBoolean(true); var checks=new AtomicInteger();
        AuthorizationService authorization=new AuthorizationService() {
            public boolean canAccess(Permission permission) { assertEquals(Permission.DEBT_REPORT_VIEW,permission); checks.incrementAndGet(); return allowed.get(); }
            public void requirePermission(Permission permission) { throw new AssertionError(); }
            public boolean canAccessApartment(String apartment,Permission permission) { throw new AssertionError(); }
            public void requireApartmentPermission(String apartment,Permission permission) { throw new AssertionError(); }
        };
        var service=new FinanceReportServiceImpl(repository(period -> { allowed.set(false); return fixture(); }),authorization);
        refused(DENIED,service.summarizePeriod(PERIOD)); assertEquals(2,checks.get());
    }
    @Test void F16_T11_verifiedEmptyDiffersFromMissingPeriod() {
        var report=service(period -> snapshot(period,List.of())).summarizePeriod(PERIOD).report();
        assertEquals(0,report.invoiceCount()); assertTrue(report.details().isEmpty()); assertTrue(report.zeroReceivable());
        money("0",report.totalBilled()); money("0",report.totalPaid()); money("0",report.totalDebt()); money("0",report.totalSurplus());
        refused(NOT_FOUND,service(period -> { throw new FinanceReportException(FinanceReportException.Reason.NOT_FOUND); }).summarizePeriod(PERIOD));
    }
    @Test void F16_T12_systemErrorNeverReusesPreviousSuccess() {
        var calls=new AtomicInteger(); var service=service(period -> { if(calls.incrementAndGet()>1) throw new SQLException("secret"); return fixture(); });
        assertEquals(SUCCESS,service.summarizePeriod(PERIOD).outcome()); refused(SYSTEM_ERROR,service.summarizePeriod(PERIOD));
    }
}
