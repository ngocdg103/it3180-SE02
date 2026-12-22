package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.ApartmentStatus;
import com.bluemoon.models.AppliedRate;
import com.bluemoon.models.BillingPeriod;
import com.bluemoon.models.ChargeLine;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.ChargeStatus;
import com.bluemoon.models.MonthlyCharge;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Prepared JDBC for US-007. Only inserts, plus finalizing the period row inside the creating transaction;
 * there is no update or delete of lines or periods. Timestamps are stored as UTC.
 */
public final class BillingDAO implements BillingRepository, ApartmentChargeLookup {
    private static final int DUPLICATE_KEY = 1062;
    private static final String PERIOD_COLUMNS = "ky_thu, han_nop, so_hoa_don, so_ho_bo_qua, tong_tien, created_at";
    private static final String INVOICE_COLUMNS = "ma_hoa_don, ky_thu, ma_ho, so_can_ho, dien_tich, so_nhan_khau, "
            + "tong_tien, da_thanh_toan, con_thieu, trang_thai, han_nop";

    @FunctionalInterface interface Connections { Connection open() throws SQLException; }
    private final Connections connections;
    private final AuditTrail audit;

    public BillingDAO(DatabaseConnection connections) { this(connections, AuditTrail.NONE); }
    /** US-019: finalizePeriod writes the BILLING_PERIOD_CREATE audit row inside the creating transaction. */
    public BillingDAO(DatabaseConnection connections, AuditTrail audit) {
        this(Objects.requireNonNull(connections)::getConnection, audit);
    }
    BillingDAO(Connections connections) { this(connections, AuditTrail.NONE); }
    BillingDAO(Connections connections, AuditTrail audit) {
        this.connections = Objects.requireNonNull(connections);
        this.audit = Objects.requireNonNull(audit);
    }

    @Override
    public <T> T inTransaction(TxWork<T> work) throws SQLException, BillingPeriodExistsException {
        try (var connection = connections.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            var tx = new Tx(connection, audit);
            try {
                T result = work.run(tx);
                if (tx.rollbackOnly) { connection.rollback(); } else { connection.commit(); }
                return result;
            } catch (SQLException | BillingPeriodExistsException | RuntimeException failure) {
                rollback(connection, failure);
                throw failure;
            }
        }
    }

    @Override
    public <T> T inReadOnlyTransaction(TxWork<T> work) throws SQLException {
        try (var connection = connections.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try {
                T result = work.run(new Tx(connection, AuditTrail.NONE));
                connection.rollback();
                return result;
            } catch (BillingPeriodExistsException unexpected) {
                rollback(connection, unexpected);
                throw new IllegalStateException(unexpected);
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                throw failure;
            }
        }
    }

    @Override
    public Optional<BillingPeriod> findPeriod(String kyThu) throws SQLException {
        try (var c = connections.open(); var s = c.prepareStatement(
                "SELECT " + PERIOD_COLUMNS + " FROM billing_periods WHERE ky_thu = ?")) {
            s.setString(1, kyThu);
            try (var rows = s.executeQuery()) { return rows.next() ? Optional.of(period(rows)) : Optional.empty(); }
        }
    }

    @Override
    public List<BillingPeriod> findAllPeriods() throws SQLException {
        try (var c = connections.open(); var s = c.prepareStatement(
                "SELECT " + PERIOD_COLUMNS + " FROM billing_periods ORDER BY ky_thu DESC");
             var rows = s.executeQuery()) {
            var result = new ArrayList<BillingPeriod>();
            while (rows.next()) { result.add(period(rows)); }
            return List.copyOf(result);
        }
    }

