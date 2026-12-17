package com.bluemoon.auth;

import com.bluemoon.models.Account;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.services.AuthStatus;
import com.bluemoon.services.TrustedAuthBackendService;
import com.bluemoon.services.TrustedAuthBackendService.CurrentSessionResult;
import com.bluemoon.services.TrustedAuthBackendService.ExportMintResult;
import com.bluemoon.services.TrustedAuthBackendService.LoginResult;
import com.bluemoon.services.TrustedAuthBackendService.LogoutResult;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;

/**
 * HTTPS-only trusted backend endpoint for core Auth & US-013 own-account routes (contract #90).
 *
 * <p>Routes:
 * <ul>
 *   <li>{@code POST /auth/session}</li>
 *   <li>{@code GET /auth/me}</li>
 *   <li>{@code DELETE /auth/session}</li>
 *   <li>{@code POST /auth/export-session}</li>
 *   <li>{@code GET /account/me}</li>
 *   <li>{@code PATCH /account/me}</li>
 *   <li>{@code POST /account/me/password}</li>
 * </ul>
 * Rejects any unexpected or client-supplied security fields ({@code actorId}, {@code owner},
 * {@code role}, {@code status}, {@code sessionId}, {@code loginId}). Never logs credentials or tokens.
 */
public final class TrustedAuthHttpServer implements AutoCloseable {
    private static final Set<String> LOGIN_FIELDS = Set.of("username", "password");
    private static final Set<String> NAME_FIELDS = Set.of("expectedVersion", "name");
    private static final Set<String> PASSWORD_FIELDS =
            Set.of("expectedVersion", "currentPassword", "newPassword", "confirmation");
    private static final String LOGIN_BUSY_MESSAGE = "Hệ thống đang bận. Vui lòng thử lại sau!";

    private final HttpsServer server;
    private final ThreadPoolExecutor pool;
    private final Semaphore loginPermits;
    private final TrustedAuthBackendService service;

    public TrustedAuthHttpServer(InetSocketAddress bindAddress, SSLContext ssl, TrustedAuthBackendService service)
            throws IOException {
        this(bindAddress, ssl, service, 4);
    }

