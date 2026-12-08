-- Apply after us002_residents.sql, before enabling US-003. Maintenance window required.
-- Existing rows start at 0. Re-running preserves versions. All writers, including US-002
-- head demotion and future US-004 writes, participate through the database trigger.
SET @us003_ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'residents' AND column_name = 'version'),
    'SELECT 1', 'ALTER TABLE residents ADD COLUMN version BIGINT NOT NULL DEFAULT 0');
PREPARE us003_stmt FROM @us003_ddl;
EXECUTE us003_stmt;
DEALLOCATE PREPARE us003_stmt;
DROP TRIGGER IF EXISTS trg_residents_version;
CREATE TRIGGER trg_residents_version BEFORE UPDATE ON residents FOR EACH ROW
    SET NEW.version = OLD.version + 1;
