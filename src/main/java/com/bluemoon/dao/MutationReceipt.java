package com.bluemoon.dao;

import java.util.Objects;
import java.util.UUID;

/** US-022 durable idempotency ledger receipt referencing immutable result revisions. */
public record MutationReceipt(
        UUID requestId,
        String actionKind,
        long actorUserId,
        int payloadVersion,
        String payloadSha256,
        String state,
        Long vehicleId,
        Long resultIdentityRevisionId,
        Long resultTypeRevisionId,
        Long resultMembershipRevisionId) {
    public MutationReceipt {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(actionKind, "actionKind");
        Objects.requireNonNull(payloadSha256, "payloadSha256");
        Objects.requireNonNull(state, "state");
    }
}
