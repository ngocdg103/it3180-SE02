package com.bluemoon.controllers;

import com.bluemoon.models.Gender;
import com.bluemoon.views.ResidentStatisticsGateway;
import com.bluemoon.views.ResidentStatisticsGateway.*;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import java.util.Objects;
import java.util.function.Function;

/** WBS 2.4.1.2.2 only. Host owns routing/session lifetime; Service owns authorization and verified aggregation. */
public final class ResidentStatisticsController implements AutoCloseable {
    private final ResidentStatisticsGateway gateway;
    private final VBox root = new VBox(12);
    private final TextField household = new TextField(), floor = new TextField();
    private final ComboBox<Status> status = new ComboBox<>();
    private final ComboBox<Gender> gender = new ComboBox<>();
    private final Button refresh = new Button("Xem thống kê"), reset = new Button("Mặc định");
    private final Label message = new Label("Chọn bộ lọc để xem thống kê cư dân hiện tại."), count = new Label("Số cư dân: —");
    private final TableView<Row> table = new TableView<>();
    private final ReadOnlyBooleanWrapper busy = new ReadOnlyBooleanWrapper();
    private Task<Result> task;
    private boolean closed;
    public ResidentStatisticsController(ResidentStatisticsGateway gateway) {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("FX thread required");
        this.gateway = Objects.requireNonNull(gateway);
        household.setPromptText("Mã hộ (tất cả)"); floor.setPromptText("Tầng 1–30 (tất cả)");
        status.getItems().setAll(Status.values()); status.setPromptText("Đang ở: thường trú / tạm trú");
        gender.getItems().setAll(Gender.values()); gender.setPromptText("Tất cả giới tính");
        status.setConverter(new StringConverter<>() {
            public String toString(Status value) { return statusLabel(value); }
            public Status fromString(String text) { throw new UnsupportedOperationException(); }
        });
        gender.setConverter(new StringConverter<>() {
            public String toString(Gender value) { return value == null ? "Tất cả giới tính" : value == Gender.NAM ? "Nam" : "Nữ"; }
            public Gender fromString(String text) { throw new UnsupportedOperationException(); }
        });
        household.setId("statisticsHousehold"); floor.setId("statisticsFloor"); status.setId("statisticsStatus"); gender.setId("statisticsGender");
        refresh.setId("statisticsRefresh"); reset.setId("statisticsReset"); message.setId("statisticsMessage"); count.setId("statisticsCount"); table.setId("statisticsTable");
        column("Mã cư dân", Row::residentId); column("Họ tên", Row::name); column("Giới tính", Row::gender);
        column("Hộ", Row::household); column("Căn hộ", Row::apartment); column("Tầng", Row::floor); column("Trạng thái", r -> statusLabel(r.status()));
        table.setPlaceholder(new Label("Chưa có kết quả.")); table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        var filters = new FlowPane(8, 8, household, floor, status, gender, refresh, reset);
        filters.disableProperty().bind(busy);
        var progress = new ProgressIndicator(); progress.setMaxSize(24,24); progress.visibleProperty().bind(busy); progress.managedProperty().bind(busy);
        message.setWrapText(true); root.setStyle("-fx-padding: 20;");
        root.getChildren().addAll(new Label("Thống kê cư dân hiện tại"), filters, new HBox(8, message, progress), count, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        household.textProperty().addListener((o,a,b)->invalidate()); floor.textProperty().addListener((o,a,b)->invalidate());
        status.valueProperty().addListener((o,a,b)->invalidate()); gender.valueProperty().addListener((o,a,b)->invalidate());
        refresh.setOnAction(e->load()); reset.setOnAction(e->{ household.clear(); floor.clear(); status.setValue(null); gender.setValue(null); load(); });
    }
    public Parent view() { return root; }
    public ReadOnlyBooleanProperty busyProperty() { return busy.getReadOnlyProperty(); }
    private static String statusLabel(Status value) {
        if (value == null) return "Đang ở: thường trú / tạm trú";
        return switch(value) { case THUONG_TRU -> "Thường trú"; case TAM_TRU -> "Tạm trú";
            case TAM_VANG -> "Tạm vắng"; case DA_CHUYEN_DI -> "Đã chuyển đi"; case DA_MAT -> "Đã mất"; };
    }
    private void column(String title, Function<Row,Object> value) {
        var c = new TableColumn<Row,Object>(title); c.setCellValueFactory(r->new ReadOnlyObjectWrapper<>(value.apply(r.getValue()))); table.getColumns().add(c);
    }
    private void invalidate() { table.getItems().clear(); count.setText("Số cư dân: —"); message.setText("Bộ lọc đã thay đổi. Chọn Xem thống kê."); }
    private void failure(String text) { invalidate(); message.setText(text); }
    private void load() {
        if (closed || busy.get()) return;
        invalidate();
        final Filter filter;
        try {
            String f = floor.getText();
            if (!f.isEmpty() && !f.matches("[0-9]{1,2}")) throw new IllegalArgumentException("Tầng phải là số từ 1 đến 30.");
            filter = new Filter(household.getText().isEmpty()?null:household.getText(), f.isEmpty()?null:Integer.valueOf(f), status.getValue(), gender.getValue());
        } catch (IllegalArgumentException ex) { message.setText(ex.getMessage()); return; }
        busy.set(true); message.setText("Đang tải thống kê…");
        task = new Task<>() { protected Result call() { return gateway.summarize(filter); } };
        task.setOnSucceeded(e->{
            if (closed) return; busy.set(false); Result result = task.getValue();
            if (result == null) { failure("Không tải được thống kê. Vui lòng thử lại."); return; }
            switch (result.outcome()) {
                case SUCCESS -> { var snapshot=result.snapshot(); table.getItems().setAll(snapshot.residents()); count.setText("Số cư dân: " + snapshot.count()); message.setText(snapshot.count()==0?"Không có cư dân khớp bộ lọc.":"Đã tải thống kê cư dân."); }
                case INCOMPLETE_DATA -> failure("Chưa đủ dữ liệu cư trú đã xác minh để thống kê.");
                case VALIDATION_ERROR -> failure("Bộ lọc không hợp lệ hoặc hộ/tầng không tồn tại.");
                case DENIED -> failure("Bạn không có quyền xem thống kê. Vui lòng kiểm tra phiên đăng nhập.");
                case SYSTEM_ERROR -> failure("Không tải được thống kê. Vui lòng thử lại.");
            }
        });
        task.setOnFailed(e->{if(!closed){busy.set(false);failure("Không tải được thống kê. Vui lòng thử lại.");}});
        var worker = new Thread(task,"resident-statistics-ui"); worker.setDaemon(true); worker.start();
    }
    @Override public void close() { closed=true; if(task!=null)task.cancel(true); busy.set(false); invalidate(); root.setDisable(true); }
}
