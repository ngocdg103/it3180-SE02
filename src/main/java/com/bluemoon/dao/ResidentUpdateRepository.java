package com.bluemoon.dao;

import com.bluemoon.models.Resident;
import com.bluemoon.models.ResidentSnapshot;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

/**
 * Proposed handoff to Dev-2 (US-003) and Dev-3 (US-019), not a DAO implementation.
 * apply must lock household before residents, recheck BOTH versions and membership, enforce
 * uniqueness/exactly one head, update both residents, increment versions, and append redacted
 * before/after audit using actorId in ONE transaction. Audit failure MUST roll everything back.
 * Existing US-002/US-004 writes must participate in the same version protocol.
 * No implementation may independently commit audit or overwrite billing snapshots.
 * Audit payload must exclude full names/birth dates and mask CCCD; do not serialize this request.
 */
public interface ResidentUpdateRepository {
    Optional<ResidentSnapshot> findById(long residentId) throws SQLException;

    record UpdateRequest(ResidentSnapshot expected, Resident replacement,
                         ResidentSnapshot replacementHead, long actorId) { }

    sealed interface UpdateOutcome permits Updated, Missing, Stale, Rejected { }
    record Updated(ResidentSnapshot snapshot) implements UpdateOutcome { }
    record Missing() implements UpdateOutcome { }
    record Stale() implements UpdateOutcome { }
    /** Atomic rule refusal; nothing written. Keys use SRS field names / replacement_head. */
    record Rejected(Map<String,String> fieldErrors) implements UpdateOutcome {
        public Rejected { fieldErrors = Map.copyOf(fieldErrors); }
    }

    UpdateOutcome apply(UpdateRequest request) throws SQLException, ResidentDuplicateException;
}
