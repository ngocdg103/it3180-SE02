package com.bluemoon.services;

import com.bluemoon.models.FeeRateAnnouncementView;
import java.util.List;

/**
 * Canonical CR-024 / US-024 shared read contract for building-wide fee-rate announcements.
 * Production implementation and persistence are owned by Dev-1.
 */
public interface FeeRateAnnouncementService {
    /** Returns building-wide fee-rate announcements visible to the authenticated principal. */
    FeeRateAnnouncementResult<List<FeeRateAnnouncementView>> listAnnouncements();

    /** Returns one announcement by identifier. */
    FeeRateAnnouncementResult<FeeRateAnnouncementView> getAnnouncement(long announcementId);
}
