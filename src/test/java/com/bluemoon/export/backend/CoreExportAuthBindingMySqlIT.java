package com.bluemoon.export.backend;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.TrustedAuthHttpClient;
import com.bluemoon.auth.TrustedAuthHttpServer;
import com.bluemoon.auth.TrustedAuthRepository;
import com.bluemoon.auth.TrustedAuthWire;
import com.bluemoon.dao.FeeCatalogDAO;
import com.bluemoon.dao.MySqlTrustedAuthRepository;
import com.bluemoon.export.ExportContract.Outcome;
import com.bluemoon.export.ExportContract.Rejected;
import com.bluemoon.export.ExportCsv;
import com.bluemoon.export.ExportWire;
import com.bluemoon.export.client.ExportClient;
import com.bluemoon.models.FeeCatalog.Filter;
import com.bluemoon.models.FeeCatalog.Metadata;
import com.bluemoon.models.FeeStatus;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import com.bluemoon.services.AuthStatus;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.RemoteAuthenticationService;
import com.bluemoon.services.RemotePersonalAccountService;
import com.bluemoon.services.TrustedAuthBackendService;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.KeyStore;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.mindrot.jbcrypt.BCrypt;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Dual-MySQL (8.0.46 & 8.4.0) integration tests for core/export token binding and durable login fence
 * across real scoped DB principals provisioned by {@code tools/managed-export/provision.py}.
 */
@EnabledIfEnvironmentVariable(named = "ME_MYSQL_TEST", matches = "1")
class CoreExportAuthBindingMySqlIT {
    private static final Filter FILTER = new Filter(LocalDate.of(2026, 12, 14), null, FeeStatus.DANG_AP_DUNG);
    private static final byte[] FINGERPRINT_KEY = Base64.getDecoder().decode(
            System.getenv().getOrDefault("ME_FINGERPRINT_KEY", Base64.getEncoder().encodeToString(new byte[32])));

    private static ExportDatabase runtime, worker, accounts, authStore, source, core;
    private static SSLContext clientSsl;
    private static String adminPassHash;
    private static String accPassHash;
    private static String resPassHash;

    private BackendLease lease;
    private ExportAuth auth;
    private ManagedExportScopeBridge bridge;
    private TrustedAuthBackendService coreAuth;
    private ManagedStore store;
    private CatalogExportService exportService;
    private ExportHttpServer server;
    private URI serverUri;

    @TempDir
    Path temp;

    private static Connection admin(boolean managed) throws SQLException {
        var c = DriverManager.getConnection(
                System.getenv("ME_ADMIN_URL"),
                System.getenv("ME_ADMIN_USER"),
                System.getenv("ME_ADMIN_PASSWORD"));
        String schema = System.getenv(managed ? "ME_TEST_STORE" : "ME_TEST_SOURCE");
        if (!schema.matches("mep_(src|store)_[a-z0-9]+_test")) {
            throw new SQLException("Fresh owned TEST schema required: " + schema);
        }
        c.setCatalog(schema);
        return c;
    }

    private static void sql(boolean managed, String statement, Object... args) throws Exception {
        try (var c = admin(managed); var q = c.prepareStatement(statement)) {
            for (int i = 0; i < args.length; i++) {
                q.setObject(i + 1, args[i]);
            }
            q.execute();
        }
    }

