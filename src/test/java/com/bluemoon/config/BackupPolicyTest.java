package com.bluemoon.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class BackupPolicyTest {
    @TempDir Path directory;

    @Test void missingConfigurationIsNotATestEnvironment() {
        var policy = BackupPolicy.load(directory.resolve("missing"), Map.of());
        assertFalse(policy.isTest());
        assertTrue(policy.testDatabases().isEmpty());
        assertFalse(new BackupPolicy("test", Set.of()).isTest()); // exact value only
    }

    @Test void environmentOverridesTheLocalFile() throws Exception {
        var file = directory.resolve("db.properties");
        Files.writeString(file, "app.environment=TEST\nbackup.test-databases=a_test, b_test\n");
        assertEquals(new BackupPolicy("TEST", Set.of("a_test", "b_test")), BackupPolicy.load(file, Map.of()));
        var demo = BackupPolicy.load(file, Map.of("BLUEMOON_APP_ENV", "DEMO", "BLUEMOON_TEST_DATABASES", ""));
        assertFalse(demo.isTest());
        assertTrue(demo.testDatabases().isEmpty());
        assertEquals(BackupPolicy.APPROVED_DATASETS, demo.datasetRegistry()); // tracked registry by default
        assertEquals(Path.of("other.properties"), BackupPolicy.load(file, Map.of("BLUEMOON_DATASET_REGISTRY", "other.properties")).datasetRegistry());
    }
}