    @Override
    public List<MonthlyCharge> findCharges(String kyThu, boolean withLines) throws SQLException {
        try (var c = connections.open()) {
            var result = new ArrayList<MonthlyCharge>();
            try (var s = c.prepareStatement(
                    "SELECT " + INVOICE_COLUMNS + " FROM invoices WHERE ky_thu = ? ORDER BY so_can_ho")) {
                s.setString(1, kyThu);
                try (var rows = s.executeQuery()) {
                    while (rows.next()) { result.add(charge(rows, List.of())); }
                }
            }
            if (!withLines) { return List.copyOf(result); }
            var lines = linesByInvoice(c, kyThu);
            var full = new ArrayList<MonthlyCharge>();
            for (var header : result) {
                full.add(withLines(header, lines.getOrDefault(header.maHoaDon(), List.of())));
            }
            return List.copyOf(full);
        }
    }

    @Override
    public Optional<MonthlyCharge> findInvoice(String maHoaDon) throws SQLException {
        try (var c = connections.open()) {
            MonthlyCharge header;
            try (var s = c.prepareStatement("SELECT " + INVOICE_COLUMNS + " FROM invoices WHERE ma_hoa_don = ?")) {
                s.setString(1, maHoaDon);
                try (var rows = s.executeQuery()) {
                    if (!rows.next()) { return Optional.empty(); }
                    header = charge(rows, List.of());
                }
            }
            try (var s = c.prepareStatement(lineSelect("WHERE l.ma_hoa_don = ?"))) {
                s.setString(1, maHoaDon);
                try (var rows = s.executeQuery()) {
                    var lines = new ArrayList<ChargeLine>();
                    while (rows.next()) { lines.add(line(rows)); }
                    return Optional.of(withLines(header, lines));
                }
            }
        }
    }

    @Override
    public List<MonthlyCharge> findChargesByApartment(String soCanHo) throws SQLException {
        try (var c = connections.open(); var s = c.prepareStatement(
                "SELECT " + INVOICE_COLUMNS + " FROM invoices WHERE so_can_ho = ? ORDER BY ky_thu DESC")) {
            s.setString(1, soCanHo);
            var result = new ArrayList<MonthlyCharge>();
            try (var rows = s.executeQuery()) {
                while (rows.next()) { result.add(charge(rows, List.of())); }
            }
            return List.copyOf(result);
        }
    }

    @Override
    public boolean hasCharges(String soCanHo) throws SQLException {
        try (var c = connections.open(); var s = c.prepareStatement(
                "SELECT 1 FROM invoices WHERE so_can_ho = ? LIMIT 1")) {
            s.setString(1, soCanHo);
            try (var rows = s.executeQuery()) { return rows.next(); }
        }
    }

    private static String lineSelect(String where) {
        return "SELECT l.ma_hoa_don, l.ma_loai_thu, l.ten_loai_thu, l.phuong_thuc_tinh, l.so_luong, l.don_gia, "
                + "l.ngay_ap_dung_gia, l.thanh_tien FROM invoice_lines l "
                + (where.isEmpty() ? "" : where + " ") + "ORDER BY l.ma_hoa_don, l.ma_loai_thu";
    }

    private static java.util.Map<String, List<ChargeLine>> linesByInvoice(Connection c, String kyThu)
            throws SQLException {
        var result = new java.util.HashMap<String, List<ChargeLine>>();
        try (var s = c.prepareStatement(lineSelect("JOIN invoices i ON i.ma_hoa_don = l.ma_hoa_don WHERE i.ky_thu = ?"))) {
            s.setString(1, kyThu);
            try (var rows = s.executeQuery()) {
                while (rows.next()) {
                    result.computeIfAbsent(rows.getString("ma_hoa_don"), key -> new ArrayList<>()).add(line(rows));
                }
            }
        }
        return result;
    }

    private static MonthlyCharge withLines(MonthlyCharge h, List<ChargeLine> lines) {
        return new MonthlyCharge(h.maHoaDon(), h.kyThu(), h.maHo(), h.soCanHo(), h.dienTich(), h.soNhanKhau(),
                h.tongTien(), h.daThanhToan(), h.conThieu(), h.trangThai(), h.hanNop(), lines);
    }

