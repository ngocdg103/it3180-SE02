package com.bluemoon.controllers;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.ContributionReportDAO;
import com.bluemoon.services.ContributionReportGatewayAdapter;
import com.bluemoon.services.ContributionReportServiceImpl;
import com.bluemoon.views.ContributionReportGateway;
import com.bluemoon.views.DashboardModule;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/** Explicit real wiring; deliberately not registered in ProductionModules. */
public final class ContributionReportModule implements DashboardModule {
    private final ContributionReportController controller;

    public static ContributionReportGateway createGateway(DatabaseConnection connections) {
        return new ContributionReportGatewayAdapter(
                ContributionReportServiceImpl.using(new ContributionReportDAO(connections)));
    }

    public static ContributionReportModule open(DatabaseConnection connections) {
        return new ContributionReportModule(new ContributionReportController(createGateway(connections)));
    }

    private ContributionReportModule(ContributionReportController controller) {
        this.controller = controller;
    }

    @Override public Parent view() { return controller.view(); }
    @Override public ObservableBooleanValue busyProperty() { return controller.busyProperty(); }
    @Override public void close() { controller.close(); }
}
