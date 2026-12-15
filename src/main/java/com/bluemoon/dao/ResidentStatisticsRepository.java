package com.bluemoon.dao;

import com.bluemoon.models.Gender;
import java.sql.SQLException;
import java.util.List;

/** US-015 current snapshot only. Service must authorize staff before calling. */
public interface ResidentStatisticsRepository {
    enum Status { THUONG_TRU, TAM_TRU, TAM_VANG, DA_CHUYEN_DI, DA_MAT }

    /** Null means no filter; null status means THUONG_TRU/TAM_TRU. */
    record Filter(String household, Integer floor, Status status, Gender gender) {
        public Filter {
            if (household != null && (household.isBlank() || household.length() > 20
                    || !household.equals(household.strip()))) {
                throw new IllegalArgumentException("Invalid household filter");
            }
            if (floor != null && (floor < 1 || floor > 30)) {
                throw new IllegalArgumentException("Floor must be between 1 and 30");
            }
        }
    }

    record Row(long residentId, String name, Gender gender, String household,
               String apartment, int floor, Status status) { }

    record Snapshot(List<Row> residents) {
        public Snapshot { residents = List.copyOf(residents); }
        public long count() { return residents.size(); }
    }

    /** A single call supplies both count and list; separate calls are different snapshots. */
    Snapshot summarize(Filter filter) throws SQLException, IncompleteResidenceDataException;
}
