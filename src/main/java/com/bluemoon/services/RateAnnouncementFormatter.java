package com.bluemoon.services;

import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure presentation formatter for CR-024 / US-024 fee-rate announcements.
 * Uses BigDecimal with deterministic Vietnamese formatting and escapes all dynamic HTML text.
 */
public final class RateAnnouncementFormatter {
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final String HTML_HEADING = "THÔNG BÁO THAY ĐỔI ĐƠN GIÁ";
    public static final String STATUS_UPCOMING = "Sắp áp dụng";
    public static final String STATUS_EFFECTIVE_REACHED = "Đã đến ngày áp dụng";
    public static final String STATUS_SUPERSEDED = "Đã thay thế";
    public static final String PREVIOUS_RATE_LABEL = "Đơn giá trước đó (tại thời điểm công bố)";
    public static final String SCOPE_DISCLOSURE =
            "Đơn giá cũ là ảnh chụp tại thời điểm công bố; trạng thái chỉ phản ánh danh sách thông báo đã phát hành.";
    public static final String INITIAL_TABLE_LABEL = "Áp dụng lần đầu";
    public static final String INITIAL_DETAIL_LABEL = "Chưa có (áp dụng lần đầu)";
    public static final String INITIAL_DIFF_LABEL = "Mức giá ban đầu (chưa có giá cũ để so sánh)";
    public static final String INVALID_OLD_RATE_DIFF_LABEL = "Chưa có giá cũ hợp lệ để tính tỷ lệ";
    public static final String NO_REASON_LABEL = "(Không có ghi chú)";
    public static final String INITIAL_SYSTEM_REASON_MARKER = "INITIAL";
    public static final String INITIAL_PUBLIC_REASON_LABEL = "Áp dụng đơn giá ban đầu khi tạo khoản thu";

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final DecimalFormatSymbols VI_SYMBOLS = viSymbols();

    private RateAnnouncementFormatter() { }

    private static DecimalFormatSymbols viSymbols() {
        var symbols = new DecimalFormatSymbols(new Locale("vi", "VN"));
        symbols.setGroupingSeparator('.');
        symbols.setDecimalSeparator(',');
        return symbols;
    }

    public static String formatDate(LocalDate date) {
        Objects.requireNonNull(date, "date");
        return DATE_FORMAT.format(date);
    }

    public static String formatPublishedAt(Instant publishedAt) {
        Objects.requireNonNull(publishedAt, "publishedAt");
        return DATE_TIME_FORMAT.format(publishedAt.atZone(BUSINESS_ZONE));
    }

    public static String formatAmount(BigDecimal value) {
        Objects.requireNonNull(value, "value");
        BigDecimal normalized = value.stripTrailingZeros();
        int scale = Math.max(0, normalized.scale());
        String patternText;
        BigDecimal target;
        if (scale == 0) {
            patternText = "#,##0";
            target = normalized.setScale(0, RoundingMode.UNNECESSARY);
        } else if (scale <= 2) {
            patternText = "#,##0.00";
            target = normalized.setScale(2, RoundingMode.UNNECESSARY);
        } else {
            patternText = "#,##0." + "0".repeat(scale);
            target = normalized.setScale(scale, RoundingMode.UNNECESSARY);
        }
        var pattern = new DecimalFormat(patternText, VI_SYMBOLS);
        pattern.setRoundingMode(RoundingMode.UNNECESSARY);
        return pattern.format(target);
    }

    public static String formatRate(BigDecimal value) {
        return formatAmount(value) + " VNĐ";
    }

    public static String unitSuffix(ChargeMethod method) {
        Objects.requireNonNull(method, "method");
        return switch (method) {
            case THEO_DIEN_TICH -> "/m²/tháng";
            case THEO_NHAN_KHAU -> "/người/tháng";
            case THEO_CAN_HO -> "/căn hộ/tháng";
            case THEO_XE_MAY -> "/xe máy/tháng";
            case THEO_O_TO -> "/ô tô/tháng";
            case TU_NGUYEN -> "";
        };
    }

    public static String formatRateWithUnit(BigDecimal value, ChargeMethod method) {
        return formatRate(value) + unitSuffix(method);
    }

    public static String calculationMethodLabel(ChargeMethod method) {
        Objects.requireNonNull(method, "method");
        return switch (method) {
            case THEO_DIEN_TICH -> "Theo diện tích";
            case THEO_NHAN_KHAU -> "Theo nhân khẩu";
            case THEO_CAN_HO -> "Theo căn hộ";
            case THEO_XE_MAY -> "Theo xe máy";
            case THEO_O_TO -> "Theo ô tô";
            case TU_NGUYEN -> "Tự nguyện";
        };
    }

