package com.bluemoon.views;

import com.bluemoon.controllers.FeeCatalogController;
import com.bluemoon.export.client.ExportClient;
import com.bluemoon.services.ManagedAuthenticationService;
import com.bluemoon.services.AuthResult;
import javafx.concurrent.Task;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import java.util.function.Consumer;

/** Explicit backend authentication entry for integration/acceptance; not in production navigation. */
public final class ManagedCatalogLogin {
    private ManagedCatalogLogin(){}
    public static Parent view(ExportClient client,Consumer<FeeCatalogController> opened){
        var authentication=new ManagedAuthenticationService(client);
        var user=new TextField();user.setPromptText("Tài khoản backend");var password=new PasswordField();password.setPromptText("Mật khẩu");var login=new Button("Đăng nhập managed export");var message=new Label();var pane=new VBox(10,user,password,login,message);
        login.setOnAction(e->{String username=user.getText(),secret=password.getText();password.clear();login.setDisable(true);
            var task=new Task<AuthResult>(){protected AuthResult call(){return authentication.login(username,secret);}};
            task.setOnSucceeded(done->{login.setDisable(false);if(task.getValue().isSuccess())opened.accept(new FeeCatalogController(client));else message.setText(task.getValue().message());});
            task.setOnFailed(done->{login.setDisable(false);message.setText("Không đăng nhập được backend. Kiểm tra tài khoản hoặc kết nối.");});
            var worker=new Thread(task,"managed-export-login");worker.setDaemon(true);worker.start();
        });return pane;
    }
}
