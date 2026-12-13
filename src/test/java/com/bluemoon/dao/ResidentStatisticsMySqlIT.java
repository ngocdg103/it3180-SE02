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
        sql("DROP TABLE IF EXISTS residents; DROP TABLE IF EXISTS households; DROP TABLE IF EXISTS apartments");
        for (var file : new String[]{"us001_household_apartment.sql", "us002_residents.sql"}) {
            sql(Files.readString(Path.of("database/migrations/" + file)).replaceAll("(?m)^\\s*--.*$", ""));
        }
        sql("INSERT INTO apartments VALUES ('P0101',1,50,'DANG_O'),('P3001',30,50,'DANG_O');"
                + "INSERT INTO households VALUES ('HK1','P0101','2024-01-01'),('HK2','P3001','2024-01-01');"
                + "INSERT INTO residents (ma_nhan_khau,ma_ho,ho_ten,ngay_sinh,gioi_tinh,so_cccd,quan_he_chu_ho,ngay_chuyen_den) VALUES "
                + "(1,'HK1','Same Name','2000-01-01','NAM',NULL,'CON','2024-01-01'),"
                + "(2,'HK2','Same Name','2000-01-01','NAM',NULL,'CON','2024-01-01'),"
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
    @Test void mainWithoutVerifiedSourceCannotReturnFalseZero() throws Exception {
        var dao = new ResidentStatisticsDAO(connections);
        assertThrows(IncompleteResidenceDataException.class, () -> dao.summarize(DEFAULT));
        assertThrows(IncompleteResidenceDataException.class,
                () -> dao.summarize(new Filter("HK2",1,null,null)));
        sql("DELETE FROM residents");
        assertEquals(0,dao.summarize(DEFAULT).count());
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
    static void sql(String text) throws Exception {
        try (var c=connections.getConnection();var s=c.createStatement()) {
            for (var command:text.split(";")) { if(!command.isBlank()) { s.execute(command); } }
        }
    }
    static String dump() throws Exception {
        var output=new StringBuilder();
        try(var c=connections.getConnection();var s=c.createStatement()) {
            for(var table:new String[]{"residents","households","apartments"}) {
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
