package com.bluemoon.auth;

import com.bluemoon.models.Account;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import com.bluemoon.services.AuthResult;
import com.bluemoon.services.AuthStatus;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javafx.application.Platform;
import javax.net.ssl.SSLContext;

/**
 * Desktop verified-HTTPS transport client for trusted Auth & Own-Account routes (contract #90).
 *
 * <p>Holds ONLY endpoint URI and TLS context; contains ZERO JDBC, DB credentials, password hashes,
 * or BCrypt operations. Refuses execution on the JavaFX application thread.
 */
public final class TrustedAuthHttpClient {
    public record LoginWireResponse(AuthResult authResult, String bearerToken) { }

    public record ExportSessionWireResponse(boolean authorized, String exportBearerToken, Account account) {
        public ExportSessionWireResponse {
            if (authorized ? (exportBearerToken == null || account == null) : (exportBearerToken != null || account != null)) {
                throw new IllegalArgumentException("Only authorized export response carries token and account");
            }
        }

        @Override
        public String toString() {
            return "ExportSessionWireResponse[authorized=" + authorized + ", account=" + account + "]";
        }
    }

    public static final class TransportException extends IOException {
        public TransportException(String message, Throwable cause) {
            super(message, cause);
        }

        public TransportException(String message) {
            super(message);
        }
    }

    private final URI endpoint;
    private final HttpClient http;

    public TrustedAuthHttpClient(URI endpoint, SSLContext ssl) {
        this(endpoint, ssl, Duration.ofSeconds(5), Duration.ofSeconds(30));
    }

    public TrustedAuthHttpClient(URI endpoint, SSLContext ssl, Duration connectTimeout, Duration requestTimeout) {
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(ssl, "ssl");
        Objects.requireNonNull(connectTimeout, "connectTimeout");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        if (!"https".equals(endpoint.getScheme())
                || endpoint.getUserInfo() != null
                || endpoint.getQuery() != null
                || endpoint.getFragment() != null) {
            throw new IllegalArgumentException("Verified HTTPS endpoint required without userInfo/query");
        }
        this.endpoint = endpoint;
        this.http = HttpClient.newBuilder()
                .sslContext(ssl)
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.requestTimeout = requestTimeout;
    }

    private final Duration requestTimeout;

    public LoginWireResponse login(String username, String password) throws TransportException {
        Map<String, String> data = send("POST", "/auth/session", null,
                Map.of("username", username, "password", password));
        AuthStatus status = parseEnum(AuthStatus.class, data.get("status"));
        if (status == AuthStatus.SUCCESS) {
            String token = requireField(data, "token");
            if (!TrustedAuthWire.isValidBearerFormat(token)) {
                throw new TransportException("Invalid bearer token from backend");
            }
            Account account = parseAccount(data);
            return new LoginWireResponse(AuthResult.success(account), token);
        }
        String message = data.getOrDefault("message",
                "Không thể đăng nhập do lỗi hệ thống. Vui lòng thử lại sau!");
        return new LoginWireResponse(AuthResult.failure(status, message), null);
    }

    public Optional<Account> currentAccount(String bearerToken) throws TransportException {
        Map<String, String> data = send("GET", "/auth/me", bearerToken, null);
        String status = data.get("status");
        if ("AUTHORIZED".equals(status)) {
            return Optional.of(parseAccount(data));
        }
        if ("DENIED".equals(status)) {
            return Optional.empty();
        }
        throw new TransportException("Unexpected /auth/me response");
    }

    public boolean logout(String bearerToken) throws TransportException {
        Map<String, String> data = send("DELETE", "/auth/session", bearerToken, null);
        String status = data.get("status");
        if ("REVOKED".equals(status) || "ALREADY_REVOKED".equals(status)) {
            return true;
        }
        if ("DENIED".equals(status)) {
            return false;
        }
        throw new TransportException("Unexpected /auth/session logout response");
    }

