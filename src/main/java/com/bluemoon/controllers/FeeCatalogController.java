package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.services.SessionContext;
import com.bluemoon.views.FeeCatalogGateway;
import com.bluemoon.views.FeeCatalogGateway.*;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import javafx.util.StringConverter;
import java.nio.file.Path;
import java.time.Clock;
import java.util.*;
import java.util.function.*;

/** WBS 2.4.5.2.2. Injectable UI only, not registered in production navigation. */
public final class FeeCatalogController implements AutoCloseable {
    private final FeeCatalogGateway gateway;
    private final Function<Window,Path> targetChooser;
    private final Predicate<ExportRequest> confirmation;
    private final long sessionId;
    private final AutoCloseable subscription;
    private final VBox root=new VBox(12);
    private final DatePicker date=new DatePicker();
    private final ComboBox<String> kind=new ComboBox<>(), status=new ComboBox<>();
    private final TextField recipient=new TextField(),purpose=new TextField();
    private final Button previewButton=new Button("Xem trước"),exportButton=new Button("Xuất CSV đã chọn");
    private final Label message=new Label("Chọn bộ lọc và xem trước danh mục."),selected=new Label("Chưa chọn mã phí.");
    private final TableView<Row> table=new TableView<>();
    private final ReadOnlyBooleanWrapper busy=new ReadOnlyBooleanWrapper();
    private Preview preview;
    private Task<?> task;
    private boolean closed;
    private long generation;
    public FeeCatalogController(FeeCatalogGateway gateway) {
        this(gateway,Clock.systemUTC(),FeeCatalogController::chooseTarget,FeeCatalogController::confirm);
    }
    public FeeCatalogController(FeeCatalogGateway gateway, Clock clock, Function<Window,Path> targetChooser, Predicate<ExportRequest> confirmation) {
        if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");
        this.gateway=Objects.requireNonNull(gateway);this.targetChooser=Objects.requireNonNull(targetChooser);this.confirmation=Objects.requireNonNull(confirmation);
        sessionId=SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElse(null));
        date.setValue(Filter.defaults(clock).date());date.setEditable(false);
        kind.getItems().setAll("ALL","BAT_BUOC","DONG_GOP");kind.setValue("ALL");
        status.getItems().setAll("ALL","DANG_AP_DUNG","NGUNG_AP_DUNG");status.setValue("DANG_AP_DUNG");
        var labels=new StringConverter<String>() {
            public String toString(String value){if(value==null)return "";return switch(value){case "ALL"->"Tất cả";case "BAT_BUOC"->"Bắt buộc";case "DONG_GOP"->"Đóng góp";case "DANG_AP_DUNG"->"Đang áp dụng";case "NGUNG_AP_DUNG"->"Ngừng áp dụng";default->"";};}
            public String fromString(String text){throw new UnsupportedOperationException();}
        };kind.setConverter(labels);status.setConverter(labels);
        date.setId("catalogDate");kind.setId("catalogKind");status.setId("catalogStatus");recipient.setId("catalogRecipient");purpose.setId("catalogPurpose");
        previewButton.setId("catalogPreview");exportButton.setId("catalogExport");table.setId("catalogTable");message.setId("catalogMessage");selected.setId("catalogSelected");
        recipient.setPromptText("Đơn vị thuế nhận file (tối đa 100 ký tự)");purpose.setPromptText("Mục đích xuất (tối đa 255 ký tự)");
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        column("Mã",Row::maKhoanThu);column("Tên khoản thu",Row::tenKhoanThu);column("Loại",Row::loai);column("Hình thức",Row::hinhThuc);
        column("Trạng thái hiện tại",Row::trangThaiHienTai);column("Ngày tra cứu giá",Row::ngayTraCuuGia);
        column("Đơn giá",r->r.donGiaHieuLuc()==null?"":r.donGiaHieuLuc().toPlainString());column("Ngày áp dụng giá",r->r.ngayApDungGia()==null?"":r.ngayApDungGia());column("Tình trạng giá",r->switch(r.tinhTrangGia()){case CO_GIA->"Có giá";case CHUA_CO_GIA->"Chưa có giá";case KHONG_AP_DUNG->"Không áp dụng";});
        table.setPlaceholder(new Label("Chưa có kết quả."));
        var filters=new FlowPane(8,8,new Label("Ngày tra cứu giá"),date,new Label("Loại"),kind,new Label("Trạng thái hiện tại"),status,previewButton);
        var exportForm=new VBox(8,new Label("Chọn rõ các dòng để xuất; Ctrl/Shift để chọn nhiều dòng."),recipient,purpose,exportButton);
        filters.disableProperty().bind(busy);exportForm.disableProperty().bind(busy);table.disableProperty().bind(busy);
        var progress=new ProgressIndicator();progress.setMaxSize(24,24);progress.visibleProperty().bind(busy);progress.managedProperty().bind(busy);
        root.setStyle("-fx-padding: 20;");message.setWrapText(true);
        root.getChildren().addAll(new Label("Danh mục loại phí"),filters,new HBox(8,message,progress),table,selected,exportForm);VBox.setVgrow(table,Priority.ALWAYS);
        date.valueProperty().addListener((o,a,b)->invalidate());kind.valueProperty().addListener((o,a,b)->invalidate());status.valueProperty().addListener((o,a,b)->invalidate());
        table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<Row>)c->controls());
        previewButton.setOnAction(e->load());exportButton.setOnAction(e->export());
        subscription=SessionContext.addListener(a->{if(!allowed())Platform.runLater(()->deny());});
        if(!allowed())deny();else controls();
    }
    private static Path chooseTarget(Window owner) {
        var chooser=new FileChooser();chooser.setTitle("Lưu danh mục CSV");chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV","*.csv"));
        chooser.setInitialFileName("danh-muc-phi.csv");var file=chooser.showSaveDialog(owner);return file==null?null:file.toPath();
    }
    private static boolean confirm(ExportRequest request) {
        var alert=new Alert(Alert.AlertType.CONFIRMATION,"Người nhận: "+request.metadata().recipient()+"\nMục đích: "+request.metadata().purpose()+"\nMã đã chọn: "+String.join(", ",request.codes())+"\nXác nhận lưu CSV cục bộ?",ButtonType.OK,ButtonType.CANCEL);
        return alert.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;
    }
    private boolean allowed() {return SessionContext.currentAccountForSession(sessionId).map(a->a.role()==Role.ADMIN||a.role()==Role.ACCOUNTANT).orElse(false);}
    private void column(String title,Function<Row,Object> value){var c=new TableColumn<Row,Object>(title);c.setPrefWidth(135);c.setCellValueFactory(r->new ReadOnlyObjectWrapper<>(value.apply(r.getValue())));table.getColumns().add(c);}
    public Parent view(){return root;}
    public ReadOnlyBooleanProperty busyProperty(){return busy.getReadOnlyProperty();}
    private void controls(){exportButton.setDisable(closed||busy.get()||preview==null||table.getSelectionModel().getSelectedItems().isEmpty());selected.setText("Đã chọn: "+table.getSelectionModel().getSelectedItems().size()+" / "+table.getItems().size());}
    private void invalidate(){if(busy.get()){++generation;if(task!=null)task.cancel(true);busy.set(false);}if(preview!=null)gateway.discardPreview(preview.token());preview=null;table.getItems().clear();controls();message.setText("Chọn Xem trước để tải danh mục theo bộ lọc.");}
    private void deny(){invalidate();recipient.clear();purpose.clear();message.setText("Phiên đăng nhập không có quyền hoặc đã thay đổi. Vui lòng mở lại màn hình.");if(task!=null)task.cancel(true);busy.set(false);root.setDisable(true);}
    private void load(){
        if(closed||busy.get())return;if(!allowed()){deny();return;}invalidate();
        final Filter filter;try{filter=Filter.parse(date.getValue(),kind.getValue(),status.getValue());}catch(RuntimeException invalid){message.setText("Ngày hoặc bộ lọc không hợp lệ.");return;}
        run(()->gateway.preview(filter),value->{if(!value.snapshot().filter().equals(filter))throw new IllegalArgumentException("Mismatched preview");preview=value;table.getItems().setAll(value.snapshot().rows());message.setText(table.getItems().isEmpty()?"Không có loại phí khớp bộ lọc.":"Đã tải danh mục. Chọn các mã cần xuất.");controls();});
    }
    private void export(){
        if(closed||busy.get())return;if(!allowed()){deny();return;}if(preview==null)return;
        final List<String> codes;final Metadata metadata;
        try{codes=table.getSelectionModel().getSelectedItems().stream().map(Row::maKhoanThu).sorted().toList();preview.snapshot().select(codes);metadata=new Metadata(recipient.getText(),purpose.getText());}
        catch(IllegalArgumentException invalid){message.setText(switch(Objects.toString(invalid.getMessage(),"")){case "recipient"->"Người nhận phải có nội dung, tối đa 100 ký tự.";case "purpose"->"Mục đích phải có nội dung, tối đa 255 ký tự.";default->"Chọn ít nhất một mã phí trong kết quả xem trước.";});return;}
        Path target=targetChooser.apply(root.getScene()==null?null:root.getScene().getWindow());if(target==null)return;
        var request=new ExportRequest(preview.token(),codes,metadata,target);if(!confirmation.test(request))return;
        if(!allowed()){deny();return;}
        run(()->gateway.export(request),count->{if(count!=codes.size())throw new IllegalArgumentException("Partial export result");invalidate();message.setText("Đã xuất "+count+" loại phí đã chọn.");});
    }
    private <T> void run(Supplier<Result<T>> operation,Consumer<T> success){
        long request=++generation;busy.set(true);controls();message.setText("Đang xử lý…");
        var next=new Task<Result<T>>(){protected Result<T> call(){return allowed()?operation.get():Result.failure(Outcome.DENIED);}};task=next;
        next.setOnSucceeded(e->{if(closed||request!=generation)return;busy.set(false);if(!allowed()){deny();return;}
            var result=next.getValue();try{if(result==null)throw new IllegalArgumentException("Missing result");if(result.outcome()==Outcome.SUCCESS)success.accept(result.data());else fail(result.outcome());}catch(RuntimeException invalid){fail(Outcome.SYSTEM_ERROR);}controls();});
        next.setOnFailed(e->{if(!closed&&request==generation){busy.set(false);if(!allowed())deny();else fail(Outcome.SYSTEM_ERROR);controls();}});
        var worker=new Thread(next,"fee-catalog-ui");worker.setDaemon(true);worker.start();
    }
    private void fail(Outcome outcome){invalidate();message.setText(switch(outcome){case VALIDATION_ERROR->"Dữ liệu nhập không hợp lệ.";case NOT_FOUND->"Mã phí không còn tồn tại hoặc nằm ngoài bộ lọc. Hãy xem trước lại.";case STALE_PREVIEW->"Danh mục đã thay đổi. Hãy xem trước và xác nhận lại.";case DENIED->"Bạn không có quyền thực hiện thao tác này.";default->"Chưa xác nhận được kết quả. Hãy kiểm tra tệp và đối soát trước khi xuất lại.";});}
    @Override public void close(){closed=true;++generation;if(task!=null)task.cancel(true);busy.set(false);invalidate();recipient.clear();purpose.clear();root.setDisable(true);try{subscription.close();}catch(Exception ignored){}}
}
