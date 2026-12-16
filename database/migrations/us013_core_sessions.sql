-- Apply after us013_account_version.sql and us019_audit_log.sql, using offline migration administrator.
-- Additive and rerunnable. Safe rollback retains this table and all fences/audit/password versions.
CREATE TABLE IF NOT EXISTS core_sessions (
    token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    login_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    actor_user_id BIGINT NOT NULL,
    username VARCHAR(50) NOT NULL,
    role ENUM('ADMIN','ACCOUNTANT','RESIDENT') NOT NULL,
    epoch CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    active BOOLEAN NOT NULL DEFAULT 1,
    INDEX idx_core_sessions_actor (actor_user_id, active),
    CONSTRAINT fk_core_sessions_user FOREIGN KEY (actor_user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
