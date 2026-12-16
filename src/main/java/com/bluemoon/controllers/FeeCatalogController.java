package com.bluemoon.controllers;

import com.bluemoon.export.*;
import com.bluemoon.export.ExportContract.*;
import com.bluemoon.export.client.ExportClient;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.services.SessionContext;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import java.time.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.*;

/** #75 catalog view adapted to the real HTTPS client; deliberately absent from ProductionModules. */
public final class FeeCatalogController implements AutoCloseable {
    private final ExportClient client;
    private final Predicate<String> confirmation;
    private final Function<javafx.stage.Window,java.nio.file.Path> destination;
    private final long session;
    private final AutoCloseable listener;
    private final VBox root=new VBox(10);
    private final DatePicker date=new DatePicker();
    private final ComboBox<String> kind=new ComboBox<>(),status=new ComboBox<>();
    private final TextField recipient=new TextField(),purpose=new TextField();
    private final Button previewButton=new Button("Xem trước"),createButton=new Button("Tạo bản xuất"),resolveButton=new Button("Kiểm tra kết quả"),downloadButton=new Button("Tải CSV"),deleteButton=new Button("Xóa bản xuất");
    private final Label message=new Label("Đang kiểm tra yêu cầu trước…");
    private final TableView<Row> table=new TableView<>();
    private final ListView<String> requests=new ListView<>();
    private final Button refreshRequests=new Button("Yêu cầu của tôi");
    private final ReadOnlyBooleanWrapper busy=new ReadOnlyBooleanWrapper();
    private ExportClient.Preview preview;
    private ExportClient.Pending pending;
    private String artifact;
    private boolean closed,unresolved;
    private long generation;
    private Task<?> task;
    public FeeCatalogController(ExportClient client){this(client,Clock.systemUTC());}
    public FeeCatalogController(ExportClient client,Clock clock){this(client,clock,text->new Alert(Alert.AlertType.CONFIRMATION,text,ButtonType.OK,ButtonType.CANCEL).showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK,window->{var chooser=new FileChooser();chooser.setTitle("CSV");chooser.setInitialFileName("fee-catalog.csv");chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV","*.csv"));var file=chooser.showSaveDialog(window);return file==null?null:file.toPath();});}
    public FeeCatalogController(ExportClient client,Clock clock,Predicate<String> confirmation,Function<javafx.stage.Window,java.nio.file.Path> destination){
        this.confirmation=Objects.requireNonNull(confirmation);this.destination=Objects.requireNonNull(destination);
        if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");this.client=Objects.requireNonNull(client);
        session=SessionContext.sessionIdFor(SessionContext.getCurrentUser().orElse(null));
        date.setValue(Filter.defaults(clock).date());date.setEditable(false);kind.getItems().setAll("ALL","BAT_BUOC","DONG_GOP");kind.setValue("ALL");status.getItems().setAll("ALL","DANG_AP_DUNG","NGUNG_AP_DUNG");status.setValue("DANG_AP_DUNG");
        date.setId("catalogDate");kind.setId("catalogKind");status.setId("catalogStatus");recipient.setId("catalogRecipient");purpose.setId("catalogPurpose");table.setId("catalogTable");message.setId("catalogMessage");
        previewButton.setId("catalogPreview");createButton.setId("catalogExport");resolveButton.setId("catalogResolve");downloadButton.setId("catalogDownload");deleteButton.setId("catalogDelete");
        recipient.setPromptText("Người nhận (tối đa 100 ký tự)");purpose.setPromptText("Mục đích (tối đa 255 ký tự)");
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        String[] titles={"Mã","Tên khoản thu","Loại","Hình thức","Trạng thái","Ngày tra cứu","Đơn giá","Ngày giá","Tình trạng giá"};
        for(int i=0;i<titles.length;i++){final int cell=i;var column=new TableColumn<Row,String>(titles[i]);column.setPrefWidth(130);column.setCellValueFactory(r->new ReadOnlyStringWrapper(ExportCsv.cells(r.getValue())[cell]));table.getColumns().add(column);}
        table.setPlaceholder(new Label("Không có kết quả."));table.getSelectionModel().getSelectedItems().addListener((javafx.collections.ListChangeListener<Row>)c->controls());
        requests.setPrefHeight(85);requests.setId("catalogRequests");refreshRequests.setId("catalogOwnRequests");refreshRequests.setOnAction(e->refreshRequests());requests.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{if(b!=null&&!unresolved){pending=new ExportClient.Pending(b.split(",",2)[0],"");artifact=null;controls();message.setText("Chọn Kiểm tra kết quả. Phiên mới chỉ xem metadata, không tải bản cũ.");}});
        root.setStyle("-fx-padding:20;");message.setWrapText(true);root.getChildren().addAll(new Label("Danh mục loại phí — managed export"),new FlowPane(8,8,date,kind,status,previewButton),message,table,recipient,purpose,new HBox(8,createButton,resolveButton,downloadButton,deleteButton),refreshRequests,requests);VBox.setVgrow(table,Priority.ALWAYS);
        date.disableProperty().bind(busy);kind.disableProperty().bind(busy);status.disableProperty().bind(busy);
        date.valueProperty().addListener((o,a,b)->invalidate());kind.valueProperty().addListener((o,a,b)->invalidate());status.valueProperty().addListener((o,a,b)->invalidate());
        previewButton.setOnAction(e->load());createButton.setOnAction(e->create());resolveButton.setOnAction(e->resolve());downloadButton.setOnAction(e->download());deleteButton.setOnAction(e->delete());
        listener=SessionContext.addListener(a->{if(!allowed())Platform.runLater(this::deny);});
        if(!allowed())deny();else run(()->client.pending(),old->{pending=old.orElse(null);unresolved=pending!=null;message.setText(unresolved?"Chưa xác định kết quả trước. Chọn Kiểm tra kết quả; không tạo yêu cầu mới.":"Chọn bộ lọc và Xem trước.");});
    }
    public Parent view(){return root;}
    public ReadOnlyBooleanProperty busyProperty(){return busy.getReadOnlyProperty();}
    private boolean allowed(){return SessionContext.currentAccountForSession(session).map(a->a.role()==Role.ADMIN||a.role()==Role.ACCOUNTANT).orElse(false);}
    private void controls(){refreshRequests.setDisable(closed||busy.get());requests.setDisable(closed||busy.get());previewButton.setDisable(closed||busy.get());createButton.setDisable(closed||busy.get()||unresolved||preview==null||table.getSelectionModel().getSelectedItems().isEmpty());resolveButton.setDisable(closed||busy.get()||pending==null);downloadButton.setDisable(closed||busy.get()||artifact==null||unresolved);deleteButton.setDisable(closed||busy.get()||artifact==null);}
    private void refreshRequests(){run(()->client.ownRequests(),r->{if(r.outcome()!=Outcome.SUCCESS){fail(r.outcome());return;}requests.getItems().setAll(r.data().get("requests").lines().toList());message.setText("Chọn yêu cầu để kiểm tra metadata. Không tự tạo lại yêu cầu chưa xác định.");});}
    private void invalidate(){if(closed)return;++generation;if(task!=null)task.cancel(true);busy.set(false);preview=null;table.getItems().clear();controls();message.setText("Bộ lọc đã đổi. Xem trước và xác nhận lại.");
        // Server invalidation executes off FX. Do not race a fresh preview: keep controls busy until it finishes.
        if(allowed())run(()->{client.invalidate();return true;},v->{});
    }
    private void load(){if(busy.get()||closed)return;final Filter filter;try{filter=Filter.parse(date.getValue(),kind.getValue(),status.getValue());}catch(RuntimeException e){fail(Outcome.VALIDATION_ERROR);return;}
        preview=null;table.getItems().clear();run(()->client.preview(filter),p->{preview=p;table.getItems().setAll(p.snapshot().rows());message.setText(table.getItems().isEmpty()?"Không có loại phí khớp bộ lọc.":"Chọn mã và xác nhận để tạo bản xuất.");});
    }
    private boolean confirm(String text){return confirmation.test(text);}
    private void create(){
        if(preview==null||unresolved||busy.get())return;
        final Metadata metadata;final List<String> codes;
        try{metadata=new Metadata(recipient.getText(),purpose.getText());codes=table.getSelectionModel().getSelectedItems().stream().map(Row::maKhoanThu).sorted().toList();preview.snapshot().select(codes);}catch(RuntimeException e){fail(Outcome.VALIDATION_ERROR);return;}
        if(!confirm("Người nhận: "+metadata.recipient()+"\nMục đích: "+metadata.purpose()+"\nMã: "+String.join(", ",codes)+"\nTạo bản xuất để tải trong phiên hiện tại?"))return;
        var selectedPreview=preview;
        unresolved=true;
        run(()->{try{pending=client.pending(selectedPreview.token(),codes,metadata);}catch(Rejected old){pending=client.pending().orElse(null);throw old;}return client.create(pending,selectedPreview.token(),codes,metadata);},reply->{recipient.clear();purpose.clear();accept(reply);});
    }
    private void resolve(){if(pending!=null)run(()->client.resolve(pending),this::accept);}
    private void accept(Reply reply){
        if(reply.outcome()!=Outcome.SUCCESS){if(reply.outcome()==Outcome.UNKNOWN)unresolved=true;fail(reply.outcome());return;}
        String state=reply.data().get("state");unresolved=Set.of("INTENT","RESERVED").contains(state);artifact="COMMITTED".equals(state)?reply.data().get("id"):null;
        message.setText("COMMITTED".equals(state)?"Đã tạo bản xuất. Bạn có thể tải CSV trong phiên hiện tại trước "+reply.data().get("expires")+" UTC.":"Trạng thái: "+state+". Muốn tạo bản mới, hãy xem trước và xác nhận lại.");
        if(!unresolved){preview=null;table.getItems().clear();}
    }
    private void download(){if(artifact==null)return;var file=destination.apply(root.getScene()==null?null:root.getScene().getWindow());if(file==null){message.setText("Đã hủy tải. Bản xuất đã tạo vẫn giữ đến TTL.");return;}
        String id=artifact;run(()->{client.download(id,file);return true;},ok->message.setText("Đã lưu tại vị trí bạn chọn."));
    }
    private void delete(){if(artifact!=null&&confirm("Xóa bản xuất này? Audit và request ledger sẽ được giữ."))run(()->client.delete(artifact),r->{if(r.outcome()!=Outcome.SUCCESS){fail(r.outcome());return;}artifact=null;message.setText("Đã xóa bản xuất.");});}
    private <T> void run(Callable<T> operation,Consumer<T> success){
        if(closed)return;long request=++generation;busy.set(true);controls();
        var next=new Task<T>(){protected T call()throws Exception{if(!allowed())throw new Rejected(Outcome.DENIED);return operation.call();}};task=next;
        next.setOnSucceeded(e->{if(closed||request!=generation)return;busy.set(false);if(!allowed()){deny();return;}try{success.accept(next.getValue());}catch(RuntimeException failure){fail(Outcome.SYSTEM_ERROR);}controls();});
        next.setOnFailed(e->{if(closed||request!=generation)return;busy.set(false);if(!allowed()){deny();return;}fail(next.getException() instanceof Rejected r?r.outcome:Outcome.SYSTEM_ERROR);controls();});
        var thread=new Thread(next,"managed-catalog-ui");thread.setDaemon(true);thread.start();
    }
    private void fail(Outcome outcome){preview=null;table.getItems().clear();message.setText(switch(outcome){case UNKNOWN->"Chưa xác định kết quả. Không tạo yêu cầu mới; chọn Kiểm tra kết quả.";case BUSY->"Đang có yêu cầu tạo. Kiểm tra kết quả trước khi thử lại.";case CAPACITY->"Đã chạm giới hạn dung lượng hoặc số dòng.";case STALE_PREVIEW->"Danh mục/preview đã đổi. Xem trước và xác nhận lại.";case DENIED->"Phiên/quyền không hợp lệ. Đăng nhập lại; không tải bản xuất phiên cũ.";case EXPIRED->"Bản xuất hết hạn hoặc đã xóa; không thể tải.";case CONFLICT->"UUID không khớp yêu cầu. Kiểm tra kết quả, không tự tạo lại.";case NOT_FOUND->"Không tìm thấy dữ liệu hợp lệ.";case VALIDATION_ERROR->"Ngày, bộ lọc, lựa chọn hoặc metadata không hợp lệ.";default->"Không xử lý được yêu cầu. Không có xác nhận tải/lưu thành công.";});controls();}
    private void deny(){if(closed)return;++generation;if(task!=null)task.cancel(true);busy.set(false);preview=null;artifact=null;table.getItems().clear();recipient.clear();purpose.clear();root.setDisable(true);message.setText("Phiên đã thay đổi. Mở lại và đăng nhập backend.");var t=new Thread(()->{try{client.logout();}catch(Exception ignored){}},"managed-export-revoke");t.setDaemon(true);t.start();}
    @Override public void close(){if(closed)return;closed=true;++generation;if(task!=null)task.cancel(true);preview=null;artifact=null;table.getItems().clear();recipient.clear();purpose.clear();root.setDisable(true);try{listener.close();}catch(Exception ignored){}var t=new Thread(()->{try{client.invalidate();}catch(Exception ignored){}},"managed-export-close");t.setDaemon(true);t.start();}
}
