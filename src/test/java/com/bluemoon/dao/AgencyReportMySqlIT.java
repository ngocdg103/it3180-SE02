package com.bluemoon.dao;

import static org.junit.jupiter.api.Assertions.*;
import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import com.bluemoon.services.AgencyReportResult.Status;
import java.lang.reflect.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** Only this exact separately provisioned disposable schema; read account has SELECT only. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_US017_IT_ISOLATED", matches="1")
class AgencyReportMySqlIT {
    static final String CATALOG = "bluemoon_us017_dao_20261221_test";
    static final String REF = "SYNTHETIC_TEST_ONLY:US017_DAO";
    static Properties fixtureConfig;
    static AgencyReportConnections read;
    static String hash;
    @TempDir Path temp;
    Path fixture;
    @BeforeAll static void connect() throws Exception {
        fixtureConfig = new Properties();
        try (var in = Files.newInputStream(Path.of(System.getenv("BLUEMOON_US017_IT_CONFIG")))) { fixtureConfig.load(in); }
        try (var c = writer()) { assertEquals(CATALOG, c.getCatalog()); assertEquals(8, c.getMetaData().getDatabaseMajorVersion()); }
        read = AgencyReportConnections.mysql(DatabaseConfig.load());
    }
    static Connection writer() throws SQLException {
        return DriverManager.getConnection(fixtureConfig.getProperty("db.url"), fixtureConfig.getProperty("db.username"), fixtureConfig.getProperty("db.password"));
    }
    static void sql(String sql) throws SQLException {
        try (var c = writer(); var s = c.createStatement()) {
            assertEquals(CATALOG, c.getCatalog());
            for (String part : sql.split(";")) { if (!part.isBlank()) { s.execute(part); } }
        }
    }
    @BeforeEach void setup() throws Exception {
        sql("DROP TABLE IF EXISTS residence_registration_requests; DROP TABLE IF EXISTS residence_baseline_evidence; DROP TABLE IF EXISTS residence_changes; DROP TABLE IF EXISTS residents; DROP TABLE IF EXISTS households; DROP TABLE IF EXISTS apartments");
        for (String file : List.of("us001_household_apartment.sql", "us002_residents.sql", "us004_residence_history.sql", "us004_completion.sql")) {
            String migration = Files.readString(Path.of("database/migrations", file));
            // Trigger creation with binary logging needs operator setup authority. Runtime DAO remains SELECT-only.
            var process = new ProcessBuilder(System.getenv("BLUEMOON_US017_IT_MYSQL"),
                    "--defaults-extra-file=" + System.getenv("BLUEMOON_US017_IT_OPERATOR_CNF"), CATALOG)
                    .redirectErrorStream(true).start();
            try (var out = process.getOutputStream()) { out.write(migration.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
            byte[] message = process.getInputStream().readAllBytes();
            assertEquals(0, process.waitFor(), "Dedicated TEST migration failed; inspect operator setup privately");
        }
        fixture = temp.resolve("synthetic.sql");
        Files.writeString(fixture, "-- reviewed isolated US017 synthetic identities: H1/H2, 1/2/3\n");
        hash = HexFormat.of().formatHex(AgencyReportSyntheticSource.digest().digest(Files.readAllBytes(fixture)));
        sql("INSERT INTO apartments VALUES('P0102',1,50,'DANG_O'),('P0101',1,50,'DANG_O');"
                + "INSERT INTO households VALUES('H1','P0102','2026-01-01'),('H2','P0101','2026-01-01');"
                + "INSERT INTO residents(ma_nhan_khau,ma_ho,ho_ten,ngay_sinh,gioi_tinh,quan_he_chu_ho,ngay_chuyen_den) VALUES"
                + "(1,'H1','Synthetic <&> One','2000-01-01','NAM','CON','2026-01-01'),"
                + "(2,'H1','Synthetic Two','2000-01-02','NU','CON','2026-01-01'),"
                + "(3,'H2','Synthetic Three','2000-01-03','NAM','CON','2026-01-01')");
        event(1,1,"BASELINE","THUONG_TRU","THUONG_TRU",null,"H1",null);
        event(2,2,"BASELINE","TAM_VANG","THUONG_TRU",null,"H1",null);
        event(3,3,"BASELINE","TAM_TRU","TAM_TRU",null,"H2",null);
    }
    static void event(long event, long resident, String type, String status, String prior, String from, String to, Long corrects) throws Exception {
        try (var c = writer(); var s = c.prepareStatement("INSERT INTO residence_changes(id,ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,corrects_event_id,recorded_at,recorded_by) VALUES(?,?,?,'2026-01-01',?,?,?,?,?,?,'2026-01-01','synthetic-operator')")) {
            s.setLong(1,event); s.setLong(2,resident); s.setString(3,type);
            s.setObject(4, LocalDateTime.of(2026,1,1,0,0).plusSeconds(event));
            s.setString(5,status); s.setString(6,prior); s.setString(7,from); s.setString(8,to); s.setObject(9,corrects); s.executeUpdate();
        }
        if (type.equals("BASELINE")) { sql("INSERT INTO residence_baseline_evidence VALUES("+event+",'"+REF+"','"+hash+"','synthetic-verifier','SYNTHETIC_TEST_ONLY')"); }
    }
    AgencyReportSyntheticSource manifest(Set<Long> ids) throws Exception {
        return AgencyReportSyntheticSource.verify(CATALOG,REF,fixture,hash,ids,Set.of("H1","H2"),true);
    }
    AgencyReportDAO dao() throws Exception { return new AgencyReportDAO(read, manifest(Set.of(1L,2L,3L))); }
    AgencyReportScope scope(List<ResidenceStatus> statuses) { return new AgencyReportScope(List.of("H1","H2"),statuses); }
    AgencyReportSourceSnapshot success(AgencyReportDAO dao, AgencyReportScope scope) {
        var result = dao.snapshot(scope,new AgencyReportWork()); assertEquals(Status.SUCCESS,result.status()); return result.payload();
    }
    String dump() throws Exception {
        var out = new StringBuilder();
        try (var c = writer(); var s = c.createStatement()) {
            for (String table : List.of("apartments","households","residents","residence_changes","residence_baseline_evidence")) {
                try (var r = s.executeQuery("SELECT * FROM "+table+" ORDER BY 1")) {
                    while (r.next()) { for (int i=1;i<=r.getMetaData().getColumnCount();i++) { out.append(r.getString(i)).append('|'); } }
                }
            }
        }
        return out.toString();
    }
    @Test void exactProjectionOrderingAndSourceUnchanged() throws Exception {
        String before = dump(); var result = success(dao(),scope(List.of(ResidenceStatus.values())));
        assertEquals(List.of(3L,1L,2L),result.rows().stream().map(AgencyReportRow::residentCode).toList());
        assertEquals("Synthetic <&> One",result.rows().get(1).fullName()); assertEquals(3,result.count());
        assertEquals(5,AgencyReportRow.class.getRecordComponents().length); assertEquals(before,dump());
        try (var c=read.open(new AgencyReportWork());var s=c.createStatement()) {
            assertThrows(SQLException.class,()->s.executeUpdate("UPDATE residents SET ho_ten=ho_ten WHERE ma_nhan_khau=1"));
        }
    }
    @Test void explicitFiltersEmptyUnknownAndNoGuessedStatus() throws Exception {
        var only = new AgencyReportScope(List.of("H1"),List.of(ResidenceStatus.THUONG_TRU));
        assertEquals(List.of(1L),success(dao(),only).rows().stream().map(AgencyReportRow::residentCode).toList());
        assertEquals(0,success(dao(),scope(List.of(ResidenceStatus.DA_MAT))).count());
        assertEquals(Status.NOT_FOUND,dao().snapshot(new AgencyReportScope(List.of("UNKNOWN"),List.of(ResidenceStatus.TAM_TRU)),new AgencyReportWork()).status());
    }
    @Test void unverifiedSourceFailsBeforeStatusFilterOrEmpty() throws Exception {
        sql("DROP TRIGGER trg_baseline_evidence_no_update; UPDATE residence_baseline_evidence SET evidence_kind='VERIFIED_BQT' WHERE event_id=1");
        var result = dao().snapshot(scope(List.of(ResidenceStatus.DA_MAT)),new AgencyReportWork());
        assertEquals(Status.INCOMPLETE_DATA,result.status()); assertNull(result.payload());
    }
    @Test void allFiveStatusesReuseReplayAndCorrections() throws Exception {
        event(4,1,"CHUYEN_DI","DA_CHUYEN_DI","THUONG_TRU","H1","H1",null);
        event(5,3,"MAT","DA_MAT","TAM_TRU","H2","H2",null);
        assertEquals(1,success(dao(),scope(List.of(ResidenceStatus.DA_CHUYEN_DI))).count());
        assertEquals(1,success(dao(),scope(List.of(ResidenceStatus.DA_MAT))).count());
        event(6,1,"TAM_VANG","TAM_VANG","THUONG_TRU","H1","H1",4L);
        assertEquals(0,success(dao(),scope(List.of(ResidenceStatus.DA_CHUYEN_DI))).count());
        assertEquals(2,success(dao(),scope(List.of(ResidenceStatus.TAM_VANG))).count());
    }
    @Test void fingerprintStableExceptRelevantSourceAndEvidenceChanges() throws Exception {
        var a=success(dao(),scope(List.of(ResidenceStatus.values()))); var b=success(dao(),scope(List.of(ResidenceStatus.values())));
        assertEquals(a.fingerprint(),b.fingerprint());
        sql("UPDATE residents SET ho_ten='Synthetic Changed' WHERE ma_nhan_khau=1");
        var c=success(dao(),scope(List.of(ResidenceStatus.values())));assertNotEquals(a.fingerprint(),c.fingerprint());
        sql("DROP TRIGGER trg_baseline_evidence_no_update; UPDATE residence_baseline_evidence SET verified_by='synthetic-second-verifier' WHERE event_id=1");
        assertNotEquals(c.fingerprint(),success(dao(),scope(List.of(ResidenceStatus.values()))).fingerprint());
    }
    @Test void manifestRejectsUndeclaredIdentityAndMissingHistory() throws Exception {
        assertEquals(Status.INCOMPLETE_DATA,new AgencyReportDAO(read,manifest(Set.of(1L,2L))).snapshot(scope(List.of(ResidenceStatus.TAM_TRU)),new AgencyReportWork()).status());
        sql("DROP TRIGGER trg_baseline_evidence_no_delete; DROP TRIGGER trg_residence_no_delete; DELETE FROM residence_baseline_evidence WHERE event_id=1; DELETE FROM residence_changes WHERE id=1");
        assertEquals(Status.INCOMPLETE_DATA,dao().snapshot(scope(List.of(ResidenceStatus.DA_MAT)),new AgencyReportWork()).status());
    }
    @Test void schemaDriftRejectedBeforeOversizedTextRetrieval() throws Exception {
        sql("ALTER TABLE residents MODIFY ho_ten TEXT NOT NULL");
        assertEquals(Status.INCOMPLETE_DATA,dao().snapshot(scope(List.of(ResidenceStatus.THUONG_TRU)),new AgencyReportWork()).status());
    }
    @Test void nonTransactionalSourceCannotClaimConsistentSnapshot() throws Exception {
        sql("ALTER TABLE residence_baseline_evidence DROP FOREIGN KEY fk_baseline_evidence_event; ALTER TABLE residence_baseline_evidence ENGINE=MyISAM");
        assertEquals(Status.INCOMPLETE_DATA,dao().snapshot(scope(List.of(ResidenceStatus.THUONG_TRU)),new AgencyReportWork()).status());
    }
    @Test void freshReadOnlySnapshotAndTimeoutCleanup() throws Exception {
        var rollbacks = new AtomicInteger();var closes=new AtomicInteger();var statements=new AtomicInteger();
        AgencyReportConnections observed = work -> {
            Connection actual=read.open(work);
            return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{Connection.class},(p,m,args)->{
                if(m.getName().equals("prepareStatement")) {
                    assertTrue(actual.isReadOnly());assertFalse(actual.getAutoCommit());assertEquals(Connection.TRANSACTION_REPEATABLE_READ,actual.getTransactionIsolation());statements.incrementAndGet();
                    String q=(String)args[0];assertFalse(q.contains("so_cccd"));assertFalse(q.contains("ngay_sinh"));assertFalse(q.contains("gioi_tinh"));assertFalse(q.contains("ghi_chu"));
                }
                if(m.getName().equals("rollback"))rollbacks.incrementAndGet();if(m.getName().equals("close"))closes.incrementAndGet();
                try{return m.invoke(actual,args);}catch(InvocationTargetException x){throw x.getCause();}
            });
        };
        var d=new AgencyReportDAO(observed,manifest(Set.of(1L,2L,3L)));
        success(d,scope(List.of(ResidenceStatus.THUONG_TRU)));success(d,scope(List.of(ResidenceStatus.TAM_TRU)));
        assertEquals(2,rollbacks.get());assertEquals(2,closes.get());assertTrue(statements.get()>0);
    }
    @Test void thousandRowsAcceptedPlusOneRejectedAndLateCorruptionNotHidden() throws Exception {
        var ids=new HashSet<Long>(Set.of(1L,2L,3L));
        try(var c=writer();var residents=c.prepareStatement("INSERT INTO residents(ma_nhan_khau,ma_ho,ho_ten,ngay_sinh,gioi_tinh,quan_he_chu_ho,ngay_chuyen_den) VALUES(?,'H1',?,'2000-01-01','NAM','CON','2026-01-01')");
            var events=c.prepareStatement("INSERT INTO residence_changes(id,ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_sau,previous_present_status,ma_ho_dich,recorded_at,recorded_by) VALUES(?,?,'SINH','2026-01-01','2026-01-01','THUONG_TRU','THUONG_TRU','H1','2026-01-01','synthetic')")) {
            for(long i=4;i<=1001;i++){ids.add(i);residents.setLong(1,i);residents.setString(2,"Synthetic "+i);residents.addBatch();events.setLong(1,i);events.setLong(2,i);events.addBatch();}
            residents.executeBatch();events.executeBatch();
        }
        var d=new AgencyReportDAO(read,manifest(ids));
        // 999 permanent + one temporary status = 1000 matches.
        assertEquals(1000,success(d,scope(List.of(ResidenceStatus.THUONG_TRU,ResidenceStatus.TAM_TRU))).count());
        assertEquals(Status.RESOURCE_LIMIT,d.snapshot(scope(List.of(ResidenceStatus.values())),new AgencyReportWork()).status());
        sql("DROP TRIGGER trg_residence_no_update; UPDATE residence_changes SET loai_su_kien='MAT' WHERE id=1001");
        assertEquals(Status.INCOMPLETE_DATA,d.snapshot(scope(List.of(ResidenceStatus.values())),new AgencyReportWork()).status());
    }

    @Test void concurrentMutationCannotMixSnapshotAndFreshCallDetectsIt() throws Exception {
        var changed=new AtomicBoolean();
        AgencyReportConnections instrumented=work->{
            var actual=read.open(work);
            return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{Connection.class},(p,m,a)->{
                if(m.getName().equals("prepareStatement") && ((String)a[0]).startsWith("SELECT ma_nhan_khau,ho_ten") && changed.compareAndSet(false,true)) {
                    sql("UPDATE residents SET ho_ten='Synthetic Concurrent' WHERE ma_nhan_khau=1");
                }
                try{return m.invoke(actual,a);}catch(InvocationTargetException x){throw x.getCause();}
            });
        };
        var snapshot=success(new AgencyReportDAO(instrumented,manifest(Set.of(1L,2L,3L))),scope(List.of(ResidenceStatus.values())));
        assertEquals("Synthetic <&> One",snapshot.rows().get(1).fullName());
        var fresh=success(dao(),scope(List.of(ResidenceStatus.values())));
        assertEquals("Synthetic Concurrent",fresh.rows().get(1).fullName());assertNotEquals(snapshot.fingerprint(),fresh.fingerprint());
    }

