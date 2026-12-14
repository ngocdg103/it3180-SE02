package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.Test;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** AC07/14..18: all evidence is SYNTHETIC_TEST_ONLY, never real BQT acceptance. */
class ResidenceHeadReconciliationMySqlIT extends ResidenceMySqlIT {
    ResidenceNewResidentForm newPerson(String key,ResidenceEventType event){
        return new ResidenceNewResidentForm(key,new ResidentForm("HK-1002","Nguyễn Cư Dân Mới","1990-01-01",Gender.NAM,"071990000098",RelationToHead.KHAC,"2026-12-02"),event,"2026-12-02","Synthetic reason");
    }
    List<String> snapshot(String table)throws Exception{
        var result=new ArrayList<String>();try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT * FROM "+table)){
            while(r.next()){var row=new ArrayList<String>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)row.add(r.getString(i));result.add(row.toString());}
        }Collections.sort(result);return result;
    }
    Map<String,List<String>> database()throws Exception{var result=new TreeMap<String,List<String>>();for(var t:List.of("residents","residence_changes","audit_logs","residence_baseline_evidence","residence_registration_requests","invoices","invoice_lines"))result.put(t,snapshot(t));return result;}
    ResidentUpdateDAO updates(){return new ResidentUpdateDAO(db,new SessionAuditTrail());}
    long headOf(String h)throws Exception{return new ResidentDAO(db).findHead(h).orElseThrow().maNhanKhau();}
    Map<String,ResidenceHeadConfirmation> confirmations(Map<String,Long> chosen)throws Exception {
        var result=new TreeMap<String,ResidenceHeadConfirmation>();
        for(var h:List.of("HK-1002","HK-0101","HK-0508")) {
            var members=new ArrayList<ResidentSnapshot>();
            for(var r:new ResidentDAO(db).findByMaHo(h))members.add(updates().findById(r.maNhanKhau()).orElseThrow());
            result.put(h,new ResidenceHeadConfirmation(members,chosen.get(h),true));
        }return result;
    }
    ResidenceChange moveAndPromoteHead()throws Exception {
        var moved=service.record(form(head,ResidenceEventType.CHUYEN_HO,"2026-12-02","HK-0101",member)).data().orElseThrow();
        long targetHead=headOf("HK-0101");var old=updates().findById(targetHead).orElseThrow();var next=updates().findById(head).orElseThrow();
        assertInstanceOf(ResidentUpdateRepository.Updated.class,updates().apply(new ResidentUpdateRepository.UpdateRequest(old,old.resident(),next)));
        return moved;
    }
    ResidenceCorrectionForm corrected(ResidenceChange moved,Map<String,ResidenceHeadConfirmation> confirmations) {
        return new ResidenceCorrectionForm(moved.id(),ResidenceEventType.CHUYEN_HO,"2026-12-02","HK-1002","HK-0508","SYNTHETIC_TEST_ONLY reconciliation",null,confirmations);
    }
    @Test void ac16ExplicitReconciliationPreservesValidHeadsAndDoesNotRestoreHistoricalHead()throws Exception {
        long oldTarget=headOf("HK-0101"),third=headOf("HK-0508");var moved=moveAndPromoteHead();
        var before=database();assertFalse(service.correct(corrected(moved,Map.of())).isSuccess());assertEquals(before,database());
        var choices=confirmations(Map.of("HK-1002",member,"HK-0101",oldTarget,"HK-0508",third));
        var result=service.correct(corrected(moved,choices));assertTrue(result.isSuccess(),result.message());
        assertEquals(member,headOf("HK-1002"));assertEquals(oldTarget,headOf("HK-0101"));assertEquals(third,headOf("HK-0508"));
        assertFalse(updates().findById(head).orElseThrow().resident().isHead());
        assertEquals("HK-0508",updates().findById(head).orElseThrow().resident().maHo());
        assertTrue(service.history(head).data().orElseThrow().events().contains(moved));
    }
    @Test void ac17StaleMemberInAnyAffectedHouseholdRollsBackEverything()throws Exception {
        long oldTarget=headOf("HK-0101"),third=headOf("HK-0508");var moved=moveAndPromoteHead();
        var choices=confirmations(Map.of("HK-1002",member,"HK-0101",oldTarget,"HK-0508",third));
        sql("UPDATE residents SET ho_ten=ho_ten WHERE ma_nhan_khau="+third);var before=database();
        assertFalse(service.correct(corrected(moved,choices)).isSuccess());assertEquals(before,database());
    }
    @Test void ac17FailureAfterHeadAuditRollsBackEveryHouseholdAndEvent()throws Exception {
        long oldTarget=headOf("HK-0101"),third=headOf("HK-0508");var moved=moveAndPromoteHead();
        var choices=confirmations(Map.of("HK-1002",member,"HK-0101",oldTarget,"HK-0508",third));var before=database();
        var calls=new java.util.concurrent.atomic.AtomicInteger();var real=new SessionAuditTrail();
        var faulty=service(NOW,(c,a,id,b,f)->{assertFalse(c.getAutoCommit());if(calls.incrementAndGet()==2)throw new SQLException("SYNTHETIC_TEST_ONLY audit failure");real.record(c,a,id,b,f);});
        assertEquals(ResidentResult.Status.SYSTEM_ERROR,faulty.correct(corrected(moved,choices)).status());assertEquals(2,calls.get());assertEquals(before,database());
    }
    @Test void ac16MissingOrUnconfirmedHouseholdNeverCommitsPartially()throws Exception {
        long oldTarget=headOf("HK-0101"),third=headOf("HK-0508");var moved=moveAndPromoteHead();
        var choices=confirmations(Map.of("HK-1002",member,"HK-0101",oldTarget,"HK-0508",third));var before=database();
        var incomplete=new TreeMap<>(choices);incomplete.remove("HK-0508");assertFalse(service.correct(corrected(moved,incomplete)).isSuccess());assertEquals(before,database());
        var no=new TreeMap<>(choices);var entry=no.get("HK-0101");no.put("HK-0101",new ResidenceHeadConfirmation(entry.expectedMembers(),oldTarget,false));
        assertFalse(service.correct(corrected(moved,no)).isSuccess());assertEquals(before,database());
    }
    @Test void ac14EligibilityAtEffectiveTimeAndFinalStateBothRequired()throws Exception {
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-11-29",null,null)).isSuccess());
        assertTrue(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-03",null,null)).isSuccess());var before=database();
        assertFalse(service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-02",null,member)).isSuccess());assertEquals(before,database());
    }
    @Test void ac14NewRegistrationIsEligibleWithoutFakeBaseline()throws Exception {
        var registered=service.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.TAM_TRU)).data().orElseThrow();
        assertEquals(ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT,service.verification(registered.maNhanKhau()).data().orElseThrow().status());
        assertTrue(service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-03",null,registered.maNhanKhau())).isSuccess());
        assertEquals(registered.maNhanKhau(),headOf("HK-1002"));
        assertEquals(0,scalar("SELECT COUNT(*) FROM residence_changes WHERE ma_nhan_khau="+registered.maNhanKhau()+" AND loai_su_kien='BASELINE'"));
    }
    @Test void ac16ForeignOrAbsentReplacementAndAutomaticHistoricalRestoreAreRejected()throws Exception {
        long oldTarget=headOf("HK-0101"),third=headOf("HK-0508");var moved=moveAndPromoteHead();
        assertTrue(service.record(form(oldTarget,ResidenceEventType.TAM_VANG,"2026-12-01",null,null)).isSuccess());
        var choices=confirmations(Map.of("HK-1002",member,"HK-0101",oldTarget,"HK-0508",third));var before=database();
        assertFalse(service.correct(corrected(moved,choices)).isSuccess());assertEquals(before,database());
    }

    @Test void ac16TwoHouseholdsNeedIndependentEligibleReplacements()throws Exception {
        long oldTarget=headOf("HK-0101"),third=headOf("HK-0508");var moved=moveAndPromoteHead();
        long sourceCandidate=new ResidentDAO(db).findByMaHo("HK-1002").stream().filter(r->r.maNhanKhau()!=member).findFirst().orElseThrow().maNhanKhau();
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-01",null,null)).isSuccess());
        var choices=confirmations(Map.of("HK-1002",sourceCandidate,"HK-0101",oldTarget,"HK-0508",third));
        var result=service.correct(corrected(moved,choices));assertTrue(result.isSuccess(),result.message());
        assertEquals(sourceCandidate,headOf("HK-1002"));assertEquals(oldTarget,headOf("HK-0101"));assertEquals(third,headOf("HK-0508"));
        assertEquals(3,scalar("SELECT COUNT(*) FROM residents WHERE quan_he_chu_ho='CHU_HO'"));
    }
    @Test void ac07Us003RejectsAbsentTerminalAndUnverifiedWithoutChangingAnyRow()throws Exception {
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-01",null,null)).isSuccess());
        var before=database();var old=updates().findById(head).orElseThrow();var next=updates().findById(member).orElseThrow();
        assertInstanceOf(ResidentUpdateRepository.Rejected.class,updates().apply(new ResidentUpdateRepository.UpdateRequest(old,old.resident(),next)));assertEquals(before,database());
        assertTrue(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-02",null,null)).isSuccess());
        assertTrue(service.record(form(member,ResidenceEventType.CHUYEN_DI,"2026-12-03",null,null)).isSuccess());
        before=database();next=updates().findById(member).orElseThrow();
        assertInstanceOf(ResidentUpdateRepository.Rejected.class,updates().apply(new ResidentUpdateRepository.UpdateRequest(old,old.resident(),next)));assertEquals(before,database());
        sql("DROP TABLE residence_baseline_evidence");script("database/migrations/us004_completion.sql");before=database();
        assertInstanceOf(ResidentUpdateRepository.Rejected.class,updates().apply(new ResidentUpdateRepository.UpdateRequest(old,old.resident(),next)));assertEquals(before,database());
    }

    @Test void previewIsReadOnlyAndReturnsServerComputedBeforeAfterAndEligibleCandidates()throws Exception {
        long oldTarget=headOf("HK-0101");var moved=moveAndPromoteHead();var before=database();
        var result=service.previewCorrection(corrected(moved,Map.of()));assertTrue(result.isSuccess(),result.message());assertEquals(before,database());
        var target=result.data().orElseThrow().households().stream().filter(h->h.household().equals("HK-0101")).findFirst().orElseThrow();
        assertNull(target.retainedHead());assertTrue(target.eligibleReplacementHeads().contains(oldTarget));
        assertFalse(target.afterMembers().stream().anyMatch(m->m.residentId()==head));
        for(var role:Arrays.asList(Role.ACCOUNTANT,Role.RESIDENT,null)) {
            FeeCategorySessionFixture.use(role);assertThrows(AccessDeniedException.class,()->service.previewCorrection(corrected(moved,Map.of())));
        }assertEquals(before,database());
    }

    @Test void ac15SameDayCorrectionRetainsOriginalEventOrder()throws Exception {
        var absent=service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-02",null,null)).data().orElseThrow();
        var returned=service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-02",null,null)).data().orElseThrow();
        var f=new ResidenceCorrectionForm(absent.id(),ResidenceEventType.TAM_VANG,"2026-12-02","HK-1002","HK-1002","same day correction",null);
        assertTrue(service.correct(f).isSuccess());var h=service.history(member).data().orElseThrow();
        assertEquals(ResidenceStatus.THUONG_TRU,h.trangThaiHienTai());assertTrue(h.events().contains(returned));assertTrue(h.events().contains(absent));
    }
    @Test void ac17CorrectionInsertFailureRollsBackEarlierHeadChangesAndAudits()throws Exception {
        long oldTarget=headOf("HK-0101"),third=headOf("HK-0508");var moved=moveAndPromoteHead();
        var choices=confirmations(Map.of("HK-1002",member,"HK-0101",oldTarget,"HK-0508",third));var before=database();
        sql("CREATE TRIGGER us004_test_correction_fail BEFORE INSERT ON residence_changes FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='SYNTHETIC_TEST_ONLY correction failure'");
        try {assertEquals(ResidentResult.Status.SYSTEM_ERROR,service.correct(corrected(moved,choices)).status());assertEquals(before,database());}
        finally {sql("DROP TRIGGER us004_test_correction_fail");}
    }
}
