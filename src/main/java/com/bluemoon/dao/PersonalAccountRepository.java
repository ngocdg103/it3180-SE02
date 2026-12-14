package com.bluemoon.dao;

import com.bluemoon.models.PersonalAccountProfile;
import java.sql.SQLException;
import java.util.Optional;

/** Service derives actorId from session and serializes with Auth. Never expose LockedAccount to UI. */
public interface PersonalAccountRepository {
    Optional<PersonalAccountProfile> find(long actorId) throws SQLException;
    <T> T inTransaction(long actorId, long expectedVersion, Work<T> work) throws SQLException;
    record LockedAccount(PersonalAccountProfile profile, String passwordHash) {
        @Override public String toString() { return "LockedAccount[redacted]"; }
    }
    @FunctionalInterface interface Work<T> { T apply(LockedAccount account, Writer writer) throws SQLException; }
    interface Writer {
        PersonalAccountProfile name(String name) throws SQLException;
        PersonalAccountProfile passwordHash(String bcryptHash) throws SQLException;
    }
    final class Refused extends SQLException {
        public enum Reason { MISSING, LOCKED, STALE }
        private final Reason reason;
        public Refused(Reason reason) { super("Account operation refused"); this.reason=reason; }
        public Reason reason() { return reason; }
    }
}
