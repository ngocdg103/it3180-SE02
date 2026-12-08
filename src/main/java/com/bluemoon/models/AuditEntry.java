package com.bluemoon.models;

import java.time.Instant;
import java.util.Objects;

/**
 * One audit_logs row. id is 0 before insert. beforeData/afterData are JSON objects of already redacted
 * string fields (or null); the UI shows them as-is and never needs to parse them.
 */
public record AuditEntry(long id, Instant occurredAt, long actorUserId, String actorUsername, Role actorRole,
                         AuditAction action, String objectId, AuditOutcome outcome,
                         String beforeData, String afterData) {
    public AuditEntry {
        Objects.requireNonNull(occurredAt);
        Objects.requireNonNull(actorUsername);
        Objects.requireNonNull(actorRole);
        Objects.requireNonNull(action);
        Objects.requireNonNull(outcome);
    }

    public String objectType() { return action.objectType(); }
}
