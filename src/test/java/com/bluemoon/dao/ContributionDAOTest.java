package com.bluemoon.dao;

import com.bluemoon.models.*;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContributionDAOTest {
    private final LocalDate day = LocalDate.of(2026, 12, 9);
    Contribution contribution(String amount, String payer, String note) {
        return new Contribution(UUID.randomUUID(), "QUY_2026", "US010_HO", new BigDecimal(amount), day, payer, note);
    }
    @Test void moneyIsExactWholeVndWithExplicitStorageCapacity() {
        for (String amount : new String[]{"0", "-1", "0.1", "10000000000000000000"})
            assertThrows(IllegalArgumentException.class, () -> contribution(amount, "A", null));
        assertEquals(new BigDecimal("9999999999999999999"), contribution("9999999999999999999", "A", null).amount());
        assertEquals(new BigDecimal("1"), contribution("1.00", "A", null).amount());
    }
    @Test void campaignFieldBoundaries() {
        new ContributionCampaign("A".repeat(20), "N".repeat(100), day, day);
        for (String code : new String[]{"", "a b", "é", "A".repeat(21)})
            assertThrows(IllegalArgumentException.class, () -> new ContributionCampaign(code, "Name", day, day));
        for (String name : new String[]{"", "  ", "N".repeat(101)})
            assertThrows(IllegalArgumentException.class, () -> new ContributionCampaign("A", name, day, day));
        assertThrows(IllegalArgumentException.class, () -> new ContributionCampaign("A", "Name", day, day.minusDays(1)));
        assertThrows(IllegalArgumentException.class, () -> new ContributionCampaign("A", "Name", null, day));
    }
    @Test void payerNoteAndRequiredReferenceBoundaries() {
        contribution("1", "A".repeat(100), "N".repeat(255));
        for (String payer : new String[]{"", " ", "A".repeat(101)})
            assertThrows(IllegalArgumentException.class, () -> contribution("1", payer, null));
        assertThrows(IllegalArgumentException.class, () -> contribution("1", "A", "N".repeat(256)));
        assertThrows(IllegalArgumentException.class, () -> new Contribution(null, "A", "H", BigDecimal.ONE, day, "A", null));
        assertThrows(IllegalArgumentException.class, () -> new Contribution(UUID.randomUUID(), "A", " ", BigDecimal.ONE, day, "A", null));
    }
    @Test void refusesAutocommitAndWrongIsolationBeforeAnySqlOrAudit() {
        for (boolean autoCommit : new boolean[]{true, false}) {
            Connection c = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Connection.class}, (p, m, a) -> {
                if (m.getName().equals("getAutoCommit")) return autoCommit;
                if (m.getName().equals("getTransactionIsolation")) return Connection.TRANSACTION_REPEATABLE_READ;
                throw new AssertionError("Unexpected JDBC call: " + m.getName());
            });
            var dao = new ContributionDAO((connection, action, id, before, after) -> fail("Unexpected audit"));
            assertThrows(SQLException.class, () -> dao.createCampaign(c, new ContributionCampaign("A", "Name", day, day)));
            assertThrows(SQLException.class, () -> dao.record(c, contribution("1", "A", null)));
        }
    }
}
