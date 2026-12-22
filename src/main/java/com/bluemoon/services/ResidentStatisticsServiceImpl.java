package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.IncompleteResidenceDataException;
import com.bluemoon.dao.ResidentStatisticsDAO;
import com.bluemoon.dao.ResidentStatisticsRepository;
import com.bluemoon.models.Account;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * US-015 (WBS 2.4.1.2.3): staff-only current resident statistics Service.
 *
 * <p>Rules enforced:
 * <ul>
 *   <li>ADMIN and ACCOUNTANT only ({@link Permission#RESIDENT_PROFILE_VIEW}); RESIDENT and missing
 *       session are denied before any repository or database access.</li>
 *   <li>Maps UI filters to {@link ResidentStatisticsRepository.Filter} and calls
 *       {@link ResidentStatisticsRepository#summarize(ResidentStatisticsRepository.Filter)} exactly
 *       once per request so count and resident list come from the same verified snapshot.</li>
 *   <li>Re-checks authorization and session continuity before returning data so logout or session
 *       replacement during an in-flight read cannot leak resident data.</li>
 *   <li>Maps {@link IncompleteResidenceDataException} to {@link Outcome#INCOMPLETE_DATA} (never
 *       zero), validation/reference errors to {@link Outcome#VALIDATION_ERROR}, and SQL/unexpected
 *       failures to {@link Outcome#SYSTEM_ERROR} without exposing internal messages or PII.</li>
 * </ul>
 */
public final class ResidentStatisticsServiceImpl implements ResidentStatisticsService {
    static final Permission REQUIRED_PERMISSION = Permission.RESIDENT_PROFILE_VIEW;

    private record CapturedSession(Account account, long sessionId) { }

    private final ResidentStatisticsRepository repository;
    private final AuthorizationService authorization;
    private final Supplier<Optional<CapturedSession>> sessionCapture;

    /** Production wiring backed by Dev-1's real verified residence DAO and live RBAC/session. */
    public static ResidentStatisticsServiceImpl create(DatabaseConnection connections) {
        Objects.requireNonNull(connections, "connections");
        return new ResidentStatisticsServiceImpl(
                new ResidentStatisticsDAO(connections),
                new RoleBasedAuthorizationService(null));
    }

    public ResidentStatisticsServiceImpl(ResidentStatisticsRepository repository,
                                         AuthorizationService authorization) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.sessionCapture = ResidentStatisticsServiceImpl::captureLiveSession;
    }

    ResidentStatisticsServiceImpl(ResidentStatisticsRepository repository,
                                  AuthorizationService authorization,
                                  Supplier<Optional<Account>> currentUser,
                                  ToLongFunction<Account> sessionIdLookup) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        Objects.requireNonNull(currentUser, "currentUser");
        Objects.requireNonNull(sessionIdLookup, "sessionIdLookup");
        this.sessionCapture = () -> captureFromSeam(currentUser, sessionIdLookup);
    }

    private static Optional<CapturedSession> captureLiveSession() {
        // Hold SessionContext's monitor only across two O(1) in-memory reads; never across JDBC/I/O.
        synchronized (SessionContext.class) {
            Account account = SessionContext.getCurrentUser().orElse(null);
            if (account == null) {
                return Optional.empty();
            }
            long sessionId = SessionContext.sessionIdFor(account);
            return sessionId <= 0L ? Optional.empty() : Optional.of(new CapturedSession(account, sessionId));
        }
    }

    private static Optional<CapturedSession> captureFromSeam(
            Supplier<Optional<Account>> currentUser,
            ToLongFunction<Account> sessionIdLookup) {
        synchronized (SessionContext.class) {
            Account liveBefore = SessionContext.getCurrentUser().orElse(null);
            long liveIdBefore = liveBefore == null ? -1L : SessionContext.sessionIdFor(liveBefore);
            Account actor = currentUser.get().orElse(null);
            if (actor == null) {
                return Optional.empty();
            }
            long sessionId = sessionIdLookup.applyAsLong(actor);
            Account liveAfter = SessionContext.getCurrentUser().orElse(null);
            long liveIdAfter = liveAfter == null ? -1L : SessionContext.sessionIdFor(liveAfter);
            if (liveIdBefore != liveIdAfter) {
                return Optional.empty();
            }
            return sessionId <= 0L ? Optional.empty() : Optional.of(new CapturedSession(actor, sessionId));
        }
    }

    @Override
    public Result summarize(Filter filter) {
        if (!isAuthorized()) {
            return new Result(Outcome.DENIED, null);
        }
        CapturedSession before = sessionCapture.get().orElse(null);
        if (before == null || before.sessionId() <= 0L || !isStaffRole(before.account().role())) {
            return new Result(Outcome.DENIED, null);
        }

        if (filter == null) {
            return new Result(Outcome.VALIDATION_ERROR, null);
        }

        final ResidentStatisticsRepository.Filter daoFilter;
        try {
            daoFilter = toDaoFilter(filter);
        } catch (IllegalArgumentException invalid) {
            return new Result(Outcome.VALIDATION_ERROR, null);
        }

        final ResidentStatisticsRepository.Snapshot daoSnapshot;
        try {
            daoSnapshot = repository.summarize(daoFilter);
        } catch (IncompleteResidenceDataException incomplete) {
            return new Result(Outcome.INCOMPLETE_DATA, null);
        } catch (IllegalArgumentException invalid) {
            return new Result(Outcome.VALIDATION_ERROR, null);
        } catch (AccessDeniedException denied) {
            return new Result(Outcome.DENIED, null);
        } catch (SQLException | RuntimeException failure) {
            return new Result(Outcome.SYSTEM_ERROR, null);
        }

        if (!isSessionStillAuthorized(before)) {
            return new Result(Outcome.DENIED, null);
        }

        try {
            Snapshot snapshot = toGatewaySnapshot(daoSnapshot);
            return new Result(Outcome.SUCCESS, snapshot);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            return new Result(Outcome.INCOMPLETE_DATA, null);
        }
    }

    private boolean isAuthorized() {
        try {
            return authorization.canAccess(REQUIRED_PERMISSION);
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private boolean isSessionStillAuthorized(CapturedSession before) {
        if (!isAuthorized() || before == null || before.sessionId() <= 0L) {
            return false;
        }
        CapturedSession after = sessionCapture.get().orElse(null);
        if (after == null || after.sessionId() <= 0L || !isStaffRole(after.account().role())) {
            return false;
        }
        return before.sessionId() == after.sessionId()
                && before.account().userId() == after.account().userId()
                && before.account().username().equals(after.account().username())
                && before.account().role() == after.account().role();
    }

    private static boolean isStaffRole(Role role) {
        return role == Role.ADMIN || role == Role.ACCOUNTANT;
    }

    static ResidentStatisticsRepository.Filter toDaoFilter(Filter filter) {
        return new ResidentStatisticsRepository.Filter(
                filter.household(),
                filter.floor(),
                toDaoStatus(filter.status()),
                filter.gender());
    }

    private static ResidentStatisticsRepository.Status toDaoStatus(Status status) {
        if (status == null) {
            return null;
        }
        return switch (status) {
            case THUONG_TRU -> ResidentStatisticsRepository.Status.THUONG_TRU;
            case TAM_TRU -> ResidentStatisticsRepository.Status.TAM_TRU;
            case TAM_VANG -> ResidentStatisticsRepository.Status.TAM_VANG;
            case DA_CHUYEN_DI -> ResidentStatisticsRepository.Status.DA_CHUYEN_DI;
            case DA_MAT -> ResidentStatisticsRepository.Status.DA_MAT;
        };
    }

    private static Status toGatewayStatus(ResidentStatisticsRepository.Status status) {
        if (status == null) {
            throw new IllegalArgumentException("Missing residence status");
        }
        return switch (status) {
            case THUONG_TRU -> Status.THUONG_TRU;
            case TAM_TRU -> Status.TAM_TRU;
            case TAM_VANG -> Status.TAM_VANG;
            case DA_CHUYEN_DI -> Status.DA_CHUYEN_DI;
            case DA_MAT -> Status.DA_MAT;
        };
    }

    private static Snapshot toGatewaySnapshot(ResidentStatisticsRepository.Snapshot daoSnapshot) {
        Objects.requireNonNull(daoSnapshot, "daoSnapshot");
        var sourceRows = Objects.requireNonNull(daoSnapshot.residents(), "residents");
        var mapped = new ArrayList<Row>(sourceRows.size());
        for (var row : sourceRows) {
            Objects.requireNonNull(row, "row");
            mapped.add(new Row(
                    row.residentId(),
                    row.name(),
                    row.gender(),
                    row.household(),
                    row.apartment(),
                    row.floor(),
                    toGatewayStatus(row.status())));
        }
        return new Snapshot(mapped);
    }
}
