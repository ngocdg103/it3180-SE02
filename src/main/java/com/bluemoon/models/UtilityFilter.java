package com.bluemoon.models;

/** US-023 bounded query filter (U-Q5: page >= 0, pageSize 1..100, default 50). */
public record UtilityFilter(
        UtilityProvider provider,
        String period,
        String maHo,
        UtilityStatus status,
        int page,
        int pageSize) {
    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 100;

    public UtilityFilter {
        if (period != null && !period.matches("^[0-9]{4}-(0[1-9]|1[0-2])$")) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        if (maHo != null && (maHo.isBlank() || maHo.length() > 20)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        if (page < 0 || pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
    }
}
