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
 * Uses a test-only {@link TrustedAuthRepository} adapter against real {@code users} (with US-013
 * version trigger), {@code audit_logs} (US-019 append-only), and a test-scoped {@code core_sessions}
 * table, without modifying Dev-2 DAO/migration files.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
class TrustedAuthMySqlIT {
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
        // Test-scoped core_sessions table matching contract #90 (no 8h TTL, no UNIQUE(active_actor))
        sql("CREATE TABLE core_sessions ("
                + "token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,"
                + "login_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,"
                + "actor_user_id BIGINT NOT NULL,"
                + "username VARCHAR(50) NOT NULL,"
                + "role ENUM('ADMIN','ACCOUNTANT','RESIDENT') NOT NULL,"
                + "epoch CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,"
                + "active BOOLEAN NOT NULL DEFAULT 1,"
                + "INDEX idx_core_sessions_actor (actor_user_id, active),"
                + "CONSTRAINT fk_core_sessions_user FOREIGN KEY (actor_user_id) REFERENCES users(id)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");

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
        var repo = new TestMySqlTrustedAuthRepository(connections);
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
        var repo = new TestMySqlTrustedAuthRepository(connections);
        var backend = new TrustedAuthBackendService(repo, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());

        var login = backend.login("ketoan01", "Acc@12345");
        assertTrue(login.authResult().isSuccess());
        String tokenHash = TrustedAuthWire.sha256Hex(login.bearerToken());
        long beforeVersion = backend.viewOwnAccount(login.bearerToken()).profile().version();
        String beforeHash = queryPasswordHash(2L);

        // Simulate audit insert failure on the SAME source DB connection -> must roll back everything
        repo.failAuditInsert.set(true);
        assertEquals(Status.SYSTEM_ERROR, backend.changeOwnPassword(
                login.bearerToken(), beforeVersion, "Acc@12345", "NewAcc@789", "NewAcc@789").status());

