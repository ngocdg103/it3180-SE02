package com.bluemoon.dao;

import com.bluemoon.models.UtilityFilter;
import com.bluemoon.services.AccessDeniedException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Focused deterministic unit tests for UtilityDAO Rev-5 transaction, uncertainty & pagination boundaries. */
class UtilityDAOTest {
    @Test
    void inTransactionRollsBackWhenAdmitCommitReturnsFalse() {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, false, 0));
        assertThrows(AccessDeniedException.class, () -> dao.inTransaction(tx -> "ok", () -> false));
        assertFalse(committed.get());
        assertTrue(rolledBack.get());
    }

    @Test
    void inTransactionThrowsUncertainCommitWhenRollbackFailsAfterAdmitDenied() {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, true, 0));
        assertThrows(UtilityDAO.UncertainCommitException.class, () -> dao.inTransaction(tx -> "ok", () -> false));
        assertFalse(committed.get());
    }

    @Test
    void inTransactionRollsBackWhenRollbackOnlyCalledAndThrowsUncertainIfRollbackFails() throws Exception {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, false, 0));
        String out = dao.inTransaction(tx -> { tx.rollbackOnly(); return "aborted"; }, () -> true);
        assertEquals("aborted", out);
        assertFalse(committed.get());
        assertTrue(rolledBack.get());

        var failRbDao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, true, 0));
        assertThrows(UtilityDAO.UncertainCommitException.class,
                () -> failRbDao.inTransaction(tx -> { tx.rollbackOnly(); return "aborted"; }, () -> true));
    }

    @Test
    void inTransactionThrowsUncertainCommitOnAmbiguousCommitOrFailureRollbackError() {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var commitFailDao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, true, false, 0));
        assertThrows(UtilityDAO.UncertainCommitException.class, () -> commitFailDao.inTransaction(tx -> "done", () -> true));

        var connLossRbFailDao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, true, 0));
        assertThrows(UtilityDAO.UncertainCommitException.class,
                () -> connLossRbFailDao.inTransaction(tx -> { throw new SQLException("connection reset"); }, () -> true));
    }

    @Test
    void searchPreservesActualTotalCountOnOutOfRangeEmptyPageAndVerifiedEmpty() throws Exception {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, false, 12L));
        var outOfRange = dao.search(new UtilityFilter(null, null, null, null, 5, 10));
        assertTrue(outOfRange.items().isEmpty());
        assertEquals(12L, outOfRange.totalCount());
        assertFalse(outOfRange.hasNext());

        var emptyDao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, false, 0L));
        var empty = emptyDao.search(new UtilityFilter(null, null, null, null, 0, 50));
        assertTrue(empty.items().isEmpty());
        assertEquals(0L, empty.totalCount());
        assertFalse(empty.hasNext());
    }

    @Test
    void hooksFireInOrderBeforeAndAfterAdmitCommit() throws Exception {
        var events = new java.util.ArrayList<String>();
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var hooks = new UtilityTxHooks() {
            @Override public void beforeAdmitCommit() { events.add("beforeAdmit"); }
            @Override public void afterAdmitCommitBeforeCommit() { events.add("afterAdmitBeforeCommit"); }
        };
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack, false, false, 0), hooks);
        dao.inTransaction(tx -> { events.add("work"); return "ok"; }, () -> { events.add("admit"); return true; });
        assertEquals(java.util.List.of("work", "beforeAdmit", "admit", "afterAdmitBeforeCommit"), events);
        assertTrue(committed.get());
    }

    private static Connection fakeConnection(AtomicBoolean committed, AtomicBoolean rolledBack,
                                             boolean failCommit, boolean failRollback, long countResult) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "setTransactionIsolation", "setAutoCommit", "setReadOnly", "close" -> null;
                    case "commit" -> {
                        if (failCommit) { throw new SQLException("commit reply lost"); }
                        committed.set(true);
                        yield null;
                    }
                    case "rollback" -> {
                        if (failRollback) { throw new SQLException("rollback failed"); }
                        rolledBack.set(true);
                        yield null;
                    }
                    case "prepareStatement" -> fakeCountStatement(countResult);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static PreparedStatement fakeCountStatement(long countResult) {
        return (PreparedStatement) Proxy.newProxyInstance(PreparedStatement.class.getClassLoader(),
                new Class<?>[] { PreparedStatement.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "setQueryTimeout", "setObject", "close" -> null;
                    case "executeQuery" -> (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(),
                            new Class<?>[] { ResultSet.class },
                            (p2, m2, a2) -> switch (m2.getName()) {
                                case "next" -> true;
                                case "getLong" -> countResult;
                                case "close" -> null;
                                default -> throw new UnsupportedOperationException(m2.getName());
                            });
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
