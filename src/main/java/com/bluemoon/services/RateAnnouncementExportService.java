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
 *
 * <p>Implements a linearized export admission boundary:
 * <ol>
 *   <li>Capture and authorize {@code (actor, sessionId)} inside a short O(1) {@code SessionContext.class} lock.</li>
 *   <li>Create an actor-bound {@link SessionAuditTrail} so STARTED/FAILED/SUCCESS rows always attribute to the
 *       original actor, never to a replacement session.</li>
 *   <li>Stage the escaped HTML into a sibling temporary file outside any session lock.</li>
 *   <li>Re-check {@code admitExport(actor, sessionId)} in O(1) memory immediately before atomic publication.
 *       If invalidated before admission: no file is published, temp is deleted, FAILED is logged for the original
 *       actor, and {@link Status#DENIED} is returned.</li>
 *   <li>Publish via {@code ATOMIC_MOVE} outside any session lock. Once admitted, even if logout/replacement occurs
 *       before or after the move completes, the service records SUCCESS under the original actor and reports
 *       truthfully that the file was created.</li>
 * </ol>
 *
 * <p>Uses {@link AuditAction#NOTICE_EXPORT} with {@code pham_vi="RATE_ANNOUNCEMENT"} so restricted desktop
 * credentials can log via {@code append_desktop_audit} without DDL/procedure changes.
 * Audit metadata contains codes/dates only — never HTML, free-text reasons, file paths, or PII.
 */
public final class RateAnnouncementExportService {
    static final String AUDIT_SCOPE = "RATE_ANNOUNCEMENT";
    static final String MSG_INVALID = "Không có thông báo hoặc đường dẫn xuất hợp lệ.";
    static final String MSG_SESSION_BEFORE_ADMISSION =
            "Phiên đăng nhập đã thay đổi hoặc hết hạn trước khi phát hành tệp. Chưa tạo tệp xuất.";
    static final String MSG_ADMITTED_COMPLETED_AFTER_LOGOUT_PREFIX = "Tệp đã được xuất ra ";
    static final String MSG_ADMITTED_COMPLETED_AFTER_LOGOUT_SUFFIX =
            " (phiên đăng nhập đã kết thúc sau thời điểm chấp nhận xuất; nhật ký đã ghi cho người thao tác ban đầu).";
    static final String MSG_INTENT = "Không ghi được nhật ký xuất dữ liệu. Chưa xuất tệp, vui lòng thử lại sau.";
    static final String MSG_IO = "Không ghi được tệp. Vui lòng chọn vị trí khác.";
    static final String MSG_RESULT = "Tệp đã được ghi nhưng không ghi được nhật ký kết quả. "
            + "Thao tác xuất chưa được xác nhận thành công, vui lòng báo quản trị viên.";

    private final AuthorizationService authorization;
    private final NoticeExportService.AuditLog auditLog;
    private final SessionAuditTrail trail;
    private final Clock clock;
    private final Runnable beforeStartedHook;
    private final Runnable beforeAdmissionHook;
    private final Runnable afterAdmissionBeforePublishHook;
    private final Runnable afterPublishHook;

    public RateAnnouncementExportService(AuthorizationService authorization,
                                         NoticeExportService.AuditLog auditLog,
                                         SessionAuditTrail trail) {
        this(authorization, auditLog, trail, Clock.systemUTC(), () -> { }, () -> { }, () -> { }, () -> { });
    }

    public RateAnnouncementExportService(AuthorizationService authorization,
                                         NoticeExportService.AuditLog auditLog,
                                         SessionAuditTrail trail,
                                         Clock clock) {
        this(authorization, auditLog, trail, clock, () -> { }, () -> { }, () -> { }, () -> { });
    }

    /** Convenience test seam for before-admission and post-publish session invalidation simulation. */
    RateAnnouncementExportService(AuthorizationService authorization,
                                  NoticeExportService.AuditLog auditLog,
                                  SessionAuditTrail trail,
                                  Clock clock,
                                  Runnable beforeAdmissionHook,
                                  Runnable afterPublishHook) {
        this(authorization, auditLog, trail, clock, () -> { }, beforeAdmissionHook, () -> { }, afterPublishHook);
    }

    /** Full deterministic test seam covering every boundary of the export admission protocol. */
    RateAnnouncementExportService(AuthorizationService authorization,
                                  NoticeExportService.AuditLog auditLog,
                                  SessionAuditTrail trail,
                                  Clock clock,
                                  Runnable beforeStartedHook,
                                  Runnable beforeAdmissionHook,
                                  Runnable afterAdmissionBeforePublishHook,
                                  Runnable afterPublishHook) {
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.auditLog = Objects.requireNonNull(auditLog, "auditLog");
        this.trail = Objects.requireNonNull(trail, "trail");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.beforeStartedHook = Objects.requireNonNull(beforeStartedHook, "beforeStartedHook");
        this.beforeAdmissionHook = Objects.requireNonNull(beforeAdmissionHook, "beforeAdmissionHook");
        this.afterAdmissionBeforePublishHook = Objects.requireNonNull(afterAdmissionBeforePublishHook, "afterAdmissionBeforePublishHook");
        this.afterPublishHook = Objects.requireNonNull(afterPublishHook, "afterPublishHook");
    }

    public FeeRateAnnouncementResult<Path> export(FeeRateAnnouncementView announcement, Path target) {
        final Account actor;
        final long sessionId;
        synchronized (SessionContext.class) {
            authorization.requirePermission(Permission.RATE_ANNOUNCEMENT_EXPORT);
            actor = SessionContext.getCurrentUser()
                    .orElseThrow(() -> new AccessDeniedException("Bạn không có quyền thực hiện chức năng này."));
            sessionId = SessionContext.sessionIdFor(actor);
            if (sessionId <= 0L) {
                throw new AccessDeniedException("Bạn không có quyền thực hiện chức năng này.");
            }
        }
        // Actor-bound trail guarantees every STARTED/FAILED/SUCCESS audit row attributes to the original actor.
        SessionAuditTrail actorTrail = new SessionAuditTrail(() -> Optional.of(actor), clock);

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

        beforeStartedHook.run();
        if (!admitExport(actor, sessionId)) {
            return FeeRateAnnouncementResult.failure(Status.DENIED, MSG_SESSION_BEFORE_ADMISSION);
        }
        if (!append(actorTrail, objectId, AuditOutcome.STARTED, meta)) {
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_INTENT);
        }

        Path folder = target.toAbsolutePath().getParent();
        if (folder == null) {
            appendFailure(actorTrail, objectId, meta, "IO_ERROR");
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_IO);
        }

        Path temp = null;
        try {
            temp = Files.createTempFile(folder, ".rate-notice-", ".tmp");
            Files.writeString(temp, html, StandardCharsets.UTF_8);

            beforeAdmissionHook.run();
            // Export admission boundary: O(1) memory-only check under SessionContext.class, released before disk move.
            if (!admitExport(actor, sessionId)) {
                appendFailure(actorTrail, objectId, meta, "SESSION_INVALIDATED");
                return FeeRateAnnouncementResult.failure(Status.DENIED, MSG_SESSION_BEFORE_ADMISSION);
            }

            // Admitted: atomic publication proceeds outside SessionContext.class lock.
            afterAdmissionBeforePublishHook.run();
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            appendFailure(actorTrail, objectId, meta, "IO_ERROR");
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_IO);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // Best-effort cleanup must not mask the primary export result.
                }
            }
        }

        afterPublishHook.run();
        if (!append(actorTrail, objectId, AuditOutcome.SUCCESS, meta)) {
            return FeeRateAnnouncementResult.failure(Status.SYSTEM_ERROR, MSG_RESULT);
        }
        boolean sessionStillActive = admitExport(actor, sessionId);
        String msg = sessionStillActive
                ? "Đã xuất bản in thông báo ra " + target
                : MSG_ADMITTED_COMPLETED_AFTER_LOGOUT_PREFIX + target + MSG_ADMITTED_COMPLETED_AFTER_LOGOUT_SUFFIX;
        return FeeRateAnnouncementResult.success(msg, target);
    }

    private boolean admitExport(Account expectedActor, long expectedSessionId) {
        synchronized (SessionContext.class) {
            Optional<Account> live = SessionContext.currentAccountForSession(expectedSessionId);
            if (live.isEmpty()) {
                return false;
            }
            Account current = live.get();
            return current.userId() == expectedActor.userId()
                    && current.username().equals(expectedActor.username())
                    && current.role() == expectedActor.role()
                    && authorization.canAccess(Permission.RATE_ANNOUNCEMENT_EXPORT);
        }
    }

    private void appendFailure(SessionAuditTrail actorTrail, String objectId, Map<String, Object> baseMeta, String errorCode) {
        var failedMeta = new LinkedHashMap<String, Object>(baseMeta);
        failedMeta.put("loi", errorCode);
        append(actorTrail, objectId, AuditOutcome.FAILED, failedMeta);
    }

    private boolean append(SessionAuditTrail actorTrail, String objectId, AuditOutcome outcome, Map<String, ?> after) {
        try {
            auditLog.append(actorTrail.entry(AuditAction.NOTICE_EXPORT, objectId, outcome, null, after));
            return true;
        } catch (SQLException | RuntimeException failure) {
            return false;
        }
    }
}
