package com.bluemoon.controllers;

import com.bluemoon.services.UtilityService;
import com.bluemoon.views.DashboardModule;
import java.util.Objects;
import java.util.function.Supplier;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/**
 * US-023 DashboardModule wrapper for {@link UtilityController}.
 *
 * <p>Not registered in {@code ProductionModules} until integrated service/DAO acceptance and
 * explicit Lead approval are complete.
 */
public final class UtilityModule implements DashboardModule {
    private final UtilityController controller;

    private UtilityModule(UtilityController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    public static UtilityModule open(Supplier<UtilityService> serviceFactory) {
        return new UtilityModule(new UtilityController(serviceFactory));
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
