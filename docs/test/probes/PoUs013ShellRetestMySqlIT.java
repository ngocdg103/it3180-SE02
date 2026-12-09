package com.bluemoon.services;

import com.bluemoon.controllers.DashboardController;
import com.bluemoon.models.*;
import com.bluemoon.views.*;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXMLLoader;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Additional PO shell checks for #66 using the PO JDBC fixture, not Dev tests. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class PoUs013ShellRetestMySqlIT {
 PoUs013AcceptanceMySqlIT f; DashboardController shell; Stage stage; Parent view;
 AtomicInteger logout=new AtomicInteger(),opened=new AtomicInteger(),closedModules=new AtomicInteger();
 @BeforeAll static void setup()throws Exception{PoUs013AcceptanceMySqlIT.init();}
 @BeforeEach void fixture()throws Exception{f=new PoUs013AcceptanceMySqlIT();f.fixture();f.exec("UPDATE users SET role='ADMIN' WHERE id="+f.id);assertTrue(f.auth.login(f.user,PoUs013AcceptanceMySqlIT.OLD).isSuccess());}
 @AfterEach void cleanup()throws Exception{PoUs013AcceptanceMySqlIT.fx(()->{if(shell!=null)shell.close();if(stage!=null)stage.close();});f.clear();}
 void open()throws Exception{
  var modules=List.of(new ModuleRegistration("fees","PO Fee module",Permission.FEE_CATEGORY_VIEW,()->new Module()),new ModuleRegistration("debt","PO Debt module",Permission.DEBT_REPORT_VIEW,()->new Module()));
  PoUs013AcceptanceMySqlIT.fx(()->{stage=new Stage();shell=new DashboardController(f.auth,SessionContext.getCurrentUser().orElseThrow(),logout::incrementAndGet,new RoleBasedAuthorizationService(null),modules);var loader=new FXMLLoader(getClass().getResource("/com/bluemoon/views/DashboardView.fxml"));loader.setControllerFactory(t->shell);try{view=loader.load();}catch(Exception e){throw new RuntimeException(e);}stage.setScene(new Scene(view,1000,760));stage.show();});
 }
 final class Module implements DashboardModule {
  final StackPane root=new StackPane(new Label("Independent module")); final SimpleBooleanProperty busy=new SimpleBooleanProperty();
  Module(){assertTrue(javafx.application.Platform.isFxApplicationThread());opened.incrementAndGet();}
  public Parent view(){return root;}public javafx.beans.value.ObservableBooleanValue busyProperty(){return busy;}public void close(){closedModules.incrementAndGet();}
 }
 Label label(String id){return (Label)view.lookup("#"+id);}
 void home(){((Button)view.lookup("#homeButton")).fire();}
 @Test void S01_renameHomeModuleAndRenameInsideModulePreserveNavigation()throws Exception{
  open();long session=SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElseThrow());var fxOnly=new AtomicBoolean(true);
  PoUs013AcceptanceMySqlIT.fx(()->label("greeting").textProperty().addListener((o,a,b)->{if(!javafx.application.Platform.isFxApplicationThread())fxOnly.set(false);}));
  assertEquals(PersonalAccountResult.Status.SUCCESS,f.svc.updateName(f.version(),"PO Renamed Alpha").status());
  PoUs013AcceptanceMySqlIT.fx(()->{assertEquals("PO Renamed Alpha",label("greeting").getText());home();shell.openModule("fees");assertEquals(1,opened.get());assertEquals("PO Fee module",label("pageTitle").getText());assertEquals(0,logout.get());});
  assertEquals(PersonalAccountResult.Status.SUCCESS,f.svc.updateName(f.version(),"PO Renamed Beta").status());
  PoUs013AcceptanceMySqlIT.fx(()->{assertEquals("PO Renamed Beta",label("greeting").getText());assertEquals("PO Fee module",label("pageTitle").getText());home();assertTrue(label("pageTitle").getText().contains("PO Renamed Beta"));shell.openModule("debt");assertEquals(2,opened.get());home();assertEquals(2,closedModules.get());assertEquals(0,logout.get());});
  assertTrue(fxOnly.get());assertTrue(SessionContext.currentAccountForSession(session).isPresent());assertEquals("PO Renamed Beta",f.col("ho_ten"));
 }
 @Test void S02_passwordClearsSessionAndOldShellCannotOpenModule()throws Exception{
  open();assertEquals(PersonalAccountResult.Status.SIGNED_OUT,f.svc.changePassword(new PasswordChangeForm(f.version(),PoUs013AcceptanceMySqlIT.OLD,"ReTest-new-secret","ReTest-new-secret")).status());assertTrue(SessionContext.getCurrentUser().isEmpty());
  PoUs013AcceptanceMySqlIT.fx(()->shell.openModule("fees"));assertEquals(0,opened.get());assertEquals(1,logout.get());
 }
 @Test void S03_sameUserReloginHasDifferentSessionOldDashboardRejected()throws Exception{
  open();long old=SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElseThrow());f.auth.logout();assertTrue(f.auth.login(f.user,PoUs013AcceptanceMySqlIT.OLD).isSuccess());long current=SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElseThrow());assertNotEquals(old,current);assertTrue(SessionContext.currentAccountForSession(old).isEmpty());
  PoUs013AcceptanceMySqlIT.fx(()->shell.openModule("fees"));assertEquals(0,opened.get());assertEquals(1,logout.get());
 }
 @Test void S04_roleChangeRejectedByRefreshAndOldShell()throws Exception{
  open();Account old=SessionContext.getCurrentUser().orElseThrow();var forged=new Account(old.userId(),old.username(),old.hoTen(),Role.ACCOUNTANT);
  assertThrows(IllegalStateException.class,()->SessionContext.refreshCurrentUser(old,forged));assertSame(old,SessionContext.getCurrentUser().orElseThrow());SessionContext.setCurrentUser(forged);
  PoUs013AcceptanceMySqlIT.fx(()->shell.openModule("fees"));assertEquals(0,opened.get());assertEquals(1,logout.get());
 }
 @Test void S05_idOrUsernameReplacementCannotReuseBoundSession()throws Exception{
  for(boolean changeId:List.of(true,false)){
   assertTrue(f.auth.login(f.user,PoUs013AcceptanceMySqlIT.OLD).isSuccess());open();Account a=SessionContext.getCurrentUser().orElseThrow();var next=new Account(changeId?a.userId()+999:a.userId(),changeId?a.username():"DifferentUser",a.hoTen(),a.role());
   assertThrows(IllegalStateException.class,()->SessionContext.refreshCurrentUser(a,next));SessionContext.setCurrentUser(next);PoUs013AcceptanceMySqlIT.fx(()->shell.openModule("fees"));assertEquals(0,opened.get());
   PoUs013AcceptanceMySqlIT.fx(()->{shell.close();stage.close();});shell=null;stage=null;
  }
  assertEquals(2,logout.get());
 }
 int listeners()throws Exception{var field=SessionContext.class.getDeclaredField("listeners");field.setAccessible(true);return ((Collection<?>)field.get(null)).size();}
 @Test void S06_listenerUnsubscribesAndQueuedRefreshCannotTouchClosedView()throws Exception{
  int before=listeners();open();assertEquals(before+1,listeners());String original=label("greeting").getText();
  PoUs013AcceptanceMySqlIT.fx(()->shell.close());assertEquals(before,listeners());assertEquals(PersonalAccountResult.Status.SUCCESS,f.svc.updateName(f.version(),"After close name").status());PoUs013AcceptanceMySqlIT.fx(()->assertEquals(original,label("greeting").getText()));
  // Enqueue a refresh during an FX action, then close before that queued task can run.
  PoUs013AcceptanceMySqlIT.fx(()->stage.close());shell=null;stage=null;open();int withShell=listeners();String displayed=label("greeting").getText();
  PoUs013AcceptanceMySqlIT.fx(()->{Account a=SessionContext.getCurrentUser().orElseThrow();var workerError=new AtomicReference<Throwable>();Thread worker=new Thread(()->{try{assertTrue(SessionContext.refreshCurrentUser(a,new Account(a.userId(),a.username(),"Queued new name",a.role())));}catch(Throwable failure){workerError.set(failure);}});worker.start();try{worker.join(5000);}catch(InterruptedException e){throw new RuntimeException(e);}assertFalse(worker.isAlive());if(workerError.get()!=null)throw new AssertionError(workerError.get());shell.close();});
  PoUs013AcceptanceMySqlIT.fx(()->assertEquals(displayed,label("greeting").getText()));assertEquals(withShell-1,listeners());
 }
 @Test void S07_badObserverDoesNotBreakPublicationOrBypassIdentityGuard()throws Exception{
  open();long session=SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElseThrow());try(var ignored=SessionContext.addListener(value->{throw new RuntimeException("Synthetic observer failure");})){
   assertEquals(PersonalAccountResult.Status.SUCCESS,f.svc.updateName(f.version(),"Observer safe name").status());PoUs013AcceptanceMySqlIT.fx(()->{assertEquals("Observer safe name",label("greeting").getText());home();});assertEquals(0,logout.get());assertTrue(SessionContext.currentAccountForSession(session).isPresent());
  }
 }
}