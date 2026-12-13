package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class ResidenceMySqlIT {
    static DatabaseConnection db;
    ResidenceServiceImpl service;
    long head,member;
    final Map<Long,ResidenceBaselineForm> verified=new HashMap<>();
    static final String PROOF="a".repeat(64);
    static final Instant NOW=Instant.parse("2026-12-08T05:00:00Z");
    static void sql(String q)throws Exception{try(var c=db.getConnection();var s=c.createStatement()){s.execute(q);}}
    static long scalar(String q)throws Exception{try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery(q)){r.next();return r.getLong(1);}}
    static void script(String file)throws Exception{
        var text=Files.readString(Path.of(file)).replaceAll("(?m)^\\s*--.*$","");
        try(var c=db.getConnection();var s=c.createStatement()){for(var q:text.split(";"))if(!q.isBlank())s.execute(q);}
    }
    @BeforeAll static void schema()throws Exception{
        db=new DatabaseConnection(DatabaseConfig.load());try(var c=db.getConnection()){assertTrue(c.getCatalog().endsWith("_test"));assertEquals(8,c.getMetaData().getDatabaseMajorVersion());}
        for(var path:List.of("database/schema.sql","database/migrations/us001_household_apartment.sql","database/migrations/us002_residents.sql","database/migrations/us003_resident_version.sql","database/migrations/us004_residence_history.sql","database/migrations/us004_completion.sql","database/migrations/us005_fee_types.sql","database/migrations/us006_fee_rates.sql","database/migrations/us007_billing.sql","database/migrations/us019_audit_log.sql"))script(path);
    }
    ResidenceServiceImpl service(Instant now,AuditTrail audit){return new ResidenceServiceImpl(new ResidenceDAO(db,audit),new RoleBasedAuthorizationService(null),Clock.fixed(now,ResidenceDAO.ZONE),BaselineEvidenceVerifier.syntheticTestOnly(f->f.equals(verified.get(f.residentId()))));}
    ResidenceBaselineForm proof(long id,ResidenceStatus status,ResidenceStatus prior){var f=new ResidenceBaselineForm(id,status,prior,"SYNTHETIC_TEST_ONLY/fixture",PROOF,"SYNTHETIC_TEST_ONLY",ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY);verified.put(id,f);return f;}
    @BeforeEach void seed()throws Exception{
        FeeCategorySessionFixture.use(Role.ADMIN);verified.clear();sql("TRUNCATE audit_logs");sql("TRUNCATE residence_registration_requests");sql("TRUNCATE residence_baseline_evidence");
        // FK-safe fixture rebuild: append-only evidence is preserved in production; disposable tables alone are rebuilt.
        sql("DROP TABLE residence_baseline_evidence");sql("DROP TABLE residence_registration_requests");sql("TRUNCATE residence_changes");script("database/migrations/us004_completion.sql");
        for(var t:List.of("invoice_lines","invoices","billing_periods","residents","households","apartments","fee_rates","fee_types"))sql("DELETE FROM "+t);
        script("database/migrations/us001_seed.sql");script("database/migrations/us002_seed.sql");
        var residents=new ResidentDAO(db);head=residents.findHead("HK-1002").orElseThrow().maNhanKhau();member=residents.findByMaHo("HK-1002").stream().filter(r->!r.isHead()).findFirst().orElseThrow().maNhanKhau();
        // Synthetic fixture explicitly confirms each status. Production migration must obtain real BQT confirmation.
        var baseline=service(Instant.parse("2026-11-15T00:00:00Z"),new SessionAuditTrail());
        for(var household:List.of("HK-1002","HK-0101","HK-0508"))for(var r:residents.findByMaHo(household))assertTrue(baseline.confirmBaseline(proof(r.maNhanKhau(),ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU)).isSuccess());
        sql("TRUNCATE audit_logs");service=service(NOW,new SessionAuditTrail());
    }
    @AfterEach void logout(){FeeCategorySessionFixture.use(null);}
    ResidenceChangeForm form(long id,ResidenceEventType type,String day,String target,Long replacement){return new ResidenceChangeForm(id,type,day,target,null,replacement,null,"Lý do mẫu");}
    @Test void validTransitionHistoryOrderAndReturnRestoresPresentState(){
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-11-30",null,null)).isSuccess());
        assertTrue(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-01",null,null)).isSuccess());
        var h=service.history(member).data().orElseThrow();assertEquals(ResidenceStatus.THUONG_TRU,h.trangThaiHienTai());
        assertEquals(ResidenceEventType.TRO_LAI,h.events().get(0).loaiSuKien());assertEquals("fee-test",h.events().get(0).recordedBy());
    }
    @Test void invalidTransitionsAndDatesDoNotAppend()throws Exception{
        long before=scalar("SELECT COUNT(*) FROM residence_changes");
        assertFalse(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-01",null,null)).isSuccess());
        assertFalse(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-09",null,null)).isSuccess());
        assertFalse(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-11-01",null,null)).isSuccess());
        assertEquals(before,scalar("SELECT COUNT(*) FROM residence_changes"));assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void headLeavingRequiresReplacementAndChangesBothRelations()throws Exception{
        var old=new ResidentUpdateDAO(db,new SessionAuditTrail()).findById(head).orElseThrow();
        assertFalse(service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-01",null,null)).isSuccess());
        assertEquals(old,new ResidentUpdateDAO(db,new SessionAuditTrail()).findById(head).orElseThrow());
        assertTrue(service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-01",null,member)).isSuccess());
        assertEquals(member,new ResidentDAO(db).findHead("HK-1002").orElseThrow().maNhanKhau());
        assertEquals(2,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void transferMovesOneIdentityAndPreservesSourceHead()throws Exception{
        long count=scalar("SELECT COUNT(*) FROM residents");
        assertTrue(service.record(form(member,ResidenceEventType.CHUYEN_HO,"2026-12-01","HK-0101",null)).isSuccess());
        assertEquals(count,scalar("SELECT COUNT(*) FROM residents"));assertEquals("HK-0101",new ResidentUpdateDAO(db,new SessionAuditTrail()).findById(member).orElseThrow().resident().maHo());
        assertEquals(head,new ResidentDAO(db).findHead("HK-1002").orElseThrow().maNhanKhau());
    }
    @Test void auditFailureRollsBackHeadStateVersionsAndHistory()throws Exception{
        var dao=new ResidentUpdateDAO(db,new SessionAuditTrail());var old=dao.findById(head);var next=dao.findById(member);long count=scalar("SELECT COUNT(*) FROM residence_changes");
        var calls=new java.util.concurrent.atomic.AtomicInteger();var real=new SessionAuditTrail();
        var faulty=service(NOW,(c,a,id,b,f)->{if(calls.incrementAndGet()==2)throw new SQLException("forced");real.record(c,a,id,b,f);});
        assertEquals(ResidentResult.Status.SYSTEM_ERROR,faulty.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-01",null,member)).status());
        assertEquals(old,dao.findById(head));assertEquals(next,dao.findById(member));assertEquals(count,scalar("SELECT COUNT(*) FROM residence_changes"));assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void adminAccountantHistoryAndDeniedWrites()throws Exception{
        for(var role:Arrays.asList(Role.ACCOUNTANT,Role.RESIDENT,null)){
            FeeCategorySessionFixture.use(role);assertThrows(AccessDeniedException.class,()->service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-01",null,null)));
            if(role==Role.ACCOUNTANT)assertTrue(service.history(member).isSuccess());else assertThrows(AccessDeniedException.class,()->service.history(member));
        }assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void cutoffIsBangkokMidnightAndLateEntriesNeverMutateInvoices()throws Exception{
        sql("INSERT IGNORE INTO users(id,username,password_hash,ho_ten,role) VALUES(71,'fee-test','synthetic','Test','ADMIN')");
        sql("INSERT INTO billing_periods(ky_thu,han_nop,created_by,created_at) VALUES('2026-11','2026-12-15',71,NOW())");
        sql("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,han_nop,created_at) SELECT 'SNAPSHOT','2026-11',ma_ho,so_can_ho,80,3,30000,'2026-12-15',NOW() FROM households WHERE ma_ho='HK-1002'");
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-02",null,null)).isSuccess());
        try(var c=db.getConnection()){assertEquals(3,ResidenceDAO.countsAt(c,YearMonth.of(2026,12)).get("HK-1002"));assertEquals(2,ResidenceDAO.countsAt(c,YearMonth.of(2027,1)).get("HK-1002"));}
        assertEquals(3,scalar("SELECT so_nhan_khau FROM invoices WHERE ma_hoa_don='SNAPSHOT'"));
        var inputs=new BillingDAO(db).inReadOnlyTransaction(tx->tx.loadInputs(YearMonth.of(2026,12)));
        assertEquals(3,inputs.households().stream().filter(h->h.maHo().equals("HK-1002")).findFirst().orElseThrow().soNhanKhau());
    }
    @Test void unknownPreBaselineCutoffFailsClosedAndHistoryIsAppendOnly()throws Exception{
        try(var c=db.getConnection()){assertThrows(SQLException.class,()->ResidenceDAO.countsAt(c,YearMonth.of(2026,11)));}
        assertThrows(Exception.class,()->sql("UPDATE residence_changes SET ghi_chu='changed'"));
        assertThrows(Exception.class,()->sql("DELETE FROM residence_changes"));
    }
    @Test void correctionAndNewPersonRemainExplicitlyGated()throws Exception{
        assertFalse(service.record(new ResidenceChangeForm(member,ResidenceEventType.DINH_CHINH,"2026-12-01",null,null,null,1L,"reason")).isSuccess());
        assertFalse(service.record(form(member,ResidenceEventType.SINH,"2026-12-01",null,null)).isSuccess());
        assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void terminalStatesRejectTransitionsAndDepartedRequiresNewArrival() {
        assertTrue(service.record(form(member,ResidenceEventType.MAT,"2026-12-01",null,null)).isSuccess());
        assertFalse(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-02",null,null)).isSuccess());
        assertFalse(service.record(new ResidenceChangeForm(member,ResidenceEventType.CHUYEN_DEN,"2026-12-02","HK-1002",ResidenceStatus.THUONG_TRU,null,null,null)).isSuccess());
    }
    @Test void soleHeadDepartureAndNewArrivalReestablishHead()throws Exception {
        long sole=new ResidentDAO(db).findHead("HK-0101").orElseThrow().maNhanKhau();
        assertTrue(service.record(form(sole,ResidenceEventType.CHUYEN_DI,"2026-12-01",null,null)).isSuccess());
        assertTrue(new ResidentDAO(db).findHead("HK-0101").isEmpty());
        assertFalse(service.record(form(sole,ResidenceEventType.TRO_LAI,"2026-12-02",null,null)).isSuccess());
        assertTrue(service.record(new ResidenceChangeForm(sole,ResidenceEventType.CHUYEN_DEN,"2026-12-02","HK-0101",ResidenceStatus.TAM_TRU,null,null,null)).isSuccess());
        assertEquals(sole,new ResidentDAO(db).findHead("HK-0101").orElseThrow().maNhanKhau());
    }
    @Test void temporaryResidentReturnsToTemporaryAndExactCutoffUsesNewState()throws Exception {
        var r=new Resident(0,"HK-1002","Nguyễn Tạm Trú",LocalDate.of(1990,1,1),Gender.NAM,"071990000099",RelationToHead.KHAC,LocalDate.of(2024,1,1));
        var added=(ResidentRepository.Added)new ResidentDAO(db,new SessionAuditTrail()).insert(r,ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        long id=added.resident().maNhanKhau();
        assertTrue(service(Instant.parse("2026-11-15T00:00:00Z"),new SessionAuditTrail()).confirmBaseline(proof(id,ResidenceStatus.TAM_TRU,ResidenceStatus.TAM_TRU)).isSuccess());
        assertTrue(service.record(form(id,ResidenceEventType.TAM_VANG,"2026-12-01",null,null)).isSuccess());
        try(var c=db.getConnection()){assertEquals(3,ResidenceDAO.countsAt(c,YearMonth.of(2026,12)).get("HK-1002"));}
        assertTrue(service.record(form(id,ResidenceEventType.TRO_LAI,"2026-12-02",null,null)).isSuccess());
        assertEquals(ResidenceStatus.TAM_TRU,service.history(id).data().orElseThrow().trangThaiHienTai());
    }
    @Test void concurrentTerminalTransitionsHaveOneWinner()throws Exception {
        var start=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->{start.await();return service.record(form(member,ResidenceEventType.MAT,"2026-12-01",null,null));});
            var b=pool.submit(()->{start.await();return service.record(form(member,ResidenceEventType.CHUYEN_DI,"2026-12-01",null,null));});
            start.countDown();var outcomes=List.of(a.get(15,java.util.concurrent.TimeUnit.SECONDS),b.get(15,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,outcomes.stream().filter(ResidentResult::isSuccess).count());
        }finally{pool.shutdownNow();}
    }
}
