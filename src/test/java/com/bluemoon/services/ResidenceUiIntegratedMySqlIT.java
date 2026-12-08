package com.bluemoon.services;

import com.bluemoon.controllers.ResidenceChangeController;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.*;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

/** Adds a real UI -> Service -> DAO -> MySQL path to the inherited 13 core assertions. */
class ResidenceUiIntegratedMySqlIT extends ResidenceMySqlIT {
    static void fx(Runnable r)throws Exception{var done=new CompletableFuture<Void>();Platform.runLater(()->{try{r.run();done.complete(null);}catch(Throwable failure){done.completeExceptionally(failure);}});done.get(10,TimeUnit.SECONDS);}
    static void idle(AtomicBoolean busy)throws Exception{for(int i=0;i<200;i++){if(!busy.get()){fx(()->{});if(!busy.get())return;}Thread.sleep(20);}fail("UI timeout");}
    @Test void uiRecordsTemporaryAbsenceAndRefreshesCommittedHistory()throws Exception{
        var ready=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);ready.complete(null);});}catch(IllegalStateException started){ready.complete(null);}ready.get(10,TimeUnit.SECONDS);
        var controller=new ResidenceChangeController[1];var stage=new Stage[1];var busy=new AtomicBoolean();
        try{
            fx(()->{
                var creation=new ResidentServiceImpl(new ResidentDAO(db,new SessionAuditTrail()),new HouseholdDAO(db),new RoleBasedAuthorizationService(null));
                controller[0]=new ResidenceChangeController(service,creation,"HK-1002",busy::set);
                stage[0]=new Stage();stage[0].setScene(new Scene(controller[0].view(),1200,850));stage[0].show();
            });idle(busy);
            fx(()->{var list=(ListView<Resident>)controller[0].view().lookup("#residenceMembers");list.getSelectionModel().select(list.getItems().stream().filter(r->r.maNhanKhau()==member).findFirst().orElseThrow());});idle(busy);
            fx(()->{
                var root=controller[0].view();assertEquals(1,((TableView<?>)root.lookup("#residenceHistory")).getItems().size());
                ((ComboBox<ResidenceEventType>)root.lookup("#residenceEvent")).setValue(ResidenceEventType.TAM_VANG);
                ((DatePicker)root.lookup("#residenceDate")).setValue(LocalDate.of(2026,12,1));
                ((Button)root.lookup("#recordResidenceChange")).fire();
                var dialog=Window.getWindows().stream().filter(w->w.isShowing()&&w!=stage[0]&&w.getScene().getRoot() instanceof DialogPane).findFirst().orElseThrow();
                ((Button)((DialogPane)dialog.getScene().getRoot()).lookupButton(ButtonType.OK)).fire();
            });idle(busy);
            // A successful save reloads members then history. Wait for the final selected-history refresh.
            for(int i=0;i<200;i++){var done=new AtomicBoolean();fx(()->done.set(!busy.get()&&((TableView<?>)controller[0].view().lookup("#residenceHistory")).getItems().size()==2));if(done.get())break;Thread.sleep(20);}
            fx(()->{var rows=(TableView<ResidenceChange>)controller[0].view().lookup("#residenceHistory");assertEquals(2,rows.getItems().size());assertEquals(ResidenceEventType.TAM_VANG,rows.getItems().get(0).loaiSuKien());});
            assertEquals(ResidenceStatus.TAM_VANG,service.history(member).data().orElseThrow().trangThaiHienTai());
            assertEquals(1,scalar("SELECT COUNT(*) FROM audit_logs WHERE action='RESIDENCE_CHANGE'"));
        }finally{fx(()->{if(controller[0]!=null)controller[0].close();if(stage[0]!=null)stage[0].close();});}
    }

    /** Dev-3 evidence: -Dbluemoon.evidence.dir=docs/test/evidence writes PNGs of the real-Service UI (synthetic fixture data). */
    static void snap(Stage stage,String file)throws Exception{
        var dir=System.getProperty("bluemoon.evidence.dir");if(dir==null)return;
        Thread.sleep(300);fx(()->{}); // let TableFill and CSS settle, as the UI test evidence does
        fx(()->{var image=stage.getScene().snapshot(null);var out=new java.awt.image.BufferedImage((int)image.getWidth(),(int)image.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for(int y=0;y<out.getHeight();y++)for(int x=0;x<out.getWidth();x++)out.setRGB(x,y,image.getPixelReader().getArgb(x,y));
            try{java.nio.file.Files.createDirectories(java.nio.file.Path.of(dir));javax.imageio.ImageIO.write(out,"png",java.nio.file.Path.of(dir,file).toFile());}catch(java.io.IOException e){throw new IllegalStateException(e);}});
    }
    static void startFx()throws Exception{var ready=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);ready.complete(null);});}catch(IllegalStateException started){ready.complete(null);}ready.get(10,TimeUnit.SECONDS);}
    ResidenceChangeController open(Stage[] stage,AtomicBoolean busy)throws Exception{
        var controller=new ResidenceChangeController[1];
        fx(()->{var residents=new ResidentServiceImpl(new ResidentDAO(db,new SessionAuditTrail()),new HouseholdDAO(db),new RoleBasedAuthorizationService(null));
            controller[0]=new ResidenceChangeController(service,residents,"HK-1002",busy::set);stage[0]=new Stage();
            var scene=new Scene(controller[0].view(),1280,900);scene.getStylesheets().add(getClass().getResource("/com/bluemoon/views/bluemoon-theme.css").toExternalForm());
            controller[0].view().getStyleClass().addAll("bm-ui","bm-module-host");stage[0].setScene(scene);stage[0].show();com.bluemoon.views.TableFill.watch(controller[0].view());});idle(busy);
        return controller[0];
    }
    @SuppressWarnings("unchecked") static void pick(ResidenceChangeController c,long id,AtomicBoolean busy)throws Exception{
        fx(()->{var list=(ListView<Resident>)c.view().lookup("#residenceMembers");list.getSelectionModel().select(list.getItems().stream().filter(r->r.maNhanKhau()==id).findFirst().orElseThrow());});idle(busy);
    }
    static String text(ResidenceChangeController c,String id){return ((Label)c.view().lookup("#"+id)).getText();}
    static DialogPane dialog(Stage owner){return Window.getWindows().stream().filter(w->w.isShowing()&&w!=owner&&w.getScene().getRoot() instanceof DialogPane).map(w->(DialogPane)w.getScene().getRoot()).findFirst().orElseThrow();}

    /** AC12/AC13 through the real Service: unverified vs SYNTHETIC_TEST_ONLY banner, ACCOUNTANT read-only. */
    @Test void uiShowsUnverifiedAndSyntheticBaselineApartAndAccountantReadOnly()throws Exception{
        startFx();var stage=new Stage[1];var busy=new AtomicBoolean();
        // Rebuild disposable fixture-only ledgers: member has no BASELINE, head a SYNTHETIC_TEST_ONLY one.
        sql("DROP TABLE residence_baseline_evidence");sql("DROP TABLE residence_registration_requests");
        sql("TRUNCATE residence_changes");script("database/migrations/us004_completion.sql");
        assertTrue(service(java.time.Instant.parse("2026-11-15T00:00:00Z"),new SessionAuditTrail()).confirmBaseline(proof(head,ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU)).isSuccess());
        sql("TRUNCATE audit_logs");
        ResidenceChangeController c=null;
        try{
            c=open(stage,busy);var ui=c;
            pick(ui,member,busy);
            fx(()->{assertTrue(text(ui,"residenceCurrentStatus").startsWith("Lịch sử chưa xác minh"),text(ui,"residenceCurrentStatus"));
                assertTrue(text(ui,"residenceVerification").startsWith("Chưa xác minh"),text(ui,"residenceVerification"));
                assertFalse(ui.view().lookup("#residenceRetry").isVisible());assertTrue(ui.view().lookup("#recordResidenceChange").isDisabled());});
            snap(stage[0],"s2-us004-baseline-unverified.png");
            pick(ui,head,busy);
            fx(()->{assertEquals("Trạng thái hiện tại: Thường trú",text(ui,"residenceCurrentStatus"));
                assertEquals("Dữ liệu MÔ PHỎNG, chỉ dùng kiểm thử: KHÔNG phải xác minh BQT.",text(ui,"residenceVerification"));
                assertEquals(ResidenceEventType.BASELINE,((TableView<ResidenceChange>)ui.view().lookup("#residenceHistory")).getItems().get(0).loaiSuKien());});
            snap(stage[0],"s2-us004-baseline-synthetic.png");
            FeeCategorySessionFixture.use(Role.ACCOUNTANT);
            fx(()->((Button)ui.view().lookup("#residenceReload")).fire());idle(busy);
            for(int i=0;i<200&&!text(ui,"residenceCurrentStatus").startsWith("Trạng thái");i++){Thread.sleep(20);idle(busy);}
            fx(()->{assertTrue(ui.view().lookup("#recordResidenceChange").isDisabled());assertTrue(ui.view().lookup("#residenceRegister").isDisabled());
                assertTrue(text(ui,"residenceFormMessage").contains("Chỉ ADMIN"));});
            assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
        }finally{FeeCategorySessionFixture.use(Role.ADMIN);var ui=c;fx(()->{if(ui!=null)ui.close();if(stage[0]!=null)stage[0].close();});}
    }

    /** AC08/AC10 through the UI: correct() with the allowlist; original kept; superseded original cannot be corrected twice. */
    @Test @SuppressWarnings("unchecked") void uiCorrectsThroughCorrectApiAndKeepsTheOriginal()throws Exception{
        startFx();var stage=new Stage[1];var busy=new AtomicBoolean();
        var original=service.record(form(member,ResidenceEventType.TAM_VANG,"2026-11-30",null,null)).data().orElseThrow();
        sql("TRUNCATE audit_logs");long rowsBefore=scalar("SELECT COUNT(*) FROM residence_changes");
        ResidenceChangeController c=null;
        try{
            c=open(stage,busy);var ui=c;var rows=(TableView<ResidenceChange>)ui.view().lookup("#residenceHistory");
            pick(ui,member,busy);
            fx(()->{((ComboBox<ResidenceEventType>)ui.view().lookup("#residenceEvent")).setValue(ResidenceEventType.DINH_CHINH);
                rows.getSelectionModel().select(original);
                assertEquals(ResidenceEventType.TAM_VANG,((ComboBox<ResidenceEventType>)ui.view().lookup("#residenceCorrectedType")).getValue());
                ((DatePicker)ui.view().lookup("#residenceDate")).setValue(LocalDate.of(2026,12,2));
                ((TextField)ui.view().lookup("#residenceNote")).setText("Nhập nhầm ngày (SYNTHETIC_TEST_ONLY)");
                ((Button)ui.view().lookup("#recordResidenceChange")).fire();
                ((Button)dialog(stage[0]).lookupButton(ButtonType.OK)).fire();});idle(busy);
            for(int i=0;i<200&&rows.getItems().size()<3;i++){Thread.sleep(20);idle(busy);}
            var history=service.history(member).data().orElseThrow().events();
            assertEquals(rowsBefore+1,scalar("SELECT COUNT(*) FROM residence_changes"));
            assertTrue(history.contains(original),"original row unchanged");
            var fix=history.stream().filter(e->Long.valueOf(original.id()).equals(e.correctsEventId())).findFirst().orElseThrow();
            assertEquals(ResidenceEventType.TAM_VANG,fix.loaiSuKien());assertEquals(LocalDate.of(2026,12,2),fix.ngayHieuLuc());
            assertEquals(1,scalar("SELECT COUNT(*) FROM audit_logs WHERE action='RESIDENCE_CHANGE'"));
            fx(()->{rows.getSelectionModel().select(fix);var detail=text(ui,"residenceCorrectionDetail");
                assertTrue(detail.startsWith("Trước (#"+original.id()+"): Tạm vắng · 30/11/2026"),detail);assertTrue(detail.contains("Sau (#"+fix.id()+"): Tạm vắng · 02/12/2026"),detail);});
            snap(stage[0],"s2-us004-correction.png");
            // The original is superseded: correcting it again must be refused by the Service with nothing written.
            fx(()->{((ComboBox<ResidenceEventType>)ui.view().lookup("#residenceEvent")).setValue(ResidenceEventType.DINH_CHINH);
                rows.getSelectionModel().select(original);((DatePicker)ui.view().lookup("#residenceDate")).setValue(LocalDate.of(2026,12,3));
                ((Button)ui.view().lookup("#recordResidenceChange")).fire();((Button)dialog(stage[0]).lookupButton(ButtonType.OK)).fire();});idle(busy);
            fx(()->assertFalse(text(ui,"residenceError_dinh_chinh").isEmpty()&&text(ui,"residenceFormMessage").isEmpty()));
            assertEquals(rowsBefore+1,scalar("SELECT COUNT(*) FROM residence_changes"));
            assertEquals(1,scalar("SELECT COUNT(*) FROM audit_logs WHERE action='RESIDENCE_CHANGE'"));
        }finally{var ui=c;fx(()->{if(ui!=null)ui.close();if(stage[0]!=null)stage[0].close();});}
    }

    /** AC11 through the UI: US-002 validation error leaves nothing; valid form = resident + SINH event + ledger in one call. */
    @Test @SuppressWarnings("unchecked") void uiRegistersANewPersonAtomically()throws Exception{
        startFx();var stage=new Stage[1];var busy=new AtomicBoolean();
        long residents=scalar("SELECT COUNT(*) FROM residents"),events=scalar("SELECT COUNT(*) FROM residence_changes");
        sql("TRUNCATE audit_logs");
        ResidenceChangeController c=null;
        try{
            c=open(stage,busy);var ui=c;
            fx(()->((Button)ui.view().lookup("#residenceRegister")).fire());
            fx(()->{var pane=dialog(stage[0]);
                ((ComboBox<ResidenceEventType>)pane.lookup("#registerEvent")).setValue(ResidenceEventType.SINH);
                ((DatePicker)pane.lookup("#registerDate")).setValue(LocalDate.of(2026,12,1));
                ((TextField)pane.lookup("#registerBirth")).setText("2026-12-01");
                ((ComboBox<Gender>)pane.lookup("#registerGender")).setValue(Gender.NU);
                ((ComboBox<RelationToHead>)pane.lookup("#registerRelation")).setValue(RelationToHead.CON);
                ((Button)pane.lookup("#registerSave")).fire();});idle(busy);
            fx(()->assertFalse(((Label)dialog(stage[0]).lookup("#registerError_ho_ten")).getText().isEmpty()));
            assertEquals(residents,scalar("SELECT COUNT(*) FROM residents"));assertEquals(events,scalar("SELECT COUNT(*) FROM residence_changes"));
            assertEquals(0,scalar("SELECT COUNT(*) FROM residence_registration_requests"));assertEquals(0,scalar("SELECT COUNT(*) FROM audit_logs"));
            fx(()->{var pane=dialog(stage[0]);((TextField)pane.lookup("#registerName")).setText("Nguyễn Bé Mô Phỏng");((Button)pane.lookup("#registerSave")).fire();});idle(busy);
            for(int i=0;i<200&&!text(ui,"residenceCurrentStatus").startsWith("Trạng thái");i++){Thread.sleep(20);idle(busy);}
            assertEquals(residents+1,scalar("SELECT COUNT(*) FROM residents"));assertEquals(events+1,scalar("SELECT COUNT(*) FROM residence_changes"));
            assertEquals(1,scalar("SELECT COUNT(*) FROM residence_registration_requests"));
            long created=scalar("SELECT ma_nhan_khau FROM residents WHERE ho_ten='Nguyễn Bé Mô Phỏng'");
            fx(()->{assertEquals("Trạng thái hiện tại: Thường trú",text(ui,"residenceCurrentStatus"));
                assertEquals("Cư dân mới, đăng ký bằng sự kiện ban đầu: không cần mốc BQT.",text(ui,"residenceVerification"));
                assertEquals(ResidenceEventType.SINH,((TableView<ResidenceChange>)ui.view().lookup("#residenceHistory")).getItems().get(0).loaiSuKien());});
            assertEquals(ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT,service.verification(created).data().orElseThrow().status());
        }finally{var ui=c;fx(()->{if(ui!=null)ui.close();if(stage[0]!=null)stage[0].close();});}
    }
    @Test @SuppressWarnings("unchecked") void uiReadsOriginalAndCorrectedValuesThroughFinalReadContract()throws Exception{
        var ready=new CompletableFuture<Void>();try{Platform.startup(()->{Platform.setImplicitExit(false);ready.complete(null);});}catch(IllegalStateException started){ready.complete(null);}ready.get(10,TimeUnit.SECONDS);
        var original=service.record(form(member,ResidenceEventType.TAM_VANG,"2026-11-30",null,null)).data().orElseThrow();
        var saved=service.correct(new ResidenceCorrectionForm(original.id(),ResidenceEventType.TAM_VANG,"2026-12-02","HK-1002","HK-1002","SYNTHETIC_TEST_ONLY correction",null)).data().orElseThrow();
        var controller=new ResidenceChangeController[1];var stage=new Stage[1];var busy=new AtomicBoolean();
        try{
            fx(()->{var residents=new ResidentServiceImpl(new ResidentDAO(db,new SessionAuditTrail()),new HouseholdDAO(db),new RoleBasedAuthorizationService(null));
                controller[0]=new ResidenceChangeController(service,residents,"HK-1002",busy::set);stage[0]=new Stage();stage[0].setScene(new Scene(controller[0].view(),1200,850));stage[0].show();});idle(busy);
            fx(()->{var list=(ListView<Resident>)controller[0].view().lookup("#residenceMembers");list.getSelectionModel().select(list.getItems().stream().filter(r->r.maNhanKhau()==member).findFirst().orElseThrow());});idle(busy);
            fx(()->{var root=controller[0].view();var rows=(TableView<ResidenceChange>)root.lookup("#residenceHistory");assertTrue(rows.getItems().contains(original));assertTrue(rows.getItems().contains(saved));
                rows.getSelectionModel().select(saved);var detail=((Label)root.lookup("#residenceCorrectionDetail")).getText();assertTrue(detail.contains("Trước (#"+original.id()+")"));assertTrue(detail.contains("Sau (#"+saved.id()+")"));});
            assertEquals(ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY,service.verification(member).data().orElseThrow().status());
        }finally{fx(()->{if(controller[0]!=null)controller[0].close();if(stage[0]!=null)stage[0].close();});}
    }
}
