package com.bluemoon.dao;

import com.bluemoon.models.UtilityStatus;
import java.util.Objects;
import java.util.UUID;

/** US-023 durable idempotency ledger receipt for exact immutable result reconstruction. */
public record UtilityMutationReceipt(
        UUID requestId,
        String actionKind,
        long actorUserId,
        int payloadVersion,
        String payloadSha256,
        String state,
        Long obligationId,
        Long confirmationId,
        UtilityStatus resultStatus,
        Long resultVersion) {
    public UtilityMutationReceipt {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(actionKind, "actionKind");
        Objects.requireNonNull(payloadSha256, "payloadSha256");
        Objects.requireNonNull(state, "state");
    }
}
