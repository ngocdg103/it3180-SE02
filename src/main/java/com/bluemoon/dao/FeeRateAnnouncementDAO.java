package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * JDBC implementation of {@link FeeRateAnnouncementRepository}.
 *
 * <p>Announcements are immutable, building-wide records created atomically inside
 * the same transaction that inserts a new {@code fee_rates} row.
 */
public final class FeeRateAnnouncementDAO implements FeeRateAnnouncementRepository {

    @FunctionalInterface
    interface Connections {
        Connection open() throws SQLException;
    }

    private static final String TABLE_NAME = "fee_rate_announcements";
    private final Connections connections;

    public FeeRateAnnouncementDAO(DatabaseConnection connections) {
        this(Objects.requireNonNull(connections)::getConnection);
    }

    FeeRateAnnouncementDAO(Connections connections) {
        this.connections = Objects.requireNonNull(connections);
    }

    private static final String SELECT_BASE =
            "SELECT announcement_id, fee_rate_id, ma_loai_thu, ten_loai_thu, phuong_thuc_tinh, "
            + "don_gia_cu, don_gia_moi, ngay_ap_dung, ly_do, published_at "
            + "FROM fee_rate_announcements ";

    private static final String SQL_LIST_ALL = SELECT_BASE
            + "ORDER BY ngay_ap_dung DESC, published_at DESC, announcement_id DESC";

    private static final String SQL_FIND_BY_ID = SELECT_BASE
            + "WHERE announcement_id = ?";

    private static final String SQL_INSERT =
            "INSERT INTO fee_rate_announcements ("
            + "fee_rate_id, ma_loai_thu, ten_loai_thu, phuong_thuc_tinh, "
            + "don_gia_cu, don_gia_moi, ngay_ap_dung, ly_do, created_by, published_at"
            + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    @Override
    public List<FeeRateAnnouncementView> listAll() {
        List<FeeRateAnnouncementView> out = new ArrayList<>();
        try (Connection c = connections.open();
             PreparedStatement ps = c.prepareStatement(SQL_LIST_ALL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(mapRow(rs));
            }
            return out;
        } catch (SQLException e) {
            throw new IllegalStateException("Khong the tai danh sach thong bao thay doi don gia", e);
        }
    }

    @Override
    public Optional<FeeRateAnnouncementView> findById(long announcementId) {
        if (announcementId <= 0) {
            return Optional.empty();
        }
        try (Connection c = connections.open();
             PreparedStatement ps = c.prepareStatement(SQL_FIND_BY_ID)) {
            ps.setLong(1, announcementId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Khong the tai chi tiet thong bao thay doi don gia", e);
        }
    }

    /**
     * Inserts an immutable announcement on the caller's active transaction connection.
     *
     * <p>Skips silently only when {@code fee_rate_announcements} has not been migrated
     * into the current catalog, preserving backwards compatibility with pre-US-024 test schemas.
     */
    static void insertForRate(
            Connection c,
            long feeRateId,
            String feeTypeCode,
            String feeTypeName,
            String calculationMethod,
            BigDecimal oldRate,
            BigDecimal newRate,
            LocalDate effectiveDate,
            String reason,
            Long createdBy,
            Instant publishedAt
    ) throws SQLException {
        if (!tableExists(c)) {
            return;
        }
        try (PreparedStatement ps = c.prepareStatement(SQL_INSERT)) {
            ps.setLong(1, feeRateId);
            ps.setString(2, feeTypeCode);
            ps.setString(3, feeTypeName);
            ps.setString(4, calculationMethod);
            if (oldRate == null) {
                ps.setNull(5, Types.DECIMAL);
            } else {
                ps.setBigDecimal(5, oldRate);
            }
            ps.setBigDecimal(6, newRate);
            ps.setDate(7, Date.valueOf(effectiveDate));
            if (reason == null || reason.isBlank()) {
                ps.setNull(8, Types.VARCHAR);
            } else {
                ps.setString(8, reason);
            }
            if (createdBy == null) {
                ps.setNull(9, Types.BIGINT);
            } else {
                ps.setLong(9, createdBy);
            }
            Instant ts = publishedAt != null ? publishedAt : Instant.now();
            ps.setTimestamp(10, Timestamp.from(ts));
            ps.executeUpdate();
        }
    }

    private static boolean tableExists(Connection c) throws SQLException {
        try (ResultSet rs = c.getMetaData().getTables(c.getCatalog(), null, TABLE_NAME, new String[]{"TABLE"})) {
            return rs.next();
        }
    }

    private static FeeRateAnnouncementView mapRow(ResultSet rs) throws SQLException {
        Timestamp ts = rs.getTimestamp("published_at");
        Instant publishedAt = ts != null ? ts.toInstant() : Instant.EPOCH;
        Date eff = rs.getDate("ngay_ap_dung");
        LocalDate effectiveDate = eff != null ? eff.toLocalDate() : LocalDate.ofInstant(Instant.EPOCH, ZoneOffset.UTC);
        return new FeeRateAnnouncementView(
                rs.getLong("announcement_id"),
                rs.getLong("fee_rate_id"),
                rs.getString("ma_loai_thu"),
                rs.getString("ten_loai_thu"),
                ChargeMethod.valueOf(rs.getString("phuong_thuc_tinh")),
                rs.getBigDecimal("don_gia_cu"),
                rs.getBigDecimal("don_gia_moi"),
                effectiveDate,
                rs.getString("ly_do"),
                publishedAt
        );
    }
}
