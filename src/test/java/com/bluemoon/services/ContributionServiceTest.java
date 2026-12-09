package com.bluemoon.services;

import com.bluemoon.dao.ContributionRepository;
import com.bluemoon.dao.ContributionRuleException;
import com.bluemoon.models.*;
import com.bluemoon.services.ContributionResult.Status;
import org.junit.jupiter.api.*;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** US-010 Service rules: RBAC before DAO, transaction protocol, error mapping, stale session, commit reconciliation. */
class ContributionServiceTest {
    static final ContributionCampaign CAMPAIGN = new ContributionCampaign("TET_2027", "Quỹ Tết", LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31));
    static final Contribution PAYMENT = new Contribution(UUID.randomUUID(), "TET_2027", "HO001", new BigDecimal("200000"),
            LocalDate.of(2026, 12, 9), "Nguyễn Văn Payer", "ghi chú riêng");

    /** In-memory repository. 'during' runs inside the write, before the Service commits. */
    class Repo implements ContributionRepository {
        final List<ContributionCampaign> campaigns = new ArrayList<>();
        final List<Contribution> contributions = new ArrayList<>();
        int calls; SQLException fail; boolean replay; Runnable during = () -> { };
        CountDownLatch entered, release;
        private void step(Connection c) throws SQLException {
            calls++;
            assertFalse(c.getAutoCommit()); assertEquals(Connection.TRANSACTION_READ_COMMITTED, c.getTransactionIsolation());
            if (entered != null) { entered.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
            during.run();
            if (fail != null) throw fail;
        }
        public void createCampaign(Connection c, ContributionCampaign campaign) throws SQLException { step(c); campaigns.add(campaign); }
        public Recorded record(Connection c, Contribution input) throws SQLException {
            step(c); if (!replay) contributions.add(input); return new Recorded(input, replay);
        }
        public List<ContributionCampaign> listCampaigns(Connection c) { calls++; return List.copyOf(campaigns); }
        public List<Contribution> listContributions(Connection c, String code) { calls++; return contributions.stream().filter(x -> x.campaignCode().equals(code)).toList(); }
    }

    /** Proxy Connection logging the protocol; commit can be made to fail. */
    final List<String> log = new ArrayList<>();
    boolean commitFails, openFails; int opens;
    Connection connection() throws SQLException {
        if (openFails) throw new SQLException("jdbc:mysql://secret-host refused");
        opens++;
        var state = new Object() { boolean auto = true; int isolation = Connection.TRANSACTION_REPEATABLE_READ; };
        return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "setAutoCommit": state.auto = (boolean) a[0]; log.add("autoCommit=" + a[0]); return null;
                case "getAutoCommit": return state.auto;
                case "setTransactionIsolation": state.isolation = (int) a[0]; log.add("isolation=" + a[0]); return null;
                case "getTransactionIsolation": return state.isolation;
                case "prepareStatement": log.add("prepare:" + a[0]);
                    return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class}, (q, n, b) -> n.getName().equals("execute") ? Boolean.FALSE : null);
                case "commit": log.add("commit"); if (commitFails) throw new SQLException("Communications link failure secret"); return null;
                case "rollback": log.add("rollback"); return null;
                case "close": log.add("close"); return null;
                default: return null;
            }
        });
    }

    Repo repo; ContributionServiceImpl service;
    @BeforeEach void setUp() { repo = new Repo(); service = new ContributionServiceImpl(this::connection, repo, new RoleBasedAuthorizationService(null)); FeeCategorySessionFixture.use(Role.ACCOUNTANT); }
    @AfterEach void tearDown() { SessionContext.clear(); }

    List<Status> allOperations() {
        return List.of(service.createCampaign(CAMPAIGN).status(), service.record(PAYMENT).status(),
                service.listCampaigns().status(), service.listContributions("TET_2027").status());
    }

    @Test void roleMatrixIsEnforcedBeforeAnyConnectionOrDaoAccess() {
        var ok = Status.SUCCESS; var no = Status.DENIED;
        FeeCategorySessionFixture.use(null); assertEquals(List.of(no, no, no, no), allOperations());
        FeeCategorySessionFixture.use(Role.RESIDENT); assertEquals(List.of(no, no, no, no), allOperations());
        FeeCategorySessionFixture.use(Role.ADMIN); assertEquals(List.of(no, no, ok, ok), allOperations());
        assertEquals(2, opens); assertEquals(2, repo.calls);   // only ADMIN's two reads touched the DB
        FeeCategorySessionFixture.use(Role.ACCOUNTANT); assertEquals(List.of(ok, ok, ok, ok), allOperations());
        assertEquals(List.of(CAMPAIGN), repo.campaigns); assertEquals(List.of(PAYMENT), repo.contributions);
    }

    @Test void deniedResultsAreDefinitiveNoWrite() {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var r = service.record(PAYMENT);
        assertEquals(Status.DENIED, r.status()); assertTrue(r.definitiveNoWrite()); assertTrue(r.data() == null);
    }

    @Test void writeOwnsOneReadCommittedTransactionAndCommitsOnce() {
        assertTrue(service.createCampaign(CAMPAIGN).isSuccess());
        assertEquals(List.of("isolation=2", "prepare:SET SESSION innodb_lock_wait_timeout=5", "autoCommit=false", "commit", "close"), log);
        log.clear();
        var r = service.record(PAYMENT);
        assertEquals(PAYMENT, r.data().contribution()); assertFalse(r.data().replayed()); assertFalse(r.definitiveNoWrite());
        assertEquals(1, Collections.frequency(log, "commit")); assertFalse(log.contains("rollback"));
    }

    @Test void sameUuidReplayIsSuccessWithReplayedFlag() {
        repo.replay = true;
        var r = service.record(PAYMENT);
        assertTrue(r.isSuccess()); assertTrue(r.data().replayed()); assertTrue(repo.contributions.isEmpty());
    }

    @Test void businessRulesMapToSafeStatusesAndRollBack() {
        Map<ContributionRuleException.Reason, Status> expected = Map.of(
                ContributionRuleException.Reason.DUPLICATE_CAMPAIGN, Status.DUPLICATE,
                ContributionRuleException.Reason.NOT_FOUND, Status.NOT_FOUND,
                ContributionRuleException.Reason.INVALID_DATE, Status.VALIDATION_ERROR,
                ContributionRuleException.Reason.REQUEST_CONFLICT, Status.REQUEST_CONFLICT);
        expected.forEach((reason, status) -> {
            log.clear(); repo.fail = new ContributionRuleException(reason);
            var r = service.record(PAYMENT);
            assertEquals(status, r.status(), reason.name()); assertTrue(r.definitiveNoWrite());
            assertTrue(log.contains("rollback")); assertFalse(log.contains("commit")); assertTrue(log.contains("close"));
        });
        repo.fail = new ContributionRuleException(ContributionRuleException.Reason.INVALID_DATE);
        assertEquals(Set.of("paidOn"), service.record(PAYMENT).fieldErrors().keySet());
    }

    @Test void auditOrDatabaseFailureRollsBackWithoutLeakingDetails() {
        repo.fail = new SQLException("audit insert failed for Nguyễn Văn Payer password=secret");
        for (var r : List.of(service.createCampaign(CAMPAIGN), service.record(PAYMENT))) {
            assertEquals(Status.SYSTEM_ERROR, r.status()); assertTrue(r.definitiveNoWrite());
            assertFalse(r.toString().contains("secret")); assertFalse(r.toString().contains("Payer"));
        }
        assertFalse(log.contains("commit")); assertEquals(2, Collections.frequency(log, "rollback"));
        repo.fail = null; openFails = true;
        assertEquals(Status.SYSTEM_ERROR, service.listCampaigns().status());
        var r = service.record(PAYMENT); assertEquals(Status.SYSTEM_ERROR, r.status()); assertTrue(r.definitiveNoWrite());
    }

    @Test void sessionClearedOrReplacedBeforeCommitIsRolledBackAndDenied() {
        repo.during = SessionContext::clear;
        assertEquals(Status.DENIED, service.record(PAYMENT).status());
        assertFalse(log.contains("commit")); assertTrue(log.contains("rollback"));
        log.clear(); FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        // Same user and role, but a different login instance: still stale.
        repo.during = () -> FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        assertEquals(Status.DENIED, service.createCampaign(CAMPAIGN).status());
        assertFalse(log.contains("commit"));
        log.clear(); repo.during = () -> FeeCategorySessionFixture.use(Role.ADMIN);
        assertEquals(Status.DENIED, service.record(PAYMENT).status()); assertFalse(log.contains("commit"));
    }

    @Test void failedCommitIsReconciledByOriginalUuid() {
        commitFails = true;
        // Commit actually landed (row visible on reconcile): success, no second write.
        var landed = service.record(PAYMENT);
        assertTrue(landed.isSuccess()); assertEquals(PAYMENT, landed.data().contribution()); assertEquals(1, repo.contributions.size());
        // Not visible: outcome unknown, UI must keep the UUID/payload.
        repo.contributions.clear(); repo.during = () -> { }; repo.replay = false;
        var lost = new Repo() { @Override public Recorded record(Connection c, Contribution input) { return new Recorded(input, false); } };
        var uncertain = new ContributionServiceImpl(this::connection, lost, new RoleBasedAuthorizationService(null)).record(PAYMENT);
        assertEquals(Status.SYSTEM_ERROR, uncertain.status()); assertFalse(uncertain.definitiveNoWrite());
        // Same UUID but a different stored payload: conflict.
        var other = new Contribution(PAYMENT.requestId(), "TET_2027", "HO001", BigDecimal.ONE, PAYMENT.paidOn(), "Other", null);
        lost.contributions.add(other);
        assertEquals(Status.REQUEST_CONFLICT, new ContributionServiceImpl(this::connection, lost, new RoleBasedAuthorizationService(null)).record(PAYMENT).status());
        // Campaign: same code + payload landed -> success; reconcile read failing -> uncertain.
        assertTrue(service.createCampaign(CAMPAIGN).isSuccess());
        var broken = new Repo() { @Override public List<ContributionCampaign> listCampaigns(Connection c) { throw new IllegalStateException("db down"); } };
        var r = new ContributionServiceImpl(this::connection, broken, new RoleBasedAuthorizationService(null)).createCampaign(CAMPAIGN);
        assertEquals(Status.SYSTEM_ERROR, r.status()); assertFalse(r.definitiveNoWrite());
    }

    @Test void inputValidationAndEmptyLists() {
        assertEquals(Status.VALIDATION_ERROR, service.createCampaign(null).status());
        assertEquals(Status.VALIDATION_ERROR, service.record(null).status());
        for (String code : Arrays.asList(null, "", "has space", "x".repeat(21), "Đợt"))
            assertEquals(Set.of("campaignCode"), service.listContributions(code).fieldErrors().keySet());
        assertEquals(0, opens + repo.calls);
        assertEquals(List.of(), service.listCampaigns().data()); assertEquals(List.of(), service.listContributions("NONE").data());
    }

    @Test void logoutWaitsForAnInFlightWriteSoAuditActorCannotChange() throws Exception {
        repo.entered = new CountDownLatch(1); repo.release = new CountDownLatch(1);
        var auth = new AuthService(new com.bluemoon.dao.AccountRepository() {
            @Override public <T> T inTransaction(String u, Work<T> w) { throw new AssertionError(); }
        });
        var pool = Executors.newFixedThreadPool(2);
        try {
            var write = pool.submit(() -> service.record(PAYMENT));
            assertTrue(repo.entered.await(5, TimeUnit.SECONDS));
            var logout = pool.submit(auth::logout);
            Thread.sleep(200);
            assertFalse(logout.isDone(), "logout must wait for the Auth lock");
            repo.release.countDown();
            assertTrue(write.get(5, TimeUnit.SECONDS).isSuccess());
            logout.get(5, TimeUnit.SECONDS);
            assertTrue(SessionContext.getCurrentUser().isEmpty());
        } finally { pool.shutdownNow(); }
    }
}
