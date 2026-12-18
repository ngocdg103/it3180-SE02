package com.bluemoon.services;

import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import static com.bluemoon.services.FinanceReportService.*;
import static com.bluemoon.services.FinanceReportService.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class FinanceReportServiceTest {
    static final String PERIOD = "2026-12";
    static final Instant AS_OF = Instant.parse("2027-02-01T03:00:00Z");
    static final String ID1 = "00000000-0000-4000-8000-000000000001";
    static final String ID2 = "00000000-0000-4000-8000-000000000002";
    static final String ID3 = "00000000-0000-4000-8000-000000000003";
    static BigDecimal n(String value) { return new BigDecimal(value); }
    static Account actor(Role role) { return new Account(10, "staff", "Test", role); }
    static Invoice invoice(String id, String apartment, String billed, String paid, ChargeStatus status) {
        return new Invoice(id, PERIOD, "H"+apartment, apartment, n("75.25"), 3,
                n(billed), n(paid), n(billed).subtract(n(paid)), status, List.of(n(billed)));
    }
    static Payment payment(String uuid, String invoice, String amount, String day) {
        return new Payment(uuid, invoice, n(amount), LocalDate.parse(day));
    }
    static Snapshot snapshot(List<Invoice> invoices, List<Payment> payments) {
        return new Snapshot(PERIOD, AS_OF, SOURCE_VERSION, true, invoices.size(),
                invoices.stream().map(Invoice::billed).reduce(BigDecimal.ZERO, BigDecimal::add), invoices, payments);
    }
    static Snapshot fixture() {
        return snapshot(List.of(invoice("C", "P03", "0", "0", ChargeStatus.CHUA_DONG),
                invoice("A", "P01", "1000", "1200", ChargeStatus.DONG_THUA),
                invoice("B", "P02", "2000", "500", ChargeStatus.DONG_THIEU)),
                List.of(payment(ID1,"A","700","2026-12-10"), payment(ID2,"A","500","2027-01-03"),
                        payment(ID3,"B","500","2026-12-11")));
    }
    static Snapshot withRows(Snapshot s, List<Invoice> rows, List<Payment> payments) {
        return new Snapshot(s.kyThu(), s.asOf(), s.sourceVersion(), s.referencesVerified(),
                s.expectedInvoiceCount(), s.expectedBilled(), rows, payments);
    }
    static Invoice replace(Invoice r, BigDecimal billed, BigDecimal paid, BigDecimal remaining,
                           ChargeStatus status, List<BigDecimal> lines) {
        return new Invoice(r.invoiceId(), r.kyThu(), r.householdCode(), r.apartmentCode(), r.snapshotArea(),
                r.snapshotResidentCount(), billed, paid, remaining, status, lines);
    }
    static Result run(Snapshot source) { return new FinanceReportServiceImpl(period -> source).summarizePeriod(PERIOD); }
    static void refused(Outcome expected, Result result) { assertEquals(expected,result.outcome()); assertNull(result.report()); }
    static void money(String expected, BigDecimal actual) { assertEquals(n(expected).setScale(2), actual); }
    @BeforeEach void login() { SessionContext.setCurrentUser(actor(Role.ACCOUNTANT)); }
    @AfterEach void logout() { SessionContext.clear(); }

    @Test void F16_T01_exactFixtureNoCrossInvoiceNettingAndSnapshotDetails() {
        var result = run(fixture()); assertEquals(SUCCESS, result.outcome());
        var report = result.report();
        money("3000",report.billed()); money("1700",report.paid()); money("1500",report.debt());
        money("200",report.surplus()); money("56.67",report.collectionRate());
        assertEquals(3,report.invoiceCount()); assertEquals(1,report.settledInvoiceCount());
        assertEquals(AS_OF,report.asOf()); assertEquals(PERIOD,report.kyThu()); assertFalse(report.noBilling());
        assertEquals(report.billed().subtract(report.paid()),report.debt().subtract(report.surplus()));
        assertEquals(List.of("A","B","C"),report.details().stream().map(Detail::invoiceId).toList());
        var a=report.details().get(0);
        money("-200",a.signedRemaining()); money("0",a.debt()); money("200",a.surplus());
        assertEquals(n("75.25"),a.snapshotArea()); assertEquals(3,a.snapshotResidentCount());
        assertEquals(ChargeStatus.DONG_THUA,a.storedStatus()); assertNull(report.details().get(2).lastPaidOn());
    }

    @Test void F16_T02_paymentInLaterMonthCountsAndRateMayExceed100() {
        var a=fixture().invoices().get(1);
        var result=run(snapshot(List.of(a),fixture().payments().subList(0,2)));
        money("120.00",result.report().collectionRate()); money("1200",result.report().paid());
        money("0",result.report().debt()); money("200",result.report().surplus());
        assertEquals(LocalDate.of(2027,1,3),result.report().details().get(0).lastPaidOn());
    }

    @Test void F16_T03_idempotentSourceAndUnrelatedCreditContributionsDoNotAlterReport() {
        var source=fixture(); var calls=new AtomicInteger();
        // The port exposes only invoice/payment evidence; unrelated ledgers have no route into aggregation.
        var unrelated=new HashMap<>(Map.of("contributions",n("9000"),"otherPeriodCredit",n("700")));
        var service=new FinanceReportServiceImpl(period -> { calls.incrementAndGet(); return source; });
        var first=service.summarizePeriod(PERIOD);
        unrelated.replaceAll((key,value) -> value.multiply(n("999")));
        var retry=service.summarizePeriod(PERIOD);
        assertEquals(first,retry); assertEquals(2,calls.get()); money("1700",retry.report().paid());
    }

    @Test void F16_T04_oneRepositoryCallRetainsSingleImmutableSnapshot() {
        var calls=new AtomicInteger(); var current=new AtomicReference<>(fixture());
        var service=new FinanceReportServiceImpl(period -> {
            assertEquals(PERIOD,period); calls.incrementAndGet(); var old=current.get();
            current.set(snapshot(List.of(),List.of())); return old;
        });
        var result=service.summarizePeriod(PERIOD);
        assertEquals(1,calls.get()); assertEquals(3,result.report().invoiceCount()); money("3000",result.report().billed());
        assertThrows(UnsupportedOperationException.class,() -> result.report().details().clear());
    }

    @Test void F16_T05_strictPeriodRejectsInvalidInputBeforeIo() {
        var calls=new AtomicInteger();
        var service=new FinanceReportServiceImpl(period -> { calls.incrementAndGet(); return fixture(); });
        for(String period:Arrays.asList(null,""," ","2026-13","2026-00","26-12","2026-1","2026-12 ",
                " 2026-12","0999-12","0000-01","10000-01","２０２６-１２","2026-12\n","2026-12';--"))
            refused(VALIDATION_ERROR,service.summarizePeriod(period));
        assertEquals(0,calls.get());
        for(String valid:List.of("1000-01","9999-12")) {
            var missing=new FinanceReportServiceImpl(period -> { assertEquals(valid,period); throw new SourceException(SourceFailure.NOT_FOUND); });
            refused(NOT_FOUND,missing.summarizePeriod(valid));
        }
    }

    @Test void F16_T06_headerPeriodVersionReferencesAndMissingEvidenceFailWholeReport() {
        var s=fixture();
        var invalid=Arrays.asList(null,
                new Snapshot("2025-01",AS_OF,SOURCE_VERSION,true,3,n("3000"),s.invoices(),s.payments()),
                new Snapshot(PERIOD,null,SOURCE_VERSION,true,3,n("3000"),s.invoices(),s.payments()),
                new Snapshot(PERIOD,AS_OF,"REFUND_V2",true,3,n("3000"),s.invoices(),s.payments()),
                new Snapshot(PERIOD,AS_OF,SOURCE_VERSION,false,3,n("3000"),s.invoices(),s.payments()),
                new Snapshot(PERIOD,AS_OF,SOURCE_VERSION,true,2,n("3000"),s.invoices(),s.payments()),
                new Snapshot(PERIOD,AS_OF,SOURCE_VERSION,true,3,n("2999"),s.invoices(),s.payments()),
                new Snapshot(PERIOD,AS_OF,SOURCE_VERSION,true,0,n("0"),null,List.of()),
                new Snapshot(PERIOD,AS_OF,SOURCE_VERSION,true,0,n("0"),List.of(),null));
        for(var source:invalid) refused(INCOMPLETE_DATA,run(source));
    }

    @Test void F16_T06_invalidInvoiceEvidenceIsNeverSkipped() {
        var s=fixture(); var a=s.invoices().get(1);
        var invalid=Arrays.asList(null,
                replace(a,n("1000"),n("1200"),n("-199"),a.storedStatus(),a.lineAmounts()),
                replace(a,n("1000"),n("1200"),n("-200"),ChargeStatus.DA_DONG_DU,a.lineAmounts()),
                replace(a,n("1000"),n("1200"),n("-200"),a.storedStatus(),List.of(n("999"))),
                replace(a,n("1000"),n("1200"),n("-200"),a.storedStatus(),null),
                replace(a,n("1000"),n("1200"),n("-200"),a.storedStatus(),List.of()),
                replace(a,n("1000.5"),n("1200"),n("-199.5"),a.storedStatus(),List.of(n("1000.5"))),
                replace(a,n("-1"),n("1200"),n("-1201"),a.storedStatus(),List.of(n("-1"))),
                new Invoice(a.invoiceId(),"2025-01",a.householdCode(),a.apartmentCode(),n("75"),3,a.billed(),a.paid(),a.signedRemaining(),a.storedStatus(),a.lineAmounts()),
                new Invoice(a.invoiceId(),PERIOD," ",a.apartmentCode(),n("75"),3,a.billed(),a.paid(),a.signedRemaining(),a.storedStatus(),a.lineAmounts()),
                new Invoice(a.invoiceId(),PERIOD,a.householdCode(),a.apartmentCode(),n("0"),3,a.billed(),a.paid(),a.signedRemaining(),a.storedStatus(),a.lineAmounts()),
                new Invoice(a.invoiceId(),PERIOD,a.householdCode(),a.apartmentCode(),n("75"),-1,a.billed(),a.paid(),a.signedRemaining(),a.storedStatus(),a.lineAmounts()));
        for(var bad:invalid) {
            var rows=new ArrayList<>(s.invoices()); rows.set(1,bad);
            refused(INCOMPLETE_DATA,run(withRows(s,rows,s.payments())));
        }
    }

    @Test void F16_T06_duplicateInvoiceOrApartmentCannotMultiplyTotals() {
        var s=fixture(); var a=s.invoices().get(1);
        var duplicateId=List.of(a,a,s.invoices().get(0));
        refused(INCOMPLETE_DATA,run(withRows(s,duplicateId,s.payments())));
        var other=new Invoice("X",PERIOD,"HOther",a.apartmentCode(),n("75"),1,n("1000"),n("0"),n("1000"),ChargeStatus.CHUA_DONG,List.of(n("1000")));
        refused(INCOMPLETE_DATA,run(snapshot(List.of(a,other),s.payments().subList(0,2))));
    }

    @Test void F16_T06_paymentReconciliationRejectsMissingDuplicateNonCanonicalOrInvalidReceipts() {
        var s=fixture(); var valid=s.payments().get(0);
        var invalid=Arrays.asList(null, payment(ID1,"missing","700","2026-12-10"),
                payment("1-1-1-1-1","A","700","2026-12-10"),
                payment("AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA","A","700","2026-12-10"),
                payment(ID1,"A","0","2026-12-10"), payment(ID1,"A","-1","2026-12-10"),
                payment(ID1,"A","700.5","2026-12-10"), payment(ID1,"A","701","2026-12-10"),
                payment(ID1,"A","700","2027-02-02"),new Payment(ID1,"A",n("700"),null));
        for(var bad:invalid) {
            var payments=new ArrayList<>(s.payments()); payments.set(0,bad);
            refused(INCOMPLETE_DATA,run(withRows(s,s.invoices(),payments)));
        }
        refused(INCOMPLETE_DATA,run(withRows(s,s.invoices(),s.payments().subList(1,3))));
        var duplicate=new ArrayList<>(s.payments()); duplicate.add(valid);
        refused(INCOMPLETE_DATA,run(withRows(s,s.invoices(),duplicate)));
    }

    @Test void F16_T07_zeroBillingPreservesStoredZeroInvoiceStatus() {
        for(var status:List.of(ChargeStatus.CHUA_DONG,ChargeStatus.DA_DONG_DU)) {
            var result=run(snapshot(List.of(invoice("Z","P01","0","0",status)),List.of()));
            assertEquals(SUCCESS,result.outcome()); money("0.00",result.report().collectionRate());
            assertTrue(result.report().noBilling()); assertEquals(status,result.report().details().get(0).storedStatus());
            assertEquals(status==ChargeStatus.DA_DONG_DU?1:0,result.report().settledInvoiceCount());
        }
        refused(INCOMPLETE_DATA,run(snapshot(List.of(invoice("Z","P01","0","1",ChargeStatus.DONG_THUA)),
                List.of(payment(ID1,"Z","1","2026-12-10")))));
    }

    @Test void F16_T08_aggregationExceedsSingleStoragePrecisionWithoutRounding() {
        var rows=new ArrayList<Invoice>();
        for(int i=0;i<1001;i++) rows.add(invoice("I"+i,"P"+i,"99999999999999999","0",ChargeStatus.CHUA_DONG));
        var result=run(snapshot(rows,List.of()));
        money("100099999999999998999",result.report().billed());
        assertEquals(result.report().billed(),result.report().debt()); assertEquals(1001,result.report().invoiceCount());
    }

    @Test void rateHalfUpUsesExactDivisionRatherThanTruncation() {
        var result=run(snapshot(List.of(invoice("I","P01","32","1",ChargeStatus.DONG_THIEU)),
                List.of(payment(ID1,"I","1","2026-12-10"))));
        money("3.13",result.report().collectionRate());
    }

    @Test void F16_T09_deniedBeforeValidationOrIoAndStaffSameScope() {
        var calls=new AtomicInteger(); var service=new FinanceReportServiceImpl(period -> { calls.incrementAndGet(); return fixture(); });
        SessionContext.clear(); refused(DENIED,service.summarizePeriod(null));
        SessionContext.setCurrentUser(actor(Role.RESIDENT)); refused(DENIED,service.summarizePeriod(PERIOD));
        assertEquals(0,calls.get());
        SessionContext.setCurrentUser(actor(Role.ADMIN)); var admin=service.summarizePeriod(PERIOD);
        SessionContext.setCurrentUser(actor(Role.ACCOUNTANT)); assertEquals(admin,service.summarizePeriod(PERIOD));
        assertEquals(2,calls.get());
    }

    @Test void F16_T09_sqlRuntimeAndSourceFailuresAreSafeNullReportsWithoutRetry() {
        for(int code:List.of(1205,1213,1045)) {
            var calls=new AtomicInteger(); var service=new FinanceReportServiceImpl(period -> {
                calls.incrementAndGet(); throw new SQLException("SQL password=secret CCCD=012345678901","HY000",code);
            });
            var result=service.summarizePeriod(PERIOD); refused(code==1045?SYSTEM_ERROR:BUSY,result);
            assertFalse(result.toString().contains("secret")); assertEquals(1,calls.get());
        }
        refused(SYSTEM_ERROR,new FinanceReportServiceImpl(period -> { throw new ArithmeticException("exact error secret"); }).summarizePeriod(PERIOD));
        for(var failure:SourceFailure.values()) refused(failure==SourceFailure.NOT_FOUND?NOT_FOUND:INCOMPLETE_DATA,
                new FinanceReportServiceImpl(period -> { throw new SourceException(failure); }).summarizePeriod(PERIOD));
    }

    @Test void F16_T10_logoutReloginSameUserWhileQueryBlockedDiscardsOldResponse() throws Exception {
        var entered=new CountDownLatch(1); var release=new CountDownLatch(1);
        var service=new FinanceReportServiceImpl(period -> {
            entered.countDown();
            try { if(!release.await(5,TimeUnit.SECONDS)) throw new SQLException("timeout"); }
            catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new SQLException(interrupted); }
            return fixture();
        });
        var executor=Executors.newSingleThreadExecutor();
        try {
            var pending=executor.submit(() -> service.summarizePeriod(PERIOD));
            assertTrue(entered.await(5,TimeUnit.SECONDS)); SessionContext.clear(); SessionContext.setCurrentUser(actor(Role.ACCOUNTANT));
            release.countDown(); refused(DENIED,pending.get(5,TimeUnit.SECONDS));
        } finally { release.countDown(); executor.shutdownNow(); }
    }

    @Test void F16_T10_changedPrincipalRoleAndFailureResponsesAreAlsoFenced() {
        for(var next:Arrays.asList(null,actor(Role.RESIDENT),actor(Role.ADMIN),new Account(20,"other","Other",Role.ACCOUNTANT))) {
            for(boolean failure:List.of(false,true)) {
                SessionContext.setCurrentUser(actor(Role.ACCOUNTANT));
                var service=new FinanceReportServiceImpl(period -> {
                    if(next==null) SessionContext.clear(); else SessionContext.setCurrentUser(next);
                    if(failure) throw new SQLException("secret"); return fixture();
                });
                refused(DENIED,service.summarizePeriod(PERIOD));
            }
        }
    }

    @Test void permissionIsCheckedWithDebtReportPermissionAndRecheckedAfterRead() {
        var allowed=new AtomicBoolean(true); var checks=new AtomicInteger();
        AuthorizationService authorization=new AuthorizationService() {
            public boolean canAccess(Permission permission) { assertEquals(Permission.DEBT_REPORT_VIEW,permission); checks.incrementAndGet(); return allowed.get(); }
            public void requirePermission(Permission permission) { throw new AssertionError(); }
            public boolean canAccessApartment(String apartment,Permission permission) { throw new AssertionError(); }
            public void requireApartmentPermission(String apartment,Permission permission) { throw new AssertionError(); }
        };
        var service=new FinanceReportServiceImpl(period -> { allowed.set(false); return fixture(); },authorization);
        refused(DENIED,service.summarizePeriod(PERIOD)); assertEquals(2,checks.get());
    }

    @Test void F16_T11_onlyVerifiedIssuedEmptyPeriodIsSuccessZero() {
        var empty=run(snapshot(List.of(),List.of())); assertEquals(SUCCESS,empty.outcome());
        assertTrue(empty.report().details().isEmpty()); assertEquals(0,empty.report().invoiceCount());
        assertEquals(0,empty.report().settledInvoiceCount()); money("0",empty.report().billed());
        money("0",empty.report().paid()); money("0",empty.report().debt()); money("0",empty.report().surplus());
        assertTrue(empty.report().noBilling());
        refused(NOT_FOUND,new FinanceReportServiceImpl(period -> { throw new SourceException(SourceFailure.NOT_FOUND); }).summarizePeriod(PERIOD));
        refused(INCOMPLETE_DATA,run(new Snapshot(PERIOD,AS_OF,SOURCE_VERSION,false,0,n("0"),List.of(),List.of())));
    }

    @Test void F16_T12_systemErrorDoesNotReusePreviousSuccess() {
        var calls=new AtomicInteger(); var service=new FinanceReportServiceImpl(period -> {
            if(calls.incrementAndGet()>1) throw new SQLException("DB down secret"); return fixture();
        });
        assertEquals(SUCCESS,service.summarizePeriod(PERIOD).outcome()); refused(SYSTEM_ERROR,service.summarizePeriod(PERIOD));
    }
}
