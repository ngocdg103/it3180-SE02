package com.bluemoon.controllers;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.services.FeeCatalogService;
import com.bluemoon.views.DashboardModule;
import java.nio.file.Path;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/** Explicit composition for integration/QA. Intentionally NOT registered in ProductionModules. */
public final class FeeCatalogModule implements DashboardModule {
    private final FeeCatalogService service;
    private final FeeCatalogController controller;
    public FeeCatalogModule(DatabaseConnection connections,Path privateJournal){
        service=new FeeCatalogService(connections,privateJournal);
        try{controller=new FeeCatalogController(service);}catch(RuntimeException|Error failure){service.close();throw failure;}
    }
    public Parent view(){return controller.view();}
    public ObservableBooleanValue busyProperty(){return controller.busyProperty();}
    /** Host/QA invokes on a worker thread; returns ids/statuses only, never republishes pending files. */
    public FeeCatalogService.Reconciliation reconcile(){return service.reconcile();}
    public void close(){service.close();controller.close();}
}
