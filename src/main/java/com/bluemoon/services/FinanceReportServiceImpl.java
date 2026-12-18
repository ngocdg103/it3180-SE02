package com.bluemoon.services;

import com.bluemoon.dao.FinanceReportException;
import com.bluemoon.dao.FinanceReportRepository;
import com.bluemoon.dao.FinanceReportRepository.PeriodSnapshot;
import com.bluemoon.models.Account;
import com.bluemoon.models.ChargeStatus;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.util.*;
import static com.bluemoon.services.FinanceReportService.Outcome.*;

/** Service orchestration and exact aggregation. DAO owns raw source reconciliation in one snapshot. */
public final class FinanceReportServiceImpl implements FinanceReportService {
    private final FinanceReportRepository repository;
    private final AuthorizationService authorization;

    public FinanceReportServiceImpl(FinanceReportRepository repository) {
        this(repository, new RoleBasedAuthorizationService(null));
    }
    public FinanceReportServiceImpl(FinanceReportRepository repository, AuthorizationService authorization) {
        this.repository = Objects.requireNonNull(repository);
        this.authorization = Objects.requireNonNull(authorization);
    }

    @Override public Result summarizePeriod(String kyThu) {
        var answer = guarded(() -> {
            if (!strictPeriod(kyThu)) return new Answer<PeriodSnapshot>(VALIDATION_ERROR, null);
            // Exactly one read. Never reconstruct raw receipts or query another endpoint for totals.
            var source = repository.readPeriodSnapshot(kyThu);
            if (source == null || !kyThu.equals(source.kyThu())) return new Answer<PeriodSnapshot>(INCOMPLETE_DATA, null);
            return new Answer<>(SUCCESS, aggregate(source));
        });
        return new Result(answer.outcome(), answer.value());
    }

    @Override public PeriodsResult listIssuedPeriods() {
        var answer = guarded(() -> {
            var periods = repository.listIssuedPeriods();
            if (periods == null) return new Answer<List<String>>(INCOMPLETE_DATA, null);
            String previous = null;
            for (String period : periods) {
                if (!strictPeriod(period) || previous != null && previous.compareTo(period) <= 0)
                    return new Answer<List<String>>(INCOMPLETE_DATA, null);
                previous = period;
            }
            return new Answer<>(SUCCESS, List.copyOf(periods));
        });
        return new PeriodsResult(answer.outcome(), answer.value());
    }

    private record Answer<T>(Outcome outcome, T value) { }
    @FunctionalInterface private interface Read<T> {
        Answer<T> run() throws SQLException, FinanceReportException;
    }
    private <T> Answer<T> guarded(Read<T> read) {
        Account actor;
        long generation;
        synchronized (SessionContext.class) {
            actor = SessionContext.getCurrentUser().orElse(null);
            generation = SessionContext.sessionIdFor(actor);
            if (generation <= 0 || !authorized(actor)) return new Answer<>(DENIED, null);
        }
        Answer<T> answer;
        try {
            answer = read.run();
        } catch (FinanceReportException failure) {
            answer = new Answer<>(switch (failure.reason()) {
                case INVALID_PERIOD -> VALIDATION_ERROR;
                case NOT_FOUND -> NOT_FOUND;
                case INCOMPLETE_DATA -> INCOMPLETE_DATA;
            }, null);
        } catch (SQLException failure) {
            answer = new Answer<>(failure.getErrorCode() == 1205 || failure.getErrorCode() == 1213 ? BUSY : SYSTEM_ERROR, null);
        } catch (IllegalArgumentException malformedProjection) {
            answer = new Answer<>(INCOMPLETE_DATA, null);
        } catch (RuntimeException failure) {
            answer = new Answer<>(SYSTEM_ERROR, null);
        }
        // Fence success and errors alike. Same-user logout/relogin still creates a new generation.
        synchronized (SessionContext.class) {
            var live = SessionContext.currentAccountForSession(generation).orElse(null);
            if (live == null || live.userId() != actor.userId() || !live.username().equals(actor.username())
                    || live.role() != actor.role() || !authorized(live)) return new Answer<>(DENIED, null);
            return answer;
        }
    }
    private boolean authorized(Account actor) {
        try {
            return actor != null && (actor.role() == Role.ADMIN || actor.role() == Role.ACCOUNTANT)
                    && authorization.canAccess(Permission.DEBT_REPORT_VIEW);
        } catch (RuntimeException unavailable) { return false; }
    }
    private static boolean strictPeriod(String period) {
        return period != null && period.matches("[1-9][0-9]{3}-(0[1-9]|1[0-2])");
    }

    private static PeriodSnapshot aggregate(PeriodSnapshot source) {
        BigDecimal billed = BigDecimal.ZERO, paid = BigDecimal.ZERO;
        BigDecimal debt = BigDecimal.ZERO, surplus = BigDecimal.ZERO;
        int settled = 0;
        for (var row : source.details()) {
            billed = billed.add(row.billed()); paid = paid.add(row.paid());
            BigDecimal remaining = row.billed().subtract(row.paid());
            debt = debt.add(remaining.max(BigDecimal.ZERO));
            surplus = surplus.add(remaining.negate().max(BigDecimal.ZERO));
            if (row.storedStatus() == ChargeStatus.DA_DONG_DU || row.storedStatus() == ChargeStatus.DONG_THUA) settled++;
        }
        if (billed.signum() == 0 && paid.signum() != 0) throw new IllegalArgumentException("INCONSISTENT_ZERO_BILLING");
        BigDecimal rate = billed.signum() == 0 ? BigDecimal.ZERO.setScale(2)
                : paid.multiply(BigDecimal.valueOf(100)).divide(billed, 2, RoundingMode.HALF_UP);
        // ACKed DTO verifies unique/sorted rows, all totals and D-S=B-P again.
        var calculated = new PeriodSnapshot(source.kyThu(), source.asOf(), source.details().size(), settled,
                billed, paid, debt, surplus, rate, billed.signum() == 0, source.details());
        if (!calculated.equals(source)) throw new IllegalArgumentException("INCONSISTENT_PROJECTION");
        return calculated;
    }
}
