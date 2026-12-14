package com.bluemoon.services;

/** Stable field keys and public messages; never include persistence exception details. */
public final class ResidenceErrors {
    private ResidenceErrors() { }
    public static final String ELIGIBILITY = "eligibility";
    public static final String RECONCILIATION = "reconciliation";
    public static final String BASELINE = "baseline";
    public static final String VERSION = "version";
    public static final String INELIGIBLE = "Người thay chủ hộ phải cùng hộ, có lịch sử đã xác minh và thường trú hoặc tạm trú tại thời điểm hiệu lực và sau toàn bộ lịch sử.";
    public static final String STALE = "Hồ sơ hoặc phiên bản đã thay đổi. Vui lòng tải lại và xác nhận trước khi lưu.";
}
