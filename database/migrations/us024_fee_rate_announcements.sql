-- CR-024 / US-024: Fee Rate Change Announcements for Residents.
-- Additive migration; MySQL 8.0.46 and 8.4.0 compatible.
-- Does not fabricate historical announcements for pre-existing fee_rates.
-- Non-destructive QA/ops rollback: disable feature navigation and revoke write privileges
-- while preserving fee_rates and fee_rate_announcements history.
-- Schema teardown (disposable TEST databases only):
--           DROP TRIGGER IF EXISTS trg_fra_immutable_update;
--           DROP TRIGGER IF EXISTS trg_fra_no_delete;
--           DROP TABLE IF EXISTS fee_rate_announcements;
CREATE TABLE IF NOT EXISTS fee_rate_announcements (
    announcement_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    fee_rate_id BIGINT NOT NULL,
    ma_loai_thu VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ten_loai_thu VARCHAR(100) NOT NULL,
    phuong_thuc_tinh ENUM('THEO_DIEN_TICH', 'THEO_NHAN_KHAU', 'THEO_CAN_HO', 'TU_NGUYEN', 'THEO_XE_MAY', 'THEO_O_TO') NOT NULL,
    don_gia_cu DECIMAL(19,2) NULL,
    don_gia_moi DECIMAL(19,2) NOT NULL,
    ngay_ap_dung DATE NOT NULL,
    ly_do VARCHAR(255) NULL,
    created_by BIGINT NULL,
    published_at DATETIME(6) NOT NULL,
    CONSTRAINT uq_fra_fee_rate_id UNIQUE (fee_rate_id),
    CONSTRAINT ck_fra_old_rate_pos CHECK (don_gia_cu IS NULL OR don_gia_cu > 0),
    CONSTRAINT ck_fra_new_rate_pos CHECK (don_gia_moi > 0),
    CONSTRAINT ck_fra_fee_name CHECK (CHAR_LENGTH(TRIM(ten_loai_thu)) BETWEEN 1 AND 100),
    CONSTRAINT fk_fra_fee_rate FOREIGN KEY (fee_rate_id)
        REFERENCES fee_rates(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_fra_fee_type FOREIGN KEY (ma_loai_thu)
        REFERENCES fee_types(ma_loai_thu) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_fra_created_by FOREIGN KEY (created_by)
        REFERENCES users(id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_fra_order (ngay_ap_dung DESC, published_at DESC, announcement_id DESC),
    INDEX idx_fra_fee_type (ma_loai_thu, ngay_ap_dung DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

DROP TRIGGER IF EXISTS trg_fra_immutable_update;
DROP TRIGGER IF EXISTS trg_fra_no_delete;

DELIMITER $$
CREATE TRIGGER trg_fra_immutable_update
BEFORE UPDATE ON fee_rate_announcements
FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT = 'US024_IMMUTABLE: fee_rate_announcements records cannot be updated';
END$$

CREATE TRIGGER trg_fra_no_delete
BEFORE DELETE ON fee_rate_announcements
FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT = 'US024_IMMUTABLE: fee_rate_announcements records cannot be deleted';
END$$
DELIMITER ;
