package com.bluemoon.dao;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** US-022 sealed billing source state: never silently turns missing active source into zero. */
public sealed interface VehicleBillingSource {
    record Inactive() implements VehicleBillingSource { }

    record IncompleteData() implements VehicleBillingSource { }

    record Verified(
            List<VehicleSourceRef> motoRefs,
            List<VehicleSourceRef> carRefs,
            Instant cutoffUtc,
            String configVersion) implements VehicleBillingSource {
        public Verified {
            motoRefs = List.copyOf(Objects.requireNonNull(motoRefs, "motoRefs"));
            carRefs = List.copyOf(Objects.requireNonNull(carRefs, "carRefs"));
            Objects.requireNonNull(cutoffUtc, "cutoffUtc");
            if (configVersion == null || configVersion.isBlank()) {
                throw new IllegalArgumentException("VALIDATION_ERROR");
            }
        }

        public int motoCount() { return motoRefs.size(); }
        public int carCount() { return carRefs.size(); }
    }
}
