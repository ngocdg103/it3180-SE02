package com.bluemoon.services;

import com.bluemoon.auth.TrustedAuthHttpClient;
import com.bluemoon.auth.TrustedAuthHttpClient.ExportSessionWireResponse;
import com.bluemoon.auth.TrustedAuthHttpClient.LoginWireResponse;
import com.bluemoon.auth.TrustedAuthHttpClient.TransportException;
import com.bluemoon.models.Account;
import java.util.Objects;
import java.util.Optional;

/**
 * Desktop remote {@link AuthenticationService} backed exclusively by verified HTTPS (contract #90).
 *
 * <p>No JDBC fallback, no local password hashing, no durable bearer persistence. Preserves US-012
 * login/logout/relogin semantics and coordinates with {@link SessionContext} via
 * {@link AuthService#AUTH_LOCK}.
 */
public final class RemoteAuthenticationService implements AuthenticationService {
    private static final String MSG_REQUIRED = "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu!";
    private static final String MSG_FORMAT =
            "Tên đăng nhập phải gồm 4–50 chữ cái không dấu hoặc chữ số; mật khẩu tối thiểu 6 ký tự!";
    private static final String MSG_SYSTEM = "Không thể đăng nhập do lỗi hệ thống. Vui lòng thử lại sau!";

    public record LogoutConfirmation(boolean localCleared, boolean remoteConfirmed) { }

    record ActiveSessionToken(Account actor, long localSessionId, String bearerToken) { }

    private final TrustedAuthHttpClient client;
    private String activeBearerToken;
    private long activeBearerSessionId;

    public RemoteAuthenticationService(TrustedAuthHttpClient client) {
        this.client = Objects.requireNonNull(client, "client");
    }

    @Override
    public AuthResult login(String username, String password) {
        String priorToken;
        synchronized (AuthService.AUTH_LOCK) {
            // Fresh login attempt always clears/revokes this process's old session, even on failure.
            priorToken = clearLocalStateLocked();
        }
        if (priorToken != null) {
            try {
                client.logout(priorToken);
            } catch (TransportException ignored) {
                // Best-effort revocation of prior process session; local state already cleared.
            }
        }

        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return AuthResult.failure(AuthStatus.VALIDATION_ERROR, MSG_REQUIRED);
        }
        if (!username.matches("[A-Za-z0-9]{4,50}") || password.length() < 6 || password.length() > 4096) {
            return AuthResult.failure(AuthStatus.VALIDATION_ERROR, MSG_FORMAT);
        }

