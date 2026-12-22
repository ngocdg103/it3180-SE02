package com.bluemoon.dao;

import com.bluemoon.services.AccessDeniedException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Focused unit tests for UtilityDAO transaction admission & rollback boundaries. */
class UtilityDAOTest {
    @Test
    void inTransactionRollsBackWhenAdmitCommitReturnsFalse() {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack));
        assertThrows(AccessDeniedException.class, () -> dao.inTransaction(tx -> "ok", () -> false));
        assertFalse(committed.get());
        assertTrue(rolledBack.get());
    }

    @Test
    void inTransactionRollsBackWhenRollbackOnlyCalled() throws Exception {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack));
        String out = dao.inTransaction(tx -> { tx.rollbackOnly(); return "aborted"; }, () -> true);
        assertEquals("aborted", out);
        assertFalse(committed.get());
        assertTrue(rolledBack.get());
    }

    @Test
    void inTransactionCommitsWhenAdmitCommitReturnsTrue() throws Exception {
        var committed = new AtomicBoolean(false);
        var rolledBack = new AtomicBoolean(false);
        var dao = new UtilityDAO(() -> fakeConnection(committed, rolledBack));
        String out = dao.inTransaction(tx -> "done", () -> true);
        assertEquals("done", out);
        assertTrue(committed.get());
        assertFalse(rolledBack.get());
    }

    private static Connection fakeConnection(AtomicBoolean committed, AtomicBoolean rolledBack) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "setTransactionIsolation", "setAutoCommit", "close" -> null;
                    case "commit" -> { committed.set(true); yield null; }
                    case "rollback" -> { rolledBack.set(true); yield null; }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
