package com.bluemoon.services;

import com.bluemoon.models.Role;
import com.bluemoon.views.FinancialReportGateway;
import java.util.List;
import org.junit.jupiter.api.*;
import static com.bluemoon.services.FinanceReportServiceTest.*;
import static org.junit.jupiter.api.Assertions.*;

class FinanceReportGatewayAdapterTest {
    @AfterEach void logout() { SessionContext.clear(); }
    @Test void realServiceProjectionMapsAllTwelveFieldsTotalsAndAsOfWithoutRequery() {
        SessionContext.setCurrentUser(actor(Role.ACCOUNTANT));
        var source=fixture(); var gateway=new FinanceReportGatewayAdapter(service(period -> source));
        var result=gateway.summarizePeriod(PERIOD); assertEquals(FinancialReportGateway.Outcome.SUCCESS,result.outcome());
        var report=result.report(); assertEquals(source.kyThu(),report.kyThu()); assertEquals(source.asOf(),report.asOf());
        assertEquals(source.invoiceCount(),report.invoiceCount()); assertEquals(source.settledInvoiceCount(),report.settledInvoiceCount());
        assertEquals(source.totalBilled(),report.billed()); assertEquals(source.totalPaid(),report.paid());
        assertEquals(source.totalDebt(),report.debt()); assertEquals(source.totalSurplus(),report.surplus());
        assertEquals(source.collectionRatePercent(),report.collectionRate());
        for(int i=0;i<source.details().size();i++) {
            var a=source.details().get(i); var b=report.details().get(i);
            assertEquals(List.of(a.invoiceId(),a.householdCode(),a.apartmentCode(),a.snapshotArea(),a.snapshotResidentCount(),
                    a.billed(),a.paid(),a.signedRemaining(),a.debt(),a.surplus(),a.storedStatus()),
                    List.of(b.invoiceId(),b.householdCode(),b.apartmentCode(),b.snapshotArea(),b.snapshotResidentCount(),
                            b.billed(),b.paid(),b.signedRemaining(),b.debt(),b.surplus(),b.storedStatus()));
            assertEquals(a.lastPaidOn(),b.lastPaidOn());
        }
        assertThrows(UnsupportedOperationException.class,() -> report.details().clear());
    }
    @Test void everyFailureKeepsOriginalOutcomeAndNoFakeSuccessOrPartialData() {
        for(var outcome:FinanceReportService.Outcome.values()) if(outcome!=FinanceReportService.Outcome.SUCCESS) {
            FinanceReportService fake=new FinanceReportService() {
                public Result summarizePeriod(String period) { return new Result(outcome,null); }
                public PeriodsResult listIssuedPeriods() { return new PeriodsResult(outcome,null); }
            };
            var gateway=new FinanceReportGatewayAdapter(fake);
            assertEquals(outcome.name(),gateway.summarizePeriod(PERIOD).outcome().name()); assertNull(gateway.summarizePeriod(PERIOD).report());
            var periods=gateway.listAvailablePeriods(); assertEquals(outcome.name(),periods.outcome().name()); assertTrue(periods.periods().isEmpty());
        }
    }
    @Test void emptySuccessRetainsNoBillingConventionAndAvailablePeriods() {
        SessionContext.setCurrentUser(actor(Role.ADMIN));
        var empty=new FinanceReportGatewayAdapter(service(period -> snapshot(period,List.of()))).summarizePeriod(PERIOD);
        assertEquals(FinancialReportGateway.Outcome.SUCCESS,empty.outcome()); assertTrue(empty.report().noBilling());
        var periods=new FinanceReportGatewayAdapter(FinanceReportContractTest.periods(() -> List.of(PERIOD))).listAvailablePeriods();
        assertEquals(FinancialReportGateway.Outcome.SUCCESS,periods.outcome()); assertEquals(List.of(PERIOD),periods.periods());
    }
}
