-- US-019 test-environment marker: SAMPLE. Run by hand, only on a controlled *_test database.
-- NEVER run on demo/production; this file is not part of schema.sql, seed.sql or database/migrations.
-- The CHECK rejects any database whose name does not end in _test. One marker per database.
-- In the SAME session first: SET @manifest_id='...', @source_commit='...', @manifest_sha256='...', @confirmed_by='...';
CREATE TABLE IF NOT EXISTS bluemoon_environment (
    id            TINYINT     NOT NULL PRIMARY KEY,
    kind          ENUM('SAMPLE','RESTORE_TARGET') NOT NULL,
    database_name VARCHAR(64) NOT NULL,
    marked_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- US-019-S2-AC11 provenance, required for SAMPLE: must match an entry of approved-datasets.properties.
    manifest_id     VARCHAR(64) NULL,
    source_commit   CHAR(40)    NULL,
    manifest_sha256 CHAR(64)    NULL,
    confirmed_by    VARCHAR(100) NULL,
    CONSTRAINT chk_bluemoon_environment CHECK (id = 1 AND database_name LIKE '%\_test'),
    CONSTRAINT chk_bluemoon_sample_provenance CHECK (kind <> 'SAMPLE' OR (COALESCE(manifest_id, '') <> ''
        AND COALESCE(source_commit, '') <> '' AND COALESCE(manifest_sha256, '') <> '' AND COALESCE(confirmed_by, '') <> ''))
);
-- Values copied from the approved entry in approved-datasets.properties; unset or empty values fail the CHECK.
INSERT INTO bluemoon_environment (id, kind, database_name, manifest_id, source_commit, manifest_sha256, confirmed_by)
VALUES (1, 'SAMPLE', DATABASE(), @manifest_id, @source_commit, @manifest_sha256, @confirmed_by);
