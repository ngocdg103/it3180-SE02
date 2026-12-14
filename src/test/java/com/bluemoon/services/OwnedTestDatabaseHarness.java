package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
import java.util.regex.Pattern;

/**
 * Ownership-verified ephemeral MySQL database harness for integration tests (PR #72 security guard).
 *
 * <p>Security invariants:
 * <ul>
 *   <li>A {@code _test} name suffix is NEVER sufficient proof that a database may be dropped.</li>
 *   <li>The externally configured/shared database in {@code BLUEMOON_DB_URL} is unconditionally
 *       protected and NEVER dropped, recreated, or modified by this harness.</li>
 *   <li>Every managed database is created with {@code CREATE DATABASE} (WITHOUT {@code IF NOT EXISTS})
 *       so a pre-existing database can never be adopted or overwritten, then stamped with a singleton
 *       {@code bm_harness_ownership} table carrying a per-run 256-bit cryptographic {@code run_token},
 *       {@code harness_class}, {@code database_name}, {@code @@server_uuid}, and {@code role_tag}.</li>
 *   <li>A database is registered as owned ONLY AFTER creation, ownership stamping, and read-back
 *       verification all succeed. Failed or partial setup never triggers blind destructive cleanup.</li>
 *   <li>Every {@code DROP DATABASE} re-verifies live server UUID, in-memory ownership registration,
 *       protected-DB exclusion, and exact cryptographic match of {@code bm_harness_ownership}.</li>
 * </ul>
 */
final class OwnedTestDatabaseHarness {
    static final String OWNERSHIP_TABLE = "bm_harness_ownership";
    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("^[a-z0-9_]{1,64}$");
    private static final Pattern SAFE_CONFIGURED_DB = Pattern.compile("^[A-Za-z0-9_]{1,64}$");
    private static final Pattern SAFE_USER = Pattern.compile("^[a-z0-9_]{1,32}$");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    @FunctionalInterface
    interface StampHook {
        void beforeStamp(String databaseName) throws SQLException;
    }

    record OwnedDatabase(String name, String roleTag, String serverUuid, boolean allowNegativeName) { }

    record OwnedUser(String username, String password) { }

    private final DatabaseConfig config;
    private final DatabaseConnection admin;
    private final String ownerClass;
    private final String protectedConfiguredDb;
    private final String serverUuid;
    private final String runToken;
    private final Map<String, OwnedDatabase> ownedDatabases = new LinkedHashMap<>();
    private String ownedUser;

    private OwnedTestDatabaseHarness(DatabaseConfig config, DatabaseConnection admin, String ownerClass,
                                     String protectedConfiguredDb, String serverUuid, String runToken) {
        this.config = config;
        this.admin = admin;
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
        Objects.requireNonNull(config, "config");
        validateOwnerClass(ownerClass);
        var admin = new DatabaseConnection(config);
        String catalog;
        String serverUuid;
        try (var c = admin.getConnection()) {
            int major = c.getMetaData().getDatabaseMajorVersion();
            if (major != 8) {
                throw new SecurityException("Refused harness initialization: MySQL 8.x required, found " + major);
            }
            catalog = c.getCatalog();
            validateConfiguredDatabaseName(catalog);
            serverUuid = readServerUuid(c);
        }
        return new OwnedTestDatabaseHarness(config, admin, ownerClass, catalog, serverUuid, generateTokenHex(32));
    }

