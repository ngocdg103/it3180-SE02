package com.bluemoon.services;

import com.bluemoon.dao.UtilityDAO;
import com.bluemoon.dao.UtilityMutationReceipt;
import com.bluemoon.dao.UtilityTxHooks;
import com.bluemoon.models.Account;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import com.bluemoon.models.UtilityConfirmFullRequest;
import com.bluemoon.models.UtilityFilter;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityRecordRequest;
import com.bluemoon.models.UtilityResult;
import com.bluemoon.models.UtilityStatus;
import com.bluemoon.services.AccessDeniedException;
import com.bluemoon.services.AuthorizationService;
import com.bluemoon.services.SessionContext;
import com.bluemoon.services.UtilityServiceImpl;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Independent full-stack QA runner for US-023 (integration/us023-rolling):
 * - BLK-01 deterministic REPEATABLE_READ concurrent snapshot probe
 * - BLK-02 UtilityRecordRequest normalization matrix (controls, Unicode, boundaries)
 * - UtilityTxHooks seams (afterPendingClaim, beforeAdmitCommit, afterAdmitCommitBeforeCommit)
 * - All 6 Rev 5 outcome oracles via real UtilityServiceImpl + restricted MySQL
 * - Cross-actor disclosure prevention, relocation snapshot preservation, billing invariance
 */
public final class QaUs023FullOracleIT {
    private static String jdbcUrl;
    private static String user;
    private static String pass;
    private static int passed = 0;
    private static int failed = 0;

    @FunctionalInterface
    interface TestBody { void run() throws Exception; }

