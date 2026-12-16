package com.bluemoon.views;

import com.bluemoon.controllers.FeeCatalogController;
import com.bluemoon.export.client.ExportClient;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javax.net.ssl.SSLContext;
import java.net.URI;
import java.nio.file.Path;

/** Explicit QA launcher; does not register or enable an application navigation entry. */
public final class ManagedExportAcceptanceMain extends Application {
    private ExportClient client;
    private FeeCatalogController controller;
    private volatile boolean closed;
    @Override public void start(Stage stage)throws Exception {
        client=new ExportClient(URI.create(System.getenv("ME_API_ENDPOINT")),SSLContext.getDefault(),Path.of(System.getenv("ME_CLIENT_JOURNAL")));
        stage.setTitle("US-021 independent acceptance");
        stage.setScene(new Scene(ManagedCatalogLogin.view(client,view->{
            if(closed){view.close();revoke();return;}
            controller=view;stage.setScene(new Scene(view.view(),1100,720));
        }),450,240));stage.show();
    }
    private void revoke(){var worker=new Thread(()->client.close(),"acceptance-client-close");worker.setDaemon(true);worker.start();}
    @Override public void stop(){closed=true;if(controller!=null)controller.close();if(client!=null)revoke();}
    public static void main(String[] args){launch(args);}
}
