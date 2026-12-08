package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.AuditTrail;
import com.bluemoon.models.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static com.bluemoon.services.ResidentResult.Status.*;

/**
 * Prepared executable assertions, NOT a runnable/passing IT suite yet.
 * Dev-1 supplies the concrete subclass after Dev-2 hands off the DAO and migration.
 * Adapter hooks are test fixture construction only; they do not define another production API.
 * No mock repository is allowed here. The abstract class is not discovered as a test run.
 */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST", matches="1")
public abstract class AbstractResidentUpdateMySqlIT {
    protected DatabaseConnection connections;
    protected final Clock clock=Clock.fixed(Instant.parse("2026-12-08T05:00:00Z"),ZoneId.of("Asia/Bangkok"));
    protected record Fixture(ResidentUpdateService service, long headId, long memberId, long foreignMemberId) { }
    private Fixture fixture;

    /** Install agreed migrations, seed two populated households + a committed invoice/line.
     * Use unique adult CCCDs; normal Service -> real DAO with SessionAuditTrail, clock above.
     * The fixture owns its rows and cleans them up in releaseFixture, without disabling FKs. */
    protected abstract Fixture installAndSeed() throws Exception;
    /** Construct the SAME real DAO with a caller-provided audit for fault injection. */
    protected abstract ResidentUpdateService serviceWithAudit(AuditTrail audit) throws Exception;
    protected abstract void releaseFixture() throws Exception;

