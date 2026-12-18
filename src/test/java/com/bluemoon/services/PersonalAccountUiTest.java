package com.bluemoon.services;

import com.bluemoon.controllers.PersonalAccountController;
import com.bluemoon.models.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Fake-Service component evidence only; no claim about integrated password/session acceptance. */
class PersonalAccountUiTest {
    PersonalAccountController ui;Fake service;AtomicInteger logout=new AtomicInteger();
    static class Fake implements PersonalAccountService {
        AtomicInteger views=new AtomicInteger(),writes=new AtomicInteger(),passwords=new AtomicInteger();
        volatile PasswordChangeForm last;volatile CountDownLatch entered,release;
        PersonalAccountResult.Status status;RuntimeException failure; boolean uncertain;
        public PersonalAccountResult view(){assertFalse(Platform.isFxApplicationThread());views.incrementAndGet();
            if(entered!=null){entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
            var a=SessionContext.getCurrentUser().orElse(new Account(71,"fee-test","Old",Role.RESIDENT));
            return PersonalAccountResult.success(new PersonalAccountProfile(a,"ACTIVE",3));}
        public PersonalAccountResult updateName(long version,String name){assertFalse(Platform.isFxApplicationThread());assertEquals(3,version);writes.incrementAndGet();
            if(failure!=null)throw failure;if(status!=null)return PersonalAccountResult.failure(status);
            var a=SessionContext.getCurrentUser().orElseThrow();var changed=new Account(a.userId(),a.username(),name,a.role());SessionContext.setCurrentUser(changed);
            return PersonalAccountResult.success(new PersonalAccountProfile(changed,"ACTIVE",4));}
        public PersonalAccountResult changePassword(PasswordChangeForm form){assertFalse(Platform.isFxApplicationThread());passwords.incrementAndGet();last=form;
            if(uncertain){SessionContext.clear();return PersonalAccountResult.failure(PersonalAccountResult.Status.SYSTEM_ERROR);}
            if(status!=null)return PersonalAccountResult.failure(status);
            SessionContext.clear();return PersonalAccountResult.failure(PersonalAccountResult.Status.SIGNED_OUT);}
    }
    @BeforeAll static void toolkit()throws Exception{var done=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);done.complete(null);});}catch(IllegalStateException e){done.complete(null);}done.get(10,TimeUnit.SECONDS);}
    static void fx(Runnable r)throws Exception{var done=new CompletableFuture<Void>();Platform.runLater(()->{try{r.run();done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}});done.get(10,TimeUnit.SECONDS);}
    @BeforeEach void before(){FeeCategorySessionFixture.use(Role.RESIDENT);service=new Fake();}
    @AfterEach void after()throws Exception{if(ui!=null)fx(ui::dispose);SessionContext.clear();}
    void open()throws Exception{fx(()->{ui=new PersonalAccountController(service,logout::incrementAndGet);new Scene(ui.view(),850,650);});idle();}
    @SuppressWarnings("unchecked") <T>T node(String id){return (T)ui.view().lookup("#"+id);}
    void idle()throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);while(System.nanoTime()<end){var b=new AtomicBoolean();fx(()->b.set(ui.busyProperty().get()));if(!b.get())return;Thread.sleep(20);}fail("UI did not finish");}
    void fill(String old,String value,String confirmation)throws Exception{fx(()->{this.<PasswordField>node("personalCurrent").setText(old);this.<PasswordField>node("personalNew").setText(value);this.<PasswordField>node("personalConfirm").setText(confirmation);this.<Button>node("personalPassword").fire();});idle();}
    @Test void allRolesCanLoadAndSaveOnlyOwnName()throws Exception{
        for(var role:Role.values()){
            FeeCategorySessionFixture.use(role);open();fx(()->{assertTrue(this.<Label>node("personalIdentity").getText().contains(role.name()));this.<TextField>node("personalName").setText("Tên đã sửa");this.<Button>node("personalSave").fire();});idle();
            assertEquals("Tên đã sửa",SessionContext.getCurrentUser().orElseThrow().hoTen());fx(()->{assertEquals("Tên đã sửa",this.<TextField>node("personalName").getText());ui.dispose();});ui=null;
        }assertEquals(3,service.writes.get());
    }
    @Test void validationAndPasswordByteBoundaryPreserveExactWhitespace()throws Exception{
        open();for(String n:List.of(" ","x".repeat(51))){fx(()->{this.<TextField>node("personalName").setText(n);this.<Button>node("personalSave").fire();});}assertEquals(0,service.writes.get());
        service.status=PersonalAccountResult.Status.VALIDATION_ERROR;
        fill("oldpass","short","short");fill("oldpass","密".repeat(25),"密".repeat(25));fill("oldpass","abcdef","different");assertEquals(0,service.passwords.get());
        String exact=" "+"密".repeat(23)+"ab";assertEquals(72,exact.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        fill(" oldpass ",exact,exact);assertEquals(1,service.passwords.get());assertEquals(exact,service.last.newPassword());assertEquals(" oldpass ",service.last.currentPassword());assertFalse(service.last.toString().contains("oldpass"));
        fx(()->assertEquals("",this.<PasswordField>node("personalNew").getText()));assertTrue(SessionContext.getCurrentUser().isPresent());
    }
    @Test void successfulPasswordServiceLogoutRoutesLoginAndClearsFields()throws Exception{
        open();fill("oldpass"," newpass "," newpass ");assertEquals(1,logout.get());assertTrue(SessionContext.getCurrentUser().isEmpty());fx(()->assertTrue(this.<PasswordField>node("personalCurrent").getText().isEmpty()));
    }
    @Test void uncertainPasswordResponseClearsFieldsAndRoutesBackToLogin()throws Exception {
        open();service.uncertain=true;fill("oldpass","newpass123","newpass123");
        assertEquals(1,logout.get());assertTrue(SessionContext.getCurrentUser().isEmpty());
        fx(()->assertTrue(this.<PasswordField>node("personalCurrent").getText().isEmpty()));
    }
    @Test void noSessionNeverCallsServiceAndChangedSessionDropsInFlightResult()throws Exception{
        SessionContext.clear();open();assertEquals(0,service.views.get());fx(ui::dispose);ui=null;
        FeeCategorySessionFixture.use(Role.RESIDENT);service.entered=new CountDownLatch(1);service.release=new CountDownLatch(1);
        fx(()->{ui=new PersonalAccountController(service,logout::incrementAndGet);new Scene(ui.view(),850,650);});assertTrue(service.entered.await(5,TimeUnit.SECONDS));
        // Same user/role but a different login instance still invalidates this UI's pending response.
        FeeCategorySessionFixture.use(Role.RESIDENT);service.release.countDown();idle();
        fx(()->assertTrue(this.<Label>node("personalIdentity").getText().isEmpty()));assertEquals(0,logout.get());
    }
    @Test void conflictRequiresReloadAndBackendDetailsNeverSurface()throws Exception{
        open();service.status=PersonalAccountResult.Status.CONFLICT;
        fx(()->{this.<TextField>node("personalName").setText("New");this.<Button>node("personalSave").fire();});idle();
        fx(()->{assertTrue(this.<Label>node("personalMessage").getText().contains("tải lại"));this.<Button>node("personalSave").fire();});assertEquals(1,service.writes.get());
        fx(()->this.<Button>node("personalReload").fire());idle();assertEquals(2,service.views.get());
    }
    @Test void screenshotForVisualReview()throws Exception{
        open();fx(()->{var stage=new Stage();try{stage.setScene(ui.view().getScene());stage.show();ui.view().applyCss();ui.view().layout();var image=ui.view().snapshot(null,null);
            var buffer=new java.awt.image.BufferedImage((int)image.getWidth(),(int)image.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)buffer.setRGB(x,y,image.getPixelReader().getArgb(x,y));
            var path=java.nio.file.Path.of("target/us013-ui.png");java.nio.file.Files.createDirectories(path.getParent());javax.imageio.ImageIO.write(buffer,"png",path.toFile());
        }catch(Exception e){throw new RuntimeException(e);}finally{stage.close();}});
    }
    @Test void backendExceptionIsSanitizedAndBusyPreventsDuplicateSubmission()throws Exception{
        open();service.failure=new IllegalStateException("SQL password=private-secret");
        fx(()->{this.<TextField>node("personalName").setText("Changed");this.<Button>node("personalSave").fire();this.<Button>node("personalSave").fire();});idle();
        assertEquals(1,service.writes.get());fx(()->assertFalse(this.<Label>node("personalMessage").getText().contains("private-secret")));
    }
}