    public ExportSessionWireResponse mintExportSession(String coreBearerToken) throws TransportException {
        if (!TrustedAuthWire.isValidBearerFormat(coreBearerToken)) {
            return new ExportSessionWireResponse(false, null, null);
        }
        Map<String, String> data = send("POST", "/auth/export-session", coreBearerToken, null);
        String status = data.get("status");
        if ("AUTHORIZED".equals(status)) {
            String exportToken = requireField(data, "token");
            if (!TrustedAuthWire.isValidBearerFormat(exportToken)) {
                throw new TransportException("Invalid export bearer token from backend");
            }
            Account account = parseAccount(data);
            return new ExportSessionWireResponse(true, exportToken, account);
        }
        if ("DENIED".equals(status)) {
            return new ExportSessionWireResponse(false, null, null);
        }
        throw new TransportException("Unexpected /auth/export-session response");
    }

    public PersonalAccountResult viewOwnAccount(String bearerToken) throws TransportException {
        Map<String, String> data = send("GET", "/account/me", bearerToken, null);
        return parsePersonalAccountResult(data);
    }

    public PersonalAccountResult updateOwnName(String bearerToken, long expectedVersion, String name)
            throws TransportException {
        Map<String, String> data = send("PATCH", "/account/me", bearerToken,
                Map.of("expectedVersion", Long.toString(expectedVersion), "name", name));
        return parsePersonalAccountResult(data);
    }

    public PersonalAccountResult changeOwnPassword(
            String bearerToken,
            long expectedVersion,
            String currentPassword,
            String newPassword,
            String confirmation) throws TransportException {
        Map<String, String> data = send("POST", "/account/me/password", bearerToken, Map.of(
                "expectedVersion", Long.toString(expectedVersion),
                "currentPassword", currentPassword,
                "newPassword", newPassword,
                "confirmation", confirmation));
        return parsePersonalAccountResult(data);
    }

    private Map<String, String> send(String method, String path, String bearerToken, Map<String, String> body)
            throws TransportException {
        if (Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Network work must run off the JavaFX application thread");
        }
        try {
            HttpRequest.Builder req = HttpRequest.newBuilder(endpoint.resolve(path))
                    .timeout(requestTimeout)
                    .header("Content-Type", TrustedAuthWire.MIME);
            if (bearerToken != null) {
                req.header("Authorization", "Bearer " + bearerToken);
            }
            if (body == null) {
                req.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                req.method(method, HttpRequest.BodyPublishers.ofByteArray(TrustedAuthWire.encode(body)));
            }
            HttpResponse<InputStream> response = http.send(req.build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = response.body()) {
                return TrustedAuthWire.decode(in, TrustedAuthWire.MAX_ENVELOPE_BYTES);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new TransportException("Interrupted waiting for trusted auth backend", ex);
        } catch (IOException | RuntimeException ex) {
            throw new TransportException("Trusted auth HTTPS call failed", ex);
        }
    }

    private static PersonalAccountResult parsePersonalAccountResult(Map<String, String> data)
            throws TransportException {
        Status status = parseEnum(Status.class, data.get("status"));
        var fieldErrors = new LinkedHashMap<String, String>();
        for (var entry : data.entrySet()) {
            if (entry.getKey().startsWith("err.")) {
                fieldErrors.put(entry.getKey().substring(4), entry.getValue());
            }
        }
        if (status == Status.SUCCESS) {
            Account account = parseAccount(data);
            String state = requireField(data, "state");
            long version = parseLong(requireField(data, "version"));
            return PersonalAccountResult.success(new PersonalAccountProfile(account, state, version));
        }
        return new PersonalAccountResult(status, null, fieldErrors);
    }

    private static Account parseAccount(Map<String, String> data) throws TransportException {
        long id = parseLong(requireField(data, "id"));
        String username = requireField(data, "username");
        String name = requireField(data, "name");
        Role role = parseEnum(Role.class, requireField(data, "role"));
        try {
            return new Account(id, username, name, role);
        } catch (IllegalArgumentException ex) {
            throw new TransportException("Invalid account payload", ex);
        }
    }

    private static String requireField(Map<String, String> data, String key) throws TransportException {
        String value = data.get(key);
        if (value == null) {
            throw new TransportException("Missing wire field: " + key);
        }
        return value;
    }

    private static long parseLong(String raw) throws TransportException {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new TransportException("Invalid numeric wire field", ex);
        }
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw) throws TransportException {
        if (raw == null) {
            throw new TransportException("Missing enum wire field");
        }
        try {
            return Enum.valueOf(type, raw);
        } catch (IllegalArgumentException ex) {
            throw new TransportException("Invalid enum wire field", ex);
        }
    }
}
