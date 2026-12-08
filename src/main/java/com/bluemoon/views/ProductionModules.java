package com.bluemoon.views;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.controllers.FeeCategoryModule;
import com.bluemoon.controllers.FeeRateModule;
import com.bluemoon.controllers.BillingModule;
import com.bluemoon.controllers.NoticeModule;
import com.bluemoon.controllers.ReceiptModule;
import com.bluemoon.controllers.DebtModule;
import com.bluemoon.dao.BillingDAO;
import com.bluemoon.dao.HouseholdDAO;
import com.bluemoon.models.Permission;
import com.bluemoon.services.HouseholdServiceImpl;
import java.util.List;

/** Composition only: existing services/DAOs; constructors perform no JDBC or configuration I/O. */
public final class ProductionModules {
    private ProductionModules() { }
    public static List<ModuleRegistration> create(DatabaseConnection connections) {
        // US-019: every writer DAO gets the session audit trail (audit row in the same transaction).
        var audit = new com.bluemoon.services.SessionAuditTrail();
        return List.of(
            new ModuleRegistration("households", "Hộ gia đình / Căn hộ", Permission.HOUSEHOLD_VIEW,
                () -> new HouseholdNavigator(new HouseholdServiceImpl(new HouseholdDAO(connections, audit),
                    new BillingDAO(connections)),
                    new com.bluemoon.services.ResidentServiceImpl(new com.bluemoon.dao.ResidentDAO(connections, audit),
                        new HouseholdDAO(connections),new com.bluemoon.services.RoleBasedAuthorizationService(null)),
                    new com.bluemoon.services.ResidentSearchServiceImpl(new com.bluemoon.dao.ResidentDAO(connections),
                        new com.bluemoon.services.RoleBasedAuthorizationService(null)),
                    new com.bluemoon.services.BillingServiceImpl(new BillingDAO(connections, audit),
                        new com.bluemoon.services.RoleBasedAuthorizationService(null),java.time.Clock.systemUTC()))),
            new ModuleRegistration("feeCategories", "Danh mục khoản thu", Permission.FEE_CATEGORY_VIEW,
                () -> FeeCategoryModule.open(connections)),
            FeeRateModule.registration(connections),
            BillingModule.registration(connections),
            NoticeModule.registration(connections),
            new ModuleRegistration("receipts", "Ghi nhận thanh toán / Phiếu thu", Permission.PAYMENT_HISTORY_VIEW_ALL,
                () -> ReceiptModule.open(connections)),
            com.bluemoon.controllers.AuditLogModule.registration(connections),
            new ModuleRegistration("debt", "Báo cáo công nợ", Permission.DEBT_REPORT_VIEW,
                () -> DebtModule.open(connections)));
    }
}
