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
}