    public static String oldRateTableLabel(FeeRateAnnouncementView item) {
        Objects.requireNonNull(item, "item");
        return item.oldRate() == null ? INITIAL_TABLE_LABEL : formatRate(item.oldRate());
    }

    public static String oldRateDetailLabel(FeeRateAnnouncementView item) {
        Objects.requireNonNull(item, "item");
        return item.oldRate() == null ? INITIAL_DETAIL_LABEL : formatRateWithUnit(item.oldRate(), item.calculationMethod());
    }

    public static String differenceLabel(FeeRateAnnouncementView item) {
        Objects.requireNonNull(item, "item");
        return formatDifference(item.oldRate(), item.newRate(), item.calculationMethod());
    }

    static String formatDifference(BigDecimal oldRate, BigDecimal newRate, ChargeMethod method) {
        Objects.requireNonNull(newRate, "newRate");
        Objects.requireNonNull(method, "method");
        if (oldRate == null) {
            return INITIAL_DIFF_LABEL;
        }
        if (oldRate.signum() <= 0) {
            return INVALID_OLD_RATE_DIFF_LABEL;
        }
        BigDecimal delta = newRate.subtract(oldRate);
        if (delta.signum() == 0) {
            return "Không thay đổi";
        }
        String sign = delta.signum() > 0 ? "+" : "-";
        BigDecimal absDelta = delta.abs();
        BigDecimal pct = absDelta.multiply(HUNDRED).divide(oldRate, 2, RoundingMode.HALF_UP);
        var pctFormat = new DecimalFormat("0.00", VI_SYMBOLS);
        return sign + formatRateWithUnit(absDelta, method)
                + " (" + sign + pctFormat.format(pct) + "%)";
    }

    public static String reasonLabel(FeeRateAnnouncementView item) {
        Objects.requireNonNull(item, "item");
        if (item.reason() == null || item.reason().isBlank()) {
            return NO_REASON_LABEL;
        }
        String trimmed = item.reason().trim();
        if (item.oldRate() == null && INITIAL_SYSTEM_REASON_MARKER.equalsIgnoreCase(trimmed)) {
            return INITIAL_PUBLIC_REASON_LABEL;
        }
        return trimmed;
    }

