package com.bluemoon.controllers;

import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/** Server-side paging: never fetch all audit records or sort a page independently of the backend. */
public final class AuditLogController {
    private final AuditService service;
    private final AuthorizationService auth;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"audit-log-reader");t.setDaemon(true);return t;});
    private final ReadOnlyBooleanWrapper busy=new ReadOnlyBooleanWrapper();
    private final VBox root=new VBox(12);
    private final TextField username=new TextField();
    private final DatePicker from=new DatePicker(),to=new DatePicker();
    private final Button filter=new Button("Lọc"),reload=new Button("Tải lại");
    private final Label message=new Label();
    private final ProgressIndicator progress=new ProgressIndicator();
    private final TableView<AuditEntry> table=new TableView<>();
    private final HBox pager=new HBox(6);
    private final TextArea details=new TextArea();
    private AuditQuery active=new AuditQuery(null,null,null,1,20);
    private long generation;
    private int pending;
    private boolean disposed;

    public AuditLogController(AuditService service,AuthorizationService auth) {
        if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");
        this.service=Objects.requireNonNull(service);this.auth=Objects.requireNonNull(auth);
        username.setId("auditUsername");username.setPromptText("Tên đăng nhập chính xác");
        from.setId("auditFrom");to.setId("auditTo");filter.setId("auditFilter");reload.setId("auditReload");
        table.setId("auditTable");message.setId("auditMessage");pager.setId("auditPager");details.setId("auditDetails");
        details.setEditable(false);details.setWrapText(true);details.setPrefRowCount(4);
        progress.setId("auditProgress");progress.setMaxSize(24,24);progress.visibleProperty().bind(busy);
        progress.managedProperty().bind(progress.visibleProperty());
        var filters=new FlowPane(8,8,new Label("Người thực hiện"),username,new Label("Từ ngày"),from,new Label("Đến ngày"),to,filter,reload,progress);
        var title=new Label("Nhật ký hoạt động");title.getStyleClass().add("page-title");
        root.getStyleClass().add("page");root.setStyle("-fx-padding: 20;");
        root.getChildren().addAll(title,filters,message,table,pager,new Label("Chi tiết trước / sau (đã che dữ liệu)"),details);
        VBox.setVgrow(table,Priority.ALWAYS);
        column("Thời gian",e->DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").format(e.occurredAt().atZone(AuditLogDAO.ZONE)),170);
        column("Người thực hiện",AuditEntry::actorUsername,140);
        column("Thao tác",e->e.action().name(),200);
        column("Đối tượng",e->e.objectType()+" · "+Objects.toString(e.objectId(),"—"),170);
        column("Kết quả",e->e.outcome().name(),110);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("Không có nhật ký phù hợp."));
        table.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{
            if(!allowed()){deny();return;}
            details.setText(b==null?"":"Trước: "+Objects.toString(b.beforeData(),"—")+"\nSau: "+Objects.toString(b.afterData(),"—"));
        });
        filter.setOnAction(e->applyFilters());reload.setOnAction(e->applyFilters());username.setOnAction(e->applyFilters());
        search(active);
    }
    private void column(String label,Function<AuditEntry,String> value,double width) {
        var c=new TableColumn<AuditEntry,String>(label);c.setCellValueFactory(r->new SimpleStringProperty(value.apply(r.getValue())));
        c.setSortable(false);c.setPrefWidth(width);table.getColumns().add(c);
    }
    private boolean allowed(){return auth.canAccess(Permission.AUDIT_LOG_VIEW);}
    private void clear(){table.getSelectionModel().clearSelection();table.getItems().clear();details.clear();pager.getChildren().clear();}
    private void deny(){++generation;clear();filter.setDisable(true);reload.setDisable(true);username.setDisable(true);from.setDisable(true);to.setDisable(true);message.setText("Bạn không có quyền xem nhật ký hoạt động.");}
    private void applyFilters(){
        // Commit typed DatePicker text before using its value; malformed input is never silently ignored.
        try {
            from.setValue(from.getConverter().fromString(from.getEditor().getText()));
            to.setValue(to.getConverter().fromString(to.getEditor().getText()));
        }catch(RuntimeException invalid){++generation;clear();message.setText("Ngày lọc không hợp lệ.");return;}
        search(new AuditQuery(username.getText(),from.getValue(),to.getValue(),1,20));
    }
    private void search(AuditQuery query){
        if(disposed)return;if(!allowed()){deny();return;}
        long token=++generation;active=query;clear();message.setText("Đang tải nhật ký...");
        var actor=SessionContext.getCurrentUser();
        var task=new Task<AuditLogResult<AuditPage>>(){@Override protected AuditLogResult<AuditPage> call(){return service.search(query);}};
        pending++;busy.set(true);
        task.setOnSucceeded(e->{
            finish();if(disposed||token!=generation)return;
            if(!allowed()||!actor.equals(SessionContext.getCurrentUser())){deny();return;}
            var result=task.getValue();
            if(result==null||!result.isSuccess()){message.setText(result==null?"Không tải được nhật ký.":result.message()+" "+String.join(" ",result.fieldErrors().values()));return;}
            var page=result.data().orElseThrow();
            // Count and page are separate SQL reads: clamp once if concurrent changes emptied the last page.
            if(page.total()>0&&query.page()>page.pageCount()){search(new AuditQuery(query.actorUsername(),query.fromDate(),query.toDate(),page.pageCount(),query.pageSize()));return;}
            table.getItems().setAll(page.items());message.setText(page.total()==0?"Không có nhật ký phù hợp.":"Tìm thấy "+page.total()+" nhật ký.");renderPager(page);
        });
        task.setOnFailed(e->{finish();if(disposed||token!=generation)return;if(!allowed()||task.getException() instanceof AccessDeniedException){deny();return;}clear();message.setText("Không tải được nhật ký. Vui lòng thử lại.");});
        try{worker.execute(task);}catch(RejectedExecutionException failure){finish();if(!disposed){clear();message.setText("Không gửi được yêu cầu tải nhật ký.");}}
    }
    private void renderPager(AuditPage page){
        int count=Math.max(1,page.pageCount());int current=page.page();
        pager.getChildren().addAll(new Label("Trang "+current+"/"+count),button("Đầu","auditFirst",1,current==1),button("Trước","auditPrevious",current-1,current==1));
        int start=Math.max(1,Math.min(current-2,count-4));
        for(int p=start;p<=Math.min(count,start+4);p++)pager.getChildren().add(button(Integer.toString(p),"auditPage"+p,p,p==current));
        pager.getChildren().addAll(button("Sau","auditNext",current+1,current>=count),button("Cuối","auditLast",count,current>=count));
    }
    private Button button(String label,String id,int page,boolean disabled){var b=new Button(label);b.setId(id);b.setDisable(disabled);b.setOnAction(e->search(new AuditQuery(active.actorUsername(),active.fromDate(),active.toDate(),page,active.pageSize())));return b;}
    private void finish(){pending--;busy.set(pending>0);}
    public Parent view(){return root;}
    public ReadOnlyBooleanProperty busyProperty(){return busy.getReadOnlyProperty();}
    public void dispose(){if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");disposed=true;++generation;clear();worker.shutdownNow();}
}
