package com.bluemoon.services;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.ExportScopeBridge.ExportAuthority;
import com.bluemoon.auth.TrustedAuthRepository;
import com.bluemoon.auth.TrustedAuthRepository.CoreSession;
import com.bluemoon.auth.TrustedAuthRepository.LockedSessionAccount;
import com.bluemoon.auth.TrustedAuthRepository.RepositoryRefusalException;
import com.bluemoon.auth.TrustedAuthWire;
import com.bluemoon.dao.AccountRepository.State;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.Permission;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.mindrot.jbcrypt.BCrypt;

/**
 * Trusted backend Auth & Own-Account business service (contract #90, Dev-3 WBS 2.3.1.2.3).
 *
 * <p>Runs ONLY inside the trusted HTTPS backend process:
 * <ul>
 *   <li>Preserves US-012 validation, exact user-facing messages, 6-failure/5-minute lockout,
 *       admin-lock semantics, and three-role login (ADMIN, ACCOUNTANT, RESIDENT).</li>
 *   <li>Preserves US-013 own-account view, name update (1..50 code points), and password change
 *       (no trim, 6 code points..72 UTF-8 bytes, cost-12 BCrypt on server, plain current-password
 *       verification with zero login-counter side effects, initiating-process sign-out only).</li>
 *   <li>Derives actor/role exclusively from verified bearer digest + authoritative users row;
 *       writes redacted US-019 source audit using server-derived actor on the same source DB tx.</li>
 *   <li>Separates core sessions from managed-export scope (export requires ADMIN/ACCOUNTANT and
 *       binds to server loginId + credential stamp).</li>
 * </ul>
 */
public final class TrustedAuthBackendService {
    private static final int LOCK_THRESHOLD = 6;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(5);
    private static final int NAME_MAX = 50;
    private static final int BCRYPT_COST = 12;
    private static final int PASSWORD_INPUT_MAX_CHARS = 4096;

    private static final String MSG_REQUIRED = "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu!";
    private static final String MSG_FORMAT =
            "Tên đăng nhập phải gồm 4–50 chữ cái không dấu hoặc chữ số; mật khẩu tối thiểu 6 ký tự!";
    private static final String MSG_INVALID = "Tài khoản hoặc mật khẩu không chính xác!";
    private static final String MSG_LOCKED = "Tài khoản của bạn đã bị tạm khóa!";
    private static final String MSG_SYSTEM = "Không thể đăng nhập do lỗi hệ thống. Vui lòng thử lại sau!";
    private static final String DUMMY_HASH = BCrypt.hashpw(UUID.randomUUID().toString(), BCrypt.gensalt(BCRYPT_COST));

    public record LoginResult(AuthResult authResult, String bearerToken) {
        public LoginResult {
            Objects.requireNonNull(authResult, "authResult");
            if (authResult.isSuccess() != (bearerToken != null)) {
                throw new IllegalArgumentException("Only SUCCESS login carries a bearer token");
            }
        }
    }

    public record CurrentSessionResult(boolean authorized, Account account) {
        public CurrentSessionResult {
            if (authorized != (account != null)) {
                throw new IllegalArgumentException("Only authorized session carries an Account");
            }
        }
    }

    public record LogoutResult(boolean revoked, boolean alreadyRevoked) { }

    public record ExportScopeResult(boolean authorized, ExportAuthority authority) {
        public ExportScopeResult {
            if (authorized != (authority != null)) {
                throw new IllegalArgumentException("Only authorized export scope carries ExportAuthority");
            }
        }
    }

    public record ExportMintResult(boolean authorized, String exportBearerToken, Account account) {
        public ExportMintResult {
            if (authorized ? (exportBearerToken == null || account == null) : (exportBearerToken != null || account != null)) {
                throw new IllegalArgumentException("Only authorized export mint carries bearer token and Account");
            }
        }

        @Override
        public String toString() {
            return "ExportMintResult[authorized=" + authorized + ", account=" + account + "]";
        }
    }

