package com.bluemoon.services;

import com.bluemoon.dao.FinanceReportRepository.PeriodSnapshot;
import java.util.List;
import java.util.Objects;

/** US-016 read-only Service boundary; reuses Dev-2's ACKed immutable financial projection. */
public interface FinanceReportService {
    enum Outcome { SUCCESS, VALIDATION_ERROR, DENIED, NOT_FOUND, INCOMPLETE_DATA, BUSY, SYSTEM_ERROR }
    record Result(Outcome outcome, PeriodSnapshot report) {
        public Result {
            Objects.requireNonNull(outcome);
            if ((outcome == Outcome.SUCCESS) != (report != null))
                throw new IllegalArgumentException("Only success carries a report");
        }
    }
    record PeriodsResult(Outcome outcome, List<String> periods) {
        public PeriodsResult {
            Objects.requireNonNull(outcome);
            if ((outcome == Outcome.SUCCESS) != (periods != null))
                throw new IllegalArgumentException("Only success carries periods");
            if (periods != null) periods = List.copyOf(periods);
        }
    }
    /** Required strict YYYY-MM (1000..9999); never trim, normalize or default to latest. */
    Result summarizePeriod(String kyThu);
    /** Guarded real issued-period choices; empty success is distinct from unavailable source. */
    PeriodsResult listIssuedPeriods();
}
