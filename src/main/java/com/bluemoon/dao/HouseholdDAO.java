package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.Apartment;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.ApartmentStatus;
import com.bluemoon.models.Household;
import com.bluemoon.models.HouseholdProfile;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** JDBC implementation on Dev-1's DatabaseConnection. Prepared statements only. */
public final class HouseholdDAO implements HouseholdRepository, HouseholdBulkRepository {
    private static final int DUPLICATE_ENTRY = 1062;
    private static final String SELECT = "SELECT a.so_can_ho, a.tang, a.dien_tich, a.trang_thai, "
            + "h.ma_ho, h.ngay_nhan_nha FROM apartments a JOIN households h ON h.so_can_ho = a.so_can_ho ";

    @FunctionalInterface interface Connections { Connection open() throws SQLException; }
    private final Connections connections;
    private final AuditTrail audit;

    public HouseholdDAO(DatabaseConnection connections) { this(connections, AuditTrail.NONE); }
    /** US-019: writes audit rows in the same transaction as the household write. */
    public HouseholdDAO(DatabaseConnection connections, AuditTrail audit) {
        this(Objects.requireNonNull(connections)::getConnection, audit);
    }
    HouseholdDAO(Connections connections) { this(connections, AuditTrail.NONE); }
    HouseholdDAO(Connections connections, AuditTrail audit) {
        this.connections = Objects.requireNonNull(connections);
        this.audit = Objects.requireNonNull(audit);
    }

    @Override
    public void insert(HouseholdProfile profile) throws SQLException, DuplicateRecordException {
        insertAll(List.of(Objects.requireNonNull(profile, "profile")));
    }

