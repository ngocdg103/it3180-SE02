package com.bluemoon.dao;

import com.bluemoon.models.FeeRateAnnouncementView;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/** CR-024 / US-024 read-only repository port for building-wide fee rate announcements. */
public interface FeeRateAnnouncementRepository {
    /** Deterministic order: effectiveDate DESC, publishedAt DESC, announcementId DESC. */
    List<FeeRateAnnouncementView> listAll() throws SQLException;

    Optional<FeeRateAnnouncementView> findById(long announcementId) throws SQLException;
}
