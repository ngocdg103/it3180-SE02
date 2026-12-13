package com.bluemoon.services;

import com.bluemoon.dao.PersonalAccountRepository;
import com.bluemoon.dao.PersonalAccountRepository.Refused;
import com.bluemoon.models.Account;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.PersonalAccountProfile;
import com.bluemoon.models.PersonalAccountResult;
import com.bluemoon.models.PersonalAccountResult.Status;
import org.mindrot.jbcrypt.BCrypt;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * US-013 (WBS 2.3.1.2.3): own-account view, name change and password change.
 * Identity comes only from the live SessionContext; every call holds AuthService.AUTH_LOCK, so login/logout
 * cannot replace the session mid-operation and no stale callback can republish it.
 * Session-wide effects happen only after the DAO commit: name -> publish the returned Account; password ->
 * clear the current-process session (no other process/device is revoked).
 * Results never carry exception text, SQL or credentials.
 */
public final class PersonalAccountServiceImpl implements PersonalAccountService {
    private static final int NAME_MAX = 50, PASSWORD_MIN = 6, PASSWORD_MAX_BYTES = 72, COST = 12;
    private final PersonalAccountRepository accounts;

    public PersonalAccountServiceImpl(PersonalAccountRepository accounts) {
        this.accounts = Objects.requireNonNull(accounts);
    }

    @Override public PersonalAccountResult view() {
        synchronized (AuthService.AUTH_LOCK) {
            var actor = SessionContext.getCurrentUser().orElse(null);
            if (actor == null) return PersonalAccountResult.failure(Status.DENIED);
            try {
                var stored = accounts.find(actor.userId()).orElse(null);
                if (stored == null) return PersonalAccountResult.failure(Status.NOT_FOUND);
                if (!own(actor, stored) || !"ACTIVE".equals(stored.state())) return PersonalAccountResult.failure(Status.DENIED);
                return PersonalAccountResult.success(stored);
            } catch (SQLException | RuntimeException failure) {
                return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
            }
        }
    }

    @Override public PersonalAccountResult updateName(long expectedVersion, String name) {
        if (name == null || name.isBlank()) return invalid("name", "Họ tên không được để trống.");
        if (name.codePointCount(0, name.length()) > NAME_MAX) return invalid("name", "Họ tên tối đa 50 ký tự.");
        synchronized (AuthService.AUTH_LOCK) {
            var actor = SessionContext.getCurrentUser().orElse(null);
            if (actor == null) return PersonalAccountResult.failure(Status.DENIED);
            try {
                var saved = accounts.inTransaction(actor.userId(), expectedVersion, (locked, writer) -> {
                    if (!own(actor, locked.profile())) throw new Denied();
                    return writer.name(name);
                });
                // Committed: publish the exact Account the UI receives (it compares by identity)
                // while preserving the active login session id so open shells refresh safely.
                SessionContext.refreshCurrentUser(actor, saved.account());
                return PersonalAccountResult.success(saved);
            } catch (Denied denied) {
                return PersonalAccountResult.failure(Status.DENIED);
            } catch (Refused refused) {
                return PersonalAccountResult.failure(refusal(refused));
            } catch (SQLException | RuntimeException failure) {
                return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
            }
        }
    }

    @Override public PersonalAccountResult changePassword(PasswordChangeForm form) {
        var errors = passwordErrors(form);
        if (!errors.isEmpty()) return new PersonalAccountResult(Status.VALIDATION_ERROR, null, errors);
        // Hash before taking the Auth lock / row lock: cost-12 hashing is the slow part.
        String hash = BCrypt.hashpw(form.newPassword(), BCrypt.gensalt(COST));
        synchronized (AuthService.AUTH_LOCK) {
            var actor = SessionContext.getCurrentUser().orElse(null);
            if (actor == null) return PersonalAccountResult.failure(Status.DENIED);
            try {
                accounts.inTransaction(actor.userId(), form.expectedVersion(), (locked, writer) -> {
                    if (!own(actor, locked.profile())) throw new Denied();
                    // Plain check only: no login(), no failure counter or lock change (US-012 untouched).
                    if (!BCrypt.checkpw(form.currentPassword(), locked.passwordHash())) throw new WrongCurrent();
                    return writer.passwordHash(hash);
                });
            } catch (Denied denied) {
                return PersonalAccountResult.failure(Status.DENIED);
            } catch (WrongCurrent wrong) {
                return invalid("currentPassword", "Mật khẩu hiện tại không đúng.");
            } catch (Refused refused) {
                return PersonalAccountResult.failure(refusal(refused));
            } catch (SQLException | RuntimeException failure) {
                return PersonalAccountResult.failure(Status.SYSTEM_ERROR);
            }
            // Committed: sign out this process only. Other processes/devices keep their sessions.
            SessionContext.clear();
            return PersonalAccountResult.failure(Status.SIGNED_OUT);
        }
    }

    /** Authoritative checks, no trimming. Blank new passwords are refused because login() rejects them. */
    static Map<String, String> passwordErrors(PasswordChangeForm form) {
        var errors = new LinkedHashMap<String, String>();
        if (form == null) { errors.put("form", "Thiếu dữ liệu đổi mật khẩu."); return errors; }
        String current = form.currentPassword(), next = form.newPassword(), confirm = form.confirmation();
        if (current == null || current.isEmpty()) errors.put("currentPassword", "Vui lòng nhập mật khẩu hiện tại.");
        if (next == null || next.isEmpty()) errors.put("newPassword", "Vui lòng nhập mật khẩu mới.");
        else if (next.isBlank() || next.codePointCount(0, next.length()) < PASSWORD_MIN)
            errors.put("newPassword", "Mật khẩu mới tối thiểu 6 ký tự và không chỉ gồm khoảng trắng.");
        else if (next.getBytes(StandardCharsets.UTF_8).length > PASSWORD_MAX_BYTES)
            errors.put("newPassword", "Mật khẩu mới tối đa 72 byte UTF-8.");
        else if (next.equals(current)) errors.put("newPassword", "Mật khẩu mới phải khác mật khẩu hiện tại.");
        if (confirm == null || confirm.isEmpty()) errors.put("confirmation", "Vui lòng xác nhận mật khẩu mới.");
        else if (!confirm.equals(next)) errors.put("confirmation", "Xác nhận mật khẩu không khớp.");
        return errors;
    }

    /** The stored row must be the session's own account with unchanged identity and role. */
    private static boolean own(Account actor, PersonalAccountProfile stored) {
        var a = stored.account();
        return a.userId() == actor.userId() && a.username().equals(actor.username()) && a.role() == actor.role();
    }

    private static Status refusal(Refused refused) {
        switch (refused.reason()) {
            case STALE: return Status.CONFLICT;
            case MISSING: return Status.NOT_FOUND;
            default: return Status.DENIED;
        }
    }

    private static PersonalAccountResult invalid(String field, String message) {
        return new PersonalAccountResult(Status.VALIDATION_ERROR, null, Map.of(field, message));
    }

    /** Thrown inside the DAO callback so the transaction rolls back before any write. */
    private static final class Denied extends RuntimeException {
        Denied() { super(null, null, false, false); }
    }
    private static final class WrongCurrent extends RuntimeException {
        WrongCurrent() { super(null, null, false, false); }
    }
}
