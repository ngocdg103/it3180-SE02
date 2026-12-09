package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.controllers.ContributionController;
import com.bluemoon.dao.*;
import com.bluemoon.dao.ContributionRepository.Recorded;
import com.bluemoon.models.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Independent PO acceptance. All rows are SYNTHETIC_TEST_ONLY, not BQT evidence. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
@Timeout(90)
class PoUs010AcceptanceMySqlIT {
 static DatabaseConnection db;
 static final String HO="PO010_HO", EMPTY_HO="PO010_NO_PAY";
 static final AtomicLong USERS=new AtomicLong(91000);
 final LocalDate today=LocalDate.now(ZoneId.of("Asia/Bangkok"));
 String code; ContributionService real; ContributionController ui; Probe bridge; Account actor;
 final List<CountDownLatch> releases=new ArrayList<>();
 static void sqlScript(String file)throws Exception{
  String text=Files.readString(Path.of("database",file)).replaceAll("(?m)^\\s*--.*$","");
  try(var c=db.getConnection();var s=c.createStatement()){for(String q:text.split(";"))if(!q.isBlank())s.execute(q);}
 }
 @BeforeAll static void setup()throws Exception{
  assertEquals("1",System.getenv("BLUEMOON_MYSQL_TEST"));
  db=new DatabaseConnection(DatabaseConfig.load());
  try(var c=db.getConnection()){assertEquals("po_us010_accept_test",c.getCatalog());}
  for(String f:List.of("schema.sql","migrations/us001_household_apartment.sql","migrations/us005_fee_types.sql","migrations/us006_fee_rates.sql","migrations/us007_billing.sql","migrations/us008_receipts.sql","migrations/us019_audit_log.sql","migrations/us010_contributions.sql"))sqlScript(f);
  try(var c=db.getConnection();var s=c.createStatement()){
   s.execute("INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('P0901',1,80,'DANG_O'),('P0902',1,80,'DANG_O')");
   s.execute("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('"+HO+"','P0901','2026-01-01'),('"+EMPTY_HO+"','P0902','2026-01-01')");
  }
  var ready=new CompletableFuture<Void>();
  try{Platform.startup(()->{Platform.setImplicitExit(false);ready.complete(null);});}catch(IllegalStateException already){ready.complete(null);}
  ready.get(15,TimeUnit.SECONDS);
 }
 @BeforeEach void before(){
  actor=new Account(USERS.incrementAndGet(),"po010-synthetic","SYNTHETIC_TEST_ONLY",Role.ACCOUNTANT);SessionContext.setCurrentUser(actor);
  code="PO"+UUID.randomUUID().toString().replace("-","").substring(0,16);
  real=ContributionServiceImpl.create(db);bridge=new Probe(real);
 }
 @AfterEach void after()throws Exception{for(var l:releases)l.countDown();if(ui!=null)fx(ui::dispose);SessionContext.clear();}
 static void fx(Runnable r)throws Exception{var done=new CompletableFuture<Void>();Platform.runLater(()->{try{r.run();done.complete(null);}catch(Throwable t){done.completeExceptionally(t);}});done.get(15,TimeUnit.SECONDS);}
 @SuppressWarnings("unchecked") <T>T node(String id){return(T)ui.view().lookup("#"+id);}
 void open()throws Exception{fx(()->{ui=new ContributionController(bridge);new Scene(ui.view(),1100,900);ui.view().applyCss();ui.view().layout();});idle();}
 void idle()throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);while(System.nanoTime()<end){var busy=new AtomicBoolean();fx(()->busy.set(ui.busyProperty().get()));if(!busy.get())return;Thread.sleep(20);}fail("PO UI did not settle");}
 void click(String id)throws Exception{fx(()->this.<Button>node(id).fire());idle();}
 void text(String id,String value)throws Exception{fx(()->this.<TextInputControl>node(id).setText(value));}
 void fresh()throws Exception{click("contributionNew");}
 ContributionCampaign campaign(){return new ContributionCampaign(code,"SYNTHETIC_TEST_ONLY campaign",today.minusDays(2),today.plusDays(2));}
 void seed(){assertTrue(real.createCampaign(campaign()).isSuccess());}
 Contribution pay(UUID id,String value){return new Contribution(id,code,HO,new BigDecimal(value),today,"PO_PRIVATE_PAYER","PO_PRIVATE_NOTE");}
 void input(String amount)throws Exception{fx(()->{
  var combo=this.<ComboBox<ContributionCampaign>>node("contributionCampaign");combo.setValue(combo.getItems().stream().filter(x->x.code().equals(code)).findFirst().orElseThrow());
  this.<TextField>node("contributionHousehold").setText(HO);this.<TextField>node("contributionAmount").setText(amount);this.<TextField>node("contributionPayer").setText("PO_PRIVATE_PAYER");
  this.<DatePicker>node("contributionDate").setValue(today);this.<CheckBox>node("contributionIncludeNote").setSelected(true);this.<TextArea>node("contributionNote").setText("PO_PRIVATE_NOTE");
 });}
 long count(String query,Object...args)throws Exception{try(var c=db.getConnection();var s=c.prepareStatement(query)){for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);try(var r=s.executeQuery()){assertTrue(r.next());return r.getLong(1);}}}
 long rows()throws Exception{return count("SELECT COUNT(*) FROM contributions WHERE campaign_code=?",code);}
 long audit(UUID id)throws Exception{return count("SELECT COUNT(*) FROM audit_logs WHERE object_id=? AND action='CONTRIBUTION_RECORD'",id.toString());}
 Map<String,Long> financial()throws Exception{var m=new TreeMap<String,Long>();for(String t:List.of("invoices","invoice_lines","billing_periods","phieu_thu","apartment_credit")){
  if(count("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name=?",t)==1)m.put(t,count("SELECT COUNT(*) FROM "+t));
 }assertTrue(m.containsKey("invoices"));assertTrue(m.containsKey("phieu_thu"));return m;}
 List<Long> totals()throws Exception{return List.of(count("SELECT COUNT(*) FROM contribution_campaigns"),count("SELECT COUNT(*) FROM contributions"),count("SELECT COUNT(*) FROM audit_logs"));}
 static final class Probe implements ContributionService{
  final ContributionService delegate;final List<Contribution> records=new CopyOnWriteArrayList<>();final AtomicInteger creates=new AtomicInteger(),reads=new AtomicInteger();
  volatile CountDownLatch entered,release;volatile boolean blockRead,blockRecord,afterRecord;
  Probe(ContributionService d){delegate=d;}
  void thread(){assertFalse(Platform.isFxApplicationThread(),"JDBC/Service must not execute on FX thread");}
  void barrier(){entered.countDown();try{assertTrue(release.await(15,TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}
  public ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign x){thread();creates.incrementAndGet();return delegate.createCampaign(x);}
  public ContributionResult<Recorded> record(Contribution x){thread();records.add(x);if(blockRecord&&!afterRecord)barrier();var r=delegate.record(x);if(blockRecord&&afterRecord)barrier();return r;}
  public ContributionResult<List<ContributionCampaign>> listCampaigns(){thread();reads.incrementAndGet();if(blockRead)barrier();return delegate.listCampaigns();}
  public ContributionResult<List<Contribution>> listContributions(String c){thread();reads.incrementAndGet();return delegate.listContributions(c);}
 }
 void block(boolean read,boolean after){bridge.entered=new CountDownLatch(1);bridge.release=new CountDownLatch(1);releases.add(bridge.release);bridge.blockRead=read;bridge.blockRecord=!read;bridge.afterRecord=after;}
 void safeMessage()throws Exception{fx(()->{String s=this.<Label>node("contributionMessage").getText();for(String secret:List.of("SELECT ","SQLException","PO_PRIVATE","jdbc:mysql","credential","password"))assertFalse(s.contains(secret),s);});}
 @Test void P01_ac01UiCreateReadRecordAtomicAuditAndNoBilling()throws Exception{
  var before=financial();open();fx(()->{this.<TextField>node("campaignCode").setText(code);this.<TextField>node("campaignName").setText(campaign().name());this.<DatePicker>node("campaignStarts").setValue(campaign().startsOn());this.<DatePicker>node("campaignEnds").setValue(campaign().endsOn());});click("campaignCreate");
  assertEquals(1,count("SELECT COUNT(*) FROM contribution_campaigns WHERE code=?",code));
  assertEquals(1,count("SELECT COUNT(*) FROM audit_logs WHERE object_id=? AND action='CONTRIBUTION_CAMPAIGN_CREATE' AND actor_user_id=? AND actor_role='ACCOUNTANT'",code,actor.userId()));
  input("123456");click("contributionRecord");var sent=bridge.records.get(0);assertEquals(1,rows());assertEquals(1,audit(sent.requestId()));click("contributionView");
  fx(()->assertEquals(List.of(sent),this.<TableView<Contribution>>node("contributionTable").getItems()));assertEquals(before,financial());assertEquals(0,count("SELECT COUNT(*) FROM contributions WHERE ma_ho=?",EMPTY_HO));
  try(var c=db.getConnection();var s=c.prepareStatement("SELECT CAST(after_data AS CHAR) FROM audit_logs WHERE object_id=?")){s.setString(1,sent.requestId().toString());try(var r=s.executeQuery()){assertTrue(r.next());String data=r.getString(1);assertFalse(data.contains("PO_PRIVATE"));assertFalse(data.contains("password"));}}
 }
 @Test void P02_ac02MultipleContributionsUuidReplayConflict()throws Exception{
  seed();open();input("10");click("contributionRecord");input("20");click("contributionRecord");assertEquals(2,rows());
  var a=bridge.records.get(0);assertNotEquals(a.requestId(),bridge.records.get(1).requestId());var replay=real.record(a);assertTrue(replay.isSuccess());assertTrue(replay.data().replayed());
  assertEquals(ContributionResult.Status.REQUEST_CONFLICT,real.record(new Contribution(a.requestId(),code,HO,BigDecimal.valueOf(11),today,a.payer(),a.note())).status());assertEquals(2,rows());assertEquals(1,audit(a.requestId()));
 }
 @Test void P03_ac02DoubleClickLoadingAndFxResponsive()throws Exception{
  seed();open();input("300");block(false,false);fx(()->{this.<Button>node("contributionRecord").fire();this.<Button>node("contributionRecord").fire();});assertTrue(bridge.entered.await(10,TimeUnit.SECONDS));
  fx(()->{assertTrue(ui.busyProperty().get());assertTrue(this.<Button>node("contributionRecord").isDisabled());assertTrue(ui.view().lookupAll(".progress-indicator").stream().anyMatch(javafx.scene.Node::isVisible));});
  assertEquals(1,bridge.records.size());bridge.release.countDown();idle();assertEquals(1,rows());assertEquals(1,audit(bridge.records.get(0).requestId()));
 }
 ContributionService unknownCommit(boolean landed){var opened=new AtomicInteger();return new ContributionServiceImpl(()->{
  int n=opened.incrementAndGet();if(n==2)throw new SQLException("PO_PRIVATE reconciliation unavailable");var c=db.getConnection();if(n!=1)return c;
  return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
   if(m.getName().equals("commit")){if(landed)c.commit();else c.rollback();throw new SQLException("PO_PRIVATE unknown commit credential");}
   try{return m.invoke(c,a);}catch(InvocationTargetException e){throw e.getCause();}
  });
 },new ContributionDAO(new SessionAuditTrail()),new RoleBasedAuthorizationService(null));}
 void runUnknown(boolean landed,boolean reopen)throws Exception{
  seed();var faulty=unknownCommit(landed);bridge=new Probe(new ContributionService(){
   public ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign c){return real.createCampaign(c);}public ContributionResult<Recorded> record(Contribution c){return faulty.record(c);}
   public ContributionResult<List<ContributionCampaign>> listCampaigns(){return real.listCampaigns();}public ContributionResult<List<Contribution>> listContributions(String c){return real.listContributions(c);}
  });open();input("400");click("contributionRecord");assertEquals(landed?1:0,rows());var sent=bridge.records.get(0);safeMessage();
  fx(()->{assertTrue(this.<TextField>node("contributionAmount").isDisabled());assertFalse(this.<Button>node("contributionNew").isVisible());assertTrue(this.<Button>node("contributionRetry").isVisible());});
  if(reopen){fx(ui::dispose);ui=null;open();}
  click("contributionRetry");assertEquals(2,bridge.records.size());assertEquals(sent,bridge.records.get(1));assertEquals(1,rows());assertEquals(1,audit(sent.requestId()));
 }
 @Test void P04_ac02UnknownCommitLandedKeepsFullPayloadAcrossCloseAndRetry()throws Exception{runUnknown(true,true);}
 @Test void P05_ac02UnknownCommitNotLandedRetriesSameUuidOnce()throws Exception{runUnknown(false,false);}
 @Test void P06_ac03UiMoneyValidationNoWriteOrAudit()throws Exception{
  seed();open();var before=totals();for(String bad:List.of("","0","-1","1.1","abc","1e3","10000000000000000000")){input(bad);click("contributionRecord");safeMessage();assertEquals(before,totals());}assertTrue(bridge.records.isEmpty());
 }
 @Test void P07_ac03MissingReferencesDatesAndDuplicateNoSideEffects()throws Exception{
  seed();var before=totals();assertEquals(ContributionResult.Status.NOT_FOUND,real.record(new Contribution(UUID.randomUUID(),"NO_SUCH_PO",HO,BigDecimal.ONE,today,"SYNTHETIC",null)).status());
  open();input("10");text("contributionHousehold","NO_SUCH_PO");click("contributionRecord");assertEquals(before,totals());fresh();
  for(var day:List.of(today.minusDays(3),today.plusDays(1),today.plusDays(3))){input("10");fx(()->this.<DatePicker>node("contributionDate").setValue(day));click("contributionRecord");assertEquals(before,totals());}
  assertEquals(ContributionResult.Status.DUPLICATE,real.createCampaign(new ContributionCampaign(code,"OTHER",today,today)).status());assertEquals(before,totals());
  for(var day:List.of(today.minusDays(3),today.plusDays(1)))assertEquals(ContributionResult.Status.VALIDATION_ERROR,real.record(new Contribution(UUID.randomUUID(),code,HO,BigDecimal.ONE,day,"SYNTHETIC",null)).status());assertEquals(before,totals());
 }
 @Test void P08_ac03CampaignAndPayerNoteBoundaries()throws Exception{
  open();var before=totals();for(String bad:List.of("","!bad","A".repeat(21))){fx(()->{this.<TextField>node("campaignCode").setText(bad);this.<TextField>node("campaignName").setText("valid");this.<DatePicker>node("campaignStarts").setValue(today);this.<DatePicker>node("campaignEnds").setValue(today);});click("campaignCreate");assertEquals(before,totals());}
  code="B"+code+"Z";assertEquals(20,code.length());text("campaignCode",code);
  for(String bad:List.of(""," ","越".repeat(101))){text("campaignName",bad);click("campaignCreate");assertEquals(before,totals());}
  text("campaignName","越".repeat(100));fx(()->this.<DatePicker>node("campaignStarts").setValue(today.plusDays(1)));click("campaignCreate");assertEquals(before,totals());
  fx(()->this.<DatePicker>node("campaignStarts").setValue(today));click("campaignCreate");assertEquals(1,count("SELECT COUNT(*) FROM contribution_campaigns WHERE code=?",code));var campaignOnly=totals();
  for(String p:List.of(""," ","越".repeat(101))){input("1");text("contributionPayer",p);click("contributionRecord");assertEquals(campaignOnly,totals());}
  input("1");text("contributionNote","越".repeat(256));click("contributionRecord");assertEquals(campaignOnly,totals());
  input("9999999999999999999");text("contributionPayer","越".repeat(100));text("contributionNote","越".repeat(255));click("contributionRecord");assertEquals(1,rows());
 }
 @Test void P09_ac04RolesUiAndServiceReadWriteMatrix()throws Exception{
  seed();var before=totals();for(Role role:Arrays.asList(Role.ADMIN,Role.RESIDENT,null)){
   if(role==null)SessionContext.clear();else SessionContext.setCurrentUser(new Account(USERS.incrementAndGet(),"po-role","SYNTHETIC",role));
   assertEquals(ContributionResult.Status.DENIED,real.record(pay(UUID.randomUUID(),"1")).status());assertEquals(ContributionResult.Status.DENIED,real.createCampaign(new ContributionCampaign(code+"X","Denied",today,today)).status());
   assertEquals(role==Role.ADMIN,real.listCampaigns().isSuccess());assertEquals(role==Role.ADMIN,real.listContributions(code).isSuccess());int reads=bridge.reads.get();open();
   fx(()->{assertFalse(this.<Button>node("campaignCreate").getParent().isVisible());this.<Button>node("campaignCreate").fire();this.<Button>node("contributionRecord").fire();});assertEquals(0,bridge.creates.get());assertTrue(bridge.records.isEmpty());if(role!=Role.ADMIN)assertEquals(reads,bridge.reads.get());fx(ui::dispose);ui=null;
  }assertEquals(before,totals());
 }
 @Test void P10_ac04SessionSwitchBeforeServiceDispatchDeniesWithoutWrite()throws Exception{
  seed();open();input("100");block(false,false);fx(()->this.<Button>node("contributionRecord").fire());assertTrue(bridge.entered.await(10,TimeUnit.SECONDS));SessionContext.setCurrentUser(new Account(USERS.incrementAndGet(),"po-resident","SYNTHETIC",Role.RESIDENT));bridge.release.countDown();idle();assertEquals(0,rows());assertEquals(0,audit(bridge.records.get(0).requestId()));fx(()->assertTrue(this.<TableView<?>>node("campaignTable").getItems().isEmpty()));safeMessage();
 }
 @Test void P11_ac04CommittedOldActorResponseNotPublishedToNewSession()throws Exception{
  seed();open();input("100");block(false,true);fx(()->this.<Button>node("contributionRecord").fire());assertTrue(bridge.entered.await(10,TimeUnit.SECONDS));assertEquals(1,rows());SessionContext.clear();SessionContext.setCurrentUser(new Account(actor.userId(),actor.username(),actor.hoTen(),actor.role()));bridge.release.countDown();idle();
  fx(()->{assertTrue(this.<TableView<?>>node("campaignTable").getItems().isEmpty());assertTrue(this.<TableView<?>>node("contributionTable").getItems().isEmpty());this.<Button>node("contributionRecord").fire();});assertEquals(1,rows());assertEquals(1,bridge.records.size());
 }
 @Test void P12_ac04RealAuditSqlFailureRollsBackCampaignContributionAndRedactsUi()throws Exception{
  seed();var before=totals();var failing=new ContributionServiceImpl(db::getConnection,new ContributionDAO((c,a,id,b,n)->{new SessionAuditTrail().record(c,a,id,b,n);throw new SQLException("SELECT secret password PO_PRIVATE_PAYER");}),new RoleBasedAuthorizationService(null));
  assertEquals(ContributionResult.Status.SYSTEM_ERROR,failing.createCampaign(new ContributionCampaign(code+"F","PRIVATE",today,today)).status());assertEquals(before,totals());bridge=new Probe(failing);open();input("15");click("contributionRecord");assertEquals(before,totals());safeMessage();assertEquals(0,audit(bridge.records.get(0).requestId()));
 }
 @Test void P13_ac04SessionReplacedInsideWriteRollsBackRowAndAudit()throws Exception{
  seed();var before=totals();var stale=new ContributionServiceImpl(db::getConnection,new ContributionDAO((c,a,id,b,n)->{new SessionAuditTrail().record(c,a,id,b,n);SessionContext.setCurrentUser(new Account(USERS.incrementAndGet(),"po-changed","SYNTHETIC",Role.ADMIN));}),new RoleBasedAuthorizationService(null));
  assertEquals(ContributionResult.Status.DENIED,stale.record(pay(UUID.randomUUID(),"10")).status());assertEquals(before,totals());
 }
 @Test void P14_ac04EmptyReadErrorSessionChangeAndNoUiThreadBlock()throws Exception{
  open();click("contributionView");fx(()->assertTrue(this.<TableView<?>>node("contributionTable").getItems().isEmpty()));
  seed();click("campaignReload");input("1");click("contributionRecord");
  bridge=new Probe(new ContributionService(){public ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign c){return real.createCampaign(c);}public ContributionResult<Recorded> record(Contribution c){return real.record(c);}public ContributionResult<List<ContributionCampaign>> listCampaigns(){return real.listCampaigns();}public ContributionResult<List<Contribution>> listContributions(String c){throw new IllegalStateException("SELECT password PO_PRIVATE");}});
  fx(ui::dispose);ui=null;open();click("contributionView");safeMessage();fx(()->assertTrue(this.<TableView<?>>node("contributionTable").getItems().isEmpty()));
  block(true,false);fx(()->this.<Button>node("campaignReload").fire());assertTrue(bridge.entered.await(10,TimeUnit.SECONDS));fx(()->assertTrue(ui.busyProperty().get()));SessionContext.clear();bridge.release.countDown();idle();fx(()->assertTrue(this.<TableView<?>>node("campaignTable").getItems().isEmpty()));
 }
 @Test void P15_ac02ConcurrentSameUuidOneRowOneAudit()throws Exception{
  seed();var request=pay(UUID.randomUUID(),"77");var start=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(3);try{var futures=new ArrayList<Future<ContributionResult<Recorded>>>();for(int i=0;i<3;i++)futures.add(pool.submit(()->{start.await();return real.record(request);}));start.countDown();int fresh=0;for(var f:futures){var r=f.get(30,TimeUnit.SECONDS);assertTrue(r.isSuccess());if(!r.data().replayed())fresh++;}assertEquals(1,fresh);assertEquals(1,rows());assertEquals(1,audit(request.requestId()));}finally{pool.shutdownNow();}
 }
}
