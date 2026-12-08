-- After us004_residence_history.sql. Append-only evidence and idempotency, no automatic backfill.
ALTER TABLE residence_changes MODIFY COLUMN previous_present_status VARCHAR(20) NULL;
CREATE TABLE IF NOT EXISTS residence_baseline_evidence (
 event_id BIGINT PRIMARY KEY,
 evidence_reference VARCHAR(200) NOT NULL,
 evidence_sha256 CHAR(64) CHARACTER SET ascii NOT NULL,
 verified_by VARCHAR(100) NOT NULL,
 evidence_kind VARCHAR(30) NOT NULL DEFAULT 'UNVERIFIED',
 CONSTRAINT fk_baseline_evidence_event FOREIGN KEY(event_id) REFERENCES residence_changes(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
SET @us004_kind = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
 AND table_name='residence_baseline_evidence' AND column_name='evidence_kind'), 'SELECT 1',
 'ALTER TABLE residence_baseline_evidence ADD COLUMN evidence_kind VARCHAR(30) NOT NULL DEFAULT ''UNVERIFIED''');
PREPARE us004_kind_stmt FROM @us004_kind;
EXECUTE us004_kind_stmt;
DEALLOCATE PREPARE us004_kind_stmt;
CREATE TABLE IF NOT EXISTS residence_registration_requests (
 request_id CHAR(36) CHARACTER SET ascii PRIMARY KEY,
 payload_hash CHAR(64) CHARACTER SET ascii NOT NULL,
 event_id BIGINT NOT NULL UNIQUE,
 CONSTRAINT fk_registration_event FOREIGN KEY(event_id) REFERENCES residence_changes(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TRIGGER IF EXISTS trg_baseline_evidence_no_update;
CREATE TRIGGER trg_baseline_evidence_no_update BEFORE UPDATE ON residence_baseline_evidence FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='baseline evidence is append-only';
DROP TRIGGER IF EXISTS trg_baseline_evidence_no_delete;
CREATE TRIGGER trg_baseline_evidence_no_delete BEFORE DELETE ON residence_baseline_evidence FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='baseline evidence is append-only';
