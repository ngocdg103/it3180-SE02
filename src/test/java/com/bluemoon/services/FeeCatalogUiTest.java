package com.bluemoon.services;

import com.bluemoon.controllers.FeeCatalogController;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.views.FeeCatalogGateway;
import com.bluemoon.views.FeeCatalogGateway.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit fake gateway: verifies UI role/session behavior, not Service/file/audit acceptance. */
class FeeCatalogUiTest {
    static final LocalDate DAY=LocalDate.of(2026,12,14);
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-12-13T18:00:00Z"),ZoneOffset.UTC);
    FeeCatalogController ui;
    Fake gateway;
    boolean confirm=true;
    Path target=Path.of("catalog-test.csv");
    static class Fake implements FeeCatalogGateway {
        AtomicInteger reads=new AtomicInteger(),exports=new AtomicInteger();
        volatile Filter filter;volatile ExportRequest request;volatile boolean empty,throwing;
        volatile Outcome failure;volatile CountDownLatch entered,release;
        final UUID token=UUID.randomUUID();
        public Result<Preview> preview(Filter f){assertFalse(Platform.isFxApplicationThread());reads.incrementAndGet();filter=f;
            if(entered!=null){entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
            if(throwing)throw new IllegalStateException("SQL password private");if(failure!=null)return Result.failure(failure);
            var rows=empty?List.<Row>of():List.of(new Row("A","Phí 😀,\"a\"\n=SUM(1,2)",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,f.date(),new BigDecimal("12.30"),f.date(),PriceState.CO_GIA),
                    new Row("B","Đóng góp",FeeKind.DONG_GOP,ChargeMethod.TU_NGUYEN,FeeStatus.DANG_AP_DUNG,f.date(),null,null,PriceState.KHONG_AP_DUNG));
            rows=rows.stream().filter(r->(f.kind()==null||r.loai()==f.kind())&&(f.status()==null||r.trangThaiHienTai()==f.status())).toList();
            return Result.success(new Preview(token,new Snapshot(f,rows)));
        }
        public Result<Integer> export(ExportRequest r){assertFalse(Platform.isFxApplicationThread());exports.incrementAndGet();request=r;return failure==null?Result.success(r.codes().size()):Result.failure(failure);}
    }
    static void fx(Runnable action) throws Exception {var done=new CompletableFuture<Void>();Platform.runLater(()->{try{action.run();done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}});done.get(10,TimeUnit.SECONDS);}
    @BeforeAll static void toolkit() throws Exception {var ready=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);ready.complete(null);});}catch(IllegalStateException e){ready.complete(null);}ready.get(10,TimeUnit.SECONDS);}
    @BeforeEach void before(){FeeCategorySessionFixture.use(Role.ACCOUNTANT);gateway=new Fake();}
    @AfterEach void after() throws Exception {if(gateway.release!=null)gateway.release.countDown();if(ui!=null)fx(ui::close);SessionContext.clear();}
    void open() throws Exception {fx(()->{ui=new FeeCatalogController(gateway,CLOCK,w->{assertTrue(Platform.isFxApplicationThread());return target;},r->confirm);new Scene(ui.view(),1250,700);ui.view().applyCss();ui.view().layout();});}
    @SuppressWarnings("unchecked") <T>T node(String id){return (T)ui.view().lookup("#catalog"+id);}
    void idle() throws Exception {long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);while(System.nanoTime()<end){var value=new AtomicBoolean();fx(()->value.set(ui.busyProperty().get()));if(!value.get())return;Thread.sleep(10);}fail("UI timeout");}
    void click(String id) throws Exception {fx(()->this.<Button>node(id).fire());idle();}
    void inputs() throws Exception {fx(()->{this.<TextField>node("Recipient").setText("Đơn vị thuế thử nghiệm");this.<TextField>node("Purpose").setText("Kiểm thử danh mục");this.<TableView<Row>>node("Table").getSelectionModel().selectAll();});}
    @Test void previewUsesDefaultAndExportCarriesExactExplicitSnapshotSelection() throws Exception {
        open();click("Preview");assertEquals(new Filter(DAY,null,FeeStatus.DANG_AP_DUNG),gateway.filter);assertEquals(1,gateway.reads.get());
        fx(()->{assertTrue(this.<Button>node("Export").isDisabled());assertTrue(this.<TableView<Row>>node("Table").getSelectionModel().getSelectedItems().isEmpty());});
        inputs();click("Export");assertEquals(1,gateway.exports.get());assertEquals(gateway.token,gateway.request.previewToken());assertEquals(List.of("A","B"),gateway.request.codes());assertEquals(target,gateway.request.target());
    }
    @Test void invalidDateAndMetadataNeverDispatchAnExport() throws Exception {
        open();fx(()->this.<DatePicker>node("Date").setValue(null));click("Preview");assertEquals(0,gateway.reads.get());
        fx(()->this.<DatePicker>node("Date").setValue(DAY));click("Preview");inputs();
        fx(()->this.<TextField>node("Recipient").setText("😀".repeat(101)));click("Export");assertEquals(0,gateway.exports.get());
        fx(()->{this.<TextField>node("Recipient").setText("😀".repeat(100));this.<TextField>node("Purpose").setText("字".repeat(256));});click("Export");assertEquals(0,gateway.exports.get());
        fx(()->this.<TextField>node("Purpose").setText("字".repeat(255)));click("Export");assertEquals(1,gateway.exports.get());
    }
    @Test void filterChangesInvalidateRowsAndSelection() throws Exception {
        open();click("Preview");inputs();fx(()->{this.<ComboBox<String>>node("Kind").setValue("DONG_GOP");assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty());assertTrue(this.<Button>node("Export").isDisabled());});
        click("Preview");assertEquals(FeeKind.DONG_GOP,gateway.filter.kind());fx(()->assertEquals(1,this.<TableView<Row>>node("Table").getItems().size()));
        fx(()->this.<ComboBox<String>>node("Status").setValue("NGUNG_AP_DUNG"));click("Preview");fx(()->assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty()));
    }
    @Test void sourceChangedAndErrorsClearOldRowsAndDoNotLeakDetails() throws Exception {
        open();click("Preview");inputs();gateway.failure=Outcome.STALE_PREVIEW;click("Export");fx(()->{assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty());assertTrue(this.<Button>node("Export").isDisabled());});
        for(var outcome:List.of(Outcome.DENIED,Outcome.NOT_FOUND,Outcome.SYSTEM_ERROR,Outcome.VALIDATION_ERROR)){gateway.failure=outcome;click("Preview");fx(()->assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty()));}
        gateway.failure=null;gateway.throwing=true;click("Preview");fx(()->assertFalse(this.<Label>node("Message").getText().contains("private")));
    }
    @Test void cancelFileOrConfirmationCreatesNoExportRequest() throws Exception {
        open();click("Preview");inputs();target=null;click("Export");assertEquals(0,gateway.exports.get());target=Path.of("catalog.csv");confirm=false;click("Export");assertEquals(0,gateway.exports.get());
    }
    @Test void residentAndMissingSessionCannotCallGateway() throws Exception {
        for(Role role:new Role[]{Role.RESIDENT,null}){FeeCategorySessionFixture.use(role);open();click("Preview");click("Export");assertEquals(0,gateway.reads.get());assertEquals(0,gateway.exports.get());fx(ui::close);}
    }
    @Test void adminCanPreviewAndEmptyDoesNotEnableExport() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);gateway.empty=true;open();click("Preview");assertEquals(1,gateway.reads.get());fx(()->{assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty());assertTrue(this.<Button>node("Export").isDisabled());});
    }
    @Test void loadingPreventsDoubleSubmitAndSameActorReloginDiscardsResponse() throws Exception {
        gateway.entered=new CountDownLatch(1);gateway.release=new CountDownLatch(1);open();
        fx(()->{this.<Button>node("Preview").fire();this.<Button>node("Preview").fire();});assertTrue(gateway.entered.await(5,TimeUnit.SECONDS));
        fx(()->assertTrue(ui.busyProperty().get()));FeeCategorySessionFixture.use(Role.ACCOUNTANT);gateway.release.countDown();idle();fx(()->{assertTrue(ui.view().isDisabled());assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty());});assertEquals(1,gateway.reads.get());
    }
    @Test void closeWhileLoadingNeverPublishesResponse() throws Exception {
        gateway.entered=new CountDownLatch(1);gateway.release=new CountDownLatch(1);open();fx(()->this.<Button>node("Preview").fire());assertTrue(gateway.entered.await(5,TimeUnit.SECONDS));fx(ui::close);gateway.release.countDown();idle();fx(()->assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty()));
    }
}
