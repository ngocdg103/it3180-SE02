package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.HouseholdService;
import com.bluemoon.views.HouseholdNavigator;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.util.function.Function;

public final class HouseholdListController extends HouseholdController {
    @FXML private TableView<HouseholdProfile> households;
    @FXML private TableColumn<HouseholdProfile, Object> apartmentColumn, householdColumn, floorColumn,
            areaColumn, dateColumn, statusColumn;
    @FXML private ComboBox<String> statusFilter;
    @FXML private Button reloadButton, importButton, createButton, detailButton;
    private String notice;
    @FXML private Button residentSearchButton;
    @FXML private javafx.scene.layout.VBox paginationHost;
    private TablePager<HouseholdProfile> pager;
    public HouseholdListController(HouseholdService service, HouseholdNavigator navigator, String notice) {
        super(service, navigator); this.notice = notice;
    }
    @FXML private void initialize() {
        pager = new TablePager<>(households, java.util.Comparator.comparing(HouseholdProfile::soCanHo).thenComparing(HouseholdProfile::maHo));
        paginationHost.getChildren().add(pager.view());
        column(apartmentColumn, HouseholdProfile::soCanHo);
        column(householdColumn, HouseholdProfile::maHo);
        column(floorColumn, HouseholdProfile::tang);
        column(areaColumn, p -> p.dienTich().toPlainString());
        column(dateColumn, HouseholdProfile::ngayNhanNha);
        column(statusColumn, HouseholdProfile::trangThai);
        households.setPlaceholder(new Label("Chưa có hồ sơ hộ/căn hộ."));
        statusFilter.getItems().add("Tất cả");
        for (ApartmentStatus status : ApartmentStatus.values()) statusFilter.getItems().add(status.label());
        statusFilter.getSelectionModel().selectFirst();
        statusFilter.valueProperty().addListener((o, old, value) -> pager.reset());
        residentSearchButton.setVisible(navigator.canSearch());residentSearchButton.setManaged(navigator.canSearch());
        residentSearchButton.setOnAction(e -> {if(!busy)navigator.showSearch();});
        boolean canImport = navigator.canImport();
        importButton.setVisible(canImport);
        importButton.setManaged(canImport);
        importButton.setDisable(!canImport);
        households.getSelectionModel().selectedItemProperty().addListener((o, old, value) ->
                detailButton.setDisable(busy || value == null));
        reload();
    }
    private void column(TableColumn<HouseholdProfile, Object> column, Function<HouseholdProfile, Object> value) {
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
    }
    @FXML private void reload() {
        reload(notice);
    }
    private void reload(String statusNotice) {
        if (busy) return;
        this.notice = statusNotice;
        int index = statusFilter.getSelectionModel().getSelectedIndex();
        ApartmentStatus filter = index <= 0 ? null : ApartmentStatus.values()[index - 1];
        // Preserve the requested page on refresh; replacing rows clamps it after deletions.
        execute(() -> service.listHouseholds(filter), result -> {
            if (result.isSuccess()) {
                pager.setRows(result.data().orElseThrow());
                message.setText(statusNotice != null ? statusNotice : households.getItems().isEmpty()
                        ? "Chưa có hồ sơ hộ/căn hộ." : "Đã tải " + result.data().orElseThrow().size() + " hồ sơ.");
            } else { clearData(); }
        });
    }
    @FXML private void importExcel() {
        if (!busy && navigator.canImport()) {
            navigator.showImport(summary -> {
                if (summary != null) {
                    reload(summary);
                }
            });
        }
    }
    @FXML private void create() { if (!busy && navigator.can(Permission.HOUSEHOLD_CREATE)) navigator.showCreate(); }
    @FXML private void details() {
        HouseholdProfile selected = households.getSelectionModel().getSelectedItem();
        if (!busy && selected != null) navigator.showDetail(selected.maHo());
    }
    @Override protected void busyChanged(boolean value) {
        if (pager != null) pager.setDisabled(value);
        reloadButton.setDisable(value);
        boolean canImport = navigator.canImport();
        importButton.setVisible(canImport);
        importButton.setManaged(canImport);
        importButton.setDisable(value || !canImport);
        createButton.setDisable(value || !navigator.can(Permission.HOUSEHOLD_CREATE)); statusFilter.setDisable(value);
        residentSearchButton.setDisable(value || !navigator.canSearch());
        detailButton.setDisable(value || households.getSelectionModel().getSelectedItem() == null);
    }
    @Override protected void clearData() { if (pager != null) pager.setRows(java.util.List.of()); else households.getItems().clear(); }
}
