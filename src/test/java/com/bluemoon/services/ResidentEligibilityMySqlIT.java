package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static com.bluemoon.services.ResidentResult.Status.*;

/** AC07: real verified-history policy and transactions. Every proof is SYNTHETIC_TEST_ONLY. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST", matches="1")
class ResidentEligibilityMySqlIT {
    private final ResidentUpdateIntegratedMySqlIT fixture=new ResidentUpdateIntegratedMySqlIT();
    private ResidentUpdateService updates;
    private ResidentUpdateDAO dao;
    private ResidenceService residence;
    private long head;
    @BeforeEach void prepare() throws Exception {
        fixture.connectAndPrepare();
        updates=fixture.serviceWithAudit(new SessionAuditTrail());
        dao=new ResidentUpdateDAO(fixture.connections,new SessionAuditTrail());
        residence=new ResidenceServiceImpl(new ResidenceDAO(fixture.connections,new SessionAuditTrail()),
                new RoleBasedAuthorizationService(null),fixture.clock);
        head=new ResidentDAO(fixture.connections).findHead("HK-1002").orElseThrow().maNhanKhau();
    }
    @AfterEach void cleanup() throws Exception {fixture.cleanup();}
    private long candidate(String household) {
        var result=updates.createForHousehold(new ResidentForm(household,"Nguyễn Ứng Viên","1990-01-01",
                Gender.NAM,"099990000091",RelationToHead.KHAC,"2024-01-01"),null);
        assertTrue(result.isSuccess(),result.message());return result.data().orElseThrow().maNhanKhau();
    }
    private ResidentEditForm transfer(long candidate) {
        var old=updates.get(head).data().orElseThrow();var target=updates.get(candidate).data().orElseThrow();var r=old.resident();
        return new ResidentEditForm(head,old.version(),"Nguyễn Minh Bình",r.ngaySinh().toString(),r.gioiTinh(),
                r.soCccd(),candidate,target.version(),true);
    }
    private List<String> rows(String table) throws SQLException {
        var rows=new ArrayList<String>();
        try(var c=fixture.connections.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT * FROM "+table)) {
            while(r.next()){var row=new ArrayList<String>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)row.add(r.getString(i));rows.add(row.toString());}
        }
        Collections.sort(rows);return rows;
    }
    private Map<String,List<String>> state() throws SQLException {
        var result=new TreeMap<String,List<String>>();
        for(var t:List.of("residents","households","apartments","residence_changes","residence_baseline_evidence",
                "residence_registration_requests","audit_logs","invoices","invoice_lines"))result.put(t,rows(t));
        return result;
    }
    private void refusedWithoutMutation(long candidate) throws Exception {
        var form=transfer(candidate);var before=state();
        assertEquals(ResidentUpdateRepository.HeadEligibility.INELIGIBLE,dao.headEligibility(dao.findById(candidate).orElseThrow()));
        var result=updates.update(form);assertEquals(VALIDATION_ERROR,result.status());
        assertTrue(result.fieldErrors().containsKey("eligibility"));assertEquals(before,state());
    }
    @ParameterizedTest @EnumSource(value=ResidenceStatus.class,names={"THUONG_TRU","TAM_TRU"})
    void verifiedPresentCandidateIsEligibleWithoutChangingHistory(ResidenceStatus status) throws Exception {
        long id=candidate("HK-1002");fixture.confirmSyntheticBaseline(id,status,status);
        assertEquals(ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY,residence.verification(id).data().orElseThrow().status());
        var before=state();assertTrue(updates.update(transfer(id)).isSuccess());
        assertEquals(id,new ResidentDAO(fixture.connections).findHead("HK-1002").orElseThrow().maNhanKhau());
        for(var table:List.of("residence_changes","residence_baseline_evidence","residence_registration_requests","invoices","invoice_lines"))
            assertEquals(before.get(table),rows(table),table);
    }
    @ParameterizedTest @EnumSource(value=ResidenceStatus.class,names={"TAM_VANG","DA_CHUYEN_DI","DA_MAT"})
    void absentOrEndedCandidateIsRefusedWithoutMutation(ResidenceStatus status) throws Exception {
        long id=candidate("HK-1002");fixture.confirmSyntheticBaseline(id,status,status==ResidenceStatus.TAM_VANG?ResidenceStatus.THUONG_TRU:null);
        refusedWithoutMutation(id);
    }
    @Test void missingHistoryIsNotInferredFromResidentRow() throws Exception {
        long id=candidate("HK-1002");assertEquals(ResidenceVerificationStatus.UNVERIFIED,residence.verification(id).data().orElseThrow().status());
        refusedWithoutMutation(id);
    }
    @Test void legacyBaselineWithoutEvidenceIsNotPromotedToVerified() throws Exception {
        long id=candidate("HK-1002");
        fixture.sql("INSERT INTO residence_changes(ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,recorded_at,recorded_by) VALUES("+
                id+",'BASELINE','2026-11-15','2026-11-15','THUONG_TRU','THUONG_TRU','HK-1002','HK-1002','2026-11-15','SYNTHETIC_TEST_ONLY')");
        refusedWithoutMutation(id);
    }
    @Test void verifiedForeignHouseholdStillCannotReplaceHead() throws Exception {
        long id=candidate("HK-0101");fixture.confirmSyntheticBaseline(id,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU);
        var before=state();assertEquals(VALIDATION_ERROR,updates.update(transfer(id)).status());assertEquals(before,state());
    }
    @ParameterizedTest @EnumSource(value=ResidenceEventType.class,names={"CHUYEN_DEN","TAM_TRU"})
    void validRegistrationNeedsNoInventedBaseline(ResidenceEventType event) throws Exception {
        var result=residence.register(new ResidenceNewResidentForm(UUID.randomUUID().toString(),new ResidentForm(
                "HK-1002","Nguyễn Đăng Ký","1990-01-01",Gender.NAM,"099990000092",RelationToHead.KHAC,"2026-12-01"),
                event,"2026-12-01","SYNTHETIC_TEST_ONLY"));
        assertTrue(result.isSuccess(),result.message());long id=result.data().orElseThrow().maNhanKhau();
        assertEquals(ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT,residence.verification(id).data().orElseThrow().status());
        var before=state();assertTrue(updates.update(transfer(id)).isSuccess());
        assertEquals(before.get("residence_baseline_evidence"),rows("residence_baseline_evidence"));
    }
    @Test void candidateHasNoExtraAgeOrCccdRule() throws Exception {
        var result=residence.register(new ResidenceNewResidentForm(UUID.randomUUID().toString(),new ResidentForm(
                "HK-1002","Nguyễn Trẻ Em","2026-12-01",Gender.NAM,"",RelationToHead.KHAC,"2026-12-01"),
                ResidenceEventType.SINH,"2026-12-01","SYNTHETIC_TEST_ONLY"));
        assertTrue(result.isSuccess(),result.message());assertTrue(updates.update(transfer(result.data().orElseThrow().maNhanKhau())).isSuccess());
    }
    @FunctionalInterface private interface Change {void run() throws Exception;}
    private ResidentUpdateService afterPreflight(Change change) {
        var repository=new ResidentUpdateRepository() {
            public Optional<ResidentSnapshot> findById(long id)throws SQLException{return dao.findById(id);}
            public HeadEligibility headEligibility(ResidentSnapshot expected)throws SQLException {
                var result=dao.headEligibility(expected);assertEquals(HeadEligibility.ELIGIBLE,result);
                try{change.run();}catch(SQLException failure){throw failure;}catch(Exception failure){throw new SQLException(failure);}
                return result;
            }
            public UpdateOutcome apply(UpdateRequest request)throws SQLException,ResidentDuplicateException{return dao.apply(request);}
        };
        return new ResidentUpdateServiceImpl(updates,repository,new RoleBasedAuthorizationService(null),fixture.clock);
    }
    @Test void stateChangeAfterPreflightIsRejectedByWriteTransaction() throws Exception {
        long id=candidate("HK-1002");fixture.confirmSyntheticBaseline(id,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU);
        var form=transfer(id);var committed=new AtomicReference<Map<String,List<String>>>();
        var raced=afterPreflight(() -> {
            assertTrue(residence.record(new ResidenceChangeForm(id,ResidenceEventType.TAM_VANG,"2026-12-01",null,null,null,null,"SYNTHETIC_TEST_ONLY")).isSuccess());
            committed.set(state());
        });
        assertEquals(CONFLICT,raced.update(form).status());assertNotNull(committed.get());assertEquals(committed.get(),state());
    }
    @Test void personalVersionChangeAfterPreflightIsNotOverwritten() throws Exception {
        long id=candidate("HK-1002");fixture.confirmSyntheticBaseline(id,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU);
        var form=transfer(id);var committed=new AtomicReference<Map<String,List<String>>>();
        var raced=afterPreflight(() -> {
            var s=updates.get(id).data().orElseThrow();var r=s.resident();
            assertTrue(updates.update(new ResidentEditForm(id,s.version(),"Nguyễn Đã Sửa",r.ngaySinh().toString(),r.gioiTinh(),r.soCccd(),null,null,false)).isSuccess());
            committed.set(state());
        });
        assertEquals(CONFLICT,raced.update(form).status());assertEquals(committed.get(),state());
    }
    @Test void callerBypassingPreflightCannotTransferToAbsentCandidate() throws Exception {
        long id=candidate("HK-1002");fixture.confirmSyntheticBaseline(id,ResidenceStatus.TAM_VANG,ResidenceStatus.THUONG_TRU);
        var old=dao.findById(head).orElseThrow();var next=dao.findById(id).orElseThrow();var before=state();
        var result=dao.apply(new ResidentUpdateRepository.UpdateRequest(old,old.resident(),next));
        assertTrue(((ResidentUpdateRepository.Rejected)result).fieldErrors().containsKey("eligibility"));assertEquals(before,state());
    }
    @Test void preflightDetectsChangedExpectedSnapshot() throws Exception {
        long id=candidate("HK-1002");var expected=dao.findById(id).orElseThrow();
        fixture.sql("UPDATE residents SET ho_ten='Nguyễn Đã Sửa' WHERE ma_nhan_khau="+id);
        assertEquals(ResidentUpdateRepository.HeadEligibility.STALE,dao.headEligibility(expected));
    }
    @Test void missingResidenceSchemaFailsClosedWithoutBusinessWrites() throws Exception {
        long id=candidate("HK-1002");var form=transfer(id);
        fixture.sql("DROP TABLE residence_baseline_evidence");fixture.sql("DROP TABLE residence_registration_requests");fixture.sql("DROP TABLE residence_changes");
        var before=rows("residents");var audit=rows("audit_logs");
        var result=updates.update(form);assertEquals(VALIDATION_ERROR,result.status());assertTrue(result.fieldErrors().containsKey("eligibility"));
        assertEquals(before,rows("residents"));assertEquals(audit,rows("audit_logs"));
    }
}
