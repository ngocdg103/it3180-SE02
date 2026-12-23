package com.bluemoon.services;

import com.bluemoon.dao.ActorAuditTrail;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.dao.AuditTrail;
import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditEntry;
import com.bluemoon.models.AuditOutcome;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * US-019 production audit writer. Actor = the logged-in session account, never a caller value (AC01).
 * No session = SQLException, so the business transaction rolls back instead of writing an anonymous row.
 * before/after go through {@link #redact}: an allowlist, so an unknown key (password, hash, token, note...)
 * is dropped rather than stored (AC06).
 */
public final class SessionAuditTrail implements ActorAuditTrail {
    /** Stored verbatim. Business codes, amounts, dates and statuses only; no free text. */
    static final Set<String> PLAIN = Set.of(
            "ma_ho", "so_can_ho", "tang", "dien_tich", "trang_thai", "ngay_nhan_nha",
            "ma_nhan_khau", "gioi_tinh", "quan_he_chu_ho", "ngay_chuyen_den", "ma_chu_ho_cu", "ma_chu_ho_moi",
            "loai_su_kien", "ngay_hieu_luc", "ma_ho_nguon", "ma_ho_dich", "corrects_event_id",
            "ma_loai_thu", "ten_loai_thu", "loai_thu", "phuong_thuc_tinh", "so_tien_mac_dinh",
            "don_gia", "ngay_ap_dung",
            "ky_thu", "han_nop", "so_hoa_don", "so_ho_bo_qua", "tong_tien",
            "ma_phieu_thu", "ma_hoa_don", "so_tien_nop", "ngay_nop", "hinh_thuc", "request_id",
            "backup_id", "co_so_du_lieu", "so_bang", "so_dong", "checksum", "loi",
            "pham_vi", "so_thong_bao", "ma_thong_bao",
            // US-022 QA-AUD-01: safe ID/enum keys only (no plates, PII, or free text).
            "action_kind", "vehicle_id", "identity_revision_id", "type_revision_id",
            "membership_revision_id", "reason_code");

    private final Supplier<Optional<Account>> session;
    private final Clock clock;

    public SessionAuditTrail() { this(SessionContext::getCurrentUser, Clock.systemUTC()); }

    // Test seam: a fixed clock / account. Production always reads the global SessionContext.
    SessionAuditTrail(Supplier<Optional<Account>> session, Clock clock) {
        this.session = Objects.requireNonNull(session);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public void record(Connection connection, AuditAction action, String objectId,
                       Map<String, ?> before, Map<String, ?> after) throws SQLException {
        AuditLogDAO.insert(connection, entry(action, objectId, AuditOutcome.SUCCESS, before, after));
    }

    @Override
    public void recordForActor(Connection connection, Account actor, AuditAction action, String objectId,
                               Map<String, ?> before, Map<String, ?> after) throws SQLException {
        if (actor == null) {
            throw new SQLException("Audit requires an authenticated session");
        }
        AuditLogDAO.insert(connection, new AuditEntry(0, clock.instant(), actor.userId(), actor.username(),
                actor.role(), action, objectId, AuditOutcome.SUCCESS, json(redact(before)), json(redact(after))));
    }

    /** Builds a redacted row for the session actor; used directly for backup/restore STARTED/FAILED rows. */
    public AuditEntry entry(AuditAction action, String objectId, AuditOutcome outcome,
                            Map<String, ?> before, Map<String, ?> after) throws SQLException {
        Account actor = session.get().orElseThrow(() -> new SQLException("Audit requires an authenticated session"));
        return new AuditEntry(0, clock.instant(), actor.userId(), actor.username(), actor.role(), action,
                objectId, outcome, json(redact(before)), json(redact(after)));
    }

    /** Allowlist + masking. Null map = null; values are kept as text. */
    static Map<String, String> redact(Map<String, ?> fields) {
        if (fields == null) { return null; }
        var safe = new TreeMap<String, String>();
        fields.forEach((key, value) -> {
            if (value == null) { return; }
            var text = String.valueOf(value);
            switch (key) {
                case "so_cccd": safe.put(key, maskCccd(text)); break;
                case "ho_ten": case "nguoi_nop": safe.put(key, initials(text)); break;
                case "ngay_sinh": safe.put("nam_sinh", text.length() >= 4 ? text.substring(0, 4) : "****"); break;
                default: if (PLAIN.contains(key)) { safe.put(key, text); }
            }
        });
        return safe;
    }

    /** Keeps the last 3 digits only: "001099012345" -> "*********345". */
    static String maskCccd(String cccd) {
        var digits = cccd.trim();
        if (digits.length() <= 3) { return "*".repeat(digits.length()); }
        return "*".repeat(digits.length() - 3) + digits.substring(digits.length() - 3);
    }

    /** "Nguyễn Văn An" -> "N.V.A." (never the full name). */
    static String initials(String name) {
        var result = new StringBuilder();
        for (var word : name.trim().split("\\s+")) {
            if (!word.isEmpty()) { result.appendCodePoint(word.codePointAt(0)).append('.'); }
        }
        return result.toString();
    }

    static String json(Map<String, String> fields) {
        if (fields == null) { return null; }
        var out = new StringBuilder("{");
        fields.forEach((key, value) -> {
            if (out.length() > 1) { out.append(','); }
            quote(out, key).append(':');
            quote(out, value);
        });
        return out.append('}').toString();
    }

    private static StringBuilder quote(StringBuilder out, String text) {
        out.append('"');
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') { out.append('\\').append(c); }
            else if (c < 0x20) { out.append(String.format("\\u%04x", (int) c)); }
            else { out.append(c); }
        }
        return out.append('"');
    }
}