    @Test void oversizedHistoryRefusedBeforeUnboundedReplay() throws Exception {
        try(var c=writer();var q=c.prepareStatement("INSERT INTO residence_changes(id,ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,recorded_at,recorded_by) VALUES(?,1,?,'2026-01-01',?,?,'THUONG_TRU','H1','H1','2026-01-01','synthetic')")) {
            for(int i=4;i<=8200;i++) {
                q.setInt(1,i);q.setString(2,i%2==0?"TAM_VANG":"TRO_LAI");
                q.setObject(3,LocalDateTime.of(2026,1,1,0,0).plusSeconds(i));q.setString(4,i%2==0?"TAM_VANG":"THUONG_TRU");q.addBatch();
                if(i%256==0){q.executeBatch();}
            }
            q.executeBatch();
        }
        var result=dao().snapshot(scope(List.of(ResidenceStatus.values())),new AgencyReportWork());
        assertEquals(Status.RESOURCE_LIMIT,result.status());assertNull(result.payload());
    }

    @Test void cancellationAbortsInFlightJdbcAndClosesOwnedConnection() throws Exception {
        var entered=new CountDownLatch(1);var closed=new AtomicBoolean();
        AgencyReportConnections delayed=work->{
            var actual=read.open(work);
            return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{Connection.class},(p,m,a)->{
                if(m.getName().equals("close"))closed.set(true);
                if(m.getName().equals("prepareStatement") && ((String)a[0]).startsWith("SELECT ma_nhan_khau,ho_ten")) {
                    var slow=actual.prepareStatement("SELECT ma_nhan_khau,ho_ten FROM residents WHERE SLEEP(10)=0 AND (? IS NOT NULL) AND (? IS NOT NULL)");
                    return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{PreparedStatement.class},(sp,sm,sa)->{
                        if(sm.getName().equals("executeQuery"))entered.countDown();
                        try{return sm.invoke(slow,sa);}catch(InvocationTargetException x){throw x.getCause();}
                    });
                }
                try{return m.invoke(actual,a);}catch(InvocationTargetException x){throw x.getCause();}
            });
        };
        var d=new AgencyReportDAO(delayed,manifest(Set.of(1L,2L,3L)));var work=new AgencyReportWork();
        var executor=Executors.newSingleThreadExecutor();
        try {
            var pending=executor.submit(()->d.snapshot(scope(List.of(ResidenceStatus.values())),work));
            assertTrue(entered.await(5,TimeUnit.SECONDS));work.cancel();
            var result=pending.get(6,TimeUnit.SECONDS);assertEquals(Status.TIMEOUT,result.status());assertNull(result.payload());assertTrue(closed.get());
        } finally { work.cancel();executor.shutdownNow();assertTrue(executor.awaitTermination(6,TimeUnit.SECONDS)); }
    }
}
