package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.ContributionReportException.Reason;
import com.bluemoon.models.ContributionCampaign;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Read-only US-020 contribution report DAO (WBS 2.4.4.2.1).
 *
 * <p>Owns one read-only {@code REPEATABLE_READ} snapshot transaction per request. Verifies the
 * entire selected campaign's committed contribution rows, household references, US-010 metadata,
 * {@code CONTRIBUTION_RECORD/SUCCESS} audit existence (via {@code EXISTS}, never row-multiplying
 * joins), and absence of unsupported schema/audit traces before applying optional date/household
 * filters. Never reads US-008 receipt/invoice/credit tables and never writes to the database.
 */
public final class ContributionReportDAO implements ContributionReportRepository {
    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");

    private static final String CAMPAIGN_CODE_PATTERN = "[A-Za-z0-9_-]{1,20}";
    private static final Set<String> SUPPORTED_CAMPAIGN_COLUMNS = Set.of(
            "code", "name", "starts_on", "ends_on");
    private static final String COL_HOUSEHOLD_EXISTS = "__bm_household_exists";
    private static final String COL_HAS_SUCCESS_AUDIT = "__bm_has_success_audit";
    private static final String COL_HAS_UNSUPPORTED_AUDIT = "__bm_has_unsupported_audit";
    private static final Set<String> SUPPORTED_CONTRIBUTION_QUERY_COLUMNS = Set.of(
            "request_id", "campaign_code", "ma_ho", "amount", "paid_on", "payer", "note",
            COL_HOUSEHOLD_EXISTS, COL_HAS_SUCCESS_AUDIT, COL_HAS_UNSUPPORTED_AUDIT);

    @FunctionalInterface
    interface Connections {
        Connection open() throws SQLException;
    }

    enum SnapshotStage { AFTER_CAMPAIGN_READ, AFTER_CONTRIBUTIONS_READ }

    @FunctionalInterface
    interface SnapshotHook {
        void after(Connection connection, SnapshotStage stage) throws SQLException;
    }

    private final Connections connections;
    private final Clock clock;
    private final SnapshotHook hook;

    public ContributionReportDAO(DatabaseConnection connections) {
        this(connections, Clock.system(ZONE));
    }

    public ContributionReportDAO(DatabaseConnection connections, Clock clock) {
        this(Objects.requireNonNull(connections, "connections")::getConnection, clock, (c, s) -> { });
    }

