-- ============================================================
-- US-023 - Synthetic utility obligations, full receipt confirmations,
--          staged idempotency ledger & byte-exact protective triggers
-- Standalone additive migration (NOT merged into database/schema.sql).
-- Requires MySQL 8.0.16+ (enforced CHECK constraints & utf8mb4_0900_bin NO PAD).
-- Apply AFTER: schema.sql, us001_household_apartment.sql.
-- Authority: approved PR #124 Rev 5 (d09045b). Disposable TEST schemas only.
-- ============================================================

CREATE TABLE IF NOT EXISTS utility_obligations (
    obligation_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    provider_code        ENUM('PWR_DEMO','WATER_DEMO','NET_DEMO') NOT NULL,
    external_invoice_key VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    ma_ho                VARCHAR(20) NOT NULL,
    entry_apartment_code VARCHAR(10) NOT NULL,
    period               CHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount               DECIMAL(19,2) NOT NULL,
    status               ENUM('UNPAID','PAID') NOT NULL DEFAULT 'UNPAID',
    version              BIGINT NOT NULL DEFAULT 0,
    created_by           BIGINT NOT NULL,
    created_at           DATETIME(6) NOT NULL,
    CONSTRAINT uq_uo_provider_invoice UNIQUE (provider_code, external_invoice_key),
    CONSTRAINT ck_uo_period CHECK (REGEXP_LIKE(period, '^[0-9]{4}-(0[1-9]|1[0-2])$', 'c')),
    CONSTRAINT ck_uo_amount CHECK (amount > 0 AND amount = ROUND(amount, 0)),
    CONSTRAINT ck_uo_invoice_len CHECK (CHAR_LENGTH(external_invoice_key) BETWEEN 1 AND 50),
    CONSTRAINT fk_uo_household FOREIGN KEY (ma_ho)
        REFERENCES households (ma_ho) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_uo_filter_order (period DESC, provider_code ASC, external_invoice_key ASC, obligation_id ASC),
    INDEX idx_uo_household_status (ma_ho, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS utility_full_confirmations (
    confirmation_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
    obligation_id        BIGINT NOT NULL,
    confirmed_amount     DECIMAL(19,2) NOT NULL,
    confirmed_by         BIGINT NOT NULL,
    confirmed_at         DATETIME(6) NOT NULL,
    CONSTRAINT uq_ufc_obligation UNIQUE (obligation_id),
    CONSTRAINT uq_ufc_conf_obl UNIQUE (confirmation_id, obligation_id),
    CONSTRAINT ck_ufc_amount CHECK (confirmed_amount > 0 AND confirmed_amount = ROUND(confirmed_amount, 0)),
    CONSTRAINT fk_ufc_obligation FOREIGN KEY (obligation_id)
        REFERENCES utility_obligations (obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS utility_mutation_requests (
    request_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    action_kind          ENUM('RECORD_OBLIGATION','CONFIRM_FULL') NOT NULL,
    actor_user_id        BIGINT NOT NULL,
    payload_version      INT NOT NULL DEFAULT 1,
    payload_sha256       CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state                ENUM('PENDING','COMPLETED') NOT NULL,
    obligation_id        BIGINT NULL,
    confirmation_id      BIGINT NULL,
    result_status        ENUM('UNPAID','PAID') NULL,
    result_version       BIGINT NULL,
    created_at           DATETIME(6) NOT NULL,
    completed_at         DATETIME(6) NULL,
    CONSTRAINT ck_umr_state_invariants CHECK (
        (state = 'PENDING' AND obligation_id IS NULL AND confirmation_id IS NULL
            AND result_status IS NULL AND result_version IS NULL AND completed_at IS NULL)
        OR (state = 'COMPLETED' AND completed_at IS NOT NULL AND obligation_id IS NOT NULL
            AND (
                (action_kind = 'RECORD_OBLIGATION' AND result_status = 'UNPAID' AND result_version = 0 AND confirmation_id IS NULL)
                OR (action_kind IN ('RECORD_OBLIGATION', 'CONFIRM_FULL') AND result_status = 'PAID' AND result_version >= 1 AND confirmation_id IS NOT NULL)
            ))
    ),
    CONSTRAINT fk_umr_obligation FOREIGN KEY (obligation_id)
        REFERENCES utility_obligations (obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_umr_conf_obl FOREIGN KEY (confirmation_id, obligation_id)
        REFERENCES utility_full_confirmations (confirmation_id, obligation_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Four mandatory protective triggers (byte-exact immutability & full-confirmation integrity)
DELIMITER $$

DROP TRIGGER IF EXISTS trg_ufc_match_obligation$$
CREATE TRIGGER trg_ufc_match_obligation BEFORE INSERT ON utility_full_confirmations
FOR EACH ROW
BEGIN
    DECLARE v_amount DECIMAL(19,2);
    DECLARE v_status VARCHAR(10);
    SELECT amount, status INTO v_amount, v_status
      FROM utility_obligations WHERE obligation_id = NEW.obligation_id;
    IF v_status IS NULL OR v_status <> 'UNPAID' OR NEW.confirmed_amount <> v_amount THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'US023_CONFIRMATION_MISMATCH';
    END IF;
END$$

DROP TRIGGER IF EXISTS trg_uo_immutable_entry$$
CREATE TRIGGER trg_uo_immutable_entry BEFORE UPDATE ON utility_obligations
FOR EACH ROW
BEGIN
    IF NEW.obligation_id <> OLD.obligation_id
        OR NOT (CAST(NEW.provider_code AS BINARY) <=> CAST(OLD.provider_code AS BINARY))
        OR NOT (CAST(NEW.external_invoice_key AS BINARY) <=> CAST(OLD.external_invoice_key AS BINARY))
        OR NOT (CAST(NEW.ma_ho AS BINARY) <=> CAST(OLD.ma_ho AS BINARY))
        OR NOT (CAST(NEW.entry_apartment_code AS BINARY) <=> CAST(OLD.entry_apartment_code AS BINARY))
        OR NOT (CAST(NEW.period AS BINARY) <=> CAST(OLD.period AS BINARY))
        OR NEW.amount <> OLD.amount
        OR NEW.created_by <> OLD.created_by
        OR NEW.created_at <> OLD.created_at
        OR OLD.status <> 'UNPAID'
        OR NEW.status <> 'PAID'
        OR NEW.version <> OLD.version + 1
        OR NOT EXISTS (SELECT 1 FROM utility_full_confirmations WHERE obligation_id = NEW.obligation_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'US023_OBLIGATION_IMMUTABLE';
    END IF;
END$$

DROP TRIGGER IF EXISTS trg_ufc_immutable_update$$
CREATE TRIGGER trg_ufc_immutable_update BEFORE UPDATE ON utility_full_confirmations
FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'US023_CONFIRMATION_IMMUTABLE';
END$$

DROP TRIGGER IF EXISTS trg_umr_immutable_completed$$
CREATE TRIGGER trg_umr_immutable_completed BEFORE UPDATE ON utility_mutation_requests
FOR EACH ROW
BEGIN
    IF NOT (CAST(NEW.request_id AS BINARY) <=> CAST(OLD.request_id AS BINARY))
        OR NOT (CAST(NEW.action_kind AS BINARY) <=> CAST(OLD.action_kind AS BINARY))
        OR NEW.actor_user_id <> OLD.actor_user_id
        OR NEW.payload_version <> OLD.payload_version
        OR NOT (CAST(NEW.payload_sha256 AS BINARY) <=> CAST(OLD.payload_sha256 AS BINARY))
        OR NEW.created_at <> OLD.created_at
        OR OLD.state = 'COMPLETED' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'US023_LEDGER_IMMUTABLE';
    END IF;
END$$

DELIMITER ;