    @BeforeEach final void connectAndPrepare() throws Exception {
        assertEquals("1",System.getenv("BLUEMOON_US003_IT_ISOLATED"),"Use a dedicated disposable US-003 database");
        connections=new DatabaseConnection(DatabaseConfig.load());
        try(var c=connections.getConnection()) {
            assertTrue(c.getCatalog().endsWith("_test"),"Never use production/demo DB");
            assertEquals(8,c.getMetaData().getDatabaseMajorVersion());
        }
        FeeCategorySessionFixture.use(Role.ADMIN); fixture=installAndSeed();
        assertTrue(read(fixture.headId()).resident().isHead());
        assertFalse(rows("invoices").isEmpty(),"AC01 needs a real committed billing snapshot");
        assertFalse(rows("invoice_lines").isEmpty(),"AC01 needs real invoice lines");
    }
    @AfterEach final void cleanup() throws Exception {
        try {if(fixture!=null) releaseFixture();} finally {FeeCategorySessionFixture.use(null);}
    }
    private ResidentSnapshot read(long id) {var r=fixture.service().get(id);assertTrue(r.isSuccess());return r.data().orElseThrow();}
    private ResidentEditForm edit(ResidentSnapshot s,String name,String cccd) {
        var r=s.resident();return new ResidentEditForm(r.maNhanKhau(),s.version(),name,r.ngaySinh().toString(),r.gioiTinh(),cccd,null,null,false);
    }
    private ResidentEditForm transfer(ResidentSnapshot head,ResidentSnapshot member,boolean confirmed) {
        var r=head.resident();return new ResidentEditForm(r.maNhanKhau(),head.version(),"Nguyễn Minh Bình",r.ngaySinh().toString(),
                r.gioiTinh(),r.soCccd(),member.resident().maNhanKhau(),member.version(),confirmed);
    }
    /** Fresh JDBC reads; captures all columns including whatever version/status migration Dev-2 supplies. */
    private List<Map<String,String>> rows(String table) throws SQLException {
        if(!Set.of("residents","households","apartments","invoices","invoice_lines","audit_logs").contains(table))
            throw new IllegalArgumentException("Unexpected fixture table");
        var result=new ArrayList<Map<String,String>>();
        try(var c=connections.getConnection();var statement=c.createStatement();var rs=statement.executeQuery("SELECT * FROM "+table)) {
            while(rs.next()) {var row=new TreeMap<String,String>();for(int i=1;i<=rs.getMetaData().getColumnCount();i++)
                row.put(rs.getMetaData().getColumnLabel(i),rs.getString(i));result.add(row);}
        }
        result.sort(Comparator.comparing(Object::toString));return result;
    }
    private Map<String,List<Map<String,String>>> state() throws SQLException {
        var result=new TreeMap<String,List<Map<String,String>>>();
        for(var table:List.of("residents","households","apartments","invoices","invoice_lines","audit_logs"))result.put(table,rows(table));
        return result;
    }
    @Test final void ac01PersonalUpdateReadBackAndImmutableBilling() throws Exception {
        var before=read(fixture.memberId());var db=state();
        var result=fixture.service().update(edit(before,"Trần Minh Bình","071990000099"));assertTrue(result.isSuccess());
        var after=read(fixture.memberId());assertEquals("Trần Minh Bình",after.resident().hoTen());assertEquals("071990000099",after.resident().soCccd());
        assertEquals(before.resident().maNhanKhau(),after.resident().maNhanKhau());assertEquals(before.resident().maHo(),after.resident().maHo());
        assertEquals(before.resident().ngayChuyenDen(),after.resident().ngayChuyenDen());
        assertEquals(before.resident().quanHeChuHo(),after.resident().quanHeChuHo());assertTrue(after.version()>before.version());
        var afterRow=rows("residents").stream().filter(r -> r.get("ma_nhan_khau").equals(Long.toString(fixture.memberId()))).findFirst().orElseThrow();
        assertEquals("Trần Minh Bình",afterRow.get("ho_ten"));assertEquals("071990000099",afterRow.get("so_cccd"));
        var beforeRow=db.get("residents").stream().filter(r -> r.get("ma_nhan_khau").equals(Long.toString(fixture.memberId()))).findFirst().orElseThrow();
        // If US-004 has supplied a status column, US-003 must preserve it too.
        for(var key:List.of("trang_thai","residence_status"))if(beforeRow.containsKey(key))assertEquals(beforeRow.get(key),afterRow.get(key));
        for(var table:List.of("households","apartments","invoices","invoice_lines"))assertEquals(db.get(table),rows(table),table);
    }
    @Test final void ac02InvalidMissingAndDuplicateLeaveWholeDatabaseUnchanged() throws Exception {
        var s=read(fixture.headId());var original=s.resident();var db=state();
        for(var form:List.of(edit(s,"",original.soCccd()),edit(s,"Nguyễn An",""),
                edit(s,"Nguyễn An",read(fixture.memberId()).resident().soCccd()),
                new ResidentEditForm(original.maNhanKhau(),s.version(),original.hoTen(),"2026-12-08",original.gioiTinh(),original.soCccd(),null,null,false),
                new ResidentEditForm(original.maNhanKhau(),s.version(),original.hoTen(),original.ngaySinh().toString(),null,original.soCccd(),null,null,false))) {
            var result=fixture.service().update(form);assertTrue(result.status()==VALIDATION_ERROR || result.status()==DUPLICATE);
            assertEquals(db,state(),"Failed validation/duplicate must not change any row/version/audit");
        }
    }
    @Test final void ac03DeniedRolesNeverWriteAndAccountantCanRead() throws Exception {
        var form=edit(read(fixture.memberId()),"Trần Minh Bình","071990000099");var db=state();
        for(var role:Arrays.asList(Role.ACCOUNTANT,Role.RESIDENT,null)) {
            FeeCategorySessionFixture.use(role);assertThrows(AccessDeniedException.class,() -> fixture.service().update(form));
            assertEquals(db,state());if(role==Role.ACCOUNTANT)assertTrue(fixture.service().get(fixture.memberId()).isSuccess());
        }
    }
    @Test final void ac04SecondRequestWithSameVersionIsStale() throws Exception {
        var s=read(fixture.memberId());assertTrue(fixture.service().update(edit(s,"Trần Minh Bình","071990000099")).isSuccess());
        var committed=state();assertEquals(CONFLICT,fixture.service().update(edit(s,"Trần Minh Nam","071990000098")).status());assertEquals(committed,state());
    }
    @Test final void ac04ConcurrentConnectionsHaveOneWinner() throws Exception {
        var s=read(fixture.memberId());var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(() -> {assertTrue(start.await(5,TimeUnit.SECONDS));return fixture.service().update(edit(s,"Trần Minh Bình","071990000099"));});
            var second=pool.submit(() -> {assertTrue(start.await(5,TimeUnit.SECONDS));return fixture.service().update(edit(s,"Trần Minh Nam","071990000098"));});
            start.countDown();var results=List.of(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter(ResidentResult::isSuccess).count());assertEquals(1,results.stream().filter(r -> r.status()==CONFLICT).count());
            assertEquals(results.stream().filter(ResidentResult::isSuccess).findFirst().orElseThrow().data().orElseThrow(),read(fixture.memberId()));
        } finally {start.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test final void ac05InvalidConfirmationAndForeignReplacementDoNotWrite() throws Exception {
        var head=read(fixture.headId());var member=read(fixture.memberId());var db=state();
        for(var form:List.of(transfer(head,member,false),transfer(head,head,true),transfer(head,read(fixture.foreignMemberId()),true))) {
            assertEquals(VALIDATION_ERROR,fixture.service().update(form).status());assertEquals(db,state());
        }
    }
    @Test final void ac05StaleReplacementDoesNotPartiallyChangeHead() throws Exception {
        var head=read(fixture.headId());var member=read(fixture.memberId());
        assertTrue(fixture.service().update(edit(member,"Trần Minh Bình","071990000099")).isSuccess());var committed=state();
        assertEquals(CONFLICT,fixture.service().update(transfer(head,member,true)).status());assertEquals(committed,state());
    }
    @Test final void ac05ConfirmedTransferChangesTwoVersionsAndKeepsOneHead() throws Exception {
        var head=read(fixture.headId());var member=read(fixture.memberId());
        assertTrue(fixture.service().update(transfer(head,member,true)).isSuccess());
        var old=read(fixture.headId());var next=read(fixture.memberId());assertEquals(RelationToHead.KHAC,old.resident().quanHeChuHo());
        assertEquals(RelationToHead.CHU_HO,next.resident().quanHeChuHo());assertTrue(old.version()>head.version());assertTrue(next.version()>member.version());
        assertEquals(1,rows("residents").stream().filter(r -> head.resident().maHo().equals(r.get("ma_ho")) && "CHU_HO".equals(r.get("quan_he_chu_ho"))).count());
    }
    @Test final void ac05Us002HeadReplacementInvalidatesAnOpenUs003Editor() throws Exception {
        var head=read(fixture.headId());var household=head.resident().maHo();
        var added=fixture.service().createForHousehold(new ResidentForm(household,"Nguyễn Minh Nam","1991-01-01",Gender.NAM,
                "071991000097",RelationToHead.CHU_HO,"2024-01-01"),head.resident().maNhanKhau());
        assertTrue(added.isSuccess());assertTrue(read(fixture.headId()).version()>head.version());var committed=state();
        assertEquals(CONFLICT,fixture.service().update(edit(head,"Nguyễn Minh Bình",head.resident().soCccd())).status());
        assertEquals(committed,state());assertEquals(1,rows("residents").stream()
                .filter(r -> household.equals(r.get("ma_ho")) && "CHU_HO".equals(r.get("quan_he_chu_ho"))).count());
    }
    @Test final void ac06AuditHasSessionActorBeforeAfterAndMaskedPii() throws Exception {
        var before=read(fixture.headId());var member=read(fixture.memberId());
        var ids=new HashSet<String>();rows("audit_logs").forEach(r -> ids.add(r.get("id")));
        assertTrue(fixture.service().update(transfer(before,member,true)).isSuccess());
        var logs=rows("audit_logs").stream().filter(r -> !ids.contains(r.get("id"))).toList();assertEquals(2,logs.size());
        assertEquals(Set.of("RESIDENT_UPDATE","HOUSEHOLD_HEAD_CHANGE"),new HashSet<>(logs.stream().map(r -> r.get("action")).toList()));
        for(var row:logs) {assertEquals("71",row.get("actor_user_id"));assertEquals("ADMIN",row.get("actor_role"));assertNotNull(row.get("occurred_at"));assertEquals("SUCCESS",row.get("outcome"));}
        var update=logs.stream().filter(r -> r.get("action").equals("RESIDENT_UPDATE")).findFirst().orElseThrow();
        assertEquals(Long.toString(fixture.headId()),update.get("object_id"));
        for(var payload:List.of(update.get("before_data"),update.get("after_data"))) {
            assertFalse(payload.contains(before.resident().hoTen()));assertFalse(payload.contains("Nguyễn Minh Bình"));
            assertFalse(payload.contains(before.resident().ngaySinh().toString()));assertFalse(payload.contains(before.resident().soCccd()));
            assertTrue(payload.contains("nam_sinh"));assertTrue(payload.contains("***"));
        }
        var change=logs.stream().filter(r -> r.get("action").equals("HOUSEHOLD_HEAD_CHANGE")).findFirst().orElseThrow();
        assertEquals(before.resident().maHo(),change.get("object_id"));assertTrue(change.get("before_data").contains("ma_chu_ho_cu"));
        assertTrue(change.get("after_data").contains("ma_chu_ho_moi"));assertEquals("Nguyễn Minh Bình",read(fixture.headId()).resident().hoTen());
        assertEquals(before.resident().soCccd(),read(fixture.headId()).resident().soCccd(),"Audit redaction must not alter business data");
    }
    @Test final void ac06FailureOnFirstAuditRollsBackPersonalUpdate() throws Exception {
        var s=read(fixture.memberId());var db=state();var calls=new AtomicInteger();
        var service=serviceWithAudit((c,a,id,before,after) -> {assertFalse(c.getAutoCommit());calls.incrementAndGet();throw new SQLException("forced audit failure");});
        assertEquals(SYSTEM_ERROR,service.update(edit(s,"Trần Minh Bình","071990000099")).status());assertEquals(1,calls.get());assertEquals(db,state());
    }
    @Test final void ac06SecondAuditFailureRollsBackHeadFieldsVersionsAndFirstLog() throws Exception {
        var head=read(fixture.headId());var member=read(fixture.memberId());var db=state();var calls=new AtomicInteger();var real=new SessionAuditTrail();
        var service=serviceWithAudit((c,a,id,before,after) -> {
            assertFalse(c.getAutoCommit());if(calls.incrementAndGet()==2)throw new SQLException("forced second audit failure");
            real.record(c,a,id,before,after);
        });
        assertEquals(SYSTEM_ERROR,service.update(transfer(head,member,true)).status());assertEquals(2,calls.get());assertEquals(db,state());
    }
    @Test final void ac06SessionLostAtAuditBoundaryRollsBackBusinessWrite() throws Exception {
        var s=read(fixture.memberId());var db=state();var calls=new AtomicInteger();var real=new SessionAuditTrail();
        var service=serviceWithAudit((c,a,id,before,after) -> {calls.incrementAndGet();SessionContext.clear();real.record(c,a,id,before,after);});
        assertEquals(SYSTEM_ERROR,service.update(edit(s,"Trần Minh Bình","071990000099")).status());
        assertEquals(1,calls.get());assertEquals(db,state());
    }
}