    private static BillingPeriod period(ResultSet rows) throws SQLException {
        return new BillingPeriod(rows.getString("ky_thu"), rows.getObject("han_nop", LocalDate.class),
                rows.getInt("so_hoa_don"), rows.getInt("so_ho_bo_qua"), rows.getBigDecimal("tong_tien"),
                rows.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
    }

    private static MonthlyCharge charge(ResultSet rows, List<ChargeLine> lines) throws SQLException {
        return new MonthlyCharge(rows.getString("ma_hoa_don"), rows.getString("ky_thu"), rows.getString("ma_ho"),
                rows.getString("so_can_ho"), rows.getBigDecimal("dien_tich"), rows.getInt("so_nhan_khau"),
                rows.getBigDecimal("tong_tien"), rows.getBigDecimal("da_thanh_toan"), rows.getBigDecimal("con_thieu"),
                ChargeStatus.valueOf(rows.getString("trang_thai")), rows.getObject("han_nop", LocalDate.class), lines);
    }

    private static ChargeLine line(ResultSet rows) throws SQLException {
        return new ChargeLine(rows.getString("ma_loai_thu"), rows.getString("ten_loai_thu"),
                ChargeMethod.valueOf(rows.getString("phuong_thuc_tinh")), rows.getBigDecimal("so_luong"),
                rows.getBigDecimal("don_gia"), rows.getObject("ngay_ap_dung_gia", LocalDate.class),
                rows.getBigDecimal("thanh_tien"));
    }

    private static void rollback(Connection connection, Exception failure) {
        try { connection.rollback(); } catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
    }

    private static final class Tx implements BillingTx {
        private final Connection c;
        private final AuditTrail audit;
        private boolean rollbackOnly;
        private Map<String, VehicleBillingSource> lastLoadedSources = Map.of();

        Tx(Connection c, AuditTrail audit) { this.c = c; this.audit = audit; }

        @Override
        public void acquireFence() throws SQLException {
            try (var s = c.prepareStatement("SELECT id FROM billing_vehicle_fence WHERE id = 1 FOR UPDATE")) {
                s.setQueryTimeout(5);
                try (var rows = s.executeQuery()) {
                    if (!rows.next()) {
                        throw new SQLException("US022_FENCE_ROW_MISSING");
                    }
                }
            }
        }

        @Override
        public Optional<VehicleBillingConfig> loadVehicleBillingConfig() throws SQLException {
            try (var s = c.prepareStatement("SELECT activation_period, feature_enabled, config_version, "
                    + "moto_fee_code, car_fee_code, legacy_replacement_codes FROM vehicle_billing_config WHERE id = 1")) {
                s.setQueryTimeout(5);
                try (var rows = s.executeQuery()) {
                    if (!rows.next()) {
                        return Optional.empty();
                    }
                    String rawLegacy = rows.getString("legacy_replacement_codes");
                    List<String> legacy = rawLegacy == null || rawLegacy.isBlank()
                            ? List.of()
                            : java.util.Arrays.stream(rawLegacy.split(",")).map(String::trim)
                                    .filter(v -> !v.isEmpty()).toList();
                    return Optional.of(new VehicleBillingConfig(
                            YearMonth.parse(rows.getString("activation_period")),
                            rows.getInt("feature_enabled") == 1,
                            rows.getString("config_version"),
                            Map.of(com.bluemoon.models.VehicleType.MOTO, rows.getString("moto_fee_code"),
                                    com.bluemoon.models.VehicleType.CAR, rows.getString("car_fee_code")),
                            legacy));
                }
            }
        }

        @Override
        public void insertPeriod(BillingPeriod period, long createdBy) throws SQLException, BillingPeriodExistsException {
            try (var s = c.prepareStatement("INSERT INTO billing_periods "
                    + "(ky_thu, han_nop, so_hoa_don, so_ho_bo_qua, tong_tien, created_by, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                s.setString(1, period.kyThu());
                s.setObject(2, period.hanNop());
                s.setInt(3, period.soHoaDon());
                s.setInt(4, period.soHoBoQua());
                s.setBigDecimal(5, period.tongTien());
                s.setLong(6, createdBy);
                s.setObject(7, utc(period.createdAt()));
                s.executeUpdate();
            } catch (SQLException failure) {
                if (failure.getErrorCode() == DUPLICATE_KEY) { throw new BillingPeriodExistsException(failure); }
                throw failure;
            }
        }

        @Override
        public BillingInputs loadInputs(YearMonth period) throws SQLException {
            var fees = new ArrayList<BillingInputs.FeeInput>();
            // fee_rates is read on THIS connection: latest rate with ngay_ap_dung <= first day of the period.
            try (var s = c.prepareStatement("SELECT f.ma_loai_thu, f.ten_loai_thu, f.phuong_thuc_tinh, "
                    + "r.don_gia, r.ngay_ap_dung FROM fee_types f LEFT JOIN fee_rates r "
                    + "ON r.ma_loai_thu = f.ma_loai_thu AND r.ngay_ap_dung = "
                    + "(SELECT MAX(r2.ngay_ap_dung) FROM fee_rates r2 WHERE r2.ma_loai_thu = f.ma_loai_thu "
                    + "AND r2.ngay_ap_dung <= ?) "
                    + "WHERE f.loai_thu = 'BAT_BUOC' AND f.trang_thai = 'DANG_AP_DUNG' ORDER BY f.ma_loai_thu")) {
                s.setObject(1, period.atDay(1));
                try (var rows = s.executeQuery()) {
                    while (rows.next()) {
                        String code = rows.getString("ma_loai_thu");
                        BigDecimal price = rows.getBigDecimal("don_gia");
                        Optional<AppliedRate> rate = price == null ? Optional.empty()
                                : Optional.of(new AppliedRate(code, price, rows.getObject("ngay_ap_dung", LocalDate.class)));
                        fees.add(new BillingInputs.FeeInput(code, rows.getString("ten_loai_thu"),
                                ChargeMethod.valueOf(rows.getString("phuong_thuc_tinh")), rate));
                    }
                }
            }
            var households = new ArrayList<BillingInputs.HouseholdInput>();
            // US-004 migration opts billing into effective-time history; never guess an unverified baseline.
            java.util.Map<String,Integer> residenceCounts = null;
            try (var tables = c.getMetaData().getTables(c.getCatalog(), null, "residence_changes", new String[]{"TABLE"})) {
                if (tables.next()) residenceCounts = ResidenceDAO.countsAt(c, period);
            }
            // US-022 F2: transaction-consistent vehicle billing config & verified source loading on same connection.
            boolean hasVehicleConfigTable = false;
            try (var tables = c.getMetaData().getTables(c.getCatalog(), null, "vehicle_billing_config", new String[]{"TABLE"})) {
                hasVehicleConfigTable = tables.next();
            }
            Map<String, VehicleBillingSource> vehicleSources = new java.util.HashMap<>();
            VehicleBillingSource defaultSource = new VehicleBillingSource.Inactive();
            if (hasVehicleConfigTable) {
                Optional<VehicleBillingConfig> cfgOpt = loadVehicleBillingConfig();
                if (cfgOpt.isEmpty()) {
                    boolean hasVehicleFee = fees.stream().anyMatch(f -> f.hinhThuc() == ChargeMethod.THEO_XE_MAY
                            || f.hinhThuc() == ChargeMethod.THEO_O_TO);
                    if (hasVehicleFee) {
                        defaultSource = new VehicleBillingSource.IncompleteData();
                    }
                } else {
                    VehicleBillingConfig cfg = cfgOpt.get();
                    if (cfg.isActiveFor(period)) {
                        String motoCode = cfg.typeToFeeCode().get(com.bluemoon.models.VehicleType.MOTO);
                        String carCode = cfg.typeToFeeCode().get(com.bluemoon.models.VehicleType.CAR);
                        boolean motoFeePresent = fees.stream().anyMatch(f -> f.maKhoanThu().equals(motoCode)
                                && f.hinhThuc() == ChargeMethod.THEO_XE_MAY);
                        boolean carFeePresent = fees.stream().anyMatch(f -> f.maKhoanThu().equals(carCode)
                                && f.hinhThuc() == ChargeMethod.THEO_O_TO);
                        if (!cfg.isCompleteForActivePeriod() || !motoFeePresent || !carFeePresent) {
                            defaultSource = new VehicleBillingSource.IncompleteData();
                        } else {
                            fees.removeIf(f -> cfg.legacyReplacementCodes().contains(f.maKhoanThu()));
                            Instant cutoffUtc = period.atDay(1)
                                    .atStartOfDay(com.bluemoon.services.VehicleServiceImpl.BUSINESS_ZONE).toInstant();
                            vehicleSources = loadVerifiedVehicleSourcesAt(cutoffUtc, cfg.configVersion());
                            boolean anyIncomplete = vehicleSources.values().stream()
                                    .anyMatch(v -> v instanceof VehicleBillingSource.IncompleteData);
                            defaultSource = anyIncomplete
                                    ? new VehicleBillingSource.IncompleteData()
                                    : new VehicleBillingSource.Verified(List.of(), List.of(), cutoffUtc, cfg.configVersion());
                        }
                    } else {
                        fees.removeIf(f -> f.hinhThuc() == ChargeMethod.THEO_XE_MAY
                                || f.hinhThuc() == ChargeMethod.THEO_O_TO);
                    }
                }
            }
            this.lastLoadedSources = new java.util.HashMap<>();
            try (var s = c.prepareStatement("SELECT h.ma_ho, h.so_can_ho, a.dien_tich, a.trang_thai, "
                    + "(SELECT COUNT(*) FROM residents r WHERE r.ma_ho = h.ma_ho AND r.ngay_chuyen_den <= ?) AS so_nhan_khau "
                    + "FROM households h JOIN apartments a ON a.so_can_ho = h.so_can_ho "
                    + "WHERE h.ngay_nhan_nha <= ? ORDER BY h.so_can_ho")) {
                s.setObject(1, period.atEndOfMonth());
                s.setObject(2, period.atEndOfMonth());
                try (var rows = s.executeQuery()) {
                    while (rows.next()) {
                        String maHo = rows.getString("ma_ho");
                        VehicleBillingSource src = vehicleSources.getOrDefault(maHo, defaultSource);
                        this.lastLoadedSources.put(maHo, src);
                        households.add(new BillingInputs.HouseholdInput(maHo,
                                rows.getString("so_can_ho"), rows.getBigDecimal("dien_tich"),
                                ApartmentStatus.valueOf(rows.getString("trang_thai")), residenceCounts == null
                                    ? rows.getInt("so_nhan_khau") : residenceCounts.getOrDefault(maHo, 0),
                                src));
                    }
                }
            }
            return new BillingInputs(fees, households);
        }

        private Map<String, VehicleBillingSource> loadVerifiedVehicleSourcesAt(Instant cutoffUtc, String configVersion)
                throws SQLException {
            var motosByHo = new java.util.HashMap<String, List<VehicleSourceRef>>();
            var carsByHo = new java.util.HashMap<String, List<VehicleSourceRef>>();
            var allHos = new java.util.HashSet<String>();
            var seenVehicles = new java.util.HashSet<Long>();
            boolean incompleteDetected = false;
            try (var s = c.prepareStatement(
                    "SELECT m.ma_ho, m.vehicle_id, i.identity_revision_id, t.type_revision_id, "
                    + "m.membership_revision_id, t.vehicle_type "
                    + "FROM vehicle_membership_revisions m "
                    + "LEFT JOIN vehicle_type_revisions t ON t.vehicle_id = m.vehicle_id "
                    + "  AND t.superseded_at IS NULL AND t.valid_from <= ? AND (t.valid_to IS NULL OR ? < t.valid_to) "
                    + "LEFT JOIN vehicle_identity_revisions i ON i.vehicle_id = m.vehicle_id AND i.superseded_at IS NULL "
                    + "WHERE m.superseded_at IS NULL AND m.valid_from <= ? AND (m.valid_to IS NULL OR ? < m.valid_to) "
                    + "ORDER BY m.ma_ho, m.vehicle_id")) {
                s.setQueryTimeout(5);
                LocalDateTime cut = utc(cutoffUtc);
                s.setObject(1, cut);
                s.setObject(2, cut);
                s.setObject(3, cut);
                s.setObject(4, cut);
                try (var rows = s.executeQuery()) {
                    while (rows.next()) {
                        String maHo = rows.getString("ma_ho");
                        allHos.add(maHo);
                        long vehicleId = rows.getLong("vehicle_id");
                        long identId = rows.getLong("identity_revision_id");
                        boolean identNull = rows.wasNull();
                        long typeId = rows.getLong("type_revision_id");
                        boolean typeNull = rows.wasNull();
                        String vType = rows.getString("vehicle_type");
                        // OBS-US022-F2-01: fail closed on missing identity/type revision or overlapping duplicate vehicle_id.
                        if (identNull || typeNull || vType == null || !seenVehicles.add(vehicleId)) {
                            incompleteDetected = true;
                            continue;
                        }
                        var ref = new VehicleSourceRef(vehicleId, identId, typeId, rows.getLong("membership_revision_id"));
                        if ("MOTO".equals(vType)) {
                            motosByHo.computeIfAbsent(maHo, k -> new ArrayList<>()).add(ref);
                        } else if ("CAR".equals(vType)) {
                            carsByHo.computeIfAbsent(maHo, k -> new ArrayList<>()).add(ref);
                        } else {
                            incompleteDetected = true;
                        }
                    }
                }
            }
            var result = new java.util.HashMap<String, VehicleBillingSource>();
            if (incompleteDetected) {
                for (String maHo : allHos) {
                    result.put(maHo, new VehicleBillingSource.IncompleteData());
                }
                return result;
            }
            for (String maHo : allHos) {
                result.put(maHo, new VehicleBillingSource.Verified(
                        motosByHo.getOrDefault(maHo, List.of()),
                        carsByHo.getOrDefault(maHo, List.of()),
                        cutoffUtc, configVersion));
            }
            return result;
        }

        @Override
        public void insertInvoices(List<MonthlyCharge> charges, Instant createdAt) throws SQLException {
            if (charges.isEmpty()) { return; }
            try (var invoice = c.prepareStatement("INSERT INTO invoices (ma_hoa_don, ky_thu, ma_ho, so_can_ho, "
                    + "dien_tich, so_nhan_khau, tong_tien, da_thanh_toan, trang_thai, han_nop, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
                 var line = c.prepareStatement("INSERT INTO invoice_lines (ma_hoa_don, ma_loai_thu, ten_loai_thu, "
                         + "phuong_thuc_tinh, so_luong, don_gia, ngay_ap_dung_gia, thanh_tien) "
                         + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                for (var charge : charges) {
                    invoice.setString(1, charge.maHoaDon());
                    invoice.setString(2, charge.kyThu());
                    invoice.setString(3, charge.maHo());
                    invoice.setString(4, charge.soCanHo());
                    invoice.setBigDecimal(5, charge.dienTich());
                    invoice.setInt(6, charge.soNhanKhau());
                    invoice.setBigDecimal(7, charge.tongTien());
                    invoice.setBigDecimal(8, charge.daThanhToan());
                    invoice.setString(9, charge.trangThai().name());
                    invoice.setObject(10, charge.hanNop());
                    invoice.setObject(11, utc(createdAt));
                    invoice.addBatch();
                }
                invoice.executeBatch();
                for (var charge : charges) {
                    for (var l : charge.lines()) {
                        line.setString(1, charge.maHoaDon());
                        line.setString(2, l.maKhoanThu());
                        line.setString(3, l.tenKhoanThu());
                        line.setString(4, l.hinhThuc().name());
                        line.setBigDecimal(5, l.soLuong());
                        line.setBigDecimal(6, l.donGia());
                        line.setObject(7, l.ngayApDungGia());
                        line.setBigDecimal(8, l.thanhTien());
                        line.addBatch();
                    }
                }
                line.executeBatch();
            }
            // US-022 F2: persist immutable vehicle invoice-line snapshots & source references in the same tx.
            try (var snap = c.prepareStatement("INSERT INTO invoice_vehicle_line_snapshots "
                    + "(ma_hoa_don, ma_loai_thu, vehicle_type, cutoff_utc, config_version, vehicle_count) "
                    + "VALUES (?, ?, ?, ?, ?, ?)");
                 var srcStmt = c.prepareStatement("INSERT INTO invoice_vehicle_line_sources "
                         + "(ma_hoa_don, ma_loai_thu, vehicle_id, identity_revision_id, type_revision_id, membership_revision_id) "
                         + "VALUES (?, ?, ?, ?, ?, ?)")) {
                boolean hasSnap = false;
                boolean hasSrc = false;
                for (var charge : charges) {
                    var src = lastLoadedSources.get(charge.maHo());
                    if (!(src instanceof VehicleBillingSource.Verified v)) { continue; }
                    for (var l : charge.lines()) {
                        if (l.hinhThuc() != ChargeMethod.THEO_XE_MAY && l.hinhThuc() != ChargeMethod.THEO_O_TO) {
                            continue;
                        }
                        boolean isMoto = l.hinhThuc() == ChargeMethod.THEO_XE_MAY;
                        List<VehicleSourceRef> refs = isMoto ? v.motoRefs() : v.carRefs();
                        snap.setString(1, charge.maHoaDon());
                        snap.setString(2, l.maKhoanThu());
                        snap.setString(3, isMoto ? "MOTO" : "CAR");
                        snap.setObject(4, utc(v.cutoffUtc()));
                        snap.setString(5, v.configVersion());
                        snap.setInt(6, refs.size());
                        snap.addBatch();
                        hasSnap = true;
                        for (var ref : refs) {
                            srcStmt.setString(1, charge.maHoaDon());
                            srcStmt.setString(2, l.maKhoanThu());
                            srcStmt.setLong(3, ref.vehicleId());
                            srcStmt.setLong(4, ref.identityRevisionId());
                            srcStmt.setLong(5, ref.typeRevisionId());
                            srcStmt.setLong(6, ref.membershipRevisionId());
                            srcStmt.addBatch();
                            hasSrc = true;
                        }
                    }
                }
                if (hasSnap) { snap.executeBatch(); }
                if (hasSrc) { srcStmt.executeBatch(); }
            }
        }

        @Override
        public void finalizePeriod(String kyThu, int soHoaDon, int soHoBoQua, BigDecimal tongTien) throws SQLException {
            try (PreparedStatement s = c.prepareStatement(
                    "UPDATE billing_periods SET so_hoa_don = ?, so_ho_bo_qua = ?, tong_tien = ? WHERE ky_thu = ?")) {
                s.setInt(1, soHoaDon);
                s.setInt(2, soHoBoQua);
                s.setBigDecimal(3, tongTien);
                s.setString(4, kyThu);
                s.executeUpdate();
            }
            audit.record(c, com.bluemoon.models.AuditAction.BILLING_PERIOD_CREATE, kyThu, null, Map.of(
                    "ky_thu", kyThu, "so_hoa_don", soHoaDon, "so_ho_bo_qua", soHoBoQua, "tong_tien", tongTien));
        }

        @Override public void rollbackOnly() { rollbackOnly = true; }

        private static LocalDateTime utc(Instant instant) { return LocalDateTime.ofInstant(instant, ZoneOffset.UTC); }
    }
}
