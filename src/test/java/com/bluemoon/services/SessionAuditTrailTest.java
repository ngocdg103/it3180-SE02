package com.bluemoon.services;

import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.Role;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SessionAuditTrailTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T03:00:00Z"), ZoneOffset.UTC);
    private static final Account ADMIN = new Account(7, "admin01", "Quản Trị", Role.ADMIN);

    @Test void ac06SecretsDroppedCccdMaskedNameAndBirthShortened() {
        var raw = new LinkedHashMap<String, Object>();
        raw.put("password", "hunter2");
        raw.put("password_hash", "$2a$10$abc");
        raw.put("token", "t");
        raw.put("credential", "c");
        raw.put("ghi_chu", "free text with PII");
        raw.put("so_cccd", "001099012345");
        raw.put("ho_ten", "Nguyễn Văn An");
        raw.put("ngay_sinh", LocalDate.of(1990, 5, 17));
        raw.put("ma_ho", "HK-01");
        raw.put("trang_thai", null);
        var original = new LinkedHashMap<>(raw);
        var safe = SessionAuditTrail.redact(raw);
        assertEquals(Map.of("so_cccd", "*********345", "ho_ten", "N.V.A.", "nam_sinh", "1990", "ma_ho", "HK-01"), safe);
        assertEquals(original, raw, "redaction must not modify the caller's business data");
        var json = SessionAuditTrail.json(safe);
        for (var leak : new String[] {"hunter2", "$2a$", "Nguyễn", "1990-05-17", "001099012345", "PII"}) {
            assertFalse(json.contains(leak), leak);
        }
    }

    @Test void jsonEscapesQuotesBackslashAndControlCharacters() {
        var nl = String.valueOf((char) 10);
        assertEquals("{\"ma_ho\":\"a\\\"b\\\\c\\u000a\"}", SessionAuditTrail.json(Map.of("ma_ho", "a\"b\\c" + nl)));
        assertNull(SessionAuditTrail.json(null));
        assertNull(SessionAuditTrail.redact(null));
    }

    @Test void ac01ActorAndTimeComeFromSessionAndClockNotFromCaller() throws SQLException {
        var trail = new SessionAuditTrail(() -> Optional.of(ADMIN), CLOCK);
        var entry = trail.entry(AuditAction.HOUSEHOLD_CREATE, "HK-01", AuditOutcome.SUCCESS, null,
                Map.of("ma_ho", "HK-01", "actor_username", "spoofed"));
        assertEquals(7, entry.actorUserId());
        assertEquals("admin01", entry.actorUsername());
        assertEquals(Role.ADMIN, entry.actorRole());
        assertEquals(CLOCK.instant(), entry.occurredAt());
        assertEquals("HOUSEHOLD", entry.objectType());
        assertEquals("{\"ma_ho\":\"HK-01\"}", entry.afterData());
    }

    @Test void noSessionFailsSoTheBusinessTransactionRollsBack() {
        var trail = new SessionAuditTrail(Optional::empty, CLOCK);
        assertThrows(SQLException.class, () -> trail.record(null, AuditAction.HOUSEHOLD_CREATE, "HK-01", null, Map.of()));
    }
}
