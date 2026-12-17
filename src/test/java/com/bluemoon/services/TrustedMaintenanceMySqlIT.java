package com.bluemoon.services;

import com.bluemoon.auth.*;
import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.export.backend.ExportDatabase;
import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Operator-host composition uses separate provisioned identities; direct SQL uses EXACT scoped desktop.
 * No BQT evidence is invented: positives register new residents, legacy baseline always refuses.
 */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
@Timeout(120)
class TrustedMaintenanceMySqlIT {
    static DatabaseConnection setup,desktop,backup,target,residence;
    static TrustedAuthBackendService core;
    static TrustedMaintenanceOperator operator;
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-12-17T05:00:00Z"),ZoneOffset.UTC);
    static final String PASSWORD="MaintenanceTest123";
    static final List<String> tokens=new ArrayList<>();
    static int nextHome=3101;
    @BeforeAll static void schema()throws Exception {
        var config=DatabaseConfig.load();setup=new DatabaseConnection(config);
        assertTrue(config.url().contains("_test?"));
        desktop=new DatabaseConnection(config.withAccount(System.getenv("ME_DESKTOP_USER"),System.getenv("ME_DESKTOP_PASSWORD")));
        backup=connection(config,"ME_OPERATOR_BACKUP");residence=connection(config,"ME_OPERATOR_RESIDENCE");
        target=new DatabaseConnection(config.withAccount(System.getenv("ME_OPERATOR_BACKUP_USER"),System.getenv("ME_OPERATOR_BACKUP_PASSWORD")).withUrl(System.getenv("ME_OPERATOR_TARGET_URL")));
        core=new TrustedAuthBackendService(new MySqlTrustedAuthRepository(ExportDatabase.environment("ME_CORE")::open),ExportScopeBridge.NO_OP,UUID.randomUUID().toString());
        try(var c=setup.getConnection();var q=c.prepareStatement("INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(?,?,?,?,?)")) {
            for(Role role:Role.values()){q.setLong(1,15000+role.ordinal());q.setString(2,"maint"+role.ordinal());q.setString(3,org.mindrot.jbcrypt.BCrypt.hashpw(PASSWORD,org.mindrot.jbcrypt.BCrypt.gensalt(4)));q.setString(4,"Maintenance fixture");q.setString(5,role.name());q.executeUpdate();}
        }
        String sourceDb, targetDb;
        try(var c=backup.getConnection()){sourceDb=c.getCatalog();}try(var c=target.getConnection()){targetDb=c.getCatalog();}
        operator=new TrustedMaintenanceOperator(core,backup,target,residence,new BackupPolicy("TEST",Set.of(sourceDb,targetDb),BackupPolicy.APPROVED_DATASETS),CLOCK);
    }
    static DatabaseConnection connection(DatabaseConfig c,String prefix){return new DatabaseConnection(c.withAccount(System.getenv(prefix+"_USER"),System.getenv(prefix+"_PASSWORD")).withUrl(System.getenv(prefix+"_URL")));}
    static String login(Role role){var r=core.login("maint"+role.ordinal(),PASSWORD);assertTrue(r.authResult().isSuccess());tokens.add(r.bearerToken());return r.bearerToken();}
    @AfterEach void logout(){tokens.forEach(core::logout);tokens.clear();SessionContext.clear();}
    static long scalar(DatabaseConnection db,String sql)throws Exception {try(var c=db.getConnection();var q=c.createStatement();var r=q.executeQuery(sql)){assertTrue(r.next());return r.getLong(1);}}
    static void sql(DatabaseConnection db,String sql)throws Exception {try(var c=db.getConnection();var q=c.createStatement()){q.execute(sql);}}
    static String household()throws Exception {
        String suffix=String.valueOf(nextHome++),home="P"+suffix,hh="MH"+suffix;
        // Only fixture setup; every residence operation below uses the provisioned operator identity.
        sql(setup,"INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('"+home+"',1,80,'DANG_O')");
        sql(setup,"INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('"+hh+"','"+home+"','2026-01-01')");return hh;
    }
    static ResidenceNewResidentForm fresh(String hh,String name){return new ResidenceNewResidentForm(UUID.randomUUID().toString(),new ResidentForm(hh,name,"1990-01-01",Gender.NAM,"00100000"+hh.substring(hh.length()-4),RelationToHead.CHU_HO,"2026-12-01"),ResidenceEventType.CHUYEN_DEN,"2026-12-01",null);}
    static ResidenceChange require(ResidentResult<ResidenceChange> r){assertTrue(r.isSuccess(),r.status()+" "+r.message()+" "+r.fieldErrors());return r.data().orElseThrow();}
    @Test void approvedBackupRestoreAuditsAndDirectDesktopPrivilegeDenials(@TempDir Path temp)throws Exception {
        String token=login(Role.ADMIN);SessionContext.setCurrentUser(new Account(999,"forged","Forged",Role.RESIDENT));
        var directory=temp.resolve("approved");var report=operator.backup(token,directory);assertEquals(3,report.rows().get("users"));
        assertFalse(Files.readString(directory.resolve("users.tsv")).contains("$2"));
        var restored=operator.restore(token,directory);assertEquals(report.rows(),restored.rows());
        for(String table:BackupRestoreService.DATASET_TABLES)try(var a=backup.getConnection();var b=target.getConnection()){assertEquals(BackupRestoreService.checksum(a,table),BackupRestoreService.checksum(b,table),table);}
        assertEquals(3,scalar(target,"SELECT COUNT(*) FROM users WHERE password_hash='!restored-without-credential'"));
        assertEquals(4,scalar(backup,"SELECT COUNT(*) FROM audit_logs WHERE action IN ('DATA_BACKUP','DATA_RESTORE') AND actor_user_id="+(15000+Role.ADMIN.ordinal())));
        assertThrows(BackupRestoreService.Refused.class,()->operator.restore(token,directory));
        Files.writeString(directory.resolve("users.tsv"),"corrupt");long before=scalar(backup,"SELECT COUNT(*) FROM audit_logs");
        assertThrows(BackupRestoreService.Refused.class,()->operator.restore(token,directory));assertEquals(before,scalar(backup,"SELECT COUNT(*) FROM audit_logs"));
        try(var c=desktop.getConnection();var q=c.createStatement()) {
            for(String query:List.of("SELECT * FROM users","CREATE TABLE bypass(id INT)","DROP TABLE residents","SELECT * FROM core_sessions",
                    "INSERT INTO residence_baseline_evidence VALUES(1,'forged',REPEAT('0',64),'forged','VERIFIED_BQT')",
                    "INSERT INTO residence_changes(ma_nhan_khau) VALUES(1)","INSERT INTO residence_registration_requests VALUES(UUID(),REPEAT('0',64),1)",
                    "INSERT INTO audit_logs(occurred_at) VALUES(NOW())"))denied(q,query);
            try(var other=backup.getConnection()){denied(q,"SELECT * FROM "+other.getCatalog()+".users");}
        }
        SessionContext.setCurrentUser(new Account(15000+Role.ADMIN.ordinal(),"maint"+Role.ADMIN.ordinal(),"Admin",Role.ADMIN));
        String desktopDb;try(var c=desktop.getConnection()){desktopDb=c.getCatalog();}
        var direct=new BackupRestoreService(desktop,new RoleBasedAuthorizationService(null),new SessionAuditTrail(),CLOCK,
                new BackupPolicy("TEST",Set.of(desktopDb),BackupPolicy.APPROVED_DATASETS));
        assertThrows(BackupRestoreService.Refused.class,()->direct.backup(temp.resolve("direct-desktop")));
        assertThrows(BackupRestoreService.Refused.class,()->direct.restore(directory,desktop));
        assertFalse(Files.exists(temp.resolve("direct-desktop")));
    }
    @Test void nonAdminRevokedAndForgedDesktopCacheCannotAuthorizeOperator(@TempDir Path temp)throws Exception {
        SessionContext.setCurrentUser(new Account(1,"forged","Forged",Role.ADMIN));
        for(Role role:List.of(Role.ACCOUNTANT,Role.RESIDENT)) {
            String token=login(role);assertThrows(AccessDeniedException.class,()->operator.backup(token,temp.resolve(role.name())));
            assertThrows(AccessDeniedException.class,()->operator.restore(token,temp));
            assertThrows(AccessDeniedException.class,()->operator.residence(token).register(fresh("MISSING","Denied Person")));
        }
        String token=login(Role.ADMIN);var captured=operator.residence(token);core.logout(token);
        assertThrows(AccessDeniedException.class,()->captured.history(1));
        assertThrows(AccessDeniedException.class,()->operator.backup(token,temp.resolve("revoked")));
        assertFalse(Files.exists(temp.resolve("revoked")));
    }
    @Test void newResidentReadWriteCorrectionIdempotencyAndNoInventedBqt()throws Exception {
        String token=login(Role.ADMIN),hh=household();var service=operator.residence(token);
        SessionContext.clear();var form=fresh(hh,"New Maintenance Resident");var initial=require(service.register(form));
        assertEquals(initial.id(),require(service.register(form)).id());long id=initial.maNhanKhau();
        assertEquals(ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT,service.verification(id).data().orElseThrow().status());
        var absence=require(service.record(new ResidenceChangeForm(id,ResidenceEventType.TAM_VANG,"2026-12-05",null,null,null,null,null)));
        var correction=new ResidenceCorrectionForm(absence.id(),ResidenceEventType.TAM_VANG,"2026-12-06",hh,hh,"Correct effective date",null);
        assertFalse(service.correct(correction).isSuccess(),"Absent sole head requires eligible reconciliation, never bypass it");
        require(service.record(new ResidenceChangeForm(id,ResidenceEventType.TRO_LAI,"2026-12-07",null,null,null,null,null)));
        assertTrue(service.previewCorrection(correction).isSuccess());require(service.correct(correction));
        assertFalse(service.correct(correction).isSuccess());
        assertEquals(4,service.history(id).data().orElseThrow().events().size());
        assertTrue(scalar(desktop,"SELECT COUNT(*) FROM audit_logs WHERE action='RESIDENCE_CHANGE' AND actor_user_id="+(15000+Role.ADMIN.ordinal()))>=4);
        // A legacy identity without evidence remains unverified; no fake or synthetic baseline is supplied.
        String legacy=household();sql(setup,"INSERT INTO residents(ma_ho,ho_ten,ngay_sinh,gioi_tinh,quan_he_chu_ho,ngay_chuyen_den) VALUES('"+legacy+"','Unverified Legacy','1990-01-01','NAM','CHU_HO','2020-01-01')");
        long old=scalar(setup,"SELECT ma_nhan_khau FROM residents WHERE ma_ho='"+legacy+"'");
        assertFalse(service.record(new ResidenceChangeForm(old,ResidenceEventType.TAM_VANG,"2026-12-05",null,null,null,null,null)).isSuccess());
        assertEquals(ResidenceVerificationStatus.UNVERIFIED,service.verification(old).data().orElseThrow().status());
        var claimed=new ResidenceBaselineForm(old,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU,"untrusted-claim","0".repeat(64),"untrusted",ResidenceVerificationStatus.VERIFIED_BQT);
        assertFalse(service.confirmBaseline(claimed).isSuccess());assertEquals(0,scalar(desktop,"SELECT COUNT(*) FROM residence_changes WHERE ma_nhan_khau="+old));
        try(var c=residence.getConnection();var q=c.createStatement()){denied(q,"SELECT * FROM users");denied(q,"UPDATE residence_changes SET recorded_by='forged'");denied(q,"INSERT INTO residence_baseline_evidence VALUES(1,'forged',REPEAT('0',64),'forged','VERIFIED_BQT')");}
    }
    @Test void auditFailureRollsBackResidenceAndOperatorRoleRechecks()throws Exception {
        String token=login(Role.ADMIN),hh=household();var service=operator.residence(token);var initial=require(service.register(fresh(hh,"Rollback Maintenance Resident")));
        long before=scalar(desktop,"SELECT COUNT(*) FROM residence_changes WHERE ma_nhan_khau="+initial.maNhanKhau());
        sql(setup,"CREATE TRIGGER maintenance_reject_audit BEFORE INSERT ON audit_logs FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST audit refused'");
        try{assertFalse(service.record(new ResidenceChangeForm(initial.maNhanKhau(),ResidenceEventType.TAM_VANG,"2026-12-05",null,null,null,null,null)).isSuccess());}
        finally{sql(setup,"DROP TRIGGER maintenance_reject_audit");}
        assertEquals(before,scalar(desktop,"SELECT COUNT(*) FROM residence_changes WHERE ma_nhan_khau="+initial.maNhanKhau()));
        sql(setup,"UPDATE users SET role='RESIDENT' WHERE username='maint"+Role.ADMIN.ordinal()+"'");
        try{assertThrows(AccessDeniedException.class,()->service.record(new ResidenceChangeForm(initial.maNhanKhau(),ResidenceEventType.TAM_VANG,"2026-12-05",null,null,null,null,null)));}
        finally{sql(setup,"UPDATE users SET role='ADMIN' WHERE username='maint"+Role.ADMIN.ordinal()+"'");}
    }
    @Test void concurrentNewResidentReplayWithOperatorCredentials()throws Exception {
        String token=login(Role.ADMIN),hh=household();var service=operator.residence(token);var form=fresh(hh,"Concurrent Maintenance Resident");
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);var start=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<ResidenceChange> submit=()->{assertTrue(start.await(5,java.util.concurrent.TimeUnit.SECONDS));return require(service.register(form));};
        try {
            var a=pool.submit(submit);var b=pool.submit(submit);start.countDown();
            var one=a.get(20,java.util.concurrent.TimeUnit.SECONDS);var two=b.get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(one.id(),two.id());assertEquals(1,scalar(desktop,"SELECT COUNT(*) FROM residents WHERE ma_ho='"+hh+"'"));
            assertEquals(1,scalar(desktop,"SELECT COUNT(*) FROM residence_changes WHERE ma_nhan_khau="+one.maNhanKhau()));
        }finally{start.countDown();pool.shutdownNow();}
    }
    static void denied(Statement q,String sql){var e=assertThrows(SQLException.class,()->q.execute(sql));assertTrue(Set.of(1044,1142,1143,1227,1370).contains(e.getErrorCode()),e.getErrorCode()+" "+sql);}
}
