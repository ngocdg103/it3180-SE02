package com.bluemoon.auth;

import com.bluemoon.dao.AccountRepository;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.Role;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared Dev-2 (DAO/migration) <-> Dev-3 (Service/backend Auth) persistence boundary (contract #90).
 *
 * <p>Implementations own source-DB transactions:
 * <ul>
 *   <li>Core sessions store only SHA-256 token digest, server login UUID, actor/username/role, backend
 *       epoch, and active flag (no 8h core expiry and no per-actor unique constraint).</li>
 *   <li>Account mutations lock authoritative {@code users} row {@code FOR UPDATE}, then lock the
 *       initiating core-session row {@code FOR UPDATE}, and commit account mutation + redacted source
 *       audit (+ initiating core-session revocation for password change) on the SAME source DB connection.</li>
 * </ul>
 */
public interface TrustedAuthRepository {

    record CoreSession(
            String tokenHash,
            String loginId,
            long actorUserId,
            String username,
            Role role,
            String epoch,
            boolean active) {
        public CoreSession {
            Objects.requireNonNull(tokenHash, "tokenHash");
            Objects.requireNonNull(loginId, "loginId");
            Objects.requireNonNull(username, "username");
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(epoch, "epoch");
            if (actorUserId <= 0L) {
                throw new IllegalArgumentException("actorUserId must be positive");
            }
        }

        @Override
        public String toString() {
            return "CoreSession[loginId=" + loginId + ", actorUserId=" + actorUserId + ", role=" + role
                    + ", active=" + active + "]";
        }
    }

    /** Backend-only authoritative account snapshot; never serialized to desktop clients. */
    record AuthoritativeAccount(
            Account account,
            String passwordHash,
            AccountRepository.State state,
            int failedAttempts,
            Instant lockedUntil,
            long version) {
        public AuthoritativeAccount {
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(passwordHash, "passwordHash");
            Objects.requireNonNull(state, "state");
            if (failedAttempts < 0) {
                throw new IllegalArgumentException("failedAttempts must be >= 0");
            }
        }

        @Override
        public String toString() {
            return "AuthoritativeAccount[redacted]";
        }
    }

    /** Server-only locked view combining verified core session and authoritative account row. */
    record LockedSessionAccount(
            CoreSession session,
            PersonalAccountProfile profile,
            String passwordHash) {
        public LockedSessionAccount {
            Objects.requireNonNull(session, "session");
            Objects.requireNonNull(profile, "profile");
            Objects.requireNonNull(passwordHash, "passwordHash");
        }

        @Override
        public String toString() {
            return "LockedSessionAccount[redacted]";
        }
    }

    @FunctionalInterface
    interface LoginWork<T> {
        T apply(Optional<AuthoritativeAccount> account, LoginWriter writer) throws SQLException;
    }

    interface LoginWriter {
        void updateLockState(long userId, AccountRepository.State state,
                             int failedAttempts, Instant lockedUntil) throws SQLException;

        void createCoreSession(CoreSession session) throws SQLException;
    }

    @FunctionalInterface
    interface AccountWork<T> {
        T apply(LockedSessionAccount locked, AccountMutationWriter writer) throws SQLException;
    }

    interface AccountMutationWriter {
        PersonalAccountProfile updateName(String newName, AuditEntry auditEntry) throws SQLException;

        /** Updates password_hash, appends redacted source audit, and revokes initiating core session atomically. */
        PersonalAccountProfile updatePasswordAndRevokeSession(String bcryptCost12Hash, AuditEntry auditEntry)
                throws SQLException;
    }

    enum RefusalReason { MISSING, LOCKED, STALE, SESSION_INVALID }

    final class RepositoryRefusalException extends SQLException {
        private final RefusalReason reason;

        public RepositoryRefusalException(RefusalReason reason) {
            super("Trusted auth repository refused: " + Objects.requireNonNull(reason, "reason").name());
            this.reason = reason;
        }

        public RefusalReason reason() {
            return reason;
        }
    }

    /** Locks the account row FOR UPDATE and commits lock-state update + optional core session creation atomically. */
    <T> T inLoginTransaction(String username, LoginWork<T> work) throws SQLException;

    /** Resolves an active core session for {@code expectedEpoch} paired with its authoritative users row. */
    Optional<LockedSessionAccount> resolveActiveSession(String tokenHash, String expectedEpoch) throws SQLException;

    /**
     * Idempotently revokes ONLY the matching core session (never another desktop process's session).
     * Returns the session's {@code loginId} if a session row existed for {@code tokenHash} and {@code expectedEpoch}.
     */
    Optional<String> revokeCoreSession(String tokenHash, String expectedEpoch) throws SQLException;

    /**
     * Locks authoritative {@code users} row FOR UPDATE, then initiating {@code core_sessions} row FOR UPDATE,
     * checks ACTIVE/version/session/epoch, and commits account mutation + source audit (+ session revoke) atomically.
     */
    <T> T inAccountTransaction(String tokenHash, String expectedEpoch, long expectedVersion, AccountWork<T> work)
            throws SQLException;
}