    private final TrustedAuthRepository repository;
    private final ExportScopeBridge exportBridge;
    private final String epoch;
    private final Clock clock;

    public TrustedAuthBackendService(TrustedAuthRepository repository, ExportScopeBridge exportBridge, String epoch) {
        this(repository, exportBridge, epoch, Clock.systemUTC());
    }

    public TrustedAuthBackendService(
            TrustedAuthRepository repository,
            ExportScopeBridge exportBridge,
            String epoch,
            Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.exportBridge = Objects.requireNonNull(exportBridge, "exportBridge");
        this.epoch = Objects.requireNonNull(epoch, "epoch");
        if (epoch.isBlank()) {
            throw new IllegalArgumentException("epoch must not be blank");
        }
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public String epoch() {
        return epoch;
    }

    /** POST /auth/session: preserves US-012 validation, lockout, messages, and three-role login. */
    public LoginResult login(String username, String password) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return new LoginResult(AuthResult.failure(AuthStatus.VALIDATION_ERROR, MSG_REQUIRED), null);
        }
        if (!username.matches("[A-Za-z0-9]{4,50}")
                || password.length() < 6
                || password.length() > PASSWORD_INPUT_MAX_CHARS) {
            return new LoginResult(AuthResult.failure(AuthStatus.VALIDATION_ERROR, MSG_FORMAT), null);
        }

