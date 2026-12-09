-- Apply after US-002 and US-003 version migration. No inferred Sprint 1 backfill.
-- Each existing resident requires an explicit BQT-confirmed BASELINE before recording events.
CREATE TABLE IF NOT EXISTS residence_changes (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 ma_nhan_khau BIGINT NOT NULL,
 loai_su_kien VARCHAR(20) NOT NULL,
 ngay_hieu_luc DATE NOT NULL,
 effective_at DATETIME(6) NOT NULL,
 trang_thai_truoc VARCHAR(20) NULL,
 trang_thai_sau VARCHAR(20) NOT NULL,
 previous_present_status VARCHAR(20) NOT NULL,
 ma_ho_nguon VARCHAR(20) NULL,
 ma_ho_dich VARCHAR(20) NOT NULL,
 corrects_event_id BIGINT NULL,
 ghi_chu VARCHAR(500) NULL,
 recorded_at DATETIME(6) NOT NULL,
 recorded_by VARCHAR(50) NOT NULL,
 CONSTRAINT fk_residence_resident FOREIGN KEY(ma_nhan_khau) REFERENCES residents(ma_nhan_khau),
 CONSTRAINT fk_residence_correction FOREIGN KEY(corrects_event_id) REFERENCES residence_changes(id),
 INDEX idx_residence_effective(ma_nhan_khau,effective_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
DROP TRIGGER IF EXISTS trg_residence_no_update;
CREATE TRIGGER trg_residence_no_update BEFORE UPDATE ON residence_changes FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='residence_changes is append-only';
DROP TRIGGER IF EXISTS trg_residence_no_delete;
CREATE TRIGGER trg_residence_no_delete BEFORE DELETE ON residence_changes FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='residence_changes is append-only';
