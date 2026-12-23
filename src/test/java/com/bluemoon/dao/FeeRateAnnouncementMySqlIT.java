package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.FeeRate;
import com.bluemoon.models.FeeRateAnnouncementView;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Opt-in live MySQL integration test for CR-024 / US-024.
 * Requires BLUEMOON_MYSQL_TEST=1 and BLUEMOON_US024_IT_ISOLATED=1 on a disposable TEST schema
 * migrated with us005_fee_types.sql, us006_fee_rates.sql, and us024_fee_rate_announcements.sql.
 */
class FeeRateAnnouncementMySqlIT {

    @BeforeAll
    static void requireIsolatedMysql() {
        Assumptions.assumeTrue("1".equals(System.getenv("BLUEMOON_MYSQL_TEST")),
                "Skipping live MySQL IT (BLUEMOON_MYSQL_TEST != 1)");
        Assumptions.assumeTrue("1".equals(System.getenv("BLUEMOON_US024_IT_ISOLATED")),
                "Skipping US-024 live MySQL IT (BLUEMOON_US024_IT_ISOLATED != 1)");
    }

    @Test
    void rateInsertCreatesImmutableAnnouncementAndRejectsUpdateDelete() throws Exception {
        DatabaseConnection db = new DatabaseConnection(DatabaseConfig.load());
        FeeRateDAO rateDao = new FeeRateDAO(db);
        FeeRateAnnouncementDAO annDao = new FeeRateAnnouncementDAO(db);

        String code = "US024_TEST";
        try (Connection c = db.getConnection();
             var st = c.createStatement()) {
            st.executeUpdate(
                    "INSERT IGNORE INTO fee_types (ma_loai_thu, ten_loai_thu, loai_thu, phuong_thuc_tinh, so_tien_mac_dinh, trang_thai) "
                    + "VALUES ('US024_TEST', 'Phi kiem thu US024', 'BAT_BUOC', 'THEO_CAN_HO', 0, 'DANG_AP_DUNG')");
        }

        FeeRate r1 = rateDao.insert(new FeeRate(null, code, new BigDecimal("100000.00"), LocalDate.of(2026, 1, 1), "Initial"));
        FeeRate r2 = rateDao.insert(new FeeRate(null, code, new BigDecimal("125000.00"), LocalDate.of(2026, 6, 1), "Adjusted"));

        List<FeeRateAnnouncementView> all = annDao.listAll().stream()
                .filter(v -> code.equals(v.feeTypeCode()))
                .toList();
        assertEquals(2, all.size());
        assertEquals(r2.id(), all.get(0).feeRateId());
        assertEquals(new BigDecimal("100000.00"), all.get(0).oldRate());
        assertEquals(new BigDecimal("125000.00"), all.get(0).newRate());
        assertEquals(r1.id(), all.get(1).feeRateId());
        assertNull(all.get(1).oldRate());

        try (Connection c = db.getConnection();
             var ps = c.prepareStatement("UPDATE fee_rate_announcements SET don_gia_moi = 999999.00 WHERE announcement_id = ?")) {
            ps.setLong(1, all.get(0).announcementId());
            assertThrows(SQLException.class, ps::executeUpdate);
        }
        try (Connection c = db.getConnection();
             var ps = c.prepareStatement("DELETE FROM fee_rate_announcements WHERE announcement_id = ?")) {
            ps.setLong(1, all.get(0).announcementId());
            assertThrows(SQLException.class, ps::executeUpdate);
        }

        // Out-of-order retrospective insertion must leave previously published announcements immutable.
        FeeRate r0 = rateDao.insert(new FeeRate(null, code, new BigDecimal("90000.00"), LocalDate.of(2025, 6, 1), "Backfill"));
        List<FeeRateAnnouncementView> afterOutOfOrder = annDao.listAll().stream()
                .filter(v -> code.equals(v.feeTypeCode()))
                .toList();
        assertEquals(3, afterOutOfOrder.size());
        assertEquals(r2.id(), afterOutOfOrder.get(0).feeRateId());
        assertEquals(new BigDecimal("100000.00"), afterOutOfOrder.get(0).oldRate());
        assertEquals(r1.id(), afterOutOfOrder.get(1).feeRateId());
        assertNull(afterOutOfOrder.get(1).oldRate());
        assertEquals(r0.id(), afterOutOfOrder.get(2).feeRateId());
        assertNull(afterOutOfOrder.get(2).oldRate());
    }
}
