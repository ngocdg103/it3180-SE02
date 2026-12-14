-- US-010 additive; apply schema.sql and US-001 first. MySQL 8.0.16+.
-- Case-sensitive codes, no normalization; canonical UUID request keys.
CREATE TABLE IF NOT EXISTS contribution_campaigns (
    code VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    starts_on DATE NOT NULL,
    ends_on DATE NOT NULL,
    CONSTRAINT ck_campaign_code CHECK (REGEXP_LIKE(code,'^[A-Za-z0-9_-]{1,20}$','c')),
    CONSTRAINT ck_campaign_name CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_campaign_dates CHECK (starts_on <= ends_on)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS contributions (
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    campaign_code VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ma_ho VARCHAR(20) NOT NULL,
    amount DECIMAL(19,0) NOT NULL,
    paid_on DATE NOT NULL,
    payer VARCHAR(100) NOT NULL,
    note VARCHAR(255),
    CONSTRAINT ck_contribution_amount CHECK (amount > 0),
    CONSTRAINT ck_contribution_payer CHECK (CHAR_LENGTH(TRIM(payer)) > 0),
    CONSTRAINT fk_contribution_campaign FOREIGN KEY(campaign_code) REFERENCES contribution_campaigns(code) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_contribution_household FOREIGN KEY(ma_ho) REFERENCES households(ma_ho) ON DELETE RESTRICT ON UPDATE RESTRICT,
    INDEX ix_contribution_campaign(campaign_code,paid_on,request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
