package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.sql.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/** Inherits the 13 core regression cases; adds the completion AC08/10/11/12 assertions. */
class ResidenceCompletionMySqlIT extends ResidenceMySqlIT {
    ResidenceChange absence(){return service.record(form(member,ResidenceEventType.TAM_VANG,"2026-11-30",null,null)).data().orElseThrow();}
    ResidenceCorrectionForm correction(ResidenceChange e,ResidenceEventType type,String day,String reason){return new ResidenceCorrectionForm(e.id(),type,day,e.maHoNguon(),e.maHoDich(),reason,null);}
    ResidenceNewResidentForm newPerson(String key,ResidenceEventType event){
        return new ResidenceNewResidentForm(key,new ResidentForm("HK-1002","Nguyễn Cư Dân Mới","1990-01-01",Gender.NAM,"071990000098",RelationToHead.KHAC,"2026-12-02"),event,"2026-12-02","Synthetic reason");
    }
    List<String> snapshot(String table)throws Exception{
        var result=new ArrayList<String>();try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT * FROM "+table)){
            while(r.next()){var row=new ArrayList<String>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)row.add(r.getString(i));result.add(row.toString());}
        }Collections.sort(result);return result;
    }
    Map<String,List<String>> database()throws Exception{var result=new TreeMap<String,List<String>>();for(var t:List.of("residents","residence_changes","audit_logs","residence_baseline_evidence","residence_registration_requests","invoices","invoice_lines"))result.put(t,snapshot(t));return result;}
    @Test void correctionPreservesOriginalAndShowsLinkedBeforeAfter()throws Exception{
        var original=absence();var old=snapshot("residence_changes");
        var result=service.correct(correction(original,ResidenceEventType.TAM_VANG,"2026-12-02","corrected reason"));assertTrue(result.isSuccess(),result.message());
        var saved=result.data().orElseThrow();assertEquals(original.id(),saved.correctsEventId());assertEquals(ResidenceEventType.TAM_VANG,saved.loaiSuKien());
        assertEquals("corrected reason",saved.ghiChu());assertEquals(member,saved.maNhanKhau());assertEquals("fee-test",saved.recordedBy());
        assertTrue(snapshot("residence_changes").containsAll(old));var h=service.history(member).data().orElseThrow();assertTrue(h.events().contains(original));assertTrue(h.events().contains(saved));
        try(var c=db.getConnection()){assertEquals(3,ResidenceDAO.countsAt(c,YearMonth.of(2026,12)).get("HK-1002"));assertEquals(2,ResidenceDAO.countsAt(c,YearMonth.of(2027,1)).get("HK-1002"));}
        assertEquals(1,scalar("SELECT COUNT(*) FROM audit_logs WHERE after_data->>'$.corrects_event_id'='"+original.id()+"'"));
    }
    @Test void replayRejectsCorrectionThatBreaksLaterTransitionAndRollsBack()throws Exception{
        var e=absence();assertTrue(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-01",null,null)).isSuccess());var before=database();
        var result=service.correct(correction(e,ResidenceEventType.CHUYEN_DI,"2026-11-30","wrong"));
        assertFalse(result.isSuccess());assertTrue(result.fieldErrors().containsKey("dinh_chinh"));assertEquals(before,database());
    }
    @Test void correctionReplayOfReturnRestoresTemporaryStatusAndLatestRecordUsesProjection()throws Exception{
        var e=absence();assertTrue(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-01",null,null)).isSuccess());
        var result=service.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-11-29","date correction"));assertTrue(result.isSuccess());
        assertEquals(ResidenceStatus.THUONG_TRU,service.history(member).data().orElseThrow().trangThaiHienTai());
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-03",null,null)).isSuccess());
    }
    @Test void repeatedCorrectionRequiresCurrentLeaf()throws Exception{
        var e=absence();var first=service.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-11-29","one")).data().orElseThrow();var before=database();
        assertFalse(service.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-11-28","stale")).isSuccess());assertEquals(before,database());
        assertTrue(service.correct(correction(first,ResidenceEventType.TAM_VANG,"2026-11-28","two")).isSuccess());
    }
    @Test void correctionAuditFailureRollsBackEventAndResidentVersion()throws Exception{
        var e=absence();var before=database();var faulty=service(NOW,(c,a,id,b,f)->{throw new SQLException("audit failure");});
        assertEquals(ResidentResult.Status.SYSTEM_ERROR,faulty.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-12-02","reason")).status());assertEquals(before,database());
    }
    @Test void correctionAllowlistBaselineIdentityAndDatesAreEnforced()throws Exception{
        var baseline=service.history(member).data().orElseThrow().events().get(0);var before=database();
        assertFalse(service.correct(correction(baseline,ResidenceEventType.TAM_VANG,"2026-12-01","x")).isSuccess());
        assertFalse(service.correct(correction(baseline,ResidenceEventType.BASELINE,"2026-12-01","x")).isSuccess());assertEquals(before,database());
        var names=Arrays.stream(ResidenceCorrectionForm.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList();
        assertFalse(names.contains("maNhanKhau"));assertFalse(names.contains("hoTen"));assertFalse(names.contains("recordedBy"));assertFalse(names.contains("recordedAt"));
    }
    @Test void newResidentAndInitialEventAuditCommitTogetherAndReplayIsIdempotent()throws Exception{
        long count=scalar("SELECT COUNT(*) FROM residents");var f=newPerson(UUID.randomUUID().toString(),ResidenceEventType.CHUYEN_DEN);
        var first=service.register(f);assertTrue(first.isSuccess(),first.message());var event=first.data().orElseThrow();assertEquals(count+1,scalar("SELECT COUNT(*) FROM residents"));
        assertEquals(2,scalar("SELECT COUNT(*) FROM audit_logs"));var before=database();assertEquals(event,service.register(f).data().orElseThrow());assertEquals(before,database());
        try(var c=db.getConnection()){assertEquals(3,ResidenceDAO.countsAt(c,YearMonth.of(2026,12)).get("HK-1002"));assertEquals(4,ResidenceDAO.countsAt(c,YearMonth.of(2027,1)).get("HK-1002"));}
    }
    @Test void requestPayloadConflictAndDuplicatePersonNeverAppendAnEvent()throws Exception{
        var f=newPerson(UUID.randomUUID().toString(),ResidenceEventType.TAM_TRU);assertTrue(service.register(f).isSuccess());var before=database();
        var conflict=new ResidenceNewResidentForm(f.requestId(),f.resident(),ResidenceEventType.CHUYEN_DEN,f.effectiveDate(),f.reason());
        assertTrue(service.register(conflict).fieldErrors().containsKey("request_id"));
        assertEquals(ResidentResult.Status.DUPLICATE,service.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.TAM_TRU)).status());assertEquals(before,database());
    }
    @Test void originalUs002ValidationRunsWithoutModifyingItsModule()throws Exception{
        var f=newPerson(UUID.randomUUID().toString(),ResidenceEventType.SINH);var r=f.resident();var before=database();
        for(var bad:List.of(new ResidentForm(r.maHo(),"",r.ngaySinh(),r.gioiTinh(),r.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen()),
            new ResidentForm(r.maHo(),r.hoTen(),r.ngaySinh(),r.gioiTinh(),"",r.quanHeChuHo(),r.ngayChuyenDen()),
            new ResidentForm(r.maHo(),r.hoTen(),"2026-12-08",r.gioiTinh(),r.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen()))){
            assertEquals(ResidentResult.Status.VALIDATION_ERROR,service.register(new ResidenceNewResidentForm(f.requestId(),bad,f.eventType(),f.effectiveDate(),f.reason())).status());assertEquals(before,database());
        }
    }
    @Test void failureOnResidenceAuditRollsBackResidentAndEarlierCreateAudit()throws Exception{
        var calls=new AtomicInteger();var real=new SessionAuditTrail();var before=database();
        var faulty=service(NOW,(c,a,id,b,f)->{assertFalse(c.getAutoCommit());if(calls.incrementAndGet()==2)throw new SQLException("fail event audit");real.record(c,a,id,b,f);});
        assertEquals(ResidentResult.Status.SYSTEM_ERROR,faulty.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.SINH)).status());assertEquals(2,calls.get());assertEquals(before,database());
    }
    @Test void concurrentRegistrationSameKeyHasOneIdentityAndEvent()throws Exception{
        long count=scalar("SELECT COUNT(*) FROM residents");var f=newPerson(UUID.randomUUID().toString(),ResidenceEventType.TAM_TRU);var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return service.register(f);});var b=pool.submit(()->{start.await();return service.register(f);});start.countDown();var x=a.get(20,TimeUnit.SECONDS);var y=b.get(20,TimeUnit.SECONDS);assertTrue(x.isSuccess(),x.message());assertTrue(y.isSuccess(),y.message());assertEquals(x.data(),y.data());assertEquals(count+1,scalar("SELECT COUNT(*) FROM residents"));assertEquals(1,scalar("SELECT COUNT(*) FROM residence_registration_requests"));}finally{pool.shutdownNow();}
    }
    @Test void missingEvidenceAndPriorStatusFailWithBaselineKey()throws Exception{
        var before=database();assertTrue(service.confirmBaseline(member,ResidenceStatus.THUONG_TRU).fieldErrors().containsKey("baseline"));
        assertTrue(service.confirmBaseline(new ResidenceBaselineForm(member,ResidenceStatus.TAM_VANG,null,"proof",PROOF,"BQT")).fieldErrors().containsKey("baseline"));
        assertTrue(service.confirmBaseline(new ResidenceBaselineForm(member,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU,"forged",PROOF,"BQT")).fieldErrors().containsKey("baseline"));assertEquals(before,database());
    }
    @Test void verifiedTemporaryAbsenceBaselineRequiresExactTrustedEvidenceAndRestoresPrior()throws Exception{
        var r=(ResidentRepository.Added)new ResidentDAO(db).insert(new Resident(0,"HK-1002","Nguyễn Chứng Cứ",LocalDate.of(1990,1,1),Gender.NAM,"071990000097",RelationToHead.KHAC,LocalDate.of(2024,1,1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        long id=r.resident().maNhanKhau();var f=proof(id,ResidenceStatus.TAM_VANG,ResidenceStatus.TAM_TRU);
        assertTrue(service(Instant.parse("2026-11-15T00:00:00Z"),new SessionAuditTrail()).confirmBaseline(f).isSuccess());
        assertTrue(service.record(form(id,ResidenceEventType.TRO_LAI,"2026-12-01",null,null)).isSuccess());assertEquals(ResidenceStatus.TAM_TRU,service.history(id).data().orElseThrow().trangThaiHienTai());
        assertEquals(1,scalar("SELECT COUNT(*) FROM residence_baseline_evidence WHERE evidence_reference='SYNTHETIC_TEST_ONLY/fixture' AND event_id=(SELECT MIN(id) FROM residence_changes WHERE ma_nhan_khau="+id+")"));
    }
    @Test void baselineAuditFailureRollsBackEvidenceAndEvent()throws Exception{
        var r=(ResidentRepository.Added)new ResidentDAO(db).insert(new Resident(0,"HK-1002","Nguyễn Bằng Chứng",LocalDate.of(1990,1,1),Gender.NAM,"071990000096",RelationToHead.KHAC,LocalDate.of(2024,1,1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        var f=proof(r.resident().maNhanKhau(),ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU);var before=database();
        assertEquals(ResidentResult.Status.SYSTEM_ERROR,service(NOW,(c,a,id,b,after)->{throw new SQLException("forced");}).confirmBaseline(f).status());assertEquals(before,database());
    }
    @Test void eligibilityUnknownAbsentAndTerminalAreBlockedAcrossBothDaos()throws Exception{
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-01",null,null)).isSuccess());var before=database();
        var result=service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-02",null,member));assertTrue(result.fieldErrors().containsKey("eligibility"));assertEquals(before,database());
        var dao=new ResidentUpdateDAO(db,new SessionAuditTrail());var old=dao.findById(head).orElseThrow();var target=dao.findById(member).orElseThrow();
        var outcome=dao.apply(new ResidentUpdateRepository.UpdateRequest(old,old.resident(),target));assertTrue(((ResidentUpdateRepository.Rejected)outcome).fieldErrors().containsKey("eligibility"));assertEquals(before,database());
    }
    @Test void deniedRolesCannotUseAnyCompletionWriteApi()throws Exception{
        var e=absence();var before=database();
        for(var role:Arrays.asList(Role.ACCOUNTANT,Role.RESIDENT,null)){FeeCategorySessionFixture.use(role);
            assertThrows(AccessDeniedException.class,()->service.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-12-01","x")));
            assertThrows(AccessDeniedException.class,()->service.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.SINH)));
            assertThrows(AccessDeniedException.class,()->service.confirmBaseline(proof(member,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU)));
        }assertEquals(before,database());
    }
    @Test void verificationApiSeparatesSyntheticUnverifiedAndNewRegistration()throws Exception{
        assertEquals(ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY,service.verification(member).data().orElseThrow().status());
        var registered=service.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.CHUYEN_DEN)).data().orElseThrow();
        assertEquals(ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT,service.verification(registered.maNhanKhau()).data().orElseThrow().status());
        var r=(ResidentRepository.Added)new ResidentDAO(db).insert(new Resident(0,"HK-1002","Nguyễn Chưa Xác Minh",LocalDate.of(1990,1,1),Gender.NAM,"071990000095",RelationToHead.KHAC,LocalDate.of(2024,1,1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        assertEquals(ResidenceVerificationStatus.UNVERIFIED,service.verification(r.resident().maNhanKhau()).data().orElseThrow().status());
        assertTrue(service.history(r.resident().maNhanKhau()).fieldErrors().containsKey("baseline"));
        try(var c=db.getConnection()){assertThrows(BaselineUnavailableException.class,()->ResidenceDAO.countsAt(c,YearMonth.of(2026,12)));}
    }
    @Test void realAndSyntheticClaimsRequireDistinctTrustedVerifierMode()throws Exception{
        var f=proof(member,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU);var before=database();
        var noEvidence=new ResidenceServiceImpl(new ResidenceDAO(db,new SessionAuditTrail()),new RoleBasedAuthorizationService(null),Clock.fixed(NOW,ResidenceDAO.ZONE));
        assertTrue(noEvidence.confirmBaseline(f).fieldErrors().containsKey("baseline"));
        var wrongMode=new ResidenceServiceImpl(new ResidenceDAO(db,new SessionAuditTrail()),new RoleBasedAuthorizationService(null),Clock.fixed(NOW,ResidenceDAO.ZONE),claim->true);
        assertTrue(wrongMode.confirmBaseline(f).fieldErrors().containsKey("baseline"));
        var realClaim=new ResidenceBaselineForm(member,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU,"UNAVAILABLE_REAL_EVIDENCE",PROOF,"UNAVAILABLE",ResidenceVerificationStatus.VERIFIED_BQT);
        assertTrue(noEvidence.confirmBaseline(realClaim).fieldErrors().containsKey("baseline"));assertEquals(before,database());
    }
    @Test void eventWriteFailureNeverLeavesOrphanResidentOrCreateAudit()throws Exception{
        var before=database();sql("CREATE TRIGGER us004_test_event_fail BEFORE INSERT ON residence_changes FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='synthetic event failure'");
        try{assertEquals(ResidentResult.Status.SYSTEM_ERROR,service.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.SINH)).status());assertEquals(before,database());}
        finally{sql("DROP TRIGGER us004_test_event_fail");}
    }
    @Test void evidenceWriteFailureRollsBackBaselineAndAlreadyWrittenAudit()throws Exception{
        var r=(ResidentRepository.Added)new ResidentDAO(db).insert(new Resident(0,"HK-1002","Nguyễn Thiếu Bằng Chứng",LocalDate.of(1990,1,1),Gender.NAM,"071990000094",RelationToHead.KHAC,LocalDate.of(2024,1,1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        var f=proof(r.resident().maNhanKhau(),ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU);var before=database();
        sql("CREATE TRIGGER us004_test_proof_fail BEFORE INSERT ON residence_baseline_evidence FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='synthetic proof failure'");
        try{assertEquals(ResidentResult.Status.SYSTEM_ERROR,service.confirmBaseline(f).status());assertEquals(before,database());}finally{sql("DROP TRIGGER us004_test_proof_fail");}
    }
    @Test void correctionConcurrentSameLeafHasOneWinner()throws Exception{
        var e=absence();var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{var a=pool.submit(()->{start.await();return service.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-11-29","one"));});var b=pool.submit(()->{start.await();return service.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-11-28","two"));});start.countDown();var results=List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));assertEquals(1,results.stream().filter(ResidentResult::isSuccess).count());assertEquals(1,scalar("SELECT COUNT(*) FROM residence_changes WHERE corrects_event_id="+e.id()));}finally{pool.shutdownNow();}
    }
    @Test void terminalAndUnknownHeadCandidatesAreIneligibleUnderAc14()throws Exception{
        assertTrue(service.record(form(member,ResidenceEventType.CHUYEN_DI,"2026-12-01",null,null)).isSuccess());var before=database();
        assertTrue(service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-02",null,member)).fieldErrors().containsKey("eligibility"));assertEquals(before,database());
        var r=(ResidentRepository.Added)new ResidentDAO(db).insert(new Resident(0,"HK-1002","Nguyễn Chưa Có Mốc",LocalDate.of(1990,1,1),Gender.NAM,"071990000093",RelationToHead.KHAC,LocalDate.of(2024,1,1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);before=database();
        assertTrue(service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-02",null,r.resident().maNhanKhau())).fieldErrors().containsKey("eligibility"));assertEquals(before,database());
    }
    @Test void correctedCutoffNeverRewritesPublishedInvoiceAndLines()throws Exception{
        var e=service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-02",null,null)).data().orElseThrow();
        sql("INSERT IGNORE INTO users(id,username,password_hash,ho_ten,role) VALUES(71,'fee-test','synthetic-only','SYNTHETIC_TEST_ONLY','ADMIN')");
        sql("INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh) VALUES('TEST_FEE','Synthetic fee','BAT_BUOC','THEO_NHAN_KHAU')");
        sql("INSERT INTO billing_periods(ky_thu,han_nop,created_by,created_at) VALUES('2026-12','2026-12-15',71,NOW())");
        sql("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,han_nop,created_at) SELECT 'TEST-PUBLISHED','2026-12',ma_ho,so_can_ho,80,3,30000,'2026-12-15',NOW() FROM households WHERE ma_ho='HK-1002'");
        sql("INSERT INTO invoice_lines VALUES('TEST-PUBLISHED','TEST_FEE','Synthetic fee','THEO_NHAN_KHAU',3,10000,'2026-12-01',30000)");
        var invoices=snapshot("invoices");var lines=snapshot("invoice_lines");
        assertTrue(service.correct(correction(e,ResidenceEventType.TAM_VANG,"2026-11-30","correct cutoff")).isSuccess());
        try(var c=db.getConnection()){assertEquals(2,ResidenceDAO.countsAt(c,YearMonth.of(2026,12)).get("HK-1002"));}
        assertEquals(invoices,snapshot("invoices"));assertEquals(lines,snapshot("invoice_lines"));
    }
    @Test void unverifiedHistoryBlocksBillingServiceBeforeCreatingAnyInvoice()throws Exception{
        new ResidentDAO(db).insert(new Resident(0,"HK-1002","Nguyễn Chưa Xác Nhận",LocalDate.of(1990,1,1),Gender.NAM,"071990000092",RelationToHead.KHAC,LocalDate.of(2024,1,1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        var billing=new BillingServiceImpl(new BillingDAO(db,new SessionAuditTrail()),new RoleBasedAuthorizationService(null),Clock.fixed(NOW,ResidenceDAO.ZONE));
        var before=database();var result=billing.generatePeriod("2026-12");assertEquals(BillingResult.Status.VALIDATION_ERROR,result.status());assertTrue(result.fieldErrors().containsKey("baseline"));
        assertEquals(before,database());assertEquals(0,scalar("SELECT COUNT(*) FROM billing_periods"));
    }
    @Test void persistedLegacyBaselineWithoutProofIsNotPromotedToVerified()throws Exception{
        var r=(ResidentRepository.Added)new ResidentDAO(db).insert(new Resident(0,"HK-1002","Nguyễn Mốc Thiếu Chứng",LocalDate.of(1990,1,1),Gender.NAM,"071990000091",RelationToHead.KHAC,LocalDate.of(2024,1,1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        long id=r.resident().maNhanKhau();
        sql("INSERT INTO residence_changes(ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,recorded_at,recorded_by) VALUES("+id+",'BASELINE','2026-11-15','2026-11-15','TAM_VANG',NULL,'HK-1002','HK-1002','2026-11-15','SYNTHETIC_TEST_ONLY')");
        assertEquals(ResidenceVerificationStatus.UNVERIFIED,service.verification(id).data().orElseThrow().status());assertTrue(service.history(id).fieldErrors().containsKey("baseline"));
        try(var c=db.getConnection()){assertThrows(BaselineUnavailableException.class,()->ResidenceDAO.countsAt(c,YearMonth.of(2026,12)));}
    }
    @Test void correctingInitialEventTypeReplaysLaterReturnWithoutOverwritingLaterRows()throws Exception{
        var created=service.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.SINH)).data().orElseThrow();long id=created.maNhanKhau();
        assertTrue(service.record(form(id,ResidenceEventType.TAM_VANG,"2026-12-03",null,null)).isSuccess());
        var returned=service.record(form(id,ResidenceEventType.TRO_LAI,"2026-12-04",null,null)).data().orElseThrow();
        var result=service.correct(correction(created,ResidenceEventType.TAM_TRU,"2026-12-02","correct initial event type"));assertTrue(result.isSuccess(),result.message());
        var h=service.history(id).data().orElseThrow();assertEquals(ResidenceStatus.TAM_TRU,h.trangThaiHienTai());assertTrue(h.events().contains(returned),"Original later row stays unchanged; current state is replayed");
    }
    @Test void correctingTransferTargetReplaysHouseholdWithoutDuplicatingIdentity()throws Exception{
        var moved=service.record(form(member,ResidenceEventType.CHUYEN_HO,"2026-12-02","HK-0101",null)).data().orElseThrow();long count=scalar("SELECT COUNT(*) FROM residents");
        var corrected=new ResidenceCorrectionForm(moved.id(),ResidenceEventType.CHUYEN_HO,"2026-12-02","HK-1002","HK-0508","correct target",null);
        var preview=service.previewCorrection(corrected).data().orElseThrow();
        var confirmations=new TreeMap<String,ResidenceHeadConfirmation>();
        for(var h:preview.households())confirmations.put(h.household(),new ResidenceHeadConfirmation(h.beforeMembers(),h.retainedHead(),true));
        corrected=new ResidenceCorrectionForm(corrected.correctsEventId(),corrected.correctedEventType(),corrected.effectiveDate(),corrected.sourceHousehold(),corrected.targetHousehold(),corrected.reason(),null,confirmations);
        assertTrue(service.correct(corrected).isSuccess());assertEquals(count,scalar("SELECT COUNT(*) FROM residents"));
        assertEquals("HK-0508",new ResidentUpdateDAO(db,new SessionAuditTrail()).findById(member).orElseThrow().resident().maHo());
        try(var c=db.getConnection()){var counts=ResidenceDAO.countsAt(c,YearMonth.of(2027,1));assertEquals(2,counts.get("HK-0508"));assertEquals(1,counts.get("HK-0101"));}
    }
}
