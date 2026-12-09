package com.bluemoon.services;

import com.bluemoon.controllers.ContributionController;
import com.bluemoon.dao.*;
import com.bluemoon.dao.ContributionRepository.Recorded;
import com.bluemoon.models.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real UI -> Dev-3 Service -> Dev-1 DAO -> isolated MySQL. No production registration. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class ContributionUiMySqlIT {
    ContributionController ui;ContributionService real;Bridge bridge;String code;
    static class Bridge implements ContributionService {
        final ContributionService delegate;boolean loseResponse;final List<Contribution> calls=new ArrayList<>();final AtomicInteger reads=new AtomicInteger();
        Bridge(ContributionService delegate){this.delegate=delegate;}
        public ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign c){assertFalse(Platform.isFxApplicationThread());return delegate.createCampaign(c);}
        public ContributionResult<Recorded> record(Contribution c){assertFalse(Platform.isFxApplicationThread());calls.add(c);var r=delegate.record(c);if(loseResponse&&r.isSuccess()){loseResponse=false;throw new IllegalStateException("simulated response lost after committed audit");}return r;}
        public ContributionResult<List<ContributionCampaign>> listCampaigns(){assertFalse(Platform.isFxApplicationThread());reads.incrementAndGet();return delegate.listCampaigns();}
        public ContributionResult<List<Contribution>> listContributions(String c){assertFalse(Platform.isFxApplicationThread());reads.incrementAndGet();return delegate.listContributions(c);}
    }
    @BeforeAll static void schema()throws Exception{ContributionServiceMySqlIT.schema();ContributionUiTest.toolkit();}
    @BeforeEach void setup(){FeeCategorySessionFixture.use(Role.ACCOUNTANT);real=ContributionServiceImpl.create(ContributionServiceMySqlIT.db);bridge=new Bridge(real);code="UI"+UUID.randomUUID().toString().replace("-","").substring(0,16);}
    @AfterEach void close()throws Exception{if(ui!=null)ContributionUiTest.fx(()->{var fresh=this.<Button>node("contributionNew");if(fresh!=null&&fresh.isVisible()&&!fresh.isDisabled())fresh.fire();ui.dispose();});SessionContext.clear();}
    @SuppressWarnings("unchecked")<T>T node(String id){return (T)ui.view().lookup("#"+id);}
    void fx(Runnable r)throws Exception{ContributionUiTest.fx(r);}
    void idle()throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);while(System.nanoTime()<end){var b=new AtomicBoolean();fx(()->b.set(ui.busyProperty().get()));if(!b.get())return;Thread.sleep(20);}fail("UI timeout");}
    void open()throws Exception{fx(()->{ui=new ContributionController(bridge);new Scene(ui.view(),1100,850);ui.view().applyCss();});idle();}
    void click(String id)throws Exception{fx(()->this.<Button>node(id).fire());idle();}
    void seedCampaign(){var today=LocalDate.now(ZoneId.of("Asia/Bangkok"));assertTrue(real.createCampaign(new ContributionCampaign(code,"Synthetic UI campaign",today.minusDays(1),today.plusDays(1))).isSuccess());}
    void selectAndInput()throws Exception{fx(()->{var combo=this.<ComboBox<ContributionCampaign>>node("contributionCampaign");combo.setValue(combo.getItems().stream().filter(c->c.code().equals(code)).findFirst().orElseThrow());this.<TextField>node("contributionHousehold").setText(ContributionServiceMySqlIT.HOUSEHOLD);this.<TextField>node("contributionAmount").setText("250000");this.<TextField>node("contributionPayer").setText("Synthetic payer");});}
    long count(String sql)throws Exception{try(var c=ContributionServiceMySqlIT.db.getConnection();var s=c.prepareStatement(sql)){s.setString(1,code);try(var r=s.executeQuery()){r.next();return r.getLong(1);}}}
    long rows()throws Exception{return count("SELECT COUNT(*) FROM contributions WHERE campaign_code=?");}
    long audits()throws Exception{return count("SELECT COUNT(*) FROM audit_logs a JOIN contributions c ON a.object_id=c.request_id WHERE c.campaign_code=? AND a.action='CONTRIBUTION_RECORD'");}
    @Test void createRecordAndLostResponseRetryHaveOneDatabaseRowAndAudit()throws Exception{
        open();var today=LocalDate.now(ZoneId.of("Asia/Bangkok"));fx(()->{this.<TextField>node("campaignCode").setText(code);this.<TextField>node("campaignName").setText("Synthetic UI campaign");this.<DatePicker>node("campaignStarts").setValue(today.minusDays(1));this.<DatePicker>node("campaignEnds").setValue(today.plusDays(1));});click("campaignCreate");
        assertTrue(real.listCampaigns().data().stream().anyMatch(c->c.code().equals(code)));selectAndInput();bridge.loseResponse=true;click("contributionRecord");assertEquals(1,rows());assertEquals(1,audits());
        click("contributionRetry");assertEquals(bridge.calls.get(0),bridge.calls.get(1));assertEquals(1,rows());assertEquals(1,audits());click("contributionView");
        fx(()->{var table=this.<TableView<Contribution>>node("contributionTable");assertEquals(1,table.getItems().size());assertEquals(bridge.calls.get(0),table.getItems().get(0));});
    }
    @Test void adminReadsButDirectServiceAndUiDenyWritesResidentAndAbsentDenyReads()throws Exception{
        seedCampaign();FeeCategorySessionFixture.use(Role.ADMIN);open();assertTrue(bridge.reads.get()>0);
        var form=new ContributionCampaign("NO"+code,"Denied",LocalDate.now(),LocalDate.now());assertEquals(ContributionResult.Status.DENIED,real.createCampaign(form).status());
        fx(()->{this.<Button>node("campaignCreate").fire();ui.dispose();});ui=null;assertEquals(0,rows());
        for(var role:Arrays.asList(Role.RESIDENT,null)){FeeCategorySessionFixture.use(role);assertEquals(ContributionResult.Status.DENIED,real.listCampaigns().status());int before=bridge.reads.get();open();assertEquals(before,bridge.reads.get());fx(ui::dispose);ui=null;}
    }
    @Test void realAuditFailureRollsBackAndUiRetainsSameRetryKey()throws Exception{
        seedCampaign();var failing=new ContributionServiceImpl(ContributionServiceMySqlIT.db::getConnection,new ContributionDAO((c,a,id,b,n)->{throw new SQLException("injected audit failure");}),new RoleBasedAuthorizationService(null));bridge=new Bridge(failing);open();selectAndInput();click("contributionRecord");
        assertEquals(0,rows());assertEquals(0,audits());fx(()->assertTrue(this.<Button>node("contributionNew").isVisible()));click("contributionRetry");assertEquals(bridge.calls.get(0),bridge.calls.get(1));assertEquals(0,rows());
    }
}
