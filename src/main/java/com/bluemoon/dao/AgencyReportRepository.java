package com.bluemoon.dao;

import com.bluemoon.models.AgencyReportScope;
import com.bluemoon.services.AgencyReportResult;
import com.bluemoon.services.AgencyReportWork;

/**
 * Signature-only shared contract for Dev-2 ACK; implementation ownership stays Dev-2.
 * Each call opens/closes a fresh read-only REPEATABLE READ transaction. Admit only an explicitly
 * isolated TEST catalog/config AND verified synthetic manifest before reading resident data.
 * Verify scoped relations/evidence/replay, not just matching rows; unknown relation NOT_FOUND,
 * invalid/unverified evidence INCOMPLETE_DATA, never false zero. Counts derive from exact rows.
 * Fingerprint includes scope membership, all output fields and relevant replay/evidence inputs.
 * Parameterized SQL, <=1000 binds/chunk, <=256 fetch batch, 1001 matching-row sentinel;
 * <=16MiB accounted scratch before growth. Sentinel must never hide source invalidity.
 * Statement timeout <=5s, acquisition/network/read bounded by remaining 30s work deadline;
 * poll work between batches, cancel statements and close owned resources on expiry.
 * No session, audit, UI, HTML, source writes, migration or unbounded US015 aggregation.
 */
@FunctionalInterface
public interface AgencyReportRepository {
    AgencyReportResult<AgencyReportSourceSnapshot> snapshot(AgencyReportScope scope, AgencyReportWork work);
}
