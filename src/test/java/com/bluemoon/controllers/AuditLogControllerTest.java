package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class AuditLogControllerTest {
    AuditLogController controller;
    @BeforeAll static void toolkit() throws Exception {var ready=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);ready.complete(null);});}catch(IllegalStateException started){ready.complete(null);}ready.get(10,TimeUnit.SECONDS);}
    static void fx(Runnable r) throws Exception {var done=new CompletableFuture<Void>();Platform.runLater(()->{try{r.run();done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}});done.get(10,TimeUnit.SECONDS);}
    @BeforeEach void admin(){FeeCategorySessionFixture.use(Role.ADMIN);}
    @AfterEach void close() throws Exception {if(controller!=null)fx(()->controller.dispose());FeeCategorySessionFixture.use(null);}
    void open(AuditService service) throws Exception {fx(()->controller=new AuditLogController(service,new RoleBasedAuthorizationService(null)));awaitIdle();}
    void awaitIdle() throws Exception {for(int i=0;i<200;i++){var idle=new AtomicBoolean();fx(()->idle.set(!controller.busyProperty().get()));if(idle.get())return;Thread.sleep(20);}fail("Audit request timed out");}
    <T extends javafx.scene.Node> T node(String id){return (T)controller.view().lookup("#"+id);}
    static AuditEntry entry(long id){return new AuditEntry(id,Instant.parse("2026-12-08T05:00:00Z"),71,"fee-test",Role.ADMIN,AuditAction.RESIDENT_UPDATE,"1",AuditOutcome.SUCCESS,"{\"ho_ten\":\"N.V.A.\"}","{\"so_cccd\":\"*********345\"}");}
    @Test void numberedPagingKeepsFiltersAndBackendOrder() throws Exception {
        var queries=new CopyOnWriteArrayList<AuditQuery>();
        open(q->{queries.add(q);return AuditLogResult.success(new AuditPage(List.of(entry(9),entry(8)),q.page(),20,61),"OK");});
        fx(()->{assertEquals(List.of(9L,8L),this.<TableView<AuditEntry>>node("auditTable").getItems().stream().map(AuditEntry::id).toList());
            this.<TextField>node("auditUsername").setText("fee-test");this.<Button>node("auditFilter").fire();});awaitIdle();
        fx(()->this.<Button>node("auditPage3").fire());awaitIdle();assertEquals(3,queries.get(queries.size()-1).page());assertEquals("fee-test",queries.get(queries.size()-1).actorUsername());
        fx(()->{assertEquals("Trước",this.<Button>node("auditPrevious").getText());assertEquals("Sau",this.<Button>node("auditNext").getText());assertFalse(this.<TableView<?>>node("auditTable").isEditable());
            this.<TableView<?>>node("auditTable").getSelectionModel().selectFirst();assertTrue(this.<TextArea>node("auditDetails").getText().contains("*********345"));assertFalse(this.<TextArea>node("auditDetails").isEditable());});
    }
    @Test void deniedRolesNeverReadAndRegistrationUsesAdminPermission() throws Exception {
        var calls=new AtomicInteger();for(var role:Arrays.asList(Role.ACCOUNTANT,Role.RESIDENT,null)){
            FeeCategorySessionFixture.use(role);open(q->{calls.incrementAndGet();throw new AssertionError("Must not read");});
            fx(()->{assertTrue(this.<TableView<?>>node("auditTable").getItems().isEmpty());assertTrue(this.<Button>node("auditFilter").isDisabled());controller.dispose();});controller=null;
        }assertEquals(0,calls.get());assertEquals(Permission.AUDIT_LOG_VIEW,AuditLogModule.registration(null).permission());
    }
    @Test void validationEmptyAndSystemErrorDoNotDisplayOldRows() throws Exception {
        var mode=new AtomicInteger();
        open(q->switch(mode.get()){
            case 0->AuditLogResult.success(new AuditPage(List.of(entry(1)),1,20,1),"OK");
            case 1->AuditLogResult.failure(AuditLogResult.Status.VALIDATION_ERROR,"Khoảng ngày không hợp lệ.",Map.of("date_range","Từ ngày phải trước đến ngày."));
            case 2->AuditLogResult.success(new AuditPage(List.of(),1,20,0),"OK");
            default->throw new IllegalStateException("sensitive SQL credential must not surface");});
        for(int i=1;i<=3;i++){mode.set(i);fx(()->this.<Button>node("auditFilter").fire());awaitIdle();fx(()->{assertTrue(this.<TableView<?>>node("auditTable").getItems().isEmpty());assertTrue(this.<TextArea>node("auditDetails").getText().isEmpty());assertFalse(this.<Label>node("auditMessage").getText().contains("credential"));});}
    }
    @Test void loadingAndPermissionLossDiscardInFlightResult() throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        fx(()->controller=new AuditLogController(q->{entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}return AuditLogResult.success(new AuditPage(List.of(entry(1)),1,20,1),"OK");},new RoleBasedAuthorizationService(null)));
        assertTrue(entered.await(5,TimeUnit.SECONDS));fx(()->assertTrue(controller.busyProperty().get()));FeeCategorySessionFixture.use(Role.ACCOUNTANT);release.countDown();awaitIdle();
        fx(()->{assertTrue(this.<TableView<?>>node("auditTable").getItems().isEmpty());assertTrue(this.<Button>node("auditFilter").isDisabled());});
    }
    @Test void rendersAuditPageForVisualReview() throws Exception {
        open(q->AuditLogResult.success(new AuditPage(List.of(entry(9),entry(8)),1,20,41),"OK"));
        fx(()->{var stage=new Stage();try{stage.setScene(new Scene(controller.view(),1100,680));stage.show();controller.view().applyCss();controller.view().layout();
            var image=controller.view().snapshot(null,null);var buffer=new java.awt.image.BufferedImage((int)image.getWidth(),(int)image.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)buffer.setRGB(x,y,image.getPixelReader().getArgb(x,y));
            var output=java.nio.file.Path.of("target/audit-ui.png");java.nio.file.Files.createDirectories(output.getParent());javax.imageio.ImageIO.write(buffer,"png",output.toFile());
        }catch(Exception failure){throw new RuntimeException(failure);}finally{stage.close();}});
    }
}
