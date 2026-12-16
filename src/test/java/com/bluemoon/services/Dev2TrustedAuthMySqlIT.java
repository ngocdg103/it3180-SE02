package com.bluemoon.services;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.TrustedAuthHttpClient;
import com.bluemoon.auth.TrustedAuthHttpServer;
import com.bluemoon.auth.TrustedAuthRepository;
import com.bluemoon.auth.TrustedAuthWire;
import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.AccountRepository.State;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.Permission;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.mindrot.jbcrypt.BCrypt;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real MySQL 8.x + verified HTTPS integration tests for Dev-3 trusted Auth backend (contract #90).
 * Uses the production MySqlTrustedAuthRepository and scoped core principal against real {@code users} (with US-013
 * version trigger), {@code audit_logs} (US-019 append-only), and a test-scoped {@code core_sessions}
 * table, without modifying Dev-2 DAO/migration files.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
class Dev2TrustedAuthMySqlIT {
    private static DatabaseConnection connections;
    private static SSLContext testSsl;

    @BeforeAll
    static void setup(@TempDir Path tempDir) throws Exception {
        connections = new DatabaseConnection(DatabaseConfig.load());
        try (Connection c = connections.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Refusing non-_test catalog: " + c.getCatalog());
            assertEquals(8, c.getMetaData().getDatabaseMajorVersion());
        }
        testSsl = TrustedAuthBackendAndRemoteTest.createLoopbackSslContext(tempDir);
    }

    @BeforeEach
    void resetDatabase() throws Exception {
        SessionContext.clear();
        sql("SET FOREIGN_KEY_CHECKS=0;"
                + "DROP TABLE IF EXISTS core_sessions;"
                + "DROP TABLE IF EXISTS audit_logs;"
                + "DROP TABLE IF EXISTS users;"
                + "SET FOREIGN_KEY_CHECKS=1");
        applySql("database/schema.sql");
        applySql("database/migrations/us013_account_version.sql");
        applySql("database/migrations/us019_audit_log.sql");
        applySql("database/migrations/us013_core_sessions.sql");

        insertUser(1L, "admin01", "Nguyen Van Admin", Role.ADMIN, "Admin@123");
        insertUser(2L, "ketoan01", "Tran Thi KeToan", Role.ACCOUNTANT, "Acc@12345");
        insertUser(3L, "cudan01", "Le Van CuDan", Role.RESIDENT, "Res@12345");
    }

    @AfterEach
    void cleanSession() {
        SessionContext.clear();
    }

    @Test
    void endToEndHttpsWithMySqlVersionTriggerRedactedAuditPerProcessSignOutAndExportStamp() throws Exception {
        var repo = new com.bluemoon.dao.MySqlTrustedAuthRepository(com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE")::open);
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());

        try (var server = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), testSsl, backend)) {
            server.start();
            var client = new TrustedAuthHttpClient(URI.create("https://127.0.0.1:" + server.port()), testSsl);
            var auth = new RemoteAuthenticationService(client);
            var accountSvc = new RemotePersonalAccountService(client, auth);

            // Second desktop process logged in as admin01
            var process2 = backend.login("admin01", "Admin@123");
            assertTrue(process2.authResult().isSuccess());
            String oldStamp = backend.authorizeExportScope(process2.bearerToken()).authority().credentialStamp();

            // First desktop process logs in via RemoteAuthenticationService over HTTPS
            assertTrue(auth.login("admin01", "Admin@123").isSuccess());
            String process1Hash = TrustedAuthWire.sha256Hex(auth.captureActiveSession().bearerToken());

            // Read authoritative profile version after login (us013_account_version trigger increments on login UPDATE)
            PersonalAccountResult initialView = accountSvc.view();
            assertEquals(Status.SUCCESS, initialView.status());
            long v0 = initialView.profile().version();
            assertEquals(v0, queryVersion(1L));

            // Update name: US-013 trigger increments version by EXACTLY 1 (v0 -> v0 + 1), audit redacted with server actor
            PersonalAccountResult renamed = accountSvc.updateName(v0, "Pham Hoang Nam");
            assertEquals(Status.SUCCESS, renamed.status());
            assertEquals(v0 + 1, renamed.profile().version());
            assertEquals(v0 + 1, queryVersion(1L));

            // Change password: trigger increments version by EXACTLY 1 (v0 + 1 -> v0 + 2), initiating core session revoked atomically
            PersonalAccountResult changed = accountSvc.changePassword(
                    new PasswordChangeForm(v0 + 1, "Admin@123", "NewAdmin@789", "NewAdmin@789"));
            assertEquals(Status.SIGNED_OUT, changed.status());
            assertTrue(SessionContext.getCurrentUser().isEmpty());
            assertEquals(v0 + 2, queryVersion(1L), "US-013 version trigger must increment exactly once (no double increment)");
            assertFalse(isCoreSessionActive(process1Hash), "Initiating core session must be revoked on same tx");
            assertTrue(isCoreSessionActive(TrustedAuthWire.sha256Hex(process2.bearerToken())),
                    "Second desktop process core session must survive per US-013");

            // Export credential stamp changed immediately at password commit
            String newStamp = backend.authorizeExportScope(process2.bearerToken()).authority().credentialStamp();
            assertNotEquals(oldStamp, newStamp);

            // Old password rejected, new password accepted
            assertEquals(AuthStatus.INVALID_CREDENTIALS, auth.login("admin01", "Admin@123").status());
            assertTrue(auth.login("admin01", "NewAdmin@789").isSuccess());

            // Verify real audit_logs rows on MySQL 8: redacted ho_ten, zero password/hash/bearer leaked
            var auditPage = new AuditLogDAO(connections).search("admin01", null, null, 1, 20);
            assertEquals(2L, auditPage.total());
            var actions = auditPage.items().stream().map(AuditEntry::action).toList();
            assertTrue(actions.contains(AuditAction.ACCOUNT_PROFILE_UPDATE));
            assertTrue(actions.contains(AuditAction.ACCOUNT_PASSWORD_CHANGE));
            for (AuditEntry entry : auditPage.items()) {
                assertEquals(1L, entry.actorUserId());
                assertEquals("admin01", entry.actorUsername());
                assertEquals(Role.ADMIN, entry.actorRole());
                String combined = String.valueOf(entry.beforeData()) + String.valueOf(entry.afterData());
                assertFalse(combined.contains("Admin@123"));
                assertFalse(combined.contains("NewAdmin@789"));
                assertFalse(combined.contains("Pham Hoang Nam"));
                assertFalse(combined.contains("$2a$"));
            }
        }
    }

    @Test
    void auditFailureRollsBackPasswordHashVersionAndCoreSessionOnSameConnection() throws Exception {
        var repo = new com.bluemoon.dao.MySqlTrustedAuthRepository(com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE")::open);
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());

        var login = backend.login("ketoan01", "Acc@12345");
        assertTrue(login.authResult().isSuccess());
        String tokenHash = TrustedAuthWire.sha256Hex(login.bearerToken());
        long beforeVersion = backend.viewOwnAccount(login.bearerToken()).profile().version();
        String beforeHash = queryPasswordHash(2L);

        // Simulate audit insert failure on the SAME source DB connection -> must roll back everything
        sql("CREATE TRIGGER dev2_reject_audit BEFORE INSERT ON audit_logs FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST audit refused'");
        assertEquals(Status.SYSTEM_ERROR, backend.changeOwnPassword(
                login.bearerToken(), beforeVersion, "Acc@12345", "NewAcc@789", "NewAcc@789").status());

        assertEquals(beforeVersion, queryVersion(2L));
        assertEquals(beforeHash, queryPasswordHash(2L));
        assertTrue(isCoreSessionActive(tokenHash), "Core session must remain active after rolled-back password change");
        assertEquals(0L, new AuditLogDAO(connections).search("ketoan01", null, null, 1, 10).total());
    }

    @Test
    void concurrentSameVersionMutationsSerializeUnderInnoDbForUpdateWithSingleWinner() throws Exception {
        var repo = new com.bluemoon.dao.MySqlTrustedAuthRepository(com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE")::open);
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());
        var login1 = backend.login("cudan01", "Res@12345");
        var login2 = backend.login("cudan01", "Res@12345");
        assertTrue(login1.authResult().isSuccess() && login2.authResult().isSuccess());
        long sharedVersion = backend.viewOwnAccount(login1.bearerToken()).profile().version();

        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            Future<PersonalAccountResult> f1 = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return backend.updateOwnName(login1.bearerToken(), sharedVersion, "Cu Dan Winner A");
            });
            Future<PersonalAccountResult> f2 = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return backend.updateOwnName(login2.bearerToken(), sharedVersion, "Cu Dan Winner B");
            });
            start.countDown();

            var r1 = f1.get(15, TimeUnit.SECONDS);
            var r2 = f2.get(15, TimeUnit.SECONDS);
            var statuses = List.of(r1.status(), r2.status());
            assertTrue(statuses.contains(Status.SUCCESS) && statuses.contains(Status.CONFLICT),
                    "Expected exactly one SUCCESS and one CONFLICT, got: " + statuses);
            assertEquals(sharedVersion + 1, queryVersion(3L));
            assertEquals(1L, new AuditLogDAO(connections).search("cudan01", null, null, 1, 10).total());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void authoritativeDbLockOrRoleChangeImmediatelyDeniesSessionAndRbac() throws Exception {
        var repo = new com.bluemoon.dao.MySqlTrustedAuthRepository(com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE")::open);
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());

        var adminLogin = backend.login("admin01", "Admin@123");
        assertTrue(adminLogin.authResult().isSuccess());
        assertTrue(backend.hasPermission(adminLogin.bearerToken(), Permission.AUDIT_LOG_VIEW));

        // Administrative lock in DB immediately invalidates active token and RBAC
        sql("UPDATE users SET trang_thai='LOCKED', locked_until=NULL WHERE id=1");
        assertFalse(backend.currentAccount(adminLogin.bearerToken()).authorized());
        assertFalse(backend.hasPermission(adminLogin.bearerToken(), Permission.AUDIT_LOG_VIEW));
        assertEquals(Status.DENIED, backend.viewOwnAccount(adminLogin.bearerToken()).status());
        assertEquals(Status.DENIED, backend.updateOwnName(adminLogin.bearerToken(), 0L, "Blocked Name").status());

        // Authoritative role change in DB denies mismatched session immediately
        var accLogin = backend.login("ketoan01", "Acc@12345");
        assertTrue(accLogin.authResult().isSuccess());
        sql("UPDATE users SET role='RESIDENT' WHERE id=2");
        assertFalse(backend.currentAccount(accLogin.bearerToken()).authorized());
        assertFalse(backend.hasPermission(accLogin.bearerToken(), Permission.CONTRIBUTION_VIEW));
        assertEquals(Status.DENIED, backend.viewOwnAccount(accLogin.bearerToken()).status());
    }

    @Test
    void threeRoleLoginLockoutWrongCurrentAndScopedRoleDenial() throws Exception {
        var db = com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE");
        var repo = new com.bluemoon.dao.MySqlTrustedAuthRepository(db::open);
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());
        for (String[] u : List.of(new String[]{"admin01","Admin@123"}, new String[]{"ketoan01","Acc@12345"}, new String[]{"cudan01","Res@12345"})) {
            var login = backend.login(u[0],u[1]); assertTrue(login.authResult().isSuccess());
            var before = backend.viewOwnAccount(login.bearerToken()).profile();
            assertEquals(Status.VALIDATION_ERROR, backend.changeOwnPassword(login.bearerToken(),before.version(),"wrong12","NewPass789","NewPass789").status());
            assertEquals(before.version(), backend.viewOwnAccount(login.bearerToken()).profile().version());
            assertTrue(backend.currentAccount(login.bearerToken()).authorized());
            if(u[0].equals("cudan01")) assertFalse(backend.authorizeExportScope(login.bearerToken()).authorized());
        }
        for(int n=1;n<=6;n++) assertEquals(n==6?AuthStatus.ACCOUNT_LOCKED:AuthStatus.INVALID_CREDENTIALS,backend.login("admin01","wrong12").authResult().status());
        assertEquals(AuthStatus.ACCOUNT_LOCKED,backend.login("admin01","Admin@123").authResult().status());
        sql("UPDATE users SET locked_until=UTC_TIMESTAMP()-INTERVAL 1 SECOND WHERE id=1");
        assertTrue(backend.login("admin01","Admin@123").authResult().isSuccess());
        try(var c=db.open();var q=c.createStatement()) {
            assertThrows(SQLException.class,()->q.executeUpdate("UPDATE users SET role='ADMIN' WHERE id=3"));
            assertThrows(SQLException.class,()->q.executeUpdate("DELETE FROM audit_logs"));
            assertThrows(SQLException.class,()->q.executeUpdate("UPDATE core_sessions SET role='ADMIN'"));
        }
    }

    @Test
    void swallowedAuditFailureStillPoisonsTransactionAndEscapedWriterCannotRun() throws Exception {
        var repo = new com.bluemoon.dao.MySqlTrustedAuthRepository(com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE")::open);
        var backend = new TrustedAuthBackendService(repo,ExportScopeBridge.NO_OP,UUID.randomUUID().toString());
        var login=backend.login("admin01","Admin@123");
        String hash=TrustedAuthWire.sha256Hex(login.bearerToken());
        long version=queryVersion(1L);
        var audit=new SessionAuditTrail(()->Optional.of(new Account(1,"admin01","Nguyen Van Admin",Role.ADMIN)),java.time.Clock.systemUTC())
                .entry(AuditAction.ACCOUNT_PROFILE_UPDATE,"1",com.bluemoon.models.AuditOutcome.SUCCESS,java.util.Map.of("ho_ten","Before"),java.util.Map.of("ho_ten","After"));
        var writer=new java.util.concurrent.atomic.AtomicReference<TrustedAuthRepository.AccountMutationWriter>();
        repo.inAccountTransaction(hash,backend.epoch(),version,(locked,w)->{writer.set(w);return null;});
        assertThrows(SQLException.class,()->writer.get().updateName("Escaped",audit));
        sql("CREATE TRIGGER dev2_reject_audit BEFORE INSERT ON audit_logs FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST audit refused'");
        assertThrows(SQLException.class,()->repo.inAccountTransaction(hash,backend.epoch(),version,(locked,w)->{
            try { w.updateName("Must rollback",audit); } catch(SQLException intentionallySwallowed) { }
            return null;
        }));
        assertEquals(version,queryVersion(1L));
        assertTrue(backend.currentAccount(login.bearerToken()).authorized());
    }

    @Test
    void corePasswordCommitImmediatelyDeniesExistingManagedExportToken() throws Exception {
        var runtime=com.bluemoon.export.backend.ExportDatabase.environment("ME_RUNTIME");
        var accounts=com.bluemoon.export.backend.ExportDatabase.environment("ME_ACCOUNTS");
        var authStore=com.bluemoon.export.backend.ExportDatabase.environment("ME_AUTH_STORE");
        try(var lease=new com.bluemoon.export.backend.BackendLease(runtime::open)) {
            var exports=new com.bluemoon.export.backend.ExportAuth(accounts::open,authStore::open,lease.epoch);
            String exportToken=exports.login("admin01","Admin@123").token();
            var backend=new TrustedAuthBackendService(new com.bluemoon.dao.MySqlTrustedAuthRepository(
                    com.bluemoon.export.backend.ExportDatabase.environment("ME_CORE")::open),ExportScopeBridge.NO_OP,lease.epoch);
            var first=backend.login("admin01","Admin@123"); var other=backend.login("admin01","Admin@123");
            try(var c=runtime.open()) { assertNotNull(exports.require(c,exportToken,false)); }
            long version=backend.viewOwnAccount(first.bearerToken()).profile().version();
            assertEquals(Status.SIGNED_OUT,backend.changeOwnPassword(first.bearerToken(),version,"Admin@123","Changed789","Changed789").status());
            try(var c=runtime.open()) { assertThrows(Exception.class,()->exports.require(c,exportToken,false)); }
            assertFalse(backend.currentAccount(first.bearerToken()).authorized());
            assertTrue(backend.currentAccount(other.bearerToken()).authorized());
            assertTrue(backend.logout(other.bearerToken()).revoked());
            assertFalse(backend.currentAccount(other.bearerToken()).authorized());
        }
    }

    @Test
    void separateProtectedServerProcessStartsLogsInAndRestartInvalidatesCoreEpoch(@TempDir Path temp) throws Exception {
        SSLContext ssl=TrustedAuthBackendAndRemoteTest.createLoopbackSslContext(temp);
        int port;try(var socket=new java.net.ServerSocket(0)){port=socket.getLocalPort();}
        Path log=temp.resolve("auth-server.log");
        var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java.exe").toString(),
                "-cp",System.getProperty("java.class.path"),com.bluemoon.config.TrustedAuthServerMain.class.getName());
        builder.environment().put("BM_AUTH_PORT",Integer.toString(port));
        builder.environment().put("ME_TLS_KEYSTORE",temp.resolve("loopback.p12").toString());
        builder.environment().put("ME_TLS_PASSWORD","testpass");
        builder.redirectErrorStream(true);
        RunningAuth running=startAuth(builder,log);
        Process process=running.process();
        String bearer;
        try {
            awaitReady(process,log);
            var client=new TrustedAuthHttpClient(URI.create("https://127.0.0.1:"+port),ssl);
            var login=client.login("cudan01","Res@12345");assertTrue(login.authResult().isSuccess());bearer=login.bearerToken();
            assertTrue(client.currentAccount(bearer).isPresent());
        } finally { stopAuth(running); }
        Files.deleteIfExists(log);
        running=startAuth(builder,log);process=running.process();
        try {
            awaitReady(process,log);
            var client=new TrustedAuthHttpClient(URI.create("https://127.0.0.1:"+port),ssl);
            assertTrue(client.currentAccount(bearer).isEmpty());
            var fresh=client.login("cudan01","Res@12345");assertTrue(fresh.authResult().isSuccess());
            assertTrue(client.logout(fresh.bearerToken()));
            assertTrue(client.currentAccount(fresh.bearerToken()).isEmpty());
        } finally { stopAuth(running); }
    }

    private record RunningAuth(Process process,Thread collector) { }
    private static RunningAuth startAuth(ProcessBuilder builder,Path log) throws Exception {
        var process=builder.start();
        var collector=new Thread(()->{
            try(var lines=new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))) {
                String line;while((line=lines.readLine())!=null) Files.writeString(log,line+"\n",
                        java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
            } catch(java.io.IOException closed) { }
        },"auth-test-process-log");
        collector.setDaemon(true);collector.start();return new RunningAuth(process,collector);
    }
    private static void stopAuth(RunningAuth running) throws Exception {
        var process=running.process();process.destroy();
        if(!process.waitFor(10,TimeUnit.SECONDS)){process.destroyForcibly();assertTrue(process.waitFor(10,TimeUnit.SECONDS));}
        process.getInputStream().close();running.collector().join(5000);
        assertFalse(running.collector().isAlive(),"Auth log collector must release its file before TempDir cleanup");
    }

    private static void awaitReady(Process process,Path log) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        while(System.nanoTime()<deadline) {
            if(Files.exists(log)&&Files.readString(log).contains("TRUSTED_AUTH_READY"))return;
            assertTrue(process.isAlive(),"Auth startup denied; inspect private process log");Thread.sleep(30);
        }
        fail("Auth startup timed out");
    }

    private static void insertUser(long id, String username, String name, Role role, String password) throws SQLException {
        try (Connection c = connections.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO users(id, username, password_hash, ho_ten, role, trang_thai, so_lan_sai, locked_until, version) "
                             + "VALUES (?, ?, ?, ?, ?, 'ACTIVE', 0, NULL, 0)")) {
            ps.setLong(1, id);
            ps.setString(2, username);
            ps.setString(3, BCrypt.hashpw(password, BCrypt.gensalt(12)));
            ps.setString(4, name);
            ps.setString(5, role.name());
            ps.executeUpdate();
        }
    }

    private static long queryVersion(long userId) throws SQLException {
        try (Connection c = connections.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT version FROM users WHERE id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getLong(1);
            }
        }
    }

    private static String queryPasswordHash(long userId) throws SQLException {
        try (Connection c = connections.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT password_hash FROM users WHERE id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getString(1);
            }
        }
    }

    private static boolean isCoreSessionActive(String tokenHash) throws SQLException {
        try (Connection c = connections.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT active FROM core_sessions WHERE token_hash = ?")) {
            ps.setString(1, tokenHash);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                return rs.getBoolean(1);
            }
        }
    }

    private static void applySql(String relativePath) throws Exception {
        String content = Files.readString(Path.of(relativePath)).replaceAll("(?m)^\\s*--.*$", "");
        sql(content);
    }

    private static void sql(String script) throws SQLException {
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            for (String statement : script.split(";")) {
                if (!statement.isBlank()) {
                    st.execute(statement);
                }
            }
        }
    }
}
