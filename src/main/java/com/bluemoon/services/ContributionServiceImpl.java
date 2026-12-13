package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.ContributionDAO;
import com.bluemoon.dao.ContributionRepository;
import com.bluemoon.dao.ContributionRepository.Recorded;
import com.bluemoon.dao.ContributionRuleException;
import com.bluemoon.models.Contribution;
import com.bluemoon.models.ContributionCampaign;
import com.bluemoon.models.Permission;
import com.bluemoon.services.ContributionResult.Status;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * US-010 (WBS 2.2.1.2.3). Permission is checked before any DAO/connection use.
 * Writes hold AuthService.AUTH_LOCK from the permission check to commit, so login/logout cannot swap the
 * session (and the audit actor) mid-transaction; the session is re-verified before commit.
 * The Service owns the READ_COMMITTED transaction: one commit, rollback on every exception.
 * A failed commit is reconciled by the original request UUID / campaign code before reporting.
 * Results carry fixed statuses only: no SQL text, payer, note or other PII.
 */
public final class ContributionServiceImpl implements ContributionService {
    @FunctionalInterface interface Connections { Connection open() throws SQLException; }
    @FunctionalInterface private interface Work<T> { T apply(Connection transaction) throws SQLException; }
    @FunctionalInterface private interface Reconcile<T> { ContributionResult<T> apply(Connection read) throws SQLException; }

    private static final Map<String, String> PAID_ON = Map.of("paidOn", "Ngày nộp phải nằm trong thời gian của đợt và không sau hôm nay.");
    private final Connections connections;
    private final ContributionRepository repository;
    private final AuthorizationService authorization;

    /** Production wiring: real DAO with the session audit trail (never AuditTrail.NONE). */
    public static ContributionServiceImpl create(DatabaseConnection db) {
        return new ContributionServiceImpl(Objects.requireNonNull(db)::getConnection,
                new ContributionDAO(new SessionAuditTrail()), new RoleBasedAuthorizationService(null));
    }

    ContributionServiceImpl(Connections connections, ContributionRepository repository, AuthorizationService authorization) {
        this.connections = Objects.requireNonNull(connections);
        this.repository = Objects.requireNonNull(repository);
        this.authorization = Objects.requireNonNull(authorization);
    }

    @Override public ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign campaign) {
        return write(Permission.CONTRIBUTION_CAMPAIGN_CREATE, campaign, tx -> { repository.createCampaign(tx, campaign); return campaign; },
                read -> {
                    var stored = repository.listCampaigns(read).stream().filter(c -> c.code().equals(campaign.code())).findFirst();
                    if (stored.isEmpty()) return ContributionResult.uncertain();
                    return stored.get().equals(campaign) ? ContributionResult.success(stored.get()) : ContributionResult.refused(Status.DUPLICATE);
                });
    }

    @Override public ContributionResult<Recorded> record(Contribution contribution) {
        return write(Permission.CONTRIBUTION_RECORD, contribution, tx -> repository.record(tx, contribution),
                read -> {
                    var stored = repository.listContributions(read, contribution.campaignCode()).stream()
                            .filter(c -> c.requestId().equals(contribution.requestId())).findFirst();
                    if (stored.isEmpty()) return ContributionResult.uncertain();
                    return stored.get().equals(contribution) ? ContributionResult.success(new Recorded(stored.get(), false))
                            : ContributionResult.refused(Status.REQUEST_CONFLICT);
                });
    }

    @Override public ContributionResult<List<ContributionCampaign>> listCampaigns() {
        if (!authorization.canAccess(Permission.CONTRIBUTION_VIEW)) return ContributionResult.refused(Status.DENIED);
        return read(repository::listCampaigns);
    }

    @Override public ContributionResult<List<Contribution>> listContributions(String campaignCode) {
        if (!authorization.canAccess(Permission.CONTRIBUTION_VIEW)) return ContributionResult.refused(Status.DENIED);
        if (campaignCode == null || !campaignCode.matches("[A-Za-z0-9_-]{1,20}"))
            return ContributionResult.refused(Status.VALIDATION_ERROR, Map.of("campaignCode", "Vui lòng chọn đợt đóng góp hợp lệ."));
        return read(c -> repository.listContributions(c, campaignCode));
    }

    private <T> ContributionResult<T> read(Work<T> query) {
        try (var c = connections.open()) {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            return ContributionResult.success(query.apply(c));
        } catch (SQLException | RuntimeException failure) {
            return ContributionResult.refused(Status.SYSTEM_ERROR);
        }
    }

    private <T> ContributionResult<T> write(Permission permission, Object input, Work<T> work, Reconcile<T> reconcile) {
        synchronized (AuthService.AUTH_LOCK) {
            var actor = SessionContext.getCurrentUser().orElse(null);
            if (actor == null || !authorization.canAccess(permission)) return ContributionResult.refused(Status.DENIED);
            if (input == null) return ContributionResult.refused(Status.VALIDATION_ERROR, Map.of("form", "Thiếu dữ liệu cần lưu."));
            Connection c = null;
            try {
                c = connections.open();
                c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                // Same bound as ReceiptDAO: a lock wait fails before the 10s socket timeout.
                try (var s = c.prepareStatement("SET SESSION innodb_lock_wait_timeout=5")) { s.execute(); }
                c.setAutoCommit(false);
            } catch (SQLException | RuntimeException failure) {
                close(c);
                return ContributionResult.refused(Status.SYSTEM_ERROR);
            }
            T result;
            try {
                result = work.apply(c);
                // Defensive: the session and permission that authorized this write must still hold at commit.
                if (SessionContext.getCurrentUser().orElse(null) != actor || !authorization.canAccess(permission)) {
                    rollback(c); close(c);
                    return ContributionResult.refused(Status.DENIED);
                }
            } catch (SQLException | RuntimeException failure) {
                rollback(c); close(c);
                return mapped(failure);
            }
            try {
                c.commit();
            } catch (SQLException | RuntimeException unknownOutcome) {
                close(c);
                return reconciled(reconcile);
            }
            close(c);
            return ContributionResult.success(result);
        }
    }

    /** Commit outcome unknown: look up the original key on a fresh connection; not found stays uncertain. */
    private <T> ContributionResult<T> reconciled(Reconcile<T> reconcile) {
        try (var read = connections.open()) {
            read.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            return reconcile.apply(read);
        } catch (SQLException | RuntimeException failure) {
            return ContributionResult.uncertain();
        }
    }

    private static <T> ContributionResult<T> mapped(Exception failure) {
        if (failure instanceof ContributionRuleException) {
            switch (((ContributionRuleException) failure).reason()) {
                case DUPLICATE_CAMPAIGN: return ContributionResult.refused(Status.DUPLICATE);
                case NOT_FOUND: return ContributionResult.refused(Status.NOT_FOUND);
                case INVALID_DATE: return ContributionResult.refused(Status.VALIDATION_ERROR, PAID_ON);
                case REQUEST_CONFLICT: return ContributionResult.refused(Status.REQUEST_CONFLICT);
                default: break;
            }
        }
        // Includes audit failure and missing-session audit: rolled back, never committed.
        return ContributionResult.refused(Status.SYSTEM_ERROR);
    }

    private static void rollback(Connection c) {
        try { c.rollback(); } catch (SQLException | RuntimeException ignored) { /* close() without commit also discards it */ }
    }
    private static void close(Connection c) {
        if (c == null) return;
        try { c.close(); } catch (SQLException | RuntimeException ignored) { /* outcome already decided */ }
    }
}
