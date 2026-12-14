package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.bluemoon.services.ResidentResult.Status.*;

class ResidentUpdateServiceTest {
    private final Clock clock=Clock.fixed(Instant.parse("2026-12-08T05:00:00Z"),ZoneId.of("Asia/Bangkok"));
    private Memory repository;
    private ResidentUpdateService service;
    private Resident old;
    @BeforeEach void setup() {
        FeeCategorySessionFixture.use(Role.ADMIN); repository=new Memory();
        old=new Resident(1,"HK-1002","Nguyễn Văn An",LocalDate.of(1990,1,1),Gender.NAM,"028001000001",RelationToHead.CHU_HO,LocalDate.of(2024,1,1));
        repository.rows.put(1L,new ResidentSnapshot(old,3));
        var households=new InMemoryHouseholdRepository();
        var existing=new ResidentServiceImpl(new InMemoryResidentRepository(households),households,new RoleBasedAuthorizationService(null),clock);
        service=new ResidentUpdateServiceImpl(existing,repository,new RoleBasedAuthorizationService(null),clock);
    }
    @AfterEach void cleanup() { FeeCategorySessionFixture.use(null); }
    private ResidentEditForm valid() { return new ResidentEditForm(1,3,"  Nguyễn   Văn Bình  ","1990-01-01",Gender.NAM,"028001000009",null,null,false); }
    @Test void validUpdateNormalizesAndPreservesImmutableFieldsAndSession() {
        var result=service.update(valid()); assertTrue(result.isSuccess()); var saved=result.data().orElseThrow().resident();
        assertEquals("Nguyễn Văn Bình",saved.hoTen()); assertEquals(old.maHo(),saved.maHo()); assertEquals(old.maNhanKhau(),saved.maNhanKhau());
        assertEquals(old.ngayChuyenDen(),saved.ngayChuyenDen()); assertEquals(old.quanHeChuHo(),saved.quanHeChuHo());
        assertEquals(71,repository.actorAtWrite); assertEquals(4,result.data().orElseThrow().version());
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"A","Tên 1","<script>","A-B"})
    void invalidNamesNeverReachRepository(String name) {
        var f=valid(); var result=service.update(new ResidentEditForm(1,3,name,f.ngaySinh(),f.gioiTinh(),f.soCccd(),null,null,false));
        assertEquals(VALIDATION_ERROR,result.status()); assertTrue(result.fieldErrors().containsKey("ho_ten"));assertEquals(0,repository.reads);assertEquals(0,repository.writes);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"1990-02-30","2026-12-08","2027-01-01","bad"})
    void invalidBirthNeverWrites(String birth) { assertEquals(VALIDATION_ERROR,service.update(new ResidentEditForm(1,3,"Nguyễn An",birth,Gender.NAM,"028001000001",null,null,false)).status());assertEquals(0,repository.writes); }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"123","123456789x","1234567890123","１２３４５６７８９"})
    void invalidOrMissingAdultCccdNeverWrites(String cccd) { assertTrue(service.update(new ResidentEditForm(1,3,"Nguyễn An","1990-01-01",Gender.NAM,cccd,null,null,false)).fieldErrors().containsKey("so_cccd"));assertEquals(0,repository.writes); }
    @Test void birthdayBoundaryAndLegacyCccd() {
        assertTrue(service.update(new ResidentEditForm(1,3,"Nguyễn An","2012-12-08",Gender.NAM,"",null,null,false)).fieldErrors().containsKey("so_cccd"));
        assertTrue(service.update(new ResidentEditForm(1,3,"Nguyễn An","2012-12-09",Gender.NAM,"",null,null,false)).isSuccess());
    }
    @Test void nineDigitCccdAccepted() {assertTrue(service.update(new ResidentEditForm(1,3,"Nguyễn An","1990-01-01",Gender.NAM,"123456789",null,null,false)).isSuccess());}
    @Test void nullGenderAndNullPayloadAreValidationErrors() {assertEquals(VALIDATION_ERROR,service.update(null).status());assertTrue(service.update(new ResidentEditForm(1,3,"Nguyễn An","1990-01-01",null,"123456789",null,null,false)).fieldErrors().containsKey("gioi_tinh"));assertEquals(0,repository.writes);}
    @ParameterizedTest @EnumSource(value=Role.class,names={"ACCOUNTANT","RESIDENT"})
    void deniedBeforeAnyReadOrWrite(Role role) { FeeCategorySessionFixture.use(role);assertThrows(AccessDeniedException.class,() -> service.update(valid()));assertEquals(0,repository.reads);assertEquals(0,repository.writes); }
    @Test void noSessionDeniedBeforeReads() {FeeCategorySessionFixture.use(null);assertThrows(AccessDeniedException.class,() -> service.update(null));assertThrows(AccessDeniedException.class,() -> service.get(1));assertEquals(0,repository.reads);}
    @Test void accountantCanReadButResidentCannot() {FeeCategorySessionFixture.use(Role.ACCOUNTANT);assertTrue(service.get(1).isSuccess());FeeCategorySessionFixture.use(Role.RESIDENT);assertThrows(AccessDeniedException.class,() -> service.get(1));}
    @Test void missingAndInvalidIdHaveDistinctResults() {assertEquals(NOT_FOUND,service.get(99).status());assertEquals(VALIDATION_ERROR,service.get(0).status());repository.rows.clear();assertEquals(NOT_FOUND,service.update(valid()).status());assertEquals(0,repository.writes);}
    @Test void staleReadAndAtomicConflictNeverOverwrite() {
        repository.rows.put(1L,new ResidentSnapshot(old,4));assertEquals(CONFLICT,service.update(valid()).status());assertEquals(0,repository.writes);
        repository.rows.put(1L,new ResidentSnapshot(old,3));repository.outcome=new ResidentUpdateRepository.Stale();assertEquals(CONFLICT,service.update(valid()).status());assertEquals(old,repository.rows.get(1L).resident());
    }
    @Test void duplicateAndAuditFailureAreSanitizedAndPreserveState() {
        repository.duplicate=true;assertEquals(DUPLICATE,service.update(valid()).status());assertEquals(old,repository.rows.get(1L).resident());
        repository.duplicate=false;repository.fail=true;var result=service.update(valid());assertEquals(SYSTEM_ERROR,result.status());assertFalse(result.message().contains("secret"));assertEquals(old,repository.rows.get(1L).resident());
    }
    @Test void replacementNeedsConfirmationAndSameHousehold() {
        assertEquals(VALIDATION_ERROR,service.update(headForm(2,0,false)).status());assertEquals(0,repository.writes);
        repository.rows.put(2L,new ResidentSnapshot(new Resident(2,"HK-OTHER","Trần Bình",LocalDate.of(1991,1,1),Gender.NAM,"123456789",RelationToHead.CON,LocalDate.of(2024,1,1)),0));
        assertEquals(VALIDATION_ERROR,service.update(headForm(2,0,true)).status());assertEquals(0,repository.writes);
    }
    private ResidentEditForm headForm(long id,long version,boolean confirmed) {var f=valid();return new ResidentEditForm(1,3,f.hoTen(),f.ngaySinh(),f.gioiTinh(),f.soCccd(),id,version,confirmed);}
    private void candidate() {repository.rows.put(2L,new ResidentSnapshot(new Resident(2,old.maHo(),"Trần Bình",LocalDate.of(1991,1,1),Gender.NAM,"123456789",RelationToHead.CON,old.ngayChuyenDen()),2));}
    @Test void confirmedReplacementPassesBothVersionsToSingleAtomicWrite() {candidate();assertTrue(service.update(headForm(2,2,true)).isSuccess());assertEquals(1,repository.writes);assertEquals(3,repository.request.expected().version());assertEquals(2,repository.request.replacementHead().version());}
    @Test void ineligibleReplacementStopsBeforeApply() {
        candidate();repository.eligibility=ResidentUpdateRepository.HeadEligibility.INELIGIBLE;
        var result=service.update(headForm(2,2,true));
        assertEquals(VALIDATION_ERROR,result.status());assertTrue(result.fieldErrors().containsKey("eligibility"));
        assertEquals(1,repository.eligibilityReads);assertEquals(0,repository.writes);
    }
    @Test void replacementChangedDuringEligibilityReadIsConflict() {
        candidate();repository.eligibility=ResidentUpdateRepository.HeadEligibility.STALE;
        assertEquals(CONFLICT,service.update(headForm(2,2,true)).status());assertEquals(0,repository.writes);
    }
    @Test void personalUpdateDoesNotRequireReplacementHistory() {
        repository.eligibility=ResidentUpdateRepository.HeadEligibility.INELIGIBLE;
        assertTrue(service.update(valid()).isSuccess());assertEquals(0,repository.eligibilityReads);
    }
    @Test void transactionEligibilityRefusalAfterSuccessfulPreflightIsPropagated() {
        candidate();repository.outcome=new ResidentUpdateRepository.Rejected(Map.of("eligibility","Residence changed"));
        var result=service.update(headForm(2,2,true));assertEquals(VALIDATION_ERROR,result.status());
        assertTrue(result.fieldErrors().containsKey("eligibility"));assertEquals(1,repository.writes);
        assertEquals(old,repository.rows.get(1L).resident());
    }
    @Test void staleReplacementSelfOrNonHeadCannotTransfer() {candidate();assertEquals(CONFLICT,service.update(headForm(2,1,true)).status());assertEquals(VALIDATION_ERROR,service.update(headForm(1,3,true)).status());repository.rows.put(1L,new ResidentSnapshot(new Resident(1,old.maHo(),old.hoTen(),old.ngaySinh(),old.gioiTinh(),old.soCccd(),RelationToHead.CON,old.ngayChuyenDen()),3));assertEquals(VALIDATION_ERROR,service.update(headForm(2,2,true)).status());assertEquals(0,repository.writes);}
    @Test void revokedSessionDuringReadStopsWrite() {repository.revoke=true;assertThrows(AccessDeniedException.class,() -> service.update(valid()));assertEquals(0,repository.writes);}
    @Test void differentAdminSessionDuringReadStopsWrite() {
        repository.switchAdmin=true;
        assertThrows(AccessDeniedException.class,() -> service.update(valid()));
        assertEquals(0,repository.writes);assertEquals(old,repository.rows.get(1L).resident());
    }
    @Test void atomicRuleRefusalAndMissingReturnFailureWithoutMutation() {repository.outcome=new ResidentUpdateRepository.Rejected(Map.of("replacement_head","Chủ hộ đã thay đổi"));assertEquals(VALIDATION_ERROR,service.update(valid()).status());assertEquals(old,repository.rows.get(1L).resident());repository.outcome=new ResidentUpdateRepository.Missing();assertEquals(NOT_FOUND,service.update(valid()).status());}
    @Test void readFailureIsSanitized() {repository.failRead=true;assertEquals(SYSTEM_ERROR,service.get(1).status());assertEquals(SYSTEM_ERROR,service.update(valid()).status());assertEquals(0,repository.writes);}

    /** Scripted transaction boundary; does not claim SQL, audit, or head-transfer implementation. */
    private static final class Memory implements ResidentUpdateRepository {
        final Map<Long,ResidentSnapshot> rows=new HashMap<>(); int reads,writes; long actorAtWrite;
        boolean duplicate,fail,failRead,revoke,switchAdmin;
        HeadEligibility eligibility=HeadEligibility.ELIGIBLE; int eligibilityReads;
        public HeadEligibility headEligibility(ResidentSnapshot expected) {eligibilityReads++;return eligibility;}
        UpdateRequest request; UpdateOutcome outcome;
        public Optional<ResidentSnapshot> findById(long id) throws SQLException {
            reads++;if(revoke) FeeCategorySessionFixture.use(null);
            if(switchAdmin) SessionContext.setCurrentUser(new Account(72,"other-admin","Other admin",Role.ADMIN));
            if(failRead)throw new SQLException("secret");return Optional.ofNullable(rows.get(id));
        }
        public UpdateOutcome apply(UpdateRequest value) throws SQLException,ResidentDuplicateException {
            writes++;request=value;actorAtWrite=SessionContext.getCurrentUser().orElseThrow().userId();
            if(duplicate)throw new ResidentDuplicateException(ResidentDuplicateException.Field.SO_CCCD,null);
            if(fail)throw new SQLException("audit secret");if(outcome!=null)return outcome;
            var saved=new ResidentSnapshot(value.replacement(),value.expected().version()+1);rows.put(value.replacement().maNhanKhau(),saved);return new Updated(saved);
        }
    }
}