    @Override
    public void insertAll(List<HouseholdProfile> profiles) throws SQLException, DuplicateRecordException {
        Objects.requireNonNull(profiles, "profiles");
        if (profiles.isEmpty()) {
            return;
        }
        try (var connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                try (var aptStmt = connection.prepareStatement(
                        "INSERT INTO apartments (so_can_ho, tang, dien_tich, trang_thai) VALUES (?, ?, ?, ?)");
                     var hhStmt = connection.prepareStatement(
                        "INSERT INTO households (ma_ho, so_can_ho, ngay_nhan_nha) VALUES (?, ?, ?)")) {
                    for (HouseholdProfile profile : profiles) {
                        aptStmt.setString(1, profile.soCanHo());
                        aptStmt.setInt(2, profile.tang());
                        aptStmt.setBigDecimal(3, profile.dienTich());
                        aptStmt.setString(4, profile.trangThai().name());
                        aptStmt.executeUpdate();

                        hhStmt.setString(1, profile.maHo());
                        hhStmt.setString(2, profile.soCanHo());
                        hhStmt.setObject(3, profile.ngayNhanNha());
                        hhStmt.executeUpdate();

                        audit.record(connection, AuditAction.HOUSEHOLD_CREATE, profile.maHo(), null, auditFields(profile));
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                if (failure instanceof SQLException sql && sql.getErrorCode() == DUPLICATE_ENTRY) {
                    throw new DuplicateRecordException(duplicateField(sql), sql);
                }
                throw failure;
            }
        }
    }

    @Override
    public Optional<HouseholdProfile> findByMaHo(String maHo) throws SQLException {
        return findOne("WHERE h.ma_ho = ?", maHo);
    }

    @Override
    public Optional<HouseholdProfile> findBySoCanHo(String soCanHo) throws SQLException {
        return findOne("WHERE a.so_can_ho = ?", soCanHo);
    }

    @Override
    public List<HouseholdProfile> findAll(ApartmentStatus status) throws SQLException {
        var sql = SELECT + (status == null ? "" : "WHERE a.trang_thai = ? ") + "ORDER BY a.so_can_ho";
        try (var connection = connections.open(); var statement = connection.prepareStatement(sql)) {
            if (status != null) { statement.setString(1, status.name()); }
            try (var rows = statement.executeQuery()) {
                var result = new ArrayList<HouseholdProfile>();
                while (rows.next()) { result.add(map(rows)); }
                return result;
            }
        }
    }

    @Override
    public boolean update(String maHo, int tang, BigDecimal dienTich, LocalDate ngayNhanNha,
                          ApartmentStatus trangThai) throws SQLException {
        // Shared serialization point with ResidentDAO.insert: household first, never apartment first.
        try (var connection = connections.open()) {
            connection.setAutoCommit(false);
            try {
                try (var lock = connection.prepareStatement("SELECT ma_ho FROM households WHERE ma_ho = ? FOR UPDATE")) {
                    lock.setString(1, maHo);
                    try (var rows = lock.executeQuery()) {
                        if (!rows.next()) {
                            connection.rollback();
                            return false;
                        }
                    }
                }
                if (trangThai == ApartmentStatus.CAN_HO_TRONG && ResidentDAO.hasAnyForUpdate(connection, maHo)) {
                    throw new HouseholdHasResidentsException();
                }
                Map<String, Object> before = null;
                if (audit != AuditTrail.NONE) { // US-019 before-image, read under the household lock
                    try (var statement = connection.prepareStatement(SELECT + "WHERE h.ma_ho = ?")) {
                        statement.setString(1, maHo);
                        try (var rows = statement.executeQuery()) {
                            before = rows.next() ? auditFields(map(rows)) : null;
                        }
                    }
                }
                boolean updated;
                try (var statement = connection.prepareStatement(
                        "UPDATE apartments a JOIN households h ON h.so_can_ho = a.so_can_ho "
                                + "SET a.tang = ?, a.dien_tich = ?, a.trang_thai = ?, h.ngay_nhan_nha = ? "
                                + "WHERE h.ma_ho = ?")) {
                    statement.setInt(1, tang);
                    statement.setBigDecimal(2, dienTich);
                    statement.setString(3, trangThai.name());
                    statement.setObject(4, ngayNhanNha);
                    statement.setString(5, maHo);
                    updated = statement.executeUpdate() > 0;
                }
                if (updated) {
                    var after = new LinkedHashMap<String, Object>(before == null ? Map.of() : before);
                    after.put("tang", tang);
                    after.put("dien_tich", dienTich);
                    after.put("trang_thai", trangThai);
                    after.put("ngay_nhan_nha", ngayNhanNha);
                    audit.record(connection, AuditAction.HOUSEHOLD_UPDATE, maHo, before, after);
                }
                connection.commit();
                return updated;
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                throw failure;
            }
        }
    }

    private static Map<String, Object> auditFields(HouseholdProfile profile) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ma_ho", profile.maHo());
        fields.put("so_can_ho", profile.soCanHo());
        fields.put("tang", profile.tang());
        fields.put("dien_tich", profile.dienTich());
        fields.put("trang_thai", profile.trangThai());
        fields.put("ngay_nhan_nha", profile.ngayNhanNha());
        return fields;
    }

    private Optional<HouseholdProfile> findOne(String where, String key) throws SQLException {
        try (var connection = connections.open();
             var statement = connection.prepareStatement(SELECT + where)) {
            statement.setString(1, key);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(map(rows)) : Optional.empty();
            }
        }
    }

    private static HouseholdProfile map(ResultSet rows) throws SQLException {
        var soCanHo = rows.getString("so_can_ho");
        return new HouseholdProfile(
                new Apartment(soCanHo, rows.getInt("tang"), rows.getBigDecimal("dien_tich"),
                        ApartmentStatus.valueOf(rows.getString("trang_thai"))),
                new Household(rows.getString("ma_ho"), soCanHo, rows.getObject("ngay_nhan_nha", LocalDate.class)));
    }

    /** MySQL names the key in its message: households.PRIMARY = ma_ho, anything else = so_can_ho. */
    static DuplicateRecordException.Field duplicateField(SQLException failure) {
        var message = String.valueOf(failure.getMessage());
        return message.contains("households.PRIMARY") ? DuplicateRecordException.Field.MA_HO
                : DuplicateRecordException.Field.SO_CAN_HO;
    }

    private static void rollback(Connection connection, Exception failure) {
        try { connection.rollback(); } catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
    }
}
