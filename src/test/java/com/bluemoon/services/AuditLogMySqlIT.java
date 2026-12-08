package com.bluemoon.services;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.controllers.FeeCategoryModule;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.dao.AuditTrail;
import com.bluemoon.dao.DuplicateRecordException;
import com.bluemoon.dao.FeeRateDAO;
import com.bluemoon.dao.FeeTypeDAO;
import com.bluemoon.dao.HouseholdDAO;
import com.bluemoon.dao.ReceiptDAO;
import com.bluemoon.dao.ResidentDAO;
import com.bluemoon.dao.ResidentRepository;
import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

/** US-019 on a disposable *_test schema: real DAOs, real triggers, real session actor. */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
@Timeout(60)
class AuditLogMySqlIT {
    private static final Account ADMIN = new Account(81, "audit-admin", "Quản Trị Viên", Role.ADMIN);
    private static final Account ACCOUNTANT = new Account(82, "audit-acc", "Kế Toán", Role.ACCOUNTANT);
    private static DatabaseConnection db;
    private final SessionAuditTrail audit = new SessionAuditTrail();
    private final AuditService service = new AuditServiceImpl(new AuditLogDAO(db), new RoleBasedAuthorizationService(null));

    @BeforeAll static void schema() throws Exception {
        db = new DatabaseConnection(DatabaseConfig.load());
        for (var path : List.of("database/schema.sql", "database/migrations/us001_household_apartment.sql",
                "database/migrations/us002_residents.sql", "database/migrations/us005_fee_types.sql",
                "database/migrations/us006_fee_rates.sql", "database/migrations/us007_billing.sql",
                "database/migrations/us008_receipts.sql", "database/migrations/us019_audit_log.sql")) {
            var text = Files.readString(Path.of(path)).replaceAll("(?m)^\\s*--.*$", "");
            for (var command : text.split(";")) { if (!command.isBlank()) { sql(command); } }
        }
    }

    static void sql(String command) throws SQLException {
        try (var c = db.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"), "Disposable test schema only");
            try (var s = c.createStatement()) { s.execute(command); }
        }
    }

    static long count(String query) throws SQLException {
        try (var c = db.getConnection(); var s = c.createStatement(); var r = s.executeQuery(query)) {
            r.next();
            return r.getLong(1);
        }
    }

    @BeforeEach void clean() throws SQLException {
        // TRUNCATE does not fire the append-only DELETE trigger.
        sql("TRUNCATE TABLE audit_logs");
        for (var table : List.of("phieu_thu", "apartment_credit", "invoice_lines", "invoices", "billing_periods",
                "residents", "households", "apartments", "fee_rates", "fee_types")) { sql("DELETE FROM " + table); }
        sql("INSERT IGNORE INTO users(id,username,password_hash,ho_ten,role) VALUES"
                + "(81,'audit-admin','x','Audit Admin','ADMIN'),(82,'audit-acc','x','Audit Acc','ACCOUNTANT')");
        SessionContext.setCurrentUser(ADMIN);
    }

    @AfterEach void logout() { SessionContext.clear(); }

    @AfterAll static void dropReceiptTables() throws SQLException {
        // Same cleanup as ReceiptMySqlIT: other ITs drop invoices and must not meet phieu_thu's FK.
        for (var table : List.of("phieu_thu", "apartment_credit")) { sql("DROP TABLE IF EXISTS " + table); }
    }

    private static HouseholdProfile household(String maHo, String soCanHo) {
        return new HouseholdProfile(new Apartment(soCanHo, 3, new BigDecimal("70.50"), ApartmentStatus.DANG_O),
                new Household(maHo, soCanHo, LocalDate.of(2024, 1, 1)));
    }

    private AuditPage all() {
        return service.search(new AuditQuery(null, null, null, 1, 100)).data().orElseThrow();
    }

    @Test void ac01HouseholdCreateAndUpdateLogSessionActorActionObjectAndBeforeAfter() throws Exception {
        var dao = new HouseholdDAO(db, audit);
        dao.insert(household("HK-A1", "P0101"));
        assertTrue(dao.update("HK-A1", 4, new BigDecimal("71.00"), LocalDate.of(2024, 1, 2), ApartmentStatus.DANG_O));
        var rows = all().items();
        assertEquals(2, rows.size());
        var update = rows.get(0);
        assertEquals(AuditAction.HOUSEHOLD_UPDATE, update.action());
        assertEquals("HOUSEHOLD", update.objectType());
        assertEquals("HK-A1", update.objectId());
        assertEquals(81, update.actorUserId());
        assertEquals("audit-admin", update.actorUsername());
        assertEquals(Role.ADMIN, update.actorRole());
        assertEquals(AuditOutcome.SUCCESS, update.outcome());
        assertTrue(update.beforeData().contains("\"tang\": \"3\""), update.beforeData());
        assertTrue(update.afterData().contains("\"tang\": \"4\""), update.afterData());
        assertEquals(AuditAction.HOUSEHOLD_CREATE, rows.get(1).action());
        assertNull(rows.get(1).beforeData());
        assertTrue(Math.abs(update.occurredAt().getEpochSecond() - Instant.now().getEpochSecond()) < 60);
    }

