package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure unit and JDBC-proxy fault-injection tests for {@link OwnedTestDatabaseHarness}
 * configuration, identifier, lock-key, partial-setup, and fail-closed guards.
 */
class OwnedTestDatabaseHarnessTest {
    private static final String SERVER_UUID = "11111111-2222-3333-4444-555555555555";
    private static final DatabaseConfig SAMPLE_CONFIG = sampleConfig();

    private static DatabaseConfig sampleConfig() {
        try {
            var base = DatabaseConfig.load();
            return base.withUrl("jdbc:mysql://localhost:33062/bk_cfg_unit_test?useSSL=false&serverTimezone=UTC")
                    .withAccount("unit_admin", "unit_pw");
        } catch (Exception e) {
            // Fallback via reflection if local config/db.properties is absent in unit-only environments.
            try {
                var ctor = DatabaseConfig.class.getDeclaredConstructor(String.class, String.class, String.class);
                ctor.setAccessible(true);
                return ctor.newInstance(
                        "jdbc:mysql://localhost:33062/bk_cfg_unit_test?useSSL=false&serverTimezone=UTC",
                        "unit_admin", "unit_pw");
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        }
    }

    @Test
    void configuredDatabaseValidationRejectsNonTestDemoProdAndInjectionNames() {
        for (String bad : List.of("", "bluemoon", "bluemoon_demo", "bluemoon_prod",
                "bluemoon_demo_test", "bluemoon_prod_test", "bm_PROD_test", "bm_DEMO_test",
                "a; DROP DATABASE x_test", "bad-dash_test", "bad name_test", "a".repeat(61) + "_test")) {
            assertThrows(SecurityException.class,
                    () -> OwnedTestDatabaseHarness.validateConfiguredDatabaseName(bad),
                    "Must reject configured DB: " + bad);
        }
        assertThrows(SecurityException.class, () -> OwnedTestDatabaseHarness.validateConfiguredDatabaseName(null));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateConfiguredDatabaseName("bluemoon_it_test"));
    }

    @Test
    void managedDatabaseValidationRejectsProtectedSharedDbAndUnsafeNames() {
        String shared = "bk_shared_suite_test";
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName(shared, shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName(shared, shared, true));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("bm_bk_src_no_suffix", shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("bm_bk_demo_123456_test", shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("bm_bk_prod_123456_test", shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("UPPER_test", shared, false));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateManagedDatabaseName(
                "bm_bk_src_a1b2c3d4e5f6_test", shared, false));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateManagedDatabaseName(
                "bm_bk_demo_a1b2c3d4e5f6_test", shared, true));
    }