    public TrustedAuthHttpServer(
            InetSocketAddress bindAddress,
            SSLContext ssl,
            TrustedAuthBackendService service,
            int maxConcurrentLogins) throws IOException {
        Objects.requireNonNull(bindAddress, "bindAddress");
        Objects.requireNonNull(ssl, "ssl");
        this.service = Objects.requireNonNull(service, "service");
        if (maxConcurrentLogins <= 0) {
            throw new IllegalArgumentException("maxConcurrentLogins must be positive");
        }
        this.loginPermits = new Semaphore(maxConcurrentLogins);
        this.pool = new ThreadPoolExecutor(
                4, 16, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32),
                r -> {
                    Thread t = new Thread(r, "trusted-auth-http");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
        this.server = HttpsServer.create(bindAddress, 32);
        this.server.setHttpsConfigurator(new HttpsConfigurator(ssl) {
            @Override
            public void configure(HttpsParameters params) {
                var defaults = getSSLContext().getDefaultSSLParameters();
                defaults.setProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
                params.setSSLParameters(defaults);
            }
        });
        this.server.setExecutor(pool);
        this.server.createContext("/", this::handle);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void start() {
        server.start();
    }

    @Override
    public void close() {
        server.stop(1);
        pool.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        handleCoreExchange(exchange, service, loginPermits);
    }

    /** Handles core Auth & US-013 routes so unified server endpoints can mount the exact same handlers. */
    public static void handleCoreExchange(
            HttpExchange exchange,
            TrustedAuthBackendService service,
            Semaphore loginPermits) throws IOException {
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        try {
            if (!dispatchCoreRoute(exchange, service, loginPermits)) {
                sendWire(exchange, 404, Map.of("status", "NOT_FOUND"));
            }
        } catch (IllegalArgumentException | IOException badInput) {
            trySendWire(exchange, 400, Map.of("status", "VALIDATION_ERROR"));
        } catch (RuntimeException failure) {
            trySendWire(exchange, 503, Map.of("status", "SYSTEM_ERROR"));
        } finally {
            exchange.close();
        }
    }

    private static boolean dispatchCoreRoute(
            HttpExchange exchange,
            TrustedAuthBackendService service,
            Semaphore loginPermits) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();

        if ("/auth/session".equals(path) && "POST".equals(method)) {
            handleLogin(exchange, service, loginPermits);
            return true;
        }
        if ("/auth/me".equals(path) && "GET".equals(method)) {
            handleCurrentAccount(exchange, service);
            return true;
        }
        if ("/auth/session".equals(path) && "DELETE".equals(method)) {
            handleLogout(exchange, service);
            return true;
        }
        if ("/auth/export-session".equals(path) && "POST".equals(method)) {
            handleMintExportSession(exchange, service);
            return true;
        }
        if ("/account/me".equals(path) && "GET".equals(method)) {
            handleViewAccount(exchange, service);
            return true;
        }
        if ("/account/me".equals(path) && "PATCH".equals(method)) {
            handleUpdateName(exchange, service);
            return true;
        }
        if ("/account/me/password".equals(path) && "POST".equals(method)) {
            handleChangePassword(exchange, service);
            return true;
        }
        return false;
    }

    private static void handleLogin(
            HttpExchange exchange,
            TrustedAuthBackendService service,
            Semaphore loginPermits) throws IOException {
        if (!loginPermits.tryAcquire()) {
            sendWire(exchange, 429, Map.of(
                    "status", AuthStatus.SYSTEM_ERROR.name(),
                    "message", LOGIN_BUSY_MESSAGE));
            return;
        }
        try {
            Map<String, String> body = TrustedAuthWire.decode(
                    exchange.getRequestBody(), TrustedAuthWire.MAX_AUTH_REQUEST_BYTES);
            TrustedAuthWire.requireExactFields(body, LOGIN_FIELDS);
            LoginResult result = service.login(body.get("username"), body.get("password"));
            var auth = result.authResult();
            var payload = new TreeMap<String, String>();
            payload.put("status", auth.status().name());
            if (auth.message() != null) {
                payload.put("message", auth.message());
            }
            if (auth.isSuccess()) {
                Account a = auth.account().orElseThrow();
                payload.put("token", result.bearerToken());
                payload.put("id", Long.toString(a.userId()));
                payload.put("username", a.username());
                payload.put("name", a.hoTen());
                payload.put("role", a.role().name());
            }
            int httpStatus = switch (auth.status()) {
                case SUCCESS -> 200;
                case VALIDATION_ERROR -> 400;
                case INVALID_CREDENTIALS -> 401;
                case ACCOUNT_LOCKED -> 423;
                case SYSTEM_ERROR -> 503;
            };
            sendWire(exchange, httpStatus, payload);
        } finally {
            loginPermits.release();
        }
    }

    private static void handleCurrentAccount(HttpExchange exchange, TrustedAuthBackendService service)
            throws IOException {
        requireEmptyBody(exchange);
        String token = extractBearerOrNull(exchange);
        CurrentSessionResult res = service.currentAccount(token);
        if (!res.authorized()) {
            sendWire(exchange, 401, Map.of("status", "DENIED"));
            return;
        }
        Account a = res.account();
        sendWire(exchange, 200, Map.of(
                "status", "AUTHORIZED",
                "id", Long.toString(a.userId()),
                "username", a.username(),
                "name", a.hoTen(),
                "role", a.role().name()));
    }

    private static void handleLogout(HttpExchange exchange, TrustedAuthBackendService service) throws IOException {
        requireEmptyBody(exchange);
        String token = extractBearerOrNull(exchange);
        if (token == null) {
            sendWire(exchange, 401, Map.of("status", "DENIED"));
            return;
        }
        LogoutResult res = service.logout(token);
        sendWire(exchange, 200, Map.of("status", res.revoked() ? "REVOKED" : "ALREADY_REVOKED"));
    }

    private static void handleMintExportSession(HttpExchange exchange, TrustedAuthBackendService service)
            throws IOException {
        requireEmptyBody(exchange);
        String token = extractBearerOrNull(exchange);
        ExportMintResult res = service.mintExportSession(token);
        if (!res.authorized()) {
            sendWire(exchange, 403, Map.of("status", "DENIED"));
            return;
        }
        Account a = res.account();
        sendWire(exchange, 200, Map.of(
                "status", "AUTHORIZED",
                "token", res.exportBearerToken(),
                "id", Long.toString(a.userId()),
                "username", a.username(),
                "name", a.hoTen(),
                "role", a.role().name()));
    }

    private static void handleViewAccount(HttpExchange exchange, TrustedAuthBackendService service) throws IOException {
        requireEmptyBody(exchange);
        String token = extractBearerOrNull(exchange);
        PersonalAccountResult res = service.viewOwnAccount(token);
        sendPersonalAccountResult(exchange, res);
    }

    private static void handleUpdateName(HttpExchange exchange, TrustedAuthBackendService service) throws IOException {
        String token = extractBearerOrNull(exchange);
        Map<String, String> body = TrustedAuthWire.decode(
                exchange.getRequestBody(), TrustedAuthWire.MAX_AUTH_REQUEST_BYTES);
        TrustedAuthWire.requireExactFields(body, NAME_FIELDS);
        long expectedVersion = parseVersion(body.get("expectedVersion"));
        PersonalAccountResult res = service.updateOwnName(token, expectedVersion, body.get("name"));
        sendPersonalAccountResult(exchange, res);
    }

    private static void handleChangePassword(HttpExchange exchange, TrustedAuthBackendService service)
            throws IOException {
        String token = extractBearerOrNull(exchange);
        Map<String, String> body = TrustedAuthWire.decode(
                exchange.getRequestBody(), TrustedAuthWire.MAX_AUTH_REQUEST_BYTES);
        TrustedAuthWire.requireExactFields(body, PASSWORD_FIELDS);
        long expectedVersion = parseVersion(body.get("expectedVersion"));
        PersonalAccountResult res = service.changeOwnPassword(
                token,
                expectedVersion,
                body.get("currentPassword"),
                body.get("newPassword"),
                body.get("confirmation"));
        sendPersonalAccountResult(exchange, res);
    }

    private static void sendPersonalAccountResult(HttpExchange exchange, PersonalAccountResult res)
            throws IOException {
        var payload = new TreeMap<String, String>();
        payload.put("status", res.status().name());
        if (res.status() == Status.SUCCESS) {
            PersonalAccountProfile profile = res.profile();
            Account a = profile.account();
            payload.put("id", Long.toString(a.userId()));
            payload.put("username", a.username());
            payload.put("name", a.hoTen());
            payload.put("role", a.role().name());
            payload.put("state", profile.state());
            payload.put("version", Long.toString(profile.version()));
        }
        for (var err : res.fieldErrors().entrySet()) {
            payload.put("err." + err.getKey(), err.getValue());
        }
        int httpStatus = switch (res.status()) {
            case SUCCESS, SIGNED_OUT -> 200;
            case VALIDATION_ERROR -> 400;
            case DENIED -> 403;
            case NOT_FOUND -> 404;
            case CONFLICT -> 409;
            case SYSTEM_ERROR -> 503;
        };
        sendWire(exchange, httpStatus, payload);
    }

    private static void trySendWire(HttpExchange exchange, int httpStatus, Map<String, String> payload) {
        if (exchange.getResponseCode() != -1) {
            return;
        }
        try {
            sendWire(exchange, httpStatus, payload);
        } catch (IOException ignored) {
            // Client already disconnected before/during error response write.
        }
    }

    private static void sendWire(HttpExchange exchange, int httpStatus, Map<String, String> payload)
            throws IOException {
        byte[] encoded = TrustedAuthWire.encode(payload);
        exchange.getResponseHeaders().set("Content-Type", TrustedAuthWire.MIME);
        exchange.sendResponseHeaders(httpStatus, encoded.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(encoded);
        }
    }

    private static String extractBearerOrNull(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            return null;
        }
        return header.substring(7);
    }

    private static void requireEmptyBody(HttpExchange exchange) throws IOException {
        byte[] extra = exchange.getRequestBody().readNBytes(1);
        if (extra.length > 0) {
            throw new IllegalArgumentException("Unexpected request body");
        }
    }

    private static long parseVersion(String raw) {
        try {
            long parsed = Long.parseLong(raw);
            if (parsed < 0L) {
                throw new IllegalArgumentException("Negative version");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid version");
        }
    }
}
