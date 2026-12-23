package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.FeeRateAnnouncementDAO;
import com.bluemoon.dao.FeeRateAnnouncementRepository;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Default RBAC- and session-enforced implementation of {@link FeeRateAnnouncementService}.
 *
 * <p>Returns {@link FeeRateAnnouncementResult.Status#DENIED} when unauthenticated or lacking
 * {@link Permission#RATE_ANNOUNCEMENT_VIEW}, and re-verifies session validity after repository I/O.
 */
public final class FeeRateAnnouncementServiceImpl implements FeeRateAnnouncementService {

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
        if (!hasViewPermission()) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.DENIED,
                    "Khong co quyen xem thong bao thay doi don gia.");
        }
        try {
            List<FeeRateAnnouncementView> items = repository.listAll();
            if (!hasViewPermission()) {
                return FeeRateAnnouncementResult.failure(
                        FeeRateAnnouncementResult.Status.DENIED,
                        "Phien dang nhap khong con hieu luc.");
            }
            return FeeRateAnnouncementResult.success(items == null ? List.of() : List.copyOf(items));
        } catch (SQLException | RuntimeException e) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.SYSTEM_ERROR,
                    "Loi he thong khi tai danh sach thong bao don gia.");
        }
    }

    @Override
    public FeeRateAnnouncementResult<FeeRateAnnouncementView> getAnnouncement(long announcementId) {
        if (!hasViewPermission()) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.DENIED,
                    "Khong co quyen xem thong bao thay doi don gia.");
        }
        if (announcementId <= 0) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.VALIDATION_ERROR,
                    "Ma thong bao khong hop le.");
        }
        try {
            Optional<FeeRateAnnouncementView> found = repository.findById(announcementId);
            if (!hasViewPermission()) {
                return FeeRateAnnouncementResult.failure(
                        FeeRateAnnouncementResult.Status.DENIED,
                        "Phien dang nhap khong con hieu luc.");
            }
            return found
                    .map(FeeRateAnnouncementResult::success)
                    .orElseGet(() -> FeeRateAnnouncementResult.failure(
                            FeeRateAnnouncementResult.Status.NOT_FOUND,
                            "Khong tim thay thong bao don gia."));
        } catch (SQLException | RuntimeException e) {
            return FeeRateAnnouncementResult.failure(
                    FeeRateAnnouncementResult.Status.SYSTEM_ERROR,
                    "Loi he thong khi tai chi tiet thong bao don gia.");
        }
    }

    private boolean hasViewPermission() {
        if (SessionContext.getCurrentUser().isEmpty()) {
            return false;
        }
        try {
            authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_VIEW);
            return true;
        } catch (AccessDeniedException e) {
            return false;
        }
    }
}
