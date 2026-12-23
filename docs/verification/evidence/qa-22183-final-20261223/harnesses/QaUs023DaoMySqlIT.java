import com.bluemoon.dao.UtilityDAO;
import com.bluemoon.dao.UtilityMutationReceipt;
import com.bluemoon.models.UtilityFilter;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityPage;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityStatus;
import com.bluemoon.services.AccessDeniedException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Independent QA integration runner exercising PR #128 UtilityDAO directly
 * against live WSL2 MySQL 8.0.46 / 8.4.0 using restricted desktop credentials.
 */
public final class QaUs023DaoMySqlIT {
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

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("Usage: QaUs023DaoMySqlIT <jdbcUrl> <user> <pass>");
            System.exit(2);
        }
        jdbcUrl = args[0];
        user = args[1];
        pass = args[2];

        UtilityDAO dao = new UtilityDAO(QaUs023DaoMySqlIT::openConn);
        Instant now = Instant.parse("2027-01-01T00:00:00Z");
        String sha = "c".repeat(64);
        UUID uuidA = UUID.randomUUID();
        UUID uuidB = UUID.randomUUID();
        UUID uuidC = UUID.randomUUID();
        AtomicReference<Long> oblIdRef = new AtomicReference<>();
        AtomicReference<Long> confIdRef = new AtomicReference<>();

        runCase("DAO-01_verified_empty_search", () -> {
            UtilityPage<UtilityObligationView> page = dao.search(
                    new UtilityFilter(UtilityProvider.NET_DEMO, "2099-01", null, null, 0, 10));
            assertEquals(0L, page.totalCount(), "totalCount");
            assertEquals(0, page.items().size(), "items");
            assertTrue(!page.hasNext(), "hasNext");
        });

        runCase("DAO-02_record_obligation_and_complete_ledger_uuidA", () -> {
            UtilityObligationView v = dao.inTransaction(tx -> {
                assertTrue(tx.claimOrLoadRequest(uuidA, "RECORD_OBLIGATION", 2L, 1, sha).isEmpty(), "first claim empty");
                Optional<String> apt = tx.lockHouseholdApartmentSnapshot("H-DEMO");
                assertEquals(Optional.of("P0101"), apt, "snapshot");
                UtilityObligationView inserted = tx.insertObligation(
                        UtilityProvider.NET_DEMO, " 000Ab-DAO ".trim(), "H-DEMO", apt.get(),
                        "2027-02", new BigDecimal("250000.00"), 2L, now);
                tx.completeRequest(uuidA, inserted.obligationId(), null, UtilityStatus.UNPAID, 0L);
                return inserted;
            }, () -> true);
            oblIdRef.set(v.obligationId());
            assertEquals(UtilityStatus.UNPAID, v.status(), "status");
            assertEquals(0L, v.version(), "version");
            assertEquals("P0101", v.entryApartmentCode(), "entryApt");
        });

        runCase("DAO-03_binary_case_sensitive_lookup", () -> {
            dao.inTransaction(tx -> {
                assertTrue(tx.findByBusinessKeyForUpdate(UtilityProvider.NET_DEMO, "000Ab-DAO").isPresent(), "exact match");
                assertTrue(tx.findByBusinessKeyForUpdate(UtilityProvider.NET_DEMO, "000ab-dao").isEmpty(), "case-diff miss");
                return null;
            }, () -> true);
        });

        runCase("DAO-04_confirm_full_and_complete_uuidB", () -> {
            long oblId = oblIdRef.get();
            UtilityObligationView paid = dao.inTransaction(tx -> {
                assertTrue(tx.claimOrLoadRequest(uuidB, "CONFIRM_FULL", 2L, 1, sha).isEmpty(), "claim B");
                UtilityObligationView cur = tx.findByIdForUpdate(oblId).orElseThrow();
                assertEquals(UtilityStatus.UNPAID, cur.status(), "must be UNPAID");
                UtilityObligationView after = tx.insertFullConfirmation(oblId, cur.version(), cur.amount(), 2L, now);
                long confId = after.fullConfirmation().orElseThrow().confirmationId();
                confIdRef.set(confId);
                tx.completeRequest(uuidB, oblId, confId, UtilityStatus.PAID, after.version());
                return after;
            }, () -> true);
            assertEquals(UtilityStatus.PAID, paid.status(), "status");
            assertEquals(1L, paid.version(), "version");
            assertEquals(new BigDecimal("250000.00"), paid.fullConfirmation().orElseThrow().confirmedAmount(), "confirmedAmount");
        });

        runCase("DAO-05_oracle5_durable_replay_uuidA_unpaid_v0_and_uuidB_paid_v1", () -> {
            // Fresh connection simulates UI/session loss
            UtilityObligationView replayA = dao.inTransaction(tx -> {
                UtilityMutationReceipt r = tx.claimOrLoadRequest(uuidA, "RECORD_OBLIGATION", 2L, 1, sha).orElseThrow();
                assertEquals("COMPLETED", r.state(), "state A");
                return tx.loadImmutableResult(r);
            }, () -> true);
            assertEquals(UtilityStatus.UNPAID, replayA.status(), "UUID A must replay UNPAID");
            assertEquals(0L, replayA.version(), "UUID A must replay v0");
            assertTrue(replayA.fullConfirmation().isEmpty(), "UUID A must replay empty confirmation");

            UtilityObligationView replayB = dao.inTransaction(tx -> {
                UtilityMutationReceipt r = tx.claimOrLoadRequest(uuidB, "CONFIRM_FULL", 2L, 1, sha).orElseThrow();
                return tx.loadImmutableResult(r);
            }, () -> true);
            assertEquals(UtilityStatus.PAID, replayB.status(), "UUID B must replay PAID");
            assertEquals(1L, replayB.version(), "UUID B must replay v1");
            assertEquals(confIdRef.get(), replayB.fullConfirmation().orElseThrow().confirmationId(), "UUID B confId");
        });

        runCase("DAO-06_d1_record_obligation_reconciling_paid_uuidC", () -> {
            long oblId = oblIdRef.get();
            long confId = confIdRef.get();
            UtilityObligationView recPaid = dao.inTransaction(tx -> {
                assertTrue(tx.claimOrLoadRequest(uuidC, "RECORD_OBLIGATION", 2L, 1, sha).isEmpty(), "claim C");
                tx.completeRequest(uuidC, oblId, confId, UtilityStatus.PAID, 1L);
                UtilityMutationReceipt r = new UtilityMutationReceipt(
                        uuidC, "RECORD_OBLIGATION", 2L, 1, sha, "COMPLETED", oblId, confId, UtilityStatus.PAID, 1L);
                return tx.loadImmutableResult(r);
            }, () -> true);
            assertEquals(UtilityStatus.PAID, recPaid.status(), "UUID C status");
            assertEquals(confId, recPaid.fullConfirmation().orElseThrow().confirmationId(), "UUID C confId");
        });

        runCase("DAO-07_pagination_order_and_out_of_range_totalCount", () -> {
            UtilityPage<UtilityObligationView> all = dao.search(new UtilityFilter(null, null, null, null, 0, 5));
            assertTrue(all.totalCount() >= 10, "expected >=10 seeded rows");
            assertEquals(5, all.items().size(), "slice size");
            assertTrue(all.hasNext(), "hasNext");
            // Check ordering: period DESC
            for (int i = 1; i < all.items().size(); i++) {
                assertTrue(all.items().get(i - 1).period().compareTo(all.items().get(i).period()) >= 0, "period DESC");
            }
            UtilityPage<UtilityObligationView> oor = dao.search(new UtilityFilter(null, null, null, null, 99, 50));
            assertEquals(all.totalCount(), oor.totalCount(), "OOR preserves totalCount");
            assertEquals(0, oor.items().size(), "OOR empty items");
            assertTrue(!oor.hasNext(), "OOR hasNext=false");
        });

        runCase("DAO-08_oracle1_audit_work_failure_rolls_back_all", () -> {
            UUID uFail = UUID.randomUUID();
            boolean threw = false;
            try {
                dao.inTransaction(tx -> {
                    tx.claimOrLoadRequest(uFail, "RECORD_OBLIGATION", 2L, 1, sha);
                    tx.insertObligation(UtilityProvider.NET_DEMO, "ROLLBACK-INV-1", "H-DEMO", "P0101",
                            "2027-03", new BigDecimal("123000.00"), 2L, now);
                    throw new SQLException("SIMULATED_AUDIT_FAILURE");
                }, () -> true);
            } catch (SQLException expected) {
                threw = true;
            }
            assertTrue(threw, "expected SQLException");
            try (Connection c = openConn();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT (SELECT COUNT(*) FROM utility_mutation_requests WHERE request_id=?) + "
                         + "(SELECT COUNT(*) FROM utility_obligations WHERE external_invoice_key='ROLLBACK-INV-1')")) {
                ps.setString(1, uFail.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertEquals(0, rs.getInt(1), "0 rows committed on rollback");
                }
            }
        });

        runCase("DAO-09_oracle4_admitCommit_false_rolls_back_and_denies", () -> {
            UUID uDeny = UUID.randomUUID();
            boolean denied = false;
            try {
                dao.inTransaction(tx -> {
                    tx.claimOrLoadRequest(uDeny, "RECORD_OBLIGATION", 2L, 1, sha);
                    return "should-not-commit";
                }, () -> false);
            } catch (AccessDeniedException expected) {
                denied = true;
            }
            assertTrue(denied, "expected AccessDeniedException");
            try (Connection c = openConn();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT COUNT(*) FROM utility_mutation_requests WHERE request_id=?")) {
                ps.setString(1, uDeny.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    assertEquals(0, rs.getInt(1), "0 rows committed when admitCommit=false");
                }
            }
        });

        runCase("DAO-10_oracle2_rollback_failure_attaches_suppressed", () -> {
            AtomicBoolean rbCalled = new AtomicBoolean(false);
            UtilityDAO proxyDao = new UtilityDAO(() -> fakeConn(new SQLException("ROLLBACK_BROKEN"), null, rbCalled));
            SQLException caught = null;
            try {
                proxyDao.inTransaction(tx -> { throw new SQLException("WORK_FAILED"); }, () -> true);
            } catch (SQLException ex) {
                caught = ex;
            }
            assertTrue(caught != null && rbCalled.get(), "rollback invoked");
            assertEquals("WORK_FAILED", caught.getMessage(), "primary exception");
            assertEquals(1, caught.getSuppressed().length, "suppressed rollback exception");
        });

        runCase("DAO-11_oracle3_ambiguous_commit_failure_propagates", () -> {
            AtomicBoolean rbCalled = new AtomicBoolean(false);
            UtilityDAO proxyDao = new UtilityDAO(() -> fakeConn(null, new SQLException("CONN_DROP_ON_COMMIT"), rbCalled));
            SQLException caught = null;
            try {
                proxyDao.inTransaction(tx -> "ok", () -> true);
            } catch (SQLException ex) {
                caught = ex;
            }
            assertTrue(caught != null, "commit exception propagated");
            assertEquals("CONN_DROP_ON_COMMIT", caught.getMessage(), "commit error msg");
        });

        runCase("DAO-12_concurrent_claimOrLoadRequest_and_confirmFull", () -> {
            UUID uRace = UUID.randomUUID();
            UtilityObligationView target = dao.inTransaction(tx -> {
                String key = "CONC-DAO-" + UUID.randomUUID().toString().substring(0, 8);
                return tx.insertObligation(UtilityProvider.NET_DEMO, key, "H-DEMO", "P0101",
                        "2027-04", new BigDecimal("500000.00"), 2L, now);
            }, () -> true);

            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> futs = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final int idx = i;
                futs.add(pool.submit(() -> {
                    ready.countDown();
                    go.await(5, TimeUnit.SECONDS);
                    try {
                        return dao.inTransaction(tx -> {
                            // Different UUIDs racing same obligation confirm
                            UUID req = UUID.randomUUID();
                            tx.claimOrLoadRequest(req, "CONFIRM_FULL", 2L, 1, sha);
                            UtilityObligationView cur = tx.findByIdForUpdate(target.obligationId()).orElseThrow();
                            if (cur.status() == UtilityStatus.PAID) {
                                tx.rollbackOnly();
                                return "ALREADY_PAID";
                            }
                            UtilityObligationView p = tx.insertFullConfirmation(
                                    target.obligationId(), cur.version(), cur.amount(), 2L, now);
                            tx.completeRequest(req, target.obligationId(),
                                    p.fullConfirmation().orElseThrow().confirmationId(), UtilityStatus.PAID, p.version());
                            return "CONFIRMED";
                        }, () -> true);
                    } catch (SQLException ex) {
                        return "SQL:" + ex.getErrorCode();
                    }
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();
            List<String> outcomes = new ArrayList<>();
            for (Future<String> f : futs) outcomes.add(f.get(15, TimeUnit.SECONDS));
            pool.shutdownNow();
            outcomes.sort(String::compareTo);
            assertEquals(List.of("ALREADY_PAID", "CONFIRMED"), outcomes, "exactly 1 confirm wins");

            // Also verify concurrent duplicate claimOrLoadRequest waits & returns 1 empty + 1 receipt
            UUID uWait = uRace;
            ExecutorService pool2 = Executors.newFixedThreadPool(2);
            CountDownLatch r2 = new CountDownLatch(2);
            CountDownLatch g2 = new CountDownLatch(1);
            List<Future<Boolean>> f2 = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                f2.add(pool2.submit(() -> {
                    r2.countDown();
                    g2.await(5, TimeUnit.SECONDS);
                    return dao.inTransaction(tx -> {
                        Optional<UtilityMutationReceipt> r = tx.claimOrLoadRequest(uWait, "RECORD_OBLIGATION", 2L, 1, sha);
                        return r.isEmpty();
                    }, () -> true);
                }));
            }
            r2.await(5, TimeUnit.SECONDS);
            g2.countDown();
            List<Boolean> claimOut = List.of(f2.get(0).get(15, TimeUnit.SECONDS), f2.get(1).get(15, TimeUnit.SECONDS));
            pool2.shutdownNow();
            long empties = claimOut.stream().filter(b -> b).count();
            long loaded = claimOut.stream().filter(b -> !b).count();
            assertEquals(1L, empties, "1 winner claim");
            assertEquals(1L, loaded, "1 duplicate loader");
        });

        System.out.println("SUMMARY PASS=" + passed + " FAIL=" + failed);
        if (failed > 0) System.exit(1);
    }

    private static Connection fakeConn(SQLException rollbackEx, SQLException commitEx, AtomicBoolean rbCalled) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, a) -> switch (method.getName()) {
                    case "setTransactionIsolation", "setAutoCommit", "close" -> null;
                    case "commit" -> {
                        if (commitEx != null) throw commitEx;
                        yield null;
                    }
                    case "rollback" -> {
                        rbCalled.set(true);
                        if (rollbackEx != null) throw rollbackEx;
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
