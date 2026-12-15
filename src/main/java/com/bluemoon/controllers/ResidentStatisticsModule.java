package com.bluemoon.controllers;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.Account;
import com.bluemoon.models.Permission;
import com.bluemoon.services.AuthorizationService;
import com.bluemoon.services.ResidentStatisticsService;
import com.bluemoon.services.ResidentStatisticsServiceImpl;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.SessionContext;
import com.bluemoon.views.DashboardModule;
import com.bluemoon.views.ModuleRegistration;
import com.bluemoon.views.ResidentStatisticsGateway;
import javafx.application.Platform;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;
import java.util.Objects;
import java.util.Optional;

/**
 * US-015 (WBS 2.4.1.2.3): DashboardModule host adapter for {@link ResidentStatisticsController}.
 *
 * <p>Enforces {@link Permission#RESIDENT_PROFILE_VIEW} on open and binds view lifetime to the
 * active session so logout or session replacement immediately closes the controller, cancels
 * in-flight worker tasks, and clears displayed resident data. Not registered in
 * {@code ProductionModules} until Lead/PO acceptance approves production navigation.
 */
public final class ResidentStatisticsModule implements DashboardModule {
    public static final String MODULE_ID = "residentStatistics";
    public static final String MODULE_TITLE = "Thống kê cư dân";

    private final ResidentStatisticsController controller;
    private final AuthorizationService authorization;
    private final Account boundAccount;
    private final long boundSessionId;
    private AutoCloseable sessionSubscription;
    private volatile boolean closed;

    public static ResidentStatisticsService createService(DatabaseConnection connections) {
        return ResidentStatisticsServiceImpl.create(connections);
    }

    public static ResidentStatisticsModule open(DatabaseConnection connections) {
        return new ResidentStatisticsModule(
                createService(connections),
                new RoleBasedAuthorizationService(null));
    }

    /** Ready for host registration once Lead/PO approve enabling production navigation. */
    public static ModuleRegistration registration(DatabaseConnection connections) {
        Objects.requireNonNull(connections, "connections");
        return new ModuleRegistration(
                MODULE_ID,
                MODULE_TITLE,
                Permission.RESIDENT_PROFILE_VIEW,
                () -> open(connections));
    }

    public ResidentStatisticsModule(ResidentStatisticsGateway gateway, AuthorizationService authorization) {
        if (!Platform.isFxApplicationThread()) {
            throw new IllegalStateException("FX thread required");
        }
        Objects.requireNonNull(gateway, "gateway");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.authorization.requirePermission(Permission.RESIDENT_PROFILE_VIEW);
        this.boundAccount = SessionContext.getCurrentUser().orElse(null);
        this.boundSessionId = boundAccount == null ? -1L : SessionContext.sessionIdFor(boundAccount);
        this.controller = new ResidentStatisticsController(gateway);
        this.sessionSubscription = SessionContext.addListener(this::onSessionChanged);
    }

    @Override
    public Parent view() {
        return controller.view();
    }

    @Override
    public ObservableBooleanValue busyProperty() {
        return controller.busyProperty();
    }

    boolean isClosed() {
        return closed;
    }

    private void onSessionChanged(Optional<Account> updated) {
        if (closed) {
            return;
        }
        if (isSessionStillValid(updated)) {
            return;
        }
        if (Platform.isFxApplicationThread()) {
            close();
        } else {
            Platform.runLater(this::close);
        }
    }

    private boolean isSessionStillValid(Optional<Account> updated) {
        if (!authorization.canAccess(Permission.RESIDENT_PROFILE_VIEW)) {
            return false;
        }
        if (boundAccount == null) {
            return true;
        }
        if (updated.isEmpty()) {
            return false;
        }
        Account live = updated.get();
        long liveSessionId = SessionContext.sessionIdFor(live);
        return boundSessionId > 0L
                && boundSessionId == liveSessionId
                && boundAccount.userId() == live.userId()
                && boundAccount.username().equals(live.username())
                && boundAccount.role() == live.role();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        AutoCloseable subscription = sessionSubscription;
        sessionSubscription = null;
        if (subscription != null) {
            try {
                subscription.close();
            } catch (Exception ignored) {
                // Unsubscribe best-effort on teardown.
            }
        }
        if (Platform.isFxApplicationThread()) {
            controller.close();
        } else {
            Platform.runLater(controller::close);
        }
    }
}
