package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.*;
import com.bluemoon.services.AccessDeniedException;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/** US022 persistence only. Each mutation owns one fresh, bounded REPEATABLE_READ connection. */
public final class VehicleDAO implements VehicleRepository {
    @FunctionalInterface public interface Connections { Connection open() throws SQLException; }
    private static final Executor DIRECT = Runnable::run;
    private final Connections connections;
    private final VehicleTxHooks hooks;

    public VehicleDAO(DatabaseConnection connections) { this(connections::getConnection, VehicleTxHooks.NOOP); }
    public VehicleDAO(Connections connections, VehicleTxHooks hooks) {
        this.connections = Objects.requireNonNull(connections);
        this.hooks = Objects.requireNonNull(hooks);
    }

    private Connection open() throws SQLException {
        Connection c = connections.open();
        try {
            // Connector/J maps this to the socket read timeout, overriding the shared 10s default.
            c.setNetworkTimeout(DIRECT, 5000);
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) { s.execute("SET SESSION innodb_lock_wait_timeout=5"); }
            return c;
        } catch (SQLException | RuntimeException failure) {
            try { c.close(); } catch (SQLException close) { failure.addSuppressed(close); }
            throw failure;
        }
    }

    @Override public <T> T inTransaction(TxWork<T> work, BooleanSupplier admitCommit) throws SQLException {
        Objects.requireNonNull(work); Objects.requireNonNull(admitCommit);
        try (Connection c = open()) {
            Tx tx = new Tx(c);
            boolean commitAttempted = false;
            try {
                T result = work.execute(tx);
                if (tx.rollback) { c.rollback(); return result; }
                tx.fenced();
                if (!tx.pending.isEmpty()) { throw invalid("US022_INCOMPLETE_REQUEST"); }
                hooks.beforeAdmitCommit();
                if (!admitCommit.getAsBoolean()) { throw new AccessDeniedException("Access denied"); }
                hooks.afterAdmitCommitBeforeCommit();
                commitAttempted = true;
                c.commit();
                return result;
            } catch (SQLException | RuntimeException | Error failure) {
                if (commitAttempted) {
                    // A failed reply is not rollback evidence. Service maps this SQLException to UNKNOWN.
                    try { c.abort(DIRECT); } catch (SQLException abort) { failure.addSuppressed(abort); }
                } else {
                    try { c.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                }
                throw failure;
            } finally { tx.active = false; }
        }
    }

    @Override public List<VehicleViewRow> listByHousehold(String maHo) throws SQLException {
        if (maHo == null || maHo.isBlank() || maHo.length() > 20) { throw invalid("US022_HOUSEHOLD_REQUIRED"); }
        try (Connection c = open()) {
            try {
                List<VehicleViewRow> rows = new ArrayList<>();
                try (PreparedStatement s = c.prepareStatement("SELECT i.identity_revision_id,t.type_revision_id,"
                        + "m.membership_revision_id,i.vehicle_id FROM vehicle_membership_revisions m "
                        + "JOIN vehicle_identity_revisions i ON i.vehicle_id=m.vehicle_id AND i.superseded_at IS NULL "
                        + "JOIN vehicle_type_revisions t ON t.vehicle_id=m.vehicle_id AND t.superseded_at IS NULL "
                        + "AND (t.valid_to IS NULL OR m.valid_from<t.valid_to) "
                        + "AND (m.valid_to IS NULL OR t.valid_from<m.valid_to) "
                        + "WHERE m.ma_ho=? AND m.superseded_at IS NULL "
                        + "ORDER BY i.canonical_plate,m.valid_from,t.valid_from")) {
                    s.setString(1, maHo.trim());
                    try (ResultSet r = s.executeQuery()) {
                        while (r.next()) { rows.add(new Tx(c).result(r.getLong(4),r.getLong(1),r.getLong(2),r.getLong(3))); }
                    }
                }
                return List.copyOf(rows);
            } finally { c.rollback(); }
        }
    }

    @Override public Map<String,VehicleBillingSource> loadVerifiedSources(Connection c, Instant cutoff,
                                                                          String configVersion) throws SQLException {
        Objects.requireNonNull(c); Objects.requireNonNull(cutoff);
        if (configVersion == null || configVersion.isBlank() || c.getAutoCommit()
                || c.getTransactionIsolation()!=Connection.TRANSACTION_REPEATABLE_READ) {
            throw invalid("US022_SOURCE_TRANSACTION_REQUIRED");
        }
        if(c.getNetworkTimeout()==0||c.getNetworkTimeout()>5000) { c.setNetworkTimeout(DIRECT,5000); }
        // Caller must enter before its first consistent read. Reentrant acquisition also fences direct callers.
        // Configuration/snapshot and connection lifetime remain caller-owned; never open another connection here.
        try (PreparedStatement s=c.prepareStatement("SELECT id FROM billing_vehicle_fence WHERE id=1 FOR UPDATE");
             ResultSet r=s.executeQuery()) {
            if(!r.next()) { throw invalid("US022_FENCE_MISSING"); }
        }
        Map<String,VehicleBillingSource> result = new LinkedHashMap<>();
        try (PreparedStatement s=c.prepareStatement("SELECT ma_ho FROM households ORDER BY ma_ho");ResultSet r=s.executeQuery()) {
            while(r.next()) { result.put(r.getString(1),new VehicleBillingSource.Verified(List.of(),List.of(),cutoff,configVersion)); }
        }
        Map<String,List<VehicleSourceRef>> motos=new HashMap<>(),cars=new HashMap<>();
        Set<Long> seen=new HashSet<>();
        try (PreparedStatement s=c.prepareStatement("SELECT m.ma_ho,m.vehicle_id,m.membership_revision_id,"
                + "i.identity_revision_id,t.type_revision_id,t.vehicle_type FROM vehicle_membership_revisions m "
                + "LEFT JOIN vehicle_identity_revisions i ON i.vehicle_id=m.vehicle_id AND i.superseded_at IS NULL "
                + "LEFT JOIN vehicle_type_revisions t ON t.vehicle_id=m.vehicle_id AND t.superseded_at IS NULL "
                + "AND t.valid_from<=? AND (t.valid_to IS NULL OR ?<t.valid_to) "
                + "WHERE m.superseded_at IS NULL AND m.valid_from<=? AND (m.valid_to IS NULL OR ?<m.valid_to) "
                + "ORDER BY m.ma_ho,m.vehicle_id")) {
            for(int i=1;i<=4;i++) { instant(s,i,cutoff); }
            try(ResultSet r=s.executeQuery()) {
                boolean invalid=false;
                while(r.next()) {
                    long vehicle=r.getLong(2);String hh=r.getString(1);
                    if(!result.containsKey(hh)||!seen.add(vehicle)||r.getObject(4)==null||r.getObject(5)==null) { invalid=true;continue; }
                    VehicleSourceRef ref=new VehicleSourceRef(vehicle,r.getLong(4),r.getLong(5),r.getLong(3));
                    Map<String,List<VehicleSourceRef>> map="MOTO".equals(r.getString(6))?motos:cars;
                    map.computeIfAbsent(hh,k->new ArrayList<>()).add(ref);
                }
                if(invalid) { result.replaceAll((hh,v)->new VehicleBillingSource.IncompleteData());return Map.copyOf(result); }
            }
        }
        result.replaceAll((hh,v)->new VehicleBillingSource.Verified(motos.getOrDefault(hh,List.of()),
                cars.getOrDefault(hh,List.of()),cutoff,configVersion));
        return Map.copyOf(result);
    }

    private final class Tx implements VehicleTx {
        private final Connection c;
        private boolean fence,enabled,rollback,active=true;
        private final Set<UUID> pending=new HashSet<>();
        Tx(Connection c) { this.c=c; }
        private void live() { if(!active) { throw new IllegalStateException("US022_TRANSACTION_CLOSED"); } }
        private void fenced() throws SQLException { live();if(!fence) { throw invalid("US022_FENCE_REQUIRED"); } }
        private void writable() throws SQLException { fenced();if(!enabled) { throw invalid("US022_MUTATIONS_DISABLED"); } }
        @Override public Connection connection() { live();if(!fence) { throw new IllegalStateException("US022_FENCE_REQUIRED"); }return c; }
        @Override public void rollbackOnly() { live();rollback=true; }
        @Override public void acquirePublicationFence() throws SQLException {
            live();if(fence) { return; }
            try(PreparedStatement s=c.prepareStatement("SELECT mutations_enabled FROM billing_vehicle_fence WHERE id=1 FOR UPDATE");ResultSet r=s.executeQuery()) {
                if(!r.next()) { throw invalid("US022_FENCE_MISSING"); }
                enabled=r.getBoolean(1);fence=true;
            }
            hooks.afterFence();
        }
        @Override public boolean isMutationCapabilityEnabled() throws SQLException { fenced();return enabled; }
        @Override public Optional<MutationReceipt> claimOrLoadRequest(UUID id,String action,long actor,int version,String hash) throws SQLException {
            writable();Objects.requireNonNull(id);
            if(pending.contains(id)) { throw invalid("US022_DUPLICATE_LOCAL_CLAIM"); }
            try(PreparedStatement s=c.prepareStatement("INSERT INTO vehicle_mutation_requests "
                    + "(request_id,action_kind,actor_user_id,payload_version,payload_sha256,state,created_at) "
                    + "VALUES (?,?,?,?,?,'PENDING',UTC_TIMESTAMP(6))")) {
                s.setString(1,id.toString());s.setString(2,action);s.setLong(3,actor);s.setInt(4,version);s.setString(5,hash);
                s.executeUpdate();pending.add(id);hooks.afterPendingClaim();return Optional.empty();
            } catch(SQLException duplicate) { if(duplicate.getErrorCode()!=1062) { throw duplicate; } }
            // Locking read sees winner after wait even when this RR transaction had an older snapshot.
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_mutation_requests WHERE request_id=? FOR UPDATE")) {
                s.setString(1,id.toString());try(ResultSet r=s.executeQuery()) {
                    if(!r.next()) { throw invalid("US022_REQUEST_MISSING"); }
                    return Optional.of(new MutationReceipt(id,r.getString("action_kind"),r.getLong("actor_user_id"),
                            r.getInt("payload_version"),r.getString("payload_sha256"),r.getString("state"),
                            nullableLong(r,"vehicle_id"),nullableLong(r,"result_identity_revision_id"),
                            nullableLong(r,"result_type_revision_id"),nullableLong(r,"result_membership_revision_id")));
                }
            }
        }
        @Override public void completeRequest(UUID id,long vehicle,long identity,long type,long membership) throws SQLException {
            writable();if(!pending.contains(id)) { throw invalid("US022_REQUEST_NOT_OWNED"); }
            result(vehicle,identity,type,membership); // validates the complete projection and same-vehicle references
            try(PreparedStatement s=c.prepareStatement("UPDATE vehicle_mutation_requests SET state='COMPLETED',"
                    + "vehicle_id=?,result_identity_revision_id=?,result_type_revision_id=?,result_membership_revision_id=?,"
                    + "completed_at=UTC_TIMESTAMP(6) WHERE request_id=? AND state='PENDING'")) {
                s.setLong(1,vehicle);s.setLong(2,identity);s.setLong(3,type);s.setLong(4,membership);s.setString(5,id.toString());
                if(s.executeUpdate()!=1) { throw invalid("US022_REQUEST_NOT_PENDING"); }
            }
            pending.remove(id);
        }
        @Override public List<YearMonth> listIssuedPeriodsLocking() throws SQLException {
            fenced();List<YearMonth> rows=new ArrayList<>();
            try(PreparedStatement s=c.prepareStatement("SELECT ky_thu FROM billing_periods WHERE trang_thai='DA_PHAT_HANH' ORDER BY ky_thu FOR UPDATE");ResultSet r=s.executeQuery()) {
                while(r.next()) { rows.add(YearMonth.parse(r.getString(1))); }
            }return List.copyOf(rows);
        }
        @Override public void lockPlateKeysOrdered(List<String> plates) throws SQLException {
            writable();for(String plate:new TreeSet<>(plates)) {
                // INSERT-only desktop capability: do not require UPDATE for a no-op upsert.
                try(PreparedStatement s=c.prepareStatement("INSERT INTO vehicle_plate_keys(canonical_plate) VALUES (?)")) {
                    s.setString(1,plate);s.executeUpdate();
                } catch(SQLException duplicate) { if(duplicate.getErrorCode()!=1062) { throw duplicate; } }
                try(PreparedStatement s=c.prepareStatement("SELECT canonical_plate FROM vehicle_plate_keys WHERE canonical_plate=? FOR UPDATE")) {
                    s.setString(1,plate);try(ResultSet r=s.executeQuery()) { if(!r.next()) { throw invalid("US022_PLATE_KEY_MISSING"); } }
                }
            }
        }
        @Override public void lockHouseholdsOrdered(List<String> households) throws SQLException {
            fenced();for(String hh:new TreeSet<>(households)) {
                try(PreparedStatement s=c.prepareStatement("SELECT ma_ho FROM households WHERE ma_ho=? FOR UPDATE")) {
                    s.setString(1,hh);try(ResultSet r=s.executeQuery()) { if(!r.next()) { throw invalid("US022_HOUSEHOLD_MISSING"); } }
                }
            }
        }
        @Override public Optional<VehicleIdentityRevision> findCurrentIdentityForUpdate(long vehicle) throws SQLException {
            fenced();try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_identity_revisions WHERE vehicle_id=? AND superseded_at IS NULL FOR UPDATE")) {
                s.setLong(1,vehicle);try(ResultSet r=s.executeQuery()) {
                    if(!r.next()) { return Optional.empty(); }VehicleIdentityRevision row=identity(r);
                    if(r.next()) { throw invalid("US022_MULTIPLE_IDENTITIES"); }return Optional.of(row);
                }
            }
        }
        @Override public List<VehicleTypeRevision> findActiveTypeRevisionsForUpdate(long vehicle) throws SQLException {
            fenced();List<VehicleTypeRevision> rows=new ArrayList<>();
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_type_revisions WHERE vehicle_id=? AND superseded_at IS NULL ORDER BY valid_from,type_revision_id FOR UPDATE")) {
                s.setLong(1,vehicle);try(ResultSet r=s.executeQuery()) { while(r.next()) { rows.add(type(r)); } }
            }return List.copyOf(rows);
        }
        @Override public List<VehicleMembershipRevision> findActiveMembershipsByPlateForUpdate(String plate) throws SQLException {
            fenced();List<VehicleMembershipRevision> rows=new ArrayList<>();
            try(PreparedStatement s=c.prepareStatement("SELECT m.* FROM vehicle_membership_revisions m JOIN vehicles v ON v.vehicle_id=m.vehicle_id "
                    + "WHERE v.canonical_plate=? AND m.superseded_at IS NULL ORDER BY m.valid_from,m.membership_revision_id FOR UPDATE")) {
                s.setString(1,plate);try(ResultSet r=s.executeQuery()) { while(r.next()) { rows.add(membership(r)); } }
            }return List.copyOf(rows);
        }
        @Override public VehicleViewRow loadImmutableResult(MutationReceipt receipt) throws SQLException {
            fenced();if(!"COMPLETED".equals(receipt.state())||receipt.vehicleId()==null||receipt.resultIdentityRevisionId()==null
                    ||receipt.resultTypeRevisionId()==null||receipt.resultMembershipRevisionId()==null) { throw invalid("US022_INCOMPLETE_RECEIPT"); }
            return result(receipt.vehicleId(),receipt.resultIdentityRevisionId(),receipt.resultTypeRevisionId(),receipt.resultMembershipRevisionId());
        }
        private VehicleViewRow result(long vehicle,long identity,long type,long membership) throws SQLException {
            // Retained revision IDs are authoritative, including superseded rows. Never substitute current rows.
            VehicleIdentityRevision i;VehicleTypeRevision t;VehicleMembershipRevision m;
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_identity_revisions WHERE identity_revision_id=? AND vehicle_id=? FOR SHARE")) {
                s.setLong(1,identity);s.setLong(2,vehicle);try(ResultSet r=s.executeQuery()) { if(!r.next()) { throw invalid("US022_RESULT_IDENTITY_MISSING"); }i=identity(r); }
            }
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_type_revisions WHERE type_revision_id=? AND vehicle_id=? FOR SHARE")) {
                s.setLong(1,type);s.setLong(2,vehicle);try(ResultSet r=s.executeQuery()) { if(!r.next()) { throw invalid("US022_RESULT_TYPE_MISSING"); }t=type(r); }
            }
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_membership_revisions WHERE membership_revision_id=? AND vehicle_id=? FOR SHARE")) {
                s.setLong(1,membership);s.setLong(2,vehicle);try(ResultSet r=s.executeQuery()) { if(!r.next()) { throw invalid("US022_RESULT_MEMBERSHIP_MISSING"); }m=membership(r); }
            }return new VehicleViewRow(i,t,m);
        }

        @Override public VehicleIdentityRevision appendIdentityRevision(VehicleIdentityRevision rev,Long predecessor) throws SQLException {
            writable();samePredecessor(rev.supersedesRevisionId(),predecessor);long vehicle=rev.vehicleId();
            if(vehicle==0) {
                if(predecessor!=null||rev.vehicleVersion()!=0) { throw invalid("US022_INITIAL_IDENTITY_INVALID"); }
                try(PreparedStatement s=c.prepareStatement("INSERT INTO vehicles(canonical_plate,version,created_at,updated_at) VALUES (?,0,?,?)",Statement.RETURN_GENERATED_KEYS)) {
                    s.setString(1,rev.canonicalPlate());instant(s,2,rev.createdAt());instant(s,3,rev.createdAt());s.executeUpdate();vehicle=generated(s);
                }
            } else {
                VehicleIdentityRevision current=findCurrentIdentityForUpdate(vehicle).orElseThrow(()->invalid("US022_IDENTITY_MISSING"));
                if(predecessor==null||predecessor!=current.identityRevisionId()||rev.vehicleVersion()!=current.vehicleVersion()+1) { throw invalid("US022_STALE_IDENTITY"); }
                try(PreparedStatement s=c.prepareStatement("UPDATE vehicles SET canonical_plate=?,version=?,updated_at=? WHERE vehicle_id=? AND version=?")) {
                    s.setString(1,rev.canonicalPlate());s.setLong(2,rev.vehicleVersion());instant(s,3,rev.createdAt());s.setLong(4,vehicle);s.setLong(5,current.vehicleVersion());
                    if(s.executeUpdate()!=1) { throw invalid("US022_STALE_VERSION"); }
                }
            }
            long id;
            try(PreparedStatement s=c.prepareStatement("INSERT INTO vehicle_identity_revisions(vehicle_id,canonical_plate,raw_plate,vehicle_version,supersedes_revision_id,reason_code,created_at) VALUES (?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)) {
                s.setLong(1,vehicle);s.setString(2,rev.canonicalPlate());s.setString(3,rev.rawPlate());s.setLong(4,rev.vehicleVersion());s.setObject(5,predecessor);reason(s,6,rev.reason());instant(s,7,rev.createdAt());s.executeUpdate();id=generated(s);
            }
            retire("vehicle_identity_revisions","identity_revision_id",predecessor,vehicle,rev.createdAt());
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_identity_revisions WHERE identity_revision_id=?")) { s.setLong(1,id);try(ResultSet r=s.executeQuery()) { r.next();return identity(r); } }
        }
        @Override public VehicleTypeRevision appendTypeRevision(VehicleTypeRevision rev,Long predecessor) throws SQLException {
            writable();samePredecessor(rev.supersedesRevisionId(),predecessor);
            checkReplacement("vehicle_type_revisions","type_revision_id",rev.vehicleId(),predecessor,rev.validFrom(),rev.validTo());
            long id;
            try(PreparedStatement s=c.prepareStatement("INSERT INTO vehicle_type_revisions(vehicle_id,vehicle_type,valid_from,valid_to,supersedes_revision_id,reason_code,created_at) VALUES (?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)) {
                s.setLong(1,rev.vehicleId());s.setString(2,rev.type().name());instant(s,3,rev.validFrom());instant(s,4,rev.validTo());s.setObject(5,predecessor);reason(s,6,rev.reason());instant(s,7,rev.createdAt());s.executeUpdate();id=generated(s);
            }
            retire("vehicle_type_revisions","type_revision_id",predecessor,rev.vehicleId(),rev.createdAt());
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_type_revisions WHERE type_revision_id=?")) { s.setLong(1,id);try(ResultSet r=s.executeQuery()) { r.next();return type(r); } }
        }
        @Override public VehicleMembershipRevision appendMembershipRevision(VehicleMembershipRevision rev,Long predecessor) throws SQLException {
            writable();samePredecessor(rev.supersedesRevisionId(),predecessor);
            checkReplacement("vehicle_membership_revisions","membership_revision_id",rev.vehicleId(),predecessor,rev.validFrom(),rev.validTo());
            long id;
            try(PreparedStatement s=c.prepareStatement("INSERT INTO vehicle_membership_revisions(vehicle_id,ma_ho,valid_from,valid_to,supersedes_revision_id,reason_code,created_at) VALUES (?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)) {
                s.setLong(1,rev.vehicleId());s.setString(2,rev.maHo());instant(s,3,rev.validFrom());instant(s,4,rev.validTo());s.setObject(5,predecessor);reason(s,6,rev.reason());instant(s,7,rev.createdAt());s.executeUpdate();id=generated(s);
            }
            retire("vehicle_membership_revisions","membership_revision_id",predecessor,rev.vehicleId(),rev.createdAt());
            try(PreparedStatement s=c.prepareStatement("SELECT * FROM vehicle_membership_revisions WHERE membership_revision_id=?")) { s.setLong(1,id);try(ResultSet r=s.executeQuery()) { r.next();return membership(r); } }
        }
        private void checkReplacement(String table,String key,long vehicle,Long predecessor,Instant from,Instant to) throws SQLException {
            boolean found=predecessor==null;
            try(PreparedStatement s=c.prepareStatement("SELECT "+key+",valid_from,valid_to FROM "+table+" WHERE vehicle_id=? AND superseded_at IS NULL ORDER BY valid_from FOR UPDATE")) {
                s.setLong(1,vehicle);try(ResultSet r=s.executeQuery()) { while(r.next()) {
                    if(predecessor!=null&&r.getLong(1)==predecessor) { found=true;continue; }
                    Instant oldFrom=time(r,"valid_from"),oldTo=time(r,"valid_to");
                    if((to==null||oldFrom.isBefore(to))&&(oldTo==null||from.isBefore(oldTo))) { throw invalid("US022_OVERLAPPING_INTERVAL"); }
                } }
            }if(!found) { throw invalid("US022_STALE_REVISION"); }
        }
        private void retire(String table,String key,Long predecessor,long vehicle,Instant at) throws SQLException {
            if(predecessor==null) { return; }
            // table/key are private constants selected above, never caller-provided SQL identifiers.
            try(PreparedStatement s=c.prepareStatement("UPDATE "+table+" SET superseded_at=? WHERE "+key+"=? AND vehicle_id=? AND superseded_at IS NULL")) {
                instant(s,1,at);s.setLong(2,predecessor);s.setLong(3,vehicle);if(s.executeUpdate()!=1) { throw invalid("US022_STALE_REVISION"); }
            }
        }
    }
    private static SQLException invalid(String code) { return new SQLException(code,"23000"); }
    private static void samePredecessor(Long a,Long b) throws SQLException { if(!Objects.equals(a,b)) { throw invalid("US022_PREDECESSOR_MISMATCH"); } }
    private static void instant(PreparedStatement s,int n,Instant value) throws SQLException { s.setObject(n,value==null?null:LocalDateTime.ofInstant(value,ZoneOffset.UTC)); }
    private static Instant time(ResultSet r,String field) throws SQLException { LocalDateTime t=r.getObject(field,LocalDateTime.class);return t==null?null:t.toInstant(ZoneOffset.UTC); }
    private static Long nullableLong(ResultSet r,String field) throws SQLException { long x=r.getLong(field);return r.wasNull()?null:x; }
    private static VehicleCorrectionReason correction(ResultSet r) throws SQLException { String s=r.getString("reason_code");return s==null?null:VehicleCorrectionReason.valueOf(s); }
    private static void reason(PreparedStatement s,int n,VehicleCorrectionReason reason) throws SQLException { s.setString(n,reason==null?null:reason.name()); }
    private static long generated(PreparedStatement s) throws SQLException { try(ResultSet r=s.getGeneratedKeys()) { if(!r.next()) { throw invalid("US022_GENERATED_KEY_MISSING"); }return r.getLong(1); } }
    private static VehicleIdentityRevision identity(ResultSet r) throws SQLException { return new VehicleIdentityRevision(r.getLong("identity_revision_id"),r.getLong("vehicle_id"),r.getString("canonical_plate"),r.getString("raw_plate"),r.getLong("vehicle_version"),nullableLong(r,"supersedes_revision_id"),correction(r),time(r,"created_at")); }
    private static VehicleTypeRevision type(ResultSet r) throws SQLException { return new VehicleTypeRevision(r.getLong("type_revision_id"),r.getLong("vehicle_id"),VehicleType.valueOf(r.getString("vehicle_type")),time(r,"valid_from"),time(r,"valid_to"),nullableLong(r,"supersedes_revision_id"),correction(r),time(r,"created_at")); }
    private static VehicleMembershipRevision membership(ResultSet r) throws SQLException { return new VehicleMembershipRevision(r.getLong("membership_revision_id"),r.getLong("vehicle_id"),r.getString("ma_ho"),time(r,"valid_from"),time(r,"valid_to"),nullableLong(r,"supersedes_revision_id"),correction(r),time(r,"created_at")); }
}
