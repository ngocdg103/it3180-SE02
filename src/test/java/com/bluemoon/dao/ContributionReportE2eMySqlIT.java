package com.bluemoon.dao;

import com.bluemoon.config.*;
import com.bluemoon.controllers.*;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import com.bluemoon.views.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.Parent;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Real JavaFX -> gateway -> service -> DAO -> isolated MySQL8; no mock report responses. */
@EnabledIfEnvironmentVariable(named = "BLUEMOON_MYSQL_TEST", matches = "1")
class ContributionReportE2eMySqlIT {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T03:00:00Z"), ContributionReportDAO.ZONE);
    private static DatabaseConnection db;
    private final ContributionReportMySqlIT fixture = new ContributionReportMySqlIT();
    private AutoCloseable module;
    private Parent view;
    private javafx.beans.value.ObservableBooleanValue busy;
    private final AtomicReference<ContributionReportGateway.Result> observed = new AtomicReference<>();
    private final AtomicInteger calls = new AtomicInteger();

    @BeforeAll static void start() throws Exception {
        ContributionReportMySqlIT.connect(); // checks *_test and MySQL major version before any mutation
        db = new DatabaseConnection(DatabaseConfig.load());
        var ready = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); ready.complete(null); }); }
        catch (IllegalStateException running) { ready.complete(null); }
        ready.get(10, TimeUnit.SECONDS);
    }

    @BeforeEach void seed() throws Exception { fixture.resetSchemaAndSeedFixture(); }
    @AfterEach void close() throws Exception {
        if (module != null) fx(() -> { try { module.close(); } catch (Exception e) { throw new RuntimeException(e); } });
        fixture.cleanupSession();
    }

    private void open() throws Exception {
        fx(() -> {
            var real = ContributionReportModule.open(db);
            module = real; view = real.view(); busy = real.busyProperty(); new Scene(view, 1100, 700);
        });
    }

    /** Observation only: delegates every request to the actual service/DAO and never fabricates a response. */
    private void open(ContributionReportRepository repository) throws Exception {
        var real = new ContributionReportGatewayAdapter(ContributionReportServiceImpl.using(repository));
        fx(() -> {
            var controller = new ContributionReportController(filter -> {
                assertFalse(Platform.isFxApplicationThread());
                calls.incrementAndGet();
                var result = real.summarizeCampaign(filter); observed.set(result); return result;
            }, CLOCK);
            module = controller; view = controller.view(); busy = controller.busyProperty(); new Scene(view, 1100, 700);
        });
    }

    private <T> T node(String suffix) { return (T) view.lookup("#report" + suffix); }
    private void submit(String campaign, String from, String to, String household) throws Exception {
        observed.set(null);
        fx(() -> {
            this.<TextField>node("CampaignCode").setText(campaign);
            this.<TextField>node("FromDate").setText(from);
            this.<TextField>node("ToDate").setText(to);
            this.<TextField>node("HouseholdCode").setText(household);
            this.<Button>node("Load").fire();
        });
        awaitIdle();
    }
    private void awaitIdle() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            var idle = new AtomicBoolean(); fx(() -> idle.set(!busy.get()));
            if (idle.get()) return;
            Thread.sleep(20);
        }
        fail("UI query did not complete");
    }
    private void displayed(long count, String total) throws Exception {
        fx(() -> {
            assertEquals("Số giao dịch: " + count, this.<Label>node("TransactionCount").getText());
            assertEquals("Tổng tiền: " + total + " VNĐ", this.<Label>node("TotalAmount").getText());
            assertEquals(count, this.<TableView<?>>node("DetailTable").getItems().size());
        });
    }
    private void cleared() throws Exception {
        fx(() -> {
            assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
            assertTrue(this.<TableView<?>>node("HouseholdTable").getItems().isEmpty());
        });
    }

    @Test void r20T01T02T03T12_realModuleFiltersMetadataPrivacyAndEmpty() throws Exception {
        execute("INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES (71,'acc-it','test-only','Accountant','ACCOUNTANT')");
        execute("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) "
                + "VALUES ('2026-12','2026-12-31','DA_PHAT_HANH',1,0,990000,71,UTC_TIMESTAMP(6))");
        execute("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,da_thanh_toan,trang_thai,han_nop,created_at) "
                + "VALUES ('HD-1','2026-12','H1','P0101',50,1,990000,990000,'DA_DONG_DU','2026-12-31',UTC_TIMESTAMP(6))");
        execute("INSERT INTO phieu_thu(ma_phieu_thu,request_id,ma_hoa_don,nguoi_nop,so_tien_nop,ngay_nop,hinh_thuc,created_by,created_at) "
                + "VALUES ('PT-1',UUID(),'HD-1','Receipt payer',990000,'2026-12-10','TIEN_MAT',71,UTC_TIMESTAMP(6))");
        execute("INSERT INTO apartment_credit(so_can_ho,so_du) VALUES ('P0101',333000)");
        String before = dump();
        open();
        submit("C_A", "", "", ""); displayed(3, "400,000");
        fx(() -> {
            assertEquals(5, this.<TableView<?>>node("DetailTable").getColumns().size());
            assertEquals(List.of("H1", "H2"), this.<TableView<ContributionReportGateway.HouseholdGroup>>node("HouseholdTable")
                    .getItems().stream().map(ContributionReportGateway.HouseholdGroup::householdCode).toList());
            String header = this.<Label>node("Header").getText();
            assertTrue(header.contains("2026-12-01 .. 2026-12-31")); assertTrue(header.contains("Snapshot:"));
        });
        submit("C_A", "2026-12-01", "2026-12-15", ""); displayed(2, "350,000");
        submit("C_A", "2026-12-16", "2026-12-16", "H2"); displayed(1, "50,000");
        fx(() -> assertTrue(this.<Label>node("Header").getText().contains("Hộ: H2")));
        submit("C_A", "", "", "H3"); displayed(0, "0");
        assertEquals(before,dump(),"Report requests must not change business/audit/US008 data");
        execute("INSERT INTO contribution_campaigns VALUES ('EMPTY','Empty','2026-12-01','2026-12-31')");
        submit("EMPTY", "", "", ""); displayed(0, "0");
    }

    @Test void r20T04_uuidReplayNewUuidPendingAndAuditOnlyFailures() throws Exception {
        open();
        record(new Contribution(UUID.fromString("11111111-1111-4111-8111-111111111111"), "C_A", "H1",
                new BigDecimal("100000"), LocalDate.of(2026,12,1), "Payer A", "Note A"));
        submit("C_A", "", "", ""); displayed(3, "400,000");
        record(new Contribution(UUID.randomUUID(), "C_A", "H1", new BigDecimal("25000"), LocalDate.of(2026,12,16), "Payer D", null));
        try (var writer = db.getConnection()) {
            writer.setTransactionIsolation(java.sql.Connection.TRANSACTION_READ_COMMITTED);
            writer.setAutoCommit(false);
            new ContributionDAO(new SessionAuditTrail(), CLOCK).record(writer, new Contribution(UUID.randomUUID(), "C_A", "H2",
                    new BigDecimal("888000"), LocalDate.of(2026,12,16), "Pending", null));
            submit("C_A", "", "", ""); displayed(4, "425,000"); writer.rollback();
        }
        execute("INSERT INTO audit_logs(occurred_at,actor_user_id,actor_username,actor_role,action,object_type,object_id,outcome) "
                + "VALUES (UTC_TIMESTAMP(6),71,'test','ACCOUNTANT','CONTRIBUTION_RECORD','CONTRIBUTION',UUID(),'FAILED')");
        submit("C_A", "", "", ""); displayed(4, "425,000");
    }

    @Test void r20T05_concurrentCommitMaintainsOneSnapshotThroughUi() throws Exception {
        var once = new AtomicBoolean();
        open(new ContributionReportDAO(db::getConnection, CLOCK, (connection, stage) -> {
            if (stage == ContributionReportDAO.SnapshotStage.AFTER_CAMPAIGN_READ && once.compareAndSet(false,true))
                record(new Contribution(UUID.randomUUID(), "C_A", "H1", new BigDecimal("25000"), LocalDate.of(2026,12,16), "Concurrent", null));
        }));
        submit("C_A", "", "", ""); displayed(3, "400,000");
        assertEquals(CLOCK.instant(), observed.get().report().asOf());
        submit("C_A", "", "", ""); displayed(4, "425,000");
    }

    @Test void r20T06T07_missingCampaignHouseholdAndInvalidInputsClearSuccess() throws Exception {
        open(new ContributionReportDAO(db, CLOCK));
        submit("C_A", "", "", ""); displayed(3, "400,000");
        for (String code : List.of("MISSING", "c_a")) {
            submit(code, "", "", ""); assertEquals(ContributionReportGateway.Outcome.NOT_FOUND, observed.get().outcome()); cleared();
        }
        submit("C_A", "", "", "MISSING"); assertEquals(ContributionReportGateway.Outcome.NOT_FOUND, observed.get().outcome());
        submit("C_A", "2026-11-30", "2026-12-15", "");
        assertEquals(ContributionReportGateway.Outcome.VALIDATION_ERROR, observed.get().outcome()); cleared();
        int before = calls.get();
        for (String[] f : List.of(new String[]{"C_A","2025-02-29","2025-03-01"},
                new String[]{"C_A","2026-12-16","2026-12-17"}, new String[]{"C_A","2026-12-16",""},
                new String[]{"x".repeat(21),"",""}, new String[]{" C_A","",""})) {
            submit(f[0],f[1],f[2],""); cleared();
        }
        assertEquals(before, calls.get());
    }

    @Test void r20T08_missingAuditAndUnsupportedStateAreIncompleteEvenWhenFilteredOut() throws Exception {
        open(new ContributionReportDAO(db, CLOCK));
        execute("DROP TRIGGER IF EXISTS trg_audit_logs_no_update");
        execute("UPDATE audit_logs SET outcome='FAILED' WHERE object_id='11111111-1111-4111-8111-111111111111'");
        submit("C_A", "", "", "H3");
        assertEquals(ContributionReportGateway.Outcome.INCOMPLETE_DATA, observed.get().outcome()); cleared();
        execute("DROP TRIGGER IF EXISTS trg_audit_logs_no_update");
        execute("UPDATE audit_logs SET outcome='SUCCESS' WHERE object_id='11111111-1111-4111-8111-111111111111'");
        execute("ALTER TABLE contributions ADD COLUMN status VARCHAR(20) DEFAULT 'CANCELLED'");
        submit("C_A", "2026-12-16", "2026-12-16", "H2");
        assertEquals(ContributionReportGateway.Outcome.INCOMPLETE_DATA, observed.get().outcome()); cleared();
    }

    @Test void r20T09_duplicateAuditExact20DigitTotal() throws Exception {
        execute("UPDATE contributions SET amount=9999999999999999999 WHERE request_id='11111111-1111-4111-8111-111111111111'");
        execute("UPDATE contributions SET amount=1 WHERE request_id='22222222-2222-4222-8222-222222222222'");
        execute("INSERT INTO audit_logs(occurred_at,actor_user_id,actor_username,actor_role,action,object_type,object_id,outcome) "
                + "VALUES (UTC_TIMESTAMP(6),71,'test','ACCOUNTANT','CONTRIBUTION_RECORD','CONTRIBUTION','11111111-1111-4111-8111-111111111111','SUCCESS')");
        open(); submit("C_A", "", "", "H1"); displayed(2, "10,000,000,000,000,000,000");
    }

    @Test void r20T10_rbacBeforeDatabaseAndSameAuthorizedScope() throws Exception {
        var reads = new AtomicInteger();
        ContributionReportRepository real = new ContributionReportDAO(db, CLOCK);
        ContributionReportRepository counted = filter -> { reads.incrementAndGet(); return real.readSnapshot(filter); };
        var gateway = new ContributionReportGatewayAdapter(ContributionReportServiceImpl.using(counted));
        for (Role role : new Role[]{null, Role.RESIDENT}) {
            FeeCategorySessionFixture.use(role);
            assertEquals(ContributionReportGateway.Outcome.DENIED, gateway.summarizeCampaign(new ContributionReportGateway.Filter("C_A",null,null,null)).outcome());
        }
        assertEquals(0, reads.get());
        for (Role role : List.of(Role.ADMIN,Role.ACCOUNTANT)) {
            FeeCategorySessionFixture.use(role); open(counted); submit("C_A","","",""); displayed(3,"400,000");
            fx(() -> { try { module.close(); } catch (Exception e) { throw new RuntimeException(e); } });
        }
        assertEquals(2, reads.get());
    }

    @Test void r20T11_logoutReloginDuringActualQueryDiscardsOldResponse() throws Exception {
        String before = dump();
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var completed = new CountDownLatch(1);
        var dao = new ContributionReportDAO(db::getConnection, CLOCK, (connection,stage) -> {
            if (stage == ContributionReportDAO.SnapshotStage.AFTER_CAMPAIGN_READ) {
                entered.countDown();
                // JDBC may ignore cancellation; deliberately finish the actual read after the session changes.
                boolean done = false;
                long deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
                while (!done && System.nanoTime()<deadline) {
                    try { done=release.await(100,TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
                }
            }
        });
        open(filter -> { try { return dao.readSnapshot(filter); } finally { completed.countDown(); } });
        fx(() -> { this.<TextField>node("CampaignCode").setText("C_A"); this.<Button>node("Load").fire(); });
        try {
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            FeeCategorySessionFixture.use(null); FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        } finally { release.countDown(); }
        assertTrue(completed.await(10,TimeUnit.SECONDS)); awaitIdle(); cleared();
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(observed.get()==null && System.nanoTime()<deadline) Thread.sleep(20);
        assertNotNull(observed.get()); assertEquals(ContributionReportGateway.Outcome.DENIED,observed.get().outcome());
        fx(() -> assertTrue(view.isDisabled()));
        assertEquals(before,dump());
    }

    @Test void r20T13_filterChangeAndDisposeDuringActualJdbcReadDiscardResults() throws Exception {
        for (boolean dispose : List.of(false,true)) {
            var entered=new CountDownLatch(1); var release=new CountDownLatch(1); var completed=new CountDownLatch(1);
            var dao=new ContributionReportDAO(db::getConnection,CLOCK,(connection,stage) -> {
                if(stage==ContributionReportDAO.SnapshotStage.AFTER_CAMPAIGN_READ) {
                    entered.countDown();
                    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
                    while(release.getCount()>0 && System.nanoTime()<deadline) {
                        try { release.await(100,TimeUnit.MILLISECONDS); } catch(InterruptedException ignored) { }
                    }
                }
            });
            open(filter -> {try{return dao.readSnapshot(filter);}finally{completed.countDown();}});
            fx(() -> {this.<TextField>node("CampaignCode").setText("C_A");this.<Button>node("Load").fire();});
            try {
                assertTrue(entered.await(5,TimeUnit.SECONDS));
                fx(() -> {
                    assertTrue(busy.get());
                    if(dispose) {try{module.close();}catch(Exception e){throw new RuntimeException(e);}}
                    else this.<TextField>node("HouseholdCode").setText("H2");
                });
            } finally {release.countDown();}
            assertTrue(completed.await(10,TimeUnit.SECONDS)); awaitIdle(); cleared();
            fx(() -> {try{module.close();}catch(Exception e){throw new RuntimeException(e);}});
        }
    }

    @Test void r20T13_realDatabaseFailureClearsPreviousReport() throws Exception {
        open(new ContributionReportDAO(db,CLOCK)); submit("C_A","","",""); displayed(3,"400,000");
        execute("RENAME TABLE contributions TO unavailable_contributions");
        try {
            submit("C_A","","",""); assertEquals(ContributionReportGateway.Outcome.SYSTEM_ERROR,observed.get().outcome()); cleared();
        } finally { execute("RENAME TABLE unavailable_contributions TO contributions"); }
    }

    private static void record(Contribution row) throws java.sql.SQLException {
        try(var c=db.getConnection()) { c.setTransactionIsolation(java.sql.Connection.TRANSACTION_READ_COMMITTED); c.setAutoCommit(false); new ContributionDAO(new SessionAuditTrail(),CLOCK).record(c,row); c.commit(); }
    }
    private static void execute(String sql) throws Exception { try(var c=db.getConnection();var s=c.createStatement()){s.execute(sql);} }
    private static String dump() throws Exception {
        var result=new StringBuilder();
        try(var c=db.getConnection();var s=c.createStatement()) {
            for(String table:List.of("users","apartments","households","contribution_campaigns","contributions","audit_logs",
                    "billing_periods","invoices","invoice_lines","phieu_thu","apartment_credit")) {
                var rows=new ArrayList<String>();
                try(var rs=s.executeQuery("SELECT * FROM "+table)) {
                    int columns=rs.getMetaData().getColumnCount();
                    while(rs.next()) {var row=new ArrayList<String>();for(int i=1;i<=columns;i++)row.add(rs.getString(i));rows.add(row.toString());}
                }
                Collections.sort(rows);result.append(table).append(rows);
            }
        }
        return result.toString();
    }
    private static void fx(Runnable action) throws Exception {
        var done=new CompletableFuture<Void>(); Platform.runLater(() -> {try{action.run();done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}});
        done.get(15,TimeUnit.SECONDS);
    }
}
