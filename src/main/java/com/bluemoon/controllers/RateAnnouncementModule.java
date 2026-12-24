package com.bluemoon.controllers;

import com.bluemoon.models.Permission;
import com.bluemoon.services.AuthorizationService;
import com.bluemoon.services.FeeRateAnnouncementService;
import com.bluemoon.services.RateAnnouncementExportService;
import com.bluemoon.views.DashboardModule;
import com.bluemoon.views.ModuleRegistration;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/**
 * CR-024 / US-024 dashboard module wrapper for building-wide fee-rate announcements.
 * Ready for future App Shell registration via {@link #registration}; does not modify ProductionModules.
 */
public final class RateAnnouncementModule implements DashboardModule {
    public static final String MODULE_ID = "rateAnnouncements";
    public static final String MODULE_TITLE = "Thông báo thay đổi biểu phí";

    private final RateAnnouncementController controller;
    private final Parent view;

    /** Lazy registration ready for App Shell wiring after backend integration and authorization. */
    public static ModuleRegistration registration(FeeRateAnnouncementService service,
                                                  RateAnnouncementExportService exporter,
                                                  AuthorizationService authorization,
                                                  Clock clock) {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(exporter, "exporter");
        Objects.requireNonNull(authorization, "authorization");
        Objects.requireNonNull(clock, "clock");
        return new ModuleRegistration(MODULE_ID, MODULE_TITLE, Permission.RATE_ANNOUNCEMENT_VIEW,
                () -> open(service, exporter, authorization, clock));
    }

    public static RateAnnouncementModule open(FeeRateAnnouncementService service,
                                              RateAnnouncementExportService exporter,
                                              AuthorizationService authorization,
                                              Clock clock) {
        requireFx();
        var window = new AtomicReference<Parent>();
        var controller = new RateAnnouncementController(service, exporter, authorization, clock, () -> {
            Parent root = window.get();
            return root == null || root.getScene() == null ? null : root.getScene().getWindow();
        });
        var module = new RateAnnouncementModule(controller);
        window.set(module.view);
        return module;
    }

    RateAnnouncementModule(RateAnnouncementController controller) {
        requireFx();
        this.controller = Objects.requireNonNull(controller, "controller");
        try {
            this.view = RateAnnouncementController.load(controller);
        } catch (RuntimeException | Error failure) {
            controller.dispose();
            throw failure;
        }
    }

    @Override
    public Parent view() {
        return view;
    }

    @Override
    public ObservableBooleanValue busyProperty() {
        return controller.busyProperty();
    }

    @Override
    public void close() {
        requireFx();
        controller.dispose();
    }

    private static void requireFx() {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("Rate announcement lifecycle requires the JavaFX thread");
        }
    }
}
