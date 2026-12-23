package com.bluemoon.services;

import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Permission;
import com.bluemoon.services.FeeRateAnnouncementResult.Status;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Staff-only printable HTML exporter for CR-024 / US-024 fee-rate announcements.
 * Enforces {@link Permission#RATE_ANNOUNCEMENT_EXPORT} before any validation, audit, or file I/O.
 * Uses the same atomic temp-file move and STARTED/SUCCESS/FAILED audit conventions as {@link NoticeExportService}.
 * Audit metadata contains codes/dates only — never HTML, free-text reasons, file paths, or PII.
 */
public final class RateAnnouncementExportService {
    static final String MSG_INVALID = "Không có thông báo hoặc đường dẫn xuất hợp lệ.";
    static final String MSG_INTENT = "Không ghi được nhật ký xuất dữ liệu. Chưa xuất tệp, vui lòng thử lại sau.";
    static final String MSG_IO = "Không ghi được tệp. Vui lòng chọn vị trí khác.";
    static final String MSG_RESULT = "Tệp đã được ghi nhưng không ghi được nhật ký kết quả. "
            + "Thao tác xuất chưa được xác nhận thành công, vui lòng báo quản trị viên.";

    private final AuthorizationService authorization;
    private final NoticeExportService.AuditLog auditLog;
    private final SessionAuditTrail trail;
    private final Clock clock;

    public RateAnnouncementExportService(AuthorizationService authorization,
                                         NoticeExportService.AuditLog auditLog,
                                         SessionAuditTrail trail) {
        this(authorization, auditLog, trail, Clock.systemUTC());
    }

    public RateAnnouncementExportService(AuthorizationService authorization,
                                         NoticeExportService.AuditLog auditLog,
                                         SessionAuditTrail trail,
                                         Clock clock) {
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public FeeRateAnnouncementResult<Path> export(FeeRateAnnouncementView announcement, Path target) {
        authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_EXPORT);
        if (announcement == null || target == null) {
            return FeeRateAnnouncementResult.failure(Status.VALIDATION_ERROR, MSG_INVALID);
        }
        LocalDate today = clock.instant().atZone(RateAnnouncementFormatter.BUSINESS_ZONE).toLocalDate();
        String html = RateAnnouncementFormatter.html(announcement, today);
        String objectId = "TB-DG-" + announcement.announcementId();
        var meta = new LinkedHashMap<String, Object>();
        meta.put("request_id", UUID.randomUUID().toString());
        meta.put("pham_vi", "SINGLE");
        meta.put("ma_thong_bao", objectId);
        meta.put("ma_loai_thu", announcement.feeTypeCode());
        meta.put("ngay_ap_dung", announcement.effectiveDate().toString());

        if (!append(objectId, AuditOutcome.STARTED, meta)) {
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_INTENT);
        }
        try {
            write(target, html);
        } catch (IOException | RuntimeException failure) {
            meta.put("loi", "IO_ERROR");
            append(objectId, AuditOutcome.FAILED, meta);
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_IO);
        }
        if (!append(objectId, AuditOutcome.SUCCESS, meta)) {
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_RESULT);
        }
        return FeeRateAnnouncementResult.success("Đã xuất bản in thông báo ra " + target, target);
    }

    private boolean append(String objectId, AuditOutcome outcome, Map<String, ?> after) {
        try {
            auditLog.append(trail.entry(AuditAction.RATE_ANNOUNCEMENT_EXPORT, objectId, outcome, null, after));
            return true;
        } catch (SQLException | RuntimeException failure) {
            return false;
        }
    }

    private static void write(Path target, String html) throws IOException {
        Path folder = target.toAbsolutePath().getParent();
        if (folder == null) {
            throw new IOException("Target folder missing");
        }
        Path temp = Files.createTempFile(folder, ".rate-notice-", ".tmp");
        try {
            Files.writeString(temp, html, StandardCharsets.UTF_8);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