    @Test void ac06ResidentAndHeadChangeStoreNoFullNameBirthDateOrCccd() throws Exception {
        new HouseholdDAO(db, audit).insert(household("HK-B1", "P0201"));
        var residents = new ResidentDAO(db, audit);
        var first = (ResidentRepository.Added) residents.insert(new Resident(0, "HK-B1", "Nguyễn Văn An",
                LocalDate.of(1990, 5, 17), Gender.NAM, "001099012345", RelationToHead.CHU_HO, LocalDate.of(2024, 1, 1)),
                ResidentRepository.HeadPolicy.REJECT_IF_HEAD_EXISTS, null);
        residents.insert(new Resident(0, "HK-B1", "Trần Thị Bình", LocalDate.of(1992, 2, 3), Gender.NU, "001199054321",
                RelationToHead.CHU_HO, LocalDate.of(2024, 1, 1)),
                ResidentRepository.HeadPolicy.REPLACE_HEAD_IF_UNCHANGED, first.resident().maNhanKhau());
        try (var c = db.getConnection(); var s = c.createStatement();
             var r = s.executeQuery("SELECT CONCAT_WS('|', before_data, after_data) FROM audit_logs")) {
            while (r.next()) {
                var data = r.getString(1);
                for (var leak : List.of("Nguyễn Văn An", "Trần Thị Bình", "1990-05-17", "001099012345", "001199054321")) {
                    assertFalse(data.contains(leak), leak + " leaked: " + data);
                }
            }
        }
        try (var c = db.getConnection(); var s = c.prepareStatement(
                "SELECT CONCAT_WS('|', ho_ten, ngay_sinh, so_cccd) FROM residents WHERE ma_nhan_khau = ?")) {
            s.setLong(1, first.resident().maNhanKhau());
            try (var r = s.executeQuery()) {
                assertTrue(r.next());
                assertEquals("Nguyễn Văn An|1990-05-17|001099012345", r.getString(1), "business row must stay unmasked");
            }
        }
        var actions = all().items().stream().map(AuditEntry::action).toList();
        assertEquals(List.of(AuditAction.HOUSEHOLD_HEAD_CHANGE, AuditAction.RESIDENT_CREATE,
                AuditAction.RESIDENT_CREATE, AuditAction.HOUSEHOLD_CREATE), actions);
        assertTrue(all().items().get(1).afterData().contains("*********321"));
    }

