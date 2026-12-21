package com.bluemoon.dao;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;

/** Explicit operator-admitted synthetic fixture, never inferred from a catalog suffix or environment. */
public final class AgencyReportSyntheticSource {
    private final String catalog, reference, hash;
    private final Set<Long> residents;
    private final Set<String> households;

    private AgencyReportSyntheticSource(String catalog, String reference, String hash,
                                        Set<Long> residents, Set<String> households) {
        this.catalog = catalog; this.reference = reference; this.hash = hash;
        this.residents = Set.copyOf(residents); this.households = Set.copyOf(households);
    }

    /** Pin the reviewed fixture bytes AND its declared identities; the caller owns provenance review. */
    public static AgencyReportSyntheticSource verify(String catalog, String reference, Path fixture,
            String expectedSha256, Set<Long> residents, Set<String> households,
            boolean explicitlyIsolatedTestConfiguration) throws IOException {
        if (!explicitlyIsolatedTestConfiguration || catalog == null
                || !catalog.matches("[a-zA-Z0-9_]+_test") || reference == null
                || !reference.matches("SYNTHETIC_TEST_ONLY:[A-Z0-9_-]{1,80}")
                || expectedSha256 == null || !expectedSha256.matches("[a-fA-F0-9]{64}")
                || residents == null || households == null
                || residents.stream().anyMatch(x -> x == null || x <= 0)
                || households.stream().anyMatch(x -> !com.bluemoon.models.AgencyReportLimits.validCode(x, 20))) {
            throw new IOException("INCOMPLETE_DATA");
        }
        // Bound reads even if a file grows after the size check. No fixture content is logged.
        if (residents.size() * 128L + households.size() * 256L > 16_777_216L) {
            throw new IOException("RESOURCE_LIMIT");
        }
        var digest = digest();
        try (var in = Files.newInputStream(Objects.requireNonNull(fixture))) {
            byte[] buffer = new byte[8192]; int read; long total = 0;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > 16_777_216L) { throw new IOException("RESOURCE_LIMIT"); }
                digest.update(buffer, 0, read);
            }
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(expectedSha256)) { throw new IOException("INCOMPLETE_DATA"); }
        return new AgencyReportSyntheticSource(catalog, reference, actual, residents, households);
    }

    String catalog() { return catalog; }
    String reference() { return reference; }
    String hash() { return hash; }
    Set<Long> residents() { return residents; }
    Set<String> households() { return households; }
    static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("SYSTEM_ERROR"); }
    }
    @Override public String toString() { return "AgencyReportSyntheticSource[redacted]"; }
}
