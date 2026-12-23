package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.*;
import com.bluemoon.services.AccessDeniedException;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Prepared JDBC operations. Mutations and their returned snapshot share one transaction. */
public final class FeeTypeDAO implements FeeTypeRepository {
    @FunctionalInterface interface Connections { Connection open() throws SQLException; }
    private static final String SELECT = "SELECT ma_loai_thu, ten_loai_thu, loai_thu, phuong_thuc_tinh, so_tien_mac_dinh, trang_thai FROM fee_types";
    private final Connections connections;
    private final AuditTrail audit;
    private final Clock clock;

    public FeeTypeDAO(DatabaseConnection connections) { this(connections, AuditTrail.NONE, Clock.systemUTC()); }
    /** US-019: every mutation writes its audit row inside the same transaction. */
    public FeeTypeDAO(DatabaseConnection connections, AuditTrail audit) {
        this(connections, audit, Clock.systemUTC());
    }
    public FeeTypeDAO(DatabaseConnection connections, AuditTrail audit, Clock clock) {
        this(Objects.requireNonNull(connections)::getConnection, audit, clock);
    }
    FeeTypeDAO(Connections connections) { this(connections, AuditTrail.NONE, Clock.systemUTC()); }
    FeeTypeDAO(Connections connections, AuditTrail audit) { this(connections, audit, Clock.systemUTC()); }
    FeeTypeDAO(Connections connections, AuditTrail audit, Clock clock) {
        this.connections = Objects.requireNonNull(connections);
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override public List<FeeType> findAll(FeeStatus filter) throws SQLException {
        String sql = SELECT + (filter == null ? "" : " WHERE trang_thai = ?") + " ORDER BY ma_loai_thu";
        try (var c = connections.open(); var s = c.prepareStatement(sql)) {
            if (filter != null) { s.setString(1, filter.name()); }
            try (var rows = s.executeQuery()) {
                var result = new ArrayList<FeeType>();
                while (rows.next()) { result.add(map(rows)); }
                return List.copyOf(result);
            }
        }
    }

    @Override public Optional<FeeType> findByCode(String code) throws SQLException {
        try (var c = connections.open()) { return find(c, code); }
    }

    @Override public void insert(FeeType fee) throws SQLException {
        transaction(c -> {
            try (var s = c.prepareStatement("INSERT INTO fee_types (ten_loai_thu, loai_thu, phuong_thuc_tinh, so_tien_mac_dinh, trang_thai, ma_loai_thu) VALUES (?, ?, ?, ?, ?, ?)")) {
                bind(s, fee);
                s.executeUpdate();
            }
            audit.record(c, AuditAction.FEE_TYPE_CREATE, fee.maKhoanThu(), null, auditFields(fee));
            return Optional.empty();
        });
    }

    @Override public void insert(FeeType fee, java.time.LocalDate initialDate) throws SQLException {
        insertInternal(fee, initialDate, null, () -> true);
    }

    @Override public void insert(FeeType fee, java.time.LocalDate initialDate, Account actor) throws SQLException {
        Objects.requireNonNull(actor, "actor");
        insertInternal(fee, initialDate, actor, () -> true);
    }

    @Override public void insert(FeeType fee, java.time.LocalDate initialDate, Account actor,
                                 BooleanSupplier commitAdmission) throws SQLException {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(commitAdmission, "commitAdmission");
        insertInternal(fee, initialDate, actor, commitAdmission);
    }

    private void insertInternal(FeeType fee, java.time.LocalDate initialDate, Account actor,
                                BooleanSupplier commitAdmission) throws SQLException {
        if (fee.soTienMacDinh().signum() <= 0) {
            if (initialDate != null) { throw new IllegalArgumentException("Unpriced category cannot have an initial rate date"); }
            transaction(c -> {
                try (var s = c.prepareStatement("INSERT INTO fee_types (ten_loai_thu, loai_thu, phuong_thuc_tinh, so_tien_mac_dinh, trang_thai, ma_loai_thu) VALUES (?, ?, ?, ?, ?, ?)")) {
                    bind(s, fee);
                    s.executeUpdate();
                }
                recordAudit(c, actor, AuditAction.FEE_TYPE_CREATE, fee.maKhoanThu(), null, auditFields(fee));
                return Optional.empty();
            }, commitAdmission);
            return;
        }
        // Keep "INITIAL" in fee_rates.ghi_chu for US-005/006 IT compatibility while passing null
        // as the public announcement reason so residents never see the raw internal marker.
        var initial = new FeeRate(null, fee.maKhoanThu(), fee.soTienMacDinh(), initialDate, "INITIAL");
        Long createdBy = actor == null ? null : actor.userId();
        Instant publishedAt = clock.instant();
        transaction(c -> {
            try (var s = c.prepareStatement("INSERT INTO fee_types (ten_loai_thu, loai_thu, phuong_thuc_tinh, so_tien_mac_dinh, trang_thai, ma_loai_thu) VALUES (?, ?, ?, ?, ?, ?)")) {
                bind(s, fee);
                if (s.executeUpdate() != 1) { throw new SQLException("Expected one inserted fee type"); }
            }
            FeeRateDAO.insert(c, initial, createdBy, publishedAt, null);
            var after = auditFields(fee);
            after.put("ngay_ap_dung", initialDate);
            recordAudit(c, actor, AuditAction.FEE_TYPE_CREATE, fee.maKhoanThu(), null, after);
            return Optional.empty();
        }, commitAdmission);
    }

    private void recordAudit(Connection c, Account actor, AuditAction action, String objectId,
                             Map<String, ?> before, Map<String, ?> after) throws SQLException {
        if (actor != null && audit instanceof ActorAuditTrail bound) {
            bound.recordForActor(c, actor, action, objectId, before, after);
        } else {
            audit.record(c, action, objectId, before, after);
        }
    }

    @Override public Optional<FeeType> update(FeeType fee) throws SQLException {
        return transaction(c -> {
            var before = find(c, fee.maKhoanThu());
            try (var s = c.prepareStatement("UPDATE fee_types SET ten_loai_thu = ?, loai_thu = ?, phuong_thuc_tinh = ?, so_tien_mac_dinh = ?, trang_thai = ? WHERE ma_loai_thu = ?")) {
                bind(s, fee);
                s.executeUpdate();
            }
            var after = find(c, fee.maKhoanThu());
            audit(c, AuditAction.FEE_TYPE_UPDATE, before, after);
            return after;
        });
    }

    @Override public Optional<FeeType> deactivate(String code) throws SQLException {
        return transaction(c -> {
            var before = find(c, code);
            try (var s = c.prepareStatement("UPDATE fee_types SET trang_thai = ? WHERE ma_loai_thu = ?")) {
                s.setString(1, FeeStatus.NGUNG_AP_DUNG.name());
                s.setString(2, code);
                s.executeUpdate();
            }
            var after = find(c, code);
            audit(c, AuditAction.FEE_TYPE_DEACTIVATE, before, after);
            return after;
        });
    }

    /** Only a row that existed is audited; a missing code changes nothing and writes no audit row. */
    private void audit(Connection c, AuditAction action, Optional<FeeType> before, Optional<FeeType> after) throws SQLException {
        if (before.isPresent() && after.isPresent()) {
            audit.record(c, action, after.get().maKhoanThu(), auditFields(before.get()), auditFields(after.get()));
        }
    }

    private static Map<String, Object> auditFields(FeeType fee) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ma_loai_thu", fee.maKhoanThu());
        fields.put("ten_loai_thu", fee.tenKhoanThu());
        fields.put("loai_thu", fee.loai());
        fields.put("phuong_thuc_tinh", fee.hinhThuc());
        fields.put("so_tien_mac_dinh", fee.soTienMacDinh());
        fields.put("trang_thai", fee.trangThai());
        return fields;
    }

