package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.FinanceReportDAO.SnapshotStage;
import com.bluemoon.dao.FinanceReportException.Reason;
import com.bluemoon.dao.FinanceReportRepository.DetailRow;
import com.bluemoon.dao.FinanceReportRepository.PeriodSnapshot;
import com.bluemoon.models.ChargeStatus;
import com.bluemoon.models.PaymentMethod;
import com.bluemoon.models.Receipt;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Isolated MySQL 8.x integration tests for US-016 read-only FinanceReportDAO (WBS 2.4.2.2.1).
 * Covers F16-T01..T08, F16-T10 (DB read-only invariance), and F16-T11.
 * Runs only on a disposable {@code *_test} database when {@code BLUEMOON_MYSQL_TEST=1}.
 */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
class FinanceReportMySqlIT {

    private static final Instant AS_OF = Instant.parse("2026-12-18T05:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(AS_OF, FinanceReportDAO.ZONE);

    private static final String UUID_A1 = "11111111-1111-4111-8111-aaaaaaaaaaaa";
    private static final String UUID_A2 = "22222222-2222-4222-8222-222222222222";
    private static final String UUID_B1 = "33333333-3333-4333-8333-333333333333";

    private static DatabaseConnection connections;

    @BeforeAll
    static void connect() throws Exception {
        connections = new DatabaseConnection(DatabaseConfig.load());
        try (Connection c = connections.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Refusing non-_test catalog: " + c.getCatalog());
            assertEquals(8, c.getMetaData().getDatabaseMajorVersion());
        }
    }

    @BeforeEach
    void resetSchemaAndSeedBaseline() throws Exception {
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=0");
            for (String table : List.of(
                    "contributions", "contribution_campaigns", "audit_logs",
                    "phieu_thu", "apartment_credit", "invoice_lines", "invoices", "billing_periods",
                    "fee_rates", "fee_types", "residents", "households", "apartments", "users")) {
                st.execute("DROP TABLE IF EXISTS " + table);
            }
            st.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        applySql("database/schema.sql");
        for (String migration : List.of(
                "database/migrations/us001_household_apartment.sql",
                "database/migrations/us002_residents.sql",
                "database/migrations/us005_fee_types.sql",
                "database/migrations/us006_fee_rates.sql",
                "database/migrations/us007_billing.sql",
                "database/migrations/us008_receipts.sql",
                "database/migrations/us019_audit_log.sql",
                "database/migrations/us010_contributions.sql")) {
            applySql(migration);
        }
        seedBaseEntities();
    }

    private static void applySql(String relativePath) throws Exception {
        String sql = Files.readString(Path.of(relativePath))
                .replaceAll("(?m)^\\s*--.*$", "");
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            for (String stmt : sql.split(";")) {
                String trimmed = stmt.trim();
                if (!trimmed.isEmpty()) {
                    st.execute(trimmed);
                }
            }
        }
    }

