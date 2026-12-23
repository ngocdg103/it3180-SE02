package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Frozen U01-U20 Service rules. Database locking/DDL and UI outcomes have separate suites. */
class UtilityServiceTest {
    private static final Instant NOW = Instant.parse("2030-01-02T00:00:00Z");
    private final Memory repository = new Memory();
    private UtilityServiceImpl service;
    private boolean failAudit;

    @BeforeEach void setup() {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        service = new UtilityServiceImpl(repository, new RoleBasedAuthorizationService(null), Clock.fixed(NOW, ZoneOffset.UTC),
                (tx, entry) -> { repository.audit.add(entry); if (failAudit) throw new SQLException("private audit failure"); });
    }
    @AfterEach void clear() { FeeCategorySessionFixture.use(null); }
    private UtilityRecordRequest record() { return record(UUID.randomUUID(), "001Ab", "100.00"); }
    private UtilityRecordRequest record(UUID id, String invoice, String amount) {
        return new UtilityRecordRequest(id, UtilityProvider.PWR_DEMO, invoice, "H1", "2030-01", new BigDecimal(amount));
    }
    private UtilityObligationView success(UtilityResult<UtilityObligationView> result) {
        assertEquals(UtilityResult.Status.SUCCESS, result.status()); return result.payload();
    }
    private UtilityConfirmFullRequest confirm(UtilityObligationView row) {
        return new UtilityConfirmFullRequest(UUID.randomUUID(), row.obligationId(), row.version());
    }

