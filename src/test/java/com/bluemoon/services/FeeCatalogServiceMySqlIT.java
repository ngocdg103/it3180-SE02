package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.controllers.FeeCatalogController;
import com.bluemoon.dao.FeeCatalogDAO;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.views.FeeCatalogGateway.*;
import javafx.scene.Scene;
import javafx.scene.control.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.commons.csv.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class FeeCatalogServiceMySqlIT {
    static DatabaseConnection db;
    static final Filter FILTER=new Filter(LocalDate.of(2026,12,14),null,FeeStatus.DANG_AP_DUNG);
    @TempDir Path temp;
    FeeCatalogService service;
    @BeforeAll static void schema() throws Exception {
        db=new DatabaseConnection(DatabaseConfig.load());
        try(var c=db.getConnection();var s=c.createStatement()){
            assertEquals(System.getenv("BLUEMOON_CATALOG_SERVICE_TEST_DB"),c.getCatalog());assertTrue(c.getCatalog().matches("bm_us021svc_[a-z0-9_]+_test"));
            assertEquals("MySQL",c.getMetaData().getDatabaseProductName());assertEquals(8,c.getMetaData().getDatabaseMajorVersion());
            try(var r=s.executeQuery("SHOW TABLES")){assertFalse(r.next(),"Fresh empty TEST schema only");}
            for(var path:List.of("database/schema.sql","database/migrations/us005_fee_types.sql","database/migrations/us006_fee_rates.sql","database/migrations/us019_audit_log.sql")){
                for(var command:Files.readString(Path.of(path)).replaceAll("(?m)^\\s*--.*$","").split(";"))if(!command.isBlank())s.execute(command);
            }
        }
        FeeCatalogUiTest.toolkit();
    }
    static void sql(String text,Object... args) throws Exception {try(var c=db.getConnection();var s=c.prepareStatement(text)){for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);s.executeUpdate();}}
    @BeforeEach void fixture() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        for(var code:List.of("SVC_A","SVC_M","SVC_V")){sql("DELETE FROM fee_rates WHERE ma_loai_thu=?",code);sql("DELETE FROM fee_types WHERE ma_loai_thu=?",code);}
        sql("INSERT INTO fee_types VALUES('SVC_A',?,'BAT_BUOC','THEO_CAN_HO',9999.99,'DANG_AP_DUNG')"," \t\u00A0\uFEFF=SUM(1,2)\r\n\"Phí 😀\"");
        sql("INSERT INTO fee_types VALUES('SVC_M','Missing price','BAT_BUOC','THEO_CAN_HO',9999.99,'DANG_AP_DUNG')");
        sql("INSERT INTO fee_types VALUES('SVC_V','Voluntary','DONG_GOP','TU_NGUYEN',0,'DANG_AP_DUNG')");
        sql("INSERT INTO fee_rates(ma_loai_thu,don_gia,ngay_ap_dung) VALUES('SVC_A',10.10,'2026-01-01'),('SVC_A',20.20,'2026-12-14'),('SVC_A',30.30,'2027-01-01')");
    }
    @AfterEach void cleanup(){if(service!=null)service.close();SessionContext.clear();}
    FeeCatalogService create(Path root){return service=new FeeCatalogService(db,root.resolve("journal"));}
    ExportRequest request(FeeCatalogService s,Path root){var p=s.preview(FILTER);assertEquals(Outcome.SUCCESS,p.outcome());return new ExportRequest(p.data().token(),List.of("SVC_A","SVC_M","SVC_V"),new Metadata("PRIVATE_RECIPIENT","PRIVATE_PURPOSE"),root.resolve("result.csv"));}
    static List<String> business() throws Exception {
        var result=new ArrayList<String>();try(var c=db.getConnection();var s=c.createStatement()){
            for(var table:List.of("fee_types","fee_rates"))try(var r=s.executeQuery("SELECT * FROM "+table+" ORDER BY 1")){while(r.next()){var row=new ArrayList<String>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)row.add(r.getString(i));result.add(row.toString());}}
        }return result;
    }
    void auditMatches(Path root,boolean success) throws Exception {
        try(var journal=new CatalogExportJournal(root.resolve("journal"));var c=db.getConnection();var s=c.prepareStatement("SELECT actor_user_id,actor_role,outcome,before_data,after_data,object_type FROM audit_logs WHERE object_id=? AND action='FEE_CATALOG_EXPORT' ORDER BY id")){
            var e=journal.entries().get(0);s.setString(1,e.id().toString());var outcomes=new ArrayList<String>();
            try(var rows=s.executeQuery()){while(rows.next()){
                assertEquals(71,rows.getLong(1));assertEquals("ACCOUNTANT",rows.getString(2));outcomes.add(rows.getString(3));assertNull(rows.getString(4));
                var meta=rows.getString(5);assertFalse(meta.contains("PRIVATE_"));assertFalse(meta.contains(root.toString()));assertFalse(meta.contains("Phí"));assertFalse(meta.contains("password"));assertEquals("FEE_CATALOG",rows.getString(6));
            }}assertEquals(success?List.of("STARTED","SUCCESS"):List.of("STARTED","FAILED"),outcomes);
        }
    }
    @Test void actualServiceDaoCsvAndAuditRoundTripDoNotChangeCatalog() throws Exception {
        var before=business();var s=create(temp);var r=request(s,temp);assertEquals(Outcome.SUCCESS,s.export(r).outcome());
        try(var csv=CSVParser.parse(Files.readString(r.target(),StandardCharsets.UTF_8),CSVFormat.RFC4180.withFirstRecordAsHeader())){
            var rows=csv.getRecords();assertEquals(3,rows.size());assertEquals(9,csv.getHeaderNames().size());assertEquals("20.20",rows.get(0).get("donGiaHieuLuc"));assertEquals("2026-12-14",rows.get(0).get("ngayApDungGia"));
            assertTrue(rows.get(0).get("tenKhoanThu").startsWith("' \t\u00A0\uFEFF="));assertTrue(rows.get(0).get("tenKhoanThu").contains("😀"));
            assertEquals("CHUA_CO_GIA",rows.get(1).get("tinhTrangGia"));assertEquals("",rows.get(1).get("donGiaHieuLuc"));assertEquals("KHONG_AP_DUNG",rows.get(2).get("tinhTrangGia"));
        }
        assertEquals(before,business());auditMatches(temp,true);
    }
    @Test void changedEffectivePriceReturnsStaleWithoutFileOrAudit() throws Exception {
        var s=create(temp);var r=request(s,temp);sql("UPDATE fee_rates SET don_gia=21.21 WHERE ma_loai_thu='SVC_A' AND ngay_ap_dung='2026-12-14'");
        assertEquals(Outcome.STALE_PREVIEW,s.export(r).outcome());assertFalse(Files.exists(r.target()));
        try(var j=new CatalogExportJournal(temp.resolve("journal"))){assertTrue(j.entries().isEmpty());}
    }
    @Test void realAuditFailureBeforeAndAfterPublishReconcilesIdempotently() throws Exception {
        for(var outcome:List.of(AuditOutcome.STARTED,AuditOutcome.SUCCESS)){
            Path root=Files.createDirectory(temp.resolve(outcome.name()));var real=new CatalogExportAudit(db,Clock.systemUTC());var fail=new AtomicBoolean(true);
            FeeCatalogService.Audit audit=new FeeCatalogService.Audit(){public Set<UUID> unfinished(Account a)throws Exception{return real.unfinished(a);}public boolean hasStarted(CatalogExportJournal.Entry e)throws Exception{return real.hasStarted(e);}public void append(CatalogExportJournal.Entry e,AuditOutcome o)throws Exception{if(o==outcome&&fail.get())throw new IOException("Injected audit failure");real.append(e,o);}};
            service=new FeeCatalogService(new FeeCatalogDAO(db),root.resolve("journal"),audit,p->{},(from,to)->CatalogAtomicMove.move(from,to,false));
            var r=request(service,root);assertEquals(Outcome.SYSTEM_ERROR,service.export(r).outcome());assertEquals(outcome==AuditOutcome.SUCCESS,Files.exists(r.target()));
            fail.set(false);var recovered=service.reconcile();assertEquals(outcome==AuditOutcome.SUCCESS?FeeCatalogService.RecoveryState.COMPLETE:FeeCatalogService.RecoveryState.FAILED,recovered.data().get(0).state());
            assertEquals(recovered,service.reconcile());auditMatches(root,outcome==AuditOutcome.SUCCESS);service.close();
        }
    }
    @Test void actualProcessHaltsReleaseLocksAndRecoverWithoutRepublishing() throws Exception {
        for(var point:List.of(FeeCatalogService.Point.AFTER_STAGE_WRITE,FeeCatalogService.Point.AFTER_RENAME,FeeCatalogService.Point.AFTER_SUCCESS)){
            Path root=Files.createDirectory(temp.resolve(point.name()));var java=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java");
            var child=new ProcessBuilder(java.toString(),"-cp",System.getProperty("java.class.path"),FeeCatalogCrashChild.class.getName(),root.toString(),point.name()).redirectErrorStream(true).redirectOutput(root.resolve("child.log").toFile()).start();
            assertTrue(child.waitFor(30,TimeUnit.SECONDS));assertEquals(21,child.exitValue(),Files.readString(root.resolve("child.log")));
            var s=create(root);var result=s.reconcile();assertEquals(Outcome.SUCCESS,result.outcome());boolean published=point!=FeeCatalogService.Point.AFTER_STAGE_WRITE;
            assertEquals(published?FeeCatalogService.RecoveryState.COMPLETE:FeeCatalogService.RecoveryState.FAILED,result.data().get(0).state());assertEquals(published,Files.exists(root.resolve("result.csv")));auditMatches(root,published);s.close();
        }
    }
    @Test void committedAuditWithLostReplyIsNotDuplicatedOnRecovery() throws Exception {
        for(var outcome:List.of(AuditOutcome.STARTED,AuditOutcome.SUCCESS)){
            Path root=Files.createDirectory(temp.resolve(outcome.name()));var real=new CatalogExportAudit(db,Clock.systemUTC());var once=new AtomicBoolean(true);
            FeeCatalogService.Audit audit=new FeeCatalogService.Audit(){public Set<UUID> unfinished(Account a)throws Exception{return real.unfinished(a);}public boolean hasStarted(CatalogExportJournal.Entry e)throws Exception{return real.hasStarted(e);}public void append(CatalogExportJournal.Entry e,AuditOutcome o)throws Exception{real.append(e,o);if(o==outcome&&once.getAndSet(false))throw new IOException("Lost commit reply");}};
            service=new FeeCatalogService(new FeeCatalogDAO(db),root.resolve("journal"),audit,p->{},(from,to)->CatalogAtomicMove.move(from,to,false));var r=request(service,root);
            assertEquals(Outcome.SYSTEM_ERROR,service.export(r).outcome());assertEquals(outcome==AuditOutcome.SUCCESS,Files.exists(r.target()));
            assertEquals(Outcome.SUCCESS,service.reconcile().outcome());auditMatches(root,outcome==AuditOutcome.SUCCESS);service.close();
        }
    }
    @Test void laterPriceCommitCannotMixIntoTheFrozenConfirmedCsv() throws Exception {
        service=new FeeCatalogService(new FeeCatalogDAO(db),temp.resolve("journal"),new CatalogExportAudit(db,Clock.systemUTC()),
            p->{if(p==FeeCatalogService.Point.AFTER_STARTED){try{sql("UPDATE fee_rates SET don_gia=99.99 WHERE ma_loai_thu='SVC_A' AND ngay_ap_dung='2026-12-14'");}catch(Exception e){throw new IOException(e);}}},(from,to)->CatalogAtomicMove.move(from,to,false));
        var r=request(service,temp);assertEquals(Outcome.SUCCESS,service.export(r).outcome());
        try(var csv=CSVParser.parse(Files.readString(r.target(),StandardCharsets.UTF_8),CSVFormat.RFC4180.withFirstRecordAsHeader())){
            assertEquals("20.20",csv.getRecords().get(0).get("donGiaHieuLuc"));
        }
        assertEquals("99.99",new FeeCatalogDAO(db).preview(FILTER).rows().get(0).donGiaHieuLuc().toPlainString());auditMatches(temp,true);
    }
    @Test void realUiToServiceDaoMySqlAndCsv() throws Exception {
        var s=create(temp);var ui=new java.util.concurrent.atomic.AtomicReference<FeeCatalogController>();
        FeeCatalogUiTest.fx(()->{var c=new FeeCatalogController(s,Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"),ZoneOffset.UTC),w->temp.resolve("ui.csv"),r->true);new Scene(c.view(),1350,700);c.view().applyCss();ui.set(c);((Button)c.view().lookup("#catalogPreview")).fire();});
        try{
            idle(ui.get());FeeCatalogUiTest.fx(()->{
                @SuppressWarnings("unchecked") var table=(TableView<Row>)ui.get().view().lookup("#catalogTable");assertEquals(3,table.getItems().size());table.getSelectionModel().selectAll();
                ((TextField)ui.get().view().lookup("#catalogRecipient")).setText("PRIVATE_RECIPIENT");((TextField)ui.get().view().lookup("#catalogPurpose")).setText("PRIVATE_PURPOSE");((Button)ui.get().view().lookup("#catalogExport")).fire();
            });idle(ui.get());assertTrue(Files.exists(temp.resolve("ui.csv")));FeeCatalogUiTest.fx(()->assertTrue(((Label)ui.get().view().lookup("#catalogMessage")).getText().contains("3")));auditMatches(temp,true);
        }finally{FeeCatalogUiTest.fx(()->ui.get().close());}
    }
    @Test void directRealServiceAllowsBothStaffRolesAndDeniesResidentAndNoSessionBeforeEffects() throws Exception {
        for(var role:List.of(Role.ADMIN,Role.ACCOUNTANT)){
            FeeCategorySessionFixture.use(role);Path root=Files.createDirectory(temp.resolve(role.name()));var s=create(root);var r=request(s,root);
            assertEquals(Outcome.SUCCESS,s.export(r).outcome());assertTrue(Files.exists(r.target()));
            try(var j=new CatalogExportJournal(root.resolve("journal"));var c=db.getConnection();var q=c.prepareStatement("SELECT actor_role,outcome FROM audit_logs WHERE action='FEE_CATALOG_EXPORT' AND object_id=? ORDER BY id")){
                q.setString(1,j.entries().get(0).id().toString());try(var records=q.executeQuery()){assertTrue(records.next());assertEquals(role.name(),records.getString(1));assertEquals("STARTED",records.getString(2));assertTrue(records.next());assertEquals(role.name(),records.getString(1));assertEquals("SUCCESS",records.getString(2));assertFalse(records.next());}
            }s.close();
        }
        long before;try(var c=db.getConnection();var q=c.createStatement();var rows=q.executeQuery("SELECT COUNT(*) FROM audit_logs")){assertTrue(rows.next());before=rows.getLong(1);}
        for(Role role:new Role[]{Role.RESIDENT,null}){
            FeeCategorySessionFixture.use(role);Path root=temp.resolve(role==null?"anonymous":"resident");
            try(var s=new FeeCatalogService(db,root.resolve("journal"))){assertEquals(Outcome.DENIED,s.preview(FILTER).outcome());assertEquals(Outcome.DENIED,s.export(null).outcome());assertEquals(Outcome.DENIED,s.reconcile().outcome());assertFalse(Files.exists(root));}
        }
        try(var c=db.getConnection();var q=c.createStatement();var rows=q.executeQuery("SELECT COUNT(*) FROM audit_logs")){assertTrue(rows.next());assertEquals(before,rows.getLong(1));}
    }
    static void idle(FeeCatalogController ui) throws Exception {long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);while(System.nanoTime()<end){var busy=new AtomicBoolean();FeeCatalogUiTest.fx(()->busy.set(ui.busyProperty().get()));if(!busy.get())return;Thread.sleep(10);}fail("UI timeout");}
}
