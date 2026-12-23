package com.bluemoon.dao;

import com.bluemoon.models.Account;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.FeeKind;
import com.bluemoon.models.FeeRate;
import com.bluemoon.models.FeeStatus;
import com.bluemoon.models.FeeType;
import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.Role;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FeeRateDAOTest {
    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-23T11:30:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private final List<String> events = new ArrayList<>();
    private final List<String> sql = new ArrayList<>();
    private final Map<Integer,Object> binds = new HashMap<>();
    private final Map<Integer,Object> announcementBinds = new HashMap<>();
    private final Map<Integer,Object> rateBinds = new HashMap<>();
    private SQLException failure, announcementFailure;
    private boolean rollbackFailure, commitFailure, missingKey, missingParent, inactive, voluntary, empty, invalidRow;
    private int affected = 1;
    private int announcementAffected = 1;
    private long key = 9;
    private final LocalDate day = LocalDate.of(2026,11,1);
    private FeeRate rate() { return new FeeRate(null,"PHI",new BigDecimal("7000.50"),day,null); }
    @FunctionalInterface interface Call { Object run(String method, Object[] args) throws Throwable; }
    private static <T> T proxy(Class<T> type, Call call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},
                (p,m,a) -> call.run(m.getName(),a)));
    }
    private ResultSet rows(String kind) {
        int[] index = {0};
        return proxy(ResultSet.class,(m,a) -> {
            if (m.equals("close")) { events.add(kind+".close"); return null; }
            if (m.equals("next")) { return ++index[0] == 1 && !(kind.equals("parent") && missingParent)
                    && !(kind.equals("keys") && missingKey) && !(kind.equals("read") && empty)
                    && !kind.equals("predecessor"); }
            if (m.equals("wasNull")) { return false; }
            if (m.equals("getLong")) { return key; }
            if (m.equals("getBigDecimal")) { return invalidRow ? BigDecimal.ZERO : rate().donGia(); }
            if (m.equals("getDate")) { return java.sql.Date.valueOf(day); }
            if (m.equals("getString")) {
                return switch ((String)a[0]) {
                    case "loai_thu" -> voluntary ? "DONG_GOP" : "BAT_BUOC";
                    case "trang_thai" -> inactive ? "NGUNG_AP_DUNG" : "DANG_AP_DUNG";
                    case "ma_loai_thu" -> "PHI";
                    case "ten_loai_thu" -> "Phí dịch vụ";
                    case "phuong_thuc_tinh" -> "THEO_CAN_HO";
                    default -> null;
                };
            }
            return null;
        });
    }
    private Connection connection() {
        events.add("open");
        return proxy(Connection.class,(m,a) -> {
            events.add("connection."+m);
            if (m.equals("commit") && commitFailure) { throw new SQLException("commit uncertain"); }
            if (m.equals("rollback") && rollbackFailure) { throw new SQLException("rollback failed"); }
            if (m.equals("prepareStatement")) {
                String query = (String)a[0]; sql.add(query);
                boolean isRateInsert = query.startsWith("INSERT INTO fee_rates");
                boolean isAnnouncementInsert = query.startsWith("INSERT INTO fee_rate_announcements");
                if (isRateInsert) { assertEquals(Statement.RETURN_GENERATED_KEYS,a[1]); }
                return proxy(PreparedStatement.class,(s,b) -> {
                    events.add("statement."+s);
                    if (s.startsWith("set")) {
                        binds.put((Integer)b[0],b[1]);
                        if (isRateInsert) { rateBinds.put((Integer)b[0],b[1]); }
                        if (isAnnouncementInsert) { announcementBinds.put((Integer)b[0],b[1]); }
                    }
                    if (s.equals("executeQuery")) {
                        if (query.contains("FOR UPDATE")) { return rows("parent"); }
                        if (query.contains("ngay_ap_dung < ?")) { return rows("predecessor"); }
                        return rows("read");
                    }
                    if (s.equals("executeUpdate")) {
                        if (isAnnouncementInsert) {
                            if (announcementFailure != null) { throw announcementFailure; }
                            return announcementAffected;
                        }
                        if (failure != null) { throw failure; }
                        return affected;
                    }
                    if (s.equals("getGeneratedKeys")) { return rows("keys"); }
                    return null;
                });
            }
            return null;
        });
    }
    private FeeRateDAO dao() { return new FeeRateDAO(this::connection, AuditTrail.NONE, FIXED_CLOCK); }
    @Test void insertLocksParentBindsExactlyAndClosesBeforeCommit() throws Exception {
        var saved = dao().insert(rate());
        assertEquals(9L,saved.id()); assertEquals(rate().donGia(),saved.donGia());
        assertTrue(sql.get(0).endsWith("FOR UPDATE"));
        assertTrue(sql.get(1).contains("ngay_ap_dung < ?"));
        assertTrue(sql.get(2).startsWith("INSERT INTO fee_rates"));
        assertTrue(sql.get(3).startsWith("INSERT INTO fee_rate_announcements"));
        assertEquals("PHI",rateBinds.get(1)); assertEquals(rate().donGia(),rateBinds.get(2));
        assertEquals(java.sql.Date.valueOf(day),rateBinds.get(3)); assertEquals(Types.VARCHAR,rateBinds.get(4));
        assertEquals(Timestamp.from(FIXED_INSTANT),announcementBinds.get(10));
        assertTrue(events.indexOf("keys.close") < events.indexOf("connection.commit"));
        assertEquals(4,Collections.frequency(events,"statement.close"));
        assertTrue(events.contains("parent.close")); assertFalse(events.contains("connection.rollback"));
        assertEquals("connection.close",events.get(events.size()-1));
    }
    @Test void missingAnnouncementTableFailsClosedAndRollsBack() {
        announcementFailure = new SQLException("Table 'bluemoon.fee_rate_announcements' doesn't exist", "42S02", 1146);
        SQLException thrown = assertThrows(SQLException.class, () -> dao().insert(rate()));
        assertSame(announcementFailure, thrown);
        assertEquals(1146, thrown.getErrorCode());
        assertEquals("42S02", thrown.getSQLState());
        assertTrue(events.contains("connection.rollback"));
        assertFalse(events.contains("connection.commit"));
        assertEquals("connection.close", events.get(events.size()-1));
    }
    @Test void announcementInsertFailureOrZeroRowsRollsBack() {
        announcementFailure = new SQLException("Lock wait timeout exceeded", "41000", 1205);
        SQLException thrown = assertThrows(SQLException.class, () -> dao().insert(rate()));
        assertEquals(1205, thrown.getErrorCode());
        assertTrue(events.contains("connection.rollback"));
        assertFalse(events.contains("connection.commit"));

        events.clear();
        announcementFailure = null;
        announcementAffected = 0;
        assertThrows(SQLException.class, () -> dao().insert(rate()));
        assertTrue(events.contains("connection.rollback"));
        assertFalse(events.contains("connection.commit"));
    }
    @Test void actorPassedIntoDaoIgnoresMutableSessionContextAndBindsAuditAndAnnouncement() throws Exception {
        Account capturedActor = new Account(42L, "kt01", "Kế toán", Role.ACCOUNTANT);
        AtomicReference<Account> auditedActor = new AtomicReference<>();
        ActorAuditTrail audit = new ActorAuditTrail() {
            @Override
            public void record(Connection c, AuditAction action, String objectId,
                               Map<String, ?> before, Map<String, ?> after) throws SQLException {
                throw new AssertionError("Should use recordForActor with immutable captured actor");
            }
            @Override
            public void recordForActor(Connection c, Account actor, AuditAction action, String objectId,
                                       Map<String, ?> before, Map<String, ?> after) {
                auditedActor.set(actor);
            }
        };
        // Mutable SessionContext is empty/different; DAO must bind the immutable captured actor only.
        var actorDao = new FeeRateDAO(this::connection, audit, FIXED_CLOCK);
        actorDao.insert(rate(), capturedActor);

        assertEquals(42L, announcementBinds.get(9));
        assertSame(capturedActor, auditedActor.get());
        assertEquals(Timestamp.from(FIXED_INSTANT), announcementBinds.get(10));
    }
    @Test void commitAdmissionDenialRollsBackWithoutCommit() {
        Account capturedActor = new Account(42L, "kt01", "Kế toán", Role.ACCOUNTANT);
        var actorDao = new FeeRateDAO(this::connection, AuditTrail.NONE, FIXED_CLOCK);
        assertThrows(com.bluemoon.services.AccessDeniedException.class,
                () -> actorDao.insert(rate(), capturedActor, () -> false));
        assertTrue(events.contains("connection.rollback"));
        assertFalse(events.contains("connection.commit"));
        assertEquals("connection.close", events.get(events.size() - 1));
    }
    @Test void actorOverloadRejectsNullActorOrAdmission() {
        var actorDao = new FeeRateDAO(this::connection, AuditTrail.NONE, FIXED_CLOCK);
        assertThrows(NullPointerException.class, () -> actorDao.insert(rate(), null));
        assertThrows(NullPointerException.class, () -> actorDao.insert(rate(), new Account(1L, "u", "U", Role.ADMIN), null));
        assertTrue(events.isEmpty());
    }
    @Test void initialFeeTypeInsertPreservesInitialRateNoteAndNullPublicAnnouncementReason() throws Exception {
        Account actor = new Account(7L, "admin", "Quản trị", Role.ADMIN);
        var fee = new FeeType("PHI_MOI", "Phí mới", FeeKind.BAT_BUOC,
                ChargeMethod.THEO_CAN_HO, new BigDecimal("50000.00"), FeeStatus.DANG_AP_DUNG);
        var typeDao = new FeeTypeDAO(this::connection, AuditTrail.NONE, FIXED_CLOCK);
        typeDao.insert(fee, day, actor);

        assertEquals("INITIAL", rateBinds.get(4));
        assertEquals(Types.VARCHAR, announcementBinds.get(8));
        assertEquals(7L, announcementBinds.get(9));
        assertEquals(Timestamp.from(FIXED_INSTANT), announcementBinds.get(10));
    }
    @Test void announcementMapRowFailsClosedOnNullPublishedAtOrEffectiveDate() {
        var daoWithNullPublished = new FeeRateAnnouncementDAO(() -> announcementProxy(null, java.sql.Date.valueOf(day)));
        var daoWithNullEffective = new FeeRateAnnouncementDAO(() -> announcementProxy(Timestamp.from(FIXED_INSTANT), null));
        assertThrows(SQLException.class, daoWithNullPublished::listAll);
        assertThrows(SQLException.class, daoWithNullEffective::listAll);
    }
    private Connection announcementProxy(Timestamp publishedAt, java.sql.Date effectiveDate) {
        return proxy(Connection.class, (m, a) -> {
            if ("prepareStatement".equals(m)) {
                return proxy(PreparedStatement.class, (s, b) -> {
                    if ("executeQuery".equals(s)) {
                        int[] idx = {0};
                        return proxy(ResultSet.class, (rm, ra) -> switch (rm) {
                            case "next" -> ++idx[0] == 1;
                            case "getTimestamp" -> publishedAt;
                            case "getDate" -> effectiveDate;
                            case "getLong" -> 1L;
                            case "getBigDecimal" -> new BigDecimal("7000.00");
                            case "getString" -> switch ((String) ra[0]) {
                                case "ma_loai_thu" -> "PHI_DV";
                                case "ten_loai_thu" -> "Phí dịch vụ";
                                case "phuong_thuc_tinh" -> "THEO_DIEN_TICH";
                                default -> null;
                            };
                            default -> null;
                        });
                    }
                    return null;
                });
            }
            return null;
        });
    }
    @Test void vendorFailuresRemainIdenticalAndRollback() {
        for (int code : new int[]{1062,1452,3819,1213,1205}) {
            events.clear(); failure = new SQLException("failure","23000",code);
            var actual = assertThrows(SQLException.class, () -> dao().insert(rate()));
            assertSame(failure,actual); assertEquals(code,actual.getErrorCode()); assertEquals("23000",actual.getSQLState());
            assertTrue(events.contains("connection.rollback")); assertFalse(events.contains("connection.commit"));
            assertEquals("connection.close",events.get(events.size()-1));
        }
    }
    @Test void rejectsIneligibleOrMissingParentBeforeInsert() {
        missingParent=true;
        assertEquals("02000",assertThrows(SQLException.class, () -> dao().insert(rate())).getSQLState());
        missingParent=false; inactive=true;
        assertEquals("45000",assertThrows(SQLException.class, () -> dao().insert(rate())).getSQLState());
        inactive=false; voluntary=true;
        assertEquals("45000",assertThrows(SQLException.class, () -> dao().insert(rate())).getSQLState());
        assertFalse(sql.stream().anyMatch(q -> q.startsWith("INSERT")));
    }
    @Test void generatedKeyAndAffectedRowFailuresRollback() {
        missingKey=true; assertThrows(SQLException.class, () -> dao().insert(rate()));
        missingKey=false; key=0; assertThrows(SQLException.class, () -> dao().insert(rate()));
        key=1; affected=0; assertThrows(SQLException.class, () -> dao().insert(rate()));
        assertEquals(3,Collections.frequency(events,"connection.rollback"));
    }
    @Test void commitFailureDoesNotRetryAndRollbackFailureIsSuppressed() {
        commitFailure=true; rollbackFailure=true;
        var e=assertThrows(SQLException.class, () -> dao().insert(rate()));
        assertEquals(1,e.getSuppressed().length); assertEquals(1,Collections.frequency(events,"open"));
        assertEquals("connection.close",events.get(events.size()-1));
    }
    @Test void historyAndEffectiveReadMappedRowsWithPreparedParameters() throws Exception {
        var history=dao().findHistory("PHI");
        assertEquals(1,history.size()); assertEquals(9L,history.get(0).id());
        assertThrows(UnsupportedOperationException.class, () -> history.clear());
        assertTrue(sql.get(0).endsWith("ORDER BY ngay_ap_dung DESC, id DESC"));
        assertEquals(history.get(0),dao().findEffectiveRate("PHI",day).orElseThrow());
        assertEquals(java.sql.Date.valueOf(day),binds.get(2));
        assertTrue(sql.get(1).contains("ngay_ap_dung <= ? ORDER BY ngay_ap_dung DESC LIMIT 1"));
        assertEquals(2,Collections.frequency(events,"read.close"));
        assertFalse(events.contains("connection.commit"));
        empty=true; assertTrue(dao().findHistory("NONE").isEmpty());
        assertTrue(dao().findEffectiveRate("NONE",day).isEmpty());
    }
    @Test void invalidStoredRowIsSqlFailureAndCloses() {
        invalidRow=true; assertThrows(SQLException.class, () -> dao().findHistory("PHI"));
        assertEquals("connection.close",events.get(events.size()-1));
    }
    @Test void invalidInputsNeverOpenConnectionAndConnectionFailurePropagates() {
        assertThrows(IllegalArgumentException.class, () -> dao().findHistory("' OR 1=1 --"));
        assertThrows(NullPointerException.class, () -> dao().findEffectiveRate("PHI",null));
        assertThrows(NullPointerException.class, () -> dao().insert(null));
        assertThrows(IllegalArgumentException.class, () -> dao().insert(new FeeRate(1L,"PHI",BigDecimal.ONE,day,null)));
        assertTrue(events.isEmpty());
        var e=new SQLException("offline"); var offline=new FeeRateDAO(() -> { throw e; });
        assertSame(e,assertThrows(SQLException.class, () -> offline.insert(rate())));
        assertSame(e,assertThrows(SQLException.class, () -> offline.findHistory("PHI")));
        assertSame(e,assertThrows(SQLException.class, () -> offline.findEffectiveRate("PHI",day)));
    }
}
