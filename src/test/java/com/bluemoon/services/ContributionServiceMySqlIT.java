package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.services.ContributionResult.Status;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** US-010 Service + real ContributionDAO + SessionAuditTrail on an isolated *_test schema. */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
@Timeout(120)
class ContributionServiceMySqlIT {
    static final String HOUSEHOLD = "US010S_HO";
    static DatabaseConnection db;
    final LocalDate today = LocalDate.now(ZoneId.of("Asia/Bangkok"));
    String code; ContributionService service;

    static void script(String path) throws Exception {
        String text = Files.readString(Path.of(path)).replaceAll("(?m)^\\s*--.*$", "");
        try (var c = db.getConnection(); var s = c.createStatement()) { for (String q : text.split(";")) if (!q.isBlank()) s.execute(q); }
    }
    @BeforeAll static void schema() throws Exception {
        db = new DatabaseConnection(DatabaseConfig.load());
        try (var c = db.getConnection()) { assertTrue(c.getCatalog().endsWith("_test")); }
        for (var m : List.of("schema.sql", "migrations/us001_household_apartment.sql", "migrations/us005_fee_types.sql", "migrations/us006_fee_rates.sql",
                "migrations/us007_billing.sql", "migrations/us008_receipts.sql", "migrations/us019_audit_log.sql", "migrations/us010_contributions.sql"))
            script("database/" + m);
        try (var c = db.getConnection(); var s = c.createStatement()) {
            s.execute("INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('P0131',1,80,'DANG_O') ON DUPLICATE KEY UPDATE so_can_ho=so_can_ho");
            s.execute("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('" + HOUSEHOLD + "','P0131','2026-01-01') ON DUPLICATE KEY UPDATE ma_ho=ma_ho");
        }
    }
    @BeforeEach void campaign() {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        service = ContributionServiceImpl.create(db);
        code = "S_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        assertTrue(service.createCampaign(new ContributionCampaign(code, "Quỹ khuyến học", today.minusDays(10), today.plusDays(30))).isSuccess());
    }
    @AfterEach void logout() { SessionContext.clear(); }

    Contribution pay(UUID id, String amount) { return new Contribution(id, code, HOUSEHOLD, new BigDecimal(amount), today, "Trần Văn Nộp", "ghi chú riêng tư"); }
    long count(String sql) throws Exception {
        try (var c = db.getConnection(); var s = c.prepareStatement(sql)) { s.setString(1, code); try (var r = s.executeQuery()) { r.next(); return r.getLong(1); } }
    }
    long rows() throws Exception { return count("SELECT COUNT(*) FROM contributions WHERE campaign_code=?"); }
    long recordAudits() throws Exception {
        return count("SELECT COUNT(*) FROM audit_logs a JOIN contributions c ON a.object_id=c.request_id WHERE c.campaign_code=? AND a.action='CONTRIBUTION_RECORD'");
    }
    String audits() throws Exception {
        try (var c = db.getConnection(); var s = c.prepareStatement("SELECT GROUP_CONCAT(CONCAT_WS('|',action,actor_user_id,actor_role,COALESCE(after_data,'')) ORDER BY id) FROM audit_logs WHERE object_id=? OR object_id IN (SELECT request_id FROM contributions WHERE campaign_code=?)")) {
            s.setString(1, code); s.setString(2, code); try (var r = s.executeQuery()) { r.next(); return String.valueOf(r.getString(1)); }
        }
    }
    long auditsFor(UUID id) throws Exception {
        try (var c = db.getConnection(); var s = c.prepareStatement("SELECT COUNT(*) FROM audit_logs WHERE object_id=?")) { s.setString(1, id.toString()); try (var r = s.executeQuery()) { r.next(); return r.getLong(1); } }
    }
    long billingRows() throws Exception {
        try (var c = db.getConnection(); var s = c.createStatement(); var r = s.executeQuery(
                "SELECT (SELECT COUNT(*) FROM invoices)+(SELECT COUNT(*) FROM phieu_thu)+(SELECT COUNT(*) FROM apartment_credit)")) { r.next(); return r.getLong(1); }
    }

