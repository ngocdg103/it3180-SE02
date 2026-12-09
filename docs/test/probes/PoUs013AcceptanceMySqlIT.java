package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.controllers.*;
import com.bluemoon.views.AuthenticationNavigator;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mindrot.jbcrypt.BCrypt;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Independent PO P01-P15 harness. Real JDBC/Service/FXML; no production source or baseline assertions edited. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
@TestMethodOrder(MethodOrderer.MethodName.class)
class PoUs013AcceptanceMySqlIT {
 static DatabaseConnection db; static final String OLD="Po-original-9";
 static final String HASH=BCrypt.hashpw(OLD,BCrypt.gensalt(4));
 long id; String user; AuthService auth; PersonalAccountServiceImpl svc;
 static void script(String f)throws Exception{
  String sql=Files.readString(Path.of(f)).replaceAll("(?m)^\\s*--.*$","");
  try(var c=db.getConnection();var s=c.createStatement()){for(String q:sql.split(";"))if(!q.isBlank())s.execute(q);}
 }
 @BeforeAll static void init()throws Exception{
  db=new DatabaseConnection(DatabaseConfig.load());try(var c=db.getConnection()){assertEquals("po_us013_accept_test",c.getCatalog());assertEquals("MySQL",c.getMetaData().getDatabaseProductName());}
  script("database/schema.sql");script("database/migrations/us013_account_version.sql");script("database/migrations/us019_audit_log.sql");
  var f=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);f.complete(null);});}catch(IllegalStateException e){f.complete(null);}f.get(15,TimeUnit.SECONDS);
 }
 @BeforeEach void fixture()throws Exception{
  user="po"+UUID.randomUUID().toString().replace("-","").substring(0,20);
  try(var c=db.getConnection();var s=c.prepareStatement("INSERT INTO users(username,password_hash,ho_ten,role) VALUES(?,?,'PO Original','RESIDENT')",Statement.RETURN_GENERATED_KEYS)){
   s.setString(1,user);s.setString(2,HASH);s.executeUpdate();try(var r=s.getGeneratedKeys()){assertTrue(r.next());id=r.getLong(1);}
  }
  auth=new AuthService(new AccountDAO(db));svc=new PersonalAccountServiceImpl(new PersonalAccountDAO(db,new SessionAuditTrail()));assertTrue(auth.login(user,OLD).isSuccess());
 }
 @AfterEach void clear(){auth.logout();}
 String col(String expr)throws Exception{try(var c=db.getConnection();var s=c.prepareStatement("SELECT "+expr+" FROM users WHERE id=?")){s.setLong(1,id);try(var r=s.executeQuery()){assertTrue(r.next());return r.getString(1);}}}
 void exec(String q)throws Exception{try(var c=db.getConnection();var s=c.createStatement()){s.execute(q);}}
 String audits()throws Exception{var out=new ArrayList<String>();try(var c=db.getConnection();var s=c.prepareStatement("SELECT CONCAT_WS('|',actor_user_id,actor_username,action,object_id,outcome,COALESCE(before_data,''),COALESCE(after_data,'')) FROM audit_logs WHERE object_id=? ORDER BY id")){s.setString(1,""+id);try(var r=s.executeQuery()){while(r.next())out.add(r.getString(1));}}return out.toString();}
 String fingerprint()throws Exception{return col("CONCAT_WS('|',username,ho_ten,role,trang_thai,password_hash,so_lan_sai,COALESCE(locked_until,''),version)")+audits();}
 long version(){var r=svc.view();assertEquals(Status.SUCCESS,r.status());return r.profile().version();}
 void reset()throws Exception{auth.logout();try(var c=db.getConnection();var s=c.prepareStatement("UPDATE users SET password_hash=?,so_lan_sai=0,trang_thai='ACTIVE',locked_until=NULL WHERE id=?")){s.setString(1,HASH);s.setLong(2,id);s.executeUpdate();}assertTrue(auth.login(user,OLD).isSuccess());}
 static void fx(Runnable r)throws Exception{var f=new CompletableFuture<Void>();Platform.runLater(()->{try{r.run();f.complete(null);}catch(Throwable e){f.completeExceptionally(e);}});try{f.get(20,TimeUnit.SECONDS);}catch(ExecutionException e){if(e.getCause() instanceof Error error)throw error;if(e.getCause() instanceof Exception ex)throw ex;throw e;}}
 static void idle(PersonalAccountController ui)throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(25);while(System.nanoTime()<end){var b=new AtomicBoolean();fx(()->b.set(ui.busyProperty().get()));if(!b.get())return;Thread.sleep(20);}fail("UI did not settle");}
 static <T>T node(Parent p,String key,Class<T> t){return t.cast(p.lookup("#"+key));}

 @Test void P01_allRolesViewOwnSqlIdentityWithoutSecrets()throws Exception{
  for(Role role:Role.values()){
   exec("UPDATE users SET role='"+role.name()+"' WHERE id="+id);assertTrue(auth.login(user,OLD).isSuccess());
   var r=svc.view();assertEquals(Status.SUCCESS,r.status());var a=r.profile().account();assertEquals(id,a.userId());assertEquals(col("ho_ten"),a.hoTen());assertEquals(role,a.role());assertEquals(col("version"),""+r.profile().version());assertFalse(r.toString().contains(HASH));assertFalse(r.toString().contains(OLD));
  }
 }
 @Test void P02_renameRefreshesExistingDashboardAndPreservesNavigation()throws Exception{
  exec("UPDATE users SET role='ADMIN' WHERE id="+id);assertTrue(auth.login(user,OLD).isSuccess());
  Account original=SessionContext.getCurrentUser().orElseThrow();Stage[] stage={null};Parent[] root={null};DashboardController[] dashboard={null};var logouts=new AtomicInteger();
  try{
   fx(()->{stage[0]=new Stage();dashboard[0]=new DashboardController(auth,original,logouts::incrementAndGet);var loader=new FXMLLoader(getClass().getResource("/com/bluemoon/views/DashboardView.fxml"));loader.setControllerFactory(t->dashboard[0]);try{root[0]=loader.load();}catch(Exception e){throw new RuntimeException(e);}stage[0].setScene(new Scene(root[0],1000,760));stage[0].show();});
   assertEquals(Status.SUCCESS,svc.updateName(version(),"PO Updated Unicode Ánh").status());assertEquals("PO Updated Unicode Ánh",col("ho_ten"));assertEquals("PO Updated Unicode Ánh",SessionContext.getCurrentUser().orElseThrow().hoTen());
   fx(()->{
    String shown=node(root[0],"greeting",Label.class).getText();node(root[0],"homeButton",Button.class).fire();
    assertAll(()->assertTrue(shown.contains("PO Updated Unicode Ánh"),"P02 existing Dashboard still shows: "+shown),()->assertEquals(0,logouts.get(),"P02 home navigation must not invalidate renamed session"),()->assertTrue(SessionContext.getCurrentUser().isPresent(),"P02 session must remain authenticated"));
   });
  }finally{fx(()->{if(dashboard[0]!=null)dashboard[0].close();if(stage[0]!=null)stage[0].close();});}
 }
 @Test void P03_forgedUsernameRoleAndImmutableInputsDenied()throws Exception{
  Account a=SessionContext.getCurrentUser().orElseThrow();String before=fingerprint();long v=version();
  for(Account forged:List.of(new Account(id,"anotheruser",a.hoTen(),a.role()),new Account(id,user,a.hoTen(),Role.ADMIN),new Account(id+999999,user,a.hoTen(),a.role()))){
   SessionContext.setCurrentUser(forged);assertNotEquals(Status.SUCCESS,svc.updateName(v,"Tampered").status());assertNotEquals(Status.SUCCESS,svc.view().status());assertEquals(before,fingerprint());
  }
  assertTrue(Arrays.stream(PersonalAccountService.class.getMethods()).noneMatch(m->m.getName().matches("setRole|setStatus|setUsername|updateOtherAccount")));
 }
 @Test void P04_nameBlankAndOneFiftyFiftyOneBoundaries()throws Exception{
  for(String invalid:Arrays.asList(null,""," \t\n","x".repeat(51))){String before=fingerprint();assertEquals(Status.VALIDATION_ERROR,svc.updateName(version(),invalid).status());assertEquals(before,fingerprint());}
  for(String valid:List.of("Á","Á".repeat(50))){assertEquals(Status.SUCCESS,svc.updateName(version(),valid).status());assertEquals(valid,col("ho_ten"));}
 }
 @Test void P05_passwordBcryptCost12LogoutAndOldNewLogin()throws Exception{
  String next="Po-new-secret-9";assertEquals(Status.SIGNED_OUT,svc.changePassword(new PasswordChangeForm(version(),OLD,next,next)).status());String hash=col("password_hash");assertTrue(hash.startsWith("$2a$12$"));assertTrue(BCrypt.checkpw(next,hash));assertFalse(BCrypt.checkpw(OLD,hash));assertTrue(auth.currentUser().isEmpty());assertFalse(auth.login(user,OLD).isSuccess());assertTrue(auth.login(user,next).isSuccess());
 }
 @Test void P06_badPasswordFieldsHaveNoSideEffects()throws Exception{
  long v=version();String before=fingerprint();Account session=auth.currentUser().orElseThrow();
  for(PasswordChangeForm f:Arrays.asList(null,new PasswordChangeForm(v,null,"New-secret","New-secret"),new PasswordChangeForm(v,OLD,null,null),new PasswordChangeForm(v,OLD,"New-secret",null),new PasswordChangeForm(v,"Wrong-secret","New-secret","New-secret"),new PasswordChangeForm(v,OLD,OLD,OLD),new PasswordChangeForm(v,OLD,"New-secret","Different-secret"))){assertEquals(Status.VALIDATION_ERROR,svc.changePassword(f).status());assertEquals(before,fingerprint());assertSame(session,auth.currentUser().orElseThrow());}
 }
 @Test void P07_passwordCharacterAndUtf8ByteBoundaries()throws Exception{
  for(String invalid:List.of("12345","x".repeat(73),"é".repeat(36)+"x")){String before=fingerprint();assertEquals(Status.VALIDATION_ERROR,svc.changePassword(new PasswordChangeForm(version(),OLD,invalid,invalid)).status());assertEquals(before,fingerprint());}
  for(String valid:List.of("123456","x".repeat(71),"x".repeat(72),"é".repeat(36))){assertEquals(Status.SIGNED_OUT,svc.changePassword(new PasswordChangeForm(version(),OLD,valid,valid)).status());assertTrue(BCrypt.checkpw(valid,col("password_hash")));reset();}
 }
 @Test void P08_passwordWhitespaceIsNotTrimmed()throws Exception{
  String next=" padded-secret ";assertEquals(Status.SIGNED_OUT,svc.changePassword(new PasswordChangeForm(version(),OLD,next,next)).status());assertFalse(auth.login(user,next.trim()).isSuccess());assertTrue(auth.login(user,next).isSuccess());
 }
 @Test void P09_absentSessionAndLockedAccountCannotWrite()throws Exception{
  long v=version();auth.logout();String before=fingerprint();assertEquals(Status.DENIED,svc.updateName(v,"No session").status());assertEquals(Status.DENIED,svc.changePassword(new PasswordChangeForm(v,OLD,"New-secret","New-secret")).status());assertEquals(before,fingerprint());
  assertTrue(auth.login(user,OLD).isSuccess());exec("UPDATE users SET trang_thai='LOCKED' WHERE id="+id);before=fingerprint();assertEquals(Status.DENIED,svc.view().status());assertEquals(Status.DENIED,svc.updateName(v,"Locked").status());assertEquals(before,fingerprint());
 }
 @Test void P10_concurrentSameVersionCommitsExactlyOne()throws Exception{
  long v=version();var pool=Executors.newFixedThreadPool(2);var go=new CountDownLatch(1);try{var a=pool.submit(()->{go.await();return svc.updateName(v,"Writer One").status();});var b=pool.submit(()->{go.await();return svc.updateName(v,"Writer Two").status();});go.countDown();var values=List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));assertEquals(1,Collections.frequency(values,Status.SUCCESS));assertEquals(1,Collections.frequency(values,Status.CONFLICT));assertEquals(v+1,Long.parseLong(col("version")));assertEquals(col("ho_ten"),auth.currentUser().orElseThrow().hoTen());}finally{pool.shutdownNow();}
 }
 @Test void P11_realAuditInsertThenExceptionRollsBackEverything()throws Exception{
  var failureSvc=new PersonalAccountServiceImpl(new PersonalAccountDAO(db,(c,a,o,b,n)->{new SessionAuditTrail().record(c,a,o,b,n);throw new SQLException("DO_NOT_LEAK_SQL_PASSWORD");}));
  long v=version();String before=fingerprint();Account old=auth.currentUser().orElseThrow();
  var rename=failureSvc.updateName(v,"Should rollback");assertEquals(Status.SYSTEM_ERROR,rename.status());assertEquals(before,fingerprint());assertSame(old,auth.currentUser().orElseThrow());assertFalse(rename.toString().contains("DO_NOT_LEAK"));
  var change=failureSvc.changePassword(new PasswordChangeForm(v,OLD,"New-secret","New-secret"));assertEquals(Status.SYSTEM_ERROR,change.status());assertEquals(before,fingerprint());assertSame(old,auth.currentUser().orElseThrow());
 }
 @Test void P12_logoutCannotBeUndoneByDelayedProfileCommit()throws Exception{
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);long v=version();
  var slow=new PersonalAccountServiceImpl(new PersonalAccountDAO(db,(c,a,o,b,n)->{new SessionAuditTrail().record(c,a,o,b,n);entered.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new SQLException("timeout");}catch(InterruptedException e){throw new SQLException(e);}}));
  var pool=Executors.newFixedThreadPool(2);try{var change=pool.submit(()->slow.updateName(v,"Delayed name"));assertTrue(entered.await(10,TimeUnit.SECONDS));var logout=pool.submit(()->auth.logout());release.countDown();assertEquals(Status.SUCCESS,change.get(20,TimeUnit.SECONDS).status());logout.get(20,TimeUnit.SECONDS);assertTrue(auth.currentUser().isEmpty());assertEquals(Status.DENIED,svc.view().status());}finally{release.countDown();pool.shutdownNow();}
 }
 @Test void P13_auditActorAndRedactionMatchSqlWithoutSecrets()throws Exception{
  String name="Unique Full Personal Name";assertEquals(Status.SUCCESS,svc.updateName(version(),name).status());assertEquals(Status.SIGNED_OUT,svc.changePassword(new PasswordChangeForm(version(),OLD,"Audit-new-secret","Audit-new-secret")).status());String rows=audits();assertTrue(rows.contains(id+"|"+user+"|ACCOUNT_PROFILE_UPDATE|"+id+"|SUCCESS"));assertTrue(rows.contains("ACCOUNT_PASSWORD_CHANGE"));for(String secret:List.of(name,"PO Original",OLD,"Audit-new-secret",HASH,col("password_hash")))assertFalse(rows.contains(secret),"Secret present in audit");
 }
 @Test void P14_realAuthSixthFailureAndExpiryRegression()throws Exception{
  var now=Instant.parse("2026-12-09T00:00:00Z");var fixed=new AuthService(new AccountDAO(db),Clock.fixed(now,ZoneOffset.UTC));for(int n=1;n<=5;n++)assertEquals(AuthStatus.INVALID_CREDENTIALS,fixed.login(user,"Wrong-password").status());assertEquals(AuthStatus.ACCOUNT_LOCKED,fixed.login(user,"Wrong-password").status());assertEquals("6",col("so_lan_sai"));assertEquals(AuthStatus.ACCOUNT_LOCKED,new AuthService(new AccountDAO(db),Clock.fixed(now.plusSeconds(299),ZoneOffset.UTC)).login(user,OLD).status());assertTrue(new AuthService(new AccountDAO(db),Clock.fixed(now.plusSeconds(300),ZoneOffset.UTC)).login(user,OLD).isSuccess());assertEquals(Role.RESIDENT,SessionContext.getCurrentRole());fixed.logout();assertTrue(SessionContext.getCurrentUser().isEmpty());
 }
 @Test void P15_realUiAsyncNoDoubleSubmitAndPasswordNavigatesLogin()throws Exception{
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var writes=new AtomicInteger();
  var controlled=new PersonalAccountServiceImpl(new PersonalAccountDAO(db,(c,a,o,b,n)->{assertFalse(Platform.isFxApplicationThread());writes.incrementAndGet();new SessionAuditTrail().record(c,a,o,b,n);if(a==AuditAction.ACCOUNT_PROFILE_UPDATE){entered.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new SQLException("timeout");}catch(InterruptedException e){throw new SQLException(e);}}}));
  Stage[] stage={null};PersonalAccountController[] ui={null};var signedOut=new AtomicInteger();
  try{
   fx(()->{stage[0]=new Stage();ui[0]=new PersonalAccountController(controlled,()->{signedOut.incrementAndGet();new AuthenticationNavigator(stage[0],auth).showLogin();});stage[0].setScene(new Scene(ui[0].view(),850,650));stage[0].show();});idle(ui[0]);
   fx(()->{node(ui[0].view(),"personalName",TextField.class).setText("UI own name");node(ui[0].view(),"personalSave",Button.class).fire();});assertTrue(entered.await(10,TimeUnit.SECONDS));
   fx(()->{assertTrue(ui[0].busyProperty().get());assertTrue(node(ui[0].view(),"personalSave",Button.class).isDisabled());node(ui[0].view(),"personalSave",Button.class).fire();});release.countDown();idle(ui[0]);assertEquals(1,writes.get());assertEquals("UI own name",col("ho_ten"));assertEquals("UI own name",auth.currentUser().orElseThrow().hoTen());
   fx(()->{node(ui[0].view(),"personalCurrent",PasswordField.class).setText(OLD);node(ui[0].view(),"personalNew",PasswordField.class).setText("Ui-new-secret");node(ui[0].view(),"personalConfirm",PasswordField.class).setText("Ui-new-secret");node(ui[0].view(),"personalPassword",Button.class).fire();});idle(ui[0]);fx(()->{assertEquals(1,signedOut.get());assertNotNull(stage[0].getScene().lookup("#loginButton"));assertTrue(auth.currentUser().isEmpty());});assertTrue(BCrypt.checkpw("Ui-new-secret",col("password_hash")));
  }finally{release.countDown();fx(()->{if(ui[0]!=null)ui[0].dispose();if(stage[0]!=null)stage[0].close();});}
 }
}