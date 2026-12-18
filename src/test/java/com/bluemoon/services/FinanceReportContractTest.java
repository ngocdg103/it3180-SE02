package com.bluemoon.services;

import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import static com.bluemoon.services.FinanceReportService.*;
import static com.bluemoon.services.FinanceReportServiceTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Service-owned fake-port contract evidence, not DAO/MySQL/UI integration acceptance. */
class FinanceReportContractTest {
    @BeforeEach void login() { SessionContext.setCurrentUser(actor(Role.ADMIN)); }
    @AfterEach void logout() { SessionContext.clear(); }

    @Test void rawSnapshotAndNestedLinesAreDefensiveCopies() {
        var lines=new ArrayList<>(List.of(n("1000")));
        var invoice=new Invoice("A",PERIOD,"H1","P01",n("75"),3,n("1000"),n("0"),n("1000"),ChargeStatus.CHUA_DONG,lines);
        var invoices=new ArrayList<>(List.of(invoice)); var payments=new ArrayList<Payment>();
        var source=new Snapshot(PERIOD,AS_OF,SOURCE_VERSION,true,1,n("1000"),invoices,payments);
        lines.clear(); invoices.clear(); payments.add(payment(ID1,"A","999","2026-12-10"));
        var result=run(source);
        assertEquals(Outcome.SUCCESS,result.outcome()); money("1000",result.report().billed()); money("0",result.report().paid());
        assertThrows(UnsupportedOperationException.class,() -> source.invoices().clear());
        assertThrows(UnsupportedOperationException.class,() -> source.payments().clear());
        assertThrows(UnsupportedOperationException.class,() -> invoice.lineAmounts().clear());
    }

    @Test void fakeRepositoryReadsOnlyRequestedPeriodOnceAndNeverMutatesSource() {
        var requested=fixture();
        var sources=new HashMap<String,Snapshot>(); sources.put(PERIOD,requested);
        sources.put("2025-01",new Snapshot("2025-01",AS_OF,"REFUND_V2",false,99,n("-1"),null,null));
        var before=new HashMap<>(sources); var calls=new AtomicInteger();
        FinanceReportService service=new FinanceReportServiceImpl(period -> {
            calls.incrementAndGet(); return sources.get(period);
        });
        assertEquals(Outcome.SUCCESS,service.summarizePeriod(PERIOD).outcome());
        assertEquals(1,calls.get()); assertEquals(before,sources);
        assertSame(requested,sources.get(PERIOD));
    }

    @Test void resultInvariantForbidsPartialReportsOnAllFailureOutcomes() {
        var report=run(fixture()).report();
        assertThrows(IllegalArgumentException.class,() -> new Result(Outcome.SUCCESS,null));
        for(var outcome:Outcome.values()) if(outcome!=Outcome.SUCCESS) {
            assertNull(new Result(outcome,null).report());
            assertThrows(IllegalArgumentException.class,() -> new Result(outcome,report));
        }
        assertThrows(NullPointerException.class,() -> new Result(null,null));
    }

    @Test void outputContainsOnlyBaselineAllowlistAndNoActorOrOtherLedgerPayload() {
        assertEquals(Set.of("invoiceId","householdCode","apartmentCode","snapshotArea","snapshotResidentCount",
                "billed","paid","signedRemaining","debt","surplus","storedStatus","lastPaidOn"),
                Arrays.stream(Detail.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName)
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(Set.of("kyThu","asOf","invoiceCount","settledInvoiceCount","billed","paid","debt","surplus","collectionRate","details"),
                Arrays.stream(Report.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName)
                        .collect(java.util.stream.Collectors.toSet()));
    }

    @Test void zeroInvoiceNeedsLineReconciliationButMayHaveVerifiedEmptyLines() {
        var zero=new Invoice("Z",PERIOD,"H1","P01",BigDecimal.ONE,0,BigDecimal.ZERO,BigDecimal.ZERO,
                BigDecimal.ZERO,ChargeStatus.CHUA_DONG,List.of());
        assertEquals(Outcome.SUCCESS,run(snapshot(List.of(zero),List.of())).outcome());
        var noEvidence=replace(zero,zero.billed(),zero.paid(),zero.signedRemaining(),zero.storedStatus(),null);
        refused(Outcome.INCOMPLETE_DATA,run(snapshot(List.of(noEvidence),List.of())));
    }
}
