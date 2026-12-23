package com.bluemoon.services;

import com.bluemoon.models.FeeRateAnnouncementResult;
import com.bluemoon.models.FeeRateAnnouncementView;
import java.util.List;

/** CR-024 / US-024 shared service contract for resident & staff fee-rate announcement viewing. */
public interface FeeRateAnnouncementService {
    FeeRateAnnouncementResult<List<FeeRateAnnouncementView>> listAnnouncements();

    FeeRateAnnouncementResult<FeeRateAnnouncementView> getAnnouncement(long announcementId);
}
