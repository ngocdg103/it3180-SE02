package com.bluemoon.dao;

import com.bluemoon.services.AccessDeniedException;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleDAOTest {
    private static final class Wire {
        final List<String> events=new ArrayList<>();
        boolean loseCommit,failSetup;
        int timeout;
        Connection connection() {
            return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
                switch(m.getName()) {
                    case "setNetworkTimeout": timeout=(int)a[1];if(failSetup)throw new SQLException("setup");return null;
                    case "setTransactionIsolation":case "setAutoCommit":return null;
                    case "createStatement": return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Statement.class},(x,n,b)->n.getName().equals("execute")?true:null);
                    case "prepareStatement":return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{PreparedStatement.class},(x,n,b)->{
                        if(n.getName().equals("executeQuery")) {
                            AtomicBoolean first=new AtomicBoolean(true);
                            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{ResultSet.class},(y,k,d)->switch(k.getName()) {
                                case "next"->first.getAndSet(false);case "getBoolean"->true;default->null;
                            });
                        }return null;
                    });
                    case "commit":events.add("commit");if(loseCommit)throw new SQLException("lost reply","08007");return null;
                    case "rollback":events.add("rollback");return null;
                    case "abort":events.add("abort");return null;
                    case "close":events.add("close");return null;
                    default:throw new UnsupportedOperationException(m.getName());
                }
            });
        }
    }
    @Test void deniedAdmissionRollsBackWithoutCommittingAndReleasesConnection() {
        Wire w=new Wire();VehicleDAO dao=new VehicleDAO(w::connection,VehicleTxHooks.NOOP);
        assertThrows(AccessDeniedException.class,()->dao.inTransaction(tx->{tx.acquirePublicationFence();return "result";},()->false));
        assertEquals(List.of("rollback","close"),w.events);assertEquals(5000,w.timeout);
    }
    @Test void lostCommitReplyIsPropagatedAndAbortedNeverClaimedRolledBack() {
        Wire w=new Wire();w.loseCommit=true;VehicleDAO dao=new VehicleDAO(w::connection,VehicleTxHooks.NOOP);
        assertThrows(SQLException.class,()->dao.inTransaction(tx->{tx.acquirePublicationFence();return 1;},()->true));
        assertEquals(List.of("commit","abort","close"),w.events);
    }
    @Test void rollbackOnlyDoesNotEnterCommitAdmission() throws Exception {
        Wire w=new Wire();VehicleDAO dao=new VehicleDAO(w::connection,VehicleTxHooks.NOOP);
        assertEquals("refused",dao.inTransaction(tx->{tx.rollbackOnly();return "refused";},()->{fail("admission after refusal");return true;}));
        assertEquals(List.of("rollback","close"),w.events);
    }
    @Test void failedSetupStillClosesConnection() {
        Wire w=new Wire();w.failSetup=true;VehicleDAO dao=new VehicleDAO(w::connection,VehicleTxHooks.NOOP);
        assertThrows(SQLException.class,()->dao.inTransaction(tx->1,()->true));assertEquals(List.of("close"),w.events);
    }
    @Test void hooksBracketActualAdmissionAndCommitAndTxCannotEscape() throws Exception {
        Wire w=new Wire();AtomicReference<VehicleTx> saved=new AtomicReference<>();
        VehicleTxHooks hooks=new VehicleTxHooks(){
            public void afterFence(){w.events.add("fence");}
            public void beforeAdmitCommit(){w.events.add("before");}
            public void afterAdmitCommitBeforeCommit(){w.events.add("after");}
        };
        new VehicleDAO(w::connection,hooks).inTransaction(tx->{tx.acquirePublicationFence();saved.set(tx);return 1;},()->{w.events.add("admit");return true;});
        assertEquals(List.of("fence","before","admit","after","commit","close"),w.events);
        assertThrows(IllegalStateException.class,()->saved.get().connection());
    }
    @Test void unfencedReadFailsAndRuntimeFailureRollsBack() {
        Wire w=new Wire();VehicleDAO dao=new VehicleDAO(w::connection,VehicleTxHooks.NOOP);
        assertThrows(SQLException.class,()->dao.inTransaction(VehicleTx::listIssuedPeriodsLocking,()->true));
        assertEquals(List.of("rollback","close"),w.events);
    }
}
