package com.bluemoon.views;

import com.bluemoon.models.Gender;
import java.util.*;

/** UI-owned boundary for Dev-3 injection. Production implementation must authorize before data access. */
@FunctionalInterface
public interface ResidentStatisticsGateway {
    enum Status { THUONG_TRU, TAM_TRU, TAM_VANG, DA_CHUYEN_DI, DA_MAT }
    record Filter(String household, Integer floor, Status status, Gender gender) {
        public Filter {
            if (household != null && (household.isBlank() || household.length() > 20 || !household.equals(household.strip())))
                throw new IllegalArgumentException("Mã hộ tối đa 20 ký tự, không có khoảng trắng đầu/cuối.");
            if (floor != null && (floor < 1 || floor > 30))
                throw new IllegalArgumentException("Tầng phải từ 1 đến 30.");
        }
    }
    record Row(long residentId, String name, Gender gender, String household, String apartment, int floor, Status status) {
        public Row {
            if (residentId <= 0 || floor < 1 || floor > 30) throw new IllegalArgumentException("Invalid resident row");
            Objects.requireNonNull(name); Objects.requireNonNull(gender); Objects.requireNonNull(household);
            Objects.requireNonNull(apartment); Objects.requireNonNull(status);
        }
    }
    record Snapshot(List<Row> residents) {
        public Snapshot {
            residents = List.copyOf(residents);
            if (residents.stream().map(Row::residentId).distinct().count() != residents.size())
                throw new IllegalArgumentException("Duplicate resident identity");
        }
        public long count() { return residents.size(); }
    }
    enum Outcome { SUCCESS, VALIDATION_ERROR, INCOMPLETE_DATA, DENIED, SYSTEM_ERROR }
    record Result(Outcome outcome, Snapshot snapshot) {
        public Result {
            Objects.requireNonNull(outcome);
            if ((outcome == Outcome.SUCCESS) != (snapshot != null)) throw new IllegalArgumentException("Success requires complete snapshot only");
        }
    }
    /** One request/one immutable snapshot. No separate count/list calls. No fake production default. */
    Result summarize(Filter filter);
}
