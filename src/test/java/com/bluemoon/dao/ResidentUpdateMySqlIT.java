package com.bluemoon.dao;

import com.bluemoon.config.*;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Dedicated disposable schema; real MySQL, transaction, version trigger and SessionAuditTrail. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class ResidentUpdateMySqlIT {
    static DatabaseConnection db;
    ResidentUpdateDAO dao;
    @BeforeAll static void schema() throws Exception {
        db=new DatabaseConnection(DatabaseConfig.load());
        try(var c=db.getConnection()) { assertTrue(c.getCatalog().endsWith("_test")); assertEquals(8,c.getMetaData().getDatabaseMajorVersion()); }
        for(var p:List.of("us001_household_apartment.sql","us002_residents.sql","us003_resident_version.sql","us019_audit_log.sql")) script(p);
    }
    public static void script(String path) throws Exception {
        var text=Files.readString(Path.of("database/migrations/"+path)).replaceAll("(?m)^\\s*--.*$","");
        try(var c=db.getConnection();var s=c.createStatement()) { for(var sql:text.split(";")) if(!sql.isBlank()) s.execute(sql); }
    }
    static void sql(String text) throws Exception { try(var c=db.getConnection();var s=c.createStatement()) { s.execute(text); } }
    static long scalar(String text) throws Exception {try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery(text)) {r.next();return r.getLong(1);} }
    @BeforeEach void seed() throws Exception {
        // Only this opt-in disposable schema: clear append-only child fixtures before parent rows.
        sql("DROP TABLE IF EXISTS residence_baseline_evidence");
        sql("DROP TABLE IF EXISTS residence_registration_requests");
        try(var c=db.getConnection();var tables=c.getMetaData().getTables(c.getCatalog(),null,"residence_changes",new String[]{"TABLE"})) {
            if(tables.next())sql("TRUNCATE residence_changes");
        }
        script("us004_residence_history.sql");script("us004_completion.sql");
        sql("TRUNCATE audit_logs"); sql("DELETE FROM residents"); sql("DELETE FROM households");sql("DELETE FROM apartments");
        script("us001_seed.sql");script("us002_seed.sql");
        FeeCategorySessionFixture.use(Role.ADMIN);dao=new ResidentUpdateDAO(db,new SessionAuditTrail());
        var verifier=BaselineEvidenceVerifier.syntheticTestOnly(f->"SYNTHETIC_TEST_ONLY/us003".equals(f.evidenceReference()));
        var service=new ResidenceServiceImpl(new ResidenceDAO(db,new SessionAuditTrail()),new RoleBasedAuthorizationService(null),
            java.time.Clock.fixed(java.time.Instant.parse("2026-11-15T00:00:00Z"),ResidenceDAO.ZONE),verifier);
        for(var household:List.of("HK-1002","HK-0101","HK-0508"))for(var r:new ResidentDAO(db).findByMaHo(household))
            assertTrue(service.confirmBaseline(new ResidenceBaselineForm(r.maNhanKhau(),ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU,
                "SYNTHETIC_TEST_ONLY/us003","a".repeat(64),"SYNTHETIC_TEST_ONLY",ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY)).isSuccess());
        sql("TRUNCATE audit_logs");
    }
    @AfterEach void logout() { FeeCategorySessionFixture.use(null); }
    ResidentSnapshot head() throws Exception {return dao.findById(new ResidentDAO(db).findHead("HK-1002").orElseThrow().maNhanKhau()).orElseThrow();}
    ResidentSnapshot member() throws Exception {return dao.findById(new ResidentDAO(db).findByMaHo("HK-1002").stream().filter(r->!r.isHead()).findFirst().orElseThrow().maNhanKhau()).orElseThrow();}
    Resident change(ResidentSnapshot s,String name) {var r=s.resident();return new Resident(r.maNhanKhau(),r.maHo(),name,r.ngaySinh(),r.gioiTinh(),r.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen());}
    @Test void personalRoundTripAndStale() throws Exception {
        var old=head();var outcome=dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),null));
        var saved=((ResidentUpdateRepository.Updated)outcome).snapshot();assertEquals(old.version()+1,saved.version());
        assertEquals("Nguyễn Minh Bình",saved.resident().hoTen());assertEquals(old.resident().maHo(),saved.resident().maHo());
        assertInstanceOf(ResidentUpdateRepository.Stale.class,dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Nam"),null)));
        assertEquals(saved,dao.findById(old.resident().maNhanKhau()).orElseThrow());assertEquals(1,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void migrationRerunPreservesVersionsAndUs002DemotionInvalidatesEditor() throws Exception {
        var old=head(); var r=old.resident();
        new ResidentDAO(db,new SessionAuditTrail()).insert(new Resident(0,r.maHo(),"Nguyễn Minh Nam",r.ngaySinh(),r.gioiTinh(),"071991000097",RelationToHead.CHU_HO,r.ngayChuyenDen()),ResidentRepository.HeadPolicy.REPLACE_HEAD_IF_UNCHANGED,r.maNhanKhau());
        assertEquals(old.version()+1,dao.findById(r.maNhanKhau()).orElseThrow().version());script("us003_resident_version.sql");
        assertEquals(old.version()+1,dao.findById(r.maNhanKhau()).orElseThrow().version());
        assertInstanceOf(ResidentUpdateRepository.Stale.class,dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),null)));
    }
    @Test void concurrentSameVersionHasOneWinner() throws Exception {
        var old=head();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {var a=pool.submit(()->{start.await();return dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),null));});
            var b=pool.submit(()->{start.await();return dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Nam"),null));});
            start.countDown();var outcomes=List.of(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
            assertEquals(1,outcomes.stream().filter(x->x instanceof ResidentUpdateRepository.Updated).count());
            assertEquals(1,outcomes.stream().filter(x->x instanceof ResidentUpdateRepository.Stale).count());
        } finally {pool.shutdownNow();}
    }
    @Test void headTransferAndRedactedAudit() throws Exception {
        var old=head();var next=member();
        assertInstanceOf(ResidentUpdateRepository.Updated.class,dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),next)));
        assertFalse(dao.findById(old.resident().maNhanKhau()).orElseThrow().resident().isHead());
        assertTrue(dao.findById(next.resident().maNhanKhau()).orElseThrow().resident().isHead());
        assertEquals(next.version()+1,dao.findById(next.resident().maNhanKhau()).orElseThrow().version());
        assertEquals(1,scalar("SELECT COUNT(*) FROM residents WHERE ma_ho='HK-1002' AND quan_he_chu_ho='CHU_HO'"));
        try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT before_data,after_data,actor_user_id FROM audit_logs WHERE action='RESIDENT_UPDATE'")) {
            assertTrue(r.next());var payload=r.getString(1)+r.getString(2);assertFalse(payload.contains("Nguyễn Minh Bình"));
            assertFalse(payload.contains(old.resident().soCccd()));assertFalse(payload.contains(old.resident().ngaySinh().toString()));assertEquals(71,r.getLong(3));
        }
    }
    @Test void secondAuditFailureRollsBackBothVersionsAndFirstAudit() throws Exception {
        var old=head();var next=member();var calls=new java.util.concurrent.atomic.AtomicInteger();var real=new SessionAuditTrail();
        var faulty=new ResidentUpdateDAO(db,(c,a,id,b,f)->{if(calls.incrementAndGet()==2)throw new SQLException("forced");real.record(c,a,id,b,f);});
        assertThrows(SQLException.class,()->faulty.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),next)));
        assertEquals(old,dao.findById(old.resident().maNhanKhau()).orElseThrow());assertEquals(next,dao.findById(next.resident().maNhanKhau()).orElseThrow());
        assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void staleReplacementAndForeignReplacementDoNotWrite() throws Exception {
        var old=head();var next=member();sql("UPDATE residents SET ho_ten=ho_ten WHERE ma_nhan_khau="+next.resident().maNhanKhau());
        assertInstanceOf(ResidentUpdateRepository.Stale.class,dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),next)));
        var foreign=dao.findById(new ResidentDAO(db).findHead("HK-0101").orElseThrow().maNhanKhau()).orElseThrow();
        assertInstanceOf(ResidentUpdateRepository.Rejected.class,dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),foreign)));
        assertEquals(old,head());assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void duplicateRollsBackFieldsAndVersion() throws Exception {
        var old=head();var r=old.resident();var duplicate=member().resident().soCccd();
        assertThrows(ResidentDuplicateException.class,()->dao.apply(new ResidentUpdateRepository.UpdateRequest(old,new Resident(r.maNhanKhau(),r.maHo(),"Nguyễn Minh Bình",r.ngaySinh(),r.gioiTinh(),duplicate,r.quanHeChuHo(),r.ngayChuyenDen()),null)));
        assertEquals(old,head());assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
    @Test void missingAndImmutableFieldChangeAreRejected() throws Exception {
        var old=head();var r=old.resident();
        assertInstanceOf(ResidentUpdateRepository.Rejected.class,dao.apply(new ResidentUpdateRepository.UpdateRequest(old,new Resident(r.maNhanKhau(),"HK-0101",r.hoTen(),r.ngaySinh(),r.gioiTinh(),r.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen()),null)));
        var absent=new ResidentSnapshot(new Resident(999999,r.maHo(),r.hoTen(),r.ngaySinh(),r.gioiTinh(),r.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen()),0);
        assertInstanceOf(ResidentUpdateRepository.Missing.class,dao.apply(new ResidentUpdateRepository.UpdateRequest(absent,absent.resident(),null)));
    }
    @Test void lostSessionAtAuditRollsBack() throws Exception {
        var old=head();FeeCategorySessionFixture.use(null);assertThrows(SQLException.class,()->dao.apply(new ResidentUpdateRepository.UpdateRequest(old,change(old,"Nguyễn Minh Bình"),null)));
        assertEquals(old,head());assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
    }
}
