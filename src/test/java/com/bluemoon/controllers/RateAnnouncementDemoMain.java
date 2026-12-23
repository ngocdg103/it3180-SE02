package com.bluemoon.controllers;

import com.bluemoon.models.ChargeMethod;
import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.FeeRateAnnouncementResult;
import com.bluemoon.services.FeeRateAnnouncementResult.Status;
import com.bluemoon.services.FeeRateAnnouncementService;
import com.bluemoon.services.RateAnnouncementExportService;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.SessionAuditTrail;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

/**
 * TEST/DEMO-only launcher for CR-024 / US-024 fee-rate announcements using synthetic mock data.
 * Allows switching between RESIDENT (read-only), ADMIN, and ACCOUNTANT perspectives without modifying ProductionModules.
 */
public final class RateAnnouncementDemoMain extends Application {
    static final Clock DEMO_CLOCK = Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC);

    private RateAnnouncementModule activeModule;
    private BorderPane root;

    static List<FeeRateAnnouncementView> syntheticFixtures() {
        return List.of(
                new FeeRateAnnouncementView(
                        101L, 501L, "PHI_QL", "Phí quản lý chung cư",
                        ChargeMethod.THEO_DIEN_TICH,
                        new BigDecimal("7000.00"), new BigDecimal("8000.00"),
                        LocalDate.of(2027, 1, 1),
                        "Điều chỉnh theo nghị quyết Hội nghị nhà chung cư 2026 (áp dụng từ kỳ 01/2027)",
                        Instant.parse("2026-12-20T02:30:00Z")),
                new FeeRateAnnouncementView(
                        102L, 502L, "PHI_DV", "Phí dịch vụ chung cư",
                        ChargeMethod.THEO_DIEN_TICH,
                        new BigDecimal("10000.00"), new BigDecimal("11000.50"),
                        LocalDate.of(2027, 1, 1),
                        "Cập nhật chi phí vận hành thang máy và an ninh năm 2027",
                        Instant.parse("2026-12-20T02:45:00Z")),
                new FeeRateAnnouncementView(
                        103L, 503L, "PHI_VS", "Phí vệ sinh môi trường",
                        ChargeMethod.THEO_NHAN_KHAU,
                        null, new BigDecimal("6000.00"),
                        LocalDate.of(2026, 12, 1),
                        "Đơn giá áp dụng lần đầu cho biểu phí năm 2026",
                        Instant.parse("2026-11-25T08:15:00Z")),
                new FeeRateAnnouncementView(
                        104L, 504L, "PHI_QL", "Phí quản lý chung cư",
                        ChargeMethod.THEO_DIEN_TICH,
                        new BigDecimal("6500.00"), new BigDecimal("7000.00"),
                        LocalDate.of(2026, 1, 1),
                        "Biểu phí năm 2026 theo thông báo BQT số 01/2026",
                        Instant.parse("2025-12-15T03:00:00Z"))
        );
    }

    static FeeRateAnnouncementService syntheticService() {
        List<FeeRateAnnouncementView> rows = syntheticFixtures();
        return new FeeRateAnnouncementService() {
            @Override
            public FeeRateAnnouncementResult<List<FeeRateAnnouncementView>> listAnnouncements() {
                return FeeRateAnnouncementResult.success(rows);
            }

            @Override
            public FeeRateAnnouncementResult<FeeRateAnnouncementView> getAnnouncement(long announcementId) {
                return rows.stream()
                        .filter(item -> item.announcementId() == announcementId)
                        .findFirst()
                        .map(FeeRateAnnouncementResult::success)
                        .orElseGet(() -> FeeRateAnnouncementResult.failure(Status.NOT_FOUND, "Không tìm thấy thông báo."));
            }
        };
    }

    @Override
    public void start(Stage stage) {
        root = new BorderPane();
        var roleBox = new ComboBox<Role>();
        roleBox.getItems().setAll(Role.RESIDENT, Role.ADMIN, Role.ACCOUNTANT);
        roleBox.setValue(Role.RESIDENT);
        roleBox.valueProperty().addListener((obs, oldRole, nextRole) -> mountForRole(nextRole));

        var banner = new HBox(12,
                new Label("[TEST/DEMO SYNTHETIC ONLY] Xem với vai trò:"),
                roleBox);
        banner.setPadding(new Insets(8, 16, 8, 16));
        banner.setStyle("-fx-background-color: #fff6e0; -fx-border-color: #e6c27a; -fx-border-width: 0 0 1 0;");
        root.setTop(banner);

        mountForRole(Role.RESIDENT);
        stage.setTitle("BlueMoon — Demo Thông báo thay đổi biểu phí (US-024 / CR-024)");
        stage.setScene(new Scene(root, 1180, 740));
        stage.show();
    }

    private void mountForRole(Role role) {
        if (activeModule != null) {
            activeModule.close();
            activeModule = null;
        }
        FeeCategorySessionFixture.use(role);
        var auth = new RoleBasedAuthorizationService(null);
        var exporter = new RateAnnouncementExportService(auth, entry -> { }, new SessionAuditTrail(), DEMO_CLOCK);
        activeModule = RateAnnouncementModule.open(syntheticService(), exporter, auth, DEMO_CLOCK);
        root.setCenter(activeModule.view());
    }

    @Override
    public void stop() {
        if (activeModule != null) {
            activeModule.close();
            activeModule = null;
        }
        FeeCategorySessionFixture.use(null);
    }

    public static void main(String[] args) {
        launch(args);
    }
}
