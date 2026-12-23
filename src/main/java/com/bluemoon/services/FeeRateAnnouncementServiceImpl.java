package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.FeeRateAnnouncementDAO;
import com.bluemoon.dao.FeeRateAnnouncementRepository;
import com.bluemoon.models.FeeRateAnnouncementResult;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Default RBAC- and session-enforced implementation of {@link FeeRateAnnouncementService}.
 *
 * <p>Propagates {@link AccessDeniedException} when unauthenticated or lacking
 * {@link Permission#RATE_ANNOUNCEMENT_VIEW}, matching {@link FeeRateService}.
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
        authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_VIEW);
        try {
            List<FeeRateAnnouncementView> items = repository.listAll();
            authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_VIEW);
            return FeeRateAnnouncementResult.success(items == null ? List.of() : List.copyOf(items));
        } catch (AccessDeniedException e) {
            throw e;
        } catch (SQLException | RuntimeException e) {
            return FeeRateAnnouncementResult.failure(FeeRateAnnouncementResult.Status.SYSTEM_ERROR);
        }
    }

    @Override
    public FeeRateAnnouncementResult<FeeRateAnnouncementView> getAnnouncement(long announcementId) {
        authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_VIEW);
        if (announcementId <= 0) {
            return FeeRateAnnouncementResult.failure(FeeRateAnnouncementResult.Status.VALIDATION_ERROR);
        }
        try {
            Optional<FeeRateAnnouncementView> found = repository.findById(announcementId);
            authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_VIEW);
            return found
                    .map(FeeRateAnnouncementResult::success)
                    .orElseGet(() -> FeeRateAnnouncementResult.failure(FeeRateAnnouncementResult.Status.NOT_FOUND));
        } catch (AccessDeniedException e) {
            throw e;
        } catch (SQLException | RuntimeException e) {
            return FeeRateAnnouncementResult.failure(FeeRateAnnouncementResult.Status.SYSTEM_ERROR);
        }
    }
}
