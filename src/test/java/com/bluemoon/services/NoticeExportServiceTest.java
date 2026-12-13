package com.bluemoon.services;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.ChargeLine;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.NoticeSlip;
import com.bluemoon.models.Role;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** US-019-S2-AC09 at the export boundary: audit order, failure policy, redaction, RBAC. No database. */
class NoticeExportServiceTest {
    static final String BANK = "Vietcombank STK 0011223344 - Nguyen Van Chu";
    private final List<AuditEntry> rows = new ArrayList<>();
    private Path target;
    /** Checked by the log when STARTED arrives: was the target file already touched? */
    private final List<Boolean> fileExistedAtStarted = new ArrayList<>();
    private AuditOutcome failOn;

    private final NoticeExportService service = new NoticeExportService(new RoleBasedAuthorizationService(null),
            entry -> {
                if (entry.outcome() == AuditOutcome.STARTED) { fileExistedAtStarted.add(Files.exists(target)); }
                if (entry.outcome() == failOn) { throw new SQLException("audit down at " + target); }
                rows.add(entry);
            }, new SessionAuditTrail());

    @AfterEach void logout() { FeeCategorySessionFixture.use(null); }

    static NoticeSlip slip(String apartment, String head) {
        var line = new ChargeLine("PHI_DV", "Phí dịch vụ", ChargeMethod.THEO_DIEN_TICH, new BigDecimal("80"),
                new BigDecimal("10000"), LocalDate.of(2026, 1, 1), new BigDecimal("800000"));
        return new NoticeSlip("TB-202611-" + apartment, "2026-11", apartment, head, new BigDecimal("80"), 4,
                List.of(line), new BigDecimal("800000"), LocalDate.of(2026, 12, 15), LocalDate.of(2026, 11, 15),
                apartment + " Dong phi thang 11/2026");
    }

    private static final List<NoticeSlip> ALL = List.of(slip("P1101", "Trần Thị Bình"), slip("P1204", "Lê Văn Cường"));

    private List<AuditOutcome> outcomes() { return rows.stream().map(AuditEntry::outcome).toList(); }

