package com.bluemoon.dao;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Operator-only TEST guard. No runtime grants or application bypass flag. */
final class TrustedFixtureGuard {
    private TrustedFixtureGuard() {}

    static void verify(java.sql.Connection runtime) throws Exception {
        for (String name : new String[]{"BLUEMOON_FIXTURE_CONFIG", "BLUEMOON_FIXTURE_ATTESTATION",
                "BLUEMOON_FIXTURE_KEY", "BLUEMOON_FIXTURE_NONCE"}) {
            if (System.getenv(name) == null || System.getenv(name).isBlank()) {
                throw new IllegalStateException("Missing trusted runner fixture attestation: " + name);
            }
        }
        java.util.List<String> command = new java.util.ArrayList<>();
        command.add("python");
        command.add(Path.of("tools", "managed-export", "fixture_guard.py").toString());
        try (var query = runtime.createStatement()) {
            query.setQueryTimeout(5);
            try (var row = query.executeQuery("SELECT @@server_uuid, VERSION(), DATABASE(), CURRENT_USER()")) {
                if (!row.next()) throw new IllegalStateException("Missing restricted server identity");
                for (int i = 1; i <= 4; i++) command.add(row.getString(i));
            }
        }
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Fixture verification timed out");
        }
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (process.exitValue() != 0) throw new IllegalStateException("Trusted fixture attestation rejected: " + output);
    }
}
