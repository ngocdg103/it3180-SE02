package com.bluemoon.dao;

import java.sql.SQLException;

/** US-023 transactional callback executed inside {@link UtilityRepository#inTransaction}. */
@FunctionalInterface
public interface UtilityTxWork<T> {
    T execute(UtilityTx tx) throws SQLException;
}
