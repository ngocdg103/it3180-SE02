package com.bluemoon.dao;

import static org.junit.jupiter.api.Assertions.*;
import com.bluemoon.dao.ResidentStatisticsRepository.*;
import com.bluemoon.models.Gender;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ResidentStatisticsDAOTest {
    private final Filter defaults = new Filter(null, null, null, null);
    private Row row(long id) { return new Row(id, "Same name", Gender.NAM, "HK1", "P0101", 1, null); }

    @Test void defaultCountsOnlyPresentAndExplicitStatusIncludesOthers() throws Exception {
        var rows = List.of(row(1), row(2), row(3), row(4), row(5));
        var statuses = Map.of(1L, Status.THUONG_TRU, 2L, Status.TAM_TRU, 3L, Status.TAM_VANG,
                4L, Status.DA_CHUYEN_DI, 5L, Status.DA_MAT);
        var result = ResidentStatisticsDAO.aggregate(rows, statuses, defaults);
        assertEquals(2, result.count());
        assertEquals(List.of(1L, 2L), result.residents().stream().map(Row::residentId).toList());
        for (var status : Status.values()) {
            assertEquals(1, ResidentStatisticsDAO.aggregate(rows, statuses,
                    new Filter("HK1", 1, status, Gender.NAM)).count());
        }
        assertThrows(UnsupportedOperationException.class, () -> result.residents().clear());
    }

    @Test void conjunctionEmptyAndBoundaries() throws Exception {
        var rows = List.of(row(1));
        var statuses = Map.of(1L, Status.TAM_TRU);
        for (var filter : List.of(new Filter("Other", null, null, null),
                new Filter(null, 30, null, null), new Filter(null, null, null, Gender.NU))) {
            assertEquals(0, ResidentStatisticsDAO.aggregate(rows, statuses, filter).count());
        }
        assertEquals(0, ResidentStatisticsDAO.aggregate(List.of(), Map.of(), defaults).count());
        assertDoesNotThrow(() -> new Filter(null, 1, null, null));
        assertDoesNotThrow(() -> new Filter(null, 30, null, null));
        for (int floor : new int[]{0,31}) {
            assertThrows(IllegalArgumentException.class, () -> new Filter(null, floor, null, null));
        }
        for (var household : List.of("", " ", " HK1", "X".repeat(21))) {
            assertThrows(IllegalArgumentException.class, () -> new Filter(household, null, null, null));
        }
    }

    @Test void missingNullAndDuplicateCannotProduceFalseTotalsEvenWhenFilteredOut() {
        assertThrows(IncompleteResidenceDataException.class,
                () -> ResidentStatisticsDAO.aggregate(List.of(row(1)), Map.of(), new Filter("Other", null, null, null)));
        assertThrows(IncompleteResidenceDataException.class,
                () -> ResidentStatisticsDAO.aggregate(List.of(row(1)), null, defaults));
        assertThrows(IncompleteResidenceDataException.class,
                () -> ResidentStatisticsDAO.aggregate(List.of(row(1), row(1)), Map.of(1L, Status.TAM_TRU), defaults));
    }
}
