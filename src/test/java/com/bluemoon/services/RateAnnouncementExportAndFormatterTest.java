package com.bluemoon.services;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeRateAnnouncementResult.Status;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Package-scoped tests for RateAnnouncementFormatter zero-rate guard and RateAnnouncementExportService session binding. */
class RateAnnouncementExportAndFormatterTest {
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC);
    private static final FeeRateAnnouncementView SAMPLE = new FeeRateAnnouncementView(
            101L, 501L, "PHI_QL", "Phí quản lý chung cư",
            ChargeMethod.THEO_DIEN_TICH,
            new BigDecimal("7000.00"), new BigDecimal("8000.50"),
            LocalDate.of(2027, 1, 1),
            "Điều chỉnh giá 2027",
            Instant.parse("2026-12-20T02:30:00Z"));

    @AfterEach
    void clear() {
        FeeCategorySessionFixture.use(null);
    }

    @Test
    void zeroOrNegativePreviousRateNeverDividesByZeroAndExactPrecisionIsPreserved() {
        assertEquals(RateAnnouncementFormatter.INVALID_OLD_RATE_DIFF_LABEL,
                RateAnnouncementFormatter.formatDifference(BigDecimal.ZERO, new BigDecimal("7000"), ChargeMethod.THEO_DIEN_TICH));
        assertEquals(RateAnnouncementFormatter.INVALID_OLD_RATE_DIFF_LABEL,
                RateAnnouncementFormatter.formatDifference(new BigDecimal("-5"), new BigDecimal("7000"), ChargeMethod.THEO_DIEN_TICH));
        assertEquals("7.000,125 VNĐ", RateAnnouncementFormatter.formatRate(new BigDecimal("7000.125")));
        assertEquals("7.000 VNĐ", RateAnnouncementFormatter.formatRate(new BigDecimal("7000.00")));
        assertEquals("7.000,50 VNĐ", RateAnnouncementFormatter.formatRate(new BigDecimal("7000.5")));
    }

    @Test
    void exportSessionInvalidationBeforeWriteAndReplacementAfterWriteFailClosed(@TempDir Path dir) {
        AuthorizationService auth = new RoleBasedAuthorizationService(null);

        // 1. Logout between STARTED audit and disk write => no file created, Status.DENIED
        FeeCategorySessionFixture.use(Role.ADMIN);
        var beforeAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterBefore = new RateAnnouncementExportService(
                auth, beforeAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> FeeCategorySessionFixture.use(null), () -> { });
        Path target1 = dir.resolve("should-not-exist.html");
        var res1 = exporterBefore.export(SAMPLE, target1);
        assertEquals(Status.DENIED, res1.status());
        assertFalse(Files.exists(target1));
        assertEquals(List.of(AuditOutcome.STARTED), beforeAudits.stream().map(AuditEntry::outcome).toList());
        assertEquals(AuditAction.NOTICE_EXPORT, beforeAudits.get(0).action());

        // 2. Role/session replacement between STARTED and disk write => no file created, Status.DENIED
        FeeCategorySessionFixture.use(Role.ADMIN);
        var replaceBeforeAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterReplaceBefore = new RateAnnouncementExportService(
                auth, replaceBeforeAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> FeeCategorySessionFixture.use(Role.ACCOUNTANT), () -> { });
        Path target2 = dir.resolve("replaced-before-write.html");
        var res2 = exporterReplaceBefore.export(SAMPLE, target2);
        assertEquals(Status.DENIED, res2.status());
        assertFalse(Files.exists(target2));
        assertEquals(List.of(AuditOutcome.STARTED), replaceBeforeAudits.stream().map(AuditEntry::outcome).toList());

        // 3. Session replacement during/after disk write => no SUCCESS stamped under new actor, Status.SYSTEM_ERROR
        FeeCategorySessionFixture.use(Role.ADMIN);
        var afterAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterAfter = new RateAnnouncementExportService(
                auth, afterAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> { }, () -> FeeCategorySessionFixture.use(Role.ACCOUNTANT));
        Path target3 = dir.resolve("replaced-after-write.html");
        var res3 = exporterAfter.export(SAMPLE, target3);
        assertEquals(Status.SYSTEM_ERROR, res3.status());
        assertTrue(Files.exists(target3));
        assertEquals(List.of(AuditOutcome.STARTED), afterAudits.stream().map(AuditEntry::outcome).toList());
    }
}
