package com.bluemoon.dao;

import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityStatus;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** US-023 single-connection REPEATABLE_READ transaction port. */
public interface UtilityTx {
    Optional<UtilityMutationReceipt> claimOrLoadRequest(UUID requestId, String actionKind, long actorUserId,
                                                        int payloadVersion, String payloadSha256) throws SQLException;
    void completeRequest(UUID requestId, long obligationId, Long confirmationId,
                         UtilityStatus resultStatus, long resultVersion) throws SQLException;
    Optional<String> lockHouseholdApartmentSnapshot(String maHo) throws SQLException;
    Optional<UtilityObligationView> findByBusinessKeyForUpdate(UtilityProvider provider, String externalInvoiceKey)
            throws SQLException;
    Optional<UtilityObligationView> findByIdForUpdate(long obligationId) throws SQLException;
    UtilityObligationView insertObligation(UtilityProvider provider, String externalInvoiceKey, String maHo,
                                           String entryApartmentCode, String period, BigDecimal amount,
                                           long createdBy, Instant createdAt) throws SQLException;
    UtilityObligationView insertFullConfirmation(long obligationId, long expectedVersion, BigDecimal confirmedAmount,
                                                 long confirmedBy, Instant confirmedAt) throws SQLException;
    UtilityObligationView loadImmutableResult(UtilityMutationReceipt receipt) throws SQLException;
    Connection connection();
    void rollbackOnly();
}
