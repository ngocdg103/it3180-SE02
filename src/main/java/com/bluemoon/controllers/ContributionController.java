package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** US-010 UI only. No JDBC, transaction, audit or Service implementation. */
public final class ContributionController {
    // Local-process draft survives component close/session changes. Never a cross-device/restart guarantee.
    private record Frozen(Contribution contribution,ContributionCampaign campaign,boolean uncertain,boolean discardable){}
    private static final Map<Long,Frozen> drafts=new ConcurrentHashMap<>();
    private final ContributionService service;
    private final Clock clock;
    private final Account actor;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"contribution-ui");t.setDaemon(true);return t;});
    private final ReadOnlyBooleanWrapper busy=new ReadOnlyBooleanWrapper();
    private final VBox root=new VBox(12),campaignForm=new VBox(8),recordForm=new VBox(8);
    private final Label message=new Label(),campaignState=new Label(),contributionState=new Label(),pendingState=new Label();
    private final TextField code=new TextField(),campaignName=new TextField(),household=new TextField(),amount=new TextField(),payer=new TextField();
    private final DatePicker starts=new DatePicker(),ends=new DatePicker(),paid=new DatePicker();
    private final TextArea note=new TextArea();
    private final CheckBox includeNote=new CheckBox("Có ghi chú (để trống vẫn khác không có ghi chú)");
    private final ComboBox<ContributionCampaign> selected=new ComboBox<>();
    private final TableView<ContributionCampaign> campaigns=new TableView<>();
    private final TableView<Contribution> contributions=new TableView<>();
    private final Button create=new Button("Tạo đợt"),record=new Button("Ghi nhận"),retry=new Button("Thử lại cùng yêu cầu"),fresh=new Button("Thao tác mới"),reload=new Button("Tải danh sách / đối chiếu"),view=new Button("Xem khoản đóng");
    private Contribution pending;
    private ContributionCampaign pendingCampaign;
    private boolean canDiscard,unresolvedOutcome,disposed;
    private long generation;
    public ContributionController(ContributionService service){this(service,Clock.system(ZoneId.of("Asia/Bangkok")));}
    public ContributionController(ContributionService service,Clock clock){
        if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");
        this.service=Objects.requireNonNull(service);this.clock=Objects.requireNonNull(clock);actor=SessionContext.getCurrentUser().orElse(null);
        id(code,"campaignCode");id(campaignName,"campaignName");id(starts,"campaignStarts");id(ends,"campaignEnds");id(create,"campaignCreate");
        id(selected,"contributionCampaign");id(household,"contributionHousehold");id(amount,"contributionAmount");id(paid,"contributionDate");id(payer,"contributionPayer");id(note,"contributionNote");id(includeNote,"contributionIncludeNote");
        id(record,"contributionRecord");id(retry,"contributionRetry");id(fresh,"contributionNew");id(reload,"campaignReload");id(view,"contributionView");id(message,"contributionMessage");id(campaigns,"campaignTable");id(contributions,"contributionTable");
        note.setPrefRowCount(2);note.setDisable(true);includeNote.selectedProperty().addListener((o,a,b)->note.setDisable(!b));
        code.setPromptText("Mã: 1–20 chữ/số/_/- (phân biệt hoa thường)");campaignName.setPromptText("Tên đợt (tối đa 100 ký tự)");
        household.setPromptText("Mã hộ (tối đa 20 ký tự)");amount.setPromptText("VNĐ nguyên dương");payer.setPromptText("Người nộp (tối đa 100 ký tự)");paid.setValue(LocalDate.now(clock));
        selected.setConverter(new StringConverter<>(){public String toString(ContributionCampaign c){return c==null?"":c.code()+" — "+c.name();}public ContributionCampaign fromString(String s){throw new UnsupportedOperationException();}});
        selected.valueProperty().addListener((o,a,b)->{if(!Objects.equals(a==null?null:a.code(),b==null?null:b.code())){contributions.getItems().clear();contributionState.setText("Chọn Xem khoản đóng để tải danh sách.");}});
        var startLabel=new Label("Từ ngày");startLabel.setMinWidth(45);var endLabel=new Label("Đến ngày");endLabel.setMinWidth(55);starts.setPrefWidth(140);ends.setPrefWidth(140);
        campaignForm.getChildren().addAll(new Label("Tạo đợt đóng góp"),code,campaignName,new HBox(8,startLabel,starts,endLabel,ends),create);
        recordForm.getChildren().addAll(new Label("Ghi nhận đóng góp tự nguyện"),household,amount,paid,payer,includeNote,note,record);
        var forms=new HBox(20,campaignForm,recordForm);campaignForm.setPrefWidth(440);recordForm.setPrefWidth(440);
        column(campaigns,"Mã",ContributionCampaign::code);column(campaigns,"Tên",ContributionCampaign::name);column(campaigns,"Bắt đầu",c->c.startsOn().toString());column(campaigns,"Kết thúc",c->c.endsOn().toString());
        column(contributions,"Yêu cầu",c->c.requestId().toString());column(contributions,"Hộ",Contribution::householdCode);column(contributions,"VNĐ",c->c.amount().toPlainString());column(contributions,"Ngày",c->c.paidOn().toString());column(contributions,"Người nộp",Contribution::payer);column(contributions,"Ghi chú",c->Objects.toString(c.note(),"—"));
        campaigns.setPrefHeight(150);contributions.setPrefHeight(180);campaigns.setPlaceholder(new Label("Chưa có đợt đóng góp."));contributions.setPlaceholder(new Label("Không có khoản đóng trong danh sách."));
        var progress=new ProgressIndicator();progress.setMaxSize(24,24);progress.visibleProperty().bind(busy);progress.managedProperty().bind(busy);
        var content=new VBox(12,new Label("Đóng góp tự nguyện"),new HBox(8,reload,progress),campaignState,campaigns,new HBox(8,new Label("Đợt"),selected,view),forms,new HBox(8,retry,fresh),pendingState,message,contributionState,contributions);
        content.setStyle("-fx-padding: 20;");var scroll=new ScrollPane(content);scroll.setFitToWidth(true);root.getChildren().add(scroll);VBox.setVgrow(scroll,Priority.ALWAYS);
        create.setOnAction(e->create());record.setOnAction(e->record());retry.setOnAction(e->{if(pending!=null)sendRecord();else if(pendingCampaign!=null)sendCampaign();});fresh.setOnAction(e->newOperation());reload.setOnAction(e->loadCampaigns());view.setOnAction(e->loadContributions());
        restoreDraft();updateControls();if(readAllowed())loadCampaigns();else deny();
    }
    private static void id(javafx.scene.Node n,String id){n.setId(id);}
    private static <T>void column(TableView<T> t,String title,Function<T,String> text){var c=new TableColumn<T,String>(title);c.setCellValueFactory(v->new SimpleStringProperty(text.apply(v.getValue())));t.getColumns().add(c);t.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);}
    private boolean sameSession(){return actor!=null&&SessionContext.getCurrentUser().orElse(null)==actor;}
    private boolean readAllowed(){return sameSession()&&(actor.role()==Role.ADMIN||actor.role()==Role.ACCOUNTANT);}
    private boolean writeAllowed(){return readAllowed()&&actor.role()==Role.ACCOUNTANT;}
    private void restoreDraft(){if(!writeAllowed())return;var d=drafts.get(actor.userId());if(d!=null){pending=d.contribution();pendingCampaign=d.campaign();unresolvedOutcome=d.uncertain();canDiscard=d.discardable();
        if(pending!=null){household.setText(pending.householdCode());amount.setText(pending.amount().toPlainString());paid.setValue(pending.paidOn());payer.setText(pending.payer());includeNote.setSelected(pending.note()!=null);note.setText(Objects.toString(pending.note(),""));}
        if(pendingCampaign!=null){code.setText(pendingCampaign.code());campaignName.setText(pendingCampaign.name());starts.setValue(pendingCampaign.startsOn());ends.setValue(pendingCampaign.endsOn());}
    }}
    private void saveDraft(){if(actor==null||actor.role()!=Role.ACCOUNTANT)return;if(pending==null&&pendingCampaign==null)drafts.remove(actor.userId());else drafts.put(actor.userId(),new Frozen(pending,pendingCampaign,unresolvedOutcome,canDiscard));}
    private boolean otherDraft(){if(pending!=null||pendingCampaign!=null)return true;if(actor!=null&&drafts.containsKey(actor.userId())){restoreDraft();updateControls();return true;}return false;}
    private void updateControls(){
        boolean write=writeAllowed();campaignForm.setVisible(write);campaignForm.setManaged(write);recordForm.setVisible(write);recordForm.setManaged(write);
        boolean frozen=pending!=null||pendingCampaign!=null;
        campaignForm.setDisable(busy.get()||frozen);recordForm.setDisable(busy.get()||frozen);selected.setDisable(busy.get()||frozen);
        reload.setDisable(busy.get()||!readAllowed());view.setDisable(busy.get()||!readAllowed());
        retry.setVisible(write&&frozen);retry.setManaged(retry.isVisible());retry.setDisable(busy.get());
        fresh.setVisible(write&&frozen&&canDiscard);fresh.setManaged(fresh.isVisible());fresh.setDisable(busy.get());
        pendingState.setText(pending!=null?"Yêu cầu đang giữ: "+pending.requestId()+". Khi chưa rõ kết quả, chỉ thử lại cùng dữ liệu.":pendingCampaign!=null?"Đang đối chiếu đợt "+pendingCampaign.code()+"; không tạo lại tự động.":"");
    }
    private void deny(){++generation;if(pending!=null||pendingCampaign!=null){if(busy.get()||!canDiscard){unresolvedOutcome=true;canDiscard=false;}saveDraft();}campaigns.getItems().clear();contributions.getItems().clear();selected.getItems().clear();clearInputs();pending=null;pendingCampaign=null;message.setText("Không có quyền hoặc phiên đã thay đổi. Hãy mở lại màn hình sau khi đăng nhập.");updateControls();}
    private static LocalDate date(DatePicker picker){String text=picker.getEditor().getText();return text==null||text.isBlank()?picker.getValue():picker.getConverter().fromString(text);}
    private void create(){
        if(!writeAllowed()){deny();return;}if(busy.get()||otherDraft())return;
        try{pendingCampaign=new ContributionCampaign(code.getText(),campaignName.getText(),date(starts),date(ends));}
        catch(RuntimeException invalid){message.setText("Kiểm tra mã đợt, tên không rỗng (≤100 ký tự), ngày bắt đầu và kết thúc.");return;}
        canDiscard=false;unresolvedOutcome=false;sendCampaign();
    }
    private void sendCampaign(){
        if(!writeAllowed()){deny();return;}if(pendingCampaign==null||busy.get())return;
        canDiscard=false;var request=pendingCampaign;saveDraft();updateControls();
        submit(()->service.createCampaign(request),r->{
            if(r.status()==ContributionResult.Status.SUCCESS){if(!request.equals(r.data())){unresolvedOutcome=true;message.setText("Kết quả không khớp yêu cầu; hãy tải lại để đối chiếu.");return;}upsertCampaign(r.data());pendingCampaign=null;unresolvedOutcome=false;message.setText("Đã tạo đợt.");}
            else{canDiscard=r.definitiveNoWrite()&&!unresolvedOutcome;if(!r.definitiveNoWrite())unresolvedOutcome=true;showError(r.status());}
        });
    }
    private void record(){
        if(!writeAllowed()){deny();return;}if(busy.get()||otherDraft())return;
        try{
            var campaign=Objects.requireNonNull(selected.getValue());LocalDate day=Objects.requireNonNull(date(paid));
            if(day.isBefore(campaign.startsOn())||day.isAfter(campaign.endsOn())||day.isAfter(LocalDate.now(clock)))throw new IllegalArgumentException();
            if(!amount.getText().matches("[0-9]+(?:\\.0+)?"))throw new IllegalArgumentException();
            pending=new Contribution(UUID.randomUUID(),campaign.code(),household.getText(),new BigDecimal(amount.getText()),day,payer.getText(),includeNote.isSelected()?note.getText():null);
        }catch(RuntimeException invalid){message.setText("Kiểm tra đợt/hộ, VNĐ nguyên dương, ngày trong đợt và không sau hôm nay, người nộp ≤100 và ghi chú ≤255 ký tự.");return;}
        canDiscard=false;unresolvedOutcome=false;sendRecord();
    }
    private void sendRecord(){
        if(!writeAllowed()){deny();return;}if(pending==null||busy.get())return;var request=pending;canDiscard=false;saveDraft();
        submit(()->service.record(request),r->{
            if(r.status()==ContributionResult.Status.SUCCESS){
                var saved=r.data().contribution();if(!saved.equals(request)){unresolvedOutcome=true;message.setText("Kết quả không khớp UUID/dữ liệu. Giữ yêu cầu để đối chiếu.");return;}
                if(selected.getValue()!=null&&saved.campaignCode().equals(selected.getValue().code()))upsertContribution(saved);
                pending=null;canDiscard=false;unresolvedOutcome=false;message.setText(r.data().replayed()?"Đã xác nhận khoản đóng đã lưu (không ghi trùng).":"Đã ghi nhận khoản đóng.");
                household.clear();amount.clear();payer.clear();note.clear();includeNote.setSelected(false);
            }else{canDiscard=r.definitiveNoWrite()&&!unresolvedOutcome;if(!r.definitiveNoWrite())unresolvedOutcome=true;showError(r.status());}
        });
    }
    private void newOperation(){if(!writeAllowed()){deny();return;}if(busy.get()||!canDiscard)return;pending=null;pendingCampaign=null;canDiscard=false;saveDraft();message.setText("Có thể nhập thao tác mới; yêu cầu trước được Service xác nhận không ghi.");updateControls();}
    private void loadCampaigns(){if(!readAllowed()){deny();return;}if(busy.get())return;campaigns.getItems().clear();contributions.getItems().clear();campaignState.setText("Danh sách đợt");submit(service::listCampaigns,r->{
        if(r.status()!=ContributionResult.Status.SUCCESS){campaigns.getItems().clear();selected.getItems().clear();contributions.getItems().clear();showError(r.status());return;}
        String old=pending!=null?pending.campaignCode():selected.getValue()==null?null:selected.getValue().code();var unique=new LinkedHashMap<String,ContributionCampaign>();for(var c:r.data())unique.put(c.code(),c);
        campaigns.getItems().setAll(unique.values());selected.getItems().setAll(unique.values());selected.setValue(unique.get(old));if(selected.getValue()==null&&!unique.isEmpty())selected.setValue(unique.values().iterator().next());
        campaignState.setText(unique.isEmpty()?"Chưa có đợt đóng góp.":"Có "+unique.size()+" đợt.");
        message.setText(pending!=null||pendingCampaign!=null?"Đã tải danh sách. Giữ yêu cầu đang chờ đối chiếu.":"Đã tải danh sách đợt.");
        if(pendingCampaign!=null&&pendingCampaign.equals(unique.get(pendingCampaign.code()))){pendingCampaign=null;canDiscard=false;message.setText("Đã đối chiếu: đợt đã được lưu.");}
    });}
    private void loadContributions(){if(!readAllowed()){deny();return;}if(busy.get())return;var c=selected.getValue();if(c==null){message.setText("Chọn đợt trước khi xem.");return;}contributions.getItems().clear();contributionState.setText("Danh sách khoản đóng");submit(()->service.listContributions(c.code()),r->{
        contributions.getItems().clear();if(r.status()!=ContributionResult.Status.SUCCESS){showError(r.status());return;}
        var unique=new LinkedHashMap<UUID,Contribution>();for(var row:r.data())if(row.campaignCode().equals(c.code()))unique.put(row.requestId(),row);
        contributions.getItems().setAll(unique.values());contributionState.setText(unique.isEmpty()?"Không có khoản đóng phù hợp.":"Có "+unique.size()+" khoản đóng.");
        message.setText("Đã tải danh sách khoản đóng.");
    });}
    private void upsertCampaign(ContributionCampaign c){campaigns.getItems().removeIf(x->x.code().equals(c.code()));campaigns.getItems().add(c);selected.getItems().removeIf(x->x.code().equals(c.code()));selected.getItems().add(c);selected.setValue(c);campaignState.setText("Có "+campaigns.getItems().size()+" đợt.");}
    private void upsertContribution(Contribution c){contributions.getItems().removeIf(x->x.requestId().equals(c.requestId()));contributions.getItems().add(c);contributionState.setText("Có "+contributions.getItems().size()+" khoản đóng.");}
    private void showError(ContributionResult.Status status){message.setText(switch(status){case VALIDATION_ERROR->"Dữ liệu không hợp lệ. Kiểm tra các trường nhập.";case DUPLICATE->"Mã đợt đã tồn tại. Tải lại để đối chiếu.";case NOT_FOUND->"Không tìm thấy đợt hoặc hộ.";case REQUEST_CONFLICT->"UUID đã dùng với dữ liệu khác. Cần đối chiếu, không ghi mới tự động.";case DENIED->"Không đủ quyền hoặc phiên không còn hợp lệ.";default->"Chưa xác nhận được kết quả. Giữ nguyên yêu cầu để thử lại/đối chiếu.";});}
    private <T>void submit(Supplier<ContributionResult<T>> call,Consumer<ContributionResult<T>> done){
        if(disposed||busy.get())return;busy.set(true);updateControls();long token=++generation;message.setText("Đang xử lý...");
        var task=new Task<ContributionResult<T>>(){protected ContributionResult<T> call(){return call.get();}};
        task.setOnSucceeded(e->{busy.set(false);if(disposed||token!=generation)return;if(!readAllowed()){deny();return;}var result=task.getValue();if(result==null){if(pending!=null||pendingCampaign!=null){unresolvedOutcome=true;canDiscard=false;}showError(ContributionResult.Status.SYSTEM_ERROR);}else done.accept(result);saveDraft();updateControls();});
        task.setOnFailed(e->{busy.set(false);if(disposed||token!=generation)return;if(!readAllowed()){deny();return;}canDiscard=false;if(pending!=null||pendingCampaign!=null)unresolvedOutcome=true;saveDraft();showError(ContributionResult.Status.SYSTEM_ERROR);updateControls();});
        try{worker.execute(task);}catch(RejectedExecutionException ex){busy.set(false);canDiscard=false;showError(ContributionResult.Status.SYSTEM_ERROR);updateControls();}
    }
    private void clearInputs(){code.clear();campaignName.clear();household.clear();amount.clear();payer.clear();note.clear();}
    public Parent view(){return root;}
    public ReadOnlyBooleanProperty busyProperty(){return busy.getReadOnlyProperty();}
    public void dispose(){if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");if(pending!=null||pendingCampaign!=null){if(busy.get()||!canDiscard){unresolvedOutcome=true;canDiscard=false;}saveDraft();}disposed=true;++generation;pending=null;pendingCampaign=null;campaigns.getItems().clear();contributions.getItems().clear();selected.getItems().clear();clearInputs();worker.shutdownNow();}
}
