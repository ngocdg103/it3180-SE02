package com.bluemoon.dao;

import com.bluemoon.models.UtilityFilter;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityPage;
import java.sql.SQLException;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** US-023 repository port implemented by Dev-1 {@code UtilityDAO} and consumed by Dev-2 {@code UtilityServiceImpl}. */
public interface UtilityRepository {
    <T> T inTransaction(UtilityTxWork<T> work, BooleanSupplier admitCommit) throws SQLException;
    UtilityPage<UtilityObligationView> search(UtilityFilter filter) throws SQLException;
    Optional<UtilityObligationView> findById(long obligationId) throws SQLException;
}
