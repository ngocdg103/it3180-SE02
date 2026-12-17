package com.bluemoon.services;

import com.bluemoon.auth.*;
import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.net.*;
import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** New grants regression: setup uses operator; EVERY production module operation uses the actual scoped desktop. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class ScopedDesktopGrantsMySqlIT {
    static DatabaseConnection operator,desktop;
    static TrustedAuthHttpServer server;
    static DesktopAuthComposition remote;
    static String password="ScopedPass123";
    static final LocalDate DAY=LocalDate.of(2026,12,17);
    @BeforeAll static void setup(@TempDir Path temp)throws Exception {
        operator=new DatabaseConnection(DatabaseConfig.load());
        desktop=new DatabaseConnection(DatabaseConfig.load().withAccount(System.getenv("ME_DESKTOP_USER"),System.getenv("ME_DESKTOP_PASSWORD")));
        try(var c=operator.getConnection();var q=c.prepareStatement("INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(?,?,?,?,?)")) {
            assertTrue(c.getCatalog().endsWith("_test"));
            for(int i=0;i<3;i++) {q.setLong(1,10001+i);q.setString(2,"scoped"+i);q.setString(3,org.mindrot.jbcrypt.BCrypt.hashpw(password,org.mindrot.jbcrypt.BCrypt.gensalt(4)));q.setString(4,"Synthetic");q.setString(5,Role.values()[i].name());q.executeUpdate();}
        }
        var ssl=Dev2LoopbackTls.create(temp);
        server=new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1",0),ssl,new TrustedAuthBackendService(
                new MySqlTrustedAuthRepository(com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE")::open),ExportScopeBridge.NO_OP,UUID.randomUUID().toString()));
        server.start();remote=DesktopAuthComposition.create(URI.create("https://127.0.0.1:"+server.port()),ssl);
    }
    @AfterAll static void close(){if(server!=null)server.close();SessionContext.clear();}
    @AfterEach void logout(){remote.authentication().logout();}
    static void login(Role role){assertTrue(remote.authentication().login("scoped"+role.ordinal(),password).isSuccess());}
    static HouseholdProfile home(String apartment,String household){return new HouseholdProfile(new Apartment(apartment,1,new BigDecimal("80"),ApartmentStatus.DANG_O),new Household(household,apartment,DAY.minusYears(1)));}
    static FeeType fee(String code){return new FeeType(code,"Synthetic fee",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,new BigDecimal("1000"),FeeStatus.DANG_AP_DUNG);}
    static long audits()throws Exception {try(var c=desktop.getConnection();var q=c.createStatement();var r=q.executeQuery("SELECT COUNT(*) FROM audit_logs")){r.next();return r.getLong(1);}}

    @Test void us005Us006CreateInitialRateUpdateDeactivateAndDenyUnneededWrites()throws Exception {
        login(Role.ACCOUNTANT);var audit=new SessionAuditTrail();var types=new FeeTypeDAO(desktop,audit);var rates=new FeeRateDAO(desktop,audit);
        long before=audits();types.insert(fee("SCOPE_FEE"),DAY.minusMonths(2));
        assertEquals(1,rates.findHistory("SCOPE_FEE").size());
        rates.insert(new FeeRate(null,"SCOPE_FEE",new BigDecimal("2000"),DAY.minusMonths(1),"Synthetic"));
        assertEquals(2,rates.findHistory("SCOPE_FEE").size());
        types.update(new FeeType("SCOPE_FEE","Renamed",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,new BigDecimal("1000"),FeeStatus.DANG_AP_DUNG));
        types.deactivate("SCOPE_FEE");assertEquals(FeeStatus.NGUNG_AP_DUNG,types.findByCode("SCOPE_FEE").orElseThrow().trangThai());
        assertEquals(before+4,audits());
        try(var c=desktop.getConnection();var q=c.createStatement()) {
            assertDenied(q,"UPDATE fee_rates SET don_gia=1");assertDenied(q,"DELETE FROM fee_types");
            assertDenied(q,"UPDATE fee_types SET ma_loai_thu='FORGED'");
        }
    }
    @Test void householdResidentCreateUpdateSearchAndAuditRollback()throws Exception {
        login(Role.ADMIN);var trail=new SessionAuditTrail();var households=new HouseholdDAO(desktop,trail);
        households.insert(home("P2101","SCOPE_HH"));assertTrue(households.update("SCOPE_HH",2,new BigDecimal("81"),DAY.minusYears(1),ApartmentStatus.DANG_O));
        var residents=new ResidentDAO(desktop,trail);
        var added=(ResidentRepository.Added)residents.insert(new Resident(0,"SCOPE_HH","Synthetic Head",DAY.minusYears(30),Gender.NAM,"012345678901",RelationToHead.CHU_HO,DAY.minusYears(1)),ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS,null);
        seedSyntheticBaseline(added.resident());
        var updates=new ResidentUpdateDAO(desktop,trail);var old=updates.findById(added.resident().maNhanKhau()).orElseThrow();var r=old.resident();
        var renamed=new Resident(r.maNhanKhau(),r.maHo(),"Renamed Head",r.ngaySinh(),r.gioiTinh(),r.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen());
        assertInstanceOf(ResidentUpdateRepository.Updated.class,updates.apply(new ResidentUpdateRepository.UpdateRequest(old,renamed,null)));
        assertFalse(residents.search(new ResidentSearchCriteria(ResidentSearchCriteria.Field.NAME,"Renamed")).isEmpty());
        // Actual audit failure within the capability rolls back the business write on the same connection.
        try(var c=operator.getConnection();var q=c.createStatement()){q.execute("CREATE TRIGGER scoped_reject_audit BEFORE INSERT ON audit_logs FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST audit refused'");}
        try {assertThrows(SQLException.class,()->households.insert(home("P2102","SCOPE_ROLLBACK")));assertTrue(households.findByMaHo("SCOPE_ROLLBACK").isEmpty());}
        finally {try(var c=operator.getConnection();var q=c.createStatement()){q.execute("DROP TRIGGER scoped_reject_audit");}}
    }
    @Test void us010CampaignRecordIdempotencyAndAuditUsingProductionFactory()throws Exception {
        login(Role.ACCOUNTANT);new HouseholdDAO(desktop,new SessionAuditTrail()).insert(home("P2103","SCOPE_DONATE"));
        var service=ContributionServiceImpl.create(desktop);
        assertTrue(service.createCampaign(new ContributionCampaign("SCOPED_CAMPAIGN","Synthetic",DAY.minusMonths(1),DAY.plusMonths(1))).isSuccess());
        var input=new Contribution(UUID.randomUUID(),"SCOPED_CAMPAIGN","SCOPE_DONATE",new BigDecimal("5000"),DAY,"Synthetic payer","Synthetic");
        long before=audits();assertTrue(service.record(input).isSuccess());assertTrue(service.record(input).isSuccess());assertEquals(before+1,audits());
        try(var c=desktop.getConnection();var q=c.createStatement()){assertDenied(q,"UPDATE contributions SET amount=1");assertDenied(q,"DELETE FROM contribution_campaigns");}
    }
    @Test void billingReceiptDebtAndNoticeAuditWithUsersForeignKeysButZeroUsersGrants(@TempDir Path output)throws Exception {
        login(Role.ACCOUNTANT);var trail=new SessionAuditTrail();new HouseholdDAO(desktop,trail).insert(home("P2104","SCOPE_BILL"));
        new FeeTypeDAO(desktop,trail).insert(fee("SCOPE_BILL_FEE"),DAY.withDayOfMonth(1));
        var dao=new BillingDAO(desktop,trail);var billing=new BillingServiceImpl(dao,new RoleBasedAuthorizationService(null),Clock.fixed(DAY.atStartOfDay(ZoneOffset.UTC).toInstant(),ZoneOffset.UTC));
        var generated=billing.generatePeriod("2026-12");assertTrue(generated.isSuccess(),generated.toString());
        var receipts=new ReceiptDAO(desktop,trail);var invoice=receipts.listOutstanding().stream().filter(i->i.maHo().equals("SCOPE_BILL")).findFirst().orElseThrow();
        var receipt=new Receipt("SCOPED_RECEIPT",UUID.randomUUID().toString(),invoice.maHoaDon(),"Synthetic payer",invoice.tongTien(),DAY,PaymentMethod.TIEN_MAT,null,SessionContext.getCurrentUser().orElseThrow().userId(),Instant.now());
        receipts.record(receipt);assertEquals(1,receipts.listByHousehold("SCOPE_BILL").size());assertTrue(new DebtDAO(desktop).loadPeriod("2026-12").isPresent());
        var authorization=new RoleBasedAuthorizationService(null);
        var residents=new ResidentDAO(desktop);
        var notices=new NoticeServiceImpl(billing,household->residents.findHead(household).map(Resident::hoTen),authorization,Clock.systemUTC());
        var slips=notices.getNotices("2026-12");assertTrue(slips.isSuccess());
        long before=audits();var target=output.resolve("notices.html");
        assertTrue(new NoticeExportService(authorization,new AuditLogDAO(desktop)::append,trail)
                .export(slips.data().orElseThrow(),"Synthetic bank",target,true).isSuccess());
        assertTrue(java.nio.file.Files.readString(target).contains("P2104"));assertEquals(before+2,audits());
    }
    @Test void trustedAuthThreeRolesPasswordLogoutReloginAndAuditRead()throws Exception {
        for(Role role:Role.values()) {login(role);assertEquals(role,remote.authentication().currentUser().orElseThrow().role());assertEquals(PersonalAccountResult.Status.SUCCESS,remote.personalAccount().view().status());remote.authentication().logout();assertTrue(SessionContext.getCurrentUser().isEmpty());}
        login(Role.RESIDENT);var profile=remote.personalAccount().view().profile();
        assertEquals(PersonalAccountResult.Status.SIGNED_OUT,remote.personalAccount().changePassword(new PasswordChangeForm(profile.version(),password,"ChangedScoped123","ChangedScoped123")).status());
        assertTrue(remote.authentication().login("scoped"+Role.RESIDENT.ordinal(),"ChangedScoped123").isSuccess());remote.authentication().logout();
        login(Role.ADMIN);assertFalse(new AuditLogDAO(desktop).search(null,null,null,1,20).items().isEmpty());
    }
    @Test void receiptConcurrentReplayAndSurplusUseImmutableHistoryGrants()throws Exception {
        login(Role.ACCOUNTANT);var trail=new SessionAuditTrail();
        new HouseholdDAO(desktop,trail).insert(home("P2105","SCOPE_RACE"));
        new FeeTypeDAO(desktop,trail).insert(fee("SCOPE_RACE_FEE"),DAY.withDayOfMonth(1));
        var billing=new BillingServiceImpl(new BillingDAO(desktop,trail),
                new RoleBasedAuthorizationService(null),Clock.fixed(DAY.plusMonths(1).atStartOfDay(ZoneOffset.UTC).toInstant(),ZoneOffset.UTC));
        assertTrue(billing.generatePeriod("2027-01").isSuccess());
        var receipts=new ReceiptDAO(desktop,trail);
        var invoice=receipts.listOutstanding().stream().filter(i->i.maHo().equals("SCOPE_RACE") && i.kyThu().equals("2027-01")).findFirst().orElseThrow();
        var input=new Receipt("SCOPED_RACE",UUID.randomUUID().toString(),invoice.maHoaDon(),"Synthetic payer",BigDecimal.TEN,DAY,PaymentMethod.TIEN_MAT,null,SessionContext.getCurrentUser().orElseThrow().userId(),Instant.now());
        long before=audits();var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var ready=new java.util.concurrent.CountDownLatch(2);var start=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<ReceiptOutcome> pay=()->{ready.countDown();assertTrue(start.await(5,java.util.concurrent.TimeUnit.SECONDS));return receipts.record(input);};
        try {
            var a=pool.submit(pay);var b=pool.submit(pay);assertTrue(ready.await(5,java.util.concurrent.TimeUnit.SECONDS));start.countDown();
            var first=a.get(15,java.util.concurrent.TimeUnit.SECONDS);var second=b.get(15,java.util.concurrent.TimeUnit.SECONDS);
            assertNotEquals(first.replay(),second.replay());
        } finally {start.countDown();pool.shutdownNow();}
        assertEquals(before+1,audits());assertEquals(1,receipts.listByHousehold("SCOPE_RACE").size());
        receipts.record(new Receipt("SCOPED_SURPLUS",UUID.randomUUID().toString(),invoice.maHoaDon(),"Synthetic payer",invoice.tongTien().add(new BigDecimal("90")),DAY,PaymentMethod.TIEN_MAT,null,input.createdBy(),Instant.now()));
        try(var c=desktop.getConnection();var q=c.createStatement();var r=q.executeQuery("SELECT so_du FROM apartment_credit WHERE so_can_ho='P2105'")) {
            assertTrue(r.next());assertEquals(0,new BigDecimal("100").compareTo(r.getBigDecimal(1)));
        }
    }
    @Test void negativeProtectedSqlAndRestrictedAuditCapability()throws Exception {
        try(var c=desktop.getConnection();var q=c.createStatement()) {
            for(String sql:List.of("SELECT * FROM users","UPDATE users SET role='ADMIN'","SELECT * FROM core_sessions","INSERT INTO audit_logs(occurred_at) VALUES(NOW())","UPDATE audit_logs SET actor_role='ADMIN'","DELETE FROM audit_logs","CREATE VIEW bypass AS SELECT * FROM users","CREATE TABLE forged(id INT)","DROP PROCEDURE append_desktop_audit","UPDATE residents SET version=0","UPDATE apartments SET so_can_ho='P9999'"))assertDenied(q,sql);
            long before=audits();
            for(String action:List.of("ACCOUNT_PROFILE_UPDATE","ACCOUNT_PASSWORD_CHANGE","DATA_BACKUP","DATA_RESTORE","FEE_CATALOG_EXPORT")) {
                assertEquals(0,q.executeUpdate("CALL append_desktop_audit(NOW(),10001,'forged','ADMIN','"+action+"','ACCOUNT','1','SUCCESS',NULL,NULL)"));
            }
            assertEquals(before,audits());
        }
    }
    static void seedSyntheticBaseline(Resident resident)throws Exception {
        // Explicit synthetic operator evidence, never grant baseline mutation to desktop.
        try(var c=operator.getConnection();var q=c.prepareStatement("INSERT INTO residence_changes(ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_sau,previous_present_status,ma_ho_dich,recorded_at,recorded_by) VALUES(?,'BASELINE',?,?,'THUONG_TRU','THUONG_TRU',?,UTC_TIMESTAMP(),'SYNTHETIC_TEST_ONLY')",Statement.RETURN_GENERATED_KEYS)) {
            q.setLong(1,resident.maNhanKhau());q.setObject(2,resident.ngayChuyenDen());q.setObject(3,resident.ngayChuyenDen().atStartOfDay());q.setString(4,resident.maHo());q.executeUpdate();
            try(var keys=q.getGeneratedKeys()){keys.next();try(var evidence=c.prepareStatement("INSERT INTO residence_baseline_evidence VALUES(?,'SYNTHETIC_TEST_ONLY',REPEAT('0',64),'SYNTHETIC_TEST_ONLY','SYNTHETIC_TEST_ONLY')")){evidence.setLong(1,keys.getLong(1));evidence.executeUpdate();}}
        }
    }
    static void assertDenied(Statement statement,String sql) {
        var e=assertThrows(SQLException.class,()->statement.execute(sql),sql);
        assertTrue(Set.of(1044,1142,1143,1227,1370).contains(e.getErrorCode()),"Must be privilege denial, not syntax/data failure: "+e.getErrorCode()+" "+sql);
    }
}

