package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.Test;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Disposable MySQL evidence only; never real BQT acceptance. */
class ResidenceCandidatesMySqlIT extends ResidenceHeadReconciliationMySqlIT {
    List<Long> candidates(String day) {
        var result=service.headCandidates(head,ResidenceEventType.CHUYEN_DI,day);
        assertTrue(result.isSuccess(),result.message());return result.data().orElseThrow();
    }
    ResidenceChangeForm pinned(long id,ResidenceEventType type,Long replacement,Map<Long,Long> versions) {
        return new ResidenceChangeForm(id,type,"2026-12-04",null,null,replacement,null,"SYNTHETIC_TEST_ONLY",versions);
    }
    @Test void candidatesAreReadOnlySortedSameHouseholdAndAllowVerifiedTemporaryRegistration()throws Exception {
        long temporary=service.register(newPerson(UUID.randomUUID().toString(),ResidenceEventType.TAM_TRU)).data().orElseThrow().maNhanKhau();
        var before=database();var ids=candidates("2026-12-04");assertEquals(before,database());
        assertTrue(ids.contains(member));assertTrue(ids.contains(temporary));assertFalse(ids.contains(head));
        assertFalse(ids.contains(headOf("HK-0101")));assertEquals(ids.stream().sorted().toList(),ids);
        assertFalse(candidates("2026-12-01").contains(temporary));
    }
    @Test void candidatesExcludeAbsentAtEffectiveTimeAndTerminalAtFinalReplay()throws Exception {
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-01",null,null)).isSuccess());
        assertFalse(candidates("2026-12-02").contains(member));
        assertTrue(service.record(form(member,ResidenceEventType.TRO_LAI,"2026-12-03",null,null)).isSuccess());
        assertFalse(candidates("2026-12-02").contains(member));assertTrue(candidates("2026-12-04").contains(member));
        assertTrue(service.record(form(member,ResidenceEventType.MAT,"2026-12-05",null,null)).isSuccess());
        assertFalse(candidates("2026-12-04").contains(member));
    }
    @Test void candidatesExcludeUnverifiedWithoutRepairingHistory()throws Exception {
        sql("DROP TABLE residence_baseline_evidence");script("database/migrations/us004_completion.sql");
        // Restore only the leaving resident proof; the other household members remain unverified.
        sql("INSERT INTO residence_baseline_evidence(event_id,evidence_reference,evidence_sha256,verified_by,evidence_kind) SELECT id,'SYNTHETIC_TEST_ONLY/fixture','"+PROOF+"','SYNTHETIC_TEST_ONLY','SYNTHETIC_TEST_ONLY' FROM residence_changes WHERE ma_nhan_khau="+head);
        var before=database();assertTrue(candidates("2026-12-04").isEmpty());assertEquals(before,database());
    }
    @Test void staleCandidateListCannotAuthorizeNowAbsentReplacement()throws Exception {
        assertTrue(candidates("2026-12-04").contains(member));
        assertTrue(service.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-03",null,null)).isSuccess());
        var before=database();var result=service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-04",null,member));
        assertEquals(ResidenceErrors.INELIGIBLE,result.fieldErrors().get("eligibility"));assertEquals(before,database());
    }
    @Test void staleCallerVersionsRejectPersonalEditsWithoutAnyWrite()throws Exception {
        long version=updates().findById(member).orElseThrow().version();
        sql("UPDATE residents SET ho_ten=ho_ten WHERE ma_nhan_khau="+member);var before=database();
        var result=service.record(pinned(head,ResidenceEventType.CHUYEN_DI,member,Map.of(member,version)));
        assertEquals(ResidenceErrors.STALE,result.fieldErrors().get("version"));assertEquals(before,database());
    }
    @Test void concurrentDepartureAndAbsenceUsingSameVersionHaveExactlyOneWinner()throws Exception {
        long version=updates().findById(member).orElseThrow().version();var start=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var departure=pool.submit(()->{start.await();return service.record(pinned(head,ResidenceEventType.CHUYEN_DI,member,Map.of(member,version)));});
            var absence=pool.submit(()->{start.await();return service.record(pinned(member,ResidenceEventType.TAM_VANG,null,Map.of(member,version)));});
            start.countDown();var results=List.of(departure.get(20,TimeUnit.SECONDS),absence.get(20,TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter(ResidentResult::isSuccess).count());
            var loser=results.stream().filter(r->!r.isSuccess()).findFirst().orElseThrow();
            assertEquals(ResidentResult.Status.VALIDATION_ERROR,loser.status());assertTrue(loser.fieldErrors().containsKey("version"));
            assertEquals(1,scalar("SELECT COUNT(*) FROM residence_changes WHERE loai_su_kien<>'BASELINE'"));
            assertEquals(departure.get().isSuccess()?member:head,headOf("HK-1002"));
        } finally {pool.shutdownNow();}
    }
    @Test void localizedReconciliationAndSqlErrorsKeepKeysAndRollback()throws Exception {
        var moved=moveAndPromoteHead();var before=database();
        var rejected=service.correct(corrected(moved,Map.of()));
        assertEquals("Vui lòng xác nhận trước và sau cho tất cả hộ bị ảnh hưởng.",rejected.fieldErrors().get("reconciliation"));assertEquals(before,database());
        var faulty=service(NOW,(c,a,id,b,f)->{throw new SQLException("SELECT secret FROM internal_table");});
        var result=faulty.record(form(member,ResidenceEventType.TAM_VANG,"2026-12-04",null,null));
        assertEquals(ResidentResult.Status.SYSTEM_ERROR,result.status());assertFalse(result.message().contains("SELECT"));assertTrue(result.fieldErrors().isEmpty());assertEquals(before,database());
    }
    @Test void candidateValidationAndRbac()throws Exception {
        var before=database();assertFalse(service.headCandidates(head,ResidenceEventType.BASELINE,"2026-12-04").isSuccess());
        var missingReplacement=service.record(form(head,ResidenceEventType.CHUYEN_DI,"2026-12-04",null,Long.MAX_VALUE));
        assertEquals(ResidentResult.Status.VALIDATION_ERROR,missingReplacement.status());
        assertEquals(ResidenceErrors.INELIGIBLE,missingReplacement.fieldErrors().get("eligibility"));
        assertFalse(service.headCandidates(head,ResidenceEventType.MAT,"bad").isSuccess());
        assertFalse(service.headCandidates(head,ResidenceEventType.MAT,"2026-12-09").isSuccess());
        assertFalse(service.headCandidates(member,ResidenceEventType.MAT,"2026-12-04").isSuccess());
        for(var role:Arrays.asList(Role.ACCOUNTANT,Role.RESIDENT,null)) {
            FeeCategorySessionFixture.use(role);assertThrows(AccessDeniedException.class,()->service.headCandidates(head,ResidenceEventType.MAT,"2026-12-04"));
        }assertEquals(before,database());
    }
}
