-- ============================================================
-- US-019 - Audit log  [Dev-3, WBS 2.3.2.2.1]
-- Standalone migration. Apply AFTER database/schema.sql. Safe to re-run. Requires MySQL 8.0.16+.
-- Source: docs/srs/SPRINT2_RequirementsBaseline.md, US-019 (PO approval 08/12/2026, PR #35).
-- Append-only: the triggers below refuse UPDATE and DELETE. There is no retention/purge rule (not approved).
-- No FK to users: the actor id/username/role are a snapshot taken from the session at write time,
-- so the row stays readable after the account changes.
-- before_data/after_data only hold allowlisted, redacted fields (SessionAuditTrail.redact); never
-- passwords, hashes, tokens, full names, full birth dates or full CCCD.
-- ============================================================

CREATE TABLE IF NOT EXISTS audit_logs (
    id             BIGINT NOT NULL AUTO_INCREMENT,
    occurred_at    DATETIME(6) NOT NULL,
    actor_user_id  BIGINT NOT NULL,
    actor_username VARCHAR(50) NOT NULL,
    actor_role     ENUM('ADMIN', 'ACCOUNTANT', 'RESIDENT') NOT NULL,
    action         VARCHAR(40) CHARACTER SET ascii NOT NULL,
    object_type    VARCHAR(30) CHARACTER SET ascii NOT NULL,
    object_id      VARCHAR(64) NULL,
    outcome        ENUM('SUCCESS', 'STARTED', 'FAILED') NOT NULL,
    before_data    JSON NULL,
    after_data     JSON NULL,
    PRIMARY KEY (id),
    INDEX idx_audit_time (occurred_at, id),
    INDEX idx_audit_actor_time (actor_username, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

DROP TRIGGER IF EXISTS trg_audit_logs_no_update;
CREATE TRIGGER trg_audit_logs_no_update BEFORE UPDATE ON audit_logs FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_logs is append-only';

DROP TRIGGER IF EXISTS trg_audit_logs_no_delete;
CREATE TRIGGER trg_audit_logs_no_delete BEFORE DELETE ON audit_logs FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_logs is append-only';

-- Restricted business-audit capability for scoped desktop credentials. Reapplying preserves all rows.
-- Definer is the offline migration identity. No dynamic SQL, account/managed-store access or COMMIT.
CREATE PROCEDURE IF NOT EXISTS append_desktop_audit(
    IN p_time DATETIME(6), IN p_actor BIGINT, IN p_username VARCHAR(50), IN p_role VARCHAR(20),
    IN p_action VARCHAR(40), IN p_type VARCHAR(30), IN p_object VARCHAR(64), IN p_outcome VARCHAR(20),
    IN p_before LONGTEXT, IN p_after LONGTEXT)
SQL SECURITY DEFINER
MODIFIES SQL DATA
INSERT INTO audit_logs(occurred_at,actor_user_id,actor_username,actor_role,action,object_type,object_id,outcome,before_data,after_data)
SELECT p_time,p_actor,p_username,p_role,p_action,p_type,p_object,p_outcome,p_before,p_after
WHERE p_action IN ('HOUSEHOLD_CREATE','HOUSEHOLD_UPDATE','HOUSEHOLD_HEAD_CHANGE','RESIDENT_CREATE','RESIDENT_UPDATE','RESIDENCE_CHANGE','FEE_TYPE_CREATE','FEE_TYPE_UPDATE','FEE_TYPE_DEACTIVATE','FEE_RATE_CREATE','BILLING_PERIOD_CREATE','PAYMENT_RECORD','CONTRIBUTION_CAMPAIGN_CREATE','CONTRIBUTION_RECORD','NOTICE_EXPORT')
  AND p_role IN ('ADMIN','ACCOUNTANT','RESIDENT')
  AND p_outcome IN ('SUCCESS','STARTED','FAILED') AND p_actor>0;