        synchronized (AuthService.AUTH_LOCK) {
            // Ensure no stale state remains before publishing a new login.
            String displaced = clearLocalStateLocked();
            if (displaced != null) {
                try {
                    client.logout(displaced);
                } catch (TransportException ignored) {
                    // Best-effort revocation of concurrently displaced session.
                }
            }
            try {
                LoginWireResponse response = client.login(username, password);
                AuthResult auth = response.authResult();
                if (auth.isSuccess()) {
                    Account account = auth.account().orElseThrow();
                    SessionContext.setCurrentUser(account);
                    this.activeBearerSessionId = SessionContext.sessionIdFor(account);
                    this.activeBearerToken = response.bearerToken();
                }
                return auth;
            } catch (TransportException | RuntimeException failure) {
                // No JDBC fallback on HTTPS failure.
                clearLocalStateLocked();
                return AuthResult.failure(AuthStatus.SYSTEM_ERROR, MSG_SYSTEM);
            }
        }
    }

    @Override
    public void logout() {
        logoutWithConfirmation();
    }

    /** Clears local identity/bearer immediately even on network failure; reports whether remote revocation succeeded. */
    public LogoutConfirmation logoutWithConfirmation() {
        String tokenToRevoke;
        synchronized (AuthService.AUTH_LOCK) {
            tokenToRevoke = clearLocalStateLocked();
        }
        if (tokenToRevoke == null) {
            return new LogoutConfirmation(true, true);
        }
        try {
            boolean confirmed = client.logout(tokenToRevoke);
            return new LogoutConfirmation(true, confirmed);
        } catch (TransportException | RuntimeException failure) {
            // Failed remote revocation is never reported as confirmed; no durable bearer recovery.
            return new LogoutConfirmation(true, false);
        }
    }

    @Override
    public Optional<Account> currentUser() {
        return SessionContext.getCurrentUser();
    }

    /** Refreshes local display cache from GET /auth/me; fences stale callbacks and clears if revoked on server. */
    public Optional<Account> refreshCurrentUserFromServer() {
        ActiveSessionToken snapshot = captureActiveSession();
        if (snapshot == null) {
            return Optional.empty();
        }
        Optional<Account> remote;
        try {
            remote = client.currentAccount(snapshot.bearerToken());
        } catch (TransportException | RuntimeException failure) {
            return Optional.empty();
        }
        synchronized (AuthService.AUTH_LOCK) {
            if (!isSameActiveSessionLocked(snapshot)) {
                return SessionContext.getCurrentUser();
            }
            if (remote.isEmpty()) {
                clearLocalStateLocked();
                return Optional.empty();
            }
            Account updated = remote.get();
            Account live = SessionContext.currentAccountForSession(snapshot.localSessionId()).orElse(null);
            if (live == null
                    || live.userId() != updated.userId()
                    || !live.username().equals(updated.username())
                    || live.role() != updated.role()) {
                clearLocalStateLocked();
                return Optional.empty();
            }
            SessionContext.refreshCurrentUser(live, updated);
            return Optional.of(updated);
        }
    }

    /**
     * Exchanges the active core session for a server-minted export bearer token (contract #90).
     * Fences against stale local session generation so a concurrent logout/relogin cannot leak
     * a minted export token into the new session.
     */
    public Optional<String> mintExportTokenForCurrentSession() {
        ActiveSessionToken snapshot = captureActiveSession();
        if (snapshot == null) {
            return Optional.empty();
        }
        ExportSessionWireResponse response;
        try {
            response = client.mintExportSession(snapshot.bearerToken());
        } catch (TransportException | RuntimeException failure) {
            return Optional.empty();
        }
        if (!response.authorized()) {
            return Optional.empty();
        }
        synchronized (AuthService.AUTH_LOCK) {
            if (!isSameActiveSessionLocked(snapshot)) {
                return Optional.empty();
            }
            return Optional.of(response.exportBearerToken());
        }
    }

    ActiveSessionToken captureActiveSession() {
        synchronized (AuthService.AUTH_LOCK) {
            Account live = SessionContext.getCurrentUser().orElse(null);
            long sessionId = SessionContext.sessionIdFor(live);
            if (live == null || sessionId <= 0L
                    || activeBearerToken == null
                    || activeBearerSessionId != sessionId) {
                return null;
            }
            return new ActiveSessionToken(live, sessionId, activeBearerToken);
        }
    }

    boolean refreshNameIfCurrentSession(ActiveSessionToken expected, Account updated) {
        synchronized (AuthService.AUTH_LOCK) {
            if (!isSameActiveSessionLocked(expected)) {
                return false;
            }
            Account live = SessionContext.currentAccountForSession(expected.localSessionId()).orElse(null);
            if (live == null
                    || live.userId() != updated.userId()
                    || !live.username().equals(updated.username())
                    || live.role() != updated.role()) {
                return false;
            }
            return SessionContext.refreshCurrentUser(live, updated);
        }
    }

    boolean isSameActiveSession(ActiveSessionToken expected) {
        synchronized (AuthService.AUTH_LOCK) {
            return isSameActiveSessionLocked(expected);
        }
    }

    void clearIfCurrentSession(ActiveSessionToken expected) {
        synchronized (AuthService.AUTH_LOCK) {
            if (isSameActiveSessionLocked(expected)) {
                clearLocalStateLocked();
            }
        }
    }

    private boolean isSameActiveSessionLocked(ActiveSessionToken expected) {
        if (expected == null || activeBearerToken == null) {
            return false;
        }
        Account live = SessionContext.currentAccountForSession(expected.localSessionId()).orElse(null);
        return live != null
                && activeBearerSessionId == expected.localSessionId()
                && activeBearerToken.equals(expected.bearerToken());
    }

    private String clearLocalStateLocked() {
        String prior = this.activeBearerToken;
        this.activeBearerToken = null;
        this.activeBearerSessionId = 0L;
        SessionContext.clear();
        return prior;
    }
}
