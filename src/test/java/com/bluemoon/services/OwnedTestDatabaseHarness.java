package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Ownership-verified ephemeral MySQL database and user harness for integration tests (PR #72 security guard).
 *
 * <p>Security invariants:
 * <ul>
 *   <li>A {@code _test} name suffix is NEVER sufficient proof that a database may be dropped, and a
 *       saved username/host is NEVER sufficient proof that a MySQL account may be dropped.</li>
 *   <li>The externally configured/shared database in {@code BLUEMOON_DB_URL} is unconditionally
 *       protected and NEVER dropped, recreated, or modified by this harness.</li>
 *   <li>Every managed database is created with {@code CREATE DATABASE} (WITHOUT {@code IF NOT EXISTS})
 *       under an exclusive MySQL advisory lock, stamped on the same locked connection with a singleton
 *       {@code bm_harness_ownership} table carrying a 256-bit {@code run_token}, per-database 256-bit
 *       {@code ownership_nonce}, {@code status} ({@code PROVISIONING} -> {@code CONFIRMED}),
 *       {@code harness_class}, {@code database_name}, {@code @@server_uuid}, and {@code role_tag},
 *       and registered as confirmed-owned only after read-back verification succeeds.</li>
 *   <li>Every managed user is created with {@code CREATE USER ... ATTRIBUTE '{...}'} (WITHOUT
 *       {@code IF NOT EXISTS}), immediately verified via live secret-password authentication +
 *       {@code INFORMATION_SCHEMA.USER_ATTRIBUTES} (and {@code mysql.user} salted-hash/timestamp
 *       snapshot when readable), and registered BEFORE any {@code GRANT} statement executes so
 *       partial GRANT failure never leaks an untracked account.</li>
 *   <li>Every {@code DROP DATABASE} and {@code DROP USER} executes through a single choke point on a
 *       single connection while holding an in-JVM resource lock and a MySQL session advisory lock
 *       ({@code GET_LOCK(..., 0)}, fail-closed if busy). Immediately before the destructive statement,
 *       ownership is re-verified at the destructive boundary on that SAME connection (holding InnoDB
 *       {@code SELECT ... FOR SHARE} MDL/row lock right up to the DDL packet for DBs and readable
 *       {@code mysql.user} rows, plus live authentication + {@code USER_ATTRIBUTES} proof for users).</li>
 *   <li>Fail-closed policy: if ownership proof is missing, tampered, replaced, or lock-contended,
 *       no destructive SQL is executed and a {@link ManualCleanupNotice} is recorded instead.</li>
 *   <li>Architectural note on MySQL DDL: MySQL 8.x has no predicated {@code DROP DATABASE ... WHERE}
 *       or {@code DROP USER ... WHERE}, and DDL implicitly commits active transactions before acquiring
 *       {@code MDL_EXCLUSIVE}. Exclusive {@code GET_LOCK} eliminates concurrent harness/cooperating
 *       cleanup races and {@code SELECT ... FOR SHARE} on the same connection eliminates the
 *       multi-connection TOCTOU window, but an uncooperative privileged DBA bypassing {@code GET_LOCK}
 *       is outside the MySQL engine's atomic-DDL guarantee.</li>
 * </ul>
 */
final class OwnedTestDatabaseHarness {
    static final String OWNERSHIP_TABLE = "bm_harness_ownership";
    static final String STATUS_PROVISIONING = "PROVISIONING";
    static final String STATUS_CONFIRMED = "CONFIRMED";

    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[a-z0-9_]{1,64}$");
    private static final Pattern SAFE_CONFIGURED_DB = Pattern.compile("^[A-Za-z0-9_]{1,64}$");
    private static final Pattern SAFE_USER = Pattern.compile("^[a-z0-9_]{1,32}$");
    private static final Pattern SAFE_OWNER_CLASS = Pattern.compile("^[A-Za-z0-9_.$]{1,120}$");
    private static final Pattern SAFE_ROLE_TAG = Pattern.compile("^[A-Za-z0-9_]{1,32}$");
    private static final Pattern SAFE_GLOBAL_PRIVS = Pattern.compile("^[A-Z_, ]{1,120}$");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();
    private static final ConcurrentHashMap<String, Object> JVM_RESOURCE_LOCKS = new ConcurrentHashMap<>();

    @FunctionalInterface
    interface ConnectionProvider {
        Connection open(DatabaseConfig cfg) throws SQLException;
    }

    @FunctionalInterface
    interface StampHook {
        void beforeStamp(String databaseName) throws SQLException;
    }

    @FunctionalInterface
    interface ProvisioningHook {
        void afterProvisioningStamp(String databaseName) throws SQLException;
    }

    @FunctionalInterface
    interface GrantHook {
        void beforeGrant(String username, String databaseName) throws SQLException;
    }

    @FunctionalInterface
    interface DestructiveBoundaryHook {
        void beforeDestructiveExecute(String resourceName) throws SQLException;
    }

    record OwnedDatabase(String name, String roleTag, String serverUuid, boolean allowNegativeName) { }

    record OwnedUser(String username, String password) { }

    record ManualCleanupNotice(String resourceType, String resourceName, String serverUuid, String reason) { }

    private record ManagedDatabase(OwnedDatabase handle, String ownershipNonce, String expectedStatus) { }

    private record OwnedUserRecord(
            String username,
            String host,
            String password,
            String accountNonce,
            String serverUuid,
            String authPluginSnapshot,
            String authStringHexSnapshot,
            String passwordLastChangedSnapshot) {
        boolean hasMysqlUserSnapshot() {
            return authPluginSnapshot != null
                    && authStringHexSnapshot != null
                    && passwordLastChangedSnapshot != null;
        }
    }

    private final DatabaseConfig config;
    private final ConnectionProvider connections;
    private final String ownerClass;
    private final String protectedConfiguredDb;
    private final String serverUuid;
    private final String runToken;
    private final Map<String, ManagedDatabase> ownedDatabases = new LinkedHashMap<>();
    private final Map<String, ManagedDatabase> provisioningDatabases = new LinkedHashMap<>();
    private final Map<String, OwnedUserRecord> ownedUsers = new LinkedHashMap<>();
    private final Map<String, ManualCleanupNotice> manualCleanupNotices = new LinkedHashMap<>();
    private String latestOwnedUser;

    private OwnedTestDatabaseHarness(DatabaseConfig config, ConnectionProvider connections, String ownerClass,
                                     String protectedConfiguredDb, String serverUuid, String runToken) {
        this.config = config;
        this.connections = connections;
        this.ownerClass = ownerClass;
        this.protectedConfiguredDb = protectedConfiguredDb;
        this.serverUuid = serverUuid;
        this.runToken = runToken;
    }

    /**
     * Validates configuration and live MySQL 8.x server identity before any DDL is permitted.
     * Never drops, creates, or mutates the configured database.
     */
    static OwnedTestDatabaseHarness initialize(DatabaseConfig config, String ownerClass) throws SQLException {
        return initialize(config, ownerClass, cfg -> new DatabaseConnection(cfg).getConnection());
    }

    /** Package-private seam allowing deterministic unit fault-injection with proxy connections. */
    static OwnedTestDatabaseHarness initialize(DatabaseConfig config, String ownerClass,
                                               ConnectionProvider connections) throws SQLException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(connections, "connections");
        validateOwnerClass(ownerClass);
        String catalog;
        String serverUuid;
        try (var c = connections.open(config)) {
            int major = c.getMetaData().getDatabaseMajorVersion();
            if (major != 8) {
                throw new SecurityException("Refused harness initialization: MySQL 8.x required, found " + major);
            }
            catalog = c.getCatalog();
            validateConfiguredDatabaseName(catalog);
            serverUuid = readServerUuid(c);
        }
        return new OwnedTestDatabaseHarness(config, connections, ownerClass, catalog, serverUuid, generateTokenHex(32));
    }

    static void validateOwnerClass(String ownerClass) {
        if (ownerClass == null || !SAFE_OWNER_CLASS.matcher(ownerClass).matches()) {
            throw new IllegalArgumentException("Invalid harness owner class");
        }
    }

    static void validateConfiguredDatabaseName(String name) {
        if (name == null || !SAFE_CONFIGURED_DB.matcher(name).matches()) {
            throw new SecurityException("Refused harness initialization: invalid configured database name: " + name);
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith("_test") || lower.contains("demo") || lower.contains("prod")) {
            throw new SecurityException("Refused harness initialization: configured database must be a non-demo/non-prod *_test schema: " + name);
        }
    }

    static void validateManagedDatabaseName(String name, String protectedConfiguredDb, boolean allowNegativeName) {
        if (name == null || !SAFE_IDENTIFIER.matcher(name).matches()) {
            throw new SecurityException("Refused database name: invalid identifier: " + name);
        }
        if (!name.endsWith("_test")) {
            throw new SecurityException("Refused database name: must end with _test: " + name);
        }
        if (protectedConfiguredDb != null && name.equalsIgnoreCase(protectedConfiguredDb)) {
            throw new SecurityException("Refused operation on protected configured/shared database: " + name);
        }
        if (!allowNegativeName && (name.contains("demo") || name.contains("prod"))) {
            throw new SecurityException("Refused database name containing demo/prod: " + name);
        }
    }

    static String serverRootUrl(String jdbcUrl) {
        Objects.requireNonNull(jdbcUrl, "jdbcUrl");
        if (!jdbcUrl.startsWith("jdbc:mysql://")) {
            throw new IllegalArgumentException("Invalid MySQL JDBC URL");
        }
        return jdbcUrl.replaceFirst("(jdbc:mysql://[^/?]+)/[^/?]*(\\?.*|$)", "$1/$2");
    }

    static String databaseLockName(String databaseName) {
        return "bm_hdb_" + sha256Hex(databaseName).substring(0, 48);
    }

    static String userLockName(String username, String host) {
        return "bm_husr_" + sha256Hex(username + "@" + host).substring(0, 48);
    }

    String protectedConfiguredDb() { return protectedConfiguredDb; }
    String serverUuid() { return serverUuid; }
    String ownerClass() { return ownerClass; }
    String runToken() { return runToken; }
    List<String> ownedDatabaseNames() { return List.copyOf(ownedDatabases.keySet()); }
    String ownedUserName() { return latestOwnedUser; }
    List<String> ownedUserNames() { return List.copyOf(ownedUsers.keySet()); }
    List<ManualCleanupNotice> manualCleanupNotices() { return List.copyOf(manualCleanupNotices.values()); }

    String urlFor(String database) {
        return config.url().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");
    }

    DatabaseConnection adminConnectionFor(String ownedDatabase) {
        requireConfirmedOwned(ownedDatabase);
        return new DatabaseConnection(config.withUrl(urlFor(ownedDatabase)));
    }

    /** Creates a brand-new unique harness-owned database and stamps/verifies ownership. */
    String createOwnedDatabase(String prefix, String roleTag) throws SQLException {
        return createOwnedDatabaseExact(uniqueDatabaseName(prefix), roleTag, false, null, null);
    }

    /** Creates a brand-new unique harness-owned database whose name intentionally contains demo/prod/unlisted for negative guard tests. */
    String createOwnedNegativeGuardDatabase(String prefix, String roleTag) throws SQLException {
        return createOwnedDatabaseExact(uniqueDatabaseName(prefix), roleTag, true, null, null);
    }

    /** Package-private seam for testing collision and mid-setup failure safety. */
    String createOwnedDatabaseExact(String name, String roleTag, boolean allowNegativeName,
                                    StampHook stampHook) throws SQLException {
        return createOwnedDatabaseExact(name, roleTag, allowNegativeName, stampHook, null);
    }

    /** Package-private seam supporting fault-injection both before stamping and between PROVISIONING and CONFIRMED. */
    String createOwnedDatabaseExact(String name, String roleTag, boolean allowNegativeName,
                                    StampHook stampHook, ProvisioningHook provisioningHook) throws SQLException {
        validateManagedDatabaseName(name, protectedConfiguredDb, allowNegativeName);
        if (roleTag == null || !SAFE_ROLE_TAG.matcher(roleTag).matches()) {
            throw new IllegalArgumentException("Invalid roleTag");
        }
        if (ownedDatabases.containsKey(name) || provisioningDatabases.containsKey(name)) {
            throw new SecurityException("Database already registered in this harness: " + name);
        }

        String lockKey = databaseLockName(name);
        synchronized (resourceLock(lockKey)) {
            try (var c = connections.open(config)) {
                acquireServerLock(c, lockKey, "DATABASE", name);
                try {
                    verifyLiveServerIdentity(c);
                    // CREATE DATABASE without IF NOT EXISTS: atomically fails if any pre-existing database has this name.
                    try (var s = c.createStatement()) {
                        s.execute("CREATE DATABASE `" + name + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
                    }

                    // CREATE DATABASE succeeded. Record a manual-cleanup notice until server-side ownership proof is stamped.
                    recordManualCleanup("DATABASE", name,
                            "CREATE DATABASE succeeded before ownership metadata confirmation completed; "
                                    + "inspect manually and do not auto-drop without verified ownership.");

                    if (stampHook != null) {
                        stampHook.beforeStamp(name);
                    }

                    String ownershipNonce = generateTokenHex(32);
                    var handle = new OwnedDatabase(name, roleTag, serverUuid, allowNegativeName);
                    var provisioning = new ManagedDatabase(handle, ownershipNonce, STATUS_PROVISIONING);
                    stampOwnershipMetadataOnConnection(c, provisioning);
                    verifyOwnershipOnConnection(c, provisioning, false);
                    provisioningDatabases.put(name, provisioning);

                    if (provisioningHook != null) {
                        provisioningHook.afterProvisioningStamp(name);
                    }

                    promoteOwnershipToConfirmedOnConnection(c, provisioning);
                    var confirmed = new ManagedDatabase(handle, ownershipNonce, STATUS_CONFIRMED);
                    verifyOwnershipOnConnection(c, confirmed, false);
                    provisioningDatabases.remove(name);
                    ownedDatabases.put(name, confirmed);
                    clearManualCleanup("DATABASE", name);
                    return name;
                } finally {
                    releaseServerLockQuietly(c, lockKey);
                }
            }
        }
    }

    /** Verifies live ownership, drops the owned database, recreates it cleanly, and re-stamps ownership. */
    void recreateOwnedDatabase(String name) throws SQLException {
        ManagedDatabase existing = requireConfirmedOwned(name);
        dropOwnedDatabase(name);
        createOwnedDatabaseExact(name, existing.handle().roleTag(), existing.handle().allowNegativeName(), null, null);
    }

    /**
     * Drops a confirmed-owned database on a single locked connection with destructive-boundary re-verification.
     */
    void dropOwnedDatabase(String name) throws SQLException {
        dropOwnedDatabaseWithHook(name, null);
    }

    /**
     * Package-private seam allowing deterministic race probes between pre-flight check and destructive execution.
     */
    void dropOwnedDatabaseWithHook(String name, DestructiveBoundaryHook beforeDestructiveHook) throws SQLException {
        ManagedDatabase managed = validateDropCandidate(name, false);
        executeVerifiedDatabaseDrop(managed, beforeDestructiveHook);
    }

    /** Verifies every ownership invariant without executing DROP DATABASE. */
    OwnedDatabase verifyDropAuthorized(String name) throws SQLException {
        ManagedDatabase managed = validateDropCandidate(name, false);
        try (var c = connections.open(config)) {
            verifyOwnershipOnConnection(c, managed, false);
        }
        return managed.handle();
    }

    /** Creates a unique per-run least-privilege user granted SELECT, INSERT on ONLY confirmed owned databases. */
    OwnedUser createOwnedLimitedUser(List<String> grantedOwnedDatabases) throws SQLException {
        return createOwnedLimitedUserInternal(null, grantedOwnedDatabases, null);
    }

    /** Package-private seam for fault-injection during GRANT after CREATE USER succeeds. */
    OwnedUser createOwnedLimitedUserWithGrantHook(List<String> grantedOwnedDatabases, GrantHook grantHook) throws SQLException {
        return createOwnedLimitedUserInternal(null, grantedOwnedDatabases, grantHook);
    }

    /** Package-private seam for reproducing exact-username account replacement probes with a second owning harness. */
    OwnedUser createOwnedLimitedUserExact(String exactUsername, List<String> grantedOwnedDatabases) throws SQLException {
        if (exactUsername == null || !SAFE_USER.matcher(exactUsername).matches()) {
            throw new SecurityException("Invalid explicit username: " + exactUsername);
        }
        return createOwnedLimitedUserInternal(exactUsername, grantedOwnedDatabases, null);
    }

    /**
     * Package-private test-only helper for creating an ownership-verified temporary admin account
     * (e.g., CREATE USER without GRANT OPTION for reproducing partial-GRANT safety probes without unguarded DROP USER).
     */
    OwnedUser createOwnedTestAdminUser(String prefix, String globalPrivileges) throws SQLException {
        if (prefix == null || !SAFE_USER.matcher(prefix).matches()) {
            throw new SecurityException("Invalid user prefix: " + prefix);
        }
        if (globalPrivileges == null || !SAFE_GLOBAL_PRIVS.matcher(globalPrivileges).matches()
                || globalPrivileges.contains("GRANT OPTION")) {
            throw new SecurityException("Invalid or unsafe test privilege clause");
        }
        String username = prefix + "_" + generateTokenHex(6);
        if (!SAFE_USER.matcher(username).matches()) {
            throw new SecurityException("Invalid generated username");
        }
        String password = "It-" + generateTokenHex(16);
        String accountNonce = generateTokenHex(32);
        String host = "%";
        String lockKey = userLockName(username, host);
        synchronized (resourceLock(lockKey)) {
            try (var c = connections.open(config)) {
                acquireServerLock(c, lockKey, "USER", username + "@" + host);
                try {
                    verifyLiveServerIdentity(c);
                    OwnedUserRecord record = createAndRegisterOwnedUserOnConnection(c, username, host, password, accountNonce);
                    try (var s = c.createStatement()) {
                        s.execute("GRANT " + globalPrivileges + " ON *.* TO '" + record.username() + "'@'" + record.host() + "'");
                    }
                    return new OwnedUser(record.username(), record.password());
                } finally {
                    releaseServerLockQuietly(c, lockKey);
                }
            }
        }
    }

    private OwnedUser createOwnedLimitedUserInternal(String explicitUsername,
                                                     List<String> grantedOwnedDatabases,
                                                     GrantHook grantHook) throws SQLException {
        Objects.requireNonNull(grantedOwnedDatabases, "grantedOwnedDatabases");
        if (grantedOwnedDatabases.isEmpty()) {
            throw new IllegalArgumentException("At least one owned database must be granted");
        }
        if (latestOwnedUser != null && ownedUsers.containsKey(latestOwnedUser)) {
            throw new IllegalStateException("Owned limited user already created for this harness");
        }
        for (var db : grantedOwnedDatabases) {
            verifyDropAuthorized(db);
        }
        String username = explicitUsername != null ? explicitUsername : "bm_bk_" + generateTokenHex(6);
        if (!SAFE_USER.matcher(username).matches()) {
            throw new SecurityException("Invalid generated username");
        }
        String password = "It-" + generateTokenHex(16);
        String accountNonce = generateTokenHex(32);
        String host = "%";
        String lockKey = userLockName(username, host);

        synchronized (resourceLock(lockKey)) {
            try (var c = connections.open(config)) {
                acquireServerLock(c, lockKey, "USER", username + "@" + host);
                try {
                    verifyLiveServerIdentity(c);
                    // Record proven creation and ownership identity BEFORE executing any GRANT statement.
                    OwnedUserRecord record = createAndRegisterOwnedUserOnConnection(c, username, host, password, accountNonce);
                    try (var s = c.createStatement()) {
                        for (var db : grantedOwnedDatabases) {
                            if (grantHook != null) {
                                grantHook.beforeGrant(record.username(), db);
                            }
                            s.execute("GRANT SELECT, INSERT ON `" + db.replace("_", "\\_") + "`.* TO '"
                                    + record.username() + "'@'" + record.host() + "'");
                        }
                    }
                    return new OwnedUser(record.username(), record.password());
                } finally {
                    releaseServerLockQuietly(c, lockKey);
                }
            }
        }
    }

    /** Drops a specific owned user ONLY after verifying cryptographic account ownership at the destructive boundary. */
    void dropOwnedUser(String username) throws SQLException {
        dropOwnedUserWithHook(username, null);
    }

    /** Package-private seam allowing deterministic race probes between user ownership check and DROP USER. */
    void dropOwnedUserWithHook(String username, DestructiveBoundaryHook beforeDestructiveHook) throws SQLException {
        if (username == null || !SAFE_USER.matcher(username).matches()) {
            throw new SecurityException("Refused DROP USER: invalid username: " + username);
        }
        OwnedUserRecord record = ownedUsers.get(username);
        if (record == null) {
            throw new SecurityException("Refused DROP USER: user is not confirmed as owned by this harness run: " + username);
        }
        executeVerifiedUserDrop(record, beforeDestructiveHook);
    }

    /**
     * Cleans up ONLY resources with valid, live-verified ownership created by this harness run.
     * Safe to invoke even if setup failed partway: unconfirmed, pre-existing, tampered, or replaced
     * resources are never blindly dropped; failures are surfaced and recorded in {@link #manualCleanupNotices()}.
     */
    void cleanupOwnedResources() throws SQLException {
        Exception firstFailure = null;
        for (var name : new ArrayList<>(ownedDatabases.keySet())) {
            try {
                dropOwnedDatabase(name);
            } catch (SQLException | RuntimeException failure) {
                firstFailure = accumulateFailure(firstFailure, failure);
            }
        }
        for (var name : new ArrayList<>(provisioningDatabases.keySet())) {
            try {
                ManagedDatabase managed = validateDropCandidate(name, true);
                executeVerifiedDatabaseDrop(managed, null);
            } catch (SQLException | RuntimeException failure) {
                firstFailure = accumulateFailure(firstFailure, failure);
            }
        }
        for (var username : new ArrayList<>(ownedUsers.keySet())) {
            try {
                dropOwnedUser(username);
            } catch (SQLException | RuntimeException failure) {
                firstFailure = accumulateFailure(firstFailure, failure);
            }
        }
        if (firstFailure instanceof SecurityException se) {
            throw se;
        }
        if (firstFailure instanceof SQLException sql) {
            throw sql;
        }
        if (firstFailure != null) {
            throw new SQLException(firstFailure.getMessage(), firstFailure);
        }
    }

    private ManagedDatabase validateDropCandidate(String name, boolean allowProvisioning) {
        if (name == null || !SAFE_IDENTIFIER.matcher(name).matches() || !name.endsWith("_test")) {
            throw new SecurityException("Refused DROP DATABASE: invalid or non-_test identifier: " + name);
        }
        if (name.equalsIgnoreCase(protectedConfiguredDb)) {
            throw new SecurityException("Refused DROP DATABASE on protected configured/shared database: " + name);
        }
        ManagedDatabase managed = ownedDatabases.get(name);
        if (managed == null && allowProvisioning) {
            managed = provisioningDatabases.get(name);
        }
        if (managed == null) {
            throw new SecurityException("Refused DROP DATABASE: database is not confirmed as owned by this harness run: " + name);
        }
        return managed;
    }

    /**
     * Single destructive choke point for DROP DATABASE.
     * Holds JVM lock + MySQL GET_LOCK on ONE connection, runs pre-flight verification, runs optional
     * race-probe hook, then re-verifies ownership under InnoDB SELECT ... FOR SHARE MDL/row lock on
     * that SAME connection immediately before executing DROP DATABASE.
     */
    private void executeVerifiedDatabaseDrop(ManagedDatabase managed,
                                             DestructiveBoundaryHook beforeDestructiveHook) throws SQLException {
        String name = managed.handle().name();
        String lockKey = databaseLockName(name);
        synchronized (resourceLock(lockKey)) {
            try (var c = connections.open(config)) {
                acquireServerLock(c, lockKey, "DATABASE", name);
                try {
                    // Stage 1: pre-flight live ownership verification on this locked connection.
                    verifyServerLockHeldByCurrentConnection(c, lockKey, "DATABASE", name);
                    verifyOwnershipOnConnection(c, managed, false);

                    // Optional test seam to simulate external tampering/replacement right before destructive execution.
                    if (beforeDestructiveHook != null) {
                        beforeDestructiveHook.beforeDestructiveExecute(name);
                    }

                    // Stage 2: destructive-boundary verification under SELECT ... FOR SHARE on the EXACT SAME connection.
                    boolean previousAutoCommit = c.getAutoCommit();
                    boolean inTransaction = false;
                    try {
                        c.setAutoCommit(false);
                        inTransaction = true;
                        verifyServerLockHeldByCurrentConnection(c, lockKey, "DATABASE", name);
                        verifyOwnershipOnConnection(c, managed, true);
                        try (var s = c.createStatement()) {
                            // Single DROP DATABASE statement in the entire harness (never IF EXISTS).
                            // Executed directly on the locked connection with no separate COMMIT/UNLOCK round-trip.
                            s.execute("DROP DATABASE `" + name + "`");
                        }
                        inTransaction = false;
                    } catch (SQLException | RuntimeException failure) {
                        if (inTransaction) {
                            rollbackQuietly(c);
                        }
                        recordManualCleanup("DATABASE", name,
                                "DROP DATABASE aborted (fail-closed): " + failure.getMessage());
                        throw failure;
                    } finally {
                        restoreAutoCommitQuietly(c, previousAutoCommit);
                    }

                    ownedDatabases.remove(name);
                    provisioningDatabases.remove(name);
                    clearManualCleanup("DATABASE", name);
                } catch (SQLException | RuntimeException failure) {
                    recordManualCleanup("DATABASE", name,
                            "DROP DATABASE refused (fail-closed): " + failure.getMessage());
                    throw failure;
                } finally {
                    releaseServerLockQuietly(c, lockKey);
                }
            }
        }
    }

    /**
     * Single destructive choke point for DROP USER.
     * Verifies both live secret-password authentication + USER_ATTRIBUTES cryptographic metadata AND
     * (when mysql.user was readable at creation) mysql.user salted hash/timestamp/attributes under
     * SELECT ... FOR SHARE on the SAME locked admin connection immediately before DROP USER.
     */
    private void executeVerifiedUserDrop(OwnedUserRecord record,
                                         DestructiveBoundaryHook beforeDestructiveHook) throws SQLException {
        String resourceLabel = record.username() + "@" + record.host();
        String lockKey = userLockName(record.username(), record.host());
        synchronized (resourceLock(lockKey)) {
            try (var c = connections.open(config)) {
                acquireServerLock(c, lockKey, "USER", resourceLabel);
                try {
                    // Stage 1: pre-flight account identity & ownership verification.
                    verifyServerLockHeldByCurrentConnection(c, lockKey, "USER", resourceLabel);
                    verifyLiveServerIdentity(c);
                    verifyUserOwnership(c, record, false);

                    // Optional test seam to simulate external account replacement right before destructive execution.
                    if (beforeDestructiveHook != null) {
                        beforeDestructiveHook.beforeDestructiveExecute(record.username());
                    }

                    // Stage 2: destructive-boundary re-verification on the EXACT SAME locked connection.
                    // Verify live credentials + USER_ATTRIBUTES first, then lock mysql.user row (if readable) right up to DROP USER.
                    verifyLiveUserAuthenticationAndAttributes(record);

                    boolean previousAutoCommit = c.getAutoCommit();
                    boolean inTransaction = false;
                    try {
                        if (record.hasMysqlUserSnapshot()) {
                            c.setAutoCommit(false);
                            inTransaction = true;
                            verifyServerLockHeldByCurrentConnection(c, lockKey, "USER", resourceLabel);
                            verifyLiveServerIdentity(c);
                            verifyMysqlUserSnapshotOnConnection(c, record, true);
                        } else {
                            verifyServerLockHeldByCurrentConnection(c, lockKey, "USER", resourceLabel);
                            verifyLiveServerIdentity(c);
                        }
                        try (var s = c.createStatement()) {
                            // Single DROP USER statement in the entire harness (never IF EXISTS).
                            s.execute("DROP USER '" + record.username() + "'@'" + record.host() + "'");
                        }
                        inTransaction = false;
                    } catch (SQLException | RuntimeException failure) {
                        if (inTransaction) {
                            rollbackQuietly(c);
                        }
                        recordManualCleanup("USER", resourceLabel,
                                "DROP USER aborted (fail-closed): " + failure.getMessage());
                        throw failure;
                    } finally {
                        restoreAutoCommitQuietly(c, previousAutoCommit);
                    }

                    ownedUsers.remove(record.username());
                    if (record.username().equals(latestOwnedUser)) {
                        latestOwnedUser = ownedUsers.isEmpty() ? null
                                : new ArrayList<>(ownedUsers.keySet()).get(ownedUsers.size() - 1);
                    }
                    clearManualCleanup("USER", resourceLabel);
                } catch (SQLException | RuntimeException failure) {
                    recordManualCleanup("USER", resourceLabel,
                            "DROP USER refused (fail-closed): " + failure.getMessage());
                    throw failure;
                } finally {
                    releaseServerLockQuietly(c, lockKey);
                }
            }
        }
    }

    private OwnedUserRecord createAndRegisterOwnedUserOnConnection(Connection c, String username, String host,
                                                                   String password, String accountNonce) throws SQLException {
        String attributeJson = buildUserAttributeJson(ownerClass, runToken, accountNonce, serverUuid);
        String resourceLabel = username + "@" + host;
        try (var s = c.createStatement()) {
            // CREATE USER without IF NOT EXISTS: never adopts a pre-existing MySQL account.
            s.execute("CREATE USER '" + username + "'@'" + host + "' IDENTIFIED BY '" + password
                    + "' ATTRIBUTE '" + attributeJson + "'");
        }

        // CREATE USER succeeded. Mark pending manual cleanup until live ownership proof is confirmed and recorded.
        recordManualCleanup("USER", resourceLabel,
                "CREATE USER succeeded before ownership verification completed; inspect manually before dropping.");

        String plugin = null;
        String authHex = null;
        String passwordLastChanged = null;
        try {
            var snapshot = readMysqlUserSnapshot(c, username, host, false);
            verifyUserAttributeFields(snapshot.harnessClass(), snapshot.runToken(), snapshot.accountNonce(),
                    snapshot.serverUuid(), accountNonce, resourceLabel);
            plugin = snapshot.plugin();
            authHex = snapshot.authStringHex();
            passwordLastChanged = snapshot.passwordLastChanged();
        } catch (SQLException e) {
            if (!isAccessDenied(e)) {
                throw e;
            }
            // Limited admin without SELECT on mysql.user: rely on live secret-password auth + USER_ATTRIBUTES proof.
        }

        var record = new OwnedUserRecord(username, host, password, accountNonce, serverUuid,
                plugin, authHex, passwordLastChanged);
        // Live authentication + INFORMATION_SCHEMA.USER_ATTRIBUTES proof works even with zero schema grants.
        verifyLiveUserAuthenticationAndAttributes(record);
        ownedUsers.put(username, record);
        latestOwnedUser = username;
        clearManualCleanup("USER", resourceLabel);
        return record;
    }

    private ManagedDatabase requireConfirmedOwned(String name) {
        ManagedDatabase managed = name == null ? null : ownedDatabases.get(name);
        if (managed == null) {
            throw new SecurityException("Database is not confirmed as owned by this harness run: " + name);
        }
        return managed;
    }

    private void stampOwnershipMetadataOnConnection(Connection c, ManagedDatabase managed) throws SQLException {
        verifyLiveServerIdentity(c);
        String dbName = managed.handle().name();
        try (var s = c.createStatement()) {
            s.execute("CREATE TABLE `" + dbName + "`.`" + OWNERSHIP_TABLE + "` ("
                    + "id TINYINT NOT NULL PRIMARY KEY, "
                    + "status VARCHAR(16) NOT NULL, "
                    + "harness_class VARCHAR(120) NOT NULL, "
                    + "run_token CHAR(64) NOT NULL, "
                    + "ownership_nonce CHAR(64) NOT NULL, "
                    + "database_name VARCHAR(64) NOT NULL, "
                    + "server_uuid VARCHAR(64) NOT NULL, "
                    + "role_tag VARCHAR(32) NOT NULL, "
                    + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                    + "CONSTRAINT chk_bm_harness_singleton CHECK (id = 1)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        }
        try (var ps = c.prepareStatement("INSERT INTO `" + dbName + "`.`" + OWNERSHIP_TABLE + "` "
                + "(id, status, harness_class, run_token, ownership_nonce, database_name, server_uuid, role_tag) "
                + "VALUES (1, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, STATUS_PROVISIONING);
            ps.setString(2, ownerClass);
            ps.setString(3, runToken);
            ps.setString(4, managed.ownershipNonce());
            ps.setString(5, dbName);
            ps.setString(6, managed.handle().serverUuid());
            ps.setString(7, managed.handle().roleTag());
            ps.executeUpdate();
        }
    }

    private void promoteOwnershipToConfirmedOnConnection(Connection c, ManagedDatabase provisioning) throws SQLException {
        verifyLiveServerIdentity(c);
        String dbName = provisioning.handle().name();
        boolean previousAutoCommit = c.getAutoCommit();
        boolean inTransaction = false;
        try {
            c.setAutoCommit(false);
            inTransaction = true;
            // Use transactional DELETE + INSERT (matching CREATE/SELECT/INSERT/DELETE privileges; no UPDATE required).
            try (var del = c.prepareStatement("DELETE FROM `" + dbName + "`.`" + OWNERSHIP_TABLE + "` "
                    + "WHERE id = 1 AND status = ? AND harness_class = ? "
                    + "AND run_token = ? AND ownership_nonce = ? AND database_name = ? AND server_uuid = ? AND role_tag = ?")) {
                del.setString(1, STATUS_PROVISIONING);
                del.setString(2, ownerClass);
                del.setString(3, runToken);
                del.setString(4, provisioning.ownershipNonce());
                del.setString(5, dbName);
                del.setString(6, provisioning.handle().serverUuid());
                del.setString(7, provisioning.handle().roleTag());
                int deleted = del.executeUpdate();
                if (deleted != 1) {
                    throw new SecurityException("Failed to confirm ownership metadata for " + dbName);
                }
            }
            try (var ins = c.prepareStatement("INSERT INTO `" + dbName + "`.`" + OWNERSHIP_TABLE + "` "
                    + "(id, status, harness_class, run_token, ownership_nonce, database_name, server_uuid, role_tag) "
                    + "VALUES (1, ?, ?, ?, ?, ?, ?, ?)")) {
                ins.setString(1, STATUS_CONFIRMED);
                ins.setString(2, ownerClass);
                ins.setString(3, runToken);
                ins.setString(4, provisioning.ownershipNonce());
                ins.setString(5, dbName);
                ins.setString(6, provisioning.handle().serverUuid());
                ins.setString(7, provisioning.handle().roleTag());
                ins.executeUpdate();
            }
            c.commit();
            inTransaction = false;
        } catch (SQLException | RuntimeException failure) {
            if (inTransaction) {
                rollbackQuietly(c);
            }
            throw failure;
        } finally {
            restoreAutoCommitQuietly(c, previousAutoCommit);
        }
    }

    private void verifyOwnershipOnConnection(Connection c, ManagedDatabase managed, boolean lockForShare) throws SQLException {
        String dbName = managed.handle().name();
        String liveUuid = verifyLiveServerIdentity(c);
        if (!managed.handle().serverUuid().equals(liveUuid)) {
            throw new SecurityException("Refused DROP DATABASE: server UUID mismatch for " + dbName);
        }
        try (var ps = c.prepareStatement("SELECT COUNT(*) FROM information_schema.TABLES "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?")) {
            ps.setString(1, dbName);
            ps.setString(2, OWNERSHIP_TABLE);
            try (var rs = ps.executeQuery()) {
                if (!rs.next() || rs.getInt(1) != 1) {
                    throw new SecurityException("Refused DROP DATABASE: missing ownership table in " + dbName);
                }
            }
        }
        String query = "SELECT id, status, harness_class, run_token, ownership_nonce, database_name, server_uuid, role_tag "
                + "FROM `" + dbName + "`.`" + OWNERSHIP_TABLE + "`"
                + (lockForShare ? " FOR SHARE" : "");
        try (var s = c.createStatement(); var rs = s.executeQuery(query)) {
            if (!rs.next()) {
                throw new SecurityException("Refused DROP DATABASE: empty ownership table in " + dbName);
            }
            int id = rs.getInt(1);
            String rowStatus = rs.getString(2);
            String rowClass = rs.getString(3);
            String rowToken = rs.getString(4);
            String rowNonce = rs.getString(5);
            String rowDb = rs.getString(6);
            String rowUuid = rs.getString(7);
            String rowRole = rs.getString(8);
            if (rs.next()) {
                throw new SecurityException("Refused DROP DATABASE: multiple ownership rows in " + dbName);
            }
            if (id != 1
                    || !managed.expectedStatus().equals(rowStatus)
                    || !ownerClass.equals(rowClass)
                    || !constantTimeEquals(runToken, rowToken)
                    || !constantTimeEquals(managed.ownershipNonce(), rowNonce)
                    || !dbName.equals(rowDb)
                    || !liveUuid.equals(rowUuid)
                    || !managed.handle().roleTag().equals(rowRole)) {
                throw new SecurityException("Refused DROP DATABASE: ownership metadata mismatch for " + dbName);
            }
        }
    }

    private void verifyUserOwnership(Connection adminConnection, OwnedUserRecord record, boolean lockForShare) throws SQLException {
        if (record.hasMysqlUserSnapshot()) {
            verifyMysqlUserSnapshotOnConnection(adminConnection, record, lockForShare);
        }
        verifyLiveUserAuthenticationAndAttributes(record);
    }

    private void verifyMysqlUserSnapshotOnConnection(Connection c, OwnedUserRecord record, boolean lockForShare) throws SQLException {
        String resourceLabel = record.username() + "@" + record.host();
        MysqlUserSnapshot live;
        try {
            live = readMysqlUserSnapshot(c, record.username(), record.host(), lockForShare);
        } catch (SQLException e) {
            throw new SecurityException("Refused DROP USER: failed to verify mysql.user identity snapshot for " + resourceLabel, e);
        }
        if (!Objects.equals(record.authPluginSnapshot(), live.plugin())
                || !constantTimeEquals(record.authStringHexSnapshot(), live.authStringHex())
                || !Objects.equals(record.passwordLastChangedSnapshot(), live.passwordLastChanged())) {
            throw new SecurityException("Refused DROP USER: mysql.user credentials/identity changed or account replaced for " + resourceLabel);
        }
        verifyUserAttributeFields(live.harnessClass(), live.runToken(), live.accountNonce(),
                live.serverUuid(), record.accountNonce(), resourceLabel);
    }

    private record MysqlUserSnapshot(
            String plugin,
            String authStringHex,
            String passwordLastChanged,
            String harnessClass,
            String runToken,
            String accountNonce,
            String serverUuid) { }

    private MysqlUserSnapshot readMysqlUserSnapshot(Connection c, String username, String host, boolean lockForShare) throws SQLException {
        String sql = "SELECT plugin, HEX(authentication_string), CAST(password_last_changed AS CHAR), "
                + "JSON_UNQUOTE(JSON_EXTRACT(User_attributes, '$.metadata.bm_harness_class')), "
                + "JSON_UNQUOTE(JSON_EXTRACT(User_attributes, '$.metadata.bm_run_token')), "
                + "JSON_UNQUOTE(JSON_EXTRACT(User_attributes, '$.metadata.bm_account_nonce')), "
                + "JSON_UNQUOTE(JSON_EXTRACT(User_attributes, '$.metadata.bm_server_uuid')) "
                + "FROM mysql.user WHERE User = ? AND Host = ?"
                + (lockForShare ? " FOR SHARE" : "");
        try (var ps = c.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setString(2, host);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SecurityException("Refused DROP USER: account not found in mysql.user: " + username + "@" + host);
                }
                var snap = new MysqlUserSnapshot(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getString(7));
                if (rs.next()) {
                    throw new SecurityException("Refused DROP USER: ambiguous mysql.user rows for " + username + "@" + host);
                }
                if (snap.plugin() == null || snap.authStringHex() == null || snap.passwordLastChanged() == null) {
                    throw new SecurityException("Refused DROP USER: incomplete mysql.user identity snapshot for " + username + "@" + host);
                }
                return snap;
            }
        }
    }

    private void verifyLiveUserAuthenticationAndAttributes(OwnedUserRecord record) throws SQLException {
        String resourceLabel = record.username() + "@" + record.host();
        var userConfig = config.withUrl(serverRootUrl(config.url()))
                .withAccount(record.username(), record.password());
        try (var uc = connections.open(userConfig)) {
            String liveUuid = verifyLiveServerIdentity(uc);
            if (!record.serverUuid().equals(liveUuid)) {
                throw new SecurityException("Refused DROP USER: server UUID mismatch during account authentication for " + resourceLabel);
            }
            try (var s = uc.createStatement();
                 var rs = s.executeQuery("SELECT CURRENT_USER(), "
                         + "JSON_UNQUOTE(JSON_EXTRACT(ATTRIBUTE, '$.bm_harness_class')), "
                         + "JSON_UNQUOTE(JSON_EXTRACT(ATTRIBUTE, '$.bm_run_token')), "
                         + "JSON_UNQUOTE(JSON_EXTRACT(ATTRIBUTE, '$.bm_account_nonce')), "
                         + "JSON_UNQUOTE(JSON_EXTRACT(ATTRIBUTE, '$.bm_server_uuid')) "
                         + "FROM INFORMATION_SCHEMA.USER_ATTRIBUTES "
                         + "WHERE USER = SUBSTRING_INDEX(CURRENT_USER(), '@', 1) "
                         + "AND HOST = SUBSTRING_INDEX(CURRENT_USER(), '@', -1)")) {
                if (!rs.next()) {
                    throw new SecurityException("Refused DROP USER: missing USER_ATTRIBUTES ownership proof for " + resourceLabel);
                }
                String currentUser = rs.getString(1);
                String attrClass = rs.getString(2);
                String attrToken = rs.getString(3);
                String attrNonce = rs.getString(4);
                String attrUuid = rs.getString(5);
                if (rs.next()) {
                    throw new SecurityException("Refused DROP USER: multiple USER_ATTRIBUTES rows for " + resourceLabel);
                }
                if (!resourceLabel.equals(currentUser)) {
                    throw new SecurityException("Refused DROP USER: authenticated principal mismatch: expected "
                            + resourceLabel + ", actual " + currentUser);
                }
                verifyUserAttributeFields(attrClass, attrToken, attrNonce, attrUuid, record.accountNonce(), resourceLabel);
            }
        } catch (SQLException e) {
            throw new SecurityException("Refused DROP USER: live credential/ownership proof failed for "
                    + resourceLabel + " (account may have been replaced or altered)", e);
        }
    }

    private void verifyUserAttributeFields(String attrClass, String attrToken, String attrNonce,
                                           String attrUuid, String expectedNonce, String resourceLabel) {
        if (!ownerClass.equals(attrClass)
                || !constantTimeEquals(runToken, attrToken)
                || !constantTimeEquals(expectedNonce, attrNonce)
                || !serverUuid.equals(attrUuid)) {
            throw new SecurityException("Refused user operation: USER_ATTRIBUTES ownership metadata mismatch for " + resourceLabel);
        }
    }

    private void acquireServerLock(Connection c, String lockKey, String resourceType, String resourceName) throws SQLException {
        try (var ps = c.prepareStatement("SELECT GET_LOCK(?, 0)")) {
            ps.setString(1, lockKey);
            try (var rs = ps.executeQuery()) {
                if (!rs.next() || rs.getInt(1) != 1) {
                    recordManualCleanup(resourceType, resourceName,
                            "Exclusive MySQL advisory lock unavailable (" + lockKey + "); refusing concurrent destructive operation.");
                    throw new SecurityException("Refused harness operation: exclusive MySQL advisory lock unavailable for "
                            + resourceType + " " + resourceName);
                }
            }
        }
    }

    private void verifyServerLockHeldByCurrentConnection(Connection c, String lockKey,
                                                         String resourceType, String resourceName) throws SQLException {
        try (var ps = c.prepareStatement("SELECT IS_USED_LOCK(?) = CONNECTION_ID()")) {
            ps.setString(1, lockKey);
            try (var rs = ps.executeQuery()) {
                if (!rs.next() || rs.getInt(1) != 1) {
                    recordManualCleanup(resourceType, resourceName,
                            "Exclusive MySQL advisory lock lost before destructive operation (" + lockKey + ").");
                    throw new SecurityException("Refused destructive operation: MySQL advisory lock is no longer held by this connection for "
                            + resourceType + " " + resourceName);
                }
            }
        }
    }

    private static void releaseServerLockQuietly(Connection c, String lockKey) {
        try (var ps = c.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            ps.setString(1, lockKey);
            ps.executeQuery().close();
        } catch (SQLException ignored) {
            // Connection close automatically releases any remaining session advisory locks.
        }
    }

    private static void rollbackQuietly(Connection c) {
        try {
            c.rollback();
        } catch (SQLException ignored) {
            // Best-effort rollback on failure path before close.
        }
    }

    private static void restoreAutoCommitQuietly(Connection c, boolean previousAutoCommit) {
        try {
            if (!c.isClosed() && c.getAutoCommit() != previousAutoCommit) {
                c.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException ignored) {
            // Connection is closing right after this finally block.
        }
    }

    private String verifyLiveServerIdentity(Connection c) throws SQLException {
        String liveUuid = readServerUuid(c);
        if (!serverUuid.equals(liveUuid)) {
            throw new SecurityException("Refused harness operation: live server UUID changed");
        }
        return liveUuid;
    }

    private static String readServerUuid(Connection c) throws SQLException {
        try (var s = c.createStatement(); var rs = s.executeQuery("SELECT @@server_uuid")) {
            if (!rs.next()) {
                throw new SecurityException("Unable to read MySQL server UUID");
            }
            String uuid = rs.getString(1);
            if (uuid == null || uuid.isBlank()) {
                throw new SecurityException("Blank MySQL server UUID");
            }
            return uuid;
        }
    }

    private void recordManualCleanup(String resourceType, String resourceName, String reason) {
        manualCleanupNotices.put(resourceType + ":" + resourceName,
                new ManualCleanupNotice(resourceType, resourceName, serverUuid, reason));
    }

    private void clearManualCleanup(String resourceType, String resourceName) {
        manualCleanupNotices.remove(resourceType + ":" + resourceName);
    }

    private static Object resourceLock(String lockKey) {
        return JVM_RESOURCE_LOCKS.computeIfAbsent(lockKey, k -> new Object());
    }

    private static Exception accumulateFailure(Exception first, Exception next) {
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    private static boolean isAccessDenied(SQLException e) {
        int code = e.getErrorCode();
        return code == 1142 || code == 1044 || code == 1227 || "42000".equals(e.getSQLState());
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private static String buildUserAttributeJson(String ownerClass, String runToken, String accountNonce, String serverUuid) {
        return "{\"bm_account_nonce\":\"" + accountNonce
                + "\",\"bm_harness_class\":\"" + ownerClass
                + "\",\"bm_run_token\":\"" + runToken
                + "\",\"bm_server_uuid\":\"" + serverUuid + "\"}";
    }

    private static String sha256Hex(String value) {
        try {
            return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String uniqueDatabaseName(String prefix) {
        return prefix + "_" + generateTokenHex(6) + "_test";
    }

    private static String generateTokenHex(int numBytes) {
        byte[] bytes = new byte[numBytes];
        RANDOM.nextBytes(bytes);
        return HEX.formatHex(bytes);
    }
}
