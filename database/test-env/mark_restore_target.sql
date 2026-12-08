-- US-019 test-environment marker: RESTORE_TARGET. Run by hand, only on a controlled *_test database.
-- NEVER run on demo/production; this file is not part of schema.sql, seed.sql or database/migrations.
-- The CHECK rejects any database whose name does not end in _test. One marker per database.
CREATE TABLE IF NOT EXISTS bluemoon_environment (
    id            TINYINT     NOT NULL PRIMARY KEY,
    kind          ENUM('SAMPLE','RESTORE_TARGET') NOT NULL,
    database_name VARCHAR(64) NOT NULL,
    marked_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_bluemoon_environment CHECK (id = 1 AND database_name LIKE '%\_test')
);
INSERT INTO bluemoon_environment (id, kind, database_name) VALUES (1, 'RESTORE_TARGET', DATABASE());
