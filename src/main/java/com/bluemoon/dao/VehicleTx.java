package com.bluemoon.dao;

import com.bluemoon.models.VehicleIdentityRevision;
import com.bluemoon.models.VehicleMembershipRevision;
import com.bluemoon.models.VehicleTypeRevision;
import com.bluemoon.models.VehicleViewRow;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** US-022 single-connection REPEATABLE_READ transaction port owned by Service/DAO boundary. */
public interface VehicleTx {
    void acquirePublicationFence() throws SQLException;
    boolean isMutationCapabilityEnabled() throws SQLException;
    Optional<MutationReceipt> claimOrLoadRequest(UUID requestId, String actionKind, long actorUserId,
                                                 int payloadVersion, String payloadSha256) throws SQLException;
    void completeRequest(UUID requestId, long vehicleId, long identityRevisionId,
                         long typeRevisionId, long membershipRevisionId) throws SQLException;
    List<YearMonth> listIssuedPeriodsLocking() throws SQLException;
    void lockPlateKeysOrdered(List<String> canonicalPlates) throws SQLException;
    void lockHouseholdsOrdered(List<String> maHoList) throws SQLException;
    Optional<VehicleIdentityRevision> findCurrentIdentityForUpdate(long vehicleId) throws SQLException;
    List<VehicleTypeRevision> findActiveTypeRevisionsForUpdate(long vehicleId) throws SQLException;
    List<VehicleMembershipRevision> findActiveMembershipsByPlateForUpdate(String canonicalPlate) throws SQLException;
    VehicleViewRow loadImmutableResult(MutationReceipt receipt) throws SQLException;
    VehicleIdentityRevision appendIdentityRevision(VehicleIdentityRevision rev, Long supersedeId) throws SQLException;
    VehicleTypeRevision appendTypeRevision(VehicleTypeRevision rev, Long supersedeId) throws SQLException;
    VehicleMembershipRevision appendMembershipRevision(VehicleMembershipRevision rev, Long supersedeId) throws SQLException;
    Connection connection();
    void rollbackOnly();
}
