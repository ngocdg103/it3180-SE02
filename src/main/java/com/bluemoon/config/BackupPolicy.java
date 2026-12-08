package com.bluemoon.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * US-019 backup/restore guard settings (Lead decision 08/12/2026). Fail-closed: a missing or unreadable setting
 * means "not a test environment" and every backup/restore is refused. There is deliberately no override switch.
 * Environment variables override the local properties file, as in {@link DatabaseConfig}.
 */
public record BackupPolicy(String appEnvironment, Set<String> testDatabases, Path datasetRegistry) {
    public static final String TEST = "TEST";
    /** Tracked list of approved sample datasets (US-019-S2-AC11); an entry is added only through a reviewed PR. */
    public static final Path APPROVED_DATASETS = Path.of("database/test-env/approved-datasets.properties");

    public BackupPolicy {
        appEnvironment = appEnvironment == null ? "" : appEnvironment.trim();
        testDatabases = Set.copyOf(testDatabases);
        datasetRegistry = datasetRegistry == null ? APPROVED_DATASETS : datasetRegistry;
    }

    public BackupPolicy(String appEnvironment, Set<String> testDatabases) { this(appEnvironment, testDatabases, APPROVED_DATASETS); }

    public boolean isTest() { return TEST.equals(appEnvironment); }

    /**
     * BLUEMOON_APP_ENV / app.environment, BLUEMOON_TEST_DATABASES / backup.test-databases (comma list) and
     * BLUEMOON_DATASET_REGISTRY / backup.dataset-registry (default {@link #APPROVED_DATASETS}).
     */
    public static BackupPolicy load() {
        var environment = System.getenv();
        return load(Path.of(environment.getOrDefault("BLUEMOON_DB_CONFIG", "config/db.properties")), environment);
    }

    static BackupPolicy load(Path path, Map<String, String> environment) {
        var properties = new Properties();
        try {
            if (Files.exists(path)) {
                try (var input = Files.newInputStream(path)) { properties.load(input); }
            }
        } catch (IOException unreadable) {
            return new BackupPolicy("", Set.of(), APPROVED_DATASETS);
        }
        var env = environment.getOrDefault("BLUEMOON_APP_ENV", properties.getProperty("app.environment", ""));
        var list = environment.getOrDefault("BLUEMOON_TEST_DATABASES", properties.getProperty("backup.test-databases", ""));
        var registry = environment.getOrDefault("BLUEMOON_DATASET_REGISTRY", properties.getProperty("backup.dataset-registry", ""));
        return new BackupPolicy(env, Arrays.stream(list.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toSet()), registry.isBlank() ? APPROVED_DATASETS : Path.of(registry.trim()));
    }
}