    @Test void u01RecordHasExactAmountAndImmutableApartment() {
        var row = success(service.recordObligation(record()));
        assertEquals(UtilityStatus.UNPAID,row.status()); assertEquals(0,row.version());
        assertEquals(new BigDecimal("100.00"),row.amount()); assertEquals("P0001",row.entryApartmentCode());
        assertEquals(1,repository.rows.size()); assertEquals(1,repository.audit.size());
    }
    @Test void u02ConfirmationUsesFullAmountAndExactlyOneAudit() {
        var row=success(service.recordObligation(record()));
        var request=confirm(row); var paid=success(service.confirmFullReceipt(request));
        assertEquals(UtilityStatus.PAID,paid.status()); assertEquals(1,paid.version());
        assertEquals(row.amount(),paid.fullConfirmation().orElseThrow().confirmedAmount());
        assertEquals(paid,success(service.confirmFullReceipt(request))); assertEquals(2,repository.audit.size());
    }
    @Test void u03BusinessKeyEqualReturnsCurrentPaidWithoutDuplicateAuditOrSnapshotRead() {
        var first=record();var row=success(service.recordObligation(first));
        var paid=success(service.confirmFullReceipt(confirm(row))); repository.apartment="P0002";
        var current=success(service.recordObligation(record(UUID.randomUUID(),first.externalInvoiceNumber(),"100")));
        assertEquals(paid,current); assertEquals(1,repository.snapshotReads); assertEquals(2,repository.audit.size());
        assertEquals(3,repository.receipts.size());
    }
    @Test void u04SameBusinessKeyDifferentPayloadRollsBackClaim() {
        success(service.recordObligation(record()));
        var result=service.recordObligation(record(UUID.randomUUID(),"001Ab","101"));
        assertEquals(UtilityResult.ConflictReason.PAYLOAD_MISMATCH,result.conflictReason());
        assertEquals(1,repository.receipts.size()); assertEquals(1,repository.audit.size());
    }
    @Test void u05InvoiceNormalizationPreservesCaseZerosAndUnicodeCodePoints() {
        var row=success(service.recordObligation(record(UUID.randomUUID(),"\u00a0\t001Ab\u3000","100")));
        assertEquals("001Ab",row.externalInvoiceNumber());
        success(service.recordObligation(record(UUID.randomUUID(),"001ab","100")));
        success(service.recordObligation(record(UUID.randomUUID(),"1Ab","100")));
        assertEquals(50,record(UUID.randomUUID(),"😀".repeat(50),"100").externalInvoiceNumber().codePointCount(0,100));
        for(String key:List.of("a\u0000b","a\u0085b","a\nb","😀".repeat(51)))
            assertThrows(IllegalArgumentException.class,()->record(UUID.randomUUID(),key,"100"));
        assertEquals(3,repository.rows.size());
    }
    @Test void u06OriginalUuidReceiptRemainsUnpaidAfterConfirmationAndRelogin() {
        var request=record();var unpaid=success(service.recordObligation(request));
        success(service.confirmFullReceipt(confirm(unpaid))); FeeCategorySessionFixture.use(null);FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        assertEquals(unpaid,success(service.recordObligation(request))); assertEquals(2,repository.audit.size());
    }
    @Test void u07AuthorizationDeniesAllProtectedCallsAndAdminIsReadOnly() {
        for(Role role:Arrays.asList(null,Role.RESIDENT,Role.ADMIN)) {
            FeeCategorySessionFixture.use(role); assertThrows(AccessDeniedException.class,()->service.recordObligation(null));
            assertThrows(AccessDeniedException.class,()->service.confirmFullReceipt(null));
            if(role!=Role.ADMIN) {assertThrows(AccessDeniedException.class,()->service.getObligation(1));
                assertThrows(AccessDeniedException.class,()->service.listByProviderPeriodHousehold(null));}
        }
        assertEquals(0,repository.calls);
        FeeCategorySessionFixture.use(Role.ADMIN);assertEquals(UtilityResult.Status.NOT_FOUND,service.getObligation(1).status());
        assertEquals(UtilityResult.Status.SUCCESS,service.listByProviderPeriodHousehold(new UtilityFilter(null,null,null,null,0,50)).status());
    }
    @Test void u08AuditFailureSuccessfulRollbackIsDefinitiveAndAtomic() {
        failAudit=true;
        assertEquals(UtilityResult.Status.AUDIT_ERROR,service.recordObligation(record()).status());
        assertTrue(repository.rows.isEmpty());assertTrue(repository.receipts.isEmpty());assertTrue(repository.audit.isEmpty());
    }
    @Test void u09AdmissionDeniedRollsBackAndPublishesNoStaleSuccess() {
        repository.beforeAdmit=()->FeeCategorySessionFixture.use(null);
        assertThrows(AccessDeniedException.class,()->service.recordObligation(record()));
        assertTrue(repository.rows.isEmpty());assertTrue(repository.audit.isEmpty());assertEquals(0,repository.commits);
    }
    @Test void u10ConcurrentConfirmationSerializesToOneSuccessAndOneConflict() throws Exception {
        var row=success(service.recordObligation(record()));var a=confirm(row);var b=confirm(row);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var x=pool.submit(()->service.confirmFullReceipt(a));var y=pool.submit(()->service.confirmFullReceipt(b));
            var results=List.of(x.get(5,java.util.concurrent.TimeUnit.SECONDS),y.get(5,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter(r->r.status()==UtilityResult.Status.SUCCESS).count());
            assertEquals(1,results.stream().filter(r->r.conflictReason()==UtilityResult.ConflictReason.ALREADY_CONFIRMED).count());
            assertEquals(2,repository.audit.size());
        } finally {pool.shutdownNow();}
    }
    @Test void u11VerifiedEmptyIsDistinctFromMissingSourceAndStaleReadIsSuppressed() {
        var filter=new UtilityFilter(null,null,null,null,0,50);
        assertEquals(0,service.listByProviderPeriodHousehold(filter).payload().totalCount());
        repository.readFailure=new SQLException("private schema", "42S02",1146);
        assertEquals(UtilityResult.Status.INCOMPLETE_DATA,service.listByProviderPeriodHousehold(filter).status());
        repository.readFailure=null;repository.afterRead=()->FeeCategorySessionFixture.use(null);
        assertThrows(AccessDeniedException.class,()->service.listByProviderPeriodHousehold(filter));
    }
    @Test void u12NoResidentialBillingPortOrAuditExpansion() {
        var request=record();success(service.recordObligation(request));var entry=repository.audit.get(0);
        assertEquals("{\"request_id\":\""+request.requestId()+"\"}",entry.afterData());
        assertEquals(AuditAction.UTILITY_OBLIGATION_CREATE,entry.action());assertEquals(71,entry.actorUserId());
        assertFalse(entry.afterData().contains("provider"));assertFalse(entry.afterData().contains("001Ab"));
    }
    @Test void u13MoneyBoundariesHaveNoRoundingOrOverflow() {
        assertEquals(new BigDecimal("99999999999999999.00"),record(UUID.randomUUID(),"max","99999999999999999").amount());
        for(String amount:List.of("0","-1","0.01","100.001","100000000000000000"))
            assertThrows(IllegalArgumentException.class,()->record(UUID.randomUUID(),"bad",amount));
    }
    @Test void u14NullRequestsAndBadIdsAvoidRepository() {
        assertEquals(UtilityResult.Status.VALIDATION_ERROR,service.recordObligation(null).status());
        assertEquals(UtilityResult.Status.VALIDATION_ERROR,service.confirmFullReceipt(null).status());
        assertEquals(UtilityResult.Status.VALIDATION_ERROR,service.getObligation(0).status());
        assertEquals(UtilityResult.Status.VALIDATION_ERROR,service.listByProviderPeriodHousehold(null).status());
        assertEquals(0,repository.calls);
        assertThrows(IllegalArgumentException.class,()->new UtilityConfirmFullRequest(UUID.randomUUID(),1,-1));
        assertThrows(IllegalArgumentException.class,()->new UtilityFilter(null,null,null,null,-1,50));
    }
    @Test void u15UuidMismatchAndCrossActorNeverLoadReceiptOrDisclosePayload() {
        var request=record();success(service.recordObligation(request));
        var mismatch=service.recordObligation(record(request.requestId(),"different","100"));
        assertEquals(UtilityResult.ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH,mismatch.conflictReason());assertNull(mismatch.payload());
        SessionContext.setCurrentUser(new Account(72,"another","Another",Role.ACCOUNTANT));
        var denied=service.recordObligation(request);assertNull(denied.payload());assertEquals(0,repository.replayLoads);
        assertEquals(UtilityResult.ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH,denied.conflictReason());
    }
    @Test void u16BusinessKeyDuplicateRaceUsesCurrentLockingWinner() {
        repository.duplicateOnInsert=true;
        success(service.recordObligation(record()));assertEquals(2,repository.businessReads);
        assertEquals(1,repository.rows.size());assertTrue(repository.audit.isEmpty());
    }
    @Test void u17RollbackFailureAndAmbiguousCommitAreUnknown() {
        repository.failRollback=true;failAudit=true;
        assertEquals(UtilityResult.Status.UNKNOWN,service.recordObligation(record()).status());
        repository.failRollback=false;failAudit=false;repository.loseCommit=true;
        var request=record();assertEquals(UtilityResult.Status.UNKNOWN,service.recordObligation(request).status());
        assertEquals(1,repository.rows.size());repository.loseCommit=false;
        success(service.recordObligation(request));assertEquals(1,repository.audit.size());
    }
    @Test void u18StaleVersionAndAlreadyConfirmedDoNotCommitClaims() {
        var row=success(service.recordObligation(record()));
        assertEquals(UtilityResult.ConflictReason.STALE_VERSION,service.confirmFullReceipt(new UtilityConfirmFullRequest(UUID.randomUUID(),row.obligationId(),2)).conflictReason());
        success(service.confirmFullReceipt(confirm(row)));
        assertEquals(UtilityResult.ConflictReason.ALREADY_CONFIRMED,service.confirmFullReceipt(confirm(row)).conflictReason());
        assertEquals(2,repository.receipts.size());
    }
    @Test void u19LaterDefinitiveRetryRejectionDoesNotFabricateOriginalSuccess() {
        var request=record();repository.loseCommit=true;
        assertEquals(UtilityResult.Status.UNKNOWN,service.recordObligation(request).status());
        repository.loseCommit=false;repository.failBeforeWork=true;
        var rejected=service.recordObligation(request);assertEquals(UtilityResult.Status.SYSTEM_ERROR,rejected.status());assertNull(rejected.payload());
        repository.failBeforeWork=false;assertEquals(UtilityStatus.UNPAID,success(service.recordObligation(request)).status());
        assertEquals(1,repository.audit.size());
    }
    @Test void u20SessionLossAfterAdmissionSuppressesSuccessButAllowsAuthorizedDurableRecovery() {
        var request=record();repository.afterAdmission=()->FeeCategorySessionFixture.use(null);
        assertThrows(AccessDeniedException.class,()->service.recordObligation(request));assertEquals(1,repository.rows.size());
        repository.afterAdmission=()->{};FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        success(service.recordObligation(request));assertEquals(1,repository.audit.size());
    }