    static void validateOwnerClass(String ownerClass) {
        if (ownerClass == null || ownerClass.isBlank() || ownerClass.length() > 120) {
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

    String protectedConfiguredDb() { return protectedConfiguredDb; }
    String serverUuid() { return serverUuid; }
    String ownerClass() { return ownerClass; }
    String runToken() { return runToken; }
    List<String> ownedDatabaseNames() { return List.copyOf(ownedDatabases.keySet()); }
    String ownedUserName() { return ownedUser; }

    String urlFor(String database) {
        return config.url().replaceFirst("/[^/?]+(\\?|$)", "/" + database + "$1");
    }

    DatabaseConnection adminConnectionFor(String ownedDatabase) {
        requireRegisteredOwned(ownedDatabase);
        return new DatabaseConnection(config.withUrl(urlFor(ownedDatabase)));
    }

    /** Creates a brand-new unique harness-owned database and stamps/verifies ownership. */
    String createOwnedDatabase(String prefix, String roleTag) throws SQLException {
        return createOwnedDatabaseExact(uniqueDatabaseName(prefix), roleTag, false, null);
    }

    /** Creates a brand-new unique harness-owned database whose name intentionally contains demo/prod/unlisted for negative guard tests. */
    String createOwnedNegativeGuardDatabase(String prefix, String roleTag) throws SQLException {
        return createOwnedDatabaseExact(uniqueDatabaseName(prefix), roleTag, true, null);
    }

    /** Package-private seam for testing collision and mid-setup failure safety. */
    String createOwnedDatabaseExact(String name, String roleTag, boolean allowNegativeName,
                                    StampHook stampHook) throws SQLException {
        validateManagedDatabaseName(name, protectedConfiguredDb, allowNegativeName);
        if (roleTag == null || roleTag.isBlank() || roleTag.length() > 32) {
            throw new IllegalArgumentException("Invalid roleTag");
        }
        if (ownedDatabases.containsKey(name)) {
            throw new SecurityException("Database already registered as owned in this harness: " + name);
        }

        // CREATE DATABASE without IF NOT EXISTS: atomically fails if any pre-existing database has this name.
        try (var c = admin.getConnection()) {
            verifyLiveServerIdentity(c);
            try (var s = c.createStatement()) {
                s.execute("CREATE DATABASE `" + name + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            }
        }

        if (stampHook != null) {
            stampHook.beforeStamp(name);
        }

        var candidate = new OwnedDatabase(name, roleTag, serverUuid, allowNegativeName);
        stampOwnershipMetadata(candidate);
        verifyLiveOwnershipOnServer(candidate);
        ownedDatabases.put(name, candidate);
        return name;
    }

    /** Verifies live ownership, drops the owned database, recreates it cleanly, and re-stamps ownership. */
    void recreateOwnedDatabase(String name) throws SQLException {
        OwnedDatabase existing = requireRegisteredOwned(name);
        dropOwnedDatabase(name);
        createOwnedDatabaseExact(name, existing.roleTag(), existing.allowNegativeName(), null);
    }

    /**
     * Drops a database ONLY after verifying:
     * 1) valid identifier & non-protected configured DB,
     * 2) registered as confirmed-owned by this harness instance,
     * 3) live {@code @@server_uuid} matches creation server,
     * 4) {@code bm_harness_ownership} table exists with exactly 1 row matching ownerClass,
     *    256-bit runToken, database_name, server_uuid, and role_tag.
     */
    void dropOwnedDatabase(String name) throws SQLException {
        OwnedDatabase handle = verifyDropAuthorized(name);
        try (var c = admin.getConnection()) {
            verifyLiveServerIdentity(c);
            try (var s = c.createStatement()) {
                s.execute("DROP DATABASE `" + handle.name() + "`");
            }
        }
        ownedDatabases.remove(handle.name());
    }

    /** Verifies every ownership invariant without executing DROP DATABASE. */
    OwnedDatabase verifyDropAuthorized(String name) throws SQLException {
        if (name == null || !SAFE_IDENTIFIER.matcher(name).matches() || !name.endsWith("_test")) {
            throw new SecurityException("Refused DROP DATABASE: invalid or non-_test identifier: " + name);
        }
        if (name.equalsIgnoreCase(protectedConfiguredDb)) {
            throw new SecurityException("Refused DROP DATABASE on protected configured/shared database: " + name);
        }
        OwnedDatabase handle = ownedDatabases.get(name);
        if (handle == null) {
            throw new SecurityException("Refused DROP DATABASE: database is not confirmed as owned by this harness run: " + name);
        }
        verifyLiveOwnershipOnServer(handle);
        return handle;
    }

    /** Creates a unique per-run least-privilege user granted SELECT, INSERT on ONLY confirmed owned databases. */
    OwnedUser createOwnedLimitedUser(List<String> grantedOwnedDatabases) throws SQLException {
        Objects.requireNonNull(grantedOwnedDatabases, "grantedOwnedDatabases");
        if (grantedOwnedDatabases.isEmpty()) {
            throw new IllegalArgumentException("At least one owned database must be granted");
        }
        if (ownedUser != null) {
            throw new IllegalStateException("Owned limited user already created for this harness");
        }
        for (var db : grantedOwnedDatabases) {
            verifyDropAuthorized(db);
        }
        String username = "bm_bk_" + generateTokenHex(6);
        if (!SAFE_USER.matcher(username).matches()) {
            throw new SecurityException("Invalid generated username");
        }
        String password = "It-" + generateTokenHex(16);
        try (var c = admin.getConnection()) {
            verifyLiveServerIdentity(c);
            try (var s = c.createStatement()) {
                // CREATE USER without IF NOT EXISTS: never adopts or drops a pre-existing MySQL user.
                s.execute("CREATE USER '" + username + "'@'%' IDENTIFIED BY '" + password + "'");
                for (var db : grantedOwnedDatabases) {
                    s.execute("GRANT SELECT, INSERT ON `" + db.replace("_", "\\_") + "`.* TO '" + username + "'@'%'");
                }
            }
        }
        this.ownedUser = username;
        return new OwnedUser(username, password);
    }

    /**
     * Cleans up ONLY resources confirmed as created and owned by this harness run.
     * Safe to invoke even if setup failed partway: unconfirmed or pre-existing databases are never touched.
     */
    void cleanupOwnedResources() throws SQLException {
        SQLException firstFailure = null;
        for (var name : new ArrayList<>(ownedDatabases.keySet())) {
            try {
                dropOwnedDatabase(name);
            } catch (SQLException | RuntimeException failure) {
                if (firstFailure == null) {
                    firstFailure = failure instanceof SQLException sql ? sql : new SQLException(failure.getMessage(), failure);
                } else {
                    firstFailure.addSuppressed(failure);
                }
            }
        }
        if (ownedUser != null) {
            String userToDrop = ownedUser;
            try (var c = admin.getConnection()) {
                verifyLiveServerIdentity(c);
                try (var s = c.createStatement()) {
                    s.execute("DROP USER '" + userToDrop + "'@'%'");
                }
                ownedUser = null;
            } catch (SQLException failure) {
                if (firstFailure == null) { firstFailure = failure; }
                else { firstFailure.addSuppressed(failure); }
            }
        }
        if (firstFailure != null) {
            throw firstFailure;
        }
    }

    /** Restamps ownership metadata on an owned DB (test-only helper for restoring tampered guard fixtures). */
    void restampOwnedMetadataForTestCleanup(String name) throws SQLException {
        OwnedDatabase handle = requireRegisteredOwned(name);
        stampOwnershipMetadata(handle);
        verifyLiveOwnershipOnServer(handle);
    }

    private OwnedDatabase requireRegisteredOwned(String name) {
        OwnedDatabase handle = name == null ? null : ownedDatabases.get(name);
        if (handle == null) {
            throw new SecurityException("Database is not confirmed as owned by this harness run: " + name);
        }
        return handle;
    }

    private void stampOwnershipMetadata(OwnedDatabase handle) throws SQLException {
        var dbConn = new DatabaseConnection(config.withUrl(urlFor(handle.name())));
        try (var c = dbConn.getConnection()) {
            verifyLiveServerIdentity(c);
            String liveDb = c.getCatalog();
            if (!handle.name().equals(liveDb)) {
                throw new SecurityException("Connected catalog mismatch while stamping ownership: expected "
                        + handle.name() + ", actual " + liveDb);
            }
            try (var s = c.createStatement()) {
                s.execute("CREATE TABLE IF NOT EXISTS `" + OWNERSHIP_TABLE + "` ("
                        + "id TINYINT NOT NULL PRIMARY KEY, "
                        + "harness_class VARCHAR(120) NOT NULL, "
                        + "run_token CHAR(64) NOT NULL, "
                        + "database_name VARCHAR(64) NOT NULL, "
                        + "server_uuid VARCHAR(64) NOT NULL, "
                        + "role_tag VARCHAR(32) NOT NULL, "
                        + "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, "
                        + "CONSTRAINT chk_bm_harness_singleton CHECK (id = 1)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
                s.execute("DELETE FROM `" + OWNERSHIP_TABLE + "`");
            }
            try (var ps = c.prepareStatement("INSERT INTO `" + OWNERSHIP_TABLE + "` "
                    + "(id, harness_class, run_token, database_name, server_uuid, role_tag) VALUES (1, ?, ?, ?, ?, ?)")) {
                ps.setString(1, ownerClass);
                ps.setString(2, runToken);
                ps.setString(3, handle.name());
                ps.setString(4, handle.serverUuid());
                ps.setString(5, handle.roleTag());
                ps.executeUpdate();
            }
        }
    }

    private void verifyLiveOwnershipOnServer(OwnedDatabase handle) throws SQLException {
        try (var c = admin.getConnection()) {
            String liveUuid = verifyLiveServerIdentity(c);
            if (!handle.serverUuid().equals(liveUuid)) {
                throw new SecurityException("Refused DROP DATABASE: server UUID mismatch for " + handle.name());
            }
            try (var ps = c.prepareStatement("SELECT COUNT(*) FROM information_schema.TABLES "
                    + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?")) {
                ps.setString(1, handle.name());
                ps.setString(2, OWNERSHIP_TABLE);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next() || rs.getInt(1) != 1) {
                        throw new SecurityException("Refused DROP DATABASE: missing ownership table in " + handle.name());
                    }
                }
            }
            try (var s = c.createStatement();
                 var rs = s.executeQuery("SELECT id, harness_class, run_token, database_name, server_uuid, role_tag "
                         + "FROM `" + handle.name() + "`.`" + OWNERSHIP_TABLE + "`")) {
                if (!rs.next()) {
                    throw new SecurityException("Refused DROP DATABASE: empty ownership table in " + handle.name());
                }
                int id = rs.getInt(1);
                String rowClass = rs.getString(2);
                String rowToken = rs.getString(3);
                String rowDb = rs.getString(4);
                String rowUuid = rs.getString(5);
                String rowRole = rs.getString(6);
                if (rs.next()) {
                    throw new SecurityException("Refused DROP DATABASE: multiple ownership rows in " + handle.name());
                }
                if (id != 1
                        || !ownerClass.equals(rowClass)
                        || rowToken == null
                        || !MessageDigest.isEqual(
                                runToken.getBytes(StandardCharsets.UTF_8),
                                rowToken.getBytes(StandardCharsets.UTF_8))
                        || !handle.name().equals(rowDb)
                        || !liveUuid.equals(rowUuid)
                        || !handle.roleTag().equals(rowRole)) {
                    throw new SecurityException("Refused DROP DATABASE: ownership metadata mismatch for " + handle.name());
                }
            }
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

    private static String uniqueDatabaseName(String prefix) {
        return prefix + "_" + generateTokenHex(6) + "_test";
    }

    private static String generateTokenHex(int numBytes) {
        byte[] bytes = new byte[numBytes];
        RANDOM.nextBytes(bytes);
        return HEX.formatHex(bytes);
    }
}