        assertEquals(beforeVersion, queryVersion(2L));
        assertEquals(beforeHash, queryPasswordHash(2L));
        assertTrue(isCoreSessionActive(tokenHash), "Core session must remain active after rolled-back password change");
        assertEquals(0L, new AuditLogDAO(connections).search("ketoan01", null, null, 1, 10).total());
    }

    @Test
    void concurrentSameVersionMutationsSerializeUnderInnoDbForUpdateWithSingleWinner() throws Exception {
        var repo = new TestMySqlTrustedAuthRepository(connections);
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
        var repo = new TestMySqlTrustedAuthRepository(connections);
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

    /** Test-only MySQL implementation of Dev-2/Dev-3 shared {@link TrustedAuthRepository} contract. */
    private static final class TestMySqlTrustedAuthRepository implements TrustedAuthRepository {
        private final DatabaseConnection db;
        final AtomicBoolean failAuditInsert = new AtomicBoolean(false);

        TestMySqlTrustedAuthRepository(DatabaseConnection db) {
            this.db = db;
        }

        @Override
        public <T> T inLoginTransaction(String username, LoginWork<T> work) throws SQLException {
            try (Connection c = db.getConnection()) {
                c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                c.setAutoCommit(false);
                try {
                    Optional<AuthoritativeAccount> stored = Optional.empty();
                    try (PreparedStatement ps = c.prepareStatement(
                            "SELECT id, username, ho_ten, role, password_hash, trang_thai, so_lan_sai, locked_until, version "
                                    + "FROM users WHERE username = ? FOR UPDATE")) {
                        ps.setString(1, username);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                stored = Optional.of(mapAuthoritative(rs));
                            }
                        }
                    }
                    LoginWriter writer = new LoginWriter() {
                        @Override
                        public void updateLockState(long userId, State state, int failedAttempts, Instant lockedUntil)
                                throws SQLException {
                            try (PreparedStatement up = c.prepareStatement(
                                    "UPDATE users SET trang_thai = ?, so_lan_sai = ?, locked_until = ? WHERE id = ?")) {
                                up.setString(1, state.name());
                                up.setInt(2, failedAttempts);
                                up.setObject(3, lockedUntil == null ? null : LocalDateTime.ofInstant(lockedUntil, ZoneOffset.UTC));
                                up.setLong(4, userId);
                                up.executeUpdate();
                            }
                        }

                        @Override
                        public void createCoreSession(CoreSession session) throws SQLException {
                            try (PreparedStatement ins = c.prepareStatement(
                                    "INSERT INTO core_sessions(token_hash, login_id, actor_user_id, username, role, epoch, active) "
                                            + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                                ins.setString(1, session.tokenHash());
                                ins.setString(2, session.loginId());
                                ins.setLong(3, session.actorUserId());
                                ins.setString(4, session.username());
                                ins.setString(5, session.role().name());
                                ins.setString(6, session.epoch());
                                ins.setBoolean(7, session.active());
                                ins.executeUpdate();
                            }
                        }
                    };
                    T result = work.apply(stored, writer);
                    c.commit();
                    return result;
                } catch (SQLException | RuntimeException | Error failure) {
                    try { c.rollback(); } catch (SQLException ignored) { }
                    throw failure;
                }
            }
        }

        @Override
        public Optional<LockedSessionAccount> resolveActiveSession(String tokenHash, String expectedEpoch)
                throws SQLException {
            try (Connection c = db.getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "SELECT s.token_hash, s.login_id, s.actor_user_id, s.username AS s_user, s.role AS s_role, "
                                 + "s.epoch, s.active, u.id, u.username, u.ho_ten, u.role, u.password_hash, u.trang_thai, u.version "
                                 + "FROM core_sessions s JOIN users u ON u.id = s.actor_user_id "
                                 + "WHERE s.token_hash = ? AND s.epoch = ? AND s.active = 1")) {
                ps.setString(1, tokenHash);
                ps.setString(2, expectedEpoch);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    var session = new CoreSession(
                            rs.getString("token_hash"), rs.getString("login_id"),
                            rs.getLong("actor_user_id"), rs.getString("s_user"),
                            Role.valueOf(rs.getString("s_role")), rs.getString("epoch"),
                            rs.getBoolean("active"));
                    var account = new Account(
                            rs.getLong("id"), rs.getString("username"),
                            rs.getString("ho_ten"), Role.valueOf(rs.getString("role")));
                    var profile = new PersonalAccountProfile(account, rs.getString("trang_thai"), rs.getLong("version"));
                    return Optional.of(new LockedSessionAccount(session, profile, rs.getString("password_hash")));
                }
            }
        }

        @Override
        public Optional<String> revokeCoreSession(String tokenHash, String expectedEpoch) throws SQLException {
            try (Connection c = db.getConnection()) {
                c.setAutoCommit(false);
                try {
                    String loginId = null;
                    boolean wasActive = false;
                    try (PreparedStatement sel = c.prepareStatement(
                            "SELECT login_id, active FROM core_sessions WHERE token_hash = ? AND epoch = ? FOR UPDATE")) {
                        sel.setString(1, tokenHash);
                        sel.setString(2, expectedEpoch);
                        try (ResultSet rs = sel.executeQuery()) {
                            if (rs.next()) {
                                loginId = rs.getString(1);
                                wasActive = rs.getBoolean(2);
                            }
                        }
                    }
                    if (wasActive) {
                        try (PreparedStatement up = c.prepareStatement(
                                "UPDATE core_sessions SET active = 0 WHERE token_hash = ? AND epoch = ?")) {
                            up.setString(1, tokenHash);
                            up.setString(2, expectedEpoch);
                            up.executeUpdate();
                        }
                    }
                    c.commit();
                    return wasActive ? Optional.of(loginId) : Optional.empty();
                } catch (SQLException | RuntimeException failure) {
                    try { c.rollback(); } catch (SQLException ignored) { }
                    throw failure;
                }
            }
        }

        @Override
        public <T> T inAccountTransaction(
                String tokenHash, String expectedEpoch, long expectedVersion, AccountWork<T> work) throws SQLException {
            try (Connection c = db.getConnection()) {
                c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                c.setAutoCommit(false);
                try {
                    // Resolve actorUserId first (non-locking lookup), then enforce contract lock order:
                    // 1) lock authoritative users row FOR UPDATE, 2) lock initiating core_sessions row FOR UPDATE.
                    long actorUserId;
                    try (PreparedStatement lookup = c.prepareStatement(
                            "SELECT actor_user_id FROM core_sessions WHERE token_hash = ? AND epoch = ?")) {
                        lookup.setString(1, tokenHash);
                        lookup.setString(2, expectedEpoch);
                        try (ResultSet rs = lookup.executeQuery()) {
                            if (!rs.next()) {
                                throw new RepositoryRefusalException(RefusalReason.SESSION_INVALID);
                            }
                            actorUserId = rs.getLong(1);
                        }
                    }

                    // Lock 1: authoritative users row FOR UPDATE
                    AuthoritativeAccount user;
                    try (PreparedStatement lockUser = c.prepareStatement(
                            "SELECT id, username, ho_ten, role, password_hash, trang_thai, so_lan_sai, locked_until, version "
                                    + "FROM users WHERE id = ? FOR UPDATE")) {
                        lockUser.setLong(1, actorUserId);
                        try (ResultSet rs = lockUser.executeQuery()) {
                            if (!rs.next()) {
                                throw new RepositoryRefusalException(RefusalReason.MISSING);
                            }
                            user = mapAuthoritative(rs);
                        }
                    }

                    // Lock 2: initiating core_sessions row FOR UPDATE
                    CoreSession session;
                    try (PreparedStatement lockSession = c.prepareStatement(
                            "SELECT token_hash, login_id, actor_user_id, username, role, epoch, active "
                                    + "FROM core_sessions WHERE token_hash = ? AND epoch = ? FOR UPDATE")) {
                        lockSession.setString(1, tokenHash);
                        lockSession.setString(2, expectedEpoch);
                        try (ResultSet rs = lockSession.executeQuery()) {
                            if (!rs.next() || !rs.getBoolean("active")) {
                                throw new RepositoryRefusalException(RefusalReason.SESSION_INVALID);
                            }
                            session = new CoreSession(
                                    rs.getString("token_hash"), rs.getString("login_id"),
                                    rs.getLong("actor_user_id"), rs.getString("username"),
                                    Role.valueOf(rs.getString("role")), rs.getString("epoch"),
                                    rs.getBoolean("active"));
                        }
                    }

                    if (user.state() != State.ACTIVE) {
                        throw new RepositoryRefusalException(RefusalReason.LOCKED);
                    }
                    if (user.version() != expectedVersion) {
                        throw new RepositoryRefusalException(RefusalReason.STALE);
                    }

                    var profile = new PersonalAccountProfile(user.account(), user.state().name(), user.version());
                    var locked = new LockedSessionAccount(session, profile, user.passwordHash());
                    AccountMutationWriter writer = new AccountMutationWriter() {
                        @Override
                        public PersonalAccountProfile updateName(String newName, AuditEntry auditEntry) throws SQLException {
                            try (PreparedStatement up = c.prepareStatement(
                                    "UPDATE users SET ho_ten = ? WHERE id = ? AND version = ? AND trang_thai = 'ACTIVE'")) {
                                up.setString(1, newName);
                                up.setLong(2, user.account().userId());
                                up.setLong(3, user.version());
                                if (up.executeUpdate() != 1) {
                                    throw new RepositoryRefusalException(RefusalReason.STALE);
                                }
                            }
                            writeAudit(c, auditEntry);
                            var updated = new Account(
                                    user.account().userId(), user.account().username(), newName, user.account().role());
                            return new PersonalAccountProfile(updated, user.state().name(), user.version() + 1);
                        }

                        @Override
                        public PersonalAccountProfile updatePasswordAndRevokeSession(
                                String bcryptCost12Hash, AuditEntry auditEntry) throws SQLException {
                            try (PreparedStatement up = c.prepareStatement(
                                    "UPDATE users SET password_hash = ? WHERE id = ? AND version = ? AND trang_thai = 'ACTIVE'")) {
                                up.setString(1, bcryptCost12Hash);
                                up.setLong(2, user.account().userId());
                                up.setLong(3, user.version());
                                if (up.executeUpdate() != 1) {
                                    throw new RepositoryRefusalException(RefusalReason.STALE);
                                }
                            }
                            writeAudit(c, auditEntry);
                            try (PreparedStatement rev = c.prepareStatement(
                                    "UPDATE core_sessions SET active = 0 WHERE token_hash = ? AND epoch = ?")) {
                                rev.setString(1, tokenHash);
                                rev.setString(2, expectedEpoch);
                                if (rev.executeUpdate() != 1) {
                                    throw new SQLException("Failed to revoke initiating core session");
                                }
                            }
                            return new PersonalAccountProfile(user.account(), user.state().name(), user.version() + 1);
                        }
                    };
                    T result = work.apply(locked, writer);
                    c.commit();
                    return result;
                } catch (SQLException | RuntimeException | Error failure) {
                    try { c.rollback(); } catch (SQLException ignored) { }
                    throw failure;
                }
            }
        }

        private void writeAudit(Connection c, AuditEntry entry) throws SQLException {
            if (failAuditInsert.getAndSet(false)) {
                throw new SQLException("Simulated audit insert failure on same connection");
            }
            AuditLogDAO.insert(c, entry);
        }

        private static AuthoritativeAccount mapAuthoritative(ResultSet rs) throws SQLException {
            var account = new Account(
                    rs.getLong("id"), rs.getString("username"),
                    rs.getString("ho_ten"), Role.valueOf(rs.getString("role")));
            var lockedAt = rs.getObject("locked_until", LocalDateTime.class);
            return new AuthoritativeAccount(
                    account,
                    rs.getString("password_hash"),
                    State.valueOf(rs.getString("trang_thai")),
                    rs.getInt("so_lan_sai"),
                    lockedAt == null ? null : lockedAt.toInstant(ZoneOffset.UTC),
                    rs.getLong("version"));
        }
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
