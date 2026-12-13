package com.bluemoon.services;

import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.NoticeSlip;
import com.bluemoon.models.Permission;
import com.bluemoon.services.BillingResult.Status;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * US-019-S2-AC09 / BR S2-019-06: the only way to write a US-011 notice HTML file, audited around the file write.
 * Order: permission (no audit, no file) -> validate -> durable STARTED row (own commit) -> write a temp file in the
 * target folder and atomically move it over the target -> SUCCESS row, or FAILED row on I/O error.
 * A file is not a DB transaction: if the SUCCESS row cannot be written after the move, the file stays, the STARTED
 * row is the trace, and the call returns SYSTEM_ERROR, never success. Audit payload: codes and counts only, never
 * HTML, names, bank text or the file path. Reads the given slips only; invoices are not touched.
 */
public final class NoticeExportService {
    /** Appends one row in its own commit. Production: {@code new AuditLogDAO(connections)::append}. */
    @FunctionalInterface public interface AuditLog { void append(AuditEntry entry) throws SQLException; }

    static final String MSG_EMPTY = "Chưa có thông báo để xuất.";
    static final String MSG_BANK = "Vui lòng nhập thông tin tài khoản nhận (ngân hàng, số tài khoản, chủ tài khoản)!";
    static final String MSG_INTENT = "Không ghi được nhật ký xuất dữ liệu. Chưa xuất tệp, vui lòng thử lại sau.";
    static final String MSG_IO = "Không ghi được tệp. Vui lòng chọn vị trí khác.";
    static final String MSG_RESULT = "Tệp đã được ghi nhưng không ghi được nhật ký kết quả. "
            + "Thao tác xuất chưa được xác nhận thành công, vui lòng báo quản trị viên.";

    private final AuthorizationService authorization;
    private final AuditLog auditLog;
    private final SessionAuditTrail trail;

    public NoticeExportService(AuthorizationService authorization, AuditLog auditLog, SessionAuditTrail trail) {
        this.authorization = Objects.requireNonNull(authorization);
        this.auditLog = Objects.requireNonNull(auditLog);
        this.trail = Objects.requireNonNull(trail);
    }

    /**
     * Exports the slips as one printable HTML file. {@code all} = whole period, otherwise exactly one notice.
     * AccessDeniedException (DEBT_REPORT_VIEW) before any audit or file. Success data = number of notices written.
     */
    public BillingResult<Integer> export(List<NoticeSlip> slips, String bankInfo, Path target, boolean all) {
        authorization.requirePermission(Permission.DEBT_REPORT_VIEW);
        if (slips == null || slips.isEmpty() || target == null || (!all && slips.size() != 1)
                || slips.stream().map(NoticeSlip::kyThu).distinct().count() != 1) {
            return BillingResult.failure(Status.VALIDATION_ERROR, MSG_EMPTY, Map.of());
        }
        if (bankInfo == null || bankInfo.isBlank()) {
            return BillingResult.failure(Status.VALIDATION_ERROR, MSG_BANK, Map.of("thong_tin_ngan_hang", MSG_BANK));
        }
        String html = NoticeFormatter.html(slips, bankInfo);
        String objectId = all ? slips.get(0).kyThu() : slips.get(0).maThongBao();
        var meta = new LinkedHashMap<String, Object>();
        meta.put("request_id", UUID.randomUUID().toString());
        meta.put("pham_vi", all ? "ALL" : "ONE");
        meta.put("ky_thu", slips.get(0).kyThu());
        meta.put("so_thong_bao", slips.size());
        if (!all) { meta.put("ma_thong_bao", slips.get(0).maThongBao()); }

        if (!append(objectId, AuditOutcome.STARTED, meta)) {
            return BillingResult.failure(Status.SYSTEM_ERROR, MSG_INTENT, Map.of());
        }
        try {
            write(target, html);
        } catch (IOException | RuntimeException failure) {
            meta.put("loi", "IO_ERROR");
            append(objectId, AuditOutcome.FAILED, meta); // best effort: the call already reports failure
            return BillingResult.failure(Status.SYSTEM_ERROR, MSG_IO, Map.of());
        }
        if (!append(objectId, AuditOutcome.SUCCESS, meta)) {
            return BillingResult.failure(Status.SYSTEM_ERROR, MSG_RESULT, Map.of());
        }
        return BillingResult.success("OK", slips.size());
    }

    private boolean append(String objectId, AuditOutcome outcome, Map<String, ?> after) {
        try {
            auditLog.append(trail.entry(AuditAction.NOTICE_EXPORT, objectId, outcome, null, after));
            return true;
        } catch (SQLException | RuntimeException failure) {
            return false;
        }
    }

    /** Temp file next to the target, then an atomic replace: a failed write never leaves a half file at target. */
    private static void write(Path target, String html) throws IOException {
        Path folder = target.toAbsolutePath().getParent();
        Path temp = Files.createTempFile(folder, ".notice-", ".tmp");
        try {
            Files.writeString(temp, html, StandardCharsets.UTF_8);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