    @Test void ac05AuditFailureRollsTheBusinessWriteBack() throws Exception {
        AuditTrail broken = (c, a, id, before, after) -> { throw new SQLException("audit down"); };
        assertThrows(SQLException.class, () -> new HouseholdDAO(db, broken).insert(household("HK-C1", "P0301")));
        assertEquals(0, count("SELECT COUNT(*) FROM households"));
        assertEquals(0, count("SELECT COUNT(*) FROM apartments"));
        SessionContext.clear(); // no session: the real trail refuses, the write rolls back
        assertThrows(SQLException.class, () -> new HouseholdDAO(db, audit).insert(household("HK-C2", "P0302")));
        assertEquals(0, count("SELECT COUNT(*) FROM households"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_logs"));
    }

    @Test void productionWiringAuditsFeeCategoryAndRateWritesOnce() throws Exception {
        var fees = FeeCategoryModule.createService(db);
        var created = fees.createFeeType(new FeeTypeForm("AUD_FEE", "Phí kiểm thử", FeeKind.BAT_BUOC,
                ChargeMethod.THEO_CAN_HO, "100000", FeeStatus.DANG_AP_DUNG, LocalDate.of(2026, 1, 1)));
        assertTrue(created.isSuccess(), created.message());
        new FeeRateDAO(db, audit).insert(new FeeRate(null, "AUD_FEE", new BigDecimal("120000"), LocalDate.of(2026, 2, 1), null));
        assertTrue(new FeeTypeDAO(db, audit).update(new FeeType("NO_SUCH", "x", FeeKind.BAT_BUOC,
                ChargeMethod.THEO_CAN_HO, BigDecimal.ONE, FeeStatus.DANG_AP_DUNG)).isEmpty());
        var actions = all().items().stream().map(AuditEntry::action).toList();
        assertEquals(List.of(AuditAction.FEE_RATE_CREATE, AuditAction.FEE_TYPE_CREATE), actions);
    }

    @Test void replayedPaymentRequestWritesNoSecondAuditRow() throws Exception {
        sql("INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('P0909',9,80,'DANG_O')");
        sql("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('HK-9','P0909','2020-01-01')");
        sql("INSERT INTO billing_periods(ky_thu,han_nop,created_by,created_at) VALUES('2026-11','2026-11-30',81,NOW())");
        sql("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,han_nop,created_at)"
                + " VALUES('HD-9','2026-11','HK-9','P0909',80,1,500000,'2026-11-30',NOW())");
        SessionContext.setCurrentUser(ACCOUNTANT);
        var receipts = new ReceiptDAO(db, audit);
        var id = UUID.randomUUID().toString();
        var input = new Receipt("PENDING", id, "HD-9", "Lê Văn Cường", new BigDecimal("100000"), LocalDate.of(2026, 11, 8),
                PaymentMethod.TIEN_MAT, null, 82, Instant.parse("2026-11-08T10:00:00Z"));
        assertFalse(receipts.record(input).replay());
        assertTrue(receipts.record(input).replay());
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE action = 'PAYMENT_RECORD'"));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_logs WHERE after_data LIKE '%Cường%'"));
    }

    @Test void ac03FilterByUserAndBangkokDaysNewestFirstWithPaging() throws Exception {
        var at = List.of("2026-12-07T16:59:59Z", "2026-12-07T17:00:00Z", "2026-12-08T16:59:59Z", "2026-12-08T17:00:00Z");
        for (int i = 0; i < at.size(); i++) {
            var actor = i % 2 == 0 ? ADMIN : ACCOUNTANT;
            var trail = new SessionAuditTrail(() -> Optional.of(actor), Clock.fixed(Instant.parse(at.get(i)), ZoneOffset.UTC));
            new AuditLogDAO(db).append(trail.entry(AuditAction.DATA_BACKUP, "B" + i, AuditOutcome.SUCCESS, null, null));
        }
        var day = LocalDate.of(2026, 12, 8); // Bangkok day = [2026-12-07T17:00Z, 2026-12-08T17:00Z)
        var page = service.search(new AuditQuery(null, day, day, 1, 100)).data().orElseThrow();
        assertEquals(List.of("B2", "B1"), page.items().stream().map(AuditEntry::objectId).toList());
        var mine = service.search(new AuditQuery(" AUDIT-ADMIN ", null, null, 1, 1)).data().orElseThrow();
        assertEquals(2, mine.total());
        assertEquals(2, mine.pageCount());
        assertEquals("B2", mine.items().get(0).objectId());
        assertEquals("B0", service.search(new AuditQuery("audit-admin", null, null, 2, 1)).data().orElseThrow().items().get(0).objectId());
        var none = service.search(new AuditQuery("nobody", null, null, 1, 20));
        assertTrue(none.isSuccess());
        assertEquals(0, none.data().orElseThrow().total());
        assertTrue(none.data().orElseThrow().items().isEmpty());
    }

    @Test void ac02AccountantCannotReadLog() throws Exception {
        new HouseholdDAO(db, audit).insert(household("HK-D1", "P0401"));
        SessionContext.setCurrentUser(ACCOUNTANT);
        assertThrows(AccessDeniedException.class, () -> service.search(AuditQuery.firstPage(null, null, null)));
    }

    @Test void auditRowsAreAppendOnly() throws Exception {
        new HouseholdDAO(db, audit).insert(household("HK-E1", "P0501"));
        var update = assertThrows(SQLException.class, () -> sql("UPDATE audit_logs SET actor_username = 'x'"));
        assertTrue(update.getMessage().contains("append-only"));
        assertThrows(SQLException.class, () -> sql("DELETE FROM audit_logs"));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs WHERE actor_username = 'audit-admin'"));
    }

    @Test void duplicateHouseholdWritesNoAuditRow() throws Exception {
        var dao = new HouseholdDAO(db, audit);
        dao.insert(household("HK-F1", "P0601"));
        assertThrows(DuplicateRecordException.class, () -> dao.insert(household("HK-F1", "P0602")));
        assertEquals(1, count("SELECT COUNT(*) FROM audit_logs"));
    }
}