    @Test void exportOneWritesStartedBeforeTheFileAndSuccessAfter(@TempDir Path dir) throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("one.html");
        var result = service.export(List.of(ALL.get(1)), BANK, target, false);
        assertTrue(result.isSuccess());
        assertEquals(1, result.data().orElseThrow());
        assertEquals(List.of(false), fileExistedAtStarted, "STARTED is durable before the file exists");
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS), outcomes());
        for (var row : rows) {
            assertEquals(AuditAction.NOTICE_EXPORT, row.action());
            assertEquals("NOTICE", row.objectType());
            assertEquals("TB-202611-P1204", row.objectId());
            assertEquals("fee-test", row.actorUsername(), "actor from session");
            assertNull(row.beforeData());
            assertTrue(row.afterData().contains("\"pham_vi\":\"ONE\"") && row.afterData().contains("\"so_thong_bao\":\"1\"")
                    && row.afterData().contains("\"ma_thong_bao\":\"TB-202611-P1204\""), row.afterData());
        }
        assertEquals(rows.get(0).afterData(), rows.get(1).afterData(), "same request_id pairs intent and result");
        String html = Files.readString(target);
        assertTrue(html.contains("TB-202611-P1204") && !html.contains("TB-202611-P1101"));
        try (Stream<Path> files = Files.list(dir)) { assertEquals(1, files.count(), "no temp file left"); }
    }

    @Test void exportAllWritesEveryNoticeAndAuditsThePeriod(@TempDir Path dir) throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        target = dir.resolve("all.html");
        var result = service.export(ALL, BANK, target, true);
        assertEquals(2, result.data().orElseThrow());
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS), outcomes());
        assertEquals("2026-11", rows.get(1).objectId());
        assertTrue(rows.get(1).afterData().contains("\"pham_vi\":\"ALL\"") && rows.get(1).afterData().contains("\"so_thong_bao\":\"2\""));
        assertFalse(rows.get(1).afterData().contains("ma_thong_bao"));
        assertEquals(2, Files.readString(target).split("class=\"slip\"", -1).length - 1);
    }

    @Test void auditPayloadHasNoHtmlNamesBankOrPath(@TempDir Path dir) {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("Nguyen Van Chu - thong bao.html");
        service.export(ALL, BANK, target, true);
        for (var row : rows) {
            String payload = row.objectId() + row.afterData();
            for (String leak : List.of("<", "Trần", "Lê Văn", "Vietcombank", "0011223344", "Nguyen Van Chu", ".html",
                    dir.toString(), "800.000", "Phí dịch vụ")) {
                assertFalse(payload.contains(leak), "audit leaks " + leak + ": " + payload);
            }
        }
    }

    @Test void intentAuditFailureWritesNoFileAndKeepsAnExistingOne(@TempDir Path dir) throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("old.html");
        Files.writeString(target, "OLD");
        failOn = AuditOutcome.STARTED;
        var result = service.export(ALL, BANK, target, true);
        assertEquals(BillingResult.Status.SYSTEM_ERROR, result.status());
        assertEquals(NoticeExportService.MSG_INTENT, result.message());
        assertEquals("OLD", Files.readString(target), "not overwritten");
        assertTrue(rows.isEmpty());
        try (Stream<Path> files = Files.list(dir)) { assertEquals(1, files.count()); }
    }

    @Test void ioFailureIsAuditedAsFailedAndLeavesNoFile(@TempDir Path dir) {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("missing-folder").resolve("x.html");
        var result = service.export(ALL, BANK, target, true);
        assertEquals(NoticeExportService.MSG_IO, result.message());
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.FAILED), outcomes());
        assertTrue(rows.get(1).afterData().contains("\"loi\":\"IO_ERROR\""));
        assertFalse(rows.get(1).afterData().contains("missing-folder"), "no path or exception text in audit");
        assertFalse(Files.exists(target));
    }

    @Test void ioFailureOnAnExistingTargetDoesNotReplaceIt(@TempDir Path dir) throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("is-a-folder.html");
        Files.createDirectory(target);
        Files.writeString(target.resolve("keep.txt"), "KEEP");
        var result = service.export(ALL, BANK, target, true);
        assertFalse(result.isSuccess());
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.FAILED), outcomes());
        assertEquals("KEEP", Files.readString(target.resolve("keep.txt")));
        try (Stream<Path> files = Files.list(dir)) { assertEquals(1, files.count(), "temp file removed"); }
    }

    @Test void failedAuditAfterIoErrorStillReportsTheIoErrorAndLeavesOnlyStarted(@TempDir Path dir) {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("missing-folder").resolve("x.html");
        failOn = AuditOutcome.FAILED;
        var result = service.export(ALL, BANK, target, true);
        assertEquals(NoticeExportService.MSG_IO, result.message());
        assertEquals(List.of(AuditOutcome.STARTED), outcomes(), "STARTED without result: found by NoticeExportReconciliation");
        assertFalse(Files.exists(target));
    }

    @Test void resultAuditFailureIsNeverReportedAsSuccess(@TempDir Path dir) {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("x.html");
        failOn = AuditOutcome.SUCCESS;
        var result = service.export(ALL, BANK, target, true);
        assertEquals(BillingResult.Status.SYSTEM_ERROR, result.status());
        assertEquals(NoticeExportService.MSG_RESULT, result.message());
        assertFalse(result.message().contains(target.toString()));
        assertEquals(List.of(AuditOutcome.STARTED), outcomes(), "STARTED stays as the durable trace");
        assertTrue(Files.exists(target), "a file is not rolled back like SQL; the call says so instead of success");
    }

    @Test void deniedRolesAndNoSessionWriteNoAuditAndNoFile(@TempDir Path dir) {
        target = dir.resolve("x.html");
        for (Role role : new Role[] {Role.RESIDENT, null}) {
            FeeCategorySessionFixture.use(role);
            assertThrows(AccessDeniedException.class, () -> service.export(ALL, BANK, target, true));
        }
        assertTrue(rows.isEmpty() && fileExistedAtStarted.isEmpty());
        assertFalse(Files.exists(target));
    }

    @Test void invalidRequestsWriteNothing(@TempDir Path dir) {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        target = dir.resolve("x.html");
        assertEquals(NoticeExportService.MSG_BANK, service.export(ALL, " ", target, true).message());
        assertEquals(NoticeExportService.MSG_EMPTY, service.export(List.of(), BANK, target, true).message());
        assertEquals(NoticeExportService.MSG_EMPTY, service.export(ALL, BANK, target, false).message(), "ONE = one slip");
        assertEquals(NoticeExportService.MSG_EMPTY, service.export(ALL, BANK, null, true).message());
        assertTrue(rows.isEmpty());
        assertFalse(Files.exists(target));
    }
}