    private static Connection openConn() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, user, pass);
    }

    private static void runCase(String name, TestBody body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("FAIL " + name + " -> " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static void assertEquals(Object exp, Object act, String msg) {
        if (!java.util.Objects.equals(exp, act)) {
            throw new AssertionError(msg + " expected=" + exp + " actual=" + act);
        }
    }

    private static void assertThrowsIAE(String raw, String label) {
        try {
            UtilityRecordRequest.normalizeInvoiceKey(raw);
            throw new AssertionError("Expected IllegalArgumentException for " + label);
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    private static Connection wrapConnection(Connection real, AtomicBoolean failRollback, AtomicBoolean failCommit) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    String m = method.getName();
                    if ("rollback".equals(m) && failRollback != null && failRollback.get()) {
                        throw new SQLException("QA_ROLLBACK_BROKEN", "08006", 2006);
                    }
                    if ("commit".equals(m) && failCommit != null && failCommit.get()) {
                        throw new SQLException("QA_AMBIGUOUS_COMMIT", "08S01", 2013);
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException ite) {
                        throw ite.getCause();
                    }
                }
        );
    }

    private static Account actorAccount(long id, String username, Role role) {
        return new Account(id, username, "QA " + username, role);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("Usage: QaUs023FullOracleIT <jdbcUrl> <user> <pass>");
            System.exit(2);
        }
        jdbcUrl = args[0];
        user = args[1];
        pass = args[2];

        Clock fixedClock = Clock.fixed(Instant.parse("2027-02-01T00:00:00Z"), ZoneOffset.UTC);
        AuthorizationService allowRole = new RoleBasedAuthorizationService(null);
        Account acct71 = actorAccount(71, "qa71", Role.ACCOUNTANT);
        Account acct72 = actorAccount(72, "qa72", Role.ACCOUNTANT);
        Account admin73 = actorAccount(73, "qa73", Role.ADMIN);
        Account res74 = actorAccount(74, "qa74", Role.RESIDENT);

        // 1. BLK-02 normalization matrix
        runCase("BLK02-01_iso_controls_rejected", () -> {
            assertThrowsIAE("AB\0CD", "internal NUL");
            assertThrowsIAE("AB\tCD", "internal tab");
            assertThrowsIAE("AB\nCD", "internal newline");
            assertThrowsIAE("AB\rCD", "internal CR");
            assertThrowsIAE("AB\u007FCD", "internal DEL");
            assertThrowsIAE("AB\u0080CD", "C1 U+0080");
            assertThrowsIAE("AB\u0085CD", "C1 U+0085");
            assertThrowsIAE("AB\u009FCD", "C1 U+009F");
            assertThrowsIAE("\0ABCD", "leading NUL");
            assertThrowsIAE("ABCD\u007F", "trailing DEL");
            assertThrowsIAE("ABCD\u0080", "trailing C1 U+0080");
            assertThrowsIAE("   ", "spaces only");
            assertThrowsIAE("", "empty");
        });

        runCase("BLK02-02_unicode_trim_and_preservation", () -> {
            assertEquals("000Ab  01", UtilityRecordRequest.normalizeInvoiceKey("\u00A0\u2003\u3000 000Ab  01 \u00A0"), "outer unicode trim + preserve internal/case/zeros");
            assertEquals("A", UtilityRecordRequest.normalizeInvoiceKey("A"), "1 cp");
            String cp50 = "a".repeat(50);
            assertEquals(cp50, UtilityRecordRequest.normalizeInvoiceKey(cp50), "50 ASCII cps");
            assertThrowsIAE("a".repeat(51), "51 ASCII cps");
            String emoji50 = "\uD83D\uDE00".repeat(50);
            assertEquals(emoji50, UtilityRecordRequest.normalizeInvoiceKey(emoji50), "50 supplementary emoji cps (100 UTF-16 units)");
            assertThrowsIAE("\uD83D\uDE00".repeat(51), "51 supplementary emoji cps");
        });

        // 2. Service-level happy path & immutable replay (Oracle #5 + U01/U02/U03/U13/U14)
        UtilityDAO dao = new UtilityDAO(QaUs023FullOracleIT::openConn);
        UtilityServiceImpl svc = new UtilityServiceImpl(dao, allowRole, fixedClock);
        UUID uuidA = UUID.randomUUID();
        UUID uuidB = UUID.randomUUID();
        UUID uuidC = UUID.randomUUID();
        String runTag = UUID.randomUUID().toString().substring(0, 6);
        String keyMixed = "QA-SV-" + runTag + "-000Ab-01";
        String keyLower = "QA-SV-" + runTag + "-000ab-01";
        long[] oblIdHolder = new long[1];

        runCase("ORA-05_create_confirm_immutable_replay_and_cross_actor", () -> {
            SessionContext.setCurrentUser(acct71);
            UtilityRecordRequest reqA = new UtilityRecordRequest(uuidA, UtilityProvider.PWR_DEMO, keyMixed, "H-DEMO", "2027-02", new BigDecimal("250000"));
            var rCreate = svc.recordObligation(reqA);
            assertEquals(UtilityResult.Status.SUCCESS, rCreate.status(), "create status");
            assertEquals(UtilityStatus.UNPAID, rCreate.payload().status(), "UNPAID");
            assertEquals(0L, rCreate.payload().version(), "v0");
            assertTrue(rCreate.payload().fullConfirmation().isEmpty(), "no confirm");
            oblIdHolder[0] = rCreate.payload().obligationId();

            // Distinct case key should succeed separately
            var rLower = svc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.PWR_DEMO, keyLower, "H-DEMO", "2027-02", new BigDecimal("250000")));
            assertEquals(UtilityResult.Status.SUCCESS, rLower.status(), "case-distinct key create");
            assertTrue(rLower.payload().obligationId() != oblIdHolder[0], "distinct obligation id");

            // Confirm full with UUID B -> PAID/v1
            var rConfirm = svc.confirmFullReceipt(new UtilityConfirmFullRequest(uuidB, oblIdHolder[0], 0L));
            assertEquals(UtilityResult.Status.SUCCESS, rConfirm.status(), "confirm status");
            assertEquals(UtilityStatus.PAID, rConfirm.payload().status(), "PAID");
            assertEquals(1L, rConfirm.payload().version(), "v1");
            assertTrue(rConfirm.payload().fullConfirmation().isPresent(), "has confirm");

            // Simulate session loss / fresh login of same actor 71
            SessionContext.clear();
            SessionContext.setCurrentUser(acct71);

            // Replay UUID A -> MUST return immutable UNPAID/v0 (NOT current PAID/v1!)
            var rReplayA = svc.recordObligation(reqA);
            assertEquals(UtilityResult.Status.SUCCESS, rReplayA.status(), "replay A status");
            assertEquals(UtilityStatus.UNPAID, rReplayA.payload().status(), "replay A must stay UNPAID");
            assertEquals(0L, rReplayA.payload().version(), "replay A must stay v0");
            assertTrue(rReplayA.payload().fullConfirmation().isEmpty(), "replay A must have empty confirm");

            // Different UUID C with same business key -> reconciles to current PAID/v1
            var rC = svc.recordObligation(new UtilityRecordRequest(uuidC, UtilityProvider.PWR_DEMO, keyMixed, "H-DEMO", "2027-02", new BigDecimal("250000")));
            assertEquals(UtilityResult.Status.SUCCESS, rC.status(), "UUID C status");
            assertEquals(UtilityStatus.PAID, rC.payload().status(), "UUID C must see current PAID");
            assertEquals(1L, rC.payload().version(), "UUID C must see v1");

            // Cross-actor replay of UUID A by actor 72 -> MUST NOT disclose receipt!
            SessionContext.setCurrentUser(acct72);
            var rCross = svc.recordObligation(reqA);
            assertEquals(UtilityResult.Status.CONFLICT, rCross.status(), "cross actor conflict");
            assertEquals(UtilityResult.ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH, rCross.conflictReason(), "cross actor reason");

            // Unauthorized role checks: ADMIN cannot create/confirm, RESIDENT cannot view
            SessionContext.setCurrentUser(admin73);
            boolean adminDenied = false;
            try { svc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.WATER_DEMO, "QA-ADM-1", "H-DEMO", "2027-02", new BigDecimal("1000"))); }
            catch (AccessDeniedException e) { adminDenied = true; }
            assertTrue(adminDenied, "ADMIN denied create");
            assertEquals(UtilityResult.Status.SUCCESS, svc.listByProviderPeriodHousehold(new UtilityFilter(null, null, "H-DEMO", null, 0, 20)).status(), "ADMIN allowed view");

            SessionContext.setCurrentUser(res74);
            boolean resDenied = false;
            try { svc.getObligation(oblIdHolder[0]); } catch (AccessDeniedException e) { resDenied = true; }
            assertTrue(resDenied, "RESIDENT denied view");
        });

        // 3. BLK-01 Deterministic REPEATABLE_READ concurrent snapshot probe
        runCase("BLK01_concurrent_snapshot_no_stale_confirmation", () -> {
            UUID uRec = UUID.randomUUID();
            UUID uConf = UUID.randomUUID();
            String kRace = "QA-SNAP-" + runTag;
            SessionContext.setCurrentUser(acct71);
            var created = svc.recordObligation(new UtilityRecordRequest(uRec, UtilityProvider.WATER_DEMO, kRace, "H-DEMO", "2027-02", new BigDecimal("123000")));
            assertEquals(UtilityResult.Status.SUCCESS, created.status(), "seed race obligation");
            long id = created.payload().obligationId();

            CountDownLatch tx1SnapshotTaken = new CountDownLatch(1);
            CountDownLatch tx2Committed = new CountDownLatch(1);
            ExecutorService pool = Executors.newSingleThreadExecutor();
            Future<UtilityObligationView> fTx1 = pool.submit(() -> dao.inTransaction(tx -> {
                // Establish REPEATABLE_READ snapshot seeing UNPAID/v0
                try (PreparedStatement ps = tx.connection().prepareStatement(
                        "SELECT status, version FROM utility_obligations WHERE obligation_id = ?")) {
                    ps.setLong(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        assertTrue(rs.next(), "row exists");
                        assertEquals("UNPAID", rs.getString(1), "initial snapshot UNPAID");
                    }
                }
                tx1SnapshotTaken.countDown();
                try {
                    assertTrue(tx2Committed.await(10, TimeUnit.SECONDS), "wait tx2 commit");
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                // Now locking read MUST see current PAID/v1 via FOR UPDATE + FOR SHARE (no stale snapshot!)
                Optional<UtilityObligationView> lockedByKey = tx.findByBusinessKeyForUpdate(UtilityProvider.WATER_DEMO, kRace);
                Optional<UtilityObligationView> lockedById = tx.findByIdForUpdate(id);
                assertTrue(lockedByKey.isPresent() && lockedById.isPresent(), "present");
                assertEquals(UtilityStatus.PAID, lockedByKey.get().status(), "key lock sees PAID");
                assertTrue(lockedByKey.get().fullConfirmation().isPresent(), "key lock FOR SHARE sees confirmation");
                assertEquals(UtilityStatus.PAID, lockedById.get().status(), "id lock sees PAID");
                assertTrue(lockedById.get().fullConfirmation().isPresent(), "id lock FOR SHARE sees confirmation");
                return lockedById.get();
            }, () -> true));

            assertTrue(tx1SnapshotTaken.await(10, TimeUnit.SECONDS), "tx1 snapshot ready");
            var confirmed = svc.confirmFullReceipt(new UtilityConfirmFullRequest(uConf, id, 0L));
            assertEquals(UtilityResult.Status.SUCCESS, confirmed.status(), "tx2 confirm success");
            tx2Committed.countDown();

            UtilityObligationView seenByTx1 = fTx1.get(10, TimeUnit.SECONDS);
            pool.shutdownNow();
            assertEquals(1L, seenByTx1.version(), "tx1 sees v1");
        });

        // 4. Oracle #1: Audit failure with successful rollback -> AUDIT_ERROR (0 rows persisted)
        runCase("ORA-01_audit_failure_clean_rollback_AUDIT_ERROR", () -> {
            SessionContext.setCurrentUser(acct71);
            UtilityServiceImpl auditFailSvc = new UtilityServiceImpl(dao, allowRole, fixedClock, (tx, entry) -> {
                throw new SQLException("QA_FORCED_AUDIT_FAILURE", "45000", 1644);
            });
            String key = "QA-ORA01-" + runTag;
            var res = auditFailSvc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.NET_DEMO, key, "H-DEMO", "2027-02", new BigDecimal("50000")));
            assertEquals(UtilityResult.Status.AUDIT_ERROR, res.status(), "must map to AUDIT_ERROR");
            // Verify zero rows committed
            var chk = svc.listByProviderPeriodHousehold(new UtilityFilter(UtilityProvider.NET_DEMO, "2027-02", "H-DEMO", null, 0, 50));
            assertTrue(chk.payload().items().stream().noneMatch(v -> key.equals(v.externalInvoiceNumber())), "no row persisted on audit failure");
        });

        // 5. Oracle #2: Rollback failure -> UNKNOWN (no false definitive rejection)
        runCase("ORA-02_rollback_failure_maps_UNKNOWN", () -> {
            SessionContext.setCurrentUser(acct71);
            AtomicBoolean failRb = new AtomicBoolean(true);
            UtilityDAO rbDao = new UtilityDAO(() -> wrapConnection(openConn(), failRb, null));
            UtilityServiceImpl rbSvc = new UtilityServiceImpl(rbDao, allowRole, fixedClock, (tx, entry) -> {
                throw new SQLException("QA_AUDIT_FAIL_WITH_BROKEN_RB");
            });
            var res = rbSvc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.NET_DEMO, "QA-ORA02-" + runTag, "H-DEMO", "2027-02", new BigDecimal("60000")));
            assertEquals(UtilityResult.Status.UNKNOWN, res.status(), "rollback failure MUST map to UNKNOWN");
        });

        // 6. Oracle #3: Ambiguous commit + afterAdmitCommitBeforeCommit hook -> UNKNOWN
        runCase("ORA-03_ambiguous_commit_and_hook_maps_UNKNOWN", () -> {
            SessionContext.setCurrentUser(acct71);
            AtomicBoolean hookClaim = new AtomicBoolean(false);
            AtomicBoolean hookBeforeAdmit = new AtomicBoolean(false);
            AtomicBoolean hookAfterAdmit = new AtomicBoolean(false);
            AtomicBoolean failCommit = new AtomicBoolean(true);
            UtilityTxHooks hooks = new UtilityTxHooks() {
                @Override public void afterPendingClaim() { hookClaim.set(true); }
                @Override public void beforeAdmitCommit() { hookBeforeAdmit.set(true); }
                @Override public void afterAdmitCommitBeforeCommit() { hookAfterAdmit.set(true); }
            };
            UtilityDAO ambDao = new UtilityDAO(() -> wrapConnection(openConn(), null, failCommit), hooks);
            UtilityServiceImpl ambSvc = new UtilityServiceImpl(ambDao, allowRole, fixedClock);
            var res = ambSvc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.NET_DEMO, "QA-ORA03-" + runTag, "H-DEMO", "2027-02", new BigDecimal("70000")));
            assertEquals(UtilityResult.Status.UNKNOWN, res.status(), "ambiguous commit MUST map to UNKNOWN");
            assertTrue(hookClaim.get(), "afterPendingClaim fired");
            assertTrue(hookBeforeAdmit.get(), "beforeAdmitCommit fired");
            assertTrue(hookAfterAdmit.get(), "afterAdmitCommitBeforeCommit fired");
        });

        // 7. Oracle #4: Commit admission rejection before commit -> AccessDeniedException & 0 rows committed
        runCase("ORA-04_admit_commit_denied_before_commit", () -> {
            SessionContext.setCurrentUser(acct71);
            String key = "QA-ORA04-" + runTag;
            UtilityTxHooks hooks = new UtilityTxHooks() {
                @Override public void beforeAdmitCommit() {
                    SessionContext.clear(); // revoke session right before admitCommit!
                }
            };
            UtilityDAO denyDao = new UtilityDAO(QaUs023FullOracleIT::openConn, hooks);
            UtilityServiceImpl denySvc = new UtilityServiceImpl(denyDao, allowRole, fixedClock);
            boolean denied = false;
            try {
                denySvc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.NET_DEMO, key, "H-DEMO", "2027-02", new BigDecimal("80000")));
            } catch (AccessDeniedException expected) {
                denied = true;
            }
            assertTrue(denied, "must throw AccessDeniedException on revoked session before commit");
            SessionContext.setCurrentUser(acct71);
            var chk = svc.listByProviderPeriodHousehold(new UtilityFilter(UtilityProvider.NET_DEMO, "2027-02", "H-DEMO", null, 0, 50));
            assertTrue(chk.payload().items().stream().noneMatch(v -> key.equals(v.externalInvoiceNumber())), "no row committed when admitCommit denied");
        });

        // 8. Oracle #6: Definitive retry rejection (same UUID, different payload) -> IDEMPOTENCY_PAYLOAD_MISMATCH
        runCase("ORA-06_same_uuid_different_payload_rejected", () -> {
            SessionContext.setCurrentUser(acct71);
            var res = svc.recordObligation(new UtilityRecordRequest(uuidA, UtilityProvider.PWR_DEMO, keyMixed, "H-DEMO", "2027-02", new BigDecimal("999999")));
            assertEquals(UtilityResult.Status.CONFLICT, res.status(), "tampered payload conflict");
            assertEquals(UtilityResult.ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH, res.conflictReason(), "IDEMPOTENCY_PAYLOAD_MISMATCH");
        });

        // 9. Duplicate confirmation race (U07/U18): 2 threads confirm same obligation -> 1 SUCCESS, 1 ALREADY_CONFIRMED
        runCase("U07_concurrent_confirm_race_single_winner", () -> {
            SessionContext.setCurrentUser(acct71);
            var c = svc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.WATER_DEMO, "QA-U07-" + runTag, "H-DEMO", "2027-02", new BigDecimal("42000")));
            long oid = c.payload().obligationId();
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            Future<UtilityResult<UtilityObligationView>> f1 = pool.submit(() -> { go.await(); return svc.confirmFullReceipt(new UtilityConfirmFullRequest(UUID.randomUUID(), oid, 0L)); });
            Future<UtilityResult<UtilityObligationView>> f2 = pool.submit(() -> { go.await(); return svc.confirmFullReceipt(new UtilityConfirmFullRequest(UUID.randomUUID(), oid, 0L)); });
            go.countDown();
            var r1 = f1.get(15, TimeUnit.SECONDS);
            var r2 = f2.get(15, TimeUnit.SECONDS);
            pool.shutdownNow();
            int okCount = (r1.status() == UtilityResult.Status.SUCCESS ? 1 : 0) + (r2.status() == UtilityResult.Status.SUCCESS ? 1 : 0);
            int alreadyCount = (r1.conflictReason() == UtilityResult.ConflictReason.ALREADY_CONFIRMED ? 1 : 0)
                    + (r2.conflictReason() == UtilityResult.ConflictReason.ALREADY_CONFIRMED ? 1 : 0);
            assertEquals(1, okCount, "exactly 1 winner");
            assertEquals(1, alreadyCount, "exactly 1 ALREADY_CONFIRMED");
        });

        // 10. Restricted user verify: SELECT/INSERT works, zero 1142 errors on search/get
        runCase("U01_read_and_search_restricted_ok", () -> {
            SessionContext.setCurrentUser(acct71);
            var page = svc.listByProviderPeriodHousehold(new UtilityFilter(null, "2027-02", "H-DEMO", null, 0, 50));
            assertEquals(UtilityResult.Status.SUCCESS, page.status(), "search success");
            assertTrue(page.payload().totalCount() >= 4, "expected >= 4 obligations");
        });

        // 11. Audit logs check (read-only count via root isn't done here; verify denied direct write via JDBC)
        runCase("D2_direct_audit_insert_denied_1142", () -> {
            try (Connection c = openConn(); PreparedStatement ps = c.prepareStatement("INSERT INTO audit_logs (action, entity_type) VALUES ('X','Y')")) {
                ps.executeUpdate();
                throw new AssertionError("Direct INSERT into audit_logs must be denied");
            } catch (SQLException e) {
                assertEquals(1142, e.getErrorCode(), "MySQL 1142 expected");
            }
        });

        // 12. Business-key collision with different payload -> PAYLOAD_MISMATCH
        runCase("U04_business_key_payload_mismatch", () -> {
            SessionContext.setCurrentUser(acct71);
            var res = svc.recordObligation(new UtilityRecordRequest(UUID.randomUUID(), UtilityProvider.PWR_DEMO, keyMixed, "H-DEMO", "2027-02", new BigDecimal("777777")));
            assertEquals(UtilityResult.Status.CONFLICT, res.status(), "conflict");
            assertEquals(UtilityResult.ConflictReason.PAYLOAD_MISMATCH, res.conflictReason(), "PAYLOAD_MISMATCH");
        });

        System.out.println("SUMMARY: PASS=" + passed + " FAIL=" + failed);
        if (failed > 0) System.exit(1);
    }
}
