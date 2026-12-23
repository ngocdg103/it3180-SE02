package com.bluemoon.models;

import java.util.Locale;
import java.util.regex.Pattern;

/** US-022 deterministic plate canonicalization (BR22-01). */
public record VehiclePlate(String raw, String canonical) {
    private static final Pattern CANONICAL_PATTERN = Pattern.compile("^[A-Z0-9]{2,20}$");

    public VehiclePlate {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 20) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        String expectedCanonical = canonicalize(trimmed);
        if (canonical == null || !canonical.equals(expectedCanonical)) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        raw = trimmed;
    }

    public static VehiclePlate of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 20) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        return new VehiclePlate(trimmed, canonicalize(trimmed));
    }

    public static String canonicalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 20) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == ' ' || c == '.' || c == '-') {
                continue;
            }
            if (c > 127) {
                throw new IllegalArgumentException("VALIDATION_ERROR");
            }
            sb.append(Character.toUpperCase(c));
        }
        String out = sb.toString().toUpperCase(Locale.ROOT);
        if (!CANONICAL_PATTERN.matcher(out).matches()) {
            throw new IllegalArgumentException("VALIDATION_ERROR");
        }
        return out;
    }

    @Override
    public String toString() {
        return "VehiclePlate[redacted]";
    }
}