    public static String effectiveStatus(FeeRateAnnouncementView item, List<FeeRateAnnouncementView> all, LocalDate today) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(today, "today");
        if (item.effectiveDate().isAfter(today)) {
            return STATUS_UPCOMING;
        }
        if (all != null) {
            for (FeeRateAnnouncementView other : all) {
                if (other == null || other.announcementId() == item.announcementId()) {
                    continue;
                }
                if (!other.feeTypeCode().equals(item.feeTypeCode()) || other.effectiveDate().isAfter(today)) {
                    continue;
                }
                boolean newerEffective = other.effectiveDate().isAfter(item.effectiveDate());
                boolean sameDateNewerRate = other.effectiveDate().equals(item.effectiveDate())
                        && other.feeRateId() > item.feeRateId();
                if (newerEffective || sameDateNewerRate) {
                    return STATUS_SUPERSEDED;
                }
            }
        }
        return STATUS_EFFECTIVE_REACHED;
    }

    public static String previewText(FeeRateAnnouncementView item, LocalDate today) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(today, "today");
        String status = item.effectiveDate().isAfter(today) ? STATUS_UPCOMING : STATUS_EFFECTIVE_REACHED;
        var out = new StringBuilder();
        out.append("BAN QUẢN TRỊ TÒA NHÀ CHUNG CƯ BLUEMOON\n");
        out.append(HTML_HEADING).append("\n\n");
        out.append("Mã thông báo: TB-DG-").append(item.announcementId()).append("\n");
        out.append("Khoản thu: ").append(item.feeTypeName()).append(" (").append(item.feeTypeCode()).append(")\n");
        out.append("Cách tính phí: ").append(calculationMethodLabel(item.calculationMethod())).append("\n");
        out.append(PREVIOUS_RATE_LABEL).append(": ").append(oldRateDetailLabel(item)).append("\n");
        out.append("Đơn giá mới: ").append(formatRateWithUnit(item.newRate(), item.calculationMethod())).append("\n");
        out.append("Chênh lệch: ").append(differenceLabel(item)).append("\n");
        out.append("Ngày áp dụng: ").append(formatDate(item.effectiveDate())).append(" (").append(status).append(")\n");
        out.append("Ngày thông báo: ").append(formatPublishedAt(item.publishedAt())).append("\n");
        out.append("Lý do / Căn cứ: ").append(reasonLabel(item)).append("\n\n");
        out.append("Lưu ý: ").append(SCOPE_DISCLOSURE)
                .append(" Đây là bản thông báo nội bộ dùng để niêm yết và in ấn. ")
                .append("Hệ thống không gửi email/SMS tự động và không xác nhận việc cư dân đã đọc.\n");
        return out.toString();
    }

    public static String html(FeeRateAnnouncementView item, LocalDate today) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(today, "today");
        String status = item.effectiveDate().isAfter(today) ? STATUS_UPCOMING : STATUS_EFFECTIVE_REACHED;
        var out = new StringBuilder();
        out.append("<!DOCTYPE html><html lang=\"vi\"><head><meta charset=\"UTF-8\">")
                .append("<title>Thông báo thay đổi đơn giá</title>")
                .append("<style>")
                .append("body{font-family:Segoe UI,Arial,sans-serif;color:#1b2a3d;margin:0;padding:24px;background:#f4f7fb;}")
                .append(".sheet{max-width:760px;margin:0 auto;background:#fff;border:1px solid #d5deea;border-radius:6px;padding:32px;}")
                .append(".org{text-align:center;font-weight:600;color:#2f4c73;letter-spacing:0.5px;margin-bottom:6px;}")
                .append("h1{text-align:center;font-size:22px;color:#1f3a5f;margin:0 0 20px;}")
                .append(".meta{text-align:center;font-size:13px;color:#5b6b7f;margin-bottom:20px;}")
                .append("table{width:100%;border-collapse:collapse;margin-bottom:20px;}")
                .append("th,td{border:1px solid #d5deea;padding:10px 12px;text-align:left;vertical-align:top;font-size:14px;}")
                .append("th{width:34%;background:#f0f4fa;color:#1f3a5f;}")
                .append(".highlight{font-weight:bold;color:#1f3a5f;}")
                .append(".note{font-size:12px;color:#5b6b7f;border-top:1px solid #d5deea;padding-top:12px;margin-top:18px;}")
                .append(".sign{margin-top:28px;text-align:right;font-size:14px;}")
                .append("@media print{body{background:#fff;padding:0;}.sheet{border:none;padding:16px;}}")
                .append("</style></head><body><div class=\"sheet\">")
                .append("<div class=\"org\">BAN QUẢN TRỊ TÒA NHÀ CHUNG CƯ BLUEMOON</div>")
                .append("<h1>").append(escape(HTML_HEADING)).append("</h1>")
                .append("<div class=\"meta\">Mã thông báo: TB-DG-").append(item.announcementId())
                .append(" &nbsp;|&nbsp; Ngày thông báo: ").append(escape(formatPublishedAt(item.publishedAt())))
                .append("</div><table>")
                .append(row("Khoản thu", item.feeTypeName() + " (" + item.feeTypeCode() + ")", false))
                .append(row("Cách tính phí", calculationMethodLabel(item.calculationMethod()), false))
                .append(row(PREVIOUS_RATE_LABEL, oldRateDetailLabel(item), false))
                .append(row("Đơn giá mới", formatRateWithUnit(item.newRate(), item.calculationMethod()), true))
                .append(row("Chênh lệch", differenceLabel(item), false))
                .append(row("Ngày áp dụng", formatDate(item.effectiveDate()) + " (" + status + ")", true))
                .append(row("Ngày thông báo", formatPublishedAt(item.publishedAt()), false))
                .append(row("Lý do / Căn cứ", reasonLabel(item), false))
                .append("</table>")
                .append("<div class=\"note\">Lưu ý: ").append(escape(SCOPE_DISCLOSURE))
                .append(" Đây là bản thông báo nội bộ phục vụ niêm yết và in ấn thủ công. ")
                .append("Hệ thống không gửi email, SMS hay thông báo đẩy và không xác nhận việc cư dân đã nhận hoặc đã đọc.</div>")
                .append("<div class=\"sign\"><strong>TM. BAN QUẢN TRỊ</strong><br><br><br>__________________________</div>")
                .append("</div></body></html>");
        return out.toString();
    }

    private static String row(String label, String value, boolean highlight) {
        return "<tr><th>" + escape(label) + "</th><td" + (highlight ? " class=\"highlight\"" : "") + ">"
                + escape(value) + "</td></tr>";
    }

    public static String escape(String value) {
        if (value == null) { return ""; }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