    private static final class Memory implements UtilityRepository,UtilityTx {
        Map<Long,UtilityObligationView> rows=new HashMap<>();Map<UUID,UtilityMutationReceipt> receipts=new HashMap<>();
        List<AuditEntry> audit=new ArrayList<>();boolean rollback,failRollback,loseCommit,failBeforeWork,duplicateOnInsert;
        int calls,commits,replayLoads,snapshotReads,businessReads;String apartment="P0001";SQLException readFailure;
        Runnable beforeAdmit=()->{},afterAdmission=()->{},afterRead=()->{};
        @Override public synchronized <T>T inTransaction(UtilityTxWork<T> work,BooleanSupplier admit) throws SQLException {
            assertFalse(Thread.holdsLock(SessionContext.class)); calls++;
            if(failBeforeWork)throw new SQLException("private connection failure");
            var oldRows=new HashMap<>(rows);var oldReceipts=new HashMap<>(receipts);var oldAudit=new ArrayList<>(audit);rollback=false;
            try {
                T result=work.execute(this);
                if(!rollback) {beforeAdmit.run();if(!admit.getAsBoolean()){rollback=true;throw new AccessDeniedException("expired");}}
                if(rollback) {if(failRollback)throw new UtilityDAO.UncertainCommitException("rollback",null);
                    rows=oldRows;receipts=oldReceipts;audit=oldAudit;return result;}
                afterAdmission.run();commits++;
                if(loseCommit)throw new UtilityDAO.UncertainCommitException("commit",null);
                return result;
            } catch(UtilityDAO.UncertainCommitException uncertain) {
                if(rollback){rows=oldRows;receipts=oldReceipts;audit=oldAudit;}throw uncertain;
            } catch(SQLException|RuntimeException failure) {
                rows=oldRows;receipts=oldReceipts;audit=oldAudit;
                if(failRollback)throw new UtilityDAO.UncertainCommitException("rollback",failure);throw failure;
            }
        }
        @Override public UtilityPage<UtilityObligationView> search(UtilityFilter filter)throws SQLException {
            calls++;if(readFailure!=null)throw readFailure;afterRead.run();return new UtilityPage<>(List.copyOf(rows.values()),filter.page(),filter.pageSize(),rows.size(),false);
        }
        @Override public Optional<UtilityObligationView> findById(long id)throws SQLException {calls++;if(readFailure!=null)throw readFailure;afterRead.run();return Optional.ofNullable(rows.get(id));}
        @Override public Optional<UtilityMutationReceipt> claimOrLoadRequest(UUID id,String action,long actor,int version,String hash) {
            var old=receipts.get(id);if(old!=null)return Optional.of(old);
            receipts.put(id,new UtilityMutationReceipt(id,action,actor,version,hash,"PENDING",null,null,null,null));return Optional.empty();
        }
        @Override public void completeRequest(UUID id,long obligationId,Long confirmationId,UtilityStatus status,long version) {
            var p=receipts.get(id);receipts.put(id,new UtilityMutationReceipt(id,p.actionKind(),p.actorUserId(),p.payloadVersion(),p.payloadSha256(),"COMPLETED",obligationId,confirmationId,status,version));
        }
        @Override public Optional<String> lockHouseholdApartmentSnapshot(String maHo){snapshotReads++;return Optional.ofNullable(apartment);}
        @Override public Optional<UtilityObligationView> findByBusinessKeyForUpdate(UtilityProvider provider,String key) {
            businessReads++;return rows.values().stream().filter(r->r.provider()==provider&&r.externalInvoiceNumber().equals(key)).findFirst();
        }
        @Override public Optional<UtilityObligationView> findByIdForUpdate(long id){return Optional.ofNullable(rows.get(id));}
        @Override public UtilityObligationView insertObligation(UtilityProvider provider,String key,String household,String apartment,String period,BigDecimal amount,long actor,Instant at)throws SQLException {
            var row=new UtilityObligationView(rows.size()+1,provider,key,household,apartment,period,amount,UtilityStatus.UNPAID,0,actor,at,Optional.empty());rows.put(row.obligationId(),row);
            if(duplicateOnInsert){duplicateOnInsert=false;throw new SQLException("duplicate","23000",1062);}return row;
        }
        @Override public UtilityObligationView insertFullConfirmation(long id,long version,BigDecimal amount,long actor,Instant at) {
            var o=rows.get(id);var paid=new UtilityObligationView(id,o.provider(),o.externalInvoiceNumber(),o.maHo(),o.entryApartmentCode(),o.period(),o.amount(),UtilityStatus.PAID,version+1,o.createdBy(),o.createdAt(),Optional.of(new UtilityFullConfirmation(id,id,amount,actor,at)));rows.put(id,paid);return paid;
        }
        @Override public UtilityObligationView loadImmutableResult(UtilityMutationReceipt receipt) {
            replayLoads++;var o=rows.get(receipt.obligationId());return new UtilityObligationView(o.obligationId(),o.provider(),o.externalInvoiceNumber(),o.maHo(),o.entryApartmentCode(),o.period(),o.amount(),receipt.resultStatus(),receipt.resultVersion(),o.createdBy(),o.createdAt(),receipt.confirmationId()==null?Optional.empty():o.fullConfirmation());
        }
        @Override public Connection connection(){throw new UnsupportedOperationException();}
        @Override public void rollbackOnly(){rollback=true;}
    }
}