    private static long countQuery(boolean managed, String query, Object... args) throws Exception {
        try (var c = admin(managed); var q = c.prepareStatement(query)) {
            for (int i = 0; i < args.length; i++) {
                q.setObject(i + 1, args[i]);
            }
            try (var r = q.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    @BeforeAll
    static void initEnvironment() throws Exception {
        runtime = ExportDatabase.environment("ME_RUNTIME");
        worker = ExportDatabase.environment("ME_WORKER");
        accounts = ExportDatabase.environment("ME_ACCOUNTS");
        authStore = ExportDatabase.environment("ME_AUTH_STORE");
        source = ExportDatabase.environment("ME_SOURCE");
        core = ExportDatabase.environment("ME_CORE");

        try (var c = admin(false); var st = c.createStatement(); var rs = st.executeQuery("SELECT VERSION()")) {
            assertTrue(rs.next());
            assertTrue(rs.getString(1).startsWith("8."), "Expected MySQL 8.x, got " + rs.getString(1));
        }
        var ks = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(Path.of(System.getenv("ME_TLS_KEYSTORE")))) {
            ks.load(in, System.getenv("ME_TLS_PASSWORD").toCharArray());
        }
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(ks);
        clientSsl = SSLContext.getInstance("TLS");
        clientSsl.init(null, trust.getTrustManagers(), null);

        adminPassHash = BCrypt.hashpw("Admin@123", BCrypt.gensalt(4));
        accPassHash = BCrypt.hashpw("Acc@12345", BCrypt.gensalt(4));
        resPassHash = BCrypt.hashpw("Res@12345", BCrypt.gensalt(4));

        sql(false, "INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(200,'admin01',?,'Admin User','ADMIN')", adminPassHash);
        sql(false, "INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(201,'ketoan01',?,'Accountant User','ACCOUNTANT')", accPassHash);
        sql(false, "INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(202,'cudan01',?,'Resident User','RESIDENT')", resPassHash);
        sql(false, "INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(203,'admin02',?,'Admin Two','ADMIN')", adminPassHash);
    }

    @BeforeEach
    void resetAndBoot() throws Exception {
        FeeCategorySessionFixture.use(null);
        sql(true, "UPDATE requests SET state=IF(state='COMMITTED','EXPIRED','FAILED') WHERE state IN ('COMMITTED','INTENT','RESERVED')");
        sql(true, "DELETE FROM chunks");
        sql(true, "DELETE FROM download_leases");
        sql(true, "DELETE FROM previews");
        sql(true, "DELETE FROM sessions");

        sql(false, "DELETE FROM core_sessions");
        sql(false, "UPDATE users SET ho_ten='Admin User', role='ADMIN', password_hash=?, trang_thai='ACTIVE', so_lan_sai=0, locked_until=NULL, version=0 WHERE id=200", adminPassHash);
        sql(false, "UPDATE users SET ho_ten='Accountant User', role='ACCOUNTANT', password_hash=?, trang_thai='ACTIVE', so_lan_sai=0, locked_until=NULL, version=0 WHERE id=201", accPassHash);
        sql(false, "UPDATE users SET ho_ten='Resident User', role='RESIDENT', password_hash=?, trang_thai='ACTIVE', so_lan_sai=0, locked_until=NULL, version=0 WHERE id=202", resPassHash);
        sql(false, "UPDATE users SET ho_ten='Admin Two', role='ADMIN', password_hash=?, trang_thai='ACTIVE', so_lan_sai=0, locked_until=NULL, version=0 WHERE id=203", adminPassHash);

        sql(false, "DELETE FROM fee_rates");
        sql(false, "DELETE FROM fee_types");
        sql(false, "INSERT INTO fee_types VALUES('A','Phi Quan Ly','BAT_BUOC','THEO_CAN_HO',9999.99,'DANG_AP_DUNG'),('V','Quy Tu Thien','DONG_GOP','TU_NGUYEN',0,'DANG_AP_DUNG')");
        sql(false, "INSERT INTO fee_rates(ma_loai_thu,don_gia,ngay_ap_dung) VALUES('A',20.20,'2026-12-14')");

        bootServer();
    }

    @AfterEach
    void tearDown() throws Exception {
        FeeCategorySessionFixture.use(null);
        stopServer();
    }

    private void bootServer() throws Exception {
        lease = new BackendLease(runtime::open);
        auth = new ExportAuth(accounts::open, authStore::open, core::open, lease.epoch);
        bridge = new ManagedExportScopeBridge(auth);
        coreAuth = new TrustedAuthBackendService(new MySqlTrustedAuthRepository(core::open), bridge, lease.epoch);
        store = new ManagedStore(runtime::open, worker::open, auth, lease.epoch);
        exportService = new CatalogExportService(store, new FeeCatalogDAO(source::open), FINGERPRINT_KEY);
        var tls = ExportServerMain.tls(Path.of(System.getenv("ME_TLS_KEYSTORE")), System.getenv("ME_TLS_PASSWORD").toCharArray());
        server = new ExportHttpServer(new InetSocketAddress("127.0.0.1", 0), tls, lease, auth, exportService, coreAuth);
        server.start();
        serverUri = URI.create("https://127.0.0.1:" + server.port());
    }

    private void stopServer() throws Exception {
        if (server != null) {
            server.close();
            server = null;
        }
        if (lease != null) {
            lease.close();
            lease = null;
        }
    }

    @Test
    void coreLoginThreeRolesCoreToExportBindingAndResidentDeniedPreservesCore() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        var remoteAuth = new RemoteAuthenticationService(authClient);
        var remoteAccount = new RemotePersonalAccountService(authClient, remoteAuth);

        // 1. ADMIN core login -> export authorization -> preview/create/download
        assertEquals(AuthStatus.SUCCESS, remoteAuth.login("admin01", "Admin@123").status());
        String adminCoreToken = captureBearer(authClient, "admin01", "Admin@123");
        // Verify remoteAuth also logged in and works via ExportClient.authorizeFromCoreSession
        try (var exportClient = new ExportClient(serverUri, clientSsl, temp.resolve("j-admin"))) {
            var exportActor = exportClient.authorizeFromCoreSession(remoteAuth);
            assertEquals(Role.ADMIN, exportActor.role());
            var preview = exportClient.preview(FILTER);
            var pending = exportClient.pending(preview.token(), List.of("A", "V"), new Metadata("Rec A", "Pur A"));
            var createReply = exportClient.create(pending, preview.token(), List.of("A", "V"), new Metadata("Rec A", "Pur A"));
            assertEquals(Outcome.SUCCESS, createReply.outcome());
            Path csvOut = temp.resolve("admin.csv");
            exportClient.download(pending.id(), csvOut);
            assertTrue(Files.readString(csvOut).contains("20.20"));
        }

        // Core token alone cannot access export endpoints directly.
        var rawHttp = HttpClient.newBuilder().sslContext(clientSsl).build();
        var coreOnExportResp = rawHttp.send(
                HttpRequest.newBuilder(serverUri.resolve("/exports"))
                        .header("Authorization", "Bearer " + adminCoreToken)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(403, coreOnExportResp.statusCode());

        // Export token alone cannot access core /auth/me or /account/me.
        String accCoreToken = authClient.login("ketoan01", "Acc@12345").bearerToken();
        var accExportMint = authClient.mintExportSession(accCoreToken);
        assertTrue(accExportMint.authorized());
        assertTrue(authClient.currentAccount(accExportMint.exportBearerToken()).isEmpty());
        assertEquals(Status.DENIED, authClient.viewOwnAccount(accExportMint.exportBearerToken()).status());

        // 2. ACCOUNTANT core -> export authorization
        assertEquals(AuthStatus.SUCCESS, remoteAuth.login("ketoan01", "Acc@12345").status());
        try (var exportClient = new ExportClient(serverUri, clientSsl, temp.resolve("j-acc"))) {
            var exportActor = exportClient.authorizeFromCoreSession(remoteAuth);
            assertEquals(Role.ACCOUNTANT, exportActor.role());
            var preview = exportClient.preview(FILTER);
            var pending = exportClient.pending(preview.token(), List.of("A"), new Metadata("Rec B", "Pur B"));
            assertEquals(Outcome.SUCCESS, exportClient.create(pending, preview.token(), List.of("A"), new Metadata("Rec B", "Pur B")).outcome());
            exportClient.download(pending.id(), temp.resolve("acc.csv"));
        }

        // 3. RESIDENT core Auth works, export authorization denied without harming RESIDENT core session.
        long sessionsBeforeResident = countQuery(true, "SELECT COUNT(*) FROM sessions");
        assertEquals(AuthStatus.SUCCESS, remoteAuth.login("cudan01", "Res@12345").status());
        try (var exportClient = new ExportClient(serverUri, clientSsl, temp.resolve("j-res"))) {
            Rejected denied = assertThrows(Rejected.class, () -> exportClient.authorizeFromCoreSession(remoteAuth));
            assertEquals(Outcome.DENIED, denied.outcome);
        }
        assertEquals(sessionsBeforeResident, countQuery(true, "SELECT COUNT(*) FROM sessions"));
        assertTrue(remoteAuth.refreshCurrentUserFromServer().isPresent());
        var profile = remoteAccount.view();
        assertEquals(Status.SUCCESS, profile.status());
        assertEquals(Status.SUCCESS, remoteAccount.updateName(profile.profile().version(), "Cu Dan Moi").status());
        assertEquals(Status.SIGNED_OUT, remoteAccount.changePassword(
                new PasswordChangeForm(profile.profile().version() + 1, "Res@12345", "Res@67890", "Res@67890")).status());
        assertEquals(AuthStatus.SUCCESS, remoteAuth.login("cudan01", "Res@67890").status());
    }

    @Test
    void exportEightHourTtlDoesNotExpireCoreSessionAndRefusesLoginIdResurrection() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        String coreToken = authClient.login("admin01", "Admin@123").bearerToken();
        var minted = authClient.mintExportSession(coreToken);
        assertTrue(minted.authorized());
        String exportToken = minted.exportBearerToken();

        // Force 8h export session expiry in managed.sessions.
        sql(true, "UPDATE sessions SET expires=UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE token_hash=?", ExportCsv.hash(exportToken));

        // Export token is denied and same core login_id cannot resurrect an export session.
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, exportToken, false)).outcome);
        }
        assertFalse(authClient.mintExportSession(coreToken).authorized());

        // Core session has NO 8h TTL and remains fully operational.
        assertTrue(authClient.currentAccount(coreToken).isPresent());
        var profile = authClient.viewOwnAccount(coreToken);
        assertEquals(Status.SUCCESS, profile.status());
        assertEquals(Status.SUCCESS, authClient.updateOwnName(coreToken, profile.profile().version(), "Admin Updated").status());
    }

    @Test
    void logoutReloginSameAccountAndDurableFenceWithoutCleanupRow() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        String core1 = authClient.login("admin01", "Admin@123").bearerToken();
        String export1 = authClient.mintExportSession(core1).exportBearerToken();

        var preview1 = exportService.preview(export1, FILTER);
        String reqId1 = UUID.randomUUID().toString();
        var fields1 = new java.util.HashMap<String, String>(Map.of(
                "id", reqId1, "preview", preview1.data().get("preview"), "codes", "A",
                "recipient", "R1", "purpose", "P1"));
        fields1.put("fingerprint", CatalogExportService.requestFingerprint(fields1));
        assertEquals(Outcome.SUCCESS, exportService.create(export1, fields1).outcome());
        var dl1 = store.beginDownload(export1, reqId1);
        store.stream(export1, dl1, OutputStream.nullOutputStream());
        store.finishDownload(dl1, true);

        // Durable fence proof even when managed.sessions.active stays 1 after core logout!
        assertTrue(authClient.logout(core1));
        assertEquals(0L, countQuery(false, "SELECT active FROM core_sessions WHERE token_hash=?", TrustedAuthWire.sha256Hex(core1)));
        assertEquals(0L, countQuery(true, "SELECT active FROM sessions WHERE token_hash=?", ExportCsv.hash(export1)));
        // Simulate missed best-effort cleanup in managed.sessions: durable core_sessions.active=0 MUST still deny!
        sql(true, "UPDATE sessions SET active=1 WHERE token_hash=?", ExportCsv.hash(export1));
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, export1, false)).outcome);
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.guard(c, export1)).outcome);
        }
        assertThrows(Rejected.class, () -> store.beginDownload(export1, reqId1));
        assertFalse(authClient.mintExportSession(core1).authorized());

        // Relogin same account -> new loginId L2 -> new export2 cannot download L1's artifact reqId1!
        String core2 = authClient.login("admin01", "Admin@123").bearerToken();
        String export2 = authClient.mintExportSession(core2).exportBearerToken();
        assertEquals(Outcome.NOT_FOUND, assertThrows(Rejected.class, () -> store.beginDownload(export2, reqId1)).outcome);

        // export2 can create & download its own artifact.
        var preview2 = exportService.preview(export2, FILTER);
        String reqId2 = UUID.randomUUID().toString();
        var fields2 = new java.util.HashMap<String, String>(Map.of(
                "id", reqId2, "preview", preview2.data().get("preview"), "codes", "A",
                "recipient", "R2", "purpose", "P2"));
        fields2.put("fingerprint", CatalogExportService.requestFingerprint(fields2));
        assertEquals(Outcome.SUCCESS, exportService.create(export2, fields2).outcome());
        var dl2 = store.beginDownload(export2, reqId2);
        store.stream(export2, dl2, OutputStream.nullOutputStream());
        store.finishDownload(dl2, true);

        // Export-only logout revokes export2 and blocks re-minting for L2, while core2 remains active.
        auth.logout(export2);
        assertThrows(Rejected.class, () -> store.beginDownload(export2, reqId2));
        assertFalse(authClient.mintExportSession(core2).authorized());
        assertTrue(authClient.currentAccount(core2).isPresent());
    }

    @Test
    void passwordChangeDuringMultiChunkDownloadAbortsAtCommitAndPreservesOtherCoreProcess() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        String coreA = authClient.login("admin01", "Admin@123").bearerToken();
        String coreB = authClient.login("admin01", "Admin@123").bearerToken(); // second desktop process
        long adminVersionBefore = authClient.viewOwnAccount(coreA).profile().version();
        String exportA = authClient.mintExportSession(coreA).exportBearerToken();

        // Create a 4-chunk (256 KiB) committed artifact on L1 (exportA).
        String reqId = createMultiChunkArtifact(exportA, 4 * 65536);
        long pwAuditBefore = countQuery(false,
                "SELECT COUNT(*) FROM audit_logs WHERE actor_user_id=200 AND action='ACCOUNT_PASSWORD_CHANGE' AND outcome='SUCCESS'");

        var chunkCounter = new AtomicInteger();
        var streamedBytes = new AtomicLong();
        var passwordResult = new AtomicReference<Status>();
        var hookedStore = new ManagedStore(runtime::open, worker::open, auth, lease.epoch, point -> {
            if (point == ManagedStore.Point.BEFORE_CHUNK && chunkCounter.incrementAndGet() == 2) {
                var res = authClient.changeOwnPassword(coreA, adminVersionBefore, "Admin@123", "Admin@New1", "Admin@New1");
                passwordResult.set(res.status());
            }
        });

        var transfer = hookedStore.beginDownload(exportA, reqId);
        var sink = new OutputStream() {
            @Override public void write(int b) { streamedBytes.incrementAndGet(); }
            @Override public void write(byte[] b, int off, int len) { streamedBytes.addAndGet(len); }
        };
        assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> hookedStore.stream(exportA, transfer, sink)).outcome);
        hookedStore.finishDownload(transfer, false);

        assertEquals(Status.SIGNED_OUT, passwordResult.get());
        assertEquals(65536L, streamedBytes.get(), "Exactly 1 chunk before password commit; chunks #2..4 must be blocked");
        assertEquals(0L, countQuery(true, "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND phase='DOWNLOAD_RESPONSE_COMPLETED'", reqId));
        assertEquals(adminVersionBefore + 1L, countQuery(false, "SELECT version FROM users WHERE id=200"));
        assertEquals(0L, countQuery(false, "SELECT active FROM core_sessions WHERE token_hash=?", TrustedAuthWire.sha256Hex(coreA)));
        assertEquals(pwAuditBefore + 1L, countQuery(false, "SELECT COUNT(*) FROM audit_logs WHERE actor_user_id=200 AND action='ACCOUNT_PASSWORD_CHANGE' AND outcome='SUCCESS'"));

        // Process A's core & export tokens are dead.
        assertTrue(authClient.currentAccount(coreA).isEmpty());
        assertFalse(authClient.mintExportSession(coreA).authorized());
        assertThrows(Rejected.class, () -> store.beginDownload(exportA, reqId));

        // US-013 per-process semantics: Process B's core session survives, and minting on Process B binds to NEW credential stamp.
        assertTrue(authClient.currentAccount(coreB).isPresent());
        String exportB = authClient.mintExportSession(coreB).exportBearerToken();
        assertNotNull(exportB);
        assertEquals(Outcome.NOT_FOUND, assertThrows(Rejected.class, () -> store.beginDownload(exportB, reqId)).outcome);

        // Cross-process export stamp check: ACCOUNTANT Process 1 holds export token; Process 2 changes password -> Process 1's export token dies immediately!
        String accCore1 = authClient.login("ketoan01", "Acc@12345").bearerToken();
        String accCore2 = authClient.login("ketoan01", "Acc@12345").bearerToken();
        long accVersionBefore = authClient.viewOwnAccount(accCore2).profile().version();
        String accExport1 = authClient.mintExportSession(accCore1).exportBearerToken();
        assertEquals(Status.SIGNED_OUT, authClient.changeOwnPassword(accCore2, accVersionBefore, "Acc@12345", "Acc@New12", "Acc@New12").status());
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, accExport1, false)).outcome);
        }
        assertTrue(authClient.currentAccount(accCore1).isPresent(), "Non-initiating core session must survive per US-013");
    }

    @Test
    void backendRestartFencesActiveAndRevokedSessionsWithoutResurrection() throws Exception {
        stopServer(); // Release lease so real ExportServerMain child processes own BackendLease.
        int port;
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        URI childUri = URI.create("https://localhost:" + port);
        Process child1 = startExportServerChild(port, temp.resolve("server1.log"));
        String adminCore1;
        String accCore1;
        String accExport;
        String accExportHash;
        String reqId1;
        try (var exportClient = new ExportClient(childUri, clientSsl, temp.resolve("child-journal"))) {
            var authClient = new TrustedAuthHttpClient(childUri, clientSsl);
            var remoteAuth = new RemoteAuthenticationService(authClient);
            assertEquals(AuthStatus.SUCCESS, remoteAuth.login("admin01", "Admin@123").status());
            adminCore1 = authClient.login("admin01", "Admin@123").bearerToken();
            assertEquals(Role.ADMIN, exportClient.authorizeFromCoreSession(remoteAuth).role());

            var preview = exportClient.preview(FILTER);
            var pending = exportClient.pending(preview.token(), List.of("A"), new Metadata("Restart R", "Restart P"));
            reqId1 = pending.id();
            assertEquals(Outcome.SUCCESS, exportClient.create(pending, preview.token(), List.of("A"), new Metadata("Restart R", "Restart P")).outcome());
            exportClient.download(reqId1, temp.resolve("before-restart.csv"));

            // Also mint + revoke ACCOUNTANT before restart.
            accCore1 = authClient.login("ketoan01", "Acc@12345").bearerToken();
            accExport = authClient.mintExportSession(accCore1).exportBearerToken();
            accExportHash = ExportCsv.hash(accExport);
            assertTrue(authClient.logout(accCore1));

            // Restart backend -> new BackendLease.epoch E2 != E1.
            stopChild(child1);
            child1 = startExportServerChild(port, temp.resolve("server2.log"));

            // Old core & export tokens are all fenced on restarted server.
            assertTrue(authClient.currentAccount(adminCore1).isEmpty());
            assertFalse(authClient.mintExportSession(adminCore1).authorized());
            assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());
            assertThrows(Rejected.class, () -> exportClient.download(reqId1, temp.resolve("after-restart-old.csv")));
            assertFalse(Files.exists(temp.resolve("after-restart-old.csv")));

            // Even if managed.sessions were tampered to active=1 and new epoch, durable source.core_sessions blocks resurrection!
            String epoch2;
            try (var c = admin(true); var st = c.createStatement(); var rs = st.executeQuery("SELECT epoch FROM backend_epoch WHERE id=1")) {
                assertTrue(rs.next());
                epoch2 = rs.getString(1);
            }
            sql(true, "UPDATE sessions SET active=1, epoch=? WHERE token_hash=?", epoch2, accExportHash);
            assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());
            var rawHttp = HttpClient.newBuilder().sslContext(clientSsl).build();
            var tamperedResp = rawHttp.send(
                    HttpRequest.newBuilder(childUri.resolve("/exports"))
                            .header("Authorization", "Bearer " + accExport)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(403, tamperedResp.statusCode(),
                    "Tampered managed.sessions row must NOT resurrect revoked export session because core_sessions is durably inactive/old-epoch");

            // Fresh core login + authorizeFromCoreSession succeeds on new epoch; cannot download old login's artifact, can create/download new one.
            assertEquals(AuthStatus.SUCCESS, remoteAuth.login("admin01", "Admin@123").status());
            assertEquals(Role.ADMIN, exportClient.authorizeFromCoreSession(remoteAuth).role());
            assertEquals(Outcome.SUCCESS, exportClient.resolve(pending).outcome());
            assertThrows(Rejected.class, () -> exportClient.download(reqId1, temp.resolve("after-restart-new-login.csv")));

            var preview2 = exportClient.preview(FILTER);
            var pending2 = exportClient.pending(preview2.token(), List.of("V"), new Metadata("Restart R2", "Restart P2"));
            assertEquals(Outcome.SUCCESS, exportClient.create(pending2, preview2.token(), List.of("V"), new Metadata("Restart R2", "Restart P2")).outcome());
            exportClient.download(pending2.id(), temp.resolve("after-restart-ok.csv"));
            assertTrue(Files.exists(temp.resolve("after-restart-ok.csv")));
        } finally {
            stopChild(child1);
        }
    }

    @Test
    void concurrentLoginLogoutMintAndCommitRacesHaveNoDeadlocksOrStaleAuthority() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);

        // Race 1: Concurrent POST /auth/export-session vs DELETE /auth/session.
        var pool = Executors.newFixedThreadPool(4);
        try {
            for (int trial = 0; trial < 8; trial++) {
                String coreToken = authClient.login("admin01", "Admin@123").bearerToken();
                var barrier = new CyclicBarrier(2);
                Future<TrustedAuthHttpClient.ExportSessionWireResponse> mintFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return authClient.mintExportSession(coreToken);
                });
                Future<Boolean> logoutFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return authClient.logout(coreToken);
                });
                var mintResp = mintFuture.get(15, TimeUnit.SECONDS);
                assertTrue(logoutFuture.get(15, TimeUnit.SECONDS));
                // Once logout completed, neither coreToken nor any emitted export token may authorize!
                assertFalse(authClient.mintExportSession(coreToken).authorized());
                if (mintResp.authorized()) {
                    try (var c = store.open()) {
                        assertEquals(Outcome.DENIED, assertThrows(Rejected.class,
                                () -> auth.require(c, mintResp.exportBearerToken(), false)).outcome);
                    }
                }
            }

            // Race 2: Concurrent POST /account/me/password vs ManagedStore.commit (holding guard FOR SHARE).
            String corePassRace = authClient.login("admin01", "Admin@123").bearerToken();
            long raceVersionBefore = authClient.viewOwnAccount(corePassRace).profile().version();
            String exportPassRace = authClient.mintExportSession(corePassRace).exportBearerToken();
            var beforeCommitReached = new CountDownLatch(1);
            var releaseCommit = new CountDownLatch(1);
            var racingService = new CatalogExportService(
                    new ManagedStore(runtime::open, worker::open, auth, lease.epoch, p -> {
                        if (p == ManagedStore.Point.BEFORE_COMMIT) {
                            beforeCommitReached.countDown();
                            assertTrue(releaseCommit.await(10, TimeUnit.SECONDS));
                        }
                    }),
                    new FeeCatalogDAO(source::open), FINGERPRINT_KEY);

            var preview = racingService.preview(exportPassRace, FILTER);
            String raceReqId = UUID.randomUUID().toString();
            var fields = new java.util.HashMap<String, String>(Map.of(
                    "id", raceReqId, "preview", preview.data().get("preview"), "codes", "A",
                    "recipient", "RaceRec", "purpose", "RacePur"));
            fields.put("fingerprint", CatalogExportService.requestFingerprint(fields));

            Future<Outcome> commitFuture = pool.submit(() -> {
                try {
                    return racingService.create(exportPassRace, fields).outcome();
                } catch (Rejected r) {
                    return r.outcome;
                }
            });
            assertTrue(beforeCommitReached.await(10, TimeUnit.SECONDS));
            Future<Status> pwFuture = pool.submit(() ->
                    authClient.changeOwnPassword(corePassRace, raceVersionBefore, "Admin@123", "Admin@Race1", "Admin@Race1").status());
            // Give password change thread a brief moment to enter InnoDB lock wait on users before releasing commit.
            Thread.sleep(100);
            releaseCommit.countDown();

            Outcome commitOutcome = commitFuture.get(15, TimeUnit.SECONDS);
            Status pwStatus = pwFuture.get(15, TimeUnit.SECONDS);
            assertEquals(Status.SIGNED_OUT, pwStatus);
            assertTrue(commitOutcome == Outcome.SUCCESS || commitOutcome == Outcome.DENIED,
                    "Unexpected commit outcome during password race: " + commitOutcome);
            // Regardless of which linearized first, exportPassRace is DENIED afterwards!
            assertThrows(Rejected.class, () -> store.beginDownload(exportPassRace, raceReqId));
            if (commitOutcome != Outcome.SUCCESS) {
                assertEquals(0L, countQuery(true, "SELECT COUNT(*) FROM chunks WHERE request_id=?", raceReqId));
                assertEquals(0L, countQuery(true, "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'", raceReqId));
            }

            // Race 3: Concurrent DELETE /auth/session vs ManagedStore.commit.
            String coreLogoutRace = authClient.login("admin01", "Admin@Race1").bearerToken();
            String exportLogoutRace = authClient.mintExportSession(coreLogoutRace).exportBearerToken();
            var preview3 = exportService.preview(exportLogoutRace, FILTER);
            String reqId3 = UUID.randomUUID().toString();
            var fields3 = new java.util.HashMap<String, String>(Map.of(
                    "id", reqId3, "preview", preview3.data().get("preview"), "codes", "A",
                    "recipient", "RaceRec3", "purpose", "RacePur3"));
            fields3.put("fingerprint", CatalogExportService.requestFingerprint(fields3));
            var b3 = new CyclicBarrier(2);
            Future<Outcome> c3 = pool.submit(() -> {
                b3.await(5, TimeUnit.SECONDS);
                try {
                    return exportService.create(exportLogoutRace, fields3).outcome();
                } catch (Rejected r) {
                    return r.outcome;
                }
            });
            Future<Boolean> l3 = pool.submit(() -> {
                b3.await(5, TimeUnit.SECONDS);
                return authClient.logout(coreLogoutRace);
            });
            assertTrue(SetOutcomeAllowed(c3.get(15, TimeUnit.SECONDS)));
            assertTrue(l3.get(15, TimeUnit.SECONDS));
            assertThrows(Rejected.class, () -> store.beginDownload(exportLogoutRace, reqId3));

            // Race 4: Concurrent core logins + export mints for same actor from 2 threads (no UNIQUE(active_actor) crash).
            var b4 = new CyclicBarrier(2);
            Future<Boolean> m1 = pool.submit(() -> {
                b4.await(5, TimeUnit.SECONDS);
                String t = authClient.login("admin01", "Admin@Race1").bearerToken();
                return authClient.mintExportSession(t).authorized();
            });
            Future<Boolean> m2 = pool.submit(() -> {
                b4.await(5, TimeUnit.SECONDS);
                String t = authClient.login("admin01", "Admin@Race1").bearerToken();
                return authClient.mintExportSession(t).authorized();
            });
            assertTrue(m1.get(15, TimeUnit.SECONDS));
            assertTrue(m2.get(15, TimeUnit.SECONDS));
            assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM sessions WHERE actor=200 AND active=1"));
            assertTrue(countQuery(false, "SELECT COUNT(*) FROM core_sessions WHERE actor_user_id=200 AND active=1") >= 2L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void passwordCommittedAfterIntentBeforeArtifactCannotPublishOrReviveOnRelogin() throws Exception {
        var client = new TrustedAuthHttpClient(serverUri, clientSsl);
        String coreToken = client.login("admin01", "Admin@123").bearerToken();
        long version = client.viewOwnAccount(coreToken).profile().version();
        String oldExport = client.mintExportSession(coreToken).exportBearerToken();
        var reached = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var gated = new CatalogExportService(new ManagedStore(runtime::open, worker::open, auth, lease.epoch, p -> {
            if (p == ManagedStore.Point.AFTER_INTENT) {
                reached.countDown();
                assertTrue(release.await(15, TimeUnit.SECONDS), "INTENT gate timed out");
            }
        }), new FeeCatalogDAO(source::open), FINGERPRINT_KEY);
        var preview = gated.preview(oldExport, FILTER);
        String id = UUID.randomUUID().toString();
        var fields = new java.util.HashMap<String, String>(Map.of("id", id,
                "preview", preview.data().get("preview"), "codes", "A", "recipient", "Dev1", "purpose", "Regression"));
        fields.put("fingerprint", CatalogExportService.requestFingerprint(fields));
        var executor = Executors.newSingleThreadExecutor();
        try {
            var pending = executor.submit(() -> {
                try { return gated.create(oldExport, fields).outcome(); }
                catch (Rejected rejected) { return rejected.outcome; }
            });
            assertTrue(reached.await(10, TimeUnit.SECONDS));
            assertEquals(1, countQuery(true, "SELECT COUNT(*) FROM requests WHERE id=? AND state='INTENT'", id));
            assertEquals(Status.SIGNED_OUT,
                    client.changeOwnPassword(coreToken, version, "Admin@123", "Admin@Dev1", "Admin@Dev1").status());
            release.countDown();
            assertEquals(Outcome.DENIED, pending.get(15, TimeUnit.SECONDS));
            assertEquals(0, countQuery(true, "SELECT COUNT(*) FROM chunks WHERE request_id=?", id));
            assertEquals(0, countQuery(true, "SELECT COUNT(*) FROM requests WHERE id=? AND state='COMMITTED'", id));
            assertEquals(0, countQuery(true, "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'", id));
            String newCore = client.login("admin01", "Admin@Dev1").bearerToken();
            assertTrue(client.mintExportSession(newCore).authorized());
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> store.beginDownload(oldExport, id)).outcome);
            assertFalse(client.mintExportSession(coreToken).authorized());
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void threeWayLogoutPasswordAndExportRaceCannotLeaveStaleAuthority() throws Exception {
        var client = new TrustedAuthHttpClient(serverUri, clientSsl);
        // Separate core login lets password change commit even when the exporting login logs out first.
        String passwordCore = client.login("admin01", "Admin@123").bearerToken();
        String exportCore = client.login("admin01", "Admin@123").bearerToken();
        long version = client.viewOwnAccount(passwordCore).profile().version();
        String oldExport = client.mintExportSession(exportCore).exportBearerToken();
        var preview = exportService.preview(oldExport, FILTER);
        String id = UUID.randomUUID().toString();
        var fields = new java.util.HashMap<String, String>(Map.of("id", id,
                "preview", preview.data().get("preview"), "codes", "A", "recipient", "Dev1", "purpose", "ThreeWay"));
        fields.put("fingerprint", CatalogExportService.requestFingerprint(fields));
        var barrier = new CyclicBarrier(3);
        var executor = Executors.newFixedThreadPool(3);
        try {
            var exporting = executor.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try { return exportService.create(oldExport, fields).outcome(); }
                catch (Rejected rejected) { return rejected.outcome; }
            });
            var logout = executor.submit(() -> { barrier.await(5, TimeUnit.SECONDS); return client.logout(exportCore); });
            var password = executor.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                return client.changeOwnPassword(passwordCore, version, "Admin@123", "Admin@Dev1", "Admin@Dev1").status();
            });
            Outcome outcome = exporting.get(25, TimeUnit.SECONDS);
            assertTrue(logout.get(25, TimeUnit.SECONDS));
            assertEquals(Status.SIGNED_OUT, password.get(25, TimeUnit.SECONDS));
            assertTrue(outcome == Outcome.SUCCESS || outcome == Outcome.DENIED, "Unexpected outcome: " + outcome);
            assertFalse(client.mintExportSession(exportCore).authorized());
            assertFalse(client.mintExportSession(passwordCore).authorized());
            String newCore = client.login("admin01", "Admin@Dev1").bearerToken();
            assertTrue(client.mintExportSession(newCore).authorized());
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> store.beginDownload(oldExport, id)).outcome);
            if (outcome == Outcome.DENIED) {
                assertEquals(0, countQuery(true, "SELECT COUNT(*) FROM chunks WHERE request_id=?", id));
                assertEquals(0, countQuery(true, "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'", id));
            }
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void staleDemotedOrLockedAccountAndForgedTokensOrFieldsDenied() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        String adminCore = authClient.login("admin01", "Admin@123").bearerToken();
        String adminExport = authClient.mintExportSession(adminCore).exportBearerToken();

        // Forged security fields on POST /auth/export-session -> 400 VALIDATION_ERROR.
        var rawHttp = HttpClient.newBuilder().sslContext(clientSsl).build();
        for (String field : List.of("actor", "actorId", "role", "loginId", "sessionId", "owner", "username")) {
            var resp = rawHttp.send(
                    HttpRequest.newBuilder(serverUri.resolve("/auth/export-session"))
                            .header("Authorization", "Bearer " + adminCore)
                            .header("Content-Type", TrustedAuthWire.MIME)
                            .POST(HttpRequest.BodyPublishers.ofByteArray(TrustedAuthWire.encode(Map.of(field, "999"))))
                            .build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(400, resp.statusCode());
        }

        // Forged/malformed/missing bearer -> 403 DENIED.
        assertFalse(authClient.mintExportSession(TrustedAuthWire.generateBearerToken()).authorized());
        assertFalse(authClient.mintExportSession("bad").authorized());
        assertEquals(403, rawHttp.send(
                HttpRequest.newBuilder(serverUri.resolve("/auth/export-session")).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofByteArray()).statusCode());

        // DB role demotion ADMIN -> RESIDENT revokes both export token and future export minting!
        sql(false, "UPDATE users SET role='RESIDENT' WHERE id=200");
        assertFalse(authClient.mintExportSession(adminCore).authorized());
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, adminExport, false)).outcome);
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.guard(c, adminExport)).outcome);
        }

        // DB account lock on ACCOUNTANT revokes both export token and future export minting!
        String accCore = authClient.login("ketoan01", "Acc@12345").bearerToken();
        String accExport = authClient.mintExportSession(accCore).exportBearerToken();
        sql(false, "UPDATE users SET trang_thai='LOCKED' WHERE id=201");
        assertFalse(authClient.mintExportSession(accCore).authorized());
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, accExport, false)).outcome);
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.guard(c, accExport)).outcome);
        }
    }

    @Test
    void forcibleCrashRestartFencesActiveRevokedAndStaleCredentialStampWithoutResurrection() throws Exception {
        stopServer();
        int port = freePort();
        URI childUri = URI.create("https://localhost:" + port);
        Process child1 = startExportServerChild(port, temp.resolve("crash-server1.log"));
        String adminCore;
        String adminExportHash;
        String accExportHash;
        String admin2Export;
        String admin2ExportHash;
        String admin2LoginId;
        String reqId1;
        try (var exportClient = new ExportClient(childUri, clientSsl, temp.resolve("crash-journal"))) {
            var authClient = new TrustedAuthHttpClient(childUri, clientSsl);
            var remoteAuth = new RemoteAuthenticationService(authClient);
            assertEquals(AuthStatus.SUCCESS, remoteAuth.login("admin01", "Admin@123").status());
            adminCore = authClient.login("admin01", "Admin@123").bearerToken();
            assertEquals(Role.ADMIN, exportClient.authorizeFromCoreSession(remoteAuth).role());

            var preview = exportClient.preview(FILTER);
            var pending = exportClient.pending(preview.token(), List.of("A"), new Metadata("Crash R", "Crash P"));
            reqId1 = pending.id();
            assertEquals(Outcome.SUCCESS, exportClient.create(pending, preview.token(), List.of("A"), new Metadata("Crash R", "Crash P")).outcome());
            exportClient.download(reqId1, temp.resolve("before-crash.csv"));
            try (var c = admin(true); var q = c.prepareStatement("SELECT token_hash FROM sessions WHERE actor=200 AND active=1")) {
                try (var rs = q.executeQuery()) {
                    assertTrue(rs.next());
                    adminExportHash = rs.getString(1);
                }
            }

            // Logged-out ACCOUNTANT before crash.
            String accCore = authClient.login("ketoan01", "Acc@12345").bearerToken();
            String accExport = authClient.mintExportSession(accCore).exportBearerToken();
            accExportHash = ExportCsv.hash(accExport);
            assertTrue(authClient.logout(accCore));

            // admin02 changes password before crash -> stale credential_stamp.
            String admin2Core = authClient.login("admin02", "Admin@123").bearerToken();
            long admin2Version = authClient.viewOwnAccount(admin2Core).profile().version();
            admin2Export = authClient.mintExportSession(admin2Core).exportBearerToken();
            admin2ExportHash = ExportCsv.hash(admin2Export);
            try (var c = admin(true); var q = c.prepareStatement("SELECT login_id FROM sessions WHERE token_hash=?")) {
                q.setString(1, admin2ExportHash);
                try (var rs = q.executeQuery()) {
                    assertTrue(rs.next());
                    admin2LoginId = rs.getString(1);
                }
            }
            assertEquals(Status.SIGNED_OUT, authClient.changeOwnPassword(admin2Core, admin2Version, "Admin@123", "Admin@Pw2", "Admin@Pw2").status());

            // Simulate abrupt process crash (no shutdown hook).
            killChildForcibly(child1);
            child1 = startExportServerChild(port, temp.resolve("crash-server2.log"));

            // All pre-crash sessions & desktop cache are invalidated.
            assertTrue(remoteAuth.refreshCurrentUserFromServer().isEmpty());
            assertTrue(com.bluemoon.services.SessionContext.getCurrentUser().isEmpty());
            assertTrue(remoteAuth.mintExportTokenForCurrentSession().isEmpty());
            assertTrue(authClient.currentAccount(adminCore).isEmpty());
            assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());
            assertThrows(Rejected.class, () -> exportClient.download(reqId1, temp.resolve("after-crash-old.csv")));
            assertFalse(Files.exists(temp.resolve("after-crash-old.csv")));

            String epoch2 = queryEpoch();
            var rawHttp = HttpClient.newBuilder().sslContext(clientSsl).build();

            // Tampering managed.sessions (active=1, epoch=epoch2, future expires) cannot resurrect any pre-crash session.
            for (String hash : List.of(adminExportHash, accExportHash, admin2ExportHash)) {
                sql(true, "UPDATE sessions SET active=1, epoch=?, expires=UTC_TIMESTAMP(6)+INTERVAL 8 HOUR WHERE token_hash=?", epoch2, hash);
            }
            assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());
            assertEquals(403, rawHttp.send(
                    HttpRequest.newBuilder(childUri.resolve("/exports"))
                            .header("Authorization", "Bearer " + admin2Export)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()).statusCode());

            // Even tampering BOTH managed.sessions AND source.core_sessions (active=1, epoch=epoch2) CANNOT resurrect stale credential_stamp!
            sql(false, "UPDATE core_sessions SET active=1, epoch=? WHERE login_id=?", epoch2, admin2LoginId);
            assertEquals(403, rawHttp.send(
                    HttpRequest.newBuilder(childUri.resolve("/exports"))
                            .header("Authorization", "Bearer " + admin2Export)
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()).statusCode());

            // Same dual-table tamper cannot resurrect demoted or locked accounts either.
            sql(false, "UPDATE users SET role='RESIDENT' WHERE id=201");
            sql(false, "UPDATE core_sessions SET active=1, epoch=? WHERE actor_user_id=201", epoch2);
            sql(false, "UPDATE users SET trang_thai='LOCKED' WHERE id=200");
            sql(false, "UPDATE core_sessions SET active=1, epoch=? WHERE actor_user_id=200", epoch2);
            assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome());
        } finally {
            killChildForcibly(child1);
        }
    }

    @Test
    void multiWayLogoutReloginPasswordChangeExportMintRacesAndAdvisoryLockBusy() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        var pool = Executors.newFixedThreadPool(4);
        try {
            String currentPass = "Admin@123";
            for (int trial = 0; trial < 6; trial++) {
                final String curPass = currentPass;
                String nextPass = "Admin@R" + trial + "x";
                String coreA = authClient.login("admin01", curPass).bearerToken();
                String coreOther = authClient.login("admin01", curPass).bearerToken();
                long version = authClient.viewOwnAccount(coreA).profile().version();
                var barrier = new CyclicBarrier(3);

                Future<TrustedAuthHttpClient.ExportSessionWireResponse> mintFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return authClient.mintExportSession(coreA);
                });
                Future<Status> pwFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return authClient.changeOwnPassword(coreA, version, curPass, nextPass, nextPass).status();
                });
                Future<Boolean> logoutFuture = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return authClient.logout(coreA);
                });

                var mintResp = mintFuture.get(15, TimeUnit.SECONDS);
                Status pwStatus = pwFuture.get(15, TimeUnit.SECONDS);
                assertTrue(logoutFuture.get(15, TimeUnit.SECONDS));
                assertTrue(pwStatus == Status.SIGNED_OUT || pwStatus == Status.DENIED,
                        "Unexpected password status in 3-way race: " + pwStatus);

                if (pwStatus == Status.SIGNED_OUT) {
                    currentPass = nextPass;
                    assertTrue(authClient.currentAccount(coreOther).isPresent(),
                            "Non-initiating core session must survive per US-013");
                }
                assertTrue(authClient.currentAccount(coreA).isEmpty());
                assertFalse(authClient.mintExportSession(coreA).authorized());
                if (mintResp.authorized()) {
                    try (var c = store.open()) {
                        assertEquals(Outcome.DENIED, assertThrows(Rejected.class,
                                () -> auth.require(c, mintResp.exportBearerToken(), false)).outcome);
                        assertEquals(Outcome.DENIED, assertThrows(Rejected.class,
                                () -> auth.guard(c, mintResp.exportBearerToken())).outcome);
                    }
                }
            }

            // Concurrent ExportClient.authorizeFromCoreSession vs RemoteAuthenticationService login/relogin/logout.
            var remoteAuth = new RemoteAuthenticationService(authClient);
            try (var exportClient = new ExportClient(serverUri, clientSsl, temp.resolve("race-client-journal"))) {
                for (int trial = 0; trial < 4; trial++) {
                    assertEquals(AuthStatus.SUCCESS, remoteAuth.login("admin01", currentPass).status());
                    var barrier = new CyclicBarrier(2);
                    Future<Outcome> authzFuture = pool.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        try {
                            exportClient.authorizeFromCoreSession(remoteAuth);
                            return Outcome.SUCCESS;
                        } catch (Rejected r) {
                            return r.outcome;
                        }
                    });
                    final int mode = trial % 3;
                    final String passCopy = currentPass;
                    Future<Void> switchFuture = pool.submit(() -> {
                        barrier.await(5, TimeUnit.SECONDS);
                        if (mode == 0) {
                            remoteAuth.login("cudan01", "Res@12345");
                        } else if (mode == 1) {
                            remoteAuth.login("admin01", passCopy);
                        } else {
                            remoteAuth.logout();
                        }
                        return null;
                    });
                    Outcome outcome = authzFuture.get(15, TimeUnit.SECONDS);
                    switchFuture.get(15, TimeUnit.SECONDS);
                    assertTrue(outcome == Outcome.SUCCESS || outcome == Outcome.DENIED);
                    if (mode == 0 || mode == 2) {
                        assertEquals(Outcome.DENIED, exportClient.ownRequests().outcome(),
                                "Export client must not keep ADMIN token after switch to RESIDENT or logout");
                    }
                }
            }

            // Advisory lock contention: GET_LOCK held externally causes mintFromCoreAuthority -> BUSY and bridge -> empty.
            String coreToken = authClient.login("admin01", currentPass).bearerToken();
            var scope = coreAuth.authorizeExportScope(coreToken);
            assertTrue(scope.authorized());
            try (var holder = authStore.open()) {
                try (var q = holder.prepareStatement("SELECT GET_LOCK(CONCAT('bm-export-actor-session:', DATABASE(), ':', ?), 5)")) {
                    q.setLong(1, scope.authority().actorUserId());
                    try (var r = q.executeQuery()) {
                        assertTrue(r.next() && r.getInt(1) == 1);
                    }
                }
                try {
                    assertEquals(Outcome.BUSY, assertThrows(Rejected.class,
                            () -> auth.mintFromCoreAuthority(scope.authority())).outcome);
                    assertTrue(bridge.mintExportSession(scope.authority()).isEmpty());
                } finally {
                    try (var q = holder.prepareStatement("DO RELEASE_LOCK(CONCAT('bm-export-actor-session:', DATABASE(), ':', ?))")) {
                        q.setLong(1, scope.authority().actorUserId());
                        q.execute();
                    }
                }
            }
            assertTrue(bridge.mintExportSession(scope.authority()).isPresent());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentRevokeDuringActiveMultiChunkStreamingAbortsTransfer() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        var chunkCounter = new AtomicInteger();
        var pauseAtChunk2 = new AtomicBoolean(false);
        var enteredChunk2 = new AtomicReference<CountDownLatch>();
        var releaseChunk2 = new AtomicReference<CountDownLatch>();

        var hookedStore = new ManagedStore(runtime::open, worker::open, auth, lease.epoch, point -> {
            if (point == ManagedStore.Point.BEFORE_CHUNK && pauseAtChunk2.get() && chunkCounter.incrementAndGet() == 2) {
                CountDownLatch entered = enteredChunk2.get();
                CountDownLatch release = releaseChunk2.get();
                if (entered != null && release != null) {
                    entered.countDown();
                    assertTrue(release.await(10, TimeUnit.SECONDS));
                }
            }
        });
        var hookedExportSvc = new CatalogExportService(hookedStore, new FeeCatalogDAO(source::open), FINGERPRINT_KEY);
        var tls = ExportServerMain.tls(Path.of(System.getenv("ME_TLS_KEYSTORE")), System.getenv("ME_TLS_PASSWORD").toCharArray());

        try (var streamServer = new ExportHttpServer(new InetSocketAddress("127.0.0.1", 0), tls, lease, auth, hookedExportSvc, coreAuth)) {
            streamServer.start();
            URI streamUri = URI.create("https://127.0.0.1:" + streamServer.port());
            var rawHttp = HttpClient.newBuilder().sslContext(clientSsl).build();
            try {
                // Triggers: CORE_LOGOUT, EXPORT_LOGOUT, RELOGIN_MINT, CROSS_PROCESS_PASSWORD, DB_DEMOTE
                String[] modes = {"CORE_LOGOUT", "EXPORT_LOGOUT", "RELOGIN_MINT", "CROSS_PROCESS_PASSWORD", "DB_DEMOTE"};
                for (int i = 0; i < modes.length; i++) {
                    String mode = modes[i];
                    sql(false, "UPDATE users SET role='ADMIN', trang_thai='ACTIVE', password_hash=? WHERE id=200", adminPassHash);
                    String core1 = authClient.login("admin01", "Admin@123").bearerToken();
                    String coreOther = authClient.login("admin01", "Admin@123").bearerToken();
                    long ver = authClient.viewOwnAccount(coreOther).profile().version();
                    String export1 = authClient.mintExportSession(core1).exportBearerToken();
                    String reqId = createMultiChunkArtifact(export1, 4 * 65536);

                    chunkCounter.set(0);
                    var entered = new CountDownLatch(1);
                    var release = new CountDownLatch(1);
                    enteredChunk2.set(entered);
                    releaseChunk2.set(release);
                    pauseAtChunk2.set(true);

                    var scenarioPool = Executors.newSingleThreadExecutor();
                    var activeStream = new AtomicReference<java.io.InputStream>();
                    Future<byte[]> downloadFuture = null;
                    try {
                        downloadFuture = scenarioPool.submit(() -> {
                            var req = HttpRequest.newBuilder(streamUri.resolve("/exports/" + reqId + "/content"))
                                    .header("Authorization", "Bearer " + export1)
                                    .GET().build();
                            var resp = rawHttp.send(req, HttpResponse.BodyHandlers.ofInputStream());
                            assertEquals(200, resp.statusCode());
                            try (var in = resp.body()) {
                                activeStream.set(in);
                                return in.readAllBytes();
                            } finally {
                                activeStream.set(null);
                            }
                        });

                        assertTrue(entered.await(10, TimeUnit.SECONDS), "Stream did not reach chunk #2 for " + mode);
                        switch (mode) {
                            case "CORE_LOGOUT" -> assertTrue(authClient.logout(core1));
                            case "EXPORT_LOGOUT" -> {
                                var outResp = rawHttp.send(HttpRequest.newBuilder(streamUri.resolve("/session"))
                                        .header("Authorization", "Bearer " + export1).DELETE().build(),
                                        HttpResponse.BodyHandlers.ofByteArray());
                                assertEquals(200, outResp.statusCode());
                                assertTrue(authClient.currentAccount(core1).isPresent());
                            }
                            case "RELOGIN_MINT" -> {
                                String core2 = authClient.login("admin01", "Admin@123").bearerToken();
                                assertTrue(authClient.mintExportSession(core2).authorized());
                            }
                            case "CROSS_PROCESS_PASSWORD" -> {
                                assertEquals(Status.SIGNED_OUT, authClient.changeOwnPassword(
                                        coreOther, ver, "Admin@123", "Admin@Stream1", "Admin@Stream1").status());
                            }
                            case "DB_DEMOTE" -> sql(false, "UPDATE users SET role='RESIDENT' WHERE id=200");
                        }
                        release.countDown();

                        boolean incompleteOrFailed = false;
                        try {
                            byte[] received = downloadFuture.get(15, TimeUnit.SECONDS);
                            if (received.length < 4 * 65536) {
                                incompleteOrFailed = true;
                            }
                        } catch (java.util.concurrent.ExecutionException expected) {
                            incompleteOrFailed = true;
                        } catch (java.util.concurrent.TimeoutException timeout) {
                            downloadFuture.cancel(true);
                            var openStream = activeStream.getAndSet(null);
                            if (openStream != null) {
                                try {
                                    openStream.close();
                                } catch (IOException ignored) {
                                }
                            }
                            fail("Stream timed out instead of aborting promptly for " + mode, timeout);
                        }
                        assertTrue(incompleteOrFailed, "Stream must abort mid-transfer for " + mode);
                        assertEquals(0L, countQuery(true,
                                "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND phase='DOWNLOAD_RESPONSE_COMPLETED'", reqId),
                                "No DOWNLOAD_RESPONSE_COMPLETED allowed for " + mode);
                        assertTrue(countQuery(true,
                                "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND phase='DOWNLOAD_UNKNOWN'", reqId) >= 1L,
                                "Expected DOWNLOAD_UNKNOWN audit for " + mode);
                        assertEquals(0L, countQuery(true,
                                "SELECT COUNT(*) FROM download_leases WHERE request_id=?", reqId),
                                "Download lease must be deleted after aborted stream for " + mode);
                    } finally {
                        release.countDown();
                        if (downloadFuture != null) {
                            downloadFuture.cancel(true);
                        }
                        var openStream = activeStream.getAndSet(null);
                        if (openStream != null) {
                            try {
                                openStream.close();
                            } catch (IOException ignored) {
                            }
                        }
                        scenarioPool.shutdownNow();
                        assertTrue(scenarioPool.awaitTermination(5, TimeUnit.SECONDS),
                                "Download worker thread remained stuck after scenario " + mode);
                    }
                }

                // Also verify ExportClient.download cleans up staging .part file & refuses target file creation on mid-stream core logout.
                sql(false, "UPDATE users SET role='ADMIN', trang_thai='ACTIVE', password_hash=? WHERE id=200", adminPassHash);
                Path targetOut = temp.resolve("should-not-exist.csv");
                var oneChunkEntered = new CountDownLatch(1);
                var oneChunkRelease = new CountDownLatch(1);
                var oneChunkStore = new ManagedStore(runtime::open, worker::open, auth, lease.epoch, pt -> {
                    if (pt == ManagedStore.Point.BEFORE_CHUNK) {
                        oneChunkEntered.countDown();
                        assertTrue(oneChunkRelease.await(10, TimeUnit.SECONDS));
                    }
                });
                var oneChunkSvc = new CatalogExportService(oneChunkStore, new FeeCatalogDAO(source::open), FINGERPRINT_KEY);
                try (var oneChunkServer = new ExportHttpServer(new InetSocketAddress("127.0.0.1", 0), tls, lease, auth, oneChunkSvc, coreAuth)) {
                    oneChunkServer.start();
                    URI oneUri = URI.create("https://127.0.0.1:" + oneChunkServer.port());
                    var c2 = new TrustedAuthHttpClient(oneUri, clientSsl);
                    var ra2 = new RemoteAuthenticationService(c2);
                    assertEquals(AuthStatus.SUCCESS, ra2.login("admin01", "Admin@123").status());
                    Path j2 = temp.resolve("stream-client-j2");
                    var clientPool = Executors.newSingleThreadExecutor();
                    Future<Void> dlJob = null;
                    try (var ec2 = new ExportClient(oneUri, clientSsl, j2)) {
                        ec2.authorizeFromCoreSession(ra2);
                        var p2 = ec2.preview(FILTER);
                        var pend2 = ec2.pending(p2.token(), List.of("A"), new Metadata("S2", "S2"));
                        assertEquals(Outcome.SUCCESS, ec2.create(pend2, p2.token(), List.of("A"), new Metadata("S2", "S2")).outcome());
                        dlJob = clientPool.submit(() -> {
                            ec2.download(pend2.id(), targetOut);
                            return null;
                        });
                        assertTrue(oneChunkEntered.await(10, TimeUnit.SECONDS));
                        ra2.logout();
                        oneChunkRelease.countDown();
                        Future<Void> submitted = dlJob;
                        assertThrows(java.util.concurrent.ExecutionException.class, () -> submitted.get(15, TimeUnit.SECONDS));
                        assertFalse(Files.exists(targetOut));
                        try (var files = Files.list(j2)) {
                            assertEquals(0L, files.filter(f -> f.getFileName().toString().endsWith(".part")).count());
                        }
                        assertEquals(0L, countQuery(true,
                                "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND phase='DOWNLOAD_RESPONSE_COMPLETED'", pend2.id()));
                    } finally {
                        oneChunkRelease.countDown();
                        if (dlJob != null) {
                            dlJob.cancel(true);
                        }
                        clientPool.shutdownNow();
                        assertTrue(clientPool.awaitTermination(5, TimeUnit.SECONDS),
                                "ExportClient download worker thread remained stuck");
                    }
                }
            } finally {
                pauseAtChunk2.set(false);
                if (releaseChunk2.get() != null) {
                    releaseChunk2.get().countDown();
                }
            }
        }
    }

    @Test
    void coreSessionNotSubjectToExportEightHourTtlUnderAdvancedMySqlClock() throws Exception {
        // 1. Structural proof: core_sessions has no expires column.
        assertEquals(0L, countQuery(false,
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=? AND table_name='core_sessions' AND column_name='expires'",
                System.getenv("ME_TEST_SOURCE")));

        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        String coreToken = authClient.login("admin01", "Admin@123").bearerToken();
        String exportToken = authClient.mintExportSession(coreToken).exportBearerToken();

        Instant exportExpiry;
        try (var c = admin(true); var q = c.prepareStatement("SELECT expires FROM sessions WHERE token_hash=?")) {
            q.setString(1, ExportCsv.hash(exportToken));
            try (var rs = q.executeQuery()) {
                assertTrue(rs.next());
                exportExpiry = rs.getObject(1, java.time.LocalDateTime.class).toInstant(ZoneOffset.UTC);
            }
        }

        // Advance MySQL session clock to +24h (well past 8h export TTL).
        Instant plus24h = exportExpiry.plus(Duration.ofHours(16));
        ExportAuth agedAuth = new ExportAuth(at(accounts, plus24h), at(authStore, plus24h), at(core, plus24h), lease.epoch);
        TrustedAuthBackendService agedCore = new TrustedAuthBackendService(
                new MySqlTrustedAuthRepository(at(core, plus24h)::open), new ManagedExportScopeBridge(agedAuth), lease.epoch);

        try (var c = at(authStore, plus24h).open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> agedAuth.require(c, exportToken, false)).outcome);
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> agedAuth.guard(c, exportToken)).outcome);
        }
        assertFalse(agedCore.mintExportSession(coreToken).authorized());

        // Core session stays alive at +24h for currentAccount, viewOwnAccount, updateOwnName, and changeOwnPassword.
        assertTrue(agedCore.currentAccount(coreToken).authorized());
        var profile = agedCore.viewOwnAccount(coreToken);
        assertEquals(Status.SUCCESS, profile.status());
        var renamed = agedCore.updateOwnName(coreToken, profile.profile().version(), "Admin After 24h");
        assertEquals(Status.SUCCESS, renamed.status());
        assertEquals(Status.SIGNED_OUT, agedCore.changeOwnPassword(
                coreToken, renamed.profile().version(), "Admin@123", "Admin@24h", "Admin@24h").status());
        assertEquals(AuthStatus.SUCCESS, authClient.login("admin01", "Admin@24h").authResult().status());
    }

    @Test
    void residentCoreLoginRemainsValidWhileAllExportSurfacesDenied() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        String resCore = authClient.login("cudan01", "Res@12345").bearerToken();
        long sessionsBefore = countQuery(true, "SELECT COUNT(*) FROM sessions");

        // 1. Legacy POST /session on unified ExportHttpServer rejects RESIDENT without leaking managed.sessions or harming resCore.
        var rawHttp = HttpClient.newBuilder().sslContext(clientSsl).build();
        byte[] loginWire = ExportWire.encode(Map.of("username", "cudan01", "password", "Res@12345"));
        var legacyResp = rawHttp.send(HttpRequest.newBuilder(serverUri.resolve("/session"))
                .header("Content-Type", ExportWire.MIME)
                .POST(HttpRequest.BodyPublishers.ofByteArray(loginWire)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(403, legacyResp.statusCode());
        var legacyReply = ExportWire.decode(new java.io.ByteArrayInputStream(legacyResp.body()), 4096);
        assertEquals(Outcome.DENIED.name(), legacyReply.get("outcome"));
        assertEquals(sessionsBefore, countQuery(true, "SELECT COUNT(*) FROM sessions"));
        assertEquals(1L, countQuery(false, "SELECT COUNT(*) FROM core_sessions WHERE actor_user_id=202 AND active=1"));

        // 2. Direct export routes with RESIDENT core bearer -> 403 DENIED.
        for (HttpRequest req : List.of(
                HttpRequest.newBuilder(serverUri.resolve("/exports")).header("Authorization", "Bearer " + resCore).GET().build(),
                HttpRequest.newBuilder(serverUri.resolve("/catalog/previews")).header("Authorization", "Bearer " + resCore)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(ExportWire.encode(ExportWire.filter(FILTER)))).build(),
                HttpRequest.newBuilder(serverUri.resolve("/session")).header("Authorization", "Bearer " + resCore).DELETE().build())) {
            assertEquals(403, rawHttp.send(req, HttpResponse.BodyHandlers.ofByteArray()).statusCode());
        }

        // 3. Forged role=ADMIN on /auth/export-session -> 400 VALIDATION_ERROR; RESIDENT core session still works.
        var forgedResp = rawHttp.send(HttpRequest.newBuilder(serverUri.resolve("/auth/export-session"))
                .header("Authorization", "Bearer " + resCore)
                .header("Content-Type", TrustedAuthWire.MIME)
                .POST(HttpRequest.BodyPublishers.ofByteArray(TrustedAuthWire.encode(Map.of("role", "ADMIN")))).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(400, forgedResp.statusCode());
        assertEquals(sessionsBefore, countQuery(true, "SELECT COUNT(*) FROM sessions"));

        assertTrue(authClient.currentAccount(resCore).isPresent());
        var profile = authClient.viewOwnAccount(resCore);
        assertEquals(Status.SUCCESS, profile.status());
        assertEquals(Status.SUCCESS, authClient.updateOwnName(resCore, profile.profile().version(), "Cu Dan Hop Le").status());
    }

    @Test
    void failuresBetweenDbCommitAndHttpResponseReconcileCleanly() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);

        // 1. Lost JDBC commit ack during ExportAuth.mintFromCoreAuthority: committed login_id cannot resurrect on retry.
        String core1 = authClient.login("admin01", "Admin@123").bearerToken();
        var scope = coreAuth.authorizeExportScope(core1);
        assertTrue(scope.authorized());
        ExportAuth lostAckAuth = new ExportAuth(accounts::open, () -> loseCommitReply(authStore.open()), core::open, lease.epoch);
        assertThrows(SQLException.class, () -> lostAckAuth.mintFromCoreAuthority(scope.authority()));
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM sessions WHERE login_id=? AND active=1", scope.authority().loginId()));
        // Retrying mint on same login_id refuses resurrection!
        assertFalse(coreAuth.mintExportSession(core1).authorized());
        // Core session still works; logging out revokes both core_sessions and orphaned managed.sessions; relogin succeeds.
        assertTrue(authClient.currentAccount(core1).isPresent());
        assertTrue(authClient.logout(core1));
        assertEquals(0L, countQuery(true, "SELECT COUNT(*) FROM sessions WHERE login_id=? AND active=1", scope.authority().loginId()));
        String core2 = authClient.login("admin01", "Admin@123").bearerToken();
        assertTrue(authClient.mintExportSession(core2).authorized());

        // 2. Real MySQL POST /account/me/password commit followed by dropped HTTP response.
        String adminCorePw = authClient.login("admin01", "Admin@123").bearerToken();
        String adminExportPw = authClient.mintExportSession(adminCorePw).exportBearerToken();
        var realRepo = new MySqlTrustedAuthRepository(core::open);
        var pwTxAttempts = new AtomicInteger();
        var pwTxCommits = new AtomicInteger();
        var pwCommitted = new CountDownLatch(1);
        var cleanupEntered = new CountDownLatch(1);
        var allowCleanup = new CountDownLatch(1);
        var cleanupFinished = new CountDownLatch(1);
        var holdBeforeResponse = new CountDownLatch(1);
        var cleanupFailure = new AtomicReference<Throwable>();
        TrustedAuthRepository dropAfterPwRepo = new TrustedAuthRepository() {
            @Override
            public <T> T inLoginTransaction(String username, LoginWork<T> work) throws SQLException {
                return realRepo.inLoginTransaction(username, work);
            }
            @Override
            public Optional<LockedSessionAccount> resolveActiveSession(String tokenHash, String expectedEpoch) throws SQLException {
                return realRepo.resolveActiveSession(tokenHash, expectedEpoch);
            }
            @Override
            public Optional<String> revokeCoreSession(String tokenHash, String expectedEpoch) throws SQLException {
                return realRepo.revokeCoreSession(tokenHash, expectedEpoch);
            }
            @Override
            public <T> T inAccountTransaction(String tokenHash, String expectedEpoch, long expectedVersion, AccountWork<T> work)
                    throws SQLException {
                pwTxAttempts.incrementAndGet();
                T out = realRepo.inAccountTransaction(tokenHash, expectedEpoch, expectedVersion, work);
                pwTxCommits.incrementAndGet();
                pwCommitted.countDown();
                return out;
            }
        };
        ExportScopeBridge syncBridge = new ExportScopeBridge() {
            @Override
            public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
                return bridge.mintExportSession(authority);
            }
            @Override
            public void revokeExportToken(String exportBearerToken) {
                bridge.revokeExportToken(exportBearerToken);
            }
            @Override
            public void onCoreLogout(String loginId) {
                bridge.onCoreLogout(loginId);
            }
            @Override
            public void onPasswordCommitted(long actorUserId, String initiatingLoginId) {
                cleanupEntered.countDown();
                try {
                    if (!allowCleanup.await(20, TimeUnit.SECONDS)) {
                        cleanupFailure.compareAndSet(null, new AssertionError("Timed out waiting to release post-commit export cleanup"));
                        return;
                    }
                    bridge.onPasswordCommitted(actorUserId, initiatingLoginId);
                } catch (Throwable failure) {
                    cleanupFailure.compareAndSet(null, failure);
                    if (failure instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                } finally {
                    cleanupFinished.countDown();
                }
                try {
                    // Hold before TrustedAuthHttpServer writes the HTTP response until dropServer.close() aborts the connection.
                    holdBeforeResponse.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException expectedShutdown) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        var dropBackend = new TrustedAuthBackendService(dropAfterPwRepo, syncBridge, lease.epoch);
        var tls = ExportServerMain.tls(Path.of(System.getenv("ME_TLS_KEYSTORE")), System.getenv("ME_TLS_PASSWORD").toCharArray());
        var dropServer = new TrustedAuthHttpServer(new InetSocketAddress("127.0.0.1", 0), tls, dropBackend);
        var dropServerClosed = new AtomicBoolean(false);
        dropServer.start();
        var pwExec = Executors.newSingleThreadExecutor();
        try {
            URI dropUri = URI.create("https://127.0.0.1:" + dropServer.port());
            // Bounded timeout with headroom for BCrypt(12) + MySQL TLS commit + deterministic post-commit synchronization.
            var dropClient = new TrustedAuthHttpClient(dropUri, clientSsl, Duration.ofSeconds(5), Duration.ofSeconds(30));
            var remoteAuth = new RemoteAuthenticationService(dropClient);
            var remoteAccount = new RemotePersonalAccountService(dropClient, remoteAuth);
            assertEquals(AuthStatus.SUCCESS, remoteAuth.login("admin01", "Admin@123").status());
            long ver = remoteAccount.view().profile().version();

            var pwFuture = pwExec.submit(() ->
                    remoteAccount.changePassword(new PasswordChangeForm(ver, "Admin@123", "Admin@Drop1", "Admin@Drop1")));
            assertTrue(pwCommitted.await(20, TimeUnit.SECONDS), "Password change DB transaction did not commit in time");
            assertTrue(cleanupEntered.await(20, TimeUnit.SECONDS), "Post-commit export cleanup hook was not reached in time");

            // Durable authorization fence must reject immediately after DB commit, BEFORE best-effort cleanup finishes.
            assertEquals(1, pwTxAttempts.get(), "Must never auto-retry password change");
            assertEquals(1, pwTxCommits.get(), "Must never auto-retry password change");
            assertEquals(ver + 1, countQuery(false, "SELECT version FROM users WHERE id=200"));
            assertEquals(1L, countQuery(true, "SELECT active FROM sessions WHERE token_hash=?", ExportCsv.hash(adminExportPw)),
                    "Precondition: managed.sessions.active must still be 1 before best-effort cleanup executes");
            try (var c = store.open()) {
                assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, adminExportPw, false)).outcome);
            }
            try (var c = store.open()) {
                assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> {
                    try (var ignored = auth.guard(c, adminExportPw)) {
                        fail("Durable fence must reject export guard immediately after password commit");
                    }
                }).outcome);
            }
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> exportService.preview(adminExportPw, FILTER)).outcome);

            // Allow best-effort cleanup to finish deterministically, then drop the HTTP server before any response is written.
            allowCleanup.countDown();
            assertTrue(cleanupFinished.await(20, TimeUnit.SECONDS), "Best-effort export cleanup did not finish in time");
            assertNull(cleanupFailure.get(), () -> "Unexpected post-commit export cleanup failure: " + cleanupFailure.get());
            assertEquals(0L, countQuery(true, "SELECT active FROM sessions WHERE token_hash=?", ExportCsv.hash(adminExportPw)));
            assertFalse(pwFuture.isDone(), "Client must still await HTTP response until simulated post-commit response drop");

            if (dropServerClosed.compareAndSet(false, true)) {
                dropServer.close();
            }
            holdBeforeResponse.countDown();

            var lostRes = pwFuture.get(20, TimeUnit.SECONDS);
            assertEquals(Status.SYSTEM_ERROR, lostRes.status());
            assertEquals(1, pwTxAttempts.get(), "Must never auto-retry password change");
            assertEquals(1, pwTxCommits.get(), "Must never auto-retry password change");
            assertTrue(com.bluemoon.services.SessionContext.getCurrentUser().isEmpty());
            assertEquals(ver + 1, countQuery(false, "SELECT version FROM users WHERE id=200"));
            assertEquals(0L, countQuery(true, "SELECT active FROM sessions WHERE token_hash=?", ExportCsv.hash(adminExportPw)));
            try (var c = store.open()) {
                assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, adminExportPw, false)).outcome);
            }
            assertEquals(AuthStatus.SUCCESS, authClient.login("admin01", "Admin@Drop1").authResult().status());
        } finally {
            allowCleanup.countDown();
            holdBeforeResponse.countDown();
            if (dropServerClosed.compareAndSet(false, true)) {
                dropServer.close();
            }
            pwExec.shutdownNow();
            pwExec.awaitTermination(5, TimeUnit.SECONDS);
        }

        // 3. Real MySQL POST /exports commit followed by dropped HTTP response (AFTER_COMMIT) -> resolve reconciles without duplicate audit.
        int fixedPort = freePort();
        URI fixedUri = URI.create("https://127.0.0.1:" + fixedPort);
        var afterCommitStore = new ManagedStore(runtime::open, worker::open, auth, lease.epoch, point -> {
            if (point == ManagedStore.Point.AFTER_COMMIT) {
                throw new IOException("Simulated response drop after DB commit");
            }
        });
        var afterCommitSvc = new CatalogExportService(afterCommitStore, new FeeCatalogDAO(source::open), FINGERPRINT_KEY);
        var expServer1 = new ExportHttpServer(new InetSocketAddress("127.0.0.1", fixedPort), tls, lease, auth, afterCommitSvc, coreAuth);
        expServer1.start();
        Path journal = temp.resolve("after-commit-journal");
        ExportClient.Pending pending;
        try (var ec1 = new ExportClient(fixedUri, clientSsl, journal)) {
            var ac = new TrustedAuthHttpClient(fixedUri, clientSsl);
            var ra = new RemoteAuthenticationService(ac);
            assertEquals(AuthStatus.SUCCESS, ra.login("admin01", "Admin@Drop1").status());
            assertEquals(Role.ADMIN, ec1.authorizeFromCoreSession(ra).role());
            var prev = ec1.preview(FILTER);
            pending = ec1.pending(prev.token(), List.of("A"), new Metadata("CommitDrop", "Reconcile"));
            var createReply = ec1.create(pending, prev.token(), List.of("A"), new Metadata("CommitDrop", "Reconcile"));
            assertEquals(Outcome.UNKNOWN, createReply.outcome());
            assertTrue(ec1.pending().isPresent(), "Journal pending entry must survive UNKNOWN outcome");
        } finally {
            expServer1.close();
        }
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM requests WHERE id=? AND state='COMMITTED'", pending.id()));
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'", pending.id()));

        // Reconnect on same endpoint and reconcile via resolve().
        try (var expServer2 = new ExportHttpServer(new InetSocketAddress("127.0.0.1", fixedPort), tls, lease, auth, exportService, coreAuth);
             var ec2 = new ExportClient(fixedUri, clientSsl, journal)) {
            expServer2.start();
            var ac2 = new TrustedAuthHttpClient(fixedUri, clientSsl);
            var ra2 = new RemoteAuthenticationService(ac2);
            assertEquals(AuthStatus.SUCCESS, ra2.login("admin01", "Admin@Drop1").status());
            assertEquals(Role.ADMIN, ec2.authorizeFromCoreSession(ra2).role());
            var resolved = ec2.resolve(pending);
            assertEquals(Outcome.SUCCESS, resolved.outcome());
            assertEquals("COMMITTED", resolved.data().get("state"));
            assertTrue(ec2.pending().isEmpty());
            assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'", pending.id()));
        }
    }

    @Test
    void cleanupAndReconcilePreserveDurableSessionsAndLedgers() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);

        // Active sessions (admin01), logged-out sessions (ketoan01), expired export session (admin02), plus old-epoch rows.
        String coreAdmin = authClient.login("admin01", "Admin@123").bearerToken();
        String exportAdmin = authClient.mintExportSession(coreAdmin).exportBearerToken();
        String coreAcc = authClient.login("ketoan01", "Acc@12345").bearerToken();
        assertTrue(authClient.mintExportSession(coreAcc).authorized());
        assertTrue(authClient.logout(coreAcc));

        String coreAdmin2 = authClient.login("admin02", "Admin@123").bearerToken();
        String exportAdmin2 = authClient.mintExportSession(coreAdmin2).exportBearerToken();
        sql(true, "UPDATE sessions SET expires=UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE token_hash=?", ExportCsv.hash(exportAdmin2));
        sql(false, "INSERT INTO core_sessions VALUES(REPEAT('e',64),?,203,'admin02','ADMIN',?,1)",
                UUID.randomUUID().toString(), UUID.randomUUID().toString());
        sql(true, "INSERT INTO sessions(token_hash,login_id,actor,role,credential_stamp,epoch,active,expires) VALUES(REPEAT('f',64),?,203,'ADMIN',?, ?,0,UTC_TIMESTAMP(6)-INTERVAL 10 HOUR)",
                UUID.randomUUID().toString(), "0".repeat(64), UUID.randomUUID().toString());

        // Requests: expired unleased, expired with active lease, fresh committed, abandoned INTENT.
        String reqExpiredUnleased = createMultiChunkArtifact(exportAdmin, 1024);
        String reqExpiredLeased = createMultiChunkArtifact(exportAdmin, 1024);
        String reqFresh = createMultiChunkArtifact(exportAdmin, 1024);
        sql(true, "UPDATE requests SET expires=UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE WHERE id IN (?,?)",
                reqExpiredUnleased, reqExpiredLeased);
        String activeLeaseId = UUID.randomUUID().toString();
        String expiredLeaseId = UUID.randomUUID().toString();
        sql(true, "INSERT INTO download_leases VALUES(?,?,UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE)", activeLeaseId, reqExpiredLeased);
        sql(true, "INSERT INTO download_leases VALUES(?,?,UTC_TIMESTAMP(6)-INTERVAL 5 MINUTE)", expiredLeaseId, reqFresh);

        String reqAbandoned = UUID.randomUUID().toString();
        try (var c = store.open()) {
            assertTrue(ManagedStore.requestLock(c, reqAbandoned));
            store.admit(c, exportAdmin, reqAbandoned, "1".repeat(64));
        }

        // Expired + active previews.
        exportService.preview(exportAdmin, FILTER);
        String expiredPreviewLogin = UUID.randomUUID().toString();
        sql(true, "INSERT INTO previews VALUES(?,REPEAT('a',64),'2026-12-14','ALL','ALL',REPEAT('b',64),UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE)",
                expiredPreviewLogin);

        long coreSessionsBefore = countQuery(false, "SELECT COUNT(*) FROM core_sessions");
        long managedSessionsBefore = countQuery(true, "SELECT COUNT(*) FROM sessions");
        long requestsBefore = countQuery(true, "SELECT COUNT(*) FROM requests");
        long sourceAuditBefore = countQuery(false, "SELECT COUNT(*) FROM audit_logs");
        long managedAuditBefore = countQuery(true, "SELECT COUNT(*) FROM audit_logs");

        store.reconcileAbandoned();
        store.cleanup();
        store.cleanup();

        assertEquals(coreSessionsBefore, countQuery(false, "SELECT COUNT(*) FROM core_sessions"));
        assertEquals(managedSessionsBefore, countQuery(true, "SELECT COUNT(*) FROM sessions"));
        assertEquals(requestsBefore, countQuery(true, "SELECT COUNT(*) FROM requests"));
        assertEquals(sourceAuditBefore, countQuery(false, "SELECT COUNT(*) FROM audit_logs"));
        assertTrue(countQuery(true, "SELECT COUNT(*) FROM audit_logs") >= managedAuditBefore);

        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM requests WHERE id=? AND state='EXPIRED'", reqExpiredUnleased));
        assertEquals(0L, countQuery(true, "SELECT COUNT(*) FROM chunks WHERE request_id=?", reqExpiredUnleased));
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM requests WHERE id=? AND state='COMMITTED'", reqExpiredLeased));
        assertTrue(countQuery(true, "SELECT COUNT(*) FROM chunks WHERE request_id=?", reqExpiredLeased) > 0L);
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM requests WHERE id=? AND state='COMMITTED'", reqFresh));
        assertTrue(countQuery(true, "SELECT COUNT(*) FROM chunks WHERE request_id=?", reqFresh) > 0L);
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM requests WHERE id=? AND state='FAILED'", reqAbandoned));

        assertEquals(0L, countQuery(true, "SELECT COUNT(*) FROM download_leases WHERE id=?", expiredLeaseId));
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM download_leases WHERE id=?", activeLeaseId));
        assertEquals(0L, countQuery(true, "SELECT COUNT(*) FROM previews WHERE login_id=?", expiredPreviewLogin));
        assertEquals(1L, countQuery(true, "SELECT COUNT(*) FROM previews"));

        // Active core + export sessions still work; expired/logged-out login_ids cannot resurrect.
        assertTrue(authClient.currentAccount(coreAdmin).isPresent());
        assertNotNull(store.beginDownload(exportAdmin, reqFresh));
        assertFalse(authClient.mintExportSession(coreAcc).authorized());
        assertFalse(authClient.mintExportSession(coreAdmin2).authorized());

        // Scoped worker principal cannot delete sessions, requests, audit_logs, or source.core_sessions.
        String srcDb = System.getenv("ME_TEST_SOURCE");
        try (var wc = worker.open(); var st = wc.createStatement()) {
            for (String stmt : List.of(
                    "DELETE FROM sessions",
                    "DELETE FROM requests",
                    "DELETE FROM audit_logs",
                    "DELETE FROM " + srcDb + ".core_sessions")) {
                var ex = assertThrows(SQLException.class, () -> st.execute(stmt));
                assertTrue(Set.of(1044, 1142).contains(ex.getErrorCode()), ex.getMessage());
            }
        }
    }

    @Test
    void additionalNegativeCoverageOnUnifiedEndpointAndGuard() throws Exception {
        var authClient = new TrustedAuthHttpClient(serverUri, clientSsl);
        var rawHttp = HttpClient.newBuilder().sslContext(clientSsl).build();

        // 1. ExportHttpServer POST /session positive & negative paths.
        var badFmt = rawHttp.send(HttpRequest.newBuilder(serverUri.resolve("/session"))
                .header("Content-Type", ExportWire.MIME)
                .POST(HttpRequest.BodyPublishers.ofByteArray(ExportWire.encode(Map.of("username", "a", "password", "123"))))
                .build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(400, badFmt.statusCode());

        var wrongPass = rawHttp.send(HttpRequest.newBuilder(serverUri.resolve("/session"))
                .header("Content-Type", ExportWire.MIME)
                .POST(HttpRequest.BodyPublishers.ofByteArray(ExportWire.encode(Map.of("username", "admin01", "password", "WrongPass1"))))
                .build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(403, wrongPass.statusCode());

        var forgedField = rawHttp.send(HttpRequest.newBuilder(serverUri.resolve("/session"))
                .header("Content-Type", ExportWire.MIME)
                .POST(HttpRequest.BodyPublishers.ofByteArray(ExportWire.encode(Map.of("username", "admin01", "password", "Admin@123", "role", "ADMIN"))))
                .build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(400, forgedField.statusCode());

        var okSession = rawHttp.send(HttpRequest.newBuilder(serverUri.resolve("/session"))
                .header("Content-Type", ExportWire.MIME)
                .POST(HttpRequest.BodyPublishers.ofByteArray(ExportWire.encode(Map.of("username", "ketoan01", "password", "Acc@12345"))))
                .build(), HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, okSession.statusCode());
        var okData = ExportWire.decode(new java.io.ByteArrayInputStream(okSession.body()), 8192);
        String accExportOnly = okData.get("token");
        assertTrue(TrustedAuthWire.isValidBearerFormat(accExportOnly));
        assertTrue(authClient.currentAccount(accExportOnly).isEmpty());
        assertEquals(Status.DENIED, authClient.viewOwnAccount(accExportOnly).status());
        assertEquals(200, rawHttp.send(HttpRequest.newBuilder(serverUri.resolve("/exports"))
                .header("Authorization", "Bearer " + accExportOnly).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()).statusCode());

        // 2. ManagedExportScopeBridge negative paths.
        assertTrue(bridge.mintExportSession(null).isEmpty());
        bridge.revokeExportToken(null);
        bridge.revokeExportToken("bad-token");
        bridge.onCoreLogout(null);
        bridge.onCoreLogout("  ");
        bridge.onPasswordCommitted(0L, "ignored");

        // 3. ExportAuth.require & guard mismatch tampering: sessions.role='RESIDENT', users.role mismatch, core_sessions.username/epoch mismatch.
        String adminCore = authClient.login("admin01", "Admin@123").bearerToken();
        String adminExport = authClient.mintExportSession(adminCore).exportBearerToken();
        String exportHash = ExportCsv.hash(adminExport);

        sql(true, "UPDATE sessions SET role='RESIDENT' WHERE token_hash=?", exportHash);
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, adminExport, false)).outcome);
        }
        sql(true, "UPDATE sessions SET role='ADMIN' WHERE token_hash=?", exportHash);

        sql(false, "UPDATE users SET role='ACCOUNTANT' WHERE id=200");
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, adminExport, false)).outcome);
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.guard(c, adminExport)).outcome);
        }
        sql(false, "UPDATE users SET role='ADMIN' WHERE id=200");

        sql(false, "UPDATE core_sessions SET username='tampered' WHERE actor_user_id=200");
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, adminExport, false)).outcome);
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.guard(c, adminExport)).outcome);
        }
        sql(false, "UPDATE core_sessions SET username='admin01' WHERE actor_user_id=200");

        sql(false, "UPDATE core_sessions SET epoch=? WHERE actor_user_id=200", UUID.randomUUID().toString());
        try (var c = store.open()) {
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.require(c, adminExport, false)).outcome);
            assertEquals(Outcome.DENIED, assertThrows(Rejected.class, () -> auth.guard(c, adminExport)).outcome);
        }
    }

    private static int freePort() throws IOException {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static String queryEpoch() throws Exception {
        try (var c = admin(true); var st = c.createStatement(); var rs = st.executeQuery("SELECT epoch FROM backend_epoch WHERE id=1")) {
            assertTrue(rs.next());
            return rs.getString(1);
        }
    }

    private static ExportDatabase.Connections at(ExportDatabase db, Instant instant) {
        return () -> {
            var c = db.open();
            try (var q = c.prepareStatement("SET timestamp=?")) {
                q.setBigDecimal(1, java.math.BigDecimal.valueOf(instant.getEpochSecond())
                        .add(java.math.BigDecimal.valueOf(instant.getNano(), 9)));
                q.execute();
            }
            return c;
        };
    }

    private static Connection loseCommitReply(Connection connection) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
            try {
                Object value = method.invoke(connection, args);
                if ("commit".equals(method.getName())) {
                    throw new SQLException("TEST lost commit acknowledgement", "08S01");
                }
                return value;
            } catch (java.lang.reflect.InvocationTargetException wrapped) {
                throw wrapped.getCause();
            }
        });
    }

    private static void killChildForcibly(Process child) throws Exception {
        if (child == null) {
            return;
        }
        child.destroyForcibly();
        assertTrue(child.waitFor(10, TimeUnit.SECONDS));
        child.getInputStream().close();
        Thread reader = CHILD_COLLECTORS.remove(child);
        if (reader != null) {
            reader.join(5000);
        }
    }

    private static boolean SetOutcomeAllowed(Outcome outcome) {
        return outcome == Outcome.SUCCESS || outcome == Outcome.DENIED;
    }

    private String captureBearer(TrustedAuthHttpClient authClient, String user, String pass) throws Exception {
        return authClient.login(user, pass).bearerToken();
    }

    private String createMultiChunkArtifact(String exportToken, int sizeBytes) throws Exception {
        try (var c = store.open()) {
            String id = UUID.randomUUID().toString();
            assertTrue(ManagedStore.requestLock(c, id));
            store.admit(c, exportToken, id, "0".repeat(64));
            var md = ExportCsv.sha();
            byte[] chunk = new byte[65536];
            Arrays.fill(chunk, (byte) 'x');
            for (int left = sizeBytes; left > 0; left -= Math.min(left, chunk.length)) {
                md.update(chunk, 0, Math.min(left, chunk.length));
            }
            store.reserve(c, exportToken, id, new ExportCsv.Count(sizeBytes, HexFormat.of().formatHex(md.digest())), 100);
            store.commit(c, exportToken, id, out -> {
                for (int left = sizeBytes; left > 0; left -= Math.min(left, chunk.length)) {
                    out.write(chunk, 0, Math.min(left, chunk.length));
                }
            }, () -> { });
            return id;
        }
    }

    private static final Map<Process, Thread> CHILD_COLLECTORS = new ConcurrentHashMap<>();

    private static Process startExportServerChild(int port, Path log) throws Exception {
        Path javaBin = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
        var pb = new ProcessBuilder(javaBin.toString(), "-cp", System.getProperty("java.class.path"), ExportServerMain.class.getName());
        pb.environment().put("ME_PORT", Integer.toString(port));
        pb.redirectErrorStream(true);
        Process child = pb.start();
        Thread reader = new Thread(() -> {
            try (var lines = new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = lines.readLine()) != null) {
                    Files.writeString(log, line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                }
            } catch (IOException ignored) { }
        }, "core-export-child-log");
        reader.setDaemon(true);
        CHILD_COLLECTORS.put(child, reader);
        reader.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            if (Files.exists(log) && Files.readString(log).contains("MANAGED_EXPORT_READY")) {
                return child;
            }
            if (!child.isAlive()) {
                fail("ExportServerMain failed to start: " + (Files.exists(log) ? Files.readString(log) : ""));
            }
            Thread.sleep(50);
        }
        stopChild(child);
        throw new AssertionError("ExportServerMain startup timeout");
    }

    private static void stopChild(Process child) throws Exception {
        if (child == null) {
            return;
        }
        child.destroy();
        if (!child.waitFor(10, TimeUnit.SECONDS)) {
            child.destroyForcibly();
            assertTrue(child.waitFor(10, TimeUnit.SECONDS));
        }
        child.getInputStream().close();
        Thread reader = CHILD_COLLECTORS.remove(child);
        if (reader != null) {
            reader.join(5000);
        }
    }
}
