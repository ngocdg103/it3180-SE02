package com.bluemoon.dao;

/** US-022 immutable billing source reference linking an invoice line to exact retained vehicle revisions. */
public record VehicleSourceRef(
        long vehicleId,
        long identityRevisionId,
        long typeRevisionId,
        long membershipRevisionId) {
    public VehicleSourceRef {
        if (vehicleId <= 0 || identityRevisionId <= 0 || typeRevisionId <= 0 || membershipRevisionId <= 0) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }
}
