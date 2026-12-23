package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.FeeRateAnnouncementDAO;
import com.bluemoon.dao.FeeRateAnnouncementRepository;
import com.bluemoon.models.Account;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;

import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Default RBAC- and session-enforced implementation of {@link FeeRateAnnouncementService}.
 *
 * <p>Captures immutable actor and session generation in O(1) at the service boundary without
 * holding session locks during JDBC I/O, maps MySQL 1205/1213 to {@link FeeRateAnnouncementResult.Status#BUSY},
 * and re-verifies session identity after repository I/O.
 */
public final class FeeRateAnnouncementServiceImpl implements FeeRateAnnouncementService {

    private record CapturedSession(Account actor, long sessionId) { }

    private final FeeRateAnnouncementRepository repository;
    private final AuthorizationService authorization;

    public FeeRateAnnouncementServiceImpl(DatabaseConnection connections) {
        this(new FeeRateAnnouncementDAO(connections), new RoleBasedAuthorizationService(null));
    }

    public FeeRateAnnouncementServiceImpl(
            FeeRateAnnouncementRepository repository,
            AuthorizationService authorization
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
    }

    @Override
    public FeeRateAnnouncementResult<List<FeeRateAnnouncementView>> listAnnouncements() {
        CapturedSession session = captureAuthorizedView();
        if (session == null) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.DENIED,
                    "Không có quyền xem thông báo thay đổi đơn giá.");
        }
        try {
            List<FeeRateAnnouncementView> items = repository.listAll();
            if (!isSessionStillAuthorized(session)) {
                return FeeRateAnnouncementResult.failure(
                        FeeRateAnnouncementResult.Status.DENIED,
                        "Phiên đăng nhập không còn hiệu lực.");
            }
            return FeeRateAnnouncementResult.success(items == null ? List.of() : List.copyOf(items));
        } catch (SQLException e) {
            return sqlFailure(e, "Lỗi hệ thống khi tải danh sách thông báo đơn giá.");
        } catch (RuntimeException e) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.SYSTEM_ERROR,
                    "Lỗi hệ thống khi tải danh sách thông báo đơn giá.");
        }
    }

    @Override
    public FeeRateAnnouncementResult<FeeRateAnnouncementView> getAnnouncement(long announcementId) {
        CapturedSession session = captureAuthorizedView();
        if (session == null) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.DENIED,
                    "Không có quyền xem thông báo thay đổi đơn giá.");
        }
        if (announcementId <= 0) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.VALIDATION_ERROR,
                    "Mã thông báo không hợp lệ.");
        }
        try {
            Optional<FeeRateAnnouncementView> found = repository.findById(announcementId);
            if (!isSessionStillAuthorized(session)) {
                return FeeRateAnnouncementResult.failure(
                        FeeRateAnnouncementResult.Status.DENIED,
                        "Phiên đăng nhập không còn hiệu lực.");
            }
            return found
                    .map(FeeRateAnnouncementResult::success)
                    .orElseGet(() -> FeeRateAnnouncementResult.failure(
                            FeeRateAnnouncementResult.Status.NOT_FOUND,
                            "Không tìm thấy thông báo đơn giá."));
        } catch (SQLException e) {
            return sqlFailure(e, "Lỗi hệ thống khi tải chi tiết thông báo đơn giá.");
        } catch (RuntimeException e) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.SYSTEM_ERROR,
                    "Lỗi hệ thống khi tải chi tiết thông báo đơn giá.");
        }
    }

    private CapturedSession captureAuthorizedView() {
        Account actor;
        long sessionId;
        synchronized (SessionContext.class) {
            actor = SessionContext.getCurrentUser().orElse(null);
            if (actor == null) {
                return null;
            }
            sessionId = SessionContext.sessionIdFor(actor);
            if (sessionId <= 0L) {
                return null;
            }
        }
        try {
            authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_VIEW);
        } catch (AccessDeniedException e) {
            return null;
        }
        CapturedSession captured = new CapturedSession(actor, sessionId);
        return isSameActiveSession(captured) ? captured : null;
    }

    private boolean isSessionStillAuthorized(CapturedSession expected) {
        if (!isSameActiveSession(expected)) {
            return false;
        }
        try {
            authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_VIEW);
        } catch (AccessDeniedException e) {
            return false;
        }
        return isSameActiveSession(expected);
    }

    private static boolean isSameActiveSession(CapturedSession expected) {
        Account live = SessionContext.currentAccountForSession(expected.sessionId()).orElse(null);
        return live != null
                && live.userId() == expected.actor().userId()
                && live.role() == expected.actor().role()
                && Objects.equals(live.username(), expected.actor().username());
    }

    private static <T> FeeRateAnnouncementResult<T> sqlFailure(SQLException failure, String fallbackMessage) {
        if (isBusy(failure)) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.BUSY,
                    "Hệ thống đang bận xử lý dữ liệu. Vui lòng thử lại sau.");
        }
        return FeeRateAnnouncementResult.failure(FeeRateAnnouncementResult.Status.SYSTEM_ERROR, fallbackMessage);
    }

    static boolean isBusy(Throwable failure) {
        if (failure == null) {
            return false;
        }
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<Throwable> queue = new ArrayDeque<>();
        queue.add(failure);
        visited.add(failure);
        while (!queue.isEmpty()) {
            Throwable cursor = queue.removeFirst();
            if (cursor instanceof SQLException sql) {
                int code = sql.getErrorCode();
                if (code == 1205 || code == 1213) {
                    return true;
                }
                SQLException next = sql.getNextException();
                if (next != null && visited.add(next)) {
                    queue.add(next);
                }
            }
            Throwable cause = cursor.getCause();
            if (cause != null && visited.add(cause)) {
                queue.add(cause);
            }
            for (Throwable suppressed : cursor.getSuppressed()) {
                if (suppressed != null && visited.add(suppressed)) {
                    queue.add(suppressed);
                }
            }
        }
        return false;
    }
}
