package com.bluemoon.dao;

import static org.junit.jupiter.api.Assertions.*;
import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.ResidentStatisticsRepository.*;
import com.bluemoon.models.Gender;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Destructive fixtures only in this task's dedicated disposable schema. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_US015_IT_ISOLATED", matches="1")
class ResidentStatisticsMySqlIT {
    static DatabaseConnection connections;
    static final Filter DEFAULT = new Filter(null, null, null, null);
    @BeforeAll static void connect() throws Exception {
        connections = new DatabaseConnection(DatabaseConfig.load());
        try (var c = connections.getConnection()) {
            assertEquals("bluemoon_us015_dao_test", c.getCatalog());
            assertEquals(8, c.getMetaData().getDatabaseMajorVersion());
        }
    }
    @BeforeEach void fixture() throws Exception {
        sql("DROP TABLE IF EXISTS residence_baseline_evidence; DROP TABLE IF EXISTS residence_registration_requests;"
                + "DROP TABLE IF EXISTS residence_changes; DROP TABLE IF EXISTS residents;"
                + "DROP TABLE IF EXISTS households; DROP TABLE IF EXISTS apartments");
        for (var file : new String[]{"us001_household_apartment.sql", "us002_residents.sql",
                "us004_residence_history.sql", "us004_completion.sql"}) {
            sql(Files.readString(Path.of("database/migrations/" + file)).replaceAll("(?m)^\\s*--.*$", ""));
        }
        sql("INSERT INTO apartments VALUES ('P0101',1,50,'DANG_O'),('P3001',30,50,'DANG_O');"
                + "INSERT INTO households VALUES ('HK1','P0101','2024-01-01'),('HK2','P3001','2024-01-01');"
                + "INSERT INTO residents (ma_nhan_khau,ma_ho,ho_ten,ngay_sinh,gioi_tinh,so_cccd,quan_he_chu_ho,ngay_chuyen_den) VALUES "
                + "(1,'HK1','Same Name','2000-01-01','NAM',NULL,'CON','2024-01-01'),"
                + "(2,'HK2','Same Name','2000-01-02','NAM',NULL,'CON','2024-01-01'),"
                + "(3,'HK1','Other Name','2001-01-01','NU',NULL,'CON','2024-01-01')");
    }
    ResidentStatisticsDAO verified() {
        return new ResidentStatisticsDAO(connections, (c, ids) -> {
            assertTrue(c.isReadOnly());
            assertFalse(c.getAutoCommit());
            assertEquals(java.sql.Connection.TRANSACTION_REPEATABLE_READ, c.getTransactionIsolation());
            // Fixture stub only: no claim that real US-004 data has been verified.
            return Map.of(1L,Status.THUONG_TRU,2L,Status.TAM_TRU,3L,Status.TAM_VANG);
        });
    }
    @Test void totalsFiltersNullCccdAndNoSourceMutation() throws Exception {
        var before = dump();
        var dao = verified();
        assertEquals(2, dao.summarize(DEFAULT).count());
        assertEquals(1, dao.summarize(new Filter("HK1",1,null,Gender.NAM)).count());
        assertEquals(1, dao.summarize(new Filter("HK2",30,null,Gender.NAM)).count());
        assertEquals(1, dao.summarize(new Filter(null,null,Status.TAM_VANG,null)).count());
        var empty = dao.summarize(new Filter("HK2",1,null,null));
        assertEquals(0, empty.count());
        assertTrue(empty.residents().isEmpty());
        assertEquals(before,dump());
    }
    @Test void missingVerifiedHistoryCannotReturnFalseZero() throws Exception {
        var dao = new ResidentStatisticsDAO(connections);
        assertThrows(IncompleteResidenceDataException.class, () -> dao.summarize(DEFAULT));
        assertThrows(IncompleteResidenceDataException.class,
                () -> dao.summarize(new Filter("HK2",1,null,null)));
        sql("DELETE FROM residents");
        assertEquals(0,dao.summarize(DEFAULT).count());
    }
    void event(long id, String type, String after, String prior, String source, String target, Long corrects)
            throws java.sql.SQLException {
        try(var c=connections.getConnection();var q=c.prepareStatement(
                "INSERT INTO residence_changes(ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,"
                + "trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,corrects_event_id,recorded_at,recorded_by) "
                + "VALUES (?,?,'2026-01-01','2026-01-01',?,?,?,?,?,'2026-01-01','fixture')")) {
            q.setLong(1,id);q.setString(2,type);q.setString(3,after);q.setString(4,prior);
            q.setString(5,source);q.setString(6,target);q.setObject(7,corrects);q.executeUpdate();
        }
    }
    void registered() throws Exception {
        event(1,"SINH","THUONG_TRU","THUONG_TRU",null,"HK1",null);
        event(2,"TAM_TRU","TAM_TRU","TAM_TRU",null,"HK2",null);
        event(3,"CHUYEN_DEN","THUONG_TRU","THUONG_TRU",null,"HK1",null);
    }
    @Test void productionAdapterUsesRegistrationProjectionAndAllAllowedStatuses() throws Exception {
        registered();
        var dao=new ResidentStatisticsDAO(connections);
        assertEquals(3,dao.summarize(DEFAULT).count());
        event(3,"TAM_VANG","TAM_VANG","THUONG_TRU","HK1","HK1",null);
        assertEquals(2,dao.summarize(DEFAULT).count());
        for(var status:new Status[]{Status.THUONG_TRU,Status.TAM_TRU,Status.TAM_VANG}) {
            var result=dao.summarize(new Filter(null,null,status,null));
            assertEquals(1,result.count());assertEquals(result.residents().size(),result.count());
        }
        event(1,"CHUYEN_DI","DA_CHUYEN_DI","THUONG_TRU","HK1","HK1",null);
        event(2,"MAT","DA_MAT","TAM_TRU","HK2","HK2",null);
        assertEquals(0,dao.summarize(DEFAULT).count());
        assertEquals(1,dao.summarize(new Filter(null,null,Status.DA_CHUYEN_DI,null)).count());
        assertEquals(1,dao.summarize(new Filter(null,null,Status.DA_MAT,null)).count());
    }
    @Test void householdMoveAndCorrectionUseOnlyCurrentEffectiveMembership() throws Exception {
        registered();
        event(1,"CHUYEN_HO","THUONG_TRU","THUONG_TRU","HK1","HK2",null);
        var dao=new ResidentStatisticsDAO(connections);
        assertThrows(IncompleteResidenceDataException.class,()->dao.summarize(DEFAULT));
        sql("UPDATE residents SET ma_ho='HK2' WHERE ma_nhan_khau=1");
        assertEquals(2,dao.summarize(new Filter("HK2",30,null,Gender.NAM)).count());
        // Replace event 4 by an absence in the original household; original move remains stored.
        event(1,"TAM_VANG","TAM_VANG","THUONG_TRU","HK1","HK1",4L);
        assertThrows(IncompleteResidenceDataException.class,()->dao.summarize(DEFAULT));
        sql("UPDATE residents SET ma_ho='HK1' WHERE ma_nhan_khau=1");
        var before=dump();
        assertEquals(2,dao.summarize(DEFAULT).count());
        assertEquals(1,dao.summarize(new Filter("HK1",1,Status.TAM_VANG,Gender.NAM)).count());
        assertEquals(before,dump());
    }
    @Test void baselineNeedsCompleteEvidenceAndPriorStatus() throws Exception {
        event(1,"BASELINE","TAM_VANG",null,null,"HK1",null);
        event(2,"TAM_TRU","TAM_TRU","TAM_TRU",null,"HK2",null);
        event(3,"SINH","THUONG_TRU","THUONG_TRU",null,"HK1",null);
        sql("INSERT INTO residence_baseline_evidence VALUES(1,'fixture evidence','"+"a".repeat(64)+"','fixture verifier','VERIFIED_BQT')");
        assertThrows(IncompleteResidenceDataException.class,()->new ResidentStatisticsDAO(connections).summarize(DEFAULT));
    }
    @Test void verifiedBaselineAndMalformedHistoryFailClosed() throws Exception {
        event(1,"BASELINE","THUONG_TRU","THUONG_TRU",null,"HK1",null);
        event(2,"TAM_TRU","TAM_TRU","TAM_TRU",null,"HK2",null);
        event(3,"SINH","THUONG_TRU","THUONG_TRU",null,"HK1",null);
        var dao=new ResidentStatisticsDAO(connections);
        assertThrows(IncompleteResidenceDataException.class,()->dao.summarize(new Filter("HK2",1,null,null)));
        sql("INSERT INTO residence_baseline_evidence VALUES(1,'fixture evidence','"+"a".repeat(64)+"','fixture verifier','VERIFIED_BQT')");
        assertEquals(3,dao.summarize(DEFAULT).count());
        event(3,"UNKNOWN","THUONG_TRU",null,"HK1","HK1",null);
        assertThrows(IncompleteResidenceDataException.class,()->dao.summarize(DEFAULT));
    }
    @Test void realAdapterKeepsHistoryAndMembershipInOneSnapshot() throws Exception {
        registered();
        var dao=new ResidentStatisticsDAO(connections,(c,ids)->{
            event(1,"CHUYEN_HO","THUONG_TRU","THUONG_TRU","HK1","HK2",null);
            sql("UPDATE residents SET ma_ho='HK2' WHERE ma_nhan_khau=1");
            return new CurrentVerifiedResidenceSource().currentStatuses(c,ids);
        });
        assertEquals("HK1",dao.summarize(DEFAULT).residents().get(0).household());
        assertEquals("HK2",new ResidentStatisticsDAO(connections).summarize(DEFAULT).residents().get(0).household());
    }
    @Test void invalidEvidenceAndBrokenTransitionsNeverBecomeFilteredZero() throws Exception {
        event(1,"BASELINE","THUONG_TRU","THUONG_TRU",null,"HK1",null);
        event(2,"TAM_TRU","TAM_TRU","TAM_TRU",null,"HK2",null);
        event(3,"SINH","THUONG_TRU","THUONG_TRU",null,"HK1",null);
        sql("INSERT INTO residence_baseline_evidence VALUES(1,'','bad','','VERIFIED_BQT')");
        var dao=new ResidentStatisticsDAO(connections);
        assertThrows(IncompleteResidenceDataException.class,()->dao.summarize(new Filter("HK2",1,null,null)));
    }
    @Test void invalidReferencesAndInjectionRemainData() throws Exception {
        var before = dump();
        for (var filter : new Filter[]{new Filter("missing",null,null,null),
                new Filter("' OR 1=1 --",null,null,null),new Filter(null,2,null,null)}) {
            assertThrows(IllegalArgumentException.class, () -> verified().summarize(filter));
        }
        assertEquals(before,dump());
    }
    @Test void malformedNullSourceCannotMasqueradeAsEmpty() throws Exception {
        // Deliberately damaged fixture; production migration keeps gender NOT NULL.
        sql("ALTER TABLE residents MODIFY gioi_tinh ENUM('NAM','NU') NULL;"
                + "UPDATE residents SET gioi_tinh = NULL WHERE ma_nhan_khau = 1");
        var before=dump();
        assertThrows(IncompleteResidenceDataException.class,
                () -> verified().summarize(new Filter("HK2",1,null,null)));
        assertEquals(before,dump());
    }
    @Test void missingVerificationAndDuplicateIdentityAreNotEmpty() throws Exception {
        var partial = new ResidentStatisticsDAO(connections, (c, ids) -> Map.of(1L,Status.TAM_TRU));
        assertThrows(IncompleteResidenceDataException.class, () -> partial.summarize(DEFAULT));
        assertThrows(java.sql.SQLException.class, () -> sql("INSERT INTO residents "
                + "(ma_nhan_khau,ma_ho,ho_ten,ngay_sinh,gioi_tinh,quan_he_chu_ho,ngay_chuyen_den) "
                + "VALUES (1,'HK1','Duplicate','2000-01-01','NAM','CON','2024-01-01')"));
    }
    @Test void concurrentUpdateCannotMixIdentityAndVerificationSnapshots() throws Exception {
        var dao = new ResidentStatisticsDAO(connections, (c, ids) -> {
            try (var other = connections.getConnection(); var write = other.prepareStatement(
                    "UPDATE residents SET ho_ten = ? WHERE ma_nhan_khau = ?")) {
                write.setString(1,"Committed Name");
                write.setLong(2,1);
                assertEquals(1,write.executeUpdate());
            }
            try (var query = c.prepareStatement("SELECT ho_ten FROM residents WHERE ma_nhan_khau = ?")) {
                query.setLong(1,1);
                try(var rows=query.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals("Same Name",rows.getString(1));
                }
            }
            return Map.of(1L,Status.THUONG_TRU,2L,Status.TAM_TRU,3L,Status.TAM_VANG);
        });
        var snapshot=dao.summarize(DEFAULT);
        assertEquals(2,snapshot.count());
        assertEquals("Same Name",snapshot.residents().get(0).name());
        assertEquals("Committed Name",verified().summarize(DEFAULT).residents().get(0).name());
    }
    static void sql(String text) throws java.sql.SQLException {
        try (var c=connections.getConnection();var s=c.createStatement()) {
            for (var command:text.split(";")) { if(!command.isBlank()) { s.execute(command); } }
        }
    }
    static String dump() throws Exception {
        var output=new StringBuilder();
        try(var c=connections.getConnection();var s=c.createStatement()) {
            for(var table:new String[]{"residents","households","apartments","residence_changes",
                    "residence_baseline_evidence","residence_registration_requests"}) {
                try(var rows=s.executeQuery("SELECT * FROM " + table + " ORDER BY 1")) {
                    while(rows.next()) {
                        for(int i=1;i<=rows.getMetaData().getColumnCount();i++) { output.append(rows.getString(i)).append('|'); }
                        output.append('\n');
                    }
                }
            }
        }
        return output.toString();
    }
}
