package com.bluemoon.controllers;

import com.bluemoon.services.VehicleService;
import com.bluemoon.views.DashboardModule;
import java.util.Objects;
import java.util.function.Supplier;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/**
 * US-022 DashboardModule wrapper for {@link VehicleController}.
 *
 * <p>Not registered in {@code ProductionModules} until integrated service/DAO acceptance is
 * complete.
 */
public final class VehicleModule implements DashboardModule {
    private final VehicleController controller;

    private VehicleModule(VehicleController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    public static VehicleModule open(Supplier<VehicleService> serviceFactory) {
        return new VehicleModule(new VehicleController(serviceFactory));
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
