package com.bluemoon.services;

import com.bluemoon.config.BackupPolicy;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US-019-S2-AC11 (WBS 2.3.2.2.4): validates the tracked approved dataset registry contract and
 * source commit provenance for SAMPLE-TESTONLY-0900c5a without requiring MySQL.
 */
class ApprovedDatasetRegistryTest {
    static final String MANIFEST_ID = "SAMPLE-TESTONLY-0900c5a";
    static final String SOURCE_COMMIT = "0900c5a52fb71b0ade9da4637719ff20b7422212";
    static final String CONFIRMED_BY = "Lead Dev Nguy\u1ec5n H\u1eefu Gia Vinh";
    static final String APPROVAL_REF = "https://github.com/ngocdg103/it3180-SE02/blob/"
            + "d5afc08cadda5c6a514c36f08775c4ac029f521d/docs/design/sprint2-decision-log.md"
            + "#s2-019-dataset-v2-approval--lead-decision-record-09122026";
    static final String EXPECTED_MANIFEST_SHA256 =
            "fec8adfa2548155a3e11268a65a5ef4c62d32ff2d7b1a8c8df996f5bf2e7a1d2";
    static final String EMPTY_TABLE_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    static final List<String> RECIPE_V2 = List.of(
            "database/schema.sql",
            "database/test-env/sample_users_test_only.sql",
            "database/migrations/us001_household_apartment.sql",
            "database/migrations/us001_seed.sql",
            "database/migrations/us002_residents.sql",
            "database/migrations/us002_seed.sql",
            "database/migrations/us005_fee_types.sql",
            "database/migrations/us006_fee_rates.sql",
            "database/migrations/us007_billing.sql",
            "database/migrations/us008_receipts.sql",
            "database/migrations/us003_resident_version.sql",
            "database/migrations/us019_audit_log.sql");
    static final Map<String, String> EXPECTED_SOURCE_FILE_SHA256 = expectedSourceHashes();
    static final Map<String, String> EXPECTED_TABLE_SHA256 = expectedTableHashes();

    private static Map<String, String> expectedSourceHashes() {
        var map = new LinkedHashMap<String, String>();
        map.put("database/schema.sql", "e4062662c19a88ba89c198ffa2c9c21df87970ed4b4b24fa4d895513a6159917");
        map.put("database/test-env/sample_users_test_only.sql", "a97c48dfb9384ee0bc08f68bd454efce89fae9f725a4cd960ad0672b6abc1dc5");
        map.put("database/migrations/us001_household_apartment.sql", "76a1debcdd0565a7eafbd17c3825352f785b8649ddfa6a4b133aee5d5f6bf12f");
        map.put("database/migrations/us001_seed.sql", "f0c64eaed90f98fc08243aa30c5e42906812645d8ef02c7a66d0e2723ed08dcd");
        map.put("database/migrations/us002_residents.sql", "dd8330c20fb01782825264128e319c05408ada02cf2b453454feaa402456e44f");
        map.put("database/migrations/us002_seed.sql", "da78ea6ff763f188ddd666661a947a1545e23c3b0d841a7ae1543da6828f8a7a");
        map.put("database/migrations/us005_fee_types.sql", "4c609d7a9a40cf2802e01d3983cb53cac0660ccbb2bd0671cfb910d43b9f7ceb");
        map.put("database/migrations/us006_fee_rates.sql", "8ed32e5ea279db17aa88df42b81ba3fe4bee53beb640db058d209d438c5178cc");
        map.put("database/migrations/us007_billing.sql", "8b1a44b07eb7ce8d4cdc4a9e435be443bed24e82acbeaa65241dcfa4c1e7a279");
        map.put("database/migrations/us008_receipts.sql", "1ba127451c7ce991abf500012385e686e4ec34c1fbce0a55e828015058ccc12f");
        map.put("database/migrations/us003_resident_version.sql", "a4c307a74319afb331f0b3ae67559a287ee3c42c90adb72e2096ca4fcc91b982");
        map.put("database/migrations/us019_audit_log.sql", "c35c5b546b7378a4dd849eb17490226fe350e8e947ee3b9bb1f45cd6e4e931be");
        return Map.copyOf(map);
    }

    private static Map<String, String> expectedTableHashes() {
        var map = new LinkedHashMap<String, String>();
        map.put("users", "73e750e7c4bc660b95f07efea5cdec369c22306a1991658388458f0106d507b9");
        map.put("apartments", "5e4b565891654f0cc693af0b0d5b40766ae08401b99a09f8a8973d856d4a9a16");
        map.put("households", "b084b46454628a93ca08131bbd6c8b778b3a2bd46bcc356edb4e3e353f3cbff1");
        map.put("residents", "b96beeca53e5868fe2b9e8033fa91d83a9a2eadb0d762297aff604b2a45eed55");
        map.put("fee_types", EMPTY_TABLE_SHA256);
        map.put("fee_rates", EMPTY_TABLE_SHA256);
        map.put("billing_periods", EMPTY_TABLE_SHA256);
        map.put("invoices", EMPTY_TABLE_SHA256);
        map.put("invoice_lines", EMPTY_TABLE_SHA256);
        map.put("phieu_thu", EMPTY_TABLE_SHA256);
        map.put("apartment_credit", EMPTY_TABLE_SHA256);
        return Map.copyOf(map);
    }

