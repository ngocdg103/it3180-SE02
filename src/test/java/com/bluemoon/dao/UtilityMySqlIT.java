package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityStatus;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Executable US-023 MySQL 8.0.46 / 8.4.0 integration test for disposable *_test schemas only.
 * Opt-in via BLUEMOON_MYSQL_TEST=1 and BLUEMOON_US023_IT_ISOLATED=1.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
@EnabledIfEnvironmentVariable(named = "BLUEMOON_US023_IT_ISOLATED", matches = "1")
class UtilityMySqlIT {
    private static DatabaseConnection connections;
    private static UtilityDAO dao;

    @BeforeAll
    static void setup() throws Exception {
        connections = new DatabaseConnection(DatabaseConfig.load());
        try (var c = connections.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Use a dedicated *_test schema");
            assertEquals(8, c.getMetaData().getDatabaseMajorVersion(), "MySQL 8.x required");
        }
        dao = new UtilityDAO(connections);
    }

    @Test
    void utf8mb4_0900_binPreservesCaseAndLeadingZerosAndImmutableReplayReconstructsOriginalUnpaid() throws Exception {
        Instant now = Instant.parse("2027-01-15T10:00:00Z");
        UUID reqA = UUID.randomUUID();
        UUID reqB = UUID.randomUUID();
        String inv1 = "000Ab-" + UUID.randomUUID().toString().substring(0, 6);
        String inv2 = inv1.toLowerCase();

        UtilityObligationView created = dao.inTransaction(tx -> {
            assertTrue(tx.claimOrLoadRequest(reqA, "RECORD_OBLIGATION", 2L, 1, "a".repeat(64)).isEmpty());
            var row = tx.insertObligation(UtilityProvider.PWR_DEMO, inv1, "H-DEMO", "P0001", "2027-01",
                    new BigDecimal("250000.00"), 2L, now);
            tx.completeRequest(reqA, row.obligationId(), null, UtilityStatus.UNPAID, 0L);
            return row;
        }, () -> true);
        assertEquals(UtilityStatus.UNPAID, created.status());

        // Case-only difference is distinct under utf8mb4_0900_bin
        UtilityObligationView distinctCase = dao.inTransaction(tx -> {
            UUID reqCase = UUID.randomUUID();
            assertTrue(tx.claimOrLoadRequest(reqCase, "RECORD_OBLIGATION", 2L, 1, "c".repeat(64)).isEmpty());
            var row = tx.insertObligation(UtilityProvider.PWR_DEMO, inv2, "H-DEMO", "P0001", "2027-01",
                    new BigDecimal("250000.00"), 2L, now);
            tx.completeRequest(reqCase, row.obligationId(), null, UtilityStatus.UNPAID, 0L);
            return row;
        }, () -> true);
        assertNotEquals(created.obligationId(), distinctCase.obligationId());

        // UUID B confirms full payment -> PAID/v1
        UtilityObligationView paid = dao.inTransaction(tx -> {
            assertTrue(tx.claimOrLoadRequest(reqB, "CONFIRM_FULL", 2L, 1, "b".repeat(64)).isEmpty());
            var row = tx.insertFullConfirmation(created.obligationId(), 0L, new BigDecimal("250000.00"), 2L, now);
            tx.completeRequest(reqB, row.obligationId(), row.fullConfirmation().orElseThrow().confirmationId(),
                    UtilityStatus.PAID, 1L);
            return row;
        }, () -> true);
        assertEquals(UtilityStatus.PAID, paid.status());

        // Replay UUID A MUST reconstruct original UNPAID/v0 even after UUID B confirmed PAID/v1
        UtilityObligationView replayedA = dao.inTransaction(tx -> {
            var receipt = tx.claimOrLoadRequest(reqA, "RECORD_OBLIGATION", 2L, 1, "a".repeat(64)).orElseThrow();
            return tx.loadImmutableResult(receipt);
        }, () -> true);
        assertEquals(UtilityStatus.UNPAID, replayedA.status());
        assertEquals(0L, replayedA.version());
        assertTrue(replayedA.fullConfirmation().isEmpty());

        // Protective trigger rejects direct UPDATE of immutable entry_apartment_code
        assertThrows(SQLException.class, () -> dao.inTransaction(tx -> {
            try (var s = tx.connection().prepareStatement(
                    "UPDATE utility_obligations SET entry_apartment_code = 'P9999' WHERE obligation_id = ?")) {
                s.setLong(1, created.obligationId());
                s.executeUpdate();
            }
            return null;
        }, () -> true));
    }
}
