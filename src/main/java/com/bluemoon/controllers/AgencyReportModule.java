package com.bluemoon.controllers;

import com.bluemoon.services.AgencyReportService;
import com.bluemoon.views.DashboardModule;
import java.util.Objects;
import java.util.function.Supplier;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/**
 * US-017 DashboardModule wrapper for explicit host composition.
 * Deliberately not registered in {@code ProductionModules}.
 */
public final class AgencyReportModule implements DashboardModule {
    private final AgencyReportController controller;

    public AgencyReportModule(Supplier<AgencyReportService> serviceFactory) {
        this.controller = new AgencyReportController(Objects.requireNonNull(serviceFactory, "serviceFactory"));
    }

    @Override
    public Parent view() {
        return controller.view();
    }

    @Override
    public ObservableBooleanValue busyProperty() {
        return controller.busyProperty();
    }

    @Override
    public void close() {
        controller.close();
    }
}
