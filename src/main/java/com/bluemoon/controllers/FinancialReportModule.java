package com.bluemoon.controllers;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.FinanceReportDAO;
import com.bluemoon.services.FinanceReportGatewayAdapter;
import com.bluemoon.services.FinanceReportServiceImpl;
import com.bluemoon.views.DashboardModule;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/** Real US-016 composition for an explicit host; not registered in production navigation. */
public final class FinancialReportModule implements DashboardModule {
    private final FinancialReportController controller;
    private FinancialReportModule(FinancialReportController controller) { this.controller = controller; }
    public static FinancialReportModule open(DatabaseConnection database) {
        var service = new FinanceReportServiceImpl(new FinanceReportDAO(database));
        return new FinancialReportModule(new FinancialReportController(new FinanceReportGatewayAdapter(service)));
    }
    @Override public Parent view() { return controller.view(); }
    @Override public ObservableBooleanValue busyProperty() { return controller.busyProperty(); }
    @Override public void close() { controller.close(); }
}
