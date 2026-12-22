-- ============================================================
-- US-022 - Vehicle registry, immutable revisions, idempotency ledger,
--          invoice vehicle snapshots/sources & additive fee_types compatibility
-- Standalone additive migration (NOT merged into database/schema.sql).
-- Requires MySQL 8.0.16+ (enforced CHECK constraints).
-- Apply AFTER: schema.sql, us001_household_apartment.sql, us005_fee_types.sql, us007_billing.sql.
-- Design authority: docs/design/us022-api-ddl-contract.md (merged PR #112).
-- No production execution authorized by this file alone.
-- ============================================================

CREATE TABLE IF NOT EXISTS billing_vehicle_fence (
    id                 TINYINT NOT NULL PRIMARY KEY,
    mutations_enabled  TINYINT(1) NOT NULL DEFAULT 0,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT ck_bvf_singleton CHECK (id = 1),
    CONSTRAINT ck_bvf_flag CHECK (mutations_enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT IGNORE INTO billing_vehicle_fence (id, mutations_enabled, updated_at)
VALUES (1, 0, UTC_TIMESTAMP(6));

CREATE TABLE IF NOT EXISTS vehicle_plate_keys (
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    CONSTRAINT ck_vpk_format CHECK (REGEXP_LIKE(canonical_plate, '^[A-Z0-9]{2,20}$', 'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicles (
    vehicle_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    canonical_plate    VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version            BIGINT NOT NULL DEFAULT 0,
    created_at         DATETIME(6) NOT NULL,
    updated_at         DATETIME(6) NOT NULL,
    CONSTRAINT uq_veh_canonical_plate UNIQUE (canonical_plate),
    CONSTRAINT fk_veh_plate_key FOREIGN KEY (canonical_plate)
        REFERENCES vehicle_plate_keys (canonical_plate) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicle_identity_revisions (
    identity_revision_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id             BIGINT NOT NULL,
    canonical_plate        VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    raw_plate              VARCHAR(20) NOT NULL,
    vehicle_version        BIGINT NOT NULL,
    supersedes_revision_id BIGINT NULL,
    superseded_at          DATETIME(6) NULL,
    reason_code            ENUM('PLATE_TYPO','TYPE_MISCLASSIFIED','HOUSEHOLD_CORRECTION','INTERVAL_CORRECTION') NULL,
    created_at             DATETIME(6) NOT NULL,
    CONSTRAINT uq_vir_veh_ver UNIQUE (vehicle_id, vehicle_version),
    CONSTRAINT uq_vir_id_veh UNIQUE (identity_revision_id, vehicle_id),
    CONSTRAINT uq_vir_supersedes UNIQUE (supersedes_revision_id),
    CONSTRAINT ck_vir_no_self CHECK (supersedes_revision_id IS NULL OR supersedes_revision_id <> identity_revision_id),
    CONSTRAINT fk_vir_vehicle FOREIGN KEY (vehicle_id)
        REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vir_supersedes FOREIGN KEY (supersedes_revision_id, vehicle_id)
        REFERENCES vehicle_identity_revisions (identity_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicle_type_revisions (
    type_revision_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id             BIGINT NOT NULL,
    vehicle_type           ENUM('MOTO', 'CAR') NOT NULL,
    valid_from             DATETIME(6) NOT NULL,
    valid_to               DATETIME(6) NULL,
    supersedes_revision_id BIGINT NULL,
    superseded_at          DATETIME(6) NULL,
    reason_code            ENUM('PLATE_TYPO','TYPE_MISCLASSIFIED','HOUSEHOLD_CORRECTION','INTERVAL_CORRECTION') NULL,
    created_at             DATETIME(6) NOT NULL,
    CONSTRAINT uq_vtr_id_veh UNIQUE (type_revision_id, vehicle_id),
    CONSTRAINT uq_vtr_supersedes UNIQUE (supersedes_revision_id),
    CONSTRAINT ck_vtr_no_self CHECK (supersedes_revision_id IS NULL OR supersedes_revision_id <> type_revision_id),
    CONSTRAINT ck_vtr_interval CHECK (valid_to IS NULL OR valid_from < valid_to),
    CONSTRAINT fk_vtr_vehicle FOREIGN KEY (vehicle_id)
        REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vtr_supersedes FOREIGN KEY (supersedes_revision_id, vehicle_id)
        REFERENCES vehicle_type_revisions (type_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_vtr_vehicle_active (vehicle_id, superseded_at, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicle_membership_revisions (
    membership_revision_id BIGINT AUTO_INCREMENT PRIMARY KEY,
    vehicle_id             BIGINT NOT NULL,
    ma_ho                  VARCHAR(20) NOT NULL,
    valid_from             DATETIME(6) NOT NULL,
    valid_to               DATETIME(6) NULL,
    supersedes_revision_id BIGINT NULL,
    superseded_at          DATETIME(6) NULL,
    reason_code            ENUM('PLATE_TYPO','TYPE_MISCLASSIFIED','HOUSEHOLD_CORRECTION','INTERVAL_CORRECTION') NULL,
    created_at             DATETIME(6) NOT NULL,
    CONSTRAINT uq_vmr_id_veh UNIQUE (membership_revision_id, vehicle_id),
    CONSTRAINT uq_vmr_supersedes UNIQUE (supersedes_revision_id),
    CONSTRAINT ck_vmr_no_self CHECK (supersedes_revision_id IS NULL OR supersedes_revision_id <> membership_revision_id),
    CONSTRAINT ck_vmr_interval CHECK (valid_to IS NULL OR valid_from < valid_to),
    CONSTRAINT fk_vmr_vehicle FOREIGN KEY (vehicle_id)
        REFERENCES vehicles (vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmr_household FOREIGN KEY (ma_ho)
        REFERENCES households (ma_ho) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmr_supersedes FOREIGN KEY (supersedes_revision_id, vehicle_id)
        REFERENCES vehicle_membership_revisions (membership_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    INDEX idx_vmr_vehicle_active (vehicle_id, superseded_at, valid_from, valid_to),
    INDEX idx_vmr_household_active (ma_ho, superseded_at, valid_from, valid_to)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS vehicle_mutation_requests (
    request_id                    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    action_kind                   ENUM('REGISTER','END','TRANSFER','CORRECT') NOT NULL,
    actor_user_id                 BIGINT NOT NULL,
    payload_version               INT NOT NULL DEFAULT 1,
    payload_sha256                CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state                         ENUM('PENDING','COMPLETED') NOT NULL,
    vehicle_id                    BIGINT NULL,
    result_identity_revision_id   BIGINT NULL,
    result_type_revision_id       BIGINT NULL,
    result_membership_revision_id BIGINT NULL,
    created_at                    DATETIME(6) NOT NULL,
    completed_at                  DATETIME(6) NULL,
    CONSTRAINT fk_vmreq_ident FOREIGN KEY (result_identity_revision_id, vehicle_id)
        REFERENCES vehicle_identity_revisions (identity_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmreq_type FOREIGN KEY (result_type_revision_id, vehicle_id)
        REFERENCES vehicle_type_revisions (type_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_vmreq_mem FOREIGN KEY (result_membership_revision_id, vehicle_id)
        REFERENCES vehicle_membership_revisions (membership_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS invoice_vehicle_line_snapshots (
    ma_hoa_don         VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ma_loai_thu        VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    vehicle_type       ENUM('MOTO', 'CAR') NOT NULL,
    cutoff_utc         DATETIME(6) NOT NULL,
    config_version     VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    vehicle_count      INT NOT NULL,
    PRIMARY KEY (ma_hoa_don, ma_loai_thu),
    CONSTRAINT ck_ivls_count CHECK (vehicle_count >= 0),
    CONSTRAINT fk_ivls_line FOREIGN KEY (ma_hoa_don, ma_loai_thu)
        REFERENCES invoice_lines (ma_hoa_don, ma_loai_thu) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS invoice_vehicle_line_sources (
    ma_hoa_don             VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ma_loai_thu            VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    vehicle_id             BIGINT NOT NULL,
    identity_revision_id   BIGINT NOT NULL,
    type_revision_id       BIGINT NOT NULL,
    membership_revision_id BIGINT NOT NULL,
    PRIMARY KEY (ma_hoa_don, ma_loai_thu, vehicle_id),
    CONSTRAINT fk_ivlsrc_snap FOREIGN KEY (ma_hoa_don, ma_loai_thu)
        REFERENCES invoice_vehicle_line_snapshots (ma_hoa_don, ma_loai_thu) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_ident FOREIGN KEY (identity_revision_id, vehicle_id)
        REFERENCES vehicle_identity_revisions (identity_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_type FOREIGN KEY (type_revision_id, vehicle_id)
        REFERENCES vehicle_type_revisions (type_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ivlsrc_mem FOREIGN KEY (membership_revision_id, vehicle_id)
        REFERENCES vehicle_membership_revisions (membership_revision_id, vehicle_id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Additive ENUM + CHECK update preserving us005_fee_types.sql loai_thu & DONG_GOP zero-default invariant
ALTER TABLE fee_types
    DROP CHECK ck_fee_kind,
    MODIFY COLUMN phuong_thuc_tinh ENUM(
        'THEO_DIEN_TICH', 'THEO_NHAN_KHAU', 'THEO_CAN_HO', 'TU_NGUYEN', 'THEO_XE_MAY', 'THEO_O_TO'
    ) NOT NULL,
    ADD CONSTRAINT ck_fee_kind CHECK (
        (loai_thu = 'DONG_GOP' AND phuong_thuc_tinh = 'TU_NGUYEN' AND so_tien_mac_dinh = 0)
        OR (loai_thu = 'BAT_BUOC' AND phuong_thuc_tinh IN (
            'THEO_DIEN_TICH', 'THEO_NHAN_KHAU', 'THEO_CAN_HO', 'THEO_XE_MAY', 'THEO_O_TO'
        ))
    );

ALTER TABLE invoice_lines
    MODIFY COLUMN phuong_thuc_tinh ENUM(
        'THEO_DIEN_TICH', 'THEO_NHAN_KHAU', 'THEO_CAN_HO', 'THEO_XE_MAY', 'THEO_O_TO'
    ) NOT NULL;
