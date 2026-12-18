package com.bluemoon.services;

import com.bluemoon.auth.TrustedAuthHttpClient;
import com.bluemoon.auth.TrustedAuthHttpClient.TransportException;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.services.RemoteAuthenticationService.ActiveSessionToken;
import java.util.Map;
import java.util.Objects;

/**
 * Desktop remote {@link PersonalAccountService} over verified HTTPS (contract #90).
 *
 * <p>Preserves exact US-013 result/status/field-error semantics for Dev-2 UI without JDBC,
 * password_hash, or client-side BCrypt. Fences stale callbacks against local session generation
 * and bearer identity, and clears local authority on lost-response password mutations without retry.
 */
public final class RemotePersonalAccountService implements PersonalAccountService {
    private static final int NAME_MAX = 50;

    private final TrustedAuthHttpClient client;
    private final RemoteAuthenticationService auth;

    public RemotePersonalAccountService(TrustedAuthHttpClient client, RemoteAuthenticationService auth) {
        this.client = Objects.requireNonNull(client, "client");
        this.auth = Objects.requireNonNull(auth, "auth");
    }

    @Override
    public PersonalAccountResult view() {
        ActiveSessionToken session = auth.captureActiveSession();
        if (session == null) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        PersonalAccountResult result;
        try {
            result = client.viewOwnAccount(session.bearerToken());
        } catch (TransportException | RuntimeException failure) {
            return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
        }
        if (!auth.isSameActiveSession(session)) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        return result;
    }

    @Override
    public PersonalAccountResult updateName(long expectedVersion, String name) {
        if (name == null || name.isBlank()) {
            return invalid("name", "Họ tên không được để trống.");
        }
        if (name.codePointCount(0, name.length()) > NAME_MAX) {
            return invalid("name", "Họ tên tối đa 50 ký tự.");
        }
        ActiveSessionToken session = auth.captureActiveSession();
        if (session == null) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        PersonalAccountResult result;
        try {
            result = client.updateOwnName(session.bearerToken(), expectedVersion, name);
        } catch (TransportException | RuntimeException failure) {
            return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
        }
        if (result.status() == Status.SUCCESS) {
            // Fence stale callback: only refresh local display cache if exact same session/bearer is still live.
            if (!auth.refreshNameIfCurrentSession(session, result.profile().account())) {
                return PersonalAccountResult.failure(Status.DENIED);
            }
            return result;
        }
        if (!auth.isSameActiveSession(session)) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        return result;
    }

    @Override
    public PersonalAccountResult changePassword(PasswordChangeForm form) {
        Map<String, String> errors = PersonalAccountServiceImpl.passwordErrors(form);
        if (!errors.isEmpty()) {
            return new PersonalAccountResult(Status.VALIDATION_ERROR, null, errors);
        }
        ActiveSessionToken session = auth.captureActiveSession();
        if (session == null) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        PersonalAccountResult result;
        try {
            result = client.changeOwnPassword(
                    session.bearerToken(),
                    form.expectedVersion(),
                    form.currentPassword(),
                    form.newPassword(),
                    form.confirmation());
        } catch (TransportException | RuntimeException uncertainCommit) {
            // Lost response after possible password commit: clear initiating local authority,
            // never announce false success and never auto-retry the password mutation.
            auth.clearIfCurrentSession(session);
            return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
        }
        if (result.status() == Status.SIGNED_OUT) {
            // Initiating process signs out after committed password change.
            auth.clearIfCurrentSession(session);
            return PersonalAccountResult.failure(Status.SIGNED_OUT);
        }
        if (!auth.isSameActiveSession(session)) {
            return PersonalAccountResult.failure(Status.DENIED);
        }
        return result;
    }

    private static PersonalAccountResult invalid(String field, String message) {
        return new PersonalAccountResult(Status.VALIDATION_ERROR, null, Map.of(field, message));
    }
}
