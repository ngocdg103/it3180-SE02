package com.bluemoon.services;

import com.bluemoon.dao.ResidentDAO;
import com.bluemoon.controllers.ResidentPanelController;
import com.bluemoon.models.*;
import com.bluemoon.views.*;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

/** Real JavaFX -> default production composition -> Service -> DAO -> isolated MySQL. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST", matches="1")
class ResidentUpdateUiMySqlIT {
    private final ResidentUpdateIntegratedMySqlIT fixture = new ResidentUpdateIntegratedMySqlIT();
    private HouseholdNavigator navigator;
    private ResidentPanelController panel;
    private Stage stage;
    private boolean busy;
    private long headId;

    @BeforeAll static void toolkit() throws Exception {
        var ready = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); ready.complete(null); }); }
        catch (IllegalStateException started) { ready.complete(null); }
        ready.get(10, TimeUnit.SECONDS);
    }
    @BeforeEach void prepare() throws Exception {
        fixture.connectAndPrepare();
        headId = new ResidentDAO(fixture.connections).findHead("HK-1002").orElseThrow().maNhanKhau();
        fx(() -> {
            var registration = ProductionModules.create(fixture.connections).stream()
                    .filter(m -> m.id().equals("households")).findFirst().orElseThrow();
            navigator = (HouseholdNavigator) registration.open().get();
            assertInstanceOf(ResidentUpdateService.class, navigator.residents());
            panel = new ResidentPanelController(navigator.residents(), "HK-1002", v -> busy=v);
            stage = new Stage(); stage.setScene(new Scene(panel.view(), 1100, 750)); stage.show();
        });
        until(() -> !busy);
    }
    @AfterEach void cleanup() throws Exception {
        try { fx(() -> { if(panel!=null)panel.close(); if(stage!=null)stage.close(); if(navigator!=null)navigator.close(); }); }
        finally { fixture.cleanup(); }
    }
    private static void fx(Runnable action) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> { try {action.run();done.complete(null);} catch(Throwable failure){done.completeExceptionally(failure);} });
        done.get(15,TimeUnit.SECONDS);
    }
    private static Node node(String id) {
        for(var window:Window.getWindows()) if(window.isShowing() && window.getScene()!=null) {
            var found=window.getScene().lookup("#"+id); if(found!=null)return found;
        }
        return null;
    }
    private static void click(String id) { ((Button)node(id)).fire(); }
    private static void until(BooleanSupplier condition) throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(System.nanoTime()<end) {boolean[] done={false};fx(() -> done[0]=condition.getAsBoolean());if(done[0])return;Thread.sleep(20);}
        fail("Timed out waiting for real UI/MySQL response");
    }
    @SuppressWarnings("unchecked") private void openHead() throws Exception {
        fx(() -> {var table=(TableView<Resident>)node("residentTable");
            table.getSelectionModel().select(table.getItems().stream().filter(r -> r.maNhanKhau()==headId).findFirst().orElseThrow());
            click("editResidentButton");});
        until(() -> node("saveResidentEdit")!=null && !node("saveResidentEdit").isDisabled());
    }
    @Test void editorSavesThroughDefaultProductionModulesAndWritesSessionAudit() throws Exception {
        openHead();
        fx(() -> {((TextField)node("editResidentName")).setText("Nguyễn Minh Bình");click("saveResidentEdit");});
        until(() -> !busy && node("saveResidentEdit")==null);
        assertEquals("Nguyễn Minh Bình",new ResidentDAO(fixture.connections).findHead("HK-1002").orElseThrow().hoTen());
        try(var c=fixture.connections.getConnection();var s=c.createStatement();var r=s.executeQuery(
                "SELECT actor_user_id,after_data FROM audit_logs WHERE action='RESIDENT_UPDATE'")) {
            assertTrue(r.next());assertEquals(71,r.getLong(1));assertFalse(r.getString(2).contains("Nguyễn Minh Bình"));assertFalse(r.next());
        }
    }
    @Test @SuppressWarnings("unchecked") void editorConfirmsHeadTransferAndRefreshesPersistedRelations() throws Exception {
        openHead();
        fx(() -> {((ComboBox<Resident>)node("editResidentReplacement")).getSelectionModel().select(0);click("saveResidentEdit");});
        until(() -> !node("editResidentConfirm").isDisabled());
        fx(() -> {((CheckBox)node("editResidentConfirm")).setSelected(true);click("saveResidentEdit");});
        until(() -> !busy && node("saveResidentEdit")==null);
        var rows=new ResidentDAO(fixture.connections).findByMaHo("HK-1002");
        assertEquals(1,rows.stream().filter(Resident::isHead).count());
        assertEquals(RelationToHead.KHAC,rows.stream().filter(r -> r.maNhanKhau()==headId).findFirst().orElseThrow().quanHeChuHo());
        assertNotEquals(headId,new ResidentDAO(fixture.connections).findHead("HK-1002").orElseThrow().maNhanKhau());
    }
    @Test @SuppressWarnings("unchecked") void editorShowsRealEligibilityRefusalAndKeepsDraft() throws Exception {
        var members=new ResidentDAO(fixture.connections).findByMaHo("HK-1002");
        long candidate=members.stream().filter(r -> !r.isHead()).findFirst().orElseThrow().maNhanKhau();
        var residence=new ResidenceServiceImpl(new com.bluemoon.dao.ResidenceDAO(fixture.connections,new SessionAuditTrail()),
                new RoleBasedAuthorizationService(null),fixture.clock);
        assertTrue(residence.record(new ResidenceChangeForm(candidate,ResidenceEventType.TAM_VANG,
                "2026-12-01",null,null,null,null,"SYNTHETIC_TEST_ONLY")).isSuccess());
        var updates=(ResidentUpdateService)navigator.residents();var before=updates.get(headId).data().orElseThrow();
        openHead();
        fx(() -> {
            ((TextField)node("editResidentName")).setText("Nguyễn Giữ Bản Nháp");
            var box=(ComboBox<Resident>)node("editResidentReplacement");
            box.getSelectionModel().select(box.getItems().stream().filter(r -> r.maNhanKhau()==candidate).findFirst().orElseThrow());
            click("saveResidentEdit");
        });
        until(() -> !node("editResidentConfirm").isDisabled());
        fx(() -> {((CheckBox)node("editResidentConfirm")).setSelected(true);click("saveResidentEdit");});
        until(() -> !((Label)node("editResidentError_replacement_head")).getText().isEmpty());
        fx(() -> {
            assertTrue(((Label)node("editResidentError_replacement_head")).getText().contains("xác minh"));
            assertEquals("Nguyễn Giữ Bản Nháp",((TextField)node("editResidentName")).getText());
        });
        assertEquals(before,updates.get(headId).data().orElseThrow());
        try(var c=fixture.connections.getConnection();var s=c.createStatement();var r=s.executeQuery(
                "SELECT COUNT(*) FROM audit_logs WHERE action IN ('RESIDENT_UPDATE','HOUSEHOLD_HEAD_CHANGE')")) {
            assertTrue(r.next());assertEquals(0,r.getInt(1));
        }
    }
}
