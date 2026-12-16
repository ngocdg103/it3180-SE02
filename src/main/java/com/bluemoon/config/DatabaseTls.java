package com.bluemoon.config;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;

/** Desktop deployment precondition; no test or plaintext fallback in the production composition. */
public final class DatabaseTls {
    private DatabaseTls() { }
    public static void requireVerifiedIdentity(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:mysql://") || jdbcUrl.indexOf('?') < 0)
            throw new IllegalArgumentException("Verified database TLS required");
        var properties = new HashMap<String,String>();
        for (String pair : jdbcUrl.substring(jdbcUrl.indexOf('?') + 1).split("&")) {
            String[] parts = pair.split("=", 2);
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = parts.length == 2 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
            if (properties.putIfAbsent(key.toLowerCase(Locale.ROOT), value) != null)
                throw new IllegalArgumentException("Duplicate database option");
            if (key.equalsIgnoreCase("sslMode") && !key.equals("sslMode"))
                throw new IllegalArgumentException("Canonical sslMode option required");
        }
        if (!"VERIFY_IDENTITY".equals(properties.get("sslmode")))
            throw new IllegalArgumentException("Verified database TLS required");
    }
}
