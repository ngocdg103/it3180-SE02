package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.FinanceReportDAO;
import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import com.bluemoon.controllers.FinancialReportModule;
import com.bluemoon.views.FinancialReportGateway;
import javafx.application.Platform;
import javafx.animation.AnimationTimer;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static com.bluemoon.services.FinanceReportService.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real Service -> ACKed Dev-2 DAO; requires an explicitly dedicated disposable schema. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
@EnabledIfEnvironmentVariable(named="BLUEMOON_US016_SERVICE_IT_ISOLATED",matches="1")
class FinanceReportServiceMySqlIT {
    private static DatabaseConnection database;
    private static final String PERIOD="2016-01";
    private FinanceReportService service;
    @BeforeAll static void schema() throws Exception {
        database=new DatabaseConnection(DatabaseConfig.load());
        try(var c=database.getConnection()) {
            assertTrue(c.getCatalog().startsWith("bluemoon_dev1_us016_")&&c.getCatalog().endsWith("_test"),"Dedicated Dev-1 US016 schema required");
            assertEquals(8,c.getMetaData().getDatabaseMajorVersion());
        }
        for(String file:List.of("database/schema.sql","database/migrations/us001_household_apartment.sql",
                "database/migrations/us002_residents.sql","database/migrations/us005_fee_types.sql",
                "database/migrations/us006_fee_rates.sql","database/migrations/us007_billing.sql",
                "database/migrations/us008_receipts.sql")) {
            String sql=Files.readString(Path.of(file)).replaceAll("(?m)^\\s*--.*$","");
            try(var c=database.getConnection();var st=c.createStatement()) {
                for(String statement:sql.split(";")) if(!statement.isBlank()) st.execute(statement);
            }
        }
        sql("INSERT IGNORE INTO users(id,username,password_hash,ho_ten,role,trang_thai) VALUES(990016,'s16_staff','fixture-not-login','Test','ACCOUNTANT','ACTIVE')");
        sql("INSERT IGNORE INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('P1601',1,75,'DANG_O'),('P1602',1,80,'DANG_O'),('P1603',1,60,'DANG_O')");
        sql("INSERT IGNORE INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('S16H1','P1601','2015-01-01'),('S16H2','P1602','2015-01-01'),('S16H3','P1603','2015-01-01')");
        sql("INSERT IGNORE INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh,so_tien_mac_dinh,trang_thai) VALUES('S16_FEE','Fixture fee','BAT_BUOC','THEO_CAN_HO',1000,'DANG_AP_DUNG')");
    }
    private static void sql(String statement) throws Exception {
        try(var c=database.getConnection();var st=c.createStatement()) { st.execute(statement); }
    }
    @BeforeEach void fixture() throws Exception {
        sql("DELETE FROM phieu_thu WHERE ma_hoa_don LIKE 'S16-%'");
        sql("DELETE FROM invoice_lines WHERE ma_hoa_don LIKE 'S16-%'");
        sql("DELETE FROM invoices WHERE ky_thu='2016-01'");
        sql("DELETE FROM billing_periods WHERE ky_thu='2016-01'");
        sql("INSERT INTO billing_periods(ky_thu,han_nop,trang_thai,so_hoa_don,so_ho_bo_qua,tong_tien,created_by,created_at) VALUES('2016-01','2016-02-15','DA_PHAT_HANH',3,0,3000,990016,'2016-01-01 00:00:00')");
        sql("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,da_thanh_toan,trang_thai,han_nop,created_at) VALUES"
                +"('S16-A','2016-01','S16H1','P1601',75,3,1000,1200,'DONG_THUA','2016-02-15','2016-01-01 00:00:00'),"
                +"('S16-B','2016-01','S16H2','P1602',80,4,2000,500,'DONG_THIEU','2016-02-15','2016-01-01 00:00:00'),"
                +"('S16-C','2016-01','S16H3','P1603',60,2,0,0,'CHUA_DONG','2016-02-15','2016-01-01 00:00:00')");
        sql("INSERT INTO invoice_lines(ma_hoa_don,ma_loai_thu,ten_loai_thu,phuong_thuc_tinh,so_luong,don_gia,ngay_ap_dung_gia,thanh_tien) VALUES"
                +"('S16-A','S16_FEE','Snapshot fee','THEO_CAN_HO',1,1000,'2015-01-01',1000),"
                +"('S16-B','S16_FEE','Snapshot fee','THEO_CAN_HO',1,2000,'2015-01-01',2000)");
        sql("INSERT INTO phieu_thu(ma_phieu_thu,request_id,ma_hoa_don,nguoi_nop,so_tien_nop,ngay_nop,hinh_thuc,created_by,created_at) VALUES"
                +"('S16-PT1','10000000-0000-4000-8000-000000000001','S16-A','Fixture payer',700,'2016-01-10','TIEN_MAT',990016,'2016-01-10 00:00:00'),"
                +"('S16-PT2','10000000-0000-4000-8000-000000000002','S16-A','Fixture payer',500,'2016-02-03','TIEN_MAT',990016,'2016-02-03 00:00:00'),"
                +"('S16-PT3','10000000-0000-4000-8000-000000000003','S16-B','Fixture payer',500,'2016-01-11','TIEN_MAT',990016,'2016-01-11 00:00:00')");
        SessionContext.setCurrentUser(new Account(990016,"s16_staff","Test",Role.ACCOUNTANT));
        service=new FinanceReportServiceImpl(new FinanceReportDAO(database));
    }
    @AfterEach void logout() { SessionContext.clear(); }
    /** Every source column, including PII, is compared locally; never printed or placed in result. */
    private static Map<String,List<String>> sourceState() throws Exception {
        var state=new TreeMap<String,List<String>>();
        try(var c=database.getConnection();var st=c.createStatement()) {
            var tables=new ArrayList<String>();
            try(var rs=st.executeQuery("SHOW TABLES")) { while(rs.next()) tables.add(rs.getString(1)); }
            for(String table:tables) {
                assertTrue(table.matches("[a-zA-Z0-9_]+")); var rows=new ArrayList<String>();
                try(var rs=st.executeQuery("SELECT * FROM `"+table+"`")) {
                    while(rs.next()) {
                        var values=new ArrayList<String>();
                        for(int i=1;i<=rs.getMetaData().getColumnCount();i++) values.add(rs.getString(i));
                        rows.add(values.toString());
                    }
                }
                Collections.sort(rows); state.put(table,rows);
            }
        }
        return state;
    }
    @Test void realF16T01ServiceDaoFixtureOffFxAndDatabaseUnchanged() throws Exception {
        var before=sourceState(); var executor=Executors.newSingleThreadExecutor();
        try {
            var result=executor.submit(() -> service.summarizePeriod(PERIOD)).get(10,TimeUnit.SECONDS);
            assertEquals(SUCCESS,result.outcome()); var report=result.report();
            assertEquals(new BigDecimal("3000"),report.totalBilled()); assertEquals(new BigDecimal("1700"),report.totalPaid());
            assertEquals(new BigDecimal("1500"),report.totalDebt()); assertEquals(new BigDecimal("200"),report.totalSurplus());
            assertEquals(new BigDecimal("56.67"),report.collectionRatePercent()); assertEquals(3,report.invoiceCount()); assertEquals(1,report.settledInvoiceCount());
            assertEquals(java.time.LocalDate.of(2016,2,3),report.details().get(0).lastPaidOn());
            assertTrue(service.listIssuedPeriods().periods().contains(PERIOD));
        } finally { executor.shutdownNow(); }
        assertTrue(before.equals(sourceState()),"Report altered source tables");
    }
    @Test void corruptionAndMissingPeriodReturnNullReportWithNoWrites() throws Exception {
        sql("UPDATE billing_periods SET tong_tien=2999 WHERE ky_thu='2016-01'"); var before=sourceState();
        var bad=service.summarizePeriod(PERIOD); assertEquals(INCOMPLETE_DATA,bad.outcome()); assertNull(bad.report());
        assertTrue(before.equals(sourceState()),"Refused report altered source");
        var missing=service.summarizePeriod("1000-01"); assertEquals(NOT_FOUND,missing.outcome()); assertNull(missing.report());
    }
    @Test void staffSameScopeAndDeniedCallsKeepEveryTableUnchanged() throws Exception {
        var before=sourceState(); var accountant=service.summarizePeriod(PERIOD).report();
        SessionContext.setCurrentUser(new Account(990016,"s16_staff","Test",Role.ADMIN));
        var admin=service.summarizePeriod(PERIOD).report(); assertNotNull(admin);
        assertEquals(accountant.details(),admin.details()); assertEquals(accountant.totalPaid(),admin.totalPaid());
        SessionContext.setCurrentUser(new Account(990016,"s16_staff","Test",Role.RESIDENT));
        assertEquals(DENIED,service.summarizePeriod(PERIOD).outcome()); assertEquals(DENIED,service.listIssuedPeriods().outcome());
        SessionContext.clear(); assertEquals(DENIED,service.summarizePeriod(PERIOD).outcome());
        assertTrue(before.equals(sourceState()),"Guarded report altered source");
    }
    @SuppressWarnings("unchecked")
    @Test void realUiModuleLoadsFixtureAndClearsRowsAndTotalsAfterInvalidPeriodAndLogout() throws Exception {
        var ready=new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); ready.complete(null); }); }
        catch(IllegalStateException started) { ready.complete(null); }
        ready.get(10,TimeUnit.SECONDS);
        var module=new AtomicReference<FinancialReportModule>(); var window=new AtomicReference<Stage>();
        var before=sourceState();
        try {
            fx(() -> {
                var hosted=FinancialReportModule.open(database); module.set(hosted);
                var stage=new Stage(); window.set(stage); stage.setScene(new Scene(hosted.view(),1200,800)); stage.show();
            });
            await(window,() -> !module.get().busyProperty().get());
            fx(() -> {
                var root=module.get().view();
                assertEquals("",((TextField)root.lookup("#financialReportPeriodInput")).getText(),"No latest-period auto selection");
                assertTrue(((ComboBox<String>)root.lookup("#financialReportPeriodPicker")).getItems().contains(PERIOD));
                ((TextField)root.lookup("#financialReportPeriodInput")).setText(PERIOD);
                ((Button)root.lookup("#financialReportLoad")).fire();
            });
            await(window,() -> !module.get().busyProperty().get()
                    && ((TableView<?>)module.get().view().lookup("#financialReportDetailTable")).getItems().size()==3);
            fx(() -> {
                var root=module.get().view();
                var table=(TableView<FinancialReportGateway.DetailRow>)root.lookup("#financialReportDetailTable");
                assertEquals("S16-A",table.getItems().get(0).invoiceId());
                assertEquals(new BigDecimal("1200"),table.getItems().get(0).paid());
                assertEquals("Tỷ lệ thu: 56.67%",((Label)root.lookup("#financialReportCollectionRate")).getText());
                assertEquals("Số hóa đơn: 3",((Label)root.lookup("#financialReportInvoiceCount")).getText());
                assertEquals("Số hóa đơn đã tất toán: 1",((Label)root.lookup("#financialReportSettledCount")).getText());
                ((TextField)root.lookup("#financialReportPeriodInput")).setText("invalid");
                ((Button)root.lookup("#financialReportLoad")).fire();
                assertTrue(table.getItems().isEmpty());
                assertEquals("Tổng phải thu: —",((Label)root.lookup("#financialReportTotalBilled")).getText());
            });
            SessionContext.clear();
            await(window,() -> module.get().view().isDisabled());
            assertTrue(before.equals(sourceState()),"UI report altered source tables");
        } finally {
            fx(() -> { if(module.get()!=null) module.get().close(); if(window.get()!=null) window.get().hide(); });
        }
    }
    private static void fx(Runnable action) throws Exception {
        var done=new CompletableFuture<Void>();
        Platform.runLater(() -> { try { action.run(); done.complete(null); } catch(Throwable error) { done.completeExceptionally(error); } });
        done.get(10,TimeUnit.SECONDS);
    }
    private static void await(AtomicReference<Stage> window,BooleanSupplier condition) throws Exception {
        var done=new CompletableFuture<Void>();
        var timer=new AnimationTimer() {
            public void handle(long now) {
                try {
                    var root=window.get().getScene().getRoot(); root.applyCss(); root.layout();
                    if(condition.getAsBoolean()) { stop(); done.complete(null); }
                } catch(Throwable error) { stop(); done.completeExceptionally(error); }
            }
        };
        fx(timer::start);
        try { done.get(20,TimeUnit.SECONDS); } finally { fx(timer::stop); }
    }
}