    @Test void ac01AccountantCreatesAndRecordsAtomicallyWithRedactedAuditAndNoDebt() throws Exception {
        long billing = billingRows();
        var r = service.record(pay(UUID.randomUUID(), "150000"));
        assertTrue(r.isSuccess()); assertFalse(r.data().replayed());
        assertEquals(1, rows()); assertEquals(billing, billingRows());
        assertTrue(service.listCampaigns().data().stream().anyMatch(c -> c.code().equals(code)));
        assertEquals(List.of(r.data().contribution()), service.listContributions(code).data());
        String audit = audits();
        assertTrue(audit.contains("CONTRIBUTION_CAMPAIGN_CREATE|71|ACCOUNTANT"), audit);
        assertTrue(audit.contains("CONTRIBUTION_RECORD|71|ACCOUNTANT"), audit);
        assertFalse(audit.contains("Trần Văn Nộp")); assertFalse(audit.contains("riêng tư")); assertFalse(audit.contains("khuyến học"));
    }

    @Test void ac02DifferentKeysAccumulateSameKeyReplaysDifferentPayloadConflicts() throws Exception {
        var first = UUID.randomUUID();
        assertTrue(service.record(pay(first, "100000")).isSuccess());
        assertTrue(service.record(pay(UUID.randomUUID(), "250000")).isSuccess());
        var replay = service.record(pay(first, "100000.00"));       // scale-normalized same payload
        assertTrue(replay.isSuccess()); assertTrue(replay.data().replayed());
        assertEquals(Status.REQUEST_CONFLICT, service.record(pay(first, "100001")).status());
        assertEquals(2, rows()); assertEquals(2, recordAudits());
    }

    @Test void ac02ConcurrentRetriesOfOneUuidWriteOnce() throws Exception {
        var id = UUID.randomUUID(); var start = new CountDownLatch(1); var pool = Executors.newFixedThreadPool(4);
        try {
            var jobs = new ArrayList<Future<ContributionResult<ContributionRepository.Recorded>>>();
            for (int i = 0; i < 4; i++) jobs.add(pool.submit(() -> { start.await(); return service.record(pay(id, "300000")); }));
            start.countDown();
            int fresh = 0;
            for (var j : jobs) { var r = j.get(60, TimeUnit.SECONDS); assertTrue(r.isSuccess()); if (!r.data().replayed()) fresh++; }
            assertEquals(1, fresh); assertEquals(1, rows()); assertEquals(1, recordAudits());
        } finally { pool.shutdownNow(); }
    }

    @Test void ac03InvalidReferencesDatesAndDuplicatesChangeNothing() throws Exception {
        assertEquals(Status.NOT_FOUND, service.record(new Contribution(UUID.randomUUID(), code, "NO_SUCH_HO", BigDecimal.TEN, today, "P", null)).status());
        assertEquals(Status.NOT_FOUND, service.record(new Contribution(UUID.randomUUID(), "NO_SUCH_CAMPAIGN", HOUSEHOLD, BigDecimal.TEN, today, "P", null)).status());
        for (var date : List.of(today.plusDays(1), today.minusDays(11))) {
            var r = service.record(new Contribution(UUID.randomUUID(), code, HOUSEHOLD, BigDecimal.TEN, date, "P", null));
            assertEquals(Status.VALIDATION_ERROR, r.status()); assertEquals(Set.of("paidOn"), r.fieldErrors().keySet());
        }
        var dup = service.createCampaign(new ContributionCampaign(code, "Khác", today, today));
        assertEquals(Status.DUPLICATE, dup.status()); assertTrue(dup.definitiveNoWrite());
        assertEquals(0, rows());
        assertEquals("Quỹ khuyến học", service.listCampaigns().data().stream().filter(c -> c.code().equals(code)).findFirst().orElseThrow().name());
    }

