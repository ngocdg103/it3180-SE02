package com.bluemoon.views;

import com.bluemoon.controllers.*;
import com.bluemoon.models.HouseholdProfile;
import com.bluemoon.services.HouseholdImportService;
import com.bluemoon.services.HouseholdService;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Dialog;
import javafx.stage.Modality;
import javafx.stage.Stage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Composition root supplies the authenticated service and a host for module views.
 * This class never creates a session, database connection or production mock.
 * All navigation/lifecycle methods must be called on the JavaFX thread.
 */
public final class HouseholdNavigator implements DashboardModule {
    private final HouseholdService service;
    private final Consumer<Parent> host;
    private HouseholdController current;
    private com.bluemoon.services.ResidentService residents;
    private com.bluemoon.services.BillingService billing;
    private HouseholdImportService importService;
    private HouseholdImportController importController;
    private Stage importStage;
    private boolean householdBusy, residentBusy, historyBusy;
    private com.bluemoon.services.ResidentSearchService searchService;
    private ResidentSearchController searchController;
    public HouseholdNavigator(HouseholdService service, com.bluemoon.services.ResidentService residents,
                              com.bluemoon.services.ResidentSearchService searchService) {
        this(service, residents, searchService, null);
    }
    public boolean canSearch(){return searchService!=null && can(com.bluemoon.models.Permission.RESIDENT_PROFILE_VIEW);}
    public void showSearch(){
        if(busy.get() || !canSearch())return;
        authorization.requirePermission(com.bluemoon.models.Permission.RESIDENT_PROFILE_VIEW);dispose();
        searchController=new ResidentSearchController(searchService,this::residentBusy,this::showDetail,this::showList);
        host.accept(searchController.view());
    }
    public HouseholdNavigator(HouseholdService service, com.bluemoon.services.ResidentService residents) {
        this(service, residents, null, null);
    }
    public HouseholdNavigator(HouseholdService service, com.bluemoon.services.ResidentService residents,
                              com.bluemoon.services.BillingService billing) {
        this(service, residents, null, billing);
    }
    public HouseholdNavigator(HouseholdService service, com.bluemoon.services.ResidentService residents,
                              com.bluemoon.services.ResidentSearchService searchService,
                              com.bluemoon.services.BillingService billing) {
        this.service=Objects.requireNonNull(service); this.residents=Objects.requireNonNull(residents);
        this.billing=billing; this.searchService=searchService;
        this.host=root -> content.getChildren().setAll(root); showList();
    }
    public com.bluemoon.services.ResidentService residents() { return residents; }
    public com.bluemoon.services.BillingService billing() { return billing; }
    public HouseholdImportService importService() { return importService; }
    /** Optional injection point for Dev-1's agreed HouseholdImportService implementation (Task 22239). */
    public void setImportService(HouseholdImportService importService) { this.importService = importService; }
    /** ADMIN-only check: import requires both an injected backend contract and HOUSEHOLD_CREATE permission. */
    public boolean canImport() {
        return importService != null && can(com.bluemoon.models.Permission.HOUSEHOLD_CREATE);
    }
    /** Opens the household bulk Excel import modal window for ADMIN users. */
    public void showImport(Consumer<String> onClosed) {
        if (busy.get() || !canImport()) {
            return;
        }
        authorization.requirePermission(com.bluemoon.models.Permission.HOUSEHOLD_CREATE);
        closeImport();
        Stage dialogStage = new Stage();
        dialogStage.setTitle("Nhập dữ liệu hộ gia đình từ Excel");
        if (content.getScene() != null && content.getScene().getWindow() != null) {
            dialogStage.initOwner(content.getScene().getWindow());
            dialogStage.initModality(Modality.WINDOW_MODAL);
        }
        HouseholdImportController controller = new HouseholdImportController(
                importService,
                this,
                notice -> {
                    importController = null;
                    importStage = null;
                    if (onClosed != null) {
                        onClosed.accept(notice);
                    }
                },
                () -> dialogStage
        );
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/bluemoon/views/HouseholdImportDialogView.fxml"));
        loader.setControllerFactory(type -> controller);
        try {
            Parent root = loader.load();
            importController = controller;
            importStage = dialogStage;
            dialogStage.setScene(new Scene(root, 760, 540));
            dialogStage.setOnCloseRequest(event -> {
                if (!controller.requestClose()) {
                    event.consume();
                }
            });
            dialogStage.show();
        } catch (IOException error) {
            controller.deactivate();
            throw new UncheckedIOException("Cannot load household import dialog", error);
        }
    }
    private void closeImport() {
        if (importController != null) {
            importController.deactivate();
            importController = null;
        }
        if (importStage != null) {
            importStage.close();
            importStage = null;
        }
    }
    private final List<Dialog<?>> dialogs = new ArrayList<>();
    private final javafx.scene.layout.StackPane content = new javafx.scene.layout.StackPane();
    private final javafx.beans.property.ReadOnlyBooleanWrapper busy = new javafx.beans.property.ReadOnlyBooleanWrapper();
    private final com.bluemoon.services.AuthorizationService authorization = new com.bluemoon.services.RoleBasedAuthorizationService(null);
    public HouseholdNavigator(HouseholdService service) {
        this.service = Objects.requireNonNull(service); this.host = root -> content.getChildren().setAll(root);
        showList();
    }
    public HouseholdNavigator(HouseholdService service, Consumer<Parent> host) {
        this.service = Objects.requireNonNull(service); this.host = Objects.requireNonNull(host);
    }
    public void showList() { showList(null); }
    public void showList(String notice) {
        show("HouseholdListView.fxml", new HouseholdListController(service, this, notice));
    }
    public void showCreate() { show("HouseholdFormView.fxml", new HouseholdFormController(service, this, null)); }
    public void showDetail(String maHo) {
        show("HouseholdDetailView.fxml", new HouseholdDetailController(service, this, maHo));
    }
    public void showEdit(HouseholdProfile profile) {
        show("HouseholdFormView.fxml", new HouseholdFormController(service, this, Objects.requireNonNull(profile)));
    }
    public void trackDialog(Dialog<?> dialog) { dialogs.add(dialog); }
    public boolean can(com.bluemoon.models.Permission permission) { return authorization.canAccess(permission); }
    public void busy(boolean value) { householdBusy=value; refreshBusy(); }
    public void residentBusy(boolean value) { residentBusy=value; refreshBusy(); }
    public void historyBusy(boolean value) { historyBusy=value; refreshBusy(); }
    private void refreshBusy() { busy.set(householdBusy || residentBusy || historyBusy); }
    @Override public javafx.beans.value.ObservableBooleanValue busyProperty() { return busy.getReadOnlyProperty(); }
    @Override public Parent view() { return content; }
    @Override public void close() { dispose(); content.getChildren().clear(); }
    /** Host calls dispose on module exit/logout; ignores late task callbacks and clears detached data. */
    public void dispose() {
        closeImport();
        if(searchController!=null){searchController.close();searchController=null;}
        if (current != null) { current.deactivate(); current = null; }
        for (Dialog<?> dialog : dialogs) { dialog.setResult(null); dialog.close(); }
        dialogs.clear();
    }
    private void show(String name, HouseholdController controller) {
        dispose();
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/bluemoon/views/" + name));
        loader.setControllerFactory(type -> controller);
        try {
            Parent root = loader.load(); current = controller; host.accept(root);
        } catch (IOException error) { controller.deactivate(); throw new UncheckedIOException("Cannot load household view", error); }
    }
}
