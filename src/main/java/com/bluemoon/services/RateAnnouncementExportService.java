package com.bluemoon.services;

import com.bluemoon.models.Account;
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
import java.util.Optional;
import java.util.UUID;

/**
 * Staff-only printable HTML exporter for CR-024 / US-024 fee-rate announcements.
 * Enforces {@link Permission#RATE_ANNOUNCEMENT_EXPORT} and active session binding at the service boundary
 * before validation, audit, file write, and final SUCCESS audit.
 * Uses {@link AuditAction#NOTICE_EXPORT} with {@code pham_vi="RATE_ANNOUNCEMENT"} so restricted desktop
 * credentials can log via {@code append_desktop_audit} without DDL/procedure changes.
 * Audit metadata contains codes/dates only — never HTML, free-text reasons, file paths, or PII.
 */
public final class RateAnnouncementExportService {
    static final String AUDIT_SCOPE = "RATE_ANNOUNCEMENT";
    static final String MSG_INVALID = "Không có thông báo hoặc đường dẫn xuất hợp lệ.";
    static final String MSG_SESSION_BEFORE_WRITE = "Phiên đăng nhập đã thay đổi hoặc hết hạn. Chưa xuất tệp.";
    static final String MSG_SESSION_AFTER_WRITE =
            "Tệp đã được ghi nhưng phiên đăng nhập đã thay đổi trước khi ghi nhật ký kết quả. "
                    + "Thao tác xuất chưa được xác nhận thành công, vui lòng báo quản trị viên.";
    static final String MSG_INTENT = "Không ghi được nhật ký xuất dữ liệu. Chưa xuất tệp, vui lòng thử lại sau.";
    static final String MSG_IO = "Không ghi được tệp. Vui lòng chọn vị trí khác.";
    static final String MSG_RESULT = "Tệp đã được ghi nhưng không ghi được nhật ký kết quả. "
            + "Thao tác xuất chưa được xác nhận thành công, vui lòng báo quản trị viên.";

    private final AuthorizationService authorization;
    private final NoticeExportService.AuditLog auditLog;
    private final SessionAuditTrail trail;
    private final Clock clock;
    private final Runnable beforeWriteHook;
    private final Runnable afterWriteHook;

    public RateAnnouncementExportService(AuthorizationService authorization,
                                         NoticeExportService.AuditLog auditLog,
                                         SessionAuditTrail trail) {
        this(authorization, auditLog, trail, Clock.systemUTC(), () -> { }, () -> { });
    }

    public RateAnnouncementExportService(AuthorizationService authorization,
                                         NoticeExportService.AuditLog auditLog,
                                         SessionAuditTrail trail,
                                         Clock clock) {
        this(authorization, auditLog, trail, clock, () -> { }, () -> { });
    }

    /** Test seam for deterministic session-invalidation simulation around disk I/O. */
    RateAnnouncementExportService(AuthorizationService authorization,
                                  NoticeExportService.AuditLog auditLog,
                                  SessionAuditTrail trail,
                                  Clock clock,
                                  Runnable beforeWriteHook,
                                  Runnable afterWriteHook) {
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.beforeWriteHook = Objects.requireNonNull(beforeWriteHook, "beforeWriteHook");
        this.afterWriteHook = Objects.requireNonNull(afterWriteHook, "afterWriteHook");
    }

    public FeeRateAnnouncementResult<Path> export(FeeRateAnnouncementView announcement, Path target) {
        final Account actor;
        final long sessionId;
        synchronized (SessionContext.class) {
            authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_EXPORT);
            actor = SessionContext.getCurrentUser()
                    .orElseThrow(() -> new AccessDeniedException("Bạn không có quyền thực hiện chức năng này."));
            sessionId = SessionContext.sessionIdFor(actor);
        }
        if (announcement == null || target == null) {
            return FeeRateAnnouncementResult.failure(Status.VALIDATION_ERROR, MSG_INVALID);
        }
        LocalDate today = clock.instant().atZone(RateAnnouncementFormatter.BUSINESS_ZONE).toLocalDate();
        String html = RateAnnouncementFormatter.html(announcement, today);
        String objectId = "TB-DG-" + announcement.announcementId();
        var meta = new LinkedHashMap<String, Object>();
        meta.put("request_id", UUID.randomUUID().toString());
        meta.put("pham_vi", AUDIT_SCOPE);
        meta.put("ma_thong_bao", objectId);
        meta.put("ma_loai_thu", announcement.feeTypeCode());
        meta.put("ngay_ap_dung", announcement.effectiveDate().toString());

        if (!append(objectId, AuditOutcome.STARTED, meta)) {
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_INTENT);
        }
        beforeWriteHook.run();
        if (!sameActiveSession(actor, sessionId)) {
            // Do not stamp FAILED under a cleared or replacement session actor; STARTED remains the trace.
            return FeeRateAnnouncementResult.failure(Status.DENIED, MSG_SESSION_BEFORE_WRITE);
        }
        try {
            write(target, html);
        } catch (IOException | RuntimeException failure) {
            if (sameActiveSession(actor, sessionId)) {
                meta.put("loi", "IO_ERROR");
                append(objectId, AuditOutcome.FAILED, meta);
            }
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_IO);
        }
        afterWriteHook.run();
        if (!sameActiveSession(actor, sessionId)) {
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_SESSION_AFTER_WRITE);
        }
        if (!append(objectId, AuditOutcome.SUCCESS, meta)) {
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_RESULT);
        }
        return FeeRateAnnouncementResult.success("Đã xuất bản in thông báo ra " + target, target);
    }

    private boolean sameActiveSession(Account expectedActor, long expectedSessionId) {
        synchronized (SessionContext.class) {
            Optional<Account> live = SessionContext.currentAccountForSession(expectedSessionId);
            if (live.isEmpty()) {
                return false;
            }
            Account current = live.get();
            if (current.userId() != expectedActor.userId()
                    || !current.username().equals(expectedActor.username())
                    || current.role() != expectedActor.role()) {
                return false;
            }
            return authorization.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT);
        }
    }

    private boolean append(String objectId, AuditOutcome outcome, Map<String, ?> after) {
        try {
            auditLog.append(trail.entry(AuditAction.NOTICE_EXPORT, objectId, outcome, null, after));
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
