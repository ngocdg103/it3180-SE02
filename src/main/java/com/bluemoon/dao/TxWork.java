package com.bluemoon.dao;

import java.sql.SQLException;

/** US-022 transactional callback executed inside {@link VehicleRepository#inTransaction}. */
@FunctionalInterface
public interface TxWork<T> {
    T execute(VehicleTx tx) throws SQLException;
}
