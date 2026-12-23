package com.bluemoon.services;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeRateAnnouncementResult.Status;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Package-scoped tests for RateAnnouncementFormatter (zero-rate guard + INITIAL marker defense)
 * and RateAnnouncementExportService linearized admission boundary, actor-bound audit attribution,
 * lock non-holding, temp-file cleanup, HTML escaping, and NOTICE_EXPORT stored-procedure compatibility.
 */
class RateAnnouncementExportAndFormatterTest {
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC);
    private static final Account ADMIN = new Account(10L, "admin_orig", "Admin Gốc", Role.ADMIN);
    private static final Account REPLACEMENT_ACCOUNTANT = new Account(20L, "acc_new", "Kế Toán Mới", Role.ACCOUNTANT);
    private static final FeeRateAnnouncementView SAMPLE = new FeeRateAnnouncementView(
            101L, 501L, "PHI_QL", "Phí quản lý <script>alert(1)</script>",
            ChargeMethod.THEO_DIEN_TICH,
            new BigDecimal("7000.00"), new BigDecimal("8000.50"),
            LocalDate.of(2027, 1, 1),
            "Điều chỉnh giá 2027 & \"biểu phí\"",
            Instant.parse("2026-12-20T02:30:00Z"));

    @AfterEach
    void clear() {
        SessionContext.clear();
    }

    private static List<Path> listFiles(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.toList();
        }
    }

    private static void assertOriginalActor(List<AuditEntry> audits) {
        for (AuditEntry entry : audits) {
            assertEquals(ADMIN.userId(), entry.actorUserId(), "Audit actorUserId must remain original actor");
            assertEquals(ADMIN.username(), entry.actorUsername(), "Audit actorUsername must remain original actor");
            assertEquals(ADMIN.role(), entry.actorRole(), "Audit actorRole must remain original actor");
            assertEquals(AuditAction.NOTICE_EXPORT, entry.action());
            assertEquals("TB-DG-101", entry.objectId());
            assertTrue(entry.afterData().contains("\"pham_vi\":\"RATE_ANNOUNCEMENT\""));
            assertTrue(entry.afterData().contains("\"ma_thong_bao\":\"TB-DG-101\""));
            assertTrue(entry.afterData().contains("\"ma_loai_thu\":\"PHI_QL\""));
            assertTrue(entry.afterData().contains("\"ngay_ap_dung\":\"2027-01-01\""));
            assertTrue(entry.afterData().contains("\"request_id\":"));
            assertFalse(entry.afterData().contains("<script>"));
            assertFalse(entry.afterData().contains("Điều chỉnh giá"));
            assertFalse(entry.afterData().contains(".html"));
        }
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
    void initialSystemMarkerOnFirstRateNeverLeaksRawEnglishInitialToResidents() {
        var initial = new FeeRateAnnouncementView(
                201L, 601L, "PHI_NEW", "Phí mới",
                ChargeMethod.THEO_CAN_HO, null, new BigDecimal("100000"),
                LocalDate.of(2027, 1, 1), "INITIAL",
                Instant.parse("2026-12-23T01:00:00Z"));
        assertEquals(RateAnnouncementFormatter.INITIAL_PUBLIC_REASON_LABEL, RateAnnouncementFormatter.reasonLabel(initial));
        String preview = RateAnnouncementFormatter.previewText(initial, LocalDate.of(2026, 12, 23));
        String html = RateAnnouncementFormatter.html(initial, LocalDate.of(2026, 12, 23));
        assertTrue(preview.contains(RateAnnouncementFormatter.INITIAL_PUBLIC_REASON_LABEL));
        assertTrue(html.contains(RateAnnouncementFormatter.INITIAL_PUBLIC_REASON_LABEL));
        assertFalse(html.contains(">INITIAL<"));

        // Null/blank reason falls back cleanly to NO_REASON_LABEL
        var nullReason = new FeeRateAnnouncementView(
                202L, 602L, "PHI_NEW", "Phí mới",
                ChargeMethod.THEO_CAN_HO, null, new BigDecimal("100000"),
                LocalDate.of(2027, 1, 1), null,
                Instant.parse("2026-12-23T01:00:00Z"));
        assertEquals(RateAnnouncementFormatter.NO_REASON_LABEL, RateAnnouncementFormatter.reasonLabel(nullReason));
    }

    @Test
    void logoutOrReplacementBeforeStartedEmitsZeroAuditsAndZeroFiles(@TempDir Path dir) throws Exception {
        AuthorizationService auth = new RoleBasedAuthorizationService(null);

        SessionContext.setCurrentUser(ADMIN);
        var audits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterLogout = new RateAnnouncementExportService(
                auth, audits::add, new SessionAuditTrail(), FIXED_CLOCK,
                SessionContext::clear, () -> { }, () -> { }, () -> { });
        Path t1 = dir.resolve("before-started-logout.html");
        assertEquals(Status.DENIED, exporterLogout.export(SAMPLE, t1).status());
        assertFalse(Files.exists(t1));
        assertTrue(audits.isEmpty());
        assertTrue(listFiles(dir).isEmpty());

        SessionContext.setCurrentUser(ADMIN);
        var exporterReplace = new RateAnnouncementExportService(
                auth, audits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> SessionContext.setCurrentUser(REPLACEMENT_ACCOUNTANT), () -> { }, () -> { }, () -> { });
        Path t2 = dir.resolve("before-started-replace.html");
        assertEquals(Status.DENIED, exporterReplace.export(SAMPLE, t2).status());
        assertFalse(Files.exists(t2));
        assertTrue(audits.isEmpty());
        assertTrue(listFiles(dir).isEmpty());
    }

    @Test
    void invalidationBeforeAdmissionPublishesNoFileCleansTempAndAttributesFailedToOriginalActor(@TempDir Path dir) throws Exception {
        AuthorizationService auth = new RoleBasedAuthorizationService(null);

        // Logout between temp staging and admission boundary
        SessionContext.setCurrentUser(ADMIN);
        var logoutAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterLogout = new RateAnnouncementExportService(
                auth, logoutAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> { }, SessionContext::clear, () -> { }, () -> { });
        Path target1 = dir.resolve("logout-before-admission.html");
        var res1 = exporterLogout.export(SAMPLE, target1);
        assertEquals(Status.DENIED, res1.status());
        assertFalse(Files.exists(target1));
        assertTrue(listFiles(dir).isEmpty(), "Temporary file must be cleaned up on denied admission");
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.FAILED),
                logoutAudits.stream().map(AuditEntry::outcome).toList());
        assertTrue(logoutAudits.get(1).afterData().contains("\"loi\":\"SESSION_INVALIDATED\""));
        assertOriginalActor(logoutAudits);

        // Session replacement (ADMIN -> ACCOUNTANT) before admission boundary
        SessionContext.setCurrentUser(ADMIN);
        var replaceAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterReplace = new RateAnnouncementExportService(
                auth, replaceAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> { }, () -> SessionContext.setCurrentUser(REPLACEMENT_ACCOUNTANT), () -> { }, () -> { });
        Path target2 = dir.resolve("replace-before-admission.html");
        var res2 = exporterReplace.export(SAMPLE, target2);
        assertEquals(Status.DENIED, res2.status());
        assertFalse(Files.exists(target2));
        assertTrue(listFiles(dir).isEmpty(), "Temporary file must be cleaned up on replacement before admission");
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.FAILED),
                replaceAudits.stream().map(AuditEntry::outcome).toList());
        assertTrue(replaceAudits.get(1).afterData().contains("\"loi\":\"SESSION_INVALIDATED\""));
        assertOriginalActor(replaceAudits);
    }

    @Test
    void logoutOrReplacementAfterAdmissionCompletesTruthfullyAndAttributesSuccessToOriginalActor(@TempDir Path dir) throws Exception {
        AuthorizationService auth = new RoleBasedAuthorizationService(null);

        // 1. Logout AFTER admission, BEFORE atomic move
        SessionContext.setCurrentUser(ADMIN);
        var logoutAfterAdmitAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterLogoutAfterAdmit = new RateAnnouncementExportService(
                auth, logoutAfterAdmitAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> { }, () -> { }, SessionContext::clear, () -> { });
        Path target1 = dir.resolve("admitted-logout-before-move.html");
        var res1 = exporterLogoutAfterAdmit.export(SAMPLE, target1);
        assertEquals(Status.SUCCESS, res1.status());
        assertEquals(target1, res1.data().orElseThrow());
        assertTrue(Files.exists(target1));
        assertTrue(res1.message().contains("Tệp đã được xuất ra"));
        assertFalse(res1.message().contains("Chưa tạo tệp"));
        String html = Files.readString(target1, StandardCharsets.UTF_8);
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertFalse(html.contains("<script>"));
        assertEquals(List.of(target1), listFiles(dir), "No leftover temp files");
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS),
                logoutAfterAdmitAudits.stream().map(AuditEntry::outcome).toList());
        assertOriginalActor(logoutAfterAdmitAudits);

        // 2. Replacement AFTER admission, BEFORE atomic move
        SessionContext.setCurrentUser(ADMIN);
        var replaceBeforeMoveAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterReplaceBeforeMove = new RateAnnouncementExportService(
                auth, replaceBeforeMoveAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> { }, () -> { }, () -> SessionContext.setCurrentUser(REPLACEMENT_ACCOUNTANT), () -> { });
        Path target2 = dir.resolve("admitted-replace-before-move.html");
        var res2 = exporterReplaceBeforeMove.export(SAMPLE, target2);
        assertEquals(Status.SUCCESS, res2.status());
        assertTrue(Files.exists(target2));
        assertTrue(res2.message().contains("Tệp đã được xuất ra"));
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS),
                replaceBeforeMoveAudits.stream().map(AuditEntry::outcome).toList());
        assertOriginalActor(replaceBeforeMoveAudits);

        // 3. Replacement AFTER atomic move, BEFORE SUCCESS audit
        SessionContext.setCurrentUser(ADMIN);
        var replaceAfterMoveAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterReplaceAfterMove = new RateAnnouncementExportService(
                auth, replaceAfterMoveAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> { }, () -> { }, () -> { }, () -> SessionContext.setCurrentUser(REPLACEMENT_ACCOUNTANT));
        Path target3 = dir.resolve("admitted-replace-after-move.html");
        var res3 = exporterReplaceAfterMove.export(SAMPLE, target3);
        assertEquals(Status.SUCCESS, res3.status());
        assertTrue(Files.exists(target3));
        assertTrue(res3.message().contains("Tệp đã được xuất ra"));
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS),
                replaceAfterMoveAudits.stream().map(AuditEntry::outcome).toList());
        assertOriginalActor(replaceAfterMoveAudits);
    }

    @Test
    void postPublishAuditFailureAndIoFailureAttributeToOriginalActorAndNeverLeakTemp(@TempDir Path dir) throws Exception {
        AuthorizationService auth = new RoleBasedAuthorizationService(null);

        // SUCCESS audit failure after file publish reports that file WAS written.
        SessionContext.setCurrentUser(ADMIN);
        var postAuditCalls = new CopyOnWriteArrayList<AuditOutcome>();
        var failOnSuccess = new RateAnnouncementExportService(
                auth,
                entry -> {
                    postAuditCalls.add(entry.outcome());
                    if (entry.outcome() == AuditOutcome.SUCCESS) {
                        throw new SQLException("audit down");
                    }
                },
                new SessionAuditTrail(), FIXED_CLOCK);
        Path target = dir.resolve("audit-fail-after-write.html");
        var res = failOnSuccess.export(SAMPLE, target);
        assertEquals(Status.SYSTEM_ERROR, res.status());
        assertEquals(RateAnnouncementExportService.MSG_RESULT, res.message());
        assertTrue(Files.exists(target));
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS), postAuditCalls);

        // I/O failure when target is a non-empty directory cleans temp and logs FAILED for original actor even after logout.
        Path badTarget = dir.resolve("occupied-dir");
        Files.createDirectories(badTarget);
        Files.writeString(badTarget.resolve("keep.txt"), "x", StandardCharsets.UTF_8);
        var ioAudits = new CopyOnWriteArrayList<AuditEntry>();
        var exporterIo = new RateAnnouncementExportService(
                auth, ioAudits::add, new SessionAuditTrail(), FIXED_CLOCK,
                () -> { }, () -> { }, SessionContext::clear, () -> { });
        var ioRes = exporterIo.export(SAMPLE, badTarget);
        assertEquals(Status.SYSTEM_ERROR, ioRes.status());
        assertEquals(RateAnnouncementExportService.MSG_IO, ioRes.message());
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.FAILED),
                ioAudits.stream().map(AuditEntry::outcome).toList());
        assertTrue(ioAudits.get(1).afterData().contains("\"loi\":\"IO_ERROR\""));
        assertOriginalActor(ioAudits);
        assertTrue(listFiles(dir).stream().noneMatch(p -> p.getFileName().toString().startsWith(".rate-notice-")));
    }

    @Test
    void sessionContextLockIsNeverHeldDuringDiskOrAuditIo(@TempDir Path dir) throws Exception {
        AuthorizationService auth = new RoleBasedAuthorizationService(null);
        SessionContext.setCurrentUser(ADMIN);
        AtomicBoolean heldLock = new AtomicBoolean(false);
        Runnable check = () -> heldLock.compareAndSet(false, Thread.holdsLock(SessionContext.class));

        var exporter = new RateAnnouncementExportService(
                auth,
                entry -> check.run(),
                new SessionAuditTrail(), FIXED_CLOCK,
                check, check, check, check);
        Path target = dir.resolve("lock-check.html");
        var res = exporter.export(SAMPLE, target);
        assertEquals(Status.SUCCESS, res.status());
        assertFalse(heldLock.get(), "SessionContext.class lock must never be held during hooks or audit/disk I/O");
    }

    @Test
    void noticeExportAuditActionMatchesDesktopAuditStoredProcedureContract() throws Exception {
        String sql = Files.readString(Path.of("database/migrations/us019_desktop_audit.sql"), StandardCharsets.UTF_8);
        assertTrue(sql.contains("'NOTICE_EXPORT'"), "append_desktop_audit must allowlist NOTICE_EXPORT");
        assertTrue(sql.contains("'STARTED'") && sql.contains("'SUCCESS'") && sql.contains("'FAILED'"));
        assertTrue(SessionAuditTrail.PLAIN.containsAll(List.of(
                "request_id", "pham_vi", "ma_thong_bao", "ma_loai_thu", "ngay_ap_dung", "loi")));
    }
}