    private static void exec(String sql) throws SQLException {
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private static long queryLong(String sql) throws SQLException {
        try (Connection c = connections.getConnection(); var st = c.createStatement(); var rs = st.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getLong(1);
        }
    }

    private static void seedBaseEntities() throws SQLException {
        exec("INSERT INTO users(id,username,password_hash,ho_ten,role,trang_thai) VALUES "
                + "(1,'accountant','$2a$04$dummyhashdummyhashdummyhashdummyhashdummyhashdummyha','Ke Toan','ACCOUNTANT','ACTIVE')");
        exec("INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES "
                + "('P0101',1,75.00,'DANG_O'),('P0102',1,80.00,'DANG_O'),('P0201',2,60.00,'DANG_O')");
        exec("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES "
                + "('HO-P0101','P0101','2024-01-01'),('HO-P0102','P0102','2024-01-01'),('HO-P0201','P0201','2024-01-01')");
        exec("INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh,so_tien_mac_dinh,trang_thai) VALUES "
                + "('PHI_QL','Phi quan ly','BAT_BUOC','THEO_DIEN_TICH',10,'DANG_AP_DUNG'),"
                + "('PHI_DV','Phi dich vu','BAT_BUOC','THEO_NHAN_KHAU',100,'DANG_AP_DUNG')");
    }

    /** Seeds the exact PO F16-T01 fixture for period 2026-12 (B=3000, P=1700, D=1500, S=200, rate=56.67%, count=3, settled=1). */
    private static void seedF16T01Fixture() throws SQLException {
        exec("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) VALUES "
                + "('2026-12','2026-12-25','DA_PHAT_HANH',3,0,3000.00,1,'2026-12-01 08:00:00.000000')");
        // Insert out of apartment order to prove deterministic apartmentCode ASC, invoiceId ASC sorting.
        exec("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,da_thanh_toan,trang_thai,han_nop,created_at) VALUES "
                + "('HD-2026-12-P0201','2026-12','HO-P0201','P0201',60.00,2,0.00,0.00,'CHUA_DONG','2026-12-25','2026-12-01 08:00:00.000000'),"
                + "('HD-2026-12-P0102','2026-12','HO-P0102','P0102',80.00,4,2000.00,500.00,'DONG_THIEU','2026-12-25','2026-12-01 08:00:00.000000'),"
                + "('HD-2026-12-P0101','2026-12','HO-P0101','P0101',75.00,3,1000.00,1200.00,'DONG_THUA','2026-12-25','2026-12-01 08:00:00.000000')");
        // Multi-line invoices to verify zero JOIN multiplication.
        exec("INSERT INTO invoice_lines(ma_hoa_don,ma_loai_thu,ten_loai_thu,phuong_thuc_tinh,so_luong,don_gia,ngay_ap_dung_gia,thanh_tien) VALUES "
                + "('HD-2026-12-P0101','PHI_QL','Phi quan ly','THEO_DIEN_TICH',75.00,8.00,'2026-01-01',600.00),"
                + "('HD-2026-12-P0101','PHI_DV','Phi dich vu','THEO_NHAN_KHAU',3.00,133.33,'2026-01-01',400.00),"
                + "('HD-2026-12-P0102','PHI_QL','Phi quan ly','THEO_DIEN_TICH',80.00,20.00,'2026-01-01',1600.00),"
                + "('HD-2026-12-P0102','PHI_DV','Phi dich vu','THEO_NHAN_KHAU',4.00,100.00,'2026-01-01',400.00)");
        // Multi-receipt invoice A (700 + 500 = 1200) and single-receipt invoice B (500).
        exec("INSERT INTO phieu_thu(ma_phieu_thu,request_id,ma_hoa_don,nguoi_nop,so_tien_nop,ngay_nop,hinh_thuc,ghi_chu,created_by,created_at) VALUES "
                + "('PT-A1','" + UUID_A1 + "','HD-2026-12-P0101','Nguyen Van A',700.00,'2026-12-05','TIEN_MAT','Dot 1',1,'2026-12-05 09:00:00.000000'),"
                + "('PT-A2','" + UUID_A2 + "','HD-2026-12-P0101','Nguyen Van A',500.00,'2026-12-10','CHUYEN_KHOAN','Dot 2 nop thua',1,'2026-12-10 10:00:00.000000'),"
                + "('PT-B1','" + UUID_B1 + "','HD-2026-12-P0102','Tran Thi B',500.00,'2026-12-11','TIEN_MAT','Tra mot phan',1,'2026-12-11 11:00:00.000000')");
    }

    @Test
    void f16T01_exactFixtureTotalsOrderingAndNoJoinMultiplication() throws Exception {
        seedF16T01Fixture();
        var dao = new FinanceReportDAO(connections, FIXED_CLOCK);

        PeriodSnapshot snap = dao.readPeriodSnapshot("2026-12");

        assertEquals("2026-12", snap.kyThu());
        assertEquals(AS_OF, snap.asOf());
        assertEquals(3, snap.invoiceCount());
        assertEquals(1, snap.settledInvoiceCount());
        assertEquals(new BigDecimal("3000"), snap.totalBilled());
        assertEquals(new BigDecimal("1700"), snap.totalPaid());
        assertEquals(new BigDecimal("1500"), snap.totalDebt());
        assertEquals(new BigDecimal("200"), snap.totalSurplus());
        assertEquals(new BigDecimal("56.67"), snap.collectionRatePercent());
        assertFalse(snap.zeroReceivable());

        assertEquals(List.of("P0101", "P0102", "P0201"),
                snap.details().stream().map(DetailRow::apartmentCode).toList());

        DetailRow a = snap.details().get(0);
        assertEquals("HD-2026-12-P0101", a.invoiceId());
        assertEquals("HO-P0101", a.householdCode());
        assertEquals(new BigDecimal("75.00"), a.snapshotArea());
        assertEquals(3, a.snapshotResidentCount());
        assertEquals(new BigDecimal("1000"), a.billed());
        assertEquals(new BigDecimal("1200"), a.paid());
        assertEquals(new BigDecimal("-200"), a.signedRemaining());
        assertEquals(BigDecimal.ZERO, a.debt());
        assertEquals(new BigDecimal("200"), a.surplus());
        assertEquals(ChargeStatus.DONG_THUA, a.storedStatus());
        assertEquals(LocalDate.of(2026, 12, 10), a.lastPaidOn());

        DetailRow c = snap.details().get(2);
        assertEquals(BigDecimal.ZERO, c.billed());
        assertEquals(BigDecimal.ZERO, c.paid());
        assertEquals(ChargeStatus.CHUA_DONG, c.storedStatus());
        assertNull(c.lastPaidOn());
    }

    @Test
    void f16T02_overpaidInvoicePaidNextYearCountsInInvoicePeriodWithRateOver100() throws Exception {
        exec("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) VALUES "
                + "('2026-12','2026-12-25','DA_PHAT_HANH',1,0,1000.00,1,'2026-12-01 08:00:00.000000')");
        exec("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,da_thanh_toan,trang_thai,han_nop,created_at) VALUES "
                + "('HD-2026-12-P0101','2026-12','HO-P0101','P0101',75.00,3,1000.00,1200.00,'DONG_THUA','2026-12-25','2026-12-01 08:00:00.000000')");
        exec("INSERT INTO invoice_lines(ma_hoa_don,ma_loai_thu,ten_loai_thu,phuong_thuc_tinh,so_luong,don_gia,ngay_ap_dung_gia,thanh_tien) VALUES "
                + "('HD-2026-12-P0101','PHI_QL','Phi quan ly','THEO_DIEN_TICH',75.00,13.33,'2026-01-01',1000.00)");
        exec("INSERT INTO phieu_thu(ma_phieu_thu,request_id,ma_hoa_don,nguoi_nop,so_tien_nop,ngay_nop,hinh_thuc,ghi_chu,created_by,created_at) VALUES "
                + "('PT-NEXT','" + UUID_A1 + "','HD-2026-12-P0101','Nguyen Van A',1200.00,'2027-01-15','CHUYEN_KHOAN','Nop tre',1,'2027-01-15 10:00:00.000000')");

        PeriodSnapshot snap = new FinanceReportDAO(connections, FIXED_CLOCK).readPeriodSnapshot("2026-12");

        assertEquals(new BigDecimal("120.00"), snap.collectionRatePercent());
        assertEquals(BigDecimal.ZERO, snap.totalDebt());
        assertEquals(new BigDecimal("200"), snap.totalSurplus());
        assertEquals(LocalDate.of(2027, 1, 15), snap.details().get(0).lastPaidOn());
    }

    @Test
    void f16T03_and_f16T10_idempotentRetryAndExcludesContributionsAndApartmentCreditWithoutWrites() throws Exception {
        seedF16T01Fixture();
        // Add contributions (9000) and apartment_credit (700) from other periods.
        exec("INSERT INTO contribution_campaigns(code,name,starts_on,ends_on) VALUES "
                + "('TET2026','Ung ho Tet','2026-12-01','2026-12-31')");
        exec("INSERT INTO contributions(request_id,campaign_code,ma_ho,amount,paid_on,payer,note) VALUES "
                + "('44444444-4444-4444-8444-444444444444','TET2026','HO-P0101',9000,'2026-12-12','Nguyen Van A',NULL)");
        exec("INSERT INTO apartment_credit(so_can_ho,so_du) VALUES ('P0101',700.00)");

        // Replay existing UUID_B1 through real ReceiptDAO — idempotent replay must not double-count.
        var receiptDao = new ReceiptDAO(connections);
        var replay = receiptDao.record(new Receipt(
                "PT-B1-RETRY", UUID_B1, "HD-2026-12-P0102", "Tran Thi B", new BigDecimal("500"),
                LocalDate.of(2026, 12, 11), PaymentMethod.TIEN_MAT, "Tra mot phan", 1L, AS_OF));
        assertTrue(replay.replay());

        long receiptsBefore = queryLong("SELECT COUNT(*) FROM phieu_thu");
        long creditBefore = queryLong("SELECT so_du FROM apartment_credit WHERE so_can_ho='P0101'");
        long contribBefore = queryLong("SELECT COUNT(*) FROM contributions");
        long auditBefore = queryLong("SELECT COUNT(*) FROM audit_logs");

        var dao = new FinanceReportDAO(connections, FIXED_CLOCK);
        assertEquals(List.of("2026-12"), dao.listIssuedPeriods());
        PeriodSnapshot snap = dao.readPeriodSnapshot("2026-12");

        assertEquals(new BigDecimal("1700"), snap.totalPaid());
        assertEquals(new BigDecimal("1500"), snap.totalDebt());
        assertEquals(new BigDecimal("200"), snap.totalSurplus());
        assertEquals(receiptsBefore, queryLong("SELECT COUNT(*) FROM phieu_thu"));
        assertEquals(creditBefore, queryLong("SELECT so_du FROM apartment_credit WHERE so_can_ho='P0101'"));
        assertEquals(contribBefore, queryLong("SELECT COUNT(*) FROM contributions"));
        assertEquals(auditBefore, queryLong("SELECT COUNT(*) FROM audit_logs"));
    }

    @Test
    void f16T04_concurrentPaymentAndMasterDataEditInsideSingleRepeatableReadSnapshot() throws Exception {
        seedF16T01Fixture();
        var entered = new CountDownLatch(1);
        var writerDone = new CountDownLatch(1);
        var hookFired = new AtomicBoolean(false);

        var hookedDao = new FinanceReportDAO(connections::getConnection, FIXED_CLOCK, (conn, stage) -> {
            if (stage == SnapshotStage.AFTER_INVOICES_READ && hookFired.compareAndSet(false, true)) {
                entered.countDown();
                try {
                    assertTrue(writerDone.await(15, TimeUnit.SECONDS), "Concurrent writer timed out");
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("Interrupted", ie);
                }
            }
        });

        var pool = Executors.newSingleThreadExecutor();
        try {
            Future<PeriodSnapshot> inFlight = pool.submit(() -> hookedDao.readPeriodSnapshot("2026-12"));
            assertTrue(entered.await(10, TimeUnit.SECONDS));

            // Commit a real payment on invoice B (1500 -> settles B completely) + mutate apartment area/residents!
            String newUuid = UUID.randomUUID().toString();
            var receiptDao = new ReceiptDAO(connections);
            var recorded = receiptDao.record(new Receipt(
                    "PT-CONC-P0102", newUuid, "HD-2026-12-P0102", "Tran Thi B", new BigDecimal("1500"),
                    LocalDate.of(2026, 12, 16), PaymentMethod.CHUYEN_KHOAN, "Dong du", 1L, AS_OF));
            assertFalse(recorded.replay());
            exec("UPDATE apartments SET dien_tich=99.50 WHERE so_can_ho='P0102'");
            exec("UPDATE fee_types SET so_tien_mac_dinh=999 WHERE ma_loai_thu='PHI_QL'");
            writerDone.countDown();

            // In-flight REPEATABLE READ snapshot MUST see consistent pre-commit state (no torn read!).
            PeriodSnapshot beforeSnap = inFlight.get(15, TimeUnit.SECONDS);
            assertEquals(new BigDecimal("1700"), beforeSnap.totalPaid());
            assertEquals(new BigDecimal("1500"), beforeSnap.totalDebt());
            assertEquals(1, beforeSnap.settledInvoiceCount());
            assertEquals(new BigDecimal("80.00"), beforeSnap.details().get(1).snapshotArea());
            assertEquals(4, beforeSnap.details().get(1).snapshotResidentCount());

            // Subsequent read sees consistent post-commit state while preserving immutable invoice snapshot area/residents.
            PeriodSnapshot afterSnap = new FinanceReportDAO(connections, FIXED_CLOCK).readPeriodSnapshot("2026-12");
            assertEquals(new BigDecimal("3200"), afterSnap.totalPaid());
            assertEquals(BigDecimal.ZERO, afterSnap.totalDebt());
            assertEquals(new BigDecimal("200"), afterSnap.totalSurplus());
            assertEquals(2, afterSnap.settledInvoiceCount());
            assertEquals(new BigDecimal("106.67"), afterSnap.collectionRatePercent());
            assertEquals(new BigDecimal("80.00"), afterSnap.details().get(1).snapshotArea());
            assertEquals(4, afterSnap.details().get(1).snapshotResidentCount());
        } finally {
            writerDone.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void f16T05_missingPeriodReturnsNotFoundWithoutLatestFallback() throws Exception {
        seedF16T01Fixture();
        var dao = new FinanceReportDAO(connections, FIXED_CLOCK);

        var ex = assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2025-01"));
        assertEquals(Reason.NOT_FOUND, ex.reason());
    }

    @Test
    void f16T06_failClosedOnHeaderLinePaidUuidMissingReferenceUnsupportedColumnAndCrossPeriodIsolation() throws Exception {
        seedF16T01Fixture();
        var dao = new FinanceReportDAO(connections, FIXED_CLOCK);

        // 1. Corrupt ANOTHER period (2026-11): must NOT block reading valid 2026-12!
        exec("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) VALUES "
                + "('2026-11','2026-11-25','DA_PHAT_HANH',9,0,99999.00,1,'2026-11-01 08:00:00.000000')");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-11")).reason());
        assertEquals(new BigDecimal("3000"), dao.readPeriodSnapshot("2026-12").totalBilled());

        // 2. Period header count mismatch
        exec("UPDATE billing_periods SET so_hoa_don=2 WHERE ky_thu='2026-12'");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
        exec("UPDATE billing_periods SET so_hoa_don=3 WHERE ky_thu='2026-12'");

        // 3. Period header tong_tien mismatch
        exec("UPDATE billing_periods SET tong_tien=2999.00 WHERE ky_thu='2026-12'");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
        exec("UPDATE billing_periods SET tong_tien=3000.00 WHERE ky_thu='2026-12'");

        // 4. Invoice line sum mismatch
        exec("UPDATE invoice_lines SET thanh_tien=500.00 WHERE ma_hoa_don='HD-2026-12-P0101' AND ma_loai_thu='PHI_QL'");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
        exec("UPDATE invoice_lines SET thanh_tien=600.00 WHERE ma_hoa_don='HD-2026-12-P0101' AND ma_loai_thu='PHI_QL'");

        // 5. Receipt sum mismatch vs invoices.da_thanh_toan
        exec("UPDATE phieu_thu SET so_tien_nop=600.00 WHERE ma_phieu_thu='PT-A1'");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
        exec("UPDATE phieu_thu SET so_tien_nop=700.00 WHERE ma_phieu_thu='PT-A1'");

        // 6. Non-canonical request_id (uppercase UUID)
        exec("UPDATE phieu_thu SET request_id=UPPER(request_id) WHERE ma_phieu_thu='PT-A1'");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
        exec("UPDATE phieu_thu SET request_id='" + UUID_A1 + "' WHERE ma_phieu_thu='PT-A1'");

        // 7. Duplicate request_id when DB unique constraint is missing
        exec("ALTER TABLE phieu_thu DROP INDEX uq_receipt_request");
        exec("UPDATE phieu_thu SET request_id='" + UUID_A1 + "' WHERE ma_phieu_thu='PT-A2'");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
        exec("UPDATE phieu_thu SET request_id='" + UUID_A2 + "' WHERE ma_phieu_thu='PT-A2'");

        // 8. Missing household reference (bypassing FK on same connection)
        try (Connection c = connections.getConnection(); var st = c.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=0");
            st.execute("DELETE FROM households WHERE ma_ho='HO-P0201'");
            st.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
        exec("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES ('HO-P0201','P0201','2024-01-01')");

        // 9. Unsupported refund/amendment source column on phieu_thu
        exec("ALTER TABLE phieu_thu ADD COLUMN refund_status VARCHAR(20) NULL");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-12")).reason());
    }

    @Test
    void f16T07_zeroReceivablePeriodAndInconsistentZeroBilledPositivePaid() throws Exception {
        exec("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) VALUES "
                + "('2026-10','2026-10-25','DA_PHAT_HANH',2,0,0.00,1,'2026-10-01 08:00:00.000000')");
        exec("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,da_thanh_toan,trang_thai,han_nop,created_at) VALUES "
                + "('HD-2026-10-P0101','2026-10','HO-P0101','P0101',75.00,3,0.00,0.00,'CHUA_DONG','2026-10-25','2026-10-01 08:00:00.000000'),"
                + "('HD-2026-10-P0102','2026-10','HO-P0102','P0102',80.00,4,0.00,0.00,'DA_DONG_DU','2026-10-25','2026-10-01 08:00:00.000000')");

        var dao = new FinanceReportDAO(connections, FIXED_CLOCK);
        PeriodSnapshot snap = dao.readPeriodSnapshot("2026-10");
        assertTrue(snap.zeroReceivable());
        assertEquals(new BigDecimal("0.00"), snap.collectionRatePercent());
        assertEquals(2, snap.invoiceCount());
        assertEquals(1, snap.settledInvoiceCount()); // Does not reclassify stored CHUA_DONG

        // Corrupt B=0, P>0 -> must refuse with INCOMPLETE_DATA (never divide by 0)
        exec("UPDATE invoices SET da_thanh_toan=100.00, trang_thai='DONG_THUA' WHERE ma_hoa_don='HD-2026-10-P0101'");
        exec("INSERT INTO phieu_thu(ma_phieu_thu,request_id,ma_hoa_don,nguoi_nop,so_tien_nop,ngay_nop,hinh_thuc,ghi_chu,created_by,created_at) VALUES "
                + "('PT-Z1','" + UUID_A1 + "','HD-2026-10-P0101','Nguyen Van A',100.00,'2026-10-05','TIEN_MAT','',1,'2026-10-05 09:00:00.000000')");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-10")).reason());
    }

    @Test
    void f16T08_largeWholeVndTotalsPreserveExactBigDecimalBeyondDoublePrecision() throws Exception {
        exec("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) VALUES "
                + "('2026-09','2026-09-25','DA_PHAT_HANH',2,0,80000000000000000.00,1,'2026-09-01 08:00:00.000000')");
        exec("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,da_thanh_toan,trang_thai,han_nop,created_at) VALUES "
                + "('HD-2026-09-P0101','2026-09','HO-P0101','P0101',75.00,3,40000000000000000.00,45000000000000000.00,'DONG_THUA','2026-09-25','2026-09-01 08:00:00.000000'),"
                + "('HD-2026-09-P0102','2026-09','HO-P0102','P0102',80.00,4,40000000000000000.00,45000000000000000.00,'DONG_THUA','2026-09-25','2026-09-01 08:00:00.000000')");
        exec("INSERT INTO invoice_lines(ma_hoa_don,ma_loai_thu,ten_loai_thu,phuong_thuc_tinh,so_luong,don_gia,ngay_ap_dung_gia,thanh_tien) VALUES "
                + "('HD-2026-09-P0101','PHI_QL','Phi quan ly','THEO_CAN_HO',1.00,40000000000000000.00,'2026-01-01',40000000000000000.00),"
                + "('HD-2026-09-P0102','PHI_QL','Phi quan ly','THEO_CAN_HO',1.00,40000000000000000.00,'2026-01-01',40000000000000000.00)");
        exec("INSERT INTO phieu_thu(ma_phieu_thu,request_id,ma_hoa_don,nguoi_nop,so_tien_nop,ngay_nop,hinh_thuc,ghi_chu,created_by,created_at) VALUES "
                + "('PT-L1','" + UUID_A1 + "','HD-2026-09-P0101','Nguyen Van A',45000000000000000.00,'2026-09-10','CHUYEN_KHOAN','',1,'2026-09-10 09:00:00.000000'),"
                + "('PT-L2','" + UUID_A2 + "','HD-2026-09-P0102','Tran Thi B',45000000000000000.00,'2026-09-11','CHUYEN_KHOAN','',1,'2026-09-11 09:00:00.000000')");

        PeriodSnapshot snap = new FinanceReportDAO(connections, FIXED_CLOCK).readPeriodSnapshot("2026-09");
        assertEquals(new BigDecimal("80000000000000000"), snap.totalBilled());
        assertEquals(new BigDecimal("90000000000000000"), snap.totalPaid());
        assertEquals(BigDecimal.ZERO, snap.totalDebt());
        assertEquals(new BigDecimal("10000000000000000"), snap.totalSurplus());
        assertEquals(new BigDecimal("112.50"), snap.collectionRatePercent());
    }

    @Test
    void f16T11_validIssuedEmptyPeriodVsMissingPeriodVsCorruptedEmptyHeader() throws Exception {
        exec("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) VALUES "
                + "('2026-08','2026-08-25','DA_PHAT_HANH',0,0,0.00,1,'2026-08-01 08:00:00.000000')");

        var dao = new FinanceReportDAO(connections, FIXED_CLOCK);
        PeriodSnapshot empty = dao.readPeriodSnapshot("2026-08");
        assertEquals("2026-08", empty.kyThu());
        assertEquals(0, empty.invoiceCount());
        assertEquals(0, empty.settledInvoiceCount());
        assertEquals(BigDecimal.ZERO, empty.totalBilled());
        assertEquals(BigDecimal.ZERO, empty.totalPaid());
        assertEquals(BigDecimal.ZERO, empty.totalDebt());
        assertEquals(BigDecimal.ZERO, empty.totalSurplus());
        assertEquals(new BigDecimal("0.00"), empty.collectionRatePercent());
        assertTrue(empty.zeroReceivable());
        assertTrue(empty.details().isEmpty());

        assertEquals(Reason.NOT_FOUND,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-07")).reason());

        // Corrupted empty period: header says 1 invoice but 0 invoice rows exist -> INCOMPLETE_DATA, not false 0!
        exec("UPDATE billing_periods SET so_hoa_don=1 WHERE ky_thu='2026-08'");
        assertEquals(Reason.INCOMPLETE_DATA,
                assertThrows(FinanceReportException.class, () -> dao.readPeriodSnapshot("2026-08")).reason());
    }
}
