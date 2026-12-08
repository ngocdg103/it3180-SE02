package com.bluemoon.controllers;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.Permission;
import com.bluemoon.services.*;
import com.bluemoon.views.*;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Parent;

/** US-019 read-only UI, WBS 2.3.2.2.2. No backup/restore UI. */
public final class AuditLogModule implements DashboardModule {
    private final AuditLogController controller;
    private AuditLogModule(DatabaseConnection db) {
        var auth=new RoleBasedAuthorizationService(null);
        controller=new AuditLogController(new AuditServiceImpl(new AuditLogDAO(db),auth),auth);
    }
    public static ModuleRegistration registration(DatabaseConnection db) {
        return new ModuleRegistration("auditLogs","Nhật ký hoạt động",Permission.AUDIT_LOG_VIEW,()->new AuditLogModule(db));
    }
    public Parent view() {return controller.view();}
    public ObservableBooleanValue busyProperty() {return controller.busyProperty();}
    public void close() {controller.dispose();}
}
