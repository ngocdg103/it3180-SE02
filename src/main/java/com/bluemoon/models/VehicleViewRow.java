package com.bluemoon.models;

import java.util.Objects;

/** US-022 immutable view/result projection reconstructable from stored revision IDs. */
public record VehicleViewRow(
        VehicleIdentityRevision identity,
        VehicleTypeRevision typeRevision,
        VehicleMembershipRevision membershipRevision) {
    public VehicleViewRow {
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(typeRevision, "typeRevision");
        Objects.requireNonNull(membershipRevision, "membershipRevision");
        if (identity.vehicleId() != typeRevision.vehicleId()
                || identity.vehicleId() != membershipRevision.vehicleId()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }
}