    static Properties loadTrackedRegistry() throws Exception {
        var raw = Files.readAllBytes(BackupPolicy.APPROVED_DATASETS);
        assertFalse(raw.length >= 3 && (raw[0] & 0xFF) == 0xEF && (raw[1] & 0xFF) == 0xBB && (raw[2] & 0xFF) == 0xBF,
                "approved-datasets.properties must not carry a UTF-8 BOM");
        var properties = new Properties();
        try (Reader in = Files.newBufferedReader(BackupPolicy.APPROVED_DATASETS, StandardCharsets.UTF_8)) {
            properties.load(in);
        }
        return properties;
    }

    @Test void trackedRegistryContainsOnlyApprovedV2EntryWithExactContract() throws Exception {
        var registry = loadTrackedRegistry();
        var ids = registry.stringPropertyNames().stream()
                .map(k -> k.substring(0, k.indexOf('.')))
                .collect(Collectors.toSet());
        assertEquals(Set.of(MANIFEST_ID), ids, "Registry must contain only the single approved v2 candidate");
        assertEquals(15, registry.stringPropertyNames().size(),
                "Expected 4 metadata keys + 11 dataset table checksums and no self-referential manifest_sha256");
        assertNull(registry.getProperty(MANIFEST_ID + ".manifest_sha256"),
                "manifest_sha256 must not be stored as a self-referential property");
        assertNull(registry.getProperty("SAMPLE-TRACKED-SEED-93942d6.source_commit"),
                "Superseded v1 candidate must not be present");

        assertEquals(SOURCE_COMMIT, registry.getProperty(MANIFEST_ID + ".source_commit"));
        assertEquals(String.join(",", RECIPE_V2), registry.getProperty(MANIFEST_ID + ".recipe"));
        assertFalse(registry.getProperty(MANIFEST_ID + ".recipe").contains("database/seed.sql"),
                "Recipe must use sample_users_test_only.sql, never demo seed.sql");
        assertEquals(CONFIRMED_BY, registry.getProperty(MANIFEST_ID + ".confirmed_by"));
        assertEquals(APPROVAL_REF, registry.getProperty(MANIFEST_ID + ".approval_ref"));

        assertEquals(EXPECTED_TABLE_SHA256.keySet(), Set.copyOf(BackupRestoreService.DATASET_TABLES));
        for (var entry : EXPECTED_TABLE_SHA256.entrySet()) {
            assertEquals(entry.getValue(), registry.getProperty(MANIFEST_ID + "." + entry.getKey() + ".sha256"),
                    "Checksum mismatch for " + entry.getKey());
        }
        assertEquals(EXPECTED_MANIFEST_SHA256, BackupRestoreService.entrySha256(registry, MANIFEST_ID));
    }

    @Test void entrySha256ChangesIfAnyMetadataOrChecksumIsAltered() throws Exception {
        var base = loadTrackedRegistry();
        assertEquals(EXPECTED_MANIFEST_SHA256, BackupRestoreService.entrySha256(base, MANIFEST_ID));

        for (var mutation : List.of(
                new String[] {MANIFEST_ID + ".source_commit", "f".repeat(40)},
                new String[] {MANIFEST_ID + ".confirmed_by", "Other Approver"},
                new String[] {MANIFEST_ID + ".approval_ref", APPROVAL_REF + "-tampered"},
                new String[] {MANIFEST_ID + ".recipe", "database/schema.sql"},
                new String[] {MANIFEST_ID + ".users.sha256", "71c4f26e00000000000000000000000000000000000000000000000000000000"},
                new String[] {MANIFEST_ID + ".manifest_sha256", EXPECTED_MANIFEST_SHA256})) {
            var copy = new Properties();
            copy.putAll(base);
            copy.setProperty(mutation[0], mutation[1]);
            assertNotEquals(EXPECTED_MANIFEST_SHA256, BackupRestoreService.entrySha256(copy, MANIFEST_ID),
                    "Altering " + mutation[0] + " must invalidate manifest_sha256");
        }
    }

    @Test void sourceCommitIsReachableAncestorAndRecipeFileHashesMatchExactCommittedBytes() throws Exception {
        var ancestor = new ProcessBuilder("git", "merge-base", "--is-ancestor", SOURCE_COMMIT, "HEAD").start();
        assertEquals(0, ancestor.waitFor(), "source_commit must be an ancestor of HEAD");

        for (var path : RECIPE_V2) {
            byte[] bytes = gitShow(SOURCE_COMMIT, path);
            assertEquals(EXPECTED_SOURCE_FILE_SHA256.get(path), BackupRestoreService.sha256(bytes),
                    "Committed byte SHA-256 mismatch for " + path);
        }
    }

    static byte[] gitShow(String commit, String path) throws Exception {
        var process = new ProcessBuilder("git", "show", commit + ":" + path).start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = process.getInputStream()) {
            in.transferTo(out);
        }
        int exit = process.waitFor();
        assertEquals(0, exit, "git show failed for " + commit + ":" + path);
        return out.toByteArray();
    }
}
