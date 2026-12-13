package com.bluemoon.dao;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;
import static com.bluemoon.dao.ContributionRuleException.Reason.*;

/** Dedicated disposable schema only. Setup schema.sql, US-001 and US-019 first; never targets shared DB. */
@EnabledIfEnvironmentVariable(named = "US010_MYSQL_URL", matches = ".+")
@Timeout(60)
class ContributionMySqlIT {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-09T05:00:00Z"), ZoneId.of("Asia/Bangkok"));
    private final ContributionDAO dao = new ContributionDAO(new SessionAuditTrail(), clock);
    private String code;
    static Connection open() throws SQLException {
        var c = DriverManager.getConnection(System.getenv("US010_MYSQL_URL"), System.getenv().getOrDefault("US010_MYSQL_USER", "root"), System.getenv().getOrDefault("US010_MYSQL_PASSWORD", ""));
        if (!"bluemoon_us010_dao_test".equals(c.getCatalog())) { c.close(); throw new SQLException("Dedicated test catalog required"); }
        c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED); c.setAutoCommit(false); return c;
    }
    @BeforeAll static void migrateTwice() throws Exception {
        for (int i = 0; i < 2; i++) try (var c = open(); var s = c.createStatement()) {
            String sql = Files.readString(Path.of("database/migrations/us010_contributions.sql")).replaceAll("(?m)^\\s*--.*$", "");
            for (String command : sql.split(";")) if (!command.isBlank()) s.execute(command);
            c.commit();
        }
        try (var c = open(); var s = c.createStatement()) {
            s.execute("INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(71,'us010-test','x','Synthetic','ACCOUNTANT') ON DUPLICATE KEY UPDATE id=id");
            s.execute("INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('P0130',1,80,'DANG_O') ON DUPLICATE KEY UPDATE so_can_ho=so_can_ho");
            s.execute("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('US010_HO','P0130','2026-01-01') ON DUPLICATE KEY UPDATE ma_ho=ma_ho"); c.commit();
        }
    }
    @BeforeEach void campaign() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        code = "IT_" + UUID.randomUUID().toString().substring(0, 16);
        try (var c = open()) { dao.createCampaign(c, new ContributionCampaign(code, "Synthetic", LocalDate.of(2026,1,1), LocalDate.of(2026,12,31))); c.commit(); }
    }
    @AfterEach void logout() { FeeCategorySessionFixture.use(null); }
    Contribution input(UUID id, String amount) { return new Contribution(id,code,"US010_HO",new BigDecimal(amount),LocalDate.of(2026,12,9),"Synthetic Payer","private note"); }
    ContributionRepository.Recorded save(Contribution input) throws Exception {
        try (var c = open()) {
            try { var result = dao.record(c,input); c.commit(); return result; }
            catch (Exception failure) { c.rollback(); throw failure; }
        }
    }
    long count(String table, String where) throws Exception {
        try (var c = open(); var s = c.createStatement(); var r = s.executeQuery("SELECT COUNT(*) FROM " + table + " WHERE " + where)) { r.next(); return r.getLong(1); }
    }
    @Test void createRecordListAndNoBillingSideEffects() throws Exception {
        var a = input(UUID.randomUUID(),"1000"); var b = input(UUID.randomUUID(),"2000");
        assertFalse(save(a).replayed()); assertFalse(save(b).replayed());
        try (var c = open()) {
            assertTrue(dao.listCampaigns(c).stream().anyMatch(x -> x.code().equals(code)));
            assertEquals(Set.of(a,b),new HashSet<>(dao.listContributions(c,code)));
        }
        assertEquals(0,count("invoices","1=1")); assertEquals(0,count("phieu_thu","1=1")); assertEquals(0,count("apartment_credit","1=1"));
        assertEquals(1,count("audit_logs","action='CONTRIBUTION_RECORD' AND object_id='"+a.requestId()+"'"));
        try (var c = open(); var s = c.prepareStatement("SELECT after_data FROM audit_logs WHERE object_id=?")) {
            s.setString(1,a.requestId().toString()); try (var r=s.executeQuery()) { assertTrue(r.next()); assertFalse(r.getString(1).contains("Synthetic")); assertFalse(r.getString(1).contains("private note")); }
        }
    }
    @Test void retryConflictAndCampaignUniqueness() throws Exception {
        UUID id=UUID.randomUUID(); var a=input(id,"1.00"); save(a); assertTrue(save(input(id,"1")).replayed());
        assertEquals(REQUEST_CONFLICT,assertThrows(ContributionRuleException.class,()->save(input(id,"2"))).reason());
        try(var c=open()) {
            assertEquals(DUPLICATE_CAMPAIGN,assertThrows(ContributionRuleException.class,()->dao.createCampaign(c,new ContributionCampaign(code,"Other",LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)))).reason()); c.rollback();
        }
        assertEquals(1,count("contributions","campaign_code='"+code+"'"));
    }
    @Test void invalidReferencesDatesAndAuditFailureLeaveNoContribution() throws Exception {
        var a=input(UUID.randomUUID(),"1");
        for(var bad:List.of(new Contribution(a.requestId(),code,"MISSING",a.amount(),a.paidOn(),a.payer(),null),
                new Contribution(a.requestId(),"MISSING","US010_HO",a.amount(),a.paidOn(),a.payer(),null)))
            assertEquals(NOT_FOUND,assertThrows(ContributionRuleException.class,()->save(bad)).reason());
        for(var date:List.of(LocalDate.of(2025,12,31),LocalDate.of(2027,1,1),LocalDate.of(2026,12,10)))
            assertEquals(INVALID_DATE,assertThrows(ContributionRuleException.class,()->save(new Contribution(a.requestId(),code,"US010_HO",a.amount(),date,a.payer(),null))).reason());
        var failed=new ContributionDAO((c,action,id,before,after)->{ throw new SQLException("Injected audit failure"); },clock);
        try(var c=open()) { assertThrows(SQLException.class,()->failed.record(c,a)); c.rollback(); }
        try(var c=open()) { assertThrows(SQLException.class,()->failed.createCampaign(c,new ContributionCampaign("ROLLBACK", "Name",a.paidOn(),a.paidOn()))); c.rollback(); }
        assertEquals(0,count("contribution_campaigns","code='ROLLBACK'"));
        assertEquals(0,count("contributions","campaign_code='"+code+"'"));
    }
    @Test void missingSessionAuditFailsAndCallerRollsBack() throws Exception {
        FeeCategorySessionFixture.use(null);
        assertThrows(SQLException.class,()->save(input(UUID.randomUUID(),"1")));
        assertEquals(0,count("contributions","campaign_code='"+code+"'"));
    }
    @Test void concurrentSameIntentCommitsOneRowAndOneAudit() throws Exception {
        var input=input(UUID.randomUUID(),"7"); var pool=Executors.newFixedThreadPool(8);
        var start=new CountDownLatch(1); var tasks=new ArrayList<Future<ContributionRepository.Recorded>>();
        try {
            for(int i=0;i<8;i++) tasks.add(pool.submit(()->{ start.await(); return save(input); }));
            start.countDown(); int fresh=0;
            for(var task:tasks) if(!task.get(30,TimeUnit.SECONDS).replayed()) fresh++;
            assertEquals(1,fresh);
        } finally { pool.shutdownNow(); }
        assertEquals(1,count("contributions","campaign_code='"+code+"'"));
        assertEquals(1,count("audit_logs","action='CONTRIBUTION_RECORD' AND object_id='"+input.requestId()+"'"));
    }
    @Test void concurrentDifferentAmountsWithSameIdConflictAndDistinctKeysRemainLegitimate() throws Exception {
        UUID id=UUID.randomUUID(); var pool=Executors.newFixedThreadPool(2); var start=new CountDownLatch(1);
        try {
            var tasks=new ArrayList<Future<String>>();
            for(String amount:List.of("11","12")) tasks.add(pool.submit(()->{
                start.await();
                try { save(input(id,amount)); return "SAVED"; }
                catch(ContributionRuleException e) { return e.reason().name(); }
            }));
            start.countDown(); var results=new ArrayList<String>();
            for(var task:tasks) results.add(task.get(30,TimeUnit.SECONDS));
            assertEquals(1,Collections.frequency(results,"SAVED"));
            assertEquals(1,Collections.frequency(results,"REQUEST_CONFLICT"));
            var one=pool.submit(()->save(input(UUID.randomUUID(),"13")));
            var two=pool.submit(()->save(input(UUID.randomUUID(),"14")));
            assertFalse(one.get(30,TimeUnit.SECONDS).replayed()); assertFalse(two.get(30,TimeUnit.SECONDS).replayed());
        } finally { pool.shutdownNow(); }
        assertEquals(3,count("contributions","campaign_code='"+code+"'"));
    }
    @Test void callerRollbackRevertsBothBusinessAndRealAudit() throws Exception {
        var input=input(UUID.randomUUID(),"1");
        try(var c=open()) { dao.record(c,input); c.rollback(); }
        assertEquals(0,count("contributions","campaign_code='"+code+"'"));
        assertEquals(0,count("audit_logs","object_id='"+input.requestId()+"'"));
    }
    @Test void exactFieldMoneyAndInclusiveDateBoundariesRoundTrip() throws Exception {
        String edge=code+"X"; LocalDate today=LocalDate.of(2026,12,9);
        var input=new Contribution(UUID.randomUUID(),edge,"US010_HO",new BigDecimal("9999999999999999999"),today,"P".repeat(100),"N".repeat(255));
        try(var c=open()) {
            dao.createCampaign(c,new ContributionCampaign(edge,"N".repeat(100),today,today));
            dao.record(c,input); c.commit();
        }
        try(var c=open()) { assertEquals(List.of(input),dao.listContributions(c,edge)); }
        assertFalse(save(new Contribution(UUID.randomUUID(),code,"US010_HO",BigDecimal.ONE,LocalDate.of(2026,1,1),"P",null)).replayed());
    }
}