    ContributionReportDAO(Connections connections, Clock clock, SnapshotHook hook) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.clock = Objects.requireNonNull(clock, "clock").withZone(ZONE);
        this.hook = Objects.requireNonNull(hook, "hook");
    }

    @Override
    public Snapshot readSnapshot(Filter filter) throws SQLException, ContributionReportException {
        Instant asOf = clock.instant();
        LocalDate today = LocalDate.ofInstant(asOf, ZONE);
        validateFilterSyntax(filter, today);

        try (Connection connection = connections.open()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try {
                ContributionCampaign campaign = readCampaign(connection, filter.campaignCode());
                hook.after(connection, SnapshotStage.AFTER_CAMPAIGN_READ);

                if (filter.from() != null
                        && (filter.from().isBefore(campaign.startsOn()) || filter.to().isAfter(campaign.endsOn()))) {
                    throw new ContributionReportException(Reason.INVALID_FILTER);
                }

                if (filter.householdCode() != null) {
                    requireHouseholdExists(connection, filter.householdCode());
                }

                ensureNoUnsupportedCampaignAudit(connection, campaign.code());

                List<DetailRow> matched = readAndVerifyCampaignContributions(connection, campaign, filter, today);
                hook.after(connection, SnapshotStage.AFTER_CONTRIBUTIONS_READ);

                LocalDate effectiveFrom = filter.from() != null ? filter.from() : campaign.startsOn();
                LocalDate effectiveTo = filter.to() != null ? filter.to() : campaign.endsOn();
                return buildSnapshot(campaign, effectiveFrom, effectiveTo, filter.householdCode(), asOf, matched);
            } finally {
                try {
                    connection.rollback();
                } catch (SQLException ignored) {
                    // Read-only snapshot transaction is always discarded.
                }
            }
        }
    }

    private static void validateFilterSyntax(Filter filter, LocalDate today) throws ContributionReportException {
        if (filter == null
                || filter.campaignCode() == null
                || !filter.campaignCode().matches(CAMPAIGN_CODE_PATTERN)) {
            throw new ContributionReportException(Reason.INVALID_FILTER);
        }
        if (filter.householdCode() != null && (filter.householdCode().isBlank()
                || filter.householdCode().length() > 20
                || !filter.householdCode().equals(filter.householdCode().strip()))) {
            throw new ContributionReportException(Reason.INVALID_FILTER);
        }
        boolean hasFrom = filter.from() != null;
        boolean hasTo = filter.to() != null;
        if (hasFrom != hasTo) {
            throw new ContributionReportException(Reason.INVALID_FILTER);
        }
        if (hasFrom) {
            if (!isMySqlDate(filter.from()) || !isMySqlDate(filter.to())
                    || filter.from().isAfter(filter.to())
                    || filter.to().isAfter(today)) {
                throw new ContributionReportException(Reason.INVALID_FILTER);
            }
        }
    }

    private static ContributionCampaign readCampaign(Connection connection, String campaignCode)
            throws SQLException, ContributionReportException {
        String sql = "SELECT * FROM contribution_campaigns WHERE code = ?";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, campaignCode);
            try (ResultSet rs = stmt.executeQuery()) {
                verifySupportedColumns(rs.getMetaData(), SUPPORTED_CAMPAIGN_COLUMNS);
                ContributionCampaign found = null;
                while (rs.next()) {
                    if (found != null) {
                        throw new ContributionReportException(Reason.INCOMPLETE_DATA);
                    }
                    String dbCode = rs.getString("code");
                    if (!campaignCode.equals(dbCode)) {
                        continue;
                    }
                    String name = rs.getString("name");
                    LocalDate startsOn = readLocalDate(rs, "starts_on");
                    LocalDate endsOn = readLocalDate(rs, "ends_on");
                    if (!isMySqlDate(startsOn) || !isMySqlDate(endsOn)) {
                        throw new ContributionReportException(Reason.INCOMPLETE_DATA);
                    }
                    try {
                        found = new ContributionCampaign(dbCode, name, startsOn, endsOn);
                    } catch (IllegalArgumentException invalid) {
                        throw new ContributionReportException(Reason.INCOMPLETE_DATA);
                    }
                }
                if (found == null) {
                    throw new ContributionReportException(Reason.NOT_FOUND);
                }
                return found;
            }
        }
    }

    private static void requireHouseholdExists(Connection connection, String householdCode)
            throws SQLException, ContributionReportException {
        String sql = "SELECT ma_ho FROM households WHERE ma_ho = ?";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, householdCode);
            try (ResultSet rs = stmt.executeQuery()) {
                boolean matched = false;
                while (rs.next()) {
                    if (householdCode.equals(rs.getString(1))) {
                        matched = true;
                        break;
                    }
                }
                if (!matched) {
                    throw new ContributionReportException(Reason.NOT_FOUND);
                }
            }
        }
    }

    private static void ensureNoUnsupportedCampaignAudit(Connection connection, String campaignCode)
            throws SQLException, ContributionReportException {
        String sql = "SELECT 1 FROM audit_logs a "
                + "WHERE a.object_type = 'CONTRIBUTION_CAMPAIGN' "
                + "AND a.object_id COLLATE utf8mb4_bin = ? "
                + "AND a.action <> 'CONTRIBUTION_CAMPAIGN_CREATE' "
                + "LIMIT 1";
        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, campaignCode);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    throw new ContributionReportException(Reason.INCOMPLETE_DATA);
                }
            }
        }
    }

    private static List<DetailRow> readAndVerifyCampaignContributions(
            Connection connection, ContributionCampaign campaign, Filter filter, LocalDate today)
            throws SQLException, ContributionReportException {
        // Read ALL rows for the selected campaign first so filters cannot mask corrupt or unreconciled rows.
        // Uses EXISTS against audit_logs so duplicate audit evidence never multiplies contribution rows.
        String sql = "SELECT c.*, "
                + "EXISTS (SELECT 1 FROM households h "
                + "        WHERE h.ma_ho COLLATE utf8mb4_bin = c.ma_ho COLLATE utf8mb4_bin) AS " + COL_HOUSEHOLD_EXISTS + ", "
                + "EXISTS (SELECT 1 FROM audit_logs a "
                + "        WHERE a.action = 'CONTRIBUTION_RECORD' "
                + "          AND a.object_type = 'CONTRIBUTION' "
                + "          AND a.outcome = 'SUCCESS' "
                + "          AND a.object_id COLLATE utf8mb4_bin = CONVERT(c.request_id USING utf8mb4) COLLATE utf8mb4_bin) AS " + COL_HAS_SUCCESS_AUDIT + ", "
                + "EXISTS (SELECT 1 FROM audit_logs a "
                + "        WHERE a.object_type = 'CONTRIBUTION' "
                + "          AND a.object_id COLLATE utf8mb4_bin = CONVERT(c.request_id USING utf8mb4) COLLATE utf8mb4_bin "
                + "          AND a.action <> 'CONTRIBUTION_RECORD') AS " + COL_HAS_UNSUPPORTED_AUDIT + " "
                + "FROM contributions c "
                + "WHERE c.campaign_code = ? "
                + "ORDER BY c.paid_on ASC, c.request_id ASC";

        var seenIds = new HashSet<UUID>();
        var matched = new ArrayList<DetailRow>();

        try (PreparedStatement stmt = connection.prepareStatement(sql)) {
            stmt.setString(1, campaign.code());
            try (ResultSet rs = stmt.executeQuery()) {
                verifySupportedColumns(rs.getMetaData(), SUPPORTED_CONTRIBUTION_QUERY_COLUMNS);
                while (rs.next()) {
                    String rawId = rs.getString("request_id");
                    String rawCampaign = rs.getString("campaign_code");
                    String rawHousehold = rs.getString("ma_ho");
                    BigDecimal rawAmount = rs.getBigDecimal("amount");
                    LocalDate paidOn = readLocalDate(rs, "paid_on");
                    String payer = rs.getString("payer");
                    String note = rs.getString("note");
                    int householdExists = rs.getInt(COL_HOUSEHOLD_EXISTS);
                    boolean householdExistsNull = rs.wasNull();
                    int hasSuccessAudit = rs.getInt(COL_HAS_SUCCESS_AUDIT);
                    boolean hasSuccessAuditNull = rs.wasNull();
                    int hasUnsupportedAudit = rs.getInt(COL_HAS_UNSUPPORTED_AUDIT);
                    boolean hasUnsupportedAuditNull = rs.wasNull();

                    UUID requestId = parseCanonicalUuid(rawId);
                    if (requestId == null
                            || !seenIds.add(requestId)
                            || !campaign.code().equals(rawCampaign)
                            || rawHousehold == null || rawHousehold.isBlank() || rawHousehold.length() > 20
                            || !rawHousehold.equals(rawHousehold.strip())
                            || householdExistsNull || householdExists != 1
                            || hasSuccessAuditNull || hasSuccessAudit != 1
                            || hasUnsupportedAuditNull || hasUnsupportedAudit != 0
                            || !isMySqlDate(paidOn)
                            || paidOn.isBefore(campaign.startsOn())
                            || paidOn.isAfter(campaign.endsOn())
                            || paidOn.isAfter(today)
                            || payer == null || payer.isBlank() || payer.codePointCount(0, payer.length()) > 100
                            || (note != null && note.codePointCount(0, note.length()) > 255)) {
                        throw new ContributionReportException(Reason.INCOMPLETE_DATA);
                    }

                    BigDecimal amount = parseRowAmount(rawAmount);
                    DetailRow detail;
                    try {
                        detail = new DetailRow(requestId, campaign.code(), rawHousehold, paidOn, amount);
                    } catch (IllegalArgumentException invalid) {
                        throw new ContributionReportException(Reason.INCOMPLETE_DATA);
                    }

                    if (filter.from() != null
                            && (paidOn.isBefore(filter.from()) || paidOn.isAfter(filter.to()))) {
                        continue;
                    }
                    if (filter.householdCode() != null && !filter.householdCode().equals(rawHousehold)) {
                        continue;
                    }
                    matched.add(detail);
                }
            }
        }
        return matched;
    }

    private static Snapshot buildSnapshot(
            ContributionCampaign campaign,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            String householdFilter,
            Instant asOf,
            List<DetailRow> matched) {
        var sortedDetails = new ArrayList<>(matched);
        sortedDetails.sort(Comparator.comparing(DetailRow::paidOn)
                .thenComparing(d -> d.requestId().toString()));

        BigDecimal totalAmount = BigDecimal.ZERO;
        var countsByHousehold = new TreeMap<String, Long>();
        var totalsByHousehold = new TreeMap<String, BigDecimal>();

        for (DetailRow row : sortedDetails) {
            totalAmount = totalAmount.add(row.amount());
            countsByHousehold.merge(row.householdCode(), 1L, Long::sum);
            totalsByHousehold.merge(row.householdCode(), row.amount(), BigDecimal::add);
        }

        var groups = new ArrayList<HouseholdSummary>(countsByHousehold.size());
        for (var entry : countsByHousehold.entrySet()) {
            String household = entry.getKey();
            groups.add(new HouseholdSummary(household, entry.getValue(), totalsByHousehold.get(household)));
        }

        return new Snapshot(
                campaign,
                effectiveFrom,
                effectiveTo,
                householdFilter,
                asOf,
                totalAmount,
                sortedDetails.size(),
                groups.size(),
                groups,
                sortedDetails);
    }

    private static void verifySupportedColumns(ResultSetMetaData meta, Set<String> expected)
            throws SQLException, ContributionReportException {
        int count = meta.getColumnCount();
        if (count != expected.size()) {
            throw new ContributionReportException(Reason.INCOMPLETE_DATA);
        }
        var seen = new HashSet<String>(count);
        for (int i = 1; i <= count; i++) {
            String label = meta.getColumnLabel(i);
            if (label == null) {
                throw new ContributionReportException(Reason.INCOMPLETE_DATA);
            }
            String normalized = label.toLowerCase(Locale.ROOT);
            if (!expected.contains(normalized) || !seen.add(normalized)) {
                throw new ContributionReportException(Reason.INCOMPLETE_DATA);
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

    private static BigDecimal parseRowAmount(BigDecimal raw) throws ContributionReportException {
        if (raw == null || raw.signum() <= 0) {
            throw new ContributionReportException(Reason.INCOMPLETE_DATA);
        }
        try {
            BigDecimal exact = raw.setScale(0, RoundingMode.UNNECESSARY);
            if (exact.precision() > 19) {
                throw new ContributionReportException(Reason.INCOMPLETE_DATA);
            }
            return exact;
        } catch (ArithmeticException invalid) {
            throw new ContributionReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static LocalDate readLocalDate(ResultSet rs, String column)
            throws SQLException, ContributionReportException {
        try {
            return rs.getObject(column, LocalDate.class);
        } catch (RuntimeException invalid) {
            throw new ContributionReportException(Reason.INCOMPLETE_DATA);
        }
    }

    private static boolean isMySqlDate(LocalDate date) {
        return date != null && date.getYear() >= 1000 && date.getYear() <= 9999;
    }
}
