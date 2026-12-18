package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.FinanceReportException.Reason;
import com.bluemoon.models.ChargeStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * MySQL 8.x read-only DAO for US-016 one-period fee & debt report (WBS 2.4.2.2.1).
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Reads only issued billing periods ({@code DA_PHAT_HANH}) with strict {@code YYYY-MM} key.</li>
 *   <li>Uses a single {@code REPEATABLE READ}, read-only transaction (rolled back on exit; zero writes).</li>
 *   <li>Queries {@code billing_periods}, {@code invoices}, {@code invoice_lines}, {@code phieu_thu},
 *       and reference tables separately so JOINs never multiply invoice or payment rows.</li>
 *   <li>Verifies supported source table columns, period header reconciliation, line sums, canonical
 *       unique receipt {@code request_id}s, receipt sums, and stored invoice status invariants;
 *       fails closed with {@link Reason#INCOMPLETE_DATA} on any inconsistency in the selected period.</li>
 *   <li>Never reads {@code contributions} or {@code apartment_credit}, never nets across invoices,
 *       and never exposes PII fields.</li>
 * </ul>
 */
public final class FinanceReportDAO implements FinanceReportRepository {

    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private static final String ISSUED_STATUS = "DA_PHAT_HANH";

    private static final Set<String> SUPPORTED_PERIOD_COLUMNS = Set.of(
            "ky_thu", "han_nop", "trang_thai", "so_hoa_don", "so_ho_bo_qua", "tong_tien", "created_by", "created_at");
    private static final Set<String> SUPPORTED_INVOICE_COLUMNS = Set.of(
            "ma_hoa_don", "ky_thu", "ma_ho", "so_can_ho", "dien_tich", "so_nhan_khau",
            "tong_tien", "da_thanh_toan", "con_thieu", "trang_thai", "han_nop", "created_at");
    private static final Set<String> SUPPORTED_LINE_COLUMNS = Set.of(
            "ma_hoa_don", "ma_loai_thu", "ten_loai_thu", "phuong_thuc_tinh",
            "so_luong", "don_gia", "ngay_ap_dung_gia", "thanh_tien");
    private static final Set<String> SUPPORTED_RECEIPT_COLUMNS = Set.of(
            "ma_phieu_thu", "request_id", "ma_hoa_don", "nguoi_nop", "so_tien_nop",
            "ngay_nop", "hinh_thuc", "ghi_chu", "created_by", "created_at");
    private static final Set<String> SUPPORTED_PAYMENT_METHODS = Set.of("TIEN_MAT", "CHUYEN_KHOAN");

    @FunctionalInterface
    interface Connections {
        Connection open() throws SQLException;
    }

    enum SnapshotStage {
        AFTER_PERIOD_READ,
        AFTER_INVOICES_READ,
        AFTER_LINES_READ,
        AFTER_RECEIPTS_READ
    }

    @FunctionalInterface
    interface SnapshotHook {
        SnapshotHook NOOP = (connection, stage) -> { };

        void after(Connection connection, SnapshotStage stage) throws SQLException;
    }

    private record PeriodHeader(String kyThu, int invoiceCount, BigDecimal totalBilled) { }

    private record RawInvoice(
            String invoiceId,
            String householdCode,
            String apartmentCode,
            BigDecimal area,
            int residentCount,
            BigDecimal billed,
            BigDecimal paid,
            BigDecimal signedRemaining,
            ChargeStatus status) { }

    private record ReceiptAggregate(BigDecimal totalPaid, LocalDate lastPaidOn) { }

    private final Connections connections;
    private final Clock clock;
    private final SnapshotHook hook;

    public FinanceReportDAO(DatabaseConnection connections) {
        this(Objects.requireNonNull(connections, "connections")::getConnection, Clock.system(ZONE), SnapshotHook.NOOP);
    }

    public FinanceReportDAO(DatabaseConnection connections, Clock clock) {
        this(Objects.requireNonNull(connections, "connections")::getConnection, clock, SnapshotHook.NOOP);
    }

    FinanceReportDAO(Connections connections, Clock clock, SnapshotHook hook) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.clock = Objects.requireNonNull(clock, "clock").withZone(ZONE);
        this.hook = Objects.requireNonNull(hook, "hook");
    }

    @Override
    public List<String> listIssuedPeriods() throws SQLException, FinanceReportException {
        try (Connection connection = connections.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try {
                String sql = "SELECT * FROM billing_periods ORDER BY ky_thu DESC";
                var periods = new ArrayList<String>();
                var seen = new HashSet<String>();
                try (PreparedStatement stmt = connection.prepareStatement(sql);
                     ResultSet rs = stmt.executeQuery()) {
                    verifySupportedColumns(rs.getMetaData(), SUPPORTED_PERIOD_COLUMNS);
                    while (rs.next()) {
                        String kyThu = rs.getString("ky_thu");
                        String status = rs.getString("trang_thai");
                        if (!FinanceReportRepository.isStrictPeriod(kyThu) || !seen.add(kyThu)) {
                            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                        }
                        if (ISSUED_STATUS.equals(status)) {
                            periods.add(kyThu);
                        }
                    }
                }
                return List.copyOf(periods);
            } finally {
                rollbackQuietly(connection);
            }
        }
    }

    @Override
    public PeriodSnapshot readPeriodSnapshot(String kyThu) throws SQLException, FinanceReportException {
        if (!FinanceReportRepository.isStrictPeriod(kyThu)) {
            throw new FinanceReportException(Reason.INVALID_PERIOD);
        }

        Instant asOf = clock.instant();
        try (Connection connection = connections.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try {
                PeriodHeader header = readPeriodHeader(connection, kyThu);
                hook.after(connection, SnapshotStage.AFTER_PERIOD_READ);

                List<RawInvoice> invoices = readInvoices(connection, kyThu);
                hook.after(connection, SnapshotStage.AFTER_INVOICES_READ);

                reconcileHeaderWithInvoices(header, invoices);

                if (invoices.isEmpty()) {
                    return new PeriodSnapshot(
                            header.kyThu(),
                            asOf,
                            0,
                            0,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO,
                            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                            true,
                            List.of());
                }

                verifyEntityReferences(connection, invoices);

                verifyInvoiceLines(connection, kyThu, invoices);
                hook.after(connection, SnapshotStage.AFTER_LINES_READ);

                Map<String, ReceiptAggregate> receiptsByInvoice = readAndVerifyReceipts(connection, kyThu, invoices);
                hook.after(connection, SnapshotStage.AFTER_RECEIPTS_READ);

                return assembleSnapshot(header.kyThu(), asOf, invoices, receiptsByInvoice);
            } finally {
                rollbackQuietly(connection);
            }
        }
    }

    private static PeriodHeader readPeriodHeader(Connection connection, String kyThu)
            throws SQLException, FinanceReportException {
        String sql = "SELECT * FROM billing_periods WHERE ky_thu = ?";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, kyThu);
            try (ResultSet rs = stmt.executeQuery()) {
                verifySupportedColumns(rs.getMetaData(), SUPPORTED_PERIOD_COLUMNS);
                PeriodHeader found = null;
                while (rs.next()) {
                    if (found != null) {
                        throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                    }
                    String dbKyThu = rs.getString("ky_thu");
                    if (!kyThu.equals(dbKyThu)) {
                        throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                    }
                    String status = rs.getString("trang_thai");
                    if (!ISSUED_STATUS.equals(status)) {
                        throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                    }
                    LocalDate dueDate = readLocalDate(rs, "han_nop");
                    int count = rs.getInt("so_hoa_don");
                    boolean countNull = rs.wasNull();
                    int skipped = rs.getInt("so_ho_bo_qua");
                    boolean skippedNull = rs.wasNull();
                    long createdBy = rs.getLong("created_by");
                    boolean createdByNull = rs.wasNull();
                    Object createdAt = rs.getObject("created_at");
                    BigDecimal totalBilled = parseWholeVnd(rs.getBigDecimal("tong_tien"), false);
                    if (!FinanceReportRepository.isMySqlDate(dueDate)
                            || countNull || count < 0
                            || skippedNull || skipped < 0
                            || createdByNull || createdBy <= 0L
                            || createdAt == null) {
                        throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                    }
                    found = new PeriodHeader(dbKyThu, count, totalBilled);
                }
                if (found == null) {
                    throw new FinanceReportException(Reason.NOT_FOUND);
                }
                return found;
            }
        }
    }

    private static List<RawInvoice> readInvoices(Connection connection, String kyThu)
            throws SQLException, FinanceReportException {
        String sql = "SELECT * FROM invoices WHERE ky_thu = ? ORDER BY so_can_ho ASC, ma_hoa_don ASC";
        var rows = new ArrayList<RawInvoice>();
        var seenInvoiceIds = new HashSet<String>();
        var seenApartments = new HashSet<String>();
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, kyThu);
            try (ResultSet rs = stmt.executeQuery()) {
                verifySupportedColumns(rs.getMetaData(), SUPPORTED_INVOICE_COLUMNS);
                while (rs.next()) {
                    String dbKyThu = rs.getString("ky_thu");
                    String invoiceId = rs.getString("ma_hoa_don");
                    String householdCode = rs.getString("ma_ho");
                    String apartmentCode = rs.getString("so_can_ho");
                    BigDecimal area = parsePositiveArea(rs.getBigDecimal("dien_tich"));
                    int residents = rs.getInt("so_nhan_khau");
                    boolean residentsNull = rs.wasNull();
                    BigDecimal billed = parseWholeVnd(rs.getBigDecimal("tong_tien"), false);
                    BigDecimal paid = parseWholeVnd(rs.getBigDecimal("da_thanh_toan"), false);
                    BigDecimal remaining = parseWholeVnd(rs.getBigDecimal("con_thieu"), true);
                    ChargeStatus status = parseChargeStatus(rs.getString("trang_thai"));
                    LocalDate dueDate = readLocalDate(rs, "han_nop");
                    Object createdAt = rs.getObject("created_at");

                    if (!kyThu.equals(dbKyThu)
                            || isInvalidCode(invoiceId, 30)
                            || isInvalidCode(householdCode, 20)
                            || isInvalidCode(apartmentCode, 10)
                            || !seenInvoiceIds.add(invoiceId)
                            || !seenApartments.add(apartmentCode)
                            || residentsNull || residents < 0
                            || !FinanceReportRepository.isMySqlDate(dueDate)
                            || createdAt == null
                            || remaining.compareTo(billed.subtract(paid)) != 0
                            || !FinanceReportRepository.isConsistentStatus(billed, paid, status)) {
                        throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                    }
                    rows.add(new RawInvoice(
                            invoiceId, householdCode, apartmentCode, area, residents, billed, paid, remaining, status));
                }
            }
        }
        return rows;
    }

    private static void reconcileHeaderWithInvoices(PeriodHeader header, List<RawInvoice> invoices)
            throws FinanceReportException {
        if (header.invoiceCount() != invoices.size()) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
        BigDecimal sumBilled = BigDecimal.ZERO;
        for (RawInvoice inv : invoices) {
            sumBilled = sumBilled.add(inv.billed());
        }
        if (header.totalBilled().compareTo(sumBilled) != 0) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static void verifyEntityReferences(Connection connection, List<RawInvoice> invoices)
            throws SQLException, FinanceReportException {
        var neededHouseholds = new HashSet<String>(invoices.size());
        var neededApartments = new HashSet<String>(invoices.size());
        for (RawInvoice inv : invoices) {
            neededHouseholds.add(inv.householdCode());
            neededApartments.add(inv.apartmentCode());
        }
        verifyKeysExist(connection, "households", "ma_ho", neededHouseholds);
        verifyKeysExist(connection, "apartments", "so_can_ho", neededApartments);
    }

    private static void verifyKeysExist(
            Connection connection, String table, String column, Set<String> requiredKeys)
            throws SQLException, FinanceReportException {
        if (requiredKeys.isEmpty()) {
            return;
        }
        var keys = new ArrayList<>(requiredKeys);
        String placeholders = String.join(",", java.util.Collections.nCopies(keys.size(), "?"));
        String sql = "SELECT " + column + " FROM " + table + " WHERE " + column + " IN (" + placeholders + ")";
        var found = new HashSet<String>(keys.size());
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            for (int i = 0; i < keys.size(); i++) {
                stmt.setString(i + 1, keys.get(i));
            }
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    String val = rs.getString(1);
                    if (val != null) {
                        found.add(val);
                    }
                }
            }
        }
        if (!found.containsAll(requiredKeys)) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static void verifyInvoiceLines(Connection connection, String kyThu, List<RawInvoice> invoices)
            throws SQLException, FinanceReportException {
        var invoiceSet = new HashSet<String>(invoices.size());
        for (RawInvoice inv : invoices) {
            invoiceSet.add(inv.invoiceId());
        }
        var sumByInvoice = new HashMap<String, BigDecimal>(invoices.size());
        var countByInvoice = new HashMap<String, Integer>(invoices.size());
        var neededFeeTypes = new HashSet<String>();

        String sql = "SELECT * FROM invoice_lines WHERE ma_hoa_don IN (SELECT ma_hoa_don FROM invoices WHERE ky_thu = ?)";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, kyThu);
            try (ResultSet rs = stmt.executeQuery()) {
                verifySupportedColumns(rs.getMetaData(), SUPPORTED_LINE_COLUMNS);
                while (rs.next()) {
                    String invoiceId = rs.getString("ma_hoa_don");
                    String feeCode = rs.getString("ma_loai_thu");
                    String feeName = rs.getString("ten_loai_thu");
                    String method = rs.getString("phuong_thuc_tinh");
                    BigDecimal quantity = rs.getBigDecimal("so_luong");
                    BigDecimal unitPrice = rs.getBigDecimal("don_gia");
                    LocalDate effectiveDate = readLocalDate(rs, "ngay_ap_dung_gia");
                    BigDecimal lineTotal = parseWholeVnd(rs.getBigDecimal("thanh_tien"), false);

                    if (invoiceId == null || !invoiceSet.contains(invoiceId)
                            || isInvalidCode(feeCode, 20)
                            || feeName == null || feeName.isBlank()
                            || method == null || method.isBlank()
                            || quantity == null || quantity.signum() < 0
                            || unitPrice == null || unitPrice.signum() <= 0
                            || !FinanceReportRepository.isMySqlDate(effectiveDate)) {
                        throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                    }
                    neededFeeTypes.add(feeCode);
                    sumByInvoice.merge(invoiceId, lineTotal, BigDecimal::add);
                    countByInvoice.merge(invoiceId, 1, Integer::sum);
                }
            }
        }

        verifyKeysExist(connection, "fee_types", "ma_loai_thu", neededFeeTypes);

        for (RawInvoice inv : invoices) {
            BigDecimal lineSum = sumByInvoice.getOrDefault(inv.invoiceId(), BigDecimal.ZERO);
            int lineCount = countByInvoice.getOrDefault(inv.invoiceId(), 0);
            if (inv.billed().signum() > 0 && lineCount == 0) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
            if (lineSum.compareTo(inv.billed()) != 0) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
        }
    }

    private static Map<String, ReceiptAggregate> readAndVerifyReceipts(
            Connection connection, String kyThu, List<RawInvoice> invoices)
            throws SQLException, FinanceReportException {
        var invoiceSet = new HashSet<String>(invoices.size());
        for (RawInvoice inv : invoices) {
            invoiceSet.add(inv.invoiceId());
        }
        var seenReceiptIds = new HashSet<String>();
        var seenRequestIds = new HashSet<UUID>();
        var sumByInvoice = new HashMap<String, BigDecimal>(invoices.size());
        var lastDateByInvoice = new HashMap<String, LocalDate>(invoices.size());

        String sql = "SELECT * FROM phieu_thu WHERE ma_hoa_don IN (SELECT ma_hoa_don FROM invoices WHERE ky_thu = ?)";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, kyThu);
            try (ResultSet rs = stmt.executeQuery()) {
                verifySupportedColumns(rs.getMetaData(), SUPPORTED_RECEIPT_COLUMNS);
                while (rs.next()) {
                    String receiptId = rs.getString("ma_phieu_thu");
                    UUID requestId = parseCanonicalUuid(rs.getString("request_id"));
                    String invoiceId = rs.getString("ma_hoa_don");
                    BigDecimal amount = parsePositiveWholeVnd(rs.getBigDecimal("so_tien_nop"));
                    LocalDate paidOn = readLocalDate(rs, "ngay_nop");
                    String method = rs.getString("hinh_thuc");
                    long createdBy = rs.getLong("created_by");
                    boolean createdByNull = rs.wasNull();
                    Object createdAt = rs.getObject("created_at");

                    if (isInvalidCode(receiptId, 64)
                            || !seenReceiptIds.add(receiptId)
                            || requestId == null
                            || !seenRequestIds.add(requestId)
                            || invoiceId == null || !invoiceSet.contains(invoiceId)
                            || !FinanceReportRepository.isMySqlDate(paidOn)
                            || method == null || !SUPPORTED_PAYMENT_METHODS.contains(method)
                            || createdByNull || createdBy <= 0L
                            || createdAt == null) {
                        throw new FinanceReportException(Reason.INCOMPLETE_DATA);
                    }

                    sumByInvoice.merge(invoiceId, amount, BigDecimal::add);
                    lastDateByInvoice.merge(invoiceId, paidOn, (a, b) -> a.isAfter(b) ? a : b);
                }
            }
        }

        var result = new HashMap<String, ReceiptAggregate>(invoices.size());
        for (RawInvoice inv : invoices) {
            BigDecimal receiptSum = sumByInvoice.getOrDefault(inv.invoiceId(), BigDecimal.ZERO);
            if (receiptSum.compareTo(inv.paid()) != 0) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
            LocalDate lastPaidOn = lastDateByInvoice.get(inv.invoiceId());
            if (inv.paid().signum() > 0 && lastPaidOn == null) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
            if (inv.paid().signum() == 0 && lastPaidOn != null) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
            result.put(inv.invoiceId(), new ReceiptAggregate(receiptSum, lastPaidOn));
        }
        return result;
    }

    private static PeriodSnapshot assembleSnapshot(
            String kyThu, Instant asOf, List<RawInvoice> invoices, Map<String, ReceiptAggregate> receiptsByInvoice)
            throws FinanceReportException {
        var details = new ArrayList<DetailRow>(invoices.size());
        for (RawInvoice inv : invoices) {
            BigDecimal remaining = inv.signedRemaining();
            BigDecimal debt = remaining.max(BigDecimal.ZERO);
            BigDecimal surplus = remaining.negate().max(BigDecimal.ZERO);
            LocalDate lastPaidOn = receiptsByInvoice.get(inv.invoiceId()).lastPaidOn();
            try {
                details.add(new DetailRow(
                        inv.invoiceId(),
                        inv.householdCode(),
                        inv.apartmentCode(),
                        inv.area(),
                        inv.residentCount(),
                        inv.billed(),
                        inv.paid(),
                        remaining,
                        debt,
                        surplus,
                        inv.status(),
                        lastPaidOn));
            } catch (IllegalArgumentException invalid) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
        }
        details.sort(Comparator.comparing(DetailRow::apartmentCode).thenComparing(DetailRow::invoiceId));

        BigDecimal totalBilled = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        BigDecimal totalDebt = BigDecimal.ZERO;
        BigDecimal totalSurplus = BigDecimal.ZERO;
        int settledCount = 0;

        for (DetailRow row : details) {
            totalBilled = totalBilled.add(row.billed());
            totalPaid = totalPaid.add(row.paid());
            totalDebt = totalDebt.add(row.debt());
            totalSurplus = totalSurplus.add(row.surplus());
            if (row.storedStatus() == ChargeStatus.DA_DONG_DU || row.storedStatus() == ChargeStatus.DONG_THUA) {
                settledCount++;
            }
        }

        boolean zeroReceivable = totalBilled.signum() == 0;
        BigDecimal rate;
        try {
            rate = FinanceReportRepository.computeCollectionRate(totalBilled, totalPaid);
            return new PeriodSnapshot(
                    kyThu,
                    asOf,
                    details.size(),
                    settledCount,
                    totalBilled,
                    totalPaid,
                    totalDebt,
                    totalSurplus,
                    rate,
                    zeroReceivable,
                    details);
        } catch (IllegalArgumentException invalid) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static void verifySupportedColumns(ResultSetMetaData meta, Set<String> expected)
            throws SQLException, FinanceReportException {
        int count = meta.getColumnCount();
        if (count != expected.size()) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
        var seen = new HashSet<String>(count);
        for (int i = 1; i <= count; i++) {
            String label = meta.getColumnLabel(i);
            if (label == null) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
            String normalized = label.toLowerCase(Locale.ROOT);
            if (!expected.contains(normalized) || !seen.add(normalized)) {
                throw new FinanceReportException(Reason.INCOMPLETE_DATA);
            }
        }
    }

    private static UUID parseCanonicalUuid(String raw) {
        if (raw == null || raw.length() != 36) {
            return null;
        }
        try {
            UUID parsed = UUID.fromString(raw);
            return parsed.toString().equals(raw) ? parsed : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static BigDecimal parseWholeVnd(BigDecimal raw, boolean allowNegative) throws FinanceReportException {
        try {
            return FinanceReportRepository.requireExactWholeVnd(raw, allowNegative);
        } catch (IllegalArgumentException invalid) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static BigDecimal parsePositiveWholeVnd(BigDecimal raw) throws FinanceReportException {
        BigDecimal exact = parseWholeVnd(raw, false);
        if (exact.signum() <= 0) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
        return exact;
    }

    private static BigDecimal parsePositiveArea(BigDecimal raw) throws FinanceReportException {
        if (raw == null || raw.signum() <= 0) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
        try {
            return raw.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException invalid) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static ChargeStatus parseChargeStatus(String raw) throws FinanceReportException {
        if (raw == null) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
        try {
            return ChargeStatus.valueOf(raw);
        } catch (IllegalArgumentException invalid) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static LocalDate readLocalDate(ResultSet rs, String column)
            throws SQLException, FinanceReportException {
        try {
            return rs.getObject(column, LocalDate.class);
        } catch (RuntimeException invalid) {
            throw new FinanceReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static boolean isInvalidCode(String value, int maxLength) {
        return value == null || value.isBlank() || value.length() > maxLength || !value.equals(value.strip());
    }

    private static void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // Read-only snapshot transaction is always discarded.
        }
    }
}
