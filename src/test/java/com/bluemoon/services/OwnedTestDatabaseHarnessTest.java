package com.bluemoon.services;

import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Pure unit tests for OwnedTestDatabaseHarness configuration and name validation guards. */
class OwnedTestDatabaseHarnessTest {
    @Test
    void configuredDatabaseValidationRejectsNonTestDemoProdAndInjectionNames() {
        for (String bad : List.of("", "bluemoon", "bluemoon_demo", "bluemoon_prod",
                "bluemoon_demo_test", "bluemoon_prod_test", "bm_PROD_test", "bm_DEMO_test",
                "a; DROP DATABASE x_test", "bad-dash_test", "bad name_test", "a".repeat(61) + "_test")) {
            assertThrows(SecurityException.class,
                    () -> OwnedTestDatabaseHarness.validateConfiguredDatabaseName(bad),
                    "Must reject configured DB: " + bad);
        }
        assertThrows(SecurityException.class, () -> OwnedTestDatabaseHarness.validateConfiguredDatabaseName(null));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateConfiguredDatabaseName("bluemoon_it_test"));
    }

    @Test
    void managedDatabaseValidationRejectsProtectedSharedDbAndUnsafeNames() {
        String shared = "bk_shared_suite_test";
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName(shared, shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName(shared, shared, true));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("bm_bk_src_no_suffix", shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("bm_bk_demo_123456_test", shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("bm_bk_prod_123456_test", shared, false));
        assertThrows(SecurityException.class,
                () -> OwnedTestDatabaseHarness.validateManagedDatabaseName("UPPER_test", shared, false));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateManagedDatabaseName(
                "bm_bk_src_a1b2c3d4e5f6_test", shared, false));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateManagedDatabaseName(
                "bm_bk_demo_a1b2c3d4e5f6_test", shared, true));
    }

    @Test
    void ownerClassValidationRejectsBlankOrOversizedNames() {
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass(null));
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass("   "));
        assertThrows(IllegalArgumentException.class, () -> OwnedTestDatabaseHarness.validateOwnerClass("x".repeat(121)));
        assertDoesNotThrow(() -> OwnedTestDatabaseHarness.validateOwnerClass(BackupRestoreMySqlIT.class.getName()));
    }
}
