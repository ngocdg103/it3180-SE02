package com.bluemoon.dao;

import com.bluemoon.auth.TrustedAuthRepository;
import com.bluemoon.dao.AccountRepository.State;
import com.bluemoon.models.*;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Server-only MySQL persistence. Account row is locked before session; audit/revoke share the transaction. */
public final class MySqlTrustedAuthRepository implements TrustedAuthRepository {
        @FunctionalInterface public interface Connections { Connection open() throws SQLException; }
        private final Connections db;

        public MySqlTrustedAuthRepository(Connections db) {
            this.db = db;
        }

        @Override
        public <T> T inLoginTransaction(String username, LoginWork<T> work) throws SQLException {
            try (Connection c = db.open()) {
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
                    var gate = new Gate();
                    var loginAccount = stored;
                    LoginWriter writer = new LoginWriter() {
                        @Override
                        public void updateLockState(long userId, State state, int failedAttempts, Instant lockedUntil)
                                throws SQLException {
                            gate.check();
                            if (loginAccount.isEmpty() || loginAccount.get().account().userId() != userId) {
                                gate.failed = true; throw new SQLException("Wrong login actor");
                            }
                            gate.failed = true;
                            try (PreparedStatement up = c.prepareStatement(
                                    "UPDATE users SET trang_thai = ?, so_lan_sai = ?, locked_until = ? WHERE id = ?")) {
                                up.setString(1, state.name());
                                up.setInt(2, failedAttempts);
                                up.setObject(3, lockedUntil == null ? null : LocalDateTime.ofInstant(lockedUntil, ZoneOffset.UTC));
                                up.setLong(4, userId);
                                if (up.executeUpdate() != 1) throw new SQLException("Login update refused");
                            }
                            gate.failed = false;
                        }

                        @Override
                        public void createCoreSession(CoreSession session) throws SQLException {
                            gate.check();
                            if (loginAccount.isEmpty() || session.actorUserId() != loginAccount.get().account().userId()
                                    || session.role() != loginAccount.get().account().role()
                                    || !session.username().equals(loginAccount.get().account().username()) || !session.active()) {
                                gate.failed = true; throw new SQLException("Invalid login session");
                            }
                            gate.failed = true;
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
                                if (ins.executeUpdate() != 1) throw new SQLException("Session publication refused");
                            }
                            gate.failed = false;
                        }
                    };
                    T result;
                    try { result = work.apply(stored, writer); gate.verify(); }
                    finally { gate.closed = true; }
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
            try (Connection c = db.open();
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
            try (Connection c = db.open()) {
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
                    return Optional.ofNullable(loginId);
                } catch (SQLException | RuntimeException failure) {
                    try { c.rollback(); } catch (SQLException ignored) { }
                    throw failure;
                }
            }
        }

        @Override
        public <T> T inAccountTransaction(
                String tokenHash, String expectedEpoch, long expectedVersion, AccountWork<T> work) throws SQLException {
            try (Connection c = db.open()) {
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

                    if (session.actorUserId() != user.account().userId()
                            || !session.username().equals(user.account().username())
                            || session.role() != user.account().role()) {
                        throw new RepositoryRefusalException(RefusalReason.SESSION_INVALID);
                    }
                    if (user.state() != State.ACTIVE) {
                        throw new RepositoryRefusalException(RefusalReason.LOCKED);
                    }
                    if (user.version() != expectedVersion) {
                        throw new RepositoryRefusalException(RefusalReason.STALE);
                    }

                    var profile = new PersonalAccountProfile(user.account(), user.state().name(), user.version());
                    var locked = new LockedSessionAccount(session, profile, user.passwordHash());
                    var gate = new Gate();
                    AccountMutationWriter writer = new AccountMutationWriter() {
                        @Override
                        public PersonalAccountProfile updateName(String newName, AuditEntry auditEntry) throws SQLException {
                            gate.mutation();
                            if (newName == null || newName.isBlank() || newName.codePointCount(0, newName.length()) > 50) {
                                gate.failed = true; throw new SQLException("Invalid name");
                            }
                            verifyAudit(auditEntry, user.account(), AuditAction.ACCOUNT_PROFILE_UPDATE);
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
                            gate.complete = true;
                            return new PersonalAccountProfile(updated, user.state().name(), user.version() + 1);
                        }

                        @Override
                        public PersonalAccountProfile updatePasswordAndRevokeSession(
                                String bcryptCost12Hash, AuditEntry auditEntry) throws SQLException {
                            gate.mutation();
                            if (bcryptCost12Hash == null || !bcryptCost12Hash.matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}")) {
                                gate.failed = true; throw new SQLException("Expected cost-12 BCrypt hash");
                            }
                            verifyAudit(auditEntry, user.account(), AuditAction.ACCOUNT_PASSWORD_CHANGE);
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
                            gate.complete = true;
                            return new PersonalAccountProfile(user.account(), user.state().name(), user.version() + 1);
                        }
                    };
                    T result;
                    try { result = work.apply(locked, writer); gate.verify(); }
                    finally { gate.closed = true; }
                    c.commit();
                    return result;
                } catch (SQLException | RuntimeException | Error failure) {
                    try { c.rollback(); } catch (SQLException ignored) { }
                    throw failure;
                }
            }
        }

        private void writeAudit(Connection c, AuditEntry entry) throws SQLException {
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
        private static final class Gate {
            boolean closed, used, complete, failed;
            void check() throws SQLException { if (closed || failed) throw new SQLException("Closed/failed transaction writer"); }
            void mutation() throws SQLException {
                check(); if (used) { failed = true; throw new SQLException("Single-use account writer"); }
                used = true;
            }
            void verify() throws SQLException { check(); if (used && !complete) throw new SQLException("Incomplete mutation"); }
        }
        private static void verifyAudit(AuditEntry entry, Account actor, AuditAction action) throws SQLException {
            if (entry == null || entry.actorUserId() != actor.userId() || !entry.actorUsername().equals(actor.username())
                    || entry.actorRole() != actor.role() || entry.action() != action
                    || !Long.toString(actor.userId()).equals(entry.objectId()) || entry.outcome() != AuditOutcome.SUCCESS) {
                throw new SQLException("Audit actor/action mismatch");
            }
        }

    }

