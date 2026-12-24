package com.bluemoon.dao;

import com.bluemoon.models.HouseholdProfile;
import java.sql.SQLException;
import java.util.List;

/** All-or-nothing bulk persistence contract for household Excel import. */
public interface HouseholdBulkRepository {
    /** Inserts all profiles (and their audit rows) in a single atomic transaction. */
    void insertAll(List<HouseholdProfile> profiles) throws SQLException, DuplicateRecordException;
}
