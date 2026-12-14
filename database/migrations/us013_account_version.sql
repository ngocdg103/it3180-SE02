-- After schema.sql; maintenance window required (MySQL DDL is not transactional).
-- All account writers, including Auth counter/lock updates, invalidate old profile snapshots.
SET @us013_ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'version'),
    'SELECT 1', 'ALTER TABLE users ADD COLUMN version BIGINT NOT NULL DEFAULT 0');
PREPARE us013_stmt FROM @us013_ddl;
EXECUTE us013_stmt;
DEALLOCATE PREPARE us013_stmt;
DROP TRIGGER IF EXISTS trg_users_version;
CREATE TRIGGER trg_users_version BEFORE UPDATE ON users FOR EACH ROW
    SET NEW.version = OLD.version + 1;