    @Test void ac04AdminReadsOnlyResidentAndNoSessionAreDenied() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        assertTrue(service.listCampaigns().isSuccess()); assertTrue(service.listContributions(code).isSuccess());
        assertEquals(Status.DENIED, service.record(pay(UUID.randomUUID(), "1")).status());
        assertEquals(Status.DENIED, service.createCampaign(new ContributionCampaign(code + "A", "X", today, today)).status());
        for (Role role : Arrays.asList(Role.RESIDENT, null)) {
            FeeCategorySessionFixture.use(role);
            assertEquals(Status.DENIED, service.listCampaigns().status());
            assertEquals(Status.DENIED, service.listContributions(code).status());
            assertEquals(Status.DENIED, service.record(pay(UUID.randomUUID(), "1")).status());
        }
        assertEquals(0, rows()); assertEquals(0, count("SELECT COUNT(*) FROM contribution_campaigns WHERE code=CONCAT(?,'A')"));
    }

    @Test void ac04AuditFailureAndStaleSessionRollBackEverything() throws Exception {
        var failingAudit = new ContributionServiceImpl(db::getConnection, new ContributionDAO((c, a, o, b, n) -> {
            new SessionAuditTrail().record(c, a, o, b, n); throw new SQLException("audit down: Trần Văn Nộp");
        }), new RoleBasedAuthorizationService(null));
        var failedId = UUID.randomUUID();
        var r = failingAudit.record(pay(failedId, "5000"));
        assertEquals(Status.SYSTEM_ERROR, r.status()); assertTrue(r.definitiveNoWrite()); assertFalse(r.toString().contains("Trần"));
        // Session replaced after the DAO wrote row + audit, before commit.
        var dao = new ContributionDAO(new SessionAuditTrail());
        var stale = new ContributionServiceImpl(db::getConnection, new ContributionRepository() {
            public void createCampaign(Connection c, ContributionCampaign x) throws SQLException { dao.createCampaign(c, x); }
            public Recorded record(Connection c, Contribution x) throws SQLException { var out = dao.record(c, x); FeeCategorySessionFixture.use(Role.ACCOUNTANT); return out; }
            public List<ContributionCampaign> listCampaigns(Connection c) throws SQLException { return dao.listCampaigns(c); }
            public List<Contribution> listContributions(Connection c, String k) throws SQLException { return dao.listContributions(c, k); }
        }, new RoleBasedAuthorizationService(null));
        var staleId = UUID.randomUUID();
        assertEquals(Status.DENIED, stale.record(pay(staleId, "5000")).status());
        assertEquals(0, rows()); assertEquals(0, auditsFor(failedId) + auditsFor(staleId));
    }

    /** Wraps real connections so commit() fails after (landed=true) or instead of (landed=false) the real commit. */
    ContributionServiceImpl commitFailing(boolean landed) {
        return new ContributionServiceImpl(() -> {
            var real = db.getConnection();
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (p, m, a) -> {
                if (m.getName().equals("commit")) { if (landed) real.commit(); else real.rollback(); throw new SQLException("Communications link failure"); }
                try { return m.invoke(real, a); } catch (InvocationTargetException e) { throw e.getCause(); }
            });
        }, new ContributionDAO(new SessionAuditTrail()), new RoleBasedAuthorizationService(null));
    }

    @Test void ac04UncertainCommitIsReconciledByOriginalUuidAndRetryNeverDuplicates() throws Exception {
        var landedId = UUID.randomUUID();
        var landed = commitFailing(true).record(pay(landedId, "7000"));
        assertTrue(landed.isSuccess(), landed.toString()); assertEquals(1, rows());

        var lostId = UUID.randomUUID();
        var lost = commitFailing(false).record(pay(lostId, "8000"));
        assertEquals(Status.SYSTEM_ERROR, lost.status()); assertFalse(lost.definitiveNoWrite());
        assertEquals(1, rows());
        // UI retries with the same UUID/payload: one write; a further retry replays.
        var retry = service.record(pay(lostId, "8000"));
        assertTrue(retry.isSuccess()); assertFalse(retry.data().replayed());
        assertTrue(service.record(pay(lostId, "8000")).data().replayed());
        assertTrue(service.record(pay(landedId, "7000")).data().replayed());
        assertEquals(2, rows()); assertEquals(2, recordAudits());
    }
}
