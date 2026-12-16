package com.bluemoon.services;

import com.bluemoon.models.Account;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.UUID;

/** Read-only US-020 orchestration; performs no SQL or independent reference lookup. */
public final class ContributionReportServiceImpl implements ContributionReportService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    private final Repository repository;
    private final AuthorizationService authorization;
    private final Clock clock;

    public ContributionReportServiceImpl(Repository repository) {
        this(repository, new RoleBasedAuthorizationService(null), Clock.system(ZONE));
    }

    /** Adapts the real DAO port without additional reads or reconstructed snapshot timestamps. */
    public static ContributionReportServiceImpl using(com.bluemoon.dao.ContributionReportRepository repository) {
        Objects.requireNonNull(repository);
        return new ContributionReportServiceImpl(filter -> {
            try {
                var snapshot = repository.readSnapshot(new com.bluemoon.dao.ContributionReportRepository.Filter(
                        filter.campaignCode(), filter.from(), filter.to(), filter.householdCode()));
                if (snapshot == null) throw new SourceException(SourceFailure.INCOMPLETE_DATA);
                return new Snapshot(snapshot.campaign(), snapshot.details(), snapshot.effectiveFrom(),
                        snapshot.effectiveTo(), snapshot.householdFilter(), snapshot.asOf());
            } catch (com.bluemoon.dao.ContributionReportException failure) {
                throw new SourceException(SourceFailure.valueOf(failure.reason().name()));
            }
        });
    }

    ContributionReportServiceImpl(Repository repository, AuthorizationService authorization, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.authorization = Objects.requireNonNull(authorization);
        this.clock = Objects.requireNonNull(clock).withZone(ZONE);
    }

    @Override public Result summarizeCampaign(Filter filter) {
        Account actor = SessionContext.getCurrentUser().orElse(null);
        long session = SessionContext.sessionIdFor(actor);
        if (!authorized(actor) || session <= 0) return refused(Outcome.DENIED);
        Result result;
        LocalDate today = LocalDate.now(clock);
        try {
            if (!valid(filter, today)) {
                result = refused(Outcome.VALIDATION_ERROR);
            } else {
                // One call only: all reference/integrity checks belong to the DAO snapshot.
                Snapshot snapshot = repository.readSnapshot(filter);
                result = fromSnapshot(filter, snapshot, today);
            }
        } catch (SourceException failure) {
            result = refused(switch (failure.failure()) {
                case NOT_FOUND -> Outcome.NOT_FOUND;
                case INVALID_FILTER -> Outcome.VALIDATION_ERROR;
                case INCOMPLETE_DATA -> Outcome.INCOMPLETE_DATA;
            });
        } catch (SQLException | RuntimeException failure) {
            result = refused(Outcome.SYSTEM_ERROR);
        }
        // Recheck even failures; a previous session must never publish into a new login.
        synchronized (SessionContext.class) {
            Account live = SessionContext.currentAccountForSession(session).orElse(null);
            if (live == null || live.userId() != actor.userId()
                    || !live.username().equals(actor.username()) || live.role() != actor.role()
                    || !authorized(live)) return refused(Outcome.DENIED);
            return result;
        }
    }

    private boolean authorized(Account actor) {
        return actor != null && (actor.role() == Role.ADMIN || actor.role() == Role.ACCOUNTANT)
                && authorization.canAccess(Permission.CONTRIBUTION_VIEW);
    }

    private static boolean valid(Filter f, LocalDate today) {
        return f != null && f.campaignCode() != null && f.campaignCode().matches("[A-Za-z0-9_-]{1,20}")
                && (f.householdCode() == null || (!f.householdCode().isBlank()
                    && f.householdCode().length() <= 20 && f.householdCode().equals(f.householdCode().strip())))
                && ((f.from() == null && f.to() == null)
                    || (date(f.from()) && date(f.to()) && !f.from().isAfter(f.to()) && !f.to().isAfter(today)));
    }

    private static boolean date(LocalDate d) { return d != null && d.getYear() >= 1000 && d.getYear() <= 9999; }

    private static Result fromSnapshot(Filter f, Snapshot s, LocalDate today) {
        if (s == null || !s.campaign().code().equals(f.campaignCode())) return refused(Outcome.INCOMPLETE_DATA);
        var campaign = s.campaign();
        if (f.from() != null && (f.from().isBefore(campaign.startsOn()) || f.to().isAfter(campaign.endsOn())))
            return refused(Outcome.VALIDATION_ERROR);
        if (!s.effectiveFrom().equals(f.from() == null ? campaign.startsOn() : f.from())
                || !s.effectiveTo().equals(f.to() == null ? campaign.endsOn() : f.to())
                || !Objects.equals(s.householdFilter(), f.householdCode()))
            return refused(Outcome.INCOMPLETE_DATA);
        var ids = new HashSet<UUID>();
        var groups = new LinkedHashMap<String, Group>();
        BigDecimal total = BigDecimal.ZERO;
        for (var row : s.details()) {
            if (!ids.add(row.requestId()) || !row.campaignCode().equals(campaign.code())
                    || !date(row.paidOn()) || row.paidOn().isBefore(campaign.startsOn())
                    || row.paidOn().isAfter(campaign.endsOn()) || row.paidOn().isAfter(today)
                    || (f.from() != null && (row.paidOn().isBefore(f.from()) || row.paidOn().isAfter(f.to())))
                    || (f.householdCode() != null && !f.householdCode().equals(row.householdCode())))
                return refused(Outcome.INCOMPLETE_DATA);
            total = total.add(row.amount());
            Group previous = groups.getOrDefault(row.householdCode(), new Group(0, BigDecimal.ZERO));
            groups.put(row.householdCode(), new Group(previous.count() + 1, previous.total().add(row.amount())));
        }
        var details = s.details().stream().sorted(java.util.Comparator
                .comparing(com.bluemoon.dao.ContributionReportRepository.DetailRow::paidOn)
                .thenComparing(row -> row.requestId().toString())).toList();
        return new Result(Outcome.SUCCESS, new Report(campaign, total, details.size(), groups, details,
                s.effectiveFrom(), s.effectiveTo(), s.householdFilter(), s.asOf()));
    }

    private static Result refused(Outcome outcome) { return new Result(outcome, null); }
}