    @Test
    void ownerClassValidationRejectsBlankOversizedAndJsonUnsafeNames() {
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass(null));
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass("   "));
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass("x".repeat(121)));
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass("com.bad\"quote"));
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass("com.bad;sql"));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateOwnerClass(BackupRestoreMySqlIT.class.getName()));
    }

    @Test
    void serverRootUrlStripsSchemaWhilePreservingQueryParametersAndLockNamesFitMysqlLimit() {
        assertEquals("jdbc:mysql://localhost:33062/?useSSL=false&allowPublicKeyRetrieval=true",
                OwnedTestDatabaseHarness.serverRootUrl(
                        "jdbc:mysql://localhost:33062/bk_cfg_unit_test?useSSL=false&allowPublicKeyRetrieval=true"));
        assertEquals("jdbc:mysql://127.0.0.1:33331/",
                OwnedTestDatabaseHarness.serverRootUrl("jdbc:mysql://127.0.0.1:33331/lead72_configured_test"));
        assertThrows(IllegalArgumentException.class,
                () -> OwnedTestDatabaseHarness.serverRootUrl("jdbc:postgresql://localhost:5432/db"));

        String dbLock = OwnedTestDatabaseHarness.databaseLockName("a".repeat(59) + "_test");
        String userLock = OwnedTestDatabaseHarness.userLockName("bm_bk_abcdef012345", "%");
        assertTrue(dbLock.length() <= 64, "MySQL GET_LOCK name must be <= 64 chars: " + dbLock.length());
        assertTrue(userLock.length() <= 64, "MySQL GET_LOCK name must be <= 64 chars: " + userLock.length());
        assertNotEquals(dbLock, OwnedTestDatabaseHarness.databaseLockName("other_db_test"));
    }

    @Test
    void failedBeforeOwnershipStampEmitsManualCleanupNoticeAndExecutesZeroDropDatabaseInFinally() throws Exception {
        List<String> executedSql = new ArrayList<>();
        var harness = OwnedTestDatabaseHarness.initialize(
                SAMPLE_CONFIG, "com.bluemoon.services.UnitMidwayStampFail",
                cfg -> proxyConnection(executedSql, false, true, false));

        String candidateDb = "bm_bk_unstamped_001122334455_test";
        try {
            assertThrows(SQLException.class, () -> harness.createOwnedDatabaseExact(
                    candidateDb, "MIDWAY", false,
                    dbName -> { throw new SQLException("injected failure after CREATE DATABASE before stamping"); }));
            assertFalse(harness.ownedDatabaseNames().contains(candidateDb));
            assertEquals(1, harness.manualCleanupNotices().size());
            assertEquals("DATABASE", harness.manualCleanupNotices().get(0).resourceType());
            assertEquals(candidateDb, harness.manualCleanupNotices().get(0).resourceName());
            assertThrows(SecurityException.class, () -> harness.dropOwnedDatabase(candidateDb));
        } finally {
            // Even in finally, cleanupOwnedResources() must fail closed and execute ZERO DROP DATABASE statements.
            harness.cleanupOwnedResources();
        }

        assertTrue(executedSql.stream().anyMatch(s -> s.startsWith("CREATE DATABASE `" + candidateDb + "`")));
        assertTrue(executedSql.stream().noneMatch(s -> s.toUpperCase().contains("DROP DATABASE")),
                "Must NEVER execute DROP DATABASE for an unstamped/unconfirmed DB: " + executedSql);
        assertEquals(1, harness.manualCleanupNotices().size(),
                "Manual cleanup notice must remain until resolved by an operator");
    }

    @Test
    void createDatabaseCollisionExecutesZeroDropDatabaseAndLeavesNoManualCleanupNotice() throws Exception {
        List<String> executedSql = new ArrayList<>();
        var harness = OwnedTestDatabaseHarness.initialize(
                SAMPLE_CONFIG, "com.bluemoon.services.UnitCollisionFail",
                cfg -> proxyConnection(executedSql, true, true, false));

        String existingDb = "bm_bk_existing_aabbccddeeff_test";
        try {
            assertThrows(SQLException.class, () -> harness.createOwnedDatabaseExact(
                    existingDb, "COLLISION", false, null));
            assertTrue(harness.ownedDatabaseNames().isEmpty());
            assertTrue(harness.manualCleanupNotices().isEmpty(),
                    "Failed CREATE collision did not create a DB and must not emit manual cleanup notice");
        } finally {
            harness.cleanupOwnedResources();
        }

        assertTrue(executedSql.stream().noneMatch(s -> s.toUpperCase().contains("DROP DATABASE")),
                "Must NEVER execute DROP DATABASE after CREATE collision: " + executedSql);
    }

    @Test
    void unavailableAdvisoryLockRefusesCreateAndExecutesZeroDdl() throws Exception {
        List<String> executedSql = new ArrayList<>();
        var harness = OwnedTestDatabaseHarness.initialize(
                SAMPLE_CONFIG, "com.bluemoon.services.UnitLockContended",
                cfg -> proxyConnection(executedSql, false, false, false));

        assertThrows(SecurityException.class, () -> harness.createOwnedDatabase("bm_bk_locked", "LOCKED"));
        assertTrue(executedSql.stream().noneMatch(s -> s.toUpperCase().contains("CREATE DATABASE")),
                "Must NEVER execute CREATE DATABASE when GET_LOCK fails: " + executedSql);
        assertTrue(executedSql.stream().noneMatch(s -> s.toUpperCase().contains("DROP DATABASE")),
                "Must NEVER execute DROP DATABASE when GET_LOCK fails: " + executedSql);
        assertEquals(1, harness.manualCleanupNotices().size());
    }

    @Test
    void singleConnectionEnforcedForVerificationAndDropDatabase() throws Exception {
        List<String> executedSql = new ArrayList<>();
        String[] sharedStored = new String[8];
        AtomicInteger openCount = new AtomicInteger();
        var harness = OwnedTestDatabaseHarness.initialize(
                SAMPLE_CONFIG, "com.bluemoon.services.UnitSingleConnDrop",
                cfg -> {
                    openCount.incrementAndGet();
                    return proxyConnection(executedSql, false, true, true, sharedStored);
                });

        // One connection opened during initialize.
        assertEquals(1, openCount.get());
        String db = harness.createOwnedDatabaseExact("bm_bk_singleconn_test", "SINGLE", false, null);
        // One connection opened for CREATE + stamp + confirm.
        assertEquals(2, openCount.get());

        executedSql.clear();
        int beforeDropConnections = openCount.get();
        harness.dropOwnedDatabase(db);
        // Exactly ONE connection opened for lock + pre-flight check + FOR SHARE boundary re-check + DROP DATABASE.
        assertEquals(beforeDropConnections + 1, openCount.get(),
                "Verification and DROP DATABASE must execute on ONE single locked connection");
        int forShareIdx = -1;
        int dropIdx = -1;
        for (int i = 0; i < executedSql.size(); i++) {
            String upper = executedSql.get(i).toUpperCase();
            if (upper.contains("FOR SHARE")) { forShareIdx = i; }
            if (upper.startsWith("DROP DATABASE `BM_BK_SINGLECONN_TEST`")) { dropIdx = i; }
        }
        assertTrue(forShareIdx >= 0 && dropIdx == forShareIdx + 1,
                "DROP DATABASE must immediately follow FOR SHARE verification on the same connection: " + executedSql);
    }

    @Test
    void raceBetweenPreflightAndDestructiveBoundaryRefusesDropDatabase() throws Exception {
        List<String> executedSql = new ArrayList<>();
        String[] sharedStored = new String[8];
        var harness = OwnedTestDatabaseHarness.initialize(
                SAMPLE_CONFIG, "com.bluemoon.services.UnitBoundaryRace",
                cfg -> proxyConnection(executedSql, false, true, true, sharedStored));

        String db = harness.createOwnedDatabaseExact("bm_bk_raceunit_test", "RACE", false, null);
        executedSql.clear();

        assertThrows(SecurityException.class, () -> harness.dropOwnedDatabaseWithHook(db, name -> {
            // Simulate another actor replacing ownership token after pre-flight check passes.
            sharedStored[3] = "f".repeat(64);
        }));
        assertTrue(executedSql.stream().noneMatch(s -> s.toUpperCase().contains("DROP DATABASE")),
                "Must NEVER execute DROP DATABASE when boundary re-verification detects replacement: " + executedSql);
        assertEquals(1, harness.manualCleanupNotices().size());
    }

    private static Connection proxyConnection(List<String> executedSql, boolean failCreateDatabase,
                                              boolean grantAdvisoryLock, boolean allowOwnershipReadback) {
        return proxyConnection(executedSql, failCreateDatabase, grantAdvisoryLock, allowOwnershipReadback, new String[8]);
    }

    private static Connection proxyConnection(List<String> executedSql, boolean failCreateDatabase,
                                              boolean grantAdvisoryLock, boolean allowOwnershipReadback,
                                              String[] stored) {
        AtomicBoolean autoCommit = new AtomicBoolean(true);
        AtomicBoolean closed = new AtomicBoolean(false);

        DatabaseMetaData meta = (DatabaseMetaData) Proxy.newProxyInstance(
                DatabaseMetaData.class.getClassLoader(),
                new Class<?>[] {DatabaseMetaData.class},
                (p, m, args) -> "getDatabaseMajorVersion".equals(m.getName()) ? 8 : defaultValue(m.getReturnType()));

        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMetaData" -> meta;
                    case "getCatalog" -> "bk_cfg_unit_test";
                    case "getAutoCommit" -> autoCommit.get();
                    case "setAutoCommit" -> { autoCommit.set((Boolean) args[0]); yield null; }
                    case "rollback", "commit" -> null;
                    case "isClosed" -> closed.get();
                    case "close" -> { closed.set(true); yield null; }
                    case "createStatement" -> proxyStatement(executedSql, failCreateDatabase, allowOwnershipReadback, stored);
                    case "prepareStatement" -> proxyPreparedStatement(executedSql, grantAdvisoryLock, allowOwnershipReadback, stored, (String) args[0]);
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Statement proxyStatement(List<String> executedSql, boolean failCreateDatabase,
                                            boolean allowOwnershipReadback, String[] stored) {
        return (Statement) Proxy.newProxyInstance(
                Statement.class.getClassLoader(),
                new Class<?>[] {Statement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "execute" -> {
                        String sql = (String) args[0];
                        executedSql.add(sql);
                        if (failCreateDatabase && sql.startsWith("CREATE DATABASE")) {
                            throw new SQLException("Can't create database; database exists", "HY000", 1007);
                        }
                        yield true;
                    }
                    case "executeQuery" -> {
                        String sql = (String) args[0];
                        executedSql.add(sql);
                        if (sql.contains("@@server_uuid")) {
                            yield singleRowResultSet(List.of(SERVER_UUID));
                        }
                        if (allowOwnershipReadback && sql.contains(OwnedTestDatabaseHarness.OWNERSHIP_TABLE)) {
                            yield singleRowResultSet(List.of(1, stored[1], stored[2], stored[3], stored[4], stored[5], stored[6], stored[7]));
                        }
                        yield emptyResultSet();
                    }
                    case "close" -> null;
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static PreparedStatement proxyPreparedStatement(List<String> executedSql, boolean grantAdvisoryLock,
                                                            boolean allowOwnershipReadback, String[] stored, String sql) {
        Object[] params = new Object[10];
        return (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[] {PreparedStatement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "setString" -> { params[(Integer) args[0]] = args[1]; yield null; }
                    case "executeUpdate" -> {
                        executedSql.add(sql);
                        if (sql.startsWith("INSERT INTO")) {
                            stored[0] = "1";
                            stored[1] = (String) params[1];
                            stored[2] = (String) params[2];
                            stored[3] = (String) params[3];
                            stored[4] = (String) params[4];
                            stored[5] = (String) params[5];
                            stored[6] = (String) params[6];
                            stored[7] = (String) params[7];
                            yield 1;
                        }
                        if (sql.startsWith("DELETE FROM")) {
                            yield 1;
                        }
                        if (sql.startsWith("UPDATE")) {
                            stored[1] = (String) params[1];
                            yield 1;
                        }
                        yield 1;
                    }
                    case "executeQuery" -> {
                        executedSql.add(sql);
                        if (sql.contains("GET_LOCK")) {
                            yield singleRowResultSet(List.of(grantAdvisoryLock ? 1 : 0));
                        }
                        if (sql.contains("IS_USED_LOCK") || sql.contains("RELEASE_LOCK")) {
                            yield singleRowResultSet(List.of(1));
                        }
                        if (sql.contains("information_schema.TABLES")) {
                            yield singleRowResultSet(List.of(allowOwnershipReadback && stored[1] != null ? 1 : 0));
                        }
                        yield emptyResultSet();
                    }
                    case "close" -> null;
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static ResultSet singleRowResultSet(List<Object> values) {
        AtomicInteger cursor = new AtomicInteger(0);
        return (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[] {ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> cursor.getAndIncrement() == 0;
                    case "getInt" -> ((Number) values.get((Integer) args[0] - 1)).intValue();
                    case "getString" -> String.valueOf(values.get((Integer) args[0] - 1));
                    case "close" -> null;
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static ResultSet emptyResultSet() {
        return (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[] {ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> false;
                    case "close" -> null;
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) { return false; }
        if (type == int.class) { return 0; }
        if (type == long.class) { return 0L; }
        return null;
    }
}
