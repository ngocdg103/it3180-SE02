package com.bluemoon.services;

import com.bluemoon.dao.VehicleBillingSource;
import com.bluemoon.dao.VehicleSourceRef;
import com.bluemoon.models.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VehicleContractTest {
    private static final Instant T0 = Instant.parse("2026-12-31T17:00:00Z"); // 2027-01-01T00:00:00+07:00
    private static final Instant T1 = Instant.parse("2027-01-31T17:00:00Z");

    @Test
    void plateCanonicalizationNormalizesAsciiAndRejectsInvalid() {
        assertEquals("AB1234", VehiclePlate.canonicalize("AB-12.34"));
        assertEquals("AB1234", VehiclePlate.canonicalize("ab 1234"));
        assertEquals("VehiclePlate[redacted]", VehiclePlate.of("AB-12.34").toString());
        assertThrows(IllegalArgumentException.class, () -> VehiclePlate.of(" "));
        assertThrows(IllegalArgumentException.class, () -> VehiclePlate.of("A"));
        assertThrows(IllegalArgumentException.class, () -> VehiclePlate.of("AB_1234"));
        assertThrows(IllegalArgumentException.class, () -> VehiclePlate.of("A".repeat(21)));
    }

    @Test
    void immutableRevisionsAndViewRowEnforceSameVehicleAndHalfOpenIntervals() {
        var id = new VehicleIdentityRevision(10, 1, "AB1234", "AB-12.34", 0, null, null, T0);
        var type = new VehicleTypeRevision(20, 1, VehicleType.MOTO, T0, null, null, null, T0);
        var mem = new VehicleMembershipRevision(30, 1, "H01", T0, T1, null, null, T0);
        var row = new VehicleViewRow(id, type, mem);
        assertEquals(1L, row.identity().vehicleId());

        var otherVehicleMem = new VehicleMembershipRevision(31, 2, "H01", T0, T1, null, null, T0);
        assertThrows(IllegalArgumentException.class, () -> new VehicleViewRow(id, type, otherVehicleMem));
        assertThrows(IllegalArgumentException.class, () -> new VehicleMembershipRevision(32, 1, "H01", T1, T0, null, null, T0));
    }

    @Test
    void resultInvariantsEnforceNullPayloadOnFailure() {
        var ok = VehicleResult.success("ok");
        assertEquals(VehicleResult.Status.SUCCESS, ok.status());
        assertEquals(VehicleField.NONE, ok.field());

        var conflict = VehicleResult.<String>conflict(VehicleResult.ConflictReason.FROZEN_ISSUED_CUTOFF, VehicleField.PERIOD);
        assertNull(conflict.payload());
        assertThrows(IllegalArgumentException.class,
                () -> new VehicleResult<>(VehicleResult.Status.CONFLICT, "bad", VehicleResult.ConflictReason.STALE_VERSION, VehicleField.VERSION));
    }

    @Test
    void billingSourceStatesAndRequestsValidate() {
        var ref = new VehicleSourceRef(1, 10, 20, 30);
        var verified = new VehicleBillingSource.Verified(List.of(ref), List.of(), T0, "US022-SYNTH-2027-01");
        assertEquals(1, verified.motoCount());
        assertEquals(0, verified.carCount());

        var req = new VehicleCorrectRequest(UUID.randomUUID(), 1, 0, 10, 20, 30,
                "AB12.34", VehicleType.MOTO, "H01", T0, null, VehicleCorrectionReason.PLATE_TYPO);
        assertEquals(VehicleCorrectionReason.PLATE_TYPO, req.reason());
    }
}
