package com.bluemoon.dao;

import com.bluemoon.models.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import static com.bluemoon.dao.ContributionRuleException.Reason.*;

/** Never opens, commits, rolls back or closes the caller Connection. Any exception MUST abort its transaction. */
public final class ContributionDAO implements ContributionRepository {
    private final AuditTrail audit;
    private final Clock clock;
    public ContributionDAO(AuditTrail audit) { this(audit, Clock.system(ZoneId.of("Asia/Bangkok"))); }
    public ContributionDAO(AuditTrail audit, Clock clock) {
        this.audit = Objects.requireNonNull(audit); this.clock = Objects.requireNonNull(clock);
    }
    private static void transaction(Connection c) throws SQLException {
        if (c.getAutoCommit()) throw new SQLException("Caller transaction required");
        if (c.getTransactionIsolation() != Connection.TRANSACTION_READ_COMMITTED)
            throw new SQLException("READ_COMMITTED required");
    }
    @Override public void createCampaign(Connection c, ContributionCampaign campaign) throws SQLException {
        Objects.requireNonNull(campaign); transaction(c);
        try (var s = c.prepareStatement("INSERT INTO contribution_campaigns(code,name,starts_on,ends_on) VALUES(?,?,?,?)")) {
            s.setString(1, campaign.code()); s.setString(2, campaign.name());
            s.setObject(3, campaign.startsOn()); s.setObject(4, campaign.endsOn());
            try { s.executeUpdate(); } catch (SQLException e) {
                if (e.getErrorCode() == 1062) throw new ContributionRuleException(DUPLICATE_CAMPAIGN);
                throw e;
            }
        }
        // No free text/PII passed to audit; existing allowlist retains dates.
        audit.record(c, AuditAction.CONTRIBUTION_CAMPAIGN_CREATE, campaign.code(), null,
                Map.of("ngay_ap_dung", campaign.startsOn(), "han_nop", campaign.endsOn()));
    }
    @Override public Recorded record(Connection c, Contribution input) throws SQLException {
        Objects.requireNonNull(input); transaction(c);
        var old = find(c, input.requestId());
        if (old.isPresent()) return replay(old.get(), input);
        try (var s = c.prepareStatement("SELECT starts_on,ends_on FROM contribution_campaigns WHERE code=? FOR SHARE")) {
            s.setString(1, input.campaignCode());
            try (var r = s.executeQuery()) {
                if (!r.next()) throw new ContributionRuleException(NOT_FOUND);
                if (input.paidOn().isBefore(r.getObject(1, LocalDate.class))
                        || input.paidOn().isAfter(r.getObject(2, LocalDate.class))
                        || input.paidOn().isAfter(LocalDate.now(clock))) throw new ContributionRuleException(INVALID_DATE);
            }
        }
        try (var s = c.prepareStatement("SELECT ma_ho FROM households WHERE ma_ho=? FOR SHARE")) {
            s.setString(1, input.householdCode());
            try (var r = s.executeQuery()) { if (!r.next()) throw new ContributionRuleException(NOT_FOUND); }
        }
        try (var s = c.prepareStatement("INSERT INTO contributions(request_id,campaign_code,ma_ho,amount,paid_on,payer,note) VALUES(?,?,?,?,?,?,?)")) {
            s.setString(1, input.requestId().toString()); s.setString(2, input.campaignCode()); s.setString(3, input.householdCode());
            s.setBigDecimal(4, input.amount()); s.setObject(5, input.paidOn()); s.setString(6, input.payer()); s.setString(7, input.note());
            try { s.executeUpdate(); } catch (SQLException e) {
                if (e.getErrorCode() != 1062) throw e;
                // InnoDB unique index waits for competing transaction. READ_COMMITTED sees its winner.
                var winner = find(c, input.requestId());
                if (winner.isEmpty()) throw e;
                return replay(winner.get(), input);
            }
        }
        audit.record(c, AuditAction.CONTRIBUTION_RECORD, input.requestId().toString(), null,
                Map.of("ma_ho", input.householdCode(), "so_tien_nop", input.amount(), "ngay_nop", input.paidOn(), "request_id", input.requestId()));
        return new Recorded(input, false);
    }
    private static Recorded replay(Contribution old, Contribution input) throws SQLException {
        if (!old.equals(input)) throw new ContributionRuleException(REQUEST_CONFLICT);
        return new Recorded(old, true);
    }
    private static Optional<Contribution> find(Connection c, UUID id) throws SQLException {
        try (var s = c.prepareStatement("SELECT * FROM contributions WHERE request_id=?")) {
            s.setString(1, id.toString());
            try (var r = s.executeQuery()) { return r.next() ? Optional.of(row(r)) : Optional.empty(); }
        }
    }
    @Override public List<ContributionCampaign> listCampaigns(Connection c) throws SQLException {
        try (var s = c.prepareStatement("SELECT code,name,starts_on,ends_on FROM contribution_campaigns ORDER BY starts_on,code"); var r = s.executeQuery()) {
            var rows = new ArrayList<ContributionCampaign>();
            while (r.next()) rows.add(new ContributionCampaign(r.getString(1), r.getString(2), r.getObject(3, LocalDate.class), r.getObject(4, LocalDate.class)));
            return List.copyOf(rows);
        }
    }
    @Override public List<Contribution> listContributions(Connection c, String code) throws SQLException {
        Objects.requireNonNull(code);
        try (var s = c.prepareStatement("SELECT * FROM contributions WHERE campaign_code=? ORDER BY paid_on,request_id")) {
            s.setString(1, code);
            try (var r = s.executeQuery()) {
                var rows = new ArrayList<Contribution>(); while (r.next()) rows.add(row(r)); return List.copyOf(rows);
            }
        }
    }
    private static Contribution row(ResultSet r) throws SQLException {
        return new Contribution(UUID.fromString(r.getString("request_id")), r.getString("campaign_code"), r.getString("ma_ho"),
                r.getBigDecimal("amount"), r.getObject("paid_on", LocalDate.class), r.getString("payer"), r.getString("note"));
    }
}
