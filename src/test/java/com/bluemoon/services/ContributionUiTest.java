package com.bluemoon.services;

import com.bluemoon.controllers.ContributionController;
import com.bluemoon.dao.ContributionRepository.Recorded;
import com.bluemoon.models.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Injected fake Service only. These tests do not establish Service RBAC/transaction acceptance. */
class ContributionUiTest {
    static final Clock CLOCK=Clock.fixed(Instant.parse("2026-12-09T05:00:00Z"),ZoneId.of("Asia/Bangkok"));
    static final ContributionCampaign CAMPAIGN=new ContributionCampaign("Ab_1","Đợt đóng góp",LocalDate.of(2026,12,1),LocalDate.of(2026,12,31));
    ContributionController ui;Fake service;
    static <T> ContributionResult<T> failure(ContributionResult.Status status,boolean definitive){return new ContributionResult<>(status,null,definitive,Map.of());}
    static class Fake implements ContributionService {
        List<ContributionCampaign> campaigns=new ArrayList<>(List.of(CAMPAIGN));
        Map<UUID,Contribution> saved=new LinkedHashMap<>();List<Contribution> calls=new ArrayList<>();
        AtomicInteger reads=new AtomicInteger(),creates=new AtomicInteger();
        volatile boolean recordUnknown,createUnknown,readError,duplicateRows;
        volatile ContributionResult.Status refusal;volatile boolean definitive;
        volatile CountDownLatch entered,release;
        void thread(){assertFalse(Platform.isFxApplicationThread());}
        void pause(){if(entered!=null){entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}}
        public ContributionResult<List<ContributionCampaign>> listCampaigns(){thread();reads.incrementAndGet();pause();return readError?failure(ContributionResult.Status.SYSTEM_ERROR,false):ContributionResult.success(List.copyOf(campaigns));}
        public ContributionResult<List<Contribution>> listContributions(String code){thread();reads.incrementAndGet();if(readError)throw new IllegalStateException("SQL credential private");var list=new ArrayList<>(saved.values());if(duplicateRows&&!list.isEmpty())list.add(list.get(0));return ContributionResult.success(List.copyOf(list));}
        public ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign c){thread();creates.incrementAndGet();campaigns.add(c);if(createUnknown){createUnknown=false;throw new IllegalStateException("commit unknown secret");}return ContributionResult.success(c);}
        public ContributionResult<Recorded> record(Contribution c){thread();calls.add(c);pause();if(refusal!=null)return failure(refusal,definitive);boolean replay=saved.putIfAbsent(c.requestId(),c)!=null;
            if(recordUnknown){recordUnknown=false;throw new IllegalStateException("commit unknown private");}return ContributionResult.success(new Recorded(saved.get(c.requestId()),replay));}
    }
    @BeforeAll static void toolkit()throws Exception{var done=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);done.complete(null);});}catch(IllegalStateException e){done.complete(null);}done.get(10,TimeUnit.SECONDS);}
    static void fx(Runnable r)throws Exception{var done=new CompletableFuture<Void>();Platform.runLater(()->{try{r.run();done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}});done.get(10,TimeUnit.SECONDS);}
    @BeforeEach void before(){FeeCategorySessionFixture.use(Role.ACCOUNTANT);service=new Fake();}
    @AfterEach void after()throws Exception{if(service.release!=null)service.release.countDown();if(ui!=null)fx(ui::dispose);SessionContext.clear();}
    @SuppressWarnings("unchecked") <T>T node(String id){return (T)ui.view().lookup("#"+id);}
    void open()throws Exception{fx(()->{ui=new ContributionController(service,CLOCK);new Scene(ui.view(),1100,850);ui.view().applyCss();ui.view().layout();});idle();}
    void idle()throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);while(System.nanoTime()<end){var b=new AtomicBoolean();fx(()->b.set(ui.busyProperty().get()));if(!b.get())return;Thread.sleep(15);}fail("UI timed out");}
    void click(String id)throws Exception{fx(()->this.<Button>node(id).fire());idle();}
    void input()throws Exception{fx(()->{this.<TextField>node("contributionHousehold").setText("HK-1002");this.<TextField>node("contributionAmount").setText("1000.00");this.<TextField>node("contributionPayer").setText("Người nộp");});}
    @Test void createCampaignAndListWithPreservedCaseCode()throws Exception{
        open();fx(()->{this.<TextField>node("campaignCode").setText("Case_code-2");this.<TextField>node("campaignName").setText("Tên đợt");this.<DatePicker>node("campaignStarts").setValue(LocalDate.of(2026,12,1));this.<DatePicker>node("campaignEnds").setValue(LocalDate.of(2026,12,20));});click("campaignCreate");
        assertEquals(1,service.creates.get());assertEquals("Case_code-2",service.campaigns.get(1).code());fx(()->assertEquals(2,this.<TableView<?>>node("campaignTable").getItems().size()));click("campaignReload");assertEquals(2,service.reads.get());
    }
    @Test void recordListAndReplayNeverAppendDuplicateRow()throws Exception{
        service.recordUnknown=true;open();input();click("contributionRecord");
        UUID first=service.calls.get(0).requestId();fx(()->{assertTrue(this.<TextField>node("contributionHousehold").isDisabled());assertFalse(this.<Button>node("contributionNew").isVisible());assertFalse(this.<Label>node("contributionMessage").getText().contains("private"));});
        click("contributionRetry");assertEquals(2,service.calls.size());assertEquals(service.calls.get(0),service.calls.get(1));assertEquals(first,service.calls.get(1).requestId());assertEquals(1,service.saved.size());
        fx(()->assertEquals(1,this.<TableView<?>>node("contributionTable").getItems().size()));service.duplicateRows=true;click("contributionView");fx(()->assertEquals(1,this.<TableView<?>>node("contributionTable").getItems().size()));
    }
    @Test void newRequestAfterCommittedSuccessAllowsLegitimateSecondContribution()throws Exception{
        open();input();click("contributionRecord");input();click("contributionRecord");assertEquals(2,service.saved.size());assertNotEquals(service.calls.get(0).requestId(),service.calls.get(1).requestId());
    }
    @Test void doubleClickAndLoadingDispatchOnlyOnce()throws Exception{
        open();input();service.entered=new CountDownLatch(1);service.release=new CountDownLatch(1);
        fx(()->{this.<Button>node("contributionRecord").fire();this.<Button>node("contributionRecord").fire();});assertTrue(service.entered.await(5,TimeUnit.SECONDS));fx(()->{assertTrue(ui.busyProperty().get());assertTrue(this.<Button>node("contributionRecord").isDisabled());});service.release.countDown();idle();assertEquals(1,service.calls.size());
    }
    @Test void roleVisibilityAndNoSessionNeverBypassServiceBoundary()throws Exception{
        for(var role:Arrays.asList(Role.ADMIN,Role.RESIDENT,null)){
            FeeCategorySessionFixture.use(role);open();fx(()->{assertFalse(this.<Button>node("campaignCreate").isVisible()&&this.<Button>node("campaignCreate").getParent().isVisible());this.<Button>node("campaignCreate").fire();this.<Button>node("contributionRecord").fire();ui.dispose();});ui=null;
        }assertEquals(0,service.creates.get());assertEquals(0,service.calls.size());assertEquals(1,service.reads.get());
    }
    @Test void validationMoneyDatesUnicodeCodeAndOptionalNote()throws Exception{
        open();input();for(String value:List.of("0","-1","1.5","10000000000000000000","1e3")){fx(()->this.<TextField>node("contributionAmount").setText(value));click("contributionRecord");}assertEquals(0,service.calls.size());
        input();fx(()->this.<DatePicker>node("contributionDate").setValue(LocalDate.of(2026,12,10)));click("contributionRecord");assertEquals(0,service.calls.size());
        fx(()->{this.<DatePicker>node("contributionDate").setValue(LocalDate.of(2026,12,9));this.<TextField>node("contributionPayer").setText("越".repeat(101));});click("contributionRecord");assertEquals(0,service.calls.size());
        fx(()->{this.<TextField>node("contributionPayer").setText("越".repeat(100));this.<CheckBox>node("contributionIncludeNote").setSelected(true);this.<TextArea>node("contributionNote").setText("");});click("contributionRecord");assertEquals("",service.calls.get(0).note());assertEquals(new BigDecimal("1000"),service.calls.get(0).amount());
        input();click("contributionRecord");assertNull(service.calls.get(1).note());
        fx(()->{this.<TextField>node("campaignCode").setText(" A ");this.<TextField>node("campaignName").setText("Valid");});click("campaignCreate");assertEquals(0,service.creates.get());
    }
    @Test void definitiveFailureNeedsExplicitNewOperationOtherwiseSameKeyRetry()throws Exception{
        open();input();service.refusal=ContributionResult.Status.VALIDATION_ERROR;service.definitive=true;click("contributionRecord");UUID first=service.calls.get(0).requestId();click("contributionRetry");assertEquals(first,service.calls.get(1).requestId());
        click("contributionNew");service.refusal=null;click("contributionRecord");assertNotEquals(first,service.calls.get(2).requestId());
    }
    @Test void unknownCampaignCreateReconcilesByImmutablePayloadWithoutSecondCreate()throws Exception{
        open();service.createUnknown=true;fx(()->{this.<TextField>node("campaignCode").setText("New");this.<TextField>node("campaignName").setText("New campaign");this.<DatePicker>node("campaignStarts").setValue(LocalDate.of(2026,12,1));this.<DatePicker>node("campaignEnds").setValue(LocalDate.of(2026,12,20));});click("campaignCreate");
        fx(()->assertTrue(this.<TextField>node("campaignCode").isDisabled()));click("campaignReload");assertEquals(1,service.creates.get());fx(()->assertFalse(this.<TextField>node("campaignCode").isDisabled()));
    }
    @Test void emptyErrorAndChangedSessionDiscardSensitiveRows()throws Exception{
        service.campaigns.clear();open();fx(()->assertTrue(this.<TableView<?>>node("campaignTable").getItems().isEmpty()));service.campaigns.add(CAMPAIGN);click("campaignReload");input();click("contributionRecord");service.readError=true;click("contributionView");fx(()->{assertTrue(this.<TableView<?>>node("contributionTable").getItems().isEmpty());assertFalse(this.<Label>node("contributionMessage").getText().contains("credential"));});
        service.readError=false;service.entered=new CountDownLatch(1);service.release=new CountDownLatch(1);fx(()->this.<Button>node("campaignReload").fire());assertTrue(service.entered.await(5,TimeUnit.SECONDS));FeeCategorySessionFixture.use(Role.ACCOUNTANT);service.release.countDown();idle();fx(()->assertTrue(this.<TableView<?>>node("campaignTable").getItems().isEmpty()));
    }
    @Test void rendersForVisualReview()throws Exception{
        open();fx(()->{var stage=new Stage();try{stage.setScene(ui.view().getScene());stage.show();ui.view().applyCss();ui.view().layout();var img=ui.view().snapshot(null,null);var buffer=new java.awt.image.BufferedImage((int)img.getWidth(),(int)img.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);for(int y=0;y<img.getHeight();y++)for(int x=0;x<img.getWidth();x++)buffer.setRGB(x,y,img.getPixelReader().getArgb(x,y));var path=java.nio.file.Path.of("target/us010-ui.png");java.nio.file.Files.createDirectories(path.getParent());javax.imageio.ImageIO.write(buffer,"png",path.toFile());}catch(Exception e){throw new RuntimeException(e);}finally{stage.close();}});
    }
    @Test void unresolvedUuidSurvivesCloseAndLaterDefinitiveRetryFailure()throws Exception{
        service.recordUnknown=true;open();input();click("contributionRecord");UUID id=service.calls.get(0).requestId();
        fx(ui::dispose);ui=null;open();service.refusal=ContributionResult.Status.DENIED;service.definitive=true;click("contributionRetry");
        assertEquals(id,service.calls.get(1).requestId());fx(()->assertFalse(this.<Button>node("contributionNew").isVisible()));
        service.refusal=null;click("contributionRetry");assertEquals(id,service.calls.get(2).requestId());assertEquals(1,service.saved.size());
    }
    @Test void campaignAndNoteBoundariesMatchDtos()throws Exception{
        open();fx(()->{this.<TextField>node("campaignCode").setText("a".repeat(21));this.<TextField>node("campaignName").setText("越".repeat(100));this.<DatePicker>node("campaignStarts").setValue(LocalDate.of(2026,12,1));this.<DatePicker>node("campaignEnds").setValue(LocalDate.of(2026,12,9));});click("campaignCreate");assertEquals(0,service.creates.get());
        fx(()->this.<TextField>node("campaignCode").setText("a".repeat(20)));click("campaignCreate");assertEquals(1,service.creates.get());input();
        fx(()->{this.<CheckBox>node("contributionIncludeNote").setSelected(true);this.<TextArea>node("contributionNote").setText("越".repeat(256));});click("contributionRecord");assertEquals(0,service.calls.size());
        fx(()->{this.<TextArea>node("contributionNote").setText("越".repeat(255));this.<TextField>node("contributionAmount").setText("9999999999999999999");});click("contributionRecord");assertEquals(1,service.calls.size());assertEquals(255,service.calls.get(0).note().codePointCount(0,service.calls.get(0).note().length()));
    }
}
