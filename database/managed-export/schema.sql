-- Apply ONLY as migration identity to an explicitly selected private managed schema.
-- MySQL 8.0.16+ / 8.4; NOT the desktop business schema. No seed credentials.
CREATE TABLE backend_epoch(id INT PRIMARY KEY,epoch CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL) ENGINE=InnoDB;
INSERT INTO backend_epoch VALUES(1,'00000000-0000-0000-0000-000000000000');
CREATE TABLE capacity(id INT PRIMARY KEY) ENGINE=InnoDB;
INSERT INTO capacity VALUES(1);
CREATE TABLE sessions(
 token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 login_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 actor BIGINT NOT NULL,role VARCHAR(20) CHARACTER SET ascii NOT NULL,
 credential_stamp CHAR(64) CHARACTER SET ascii NOT NULL,
 epoch CHAR(36) CHARACTER SET ascii NOT NULL,active BOOLEAN NOT NULL,
 expires DATETIME(6) NOT NULL,
 active_actor BIGINT GENERATED ALWAYS AS (CASE WHEN active=1 THEN actor ELSE NULL END) STORED,
 UNIQUE(active_actor),INDEX(actor,active)
) ENGINE=InnoDB;
CREATE TABLE previews(
 login_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 filter_date DATE NOT NULL,kind VARCHAR(20),status VARCHAR(30),
 digest CHAR(64) CHARACTER SET ascii NOT NULL,expires DATETIME(6) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE requests(
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 actor BIGINT NOT NULL,login_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 state ENUM('INTENT','RESERVED','COMMITTED','FAILED','EXPIRED','DELETED') NOT NULL,
 byte_count INT NOT NULL DEFAULT 0,row_count INT NOT NULL DEFAULT 0,
 digest CHAR(64) CHARACTER SET ascii NOT NULL DEFAULT '',
 epoch CHAR(36) CHARACTER SET ascii NOT NULL,
 created DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),committed DATETIME(6),expires DATETIME(6),
 INDEX(actor,state),INDEX(state,expires),
 CHECK(byte_count BETWEEN 0 AND 4194304),CHECK(row_count BETWEEN 0 AND 1000)
) ENGINE=InnoDB;
CREATE TABLE chunks(
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 sequence_no INT NOT NULL,payload MEDIUMBLOB NOT NULL,
 PRIMARY KEY(request_id,sequence_no),FOREIGN KEY(request_id) REFERENCES requests(id),
 CHECK(sequence_no BETWEEN 0 AND 63),CHECK(OCTET_LENGTH(payload) BETWEEN 1 AND 65536)
) ENGINE=InnoDB;
CREATE TABLE audit_logs(
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 actor BIGINT NOT NULL,action VARCHAR(40) CHARACTER SET ascii NOT NULL,
 outcome ENUM('STARTED','SUCCESS','FAILED','UNKNOWN') NOT NULL,
 phase VARCHAR(40) CHARACTER SET ascii NOT NULL,row_count INT NOT NULL DEFAULT 0,
 digest CHAR(64) CHARACTER SET ascii NOT NULL DEFAULT '',
 operation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
 occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 creation_success CHAR(36) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
 (CASE WHEN action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS' THEN request_id ELSE NULL END) STORED,
 UNIQUE(creation_success),INDEX(request_id,action,outcome),INDEX(operation_id,phase),FOREIGN KEY(request_id) REFERENCES requests(id)
) ENGINE=InnoDB;
CREATE TRIGGER export_audit_no_update BEFORE UPDATE ON audit_logs FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='managed audit is append-only';
CREATE TRIGGER export_audit_no_delete BEFORE DELETE ON audit_logs FOR EACH ROW
 SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='managed audit is append-only';
CREATE TABLE download_leases(
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 expires DATETIME(6) NOT NULL,INDEX(request_id,expires),FOREIGN KEY(request_id) REFERENCES requests(id)
) ENGINE=InnoDB;