    private static void bind(PreparedStatement s, FeeType fee) throws SQLException {
        s.setString(1, fee.tenKhoanThu());
        s.setString(2, fee.loai().name());
        s.setString(3, fee.hinhThuc().name());
        s.setBigDecimal(4, fee.soTienMacDinh());
        s.setString(5, fee.trangThai().name());
        s.setString(6, fee.maKhoanThu());
    }

    private static Optional<FeeType> find(Connection c, String code) throws SQLException {
        try (var s = c.prepareStatement(SELECT + " WHERE ma_loai_thu = ?")) {
            s.setString(1, code);
            try (var rows = s.executeQuery()) { return rows.next() ? Optional.of(map(rows)) : Optional.empty(); }
        }
    }

    private static FeeType map(ResultSet rows) throws SQLException {
        try {
            return new FeeType(rows.getString("ma_loai_thu"), rows.getString("ten_loai_thu"),
                    FeeKind.valueOf(rows.getString("loai_thu")), ChargeMethod.valueOf(rows.getString("phuong_thuc_tinh")),
                    rows.getBigDecimal("so_tien_mac_dinh"), FeeStatus.valueOf(rows.getString("trang_thai")));
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new SQLException("Invalid fee category stored value", invalid);
        }
    }

    @FunctionalInterface private interface Mutation { Optional<FeeType> run(Connection c) throws SQLException; }
    private Optional<FeeType> transaction(Mutation mutation) throws SQLException {
        return transaction(mutation, () -> true);
    }
    private Optional<FeeType> transaction(Mutation mutation, BooleanSupplier commitAdmission) throws SQLException {
        try (var c = connections.open()) {
            c.setAutoCommit(false);
            try {
                var result = mutation.run(c);
                // Explicit O(1) commit-admission boundary after required writes/audit, before physical commit.
                if (!commitAdmission.getAsBoolean()) {
                    throw new AccessDeniedException("Phiên đăng nhập không còn hiệu lực.");
                }
                c.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                try { c.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        }
    }
}