        try {
            return repository.inLoginTransaction(username, (stored, writer) -> {
                if (stored.isEmpty()) {
                    BCrypt.checkpw(password, DUMMY_HASH);
                    return new LoginResult(AuthResult.failure(AuthStatus.INVALID_CREDENTIALS, MSG_INVALID), null);
                }
                var user = stored.get();
                var now = clock.instant();
                int failures = user.failedAttempts();
                if (user.state() == State.LOCKED) {
                    if (user.lockedUntil() == null || now.isBefore(user.lockedUntil())) {
                        return new LoginResult(AuthResult.failure(AuthStatus.ACCOUNT_LOCKED, MSG_LOCKED), null);
                    }
                    failures = 0;
                }
                if (BCrypt.checkpw(password, user.passwordHash())) {
                    writer.updateLockState(user.account().userId(), State.ACTIVE, 0, null);
                    String rawBearer = TrustedAuthWire.generateBearerToken();
                    String tokenHash = TrustedAuthWire.sha256Hex(rawBearer);
                    String loginId = UUID.randomUUID().toString();
                    var session = new CoreSession(
                            tokenHash,
                            loginId,
                            user.account().userId(),
                            user.account().username(),
                            user.account().role(),
                            epoch,
                            true);
                    writer.createCoreSession(session);
                    return new LoginResult(AuthResult.success(user.account()), rawBearer);
                }
                failures++;
                if (failures >= LOCK_THRESHOLD) {
                    writer.updateLockState(user.account().userId(), State.LOCKED, failures, now.plus(LOCK_DURATION));
                    return new LoginResult(AuthResult.failure(AuthStatus.ACCOUNT_LOCKED, MSG_LOCKED), null);
                }
                writer.updateLockState(user.account().userId(), State.ACTIVE, failures, null);
                return new LoginResult(AuthResult.failure(AuthStatus.INVALID_CREDENTIALS, MSG_INVALID), null);
            });
        } catch (SQLException | RuntimeException failure) {
            return new LoginResult(AuthResult.failure(AuthStatus.SYSTEM_ERROR, MSG_SYSTEM), null);
        }
    }

    /** GET /auth/me: resolves safe current Account from server core session + authoritative users row. */
    public CurrentSessionResult currentAccount(String bearerToken) {
        Optional<LockedSessionAccount> resolved = resolveAuthoritativeSession(bearerToken);
        if (resolved.isEmpty()) {
            return new CurrentSessionResult(false, null);
        }
        return new CurrentSessionResult(true, resolved.get().profile().account());
    }

    /** DELETE /auth/session: idempotent per-process core logout + best-effort linked export cleanup. */
    public LogoutResult logout(String bearerToken) {
        if (!TrustedAuthWire.isValidBearerFormat(bearerToken)) {
            return new LogoutResult(false, true);
        }
        String tokenHash = TrustedAuthWire.sha256Hex(bearerToken);
        try {
            Optional<String> revokedLoginId = repository.revokeCoreSession(tokenHash, epoch);
            if (revokedLoginId.isPresent()) {
                try {
                    exportBridge.onCoreLogout(revokedLoginId.get());
                } catch (RuntimeException ignored) {
                    // Best-effort linked export cleanup; core revocation already committed.
                }
                return new LogoutResult(true, false);
            }
            return new LogoutResult(false, true);
        } catch (SQLException | RuntimeException failure) {
            throw new IllegalStateException("Session revocation failed", failure);
        }
    }

    /** GET /account/me: own-account safe profile for ADMIN, ACCOUNTANT, and RESIDENT. */
    public PersonalAccountResult viewOwnAccount(String bearerToken) {
        if (!TrustedAuthWire.isValidBearerFormat(bearerToken)) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        String tokenHash = TrustedAuthWire.sha256Hex(bearerToken);
        try {
            var resolved = repository.resolveActiveSession(tokenHash, epoch).orElse(null);
            if (resolved == null || !isSessionConsistent(resolved)) {
                return PersonalAccountResult.failure(Status.DENIED);
            }
            return PersonalAccountResult.success(resolved.profile());
        } catch (RepositoryRefusalException refused) {
            return PersonalAccountResult.failure(mapRefusal(refused));
        } catch (SQLException | RuntimeException failure) {
            return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
        }
    }

    /** PATCH /account/me: updates only ho_ten + US-013 version + redacted US-019 audit atomically. */
    public PersonalAccountResult updateOwnName(String bearerToken, long expectedVersion, String name) {
        if (name == null || name.isBlank()) {
            return invalid("name", "Họ tên không được để trống.");
        }
        if (name.codePointCount(0, name.length()) > NAME_MAX) {
            return invalid("name", "Họ tên tối đa 50 ký tự.");
        }
        if (!TrustedAuthWire.isValidBearerFormat(bearerToken)) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        String tokenHash = TrustedAuthWire.sha256Hex(bearerToken);
        try {
            PersonalAccountProfile saved = repository.inAccountTransaction(
                    tokenHash, epoch, expectedVersion, (locked, writer) -> {
                        if (!isSessionConsistent(locked)) {
                            throw new Denied();
                        }
                        Account actor = locked.profile().account();
                        AuditEntry audit = buildAuditEntry(
                                actor,
                                AuditAction.ACCOUNT_PROFILE_UPDATE,
                                Long.toString(actor.userId()),
                                Map.of("ho_ten", actor.hoTen()),
                                Map.of("ho_ten", name));
                        return writer.updateName(name, audit);
                    });
            return PersonalAccountResult.success(saved);
        } catch (Denied denied) {
            return PersonalAccountResult.failure(Status.DENIED);
        } catch (RepositoryRefusalException refused) {
            return PersonalAccountResult.failure(mapRefusal(refused));
        } catch (SQLException | RuntimeException failure) {
            return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
        }
    }

    /**
     * POST /account/me/password: verifies currentPassword inside locked/version-checked tx without
     * calling login() or altering lockout counters, updates cost-12 BCrypt hash, appends redacted
     * US-019 audit, and revokes ONLY the initiating core session on the SAME source DB connection.
     */
    public PersonalAccountResult changeOwnPassword(
            String bearerToken,
            long expectedVersion,
            String currentPassword,
            String newPassword,
            String confirmation) {
        var form = new PasswordChangeForm(expectedVersion, currentPassword, newPassword, confirmation);
        Map<String, String> errors = PersonalAccountServiceImpl.passwordErrors(form);
        if (!errors.isEmpty()) {
            return new PersonalAccountResult(Status.VALIDATION_ERROR, null, errors);
        }
        if (!TrustedAuthWire.isValidBearerFormat(bearerToken)) {
            return PersonalAccountResult.failure(Status.DENIED);
        }

        // Hash before acquiring source DB row locks.
        String newHash = BCrypt.hashpw(newPassword, BCrypt.gensalt(BCRYPT_COST));
        String tokenHash = TrustedAuthWire.sha256Hex(bearerToken);
        final long[] committedActor = new long[1];
        final String[] committedLoginId = new String[1];

        try {
            repository.inAccountTransaction(tokenHash, epoch, expectedVersion, (locked, writer) -> {
                if (!isSessionConsistent(locked)) {
                    throw new Denied();
                }
                // Plain verification only: never calls login() and never modifies so_lan_sai / locked_until.
                if (!BCrypt.checkpw(currentPassword, locked.passwordHash())) {
                    throw new WrongCurrent();
                }
                Account actor = locked.profile().account();
                AuditEntry audit = buildAuditEntry(
                        actor,
                        AuditAction.ACCOUNT_PASSWORD_CHANGE,
                        Long.toString(actor.userId()),
                        Map.of(),
                        Map.of());
                PersonalAccountProfile updated = writer.updatePasswordAndRevokeSession(newHash, audit);
                committedActor[0] = actor.userId();
                committedLoginId[0] = locked.session().loginId();
                return updated;
            });
        } catch (Denied denied) {
            return PersonalAccountResult.failure(Status.DENIED);
        } catch (WrongCurrent wrong) {
            return invalid("currentPassword", "Mật khẩu hiện tại không đúng.");
        } catch (RepositoryRefusalException refused) {
            return PersonalAccountResult.failure(mapRefusal(refused));
        } catch (SQLException | RuntimeException failure) {
            return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
        }

        // Best-effort cleanup only; old export credential stamps already lost authority at commit.
        try {
            exportBridge.onPasswordCommitted(committedActor[0], committedLoginId[0]);
        } catch (RuntimeException ignored) {
            // Cleanup failure must never roll back or obscure a committed password change.
        }
        return PersonalAccountResult.failure(Status.SIGNED_OUT);
    }

    /** Authoritative server-side RBAC check derived from live core session + authoritative users row. */
    public Optional<Account> authorize(String bearerToken, Permission permission) {
        if (permission == null) {
            return Optional.empty();
        }
        Optional<LockedSessionAccount> resolved = resolveAuthoritativeSession(bearerToken);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        Account actor = resolved.get().profile().account();
        var authz = new RoleBasedAuthorizationService(() -> Optional.of(actor), null);
        return authz.canAccess(permission) ? Optional.of(actor) : Optional.empty();
    }

    public boolean hasPermission(String bearerToken, Permission permission) {
        return authorize(bearerToken, permission).isPresent();
    }

    /**
     * Core-to-export scope binding (contract #90): derives export authority from verified core session
     * for ADMIN/ACCOUNTANT only; refuses RESIDENT without invalidating RESIDENT's core session.
     */
    public ExportScopeResult authorizeExportScope(String bearerToken) {
        Optional<LockedSessionAccount> resolved = resolveAuthoritativeSession(bearerToken);
        if (resolved.isEmpty()) {
            return new ExportScopeResult(false, null);
        }
        LockedSessionAccount locked = resolved.get();
        Account actor = locked.profile().account();
        if (actor.role() != Role.ADMIN && actor.role() != Role.ACCOUNTANT) {
            return new ExportScopeResult(false, null);
        }
        String credentialStamp = TrustedAuthWire.sha256Hex(locked.passwordHash());
        return new ExportScopeResult(true, new ExportAuthority(
                actor.userId(),
                actor.username(),
                actor.role(),
                locked.session().loginId(),
                credentialStamp));
    }

    /**
     * Server-only core-to-export token exchange (contract #90): mints an export bearer bound to the
     * verified core login's {@code loginId} and {@code credentialStamp} for ADMIN/ACCOUNTANT only,
     * denies RESIDENT without revoking RESIDENT's core session, and re-verifies the durable core
     * session fence after minting to close logout/password/role races.
     */
    public ExportMintResult mintExportSession(String coreBearerToken) {
        Optional<LockedSessionAccount> resolved = resolveAuthoritativeSession(coreBearerToken);
        if (resolved.isEmpty()) {
            return new ExportMintResult(false, null, null);
        }
        LockedSessionAccount locked = resolved.get();
        Account actor = locked.profile().account();
        if (actor.role() != Role.ADMIN && actor.role() != Role.ACCOUNTANT) {
            return new ExportMintResult(false, null, null);
        }
        String credentialStamp = TrustedAuthWire.sha256Hex(locked.passwordHash());
        var authority = new ExportAuthority(
                actor.userId(),
                actor.username(),
                actor.role(),
                locked.session().loginId(),
                credentialStamp);

        Optional<ExportScopeBridge.MintedExportSession> minted;
        try {
            minted = exportBridge.mintExportSession(authority);
        } catch (RuntimeException failure) {
            return new ExportMintResult(false, null, null);
        }
        if (minted.isEmpty()) {
            return new ExportMintResult(false, null, null);
        }

        String exportToken = minted.get().bearerToken();
        Optional<LockedSessionAccount> after = resolveAuthoritativeSession(coreBearerToken);
        if (after.isEmpty() || !matchesAuthority(after.get(), authority)) {
            try {
                exportBridge.revokeExportToken(exportToken);
            } catch (RuntimeException ignored) {
                // Durable core fence already blocks authority even if cleanup write fails.
            }
            return new ExportMintResult(false, null, null);
        }
        return new ExportMintResult(true, exportToken, after.get().profile().account());
    }

    private boolean matchesAuthority(LockedSessionAccount locked, ExportAuthority authority) {
        if (!isSessionConsistent(locked)) {
            return false;
        }
        Account actor = locked.profile().account();
        return locked.session().loginId().equals(authority.loginId())
                && actor.userId() == authority.actorUserId()
                && actor.username().equals(authority.username())
                && actor.role() == authority.role()
                && TrustedAuthWire.sha256Hex(locked.passwordHash()).equals(authority.credentialStamp());
    }

    private Optional<LockedSessionAccount> resolveAuthoritativeSession(String bearerToken) {
        if (!TrustedAuthWire.isValidBearerFormat(bearerToken)) {
            return Optional.empty();
        }
        String tokenHash = TrustedAuthWire.sha256Hex(bearerToken);
        try {
            var resolved = repository.resolveActiveSession(tokenHash, epoch).orElse(null);
            if (resolved == null || !isSessionConsistent(resolved)) {
                return Optional.empty();
            }
            return Optional.of(resolved);
        } catch (SQLException | RuntimeException failure) {
            return Optional.empty();
        }
    }

    private boolean isSessionConsistent(LockedSessionAccount locked) {
        CoreSession session = locked.session();
        PersonalAccountProfile profile = locked.profile();
        Account account = profile.account();
        return session.active()
                && epoch.equals(session.epoch())
                && "ACTIVE".equals(profile.state())
                && account.userId() == session.actorUserId()
                && account.username().equals(session.username())
                && account.role() == session.role();
    }

    private AuditEntry buildAuditEntry(
            Account serverActor,
            AuditAction action,
            String objectId,
            Map<String, ?> before,
            Map<String, ?> after) throws SQLException {
        var trail = new SessionAuditTrail(() -> Optional.of(serverActor), clock);
        return trail.entry(action, objectId, AuditOutcome.SUCCESS, before, after);
    }

    private static Status mapRefusal(RepositoryRefusalException refused) {
        return switch (refused.reason()) {
            case STALE -> Status.CONFLICT;
            case MISSING -> Status.NOT_FOUND;
            case LOCKED, SESSION_INVALID -> Status.DENIED;
        };
    }

    private static PersonalAccountResult invalid(String field, String message) {
        return new PersonalAccountResult(Status.VALIDATION_ERROR, null, Map.of(field, message));
    }

    private static final class Denied extends RuntimeException {
        Denied() { super(null, null, false, false); }
    }

    private static final class WrongCurrent extends RuntimeException {
        WrongCurrent() { super(null, null, false, false); }
    }
}
