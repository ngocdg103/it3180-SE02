package com.bluemoon;

import com.bluemoon.config.*;
import com.bluemoon.views.AuthenticationNavigator;
import com.bluemoon.views.ProductionModules;
import javafx.application.Application;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

public final class BlueMoonApplication extends Application {
    @Override public void start(Stage stage) {
        Label status = new Label("Đang khởi động BlueMoon…");
        stage.setTitle("BlueMoon");
        stage.setMinWidth(560);
        stage.setMinHeight(600);
        stage.setScene(new Scene(new StackPane(status), 720, 600));
        stage.show();
        // Dev only: live-reload CSS from src/main/resources while styling (mvn javafx:run -Dbluemoon.cssfx=true).
        if (Boolean.getBoolean("bluemoon.cssfx")) fr.brouillard.oss.cssfx.CSSFX.start(stage);
        // Configuration and AuthService's BCrypt initialization run away from the FX thread.
        Task<Startup> setup = new Task<>() {
            @Override protected Startup call() throws Exception {
                var config = DatabaseConfig.load();
                DatabaseTls.requireVerifiedIdentity(config.url());
                var connections = new DatabaseConnection(config);
                var remote = DesktopAuthComposition.create(java.net.URI.create(
                        java.util.Objects.requireNonNull(System.getenv("BM_AUTH_ENDPOINT"), "BM_AUTH_ENDPOINT")),
                        javax.net.ssl.SSLContext.getDefault());
                return new Startup(connections, remote);
            }
        };
        setup.setOnSucceeded(event -> {
            if (!stage.isShowing()) return;
            var ready = setup.getValue();
            new AuthenticationNavigator(stage, ready.remote().authentication(), ProductionModules.create(ready.connections())).showLogin();
        });
        setup.setOnFailed(event -> { if (stage.isShowing()) AuthenticationNavigator.showUnavailable(stage); });
        stage.setOnHidden(event -> setup.cancel(true));
        Thread worker = new Thread(setup, "bluemoon-auth-setup");
        worker.setDaemon(true);
        worker.start();
    }
    private record Startup(DatabaseConnection connections, DesktopAuthComposition remote) { }
    public static void main(String[] args) { launch(args); }
}
