package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** US-013 injectable component. Production registration/session writes belong to Dev-3. */
public final class PersonalAccountController {
    private final PersonalAccountService service;
    private final Runnable signedOut;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"own-account");t.setDaemon(true);return t;});
    private final VBox root=new VBox(12);
    private final Label identity=new Label(),message=new Label();
    private final TextField name=new TextField();
    private final PasswordField current=new PasswordField(),next=new PasswordField(),confirm=new PasswordField();
    private final Button reload=new Button("Tải lại"),save=new Button("Lưu họ tên"),password=new Button("Đổi mật khẩu");
    private final ReadOnlyBooleanWrapper busy=new ReadOnlyBooleanWrapper();
    private Account anchor;
    private PersonalAccountProfile profile;
    private boolean disposed;
    private long generation;
    public PersonalAccountController(PersonalAccountService service,Runnable signedOut) {
        if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");
        this.service=Objects.requireNonNull(service);this.signedOut=Objects.requireNonNull(signedOut);
        anchor=SessionContext.getCurrentUser().orElse(null);
        name.setId("personalName");current.setId("personalCurrent");next.setId("personalNew");confirm.setId("personalConfirm");
        identity.setId("personalIdentity");message.setId("personalMessage");reload.setId("personalReload");save.setId("personalSave");password.setId("personalPassword");
        name.setPromptText("Họ tên (tối đa 50 ký tự)");
        current.setPromptText("Mật khẩu hiện tại");next.setPromptText("Mật khẩu mới");confirm.setPromptText("Xác nhận mật khẩu mới");
        var progress=new ProgressIndicator();progress.setMaxSize(24,24);progress.visibleProperty().bind(busy);progress.managedProperty().bind(busy);
        var form=new VBox(10,new Label("Hồ sơ cá nhân"),identity,new Label("Họ tên"),name,new HBox(8,save,reload),new Separator(),
            new Label("Đổi mật khẩu"),current,next,confirm,password,new Label("Đổi mật khẩu thành công sẽ yêu cầu đăng nhập lại trên ứng dụng này."));
        form.setMaxWidth(620);form.disableProperty().bind(busy);
        root.setStyle("-fx-padding: 24;");root.getChildren().addAll(form,progress,message);
        save.setOnAction(e->saveName());password.setOnAction(e->changePassword());reload.setOnAction(e->load());
        load();
    }
    private boolean allowed(){return anchor!=null&&SessionContext.getCurrentUser().orElse(null)==anchor;}
    private void clearPasswords(){current.clear();next.clear();confirm.clear();}
    private void deny(){profile=null;identity.setText("");name.clear();clearPasswords();save.setDisable(true);password.setDisable(true);reload.setDisable(true);message.setText("Phiên đã thay đổi. Vui lòng mở lại hồ sơ sau khi đăng nhập.");}
    private void load(){if(!allowed()){deny();return;}profile=null;submit(service::view,false,false);}
    private void saveName(){
        if(!allowed()){deny();return;}if(profile==null||busy.get())return;
        String value=name.getText();
        if(value.isBlank()||value.codePointCount(0,value.length())>50){message.setText("Họ tên không được rỗng và tối đa 50 ký tự.");return;}
        long version=profile.version();submit(()->service.updateName(version,value),false,true);
    }
    private void changePassword(){
        if(!allowed()){deny();return;}if(profile==null||busy.get())return;
        String old=current.getText(),value=next.getText(),confirmation=confirm.getText();
        if(old.isEmpty()||value.codePointCount(0,value.length())<6||value.getBytes(StandardCharsets.UTF_8).length>72||!value.equals(confirmation)||value.equals(old)) {
            message.setText("Kiểm tra mật khẩu hiện tại, mật khẩu mới (từ 6 ký tự, tối đa 72 byte UTF-8) và xác nhận.");clearPasswords();return;
        }
        var form=new PasswordChangeForm(profile.version(),old,value,confirmation);
        submit(()->service.changePassword(form),true,false);
    }
    private void submit(Supplier<PersonalAccountResult> call,boolean changingPassword,boolean allowPublished){
        if(disposed||busy.get())return;
        long token=++generation;Account actor=anchor;busy.set(true);message.setText("Đang xử lý...");
        var task=new Task<PersonalAccountResult>(){@Override protected PersonalAccountResult call(){return call.get();}};
        task.setOnSucceeded(e->{
            busy.set(false);if(disposed||token!=generation)return;
            if(changingPassword)clearPasswords();
            var result=task.getValue();var live=SessionContext.getCurrentUser().orElse(null);
            if(result!=null&&result.status()==PersonalAccountResult.Status.SIGNED_OUT&&changingPassword&&live==null){deny();signedOut.run();return;}
            if(changingPassword && live==null && result!=null && result.status()==PersonalAccountResult.Status.SYSTEM_ERROR){
                message.setText("Kh?ng x?c nh?n ???c k?t qu? ??i m?t kh?u. Vui l?ng ??ng nh?p l?i.");
                clearPasswords();profile=null;signedOut.run();return;
            }
            if(result==null){message.setText("Không thể xử lý. Vui lòng thử lại.");return;}
            // Dev-3 publishes the exact safe Account returned by a committed profile operation.
            boolean published=allowPublished&&result.status()==PersonalAccountResult.Status.SUCCESS&&result.profile().account()==live;
            if(live!=actor&&!published){deny();return;}
            if(result.status()==PersonalAccountResult.Status.SUCCESS){
                var value=result.profile();
                if(value.account().userId()!=actor.userId()||!value.account().username().equals(actor.username())||value.account().role()!=actor.role()||!"ACTIVE".equals(value.state())){deny();return;}
                anchor=live;profile=value;name.setText(value.account().hoTen());
                identity.setText("ID: "+value.account().userId()+" | "+value.account().username()+" | "+value.account().role()+" | "+value.state());message.setText("Đã tải hồ sơ đã lưu.");
            }else {
                message.setText(switch(result.status()){
                    case VALIDATION_ERROR->"Dữ liệu không hợp lệ. Vui lòng kiểm tra các trường nhập.";
                    case CONFLICT->"Hồ sơ đã thay đổi. Hãy tải lại trước khi lưu.";
                    case DENIED,NOT_FOUND->"Không thể truy cập hồ sơ cá nhân.";
                    default->"Không thể xử lý. Vui lòng thử lại.";
                });
                if(result.status()==PersonalAccountResult.Status.CONFLICT){profile=null;}
                if(result.status()==PersonalAccountResult.Status.DENIED||result.status()==PersonalAccountResult.Status.NOT_FOUND)deny();
            }
        });
        task.setOnFailed(e->{busy.set(false);if(disposed||token!=generation)return;clearPasswords();if(!allowed()){deny();return;}message.setText("Không thể xử lý. Vui lòng thử lại.");});
        try{worker.execute(task);}catch(RejectedExecutionException ex){busy.set(false);clearPasswords();message.setText("Không thể gửi yêu cầu.");}
    }
    public Parent view(){return root;}
    public ReadOnlyBooleanProperty busyProperty(){return busy.getReadOnlyProperty();}
    public void dispose(){if(!Platform.isFxApplicationThread())throw new IllegalStateException("FX thread required");disposed=true;++generation;profile=null;name.clear();identity.setText("");clearPasswords();worker.shutdownNow();}
}
