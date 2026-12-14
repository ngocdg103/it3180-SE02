package com.bluemoon.dao;

import com.bluemoon.models.Resident;
import com.bluemoon.models.ResidentSnapshot;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

/**
 * US-003 persistence contract with Dev-2 and Dev-3's transaction-owned audit.
 * apply must lock household before residents, recheck BOTH versions and membership, enforce
 * uniqueness/exactly one head, update both residents, increment versions, and append redacted
 * before/after audit in ONE transaction. Audit failure MUST roll everything back.
 * Existing US-002/US-004 writes must participate in the same version protocol.
 * No implementation may independently commit audit or overwrite billing snapshots.
 * Inject Dev-3's AuditTrail through the DAO constructor. Call record on the open business
 * connection before commit; SessionAuditTrail resolves the actor from SessionContext and
 * redacts the allowlisted before/after maps. No actor is accepted in this request.
 * Do not serialize this request into audit; use the field maps described in PR #42.
 */
public interface ResidentUpdateRepository {
    Optional<ResidentSnapshot> findById(long residentId) throws SQLException;

    enum HeadEligibility { ELIGIBLE, INELIGIBLE, STALE }

    /** Server-side preflight only. apply MUST recheck under its own write transaction.
     * Legacy adapters fail closed for head transfers until they implement verified eligibility. */
    default HeadEligibility headEligibility(ResidentSnapshot expected) throws SQLException {
        return HeadEligibility.INELIGIBLE;
    }

    record UpdateRequest(ResidentSnapshot expected, Resident replacement,
                         ResidentSnapshot replacementHead) { }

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
