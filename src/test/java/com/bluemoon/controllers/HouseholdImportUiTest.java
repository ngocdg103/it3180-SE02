package com.bluemoon.controllers;

import com.bluemoon.models.Apartment;
import com.bluemoon.models.ApartmentStatus;
import com.bluemoon.models.Household;
import com.bluemoon.models.HouseholdForm;
import com.bluemoon.models.HouseholdProfile;
import com.bluemoon.models.HouseholdUpdateForm;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.HouseholdImportResult;
import com.bluemoon.services.HouseholdImportRowError;
import com.bluemoon.services.HouseholdResult;
import com.bluemoon.services.HouseholdService;
import com.bluemoon.services.MockHouseholdImportService;
import com.bluemoon.views.HouseholdNavigator;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Focused UI/controller tests for Task 22239 household Excel bulk import:
 * authorization, cancellation, template download, background Task loading state,
 * success refresh, row-level validation errors, error sanitization and snapshots.
 */
@SuppressWarnings("unchecked")
class HouseholdImportUiTest {
    private static final HouseholdProfile PROFILE_1 = new HouseholdProfile(
            new Apartment("P1204", 12, new BigDecimal("85.00"), ApartmentStatus.DANG_O),
            new Household("HK-1204", "P1204", LocalDate.of(2024, 3, 15)));
    private static final HouseholdProfile PROFILE_2 = new HouseholdProfile(
            new Apartment("P1205", 12, new BigDecimal("92.50"), ApartmentStatus.CAN_HO_TRONG),
            new Household("HK-1205", "P1205", LocalDate.of(2025, 1, 10)));

    private Stage stage;
    private HouseholdNavigator navigator;
    private FakeHouseholdService householdService;
    private MockHouseholdImportService importService;
    private HouseholdImportController controller;
    private AtomicReference<Optional<Path>> openChoice;
    private AtomicReference<Optional<Path>> saveChoice;
    private AtomicBoolean confirmChoice;
    private AtomicBoolean windowClosed;
    private AtomicReference<String> closedNotice;

    @BeforeAll
    static void startToolkit() throws Exception {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                ready.complete(null);
            });
        } catch (IllegalStateException alreadyStarted) {
            ready.complete(null);
        }
        ready.get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (importService != null) {
            importService.release.countDown();
        }
        fx(() -> {
            if (controller != null) {
                controller.deactivate();
                controller = null;
            }
            if (navigator != null) {
                navigator.dispose();
                navigator = null;
            }
            if (stage != null) {
                stage.close();
                stage = null;
            }
        });
        FeeCategorySessionFixture.use(null);
    }

    private void fx(Runnable action) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable error) {
                done.completeExceptionally(error);
            }
        });
        done.get(10, TimeUnit.SECONDS);
    }

    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            boolean[] ok = {false};
            fx(() -> ok[0] = condition.getAsBoolean());
            if (ok[0]) {
                return;
            }
            Thread.sleep(10);
        }
        fail("Timed out waiting for UI state");
    }

    private <T> T lookup(String id, Class<T> type) {
        return type.cast(stage.getScene().lookup("#" + id));
    }

    private void setupNavigator(Role role) throws Exception {
        FeeCategorySessionFixture.use(role);
        householdService = new FakeHouseholdService();
        importService = new MockHouseholdImportService();
        fx(() -> {
            stage = new Stage();
            navigator = new HouseholdNavigator(householdService, root -> stage.setScene(new Scene(root, 1000, 760)));
            navigator.setImportService(importService);
        });
    }

    private void openDialog(Role role) throws Exception {
        setupNavigator(role);
        openChoice = new AtomicReference<>(Optional.of(Path.of("households.xlsx")));
        saveChoice = new AtomicReference<>(Optional.of(Path.of("template.xlsx")));
        confirmChoice = new AtomicBoolean(true);
        windowClosed = new AtomicBoolean(false);
        closedNotice = new AtomicReference<>();
        fx(() -> {
            controller = new HouseholdImportController(
                    importService,
                    navigator,
                    closedNotice::set,
                    openChoice::get,
                    saveChoice::get,
                    path -> confirmChoice.get(),
                    () -> windowClosed.set(true)
            );
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/com/bluemoon/views/HouseholdImportDialogView.fxml"));
            loader.setControllerFactory(type -> controller);
            try {
                Parent root = loader.load();
                stage.setScene(new Scene(root, 760, 540));
                stage.show();
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
    }

    private void settled() throws Exception {
        await(() -> !lookup("progress", ProgressIndicator.class).isVisible());
    }

    private void pulse() throws Exception {
        CompletableFuture<Void> rendered = new CompletableFuture<>();
        fx(() -> new javafx.animation.AnimationTimer() {
            int frames;
            @Override public void handle(long now) {
                if (++frames >= 3) {
                    stop();
                    rendered.complete(null);
                }
            }
        }.start());
        rendered.get(10, TimeUnit.SECONDS);
    }

    private void snapshot(String name) {
        if (!Boolean.getBoolean("bluemoon.ui.snapshots")) {
            return;
        }
        Parent root = stage.getScene().getRoot();
        root.applyCss();
        root.layout();
        var image = stage.getScene().snapshot(null);
        var bitmap = new BufferedImage((int) image.getWidth(), (int) image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth(); x++) {
                bitmap.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            }
        }
        try {
            Path output = Path.of("target", "ui-previews", name + ".png");
            Files.createDirectories(output.getParent());
            ImageIO.write(bitmap, "png", output.toFile());
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @Test
    void importButtonIsVisibleOnlyToAdmin() throws Exception {
        setupNavigator(Role.ADMIN);
        fx(() -> {
            navigator.showList();
            stage.show();
        });
        settled();
        fx(() -> {
            Button btn = lookup("importButton", Button.class);
            assertNotNull(btn);
            assertTrue(btn.isVisible());
            assertTrue(btn.isManaged());
            assertFalse(btn.isDisabled());
        });
        pulse();
        fx(() -> snapshot("household-list-admin-import"));

        for (Role nonAdmin : List.of(Role.ACCOUNTANT, Role.RESIDENT)) {
            fx(() -> {
                navigator.dispose();
                stage.close();
            });
            setupNavigator(nonAdmin);
            fx(() -> {
                navigator.showList();
                stage.show();
            });
            settled();
            fx(() -> {
                Button btn = lookup("importButton", Button.class);
                assertFalse(btn.isVisible(), nonAdmin + " must not see import button");
                assertFalse(btn.isManaged(), nonAdmin + " must not reserve layout for import button");
                assertTrue(btn.isDisabled(), nonAdmin + " import button must be disabled");
            });
        }
    }

    @Test
    void nonAdminCannotUseImportDialogOrService() throws Exception {
        openDialog(Role.ACCOUNTANT);
        fx(() -> {
            assertTrue(lookup("templateButton", Button.class).isDisabled());
            assertTrue(lookup("chooseFileButton", Button.class).isDisabled());
            assertTrue(lookup("message", Label.class).getText().contains("không có quyền"));
        });
        assertEquals(0, importService.importCalls.get());
        assertEquals(0, importService.templateCalls.get());
    }

    @Test
    void serviceAccessDeniedClearsDataAndDisablesActions() throws Exception {
        openDialog(Role.ADMIN);
        importService.deny = true;
        fx(() -> lookup("chooseFileButton", Button.class).fire());
        settled();
        fx(() -> {
            assertTrue(lookup("message", Label.class).getText().contains("không có quyền"));
            assertTrue(lookup("templateButton", Button.class).isDisabled());
            assertTrue(lookup("chooseFileButton", Button.class).isDisabled());
            assertEquals("Chưa chọn tệp", lookup("selectedFileLabel", Label.class).getText());
            assertTrue(lookup("errorsTable", TableView.class).getItems().isEmpty());
        });
    }

    @Test
    void cancellingFileChooserAndConfirmationDoesNotCallBackend() throws Exception {
        openDialog(Role.ADMIN);
        openChoice.set(Optional.empty());
        fx(() -> lookup("chooseFileButton", Button.class).fire());
        fx(() -> assertEquals("Đã hủy chọn tệp Excel.", lookup("message", Label.class).getText()));
        assertEquals(0, importService.importCalls.get());

        openChoice.set(Optional.of(Path.of("sample.xlsx")));
        confirmChoice.set(false);
        fx(() -> lookup("chooseFileButton", Button.class).fire());
        fx(() -> {
            assertEquals("sample.xlsx", lookup("selectedFileLabel", Label.class).getText());
            assertEquals("Đã hủy nhập dữ liệu từ tệp đã chọn.", lookup("message", Label.class).getText());
        });
        assertEquals(0, importService.importCalls.get());
    }

    @Test
    void templateDownloadSupportsCancelAndBackgroundSuccess() throws Exception {
        openDialog(Role.ADMIN);
        saveChoice.set(Optional.empty());
        fx(() -> lookup("templateButton", Button.class).fire());
        fx(() -> assertEquals("Đã hủy tải tệp mẫu.", lookup("message", Label.class).getText()));
        assertEquals(0, importService.templateCalls.get());

        saveChoice.set(Optional.of(Path.of("bluemoon-template.xlsx")));
        fx(() -> lookup("templateButton", Button.class).fire());
        settled();
        assertEquals(1, importService.templateCalls.get());
        assertFalse(importService.calledOnFxThread);
        assertEquals(Path.of("bluemoon-template.xlsx"), importService.lastTemplatePath);
        fx(() -> assertEquals("Đã lưu tệp mẫu Excel thành công.", lookup("message", Label.class).getText()));
    }

    @Test
    void successShowsLoadingStateRunsOffFxAndSignalsRefreshOnClose() throws Exception {
        openDialog(Role.ADMIN);
        pulse();
        fx(() -> snapshot("household-import-idle"));

        importService.block = true;
        importService.importResult = HouseholdImportResult.success("Nhập thành công 25 hồ sơ hộ gia đình.", 25, 25);
        fx(() -> {
            lookup("chooseFileButton", Button.class).fire();
            lookup("chooseFileButton", Button.class).fire();
        });
        assertTrue(importService.entered.await(5, TimeUnit.SECONDS));
        fx(() -> {
            assertTrue(lookup("progress", ProgressIndicator.class).isVisible());
            assertTrue(lookup("templateButton", Button.class).isDisabled());
            assertTrue(lookup("chooseFileButton", Button.class).isDisabled());
            assertTrue(lookup("closeButton", Button.class).isDisabled());
            assertTrue(navigator.busyProperty().get());
        });
        assertEquals(1, importService.importCalls.get());
        assertFalse(importService.calledOnFxThread);

        importService.release.countDown();
        settled();
        fx(() -> {
            assertEquals("25", lookup("totalRowsLabel", Label.class).getText());
            assertEquals("25", lookup("importedCountLabel", Label.class).getText());
            assertEquals("0", lookup("failedCountLabel", Label.class).getText());
            assertEquals("Nhập thành công 25 hồ sơ hộ gia đình.", lookup("message", Label.class).getText());
            assertTrue(lookup("errorsTable", TableView.class).getItems().isEmpty());
            assertFalse(lookup("closeButton", Button.class).isDisabled());
        });
        pulse();
        fx(() -> snapshot("household-import-success"));

        fx(() -> lookup("closeButton", Button.class).fire());
        assertTrue(windowClosed.get());
        assertEquals("Nhập thành công 25 hồ sơ hộ gia đình.", closedNotice.get());
    }

    @Test
    void validationFailureDisplaysRowErrorsAndDoesNotRefreshWhenZeroImported() throws Exception {
        openDialog(Role.ADMIN);
        importService.importResult = HouseholdImportResult.validationError(
                "Tệp Excel có 3 lỗi dữ liệu. Không có hộ gia đình nào được lưu.",
                5,
                0,
                3,
                List.of(
                        new HouseholdImportRowError(2, "so_can_ho", "P1204", "Số căn hộ đã tồn tại trong hệ thống."),
                        new HouseholdImportRowError(4, "dien_tich", "-15", "Diện tích phải lớn hơn 0."),
                        new HouseholdImportRowError(5, "ngay_nhan_nha", "32/13/2026", "Ngày nhận nhà không hợp lệ.")
                )
        );
        fx(() -> lookup("chooseFileButton", Button.class).fire());
        settled();
        fx(() -> {
            assertEquals("5", lookup("totalRowsLabel", Label.class).getText());
            assertEquals("0", lookup("importedCountLabel", Label.class).getText());
            assertEquals("3", lookup("failedCountLabel", Label.class).getText());
            TableView<HouseholdImportRowError> table = lookup("errorsTable", TableView.class);
            assertEquals(3, table.getItems().size());
            assertEquals(2, table.getItems().get(0).rowNumber());
            assertEquals("dien_tich", table.getItems().get(1).column());
        });
        pulse();
        fx(() -> snapshot("household-import-validation-errors"));

        fx(() -> lookup("closeButton", Button.class).fire());
        assertTrue(windowClosed.get());
        assertNull(closedNotice.get());
    }

    @Test
    void unexpectedExceptionIsSanitizedAndRestoresControls() throws Exception {
        openDialog(Role.ADMIN);
        importService.crash = true;
        fx(() -> lookup("chooseFileButton", Button.class).fire());
        settled();
        fx(() -> {
            assertEquals("Lỗi hệ thống, vui lòng thử lại sau.", lookup("message", Label.class).getText());
            assertFalse(lookup("templateButton", Button.class).isDisabled());
            assertFalse(lookup("chooseFileButton", Button.class).isDisabled());
            assertFalse(lookup("closeButton", Button.class).isDisabled());
        });
    }

    private static final class FakeHouseholdService implements HouseholdService {
        final AtomicInteger lists = new AtomicInteger();

        @Override
        public HouseholdResult<List<HouseholdProfile>> listHouseholds(ApartmentStatus filter) {
            lists.incrementAndGet();
            return HouseholdResult.success("OK", List.of(PROFILE_1, PROFILE_2));
        }

        @Override
        public HouseholdResult<HouseholdProfile> createHousehold(HouseholdForm form) {
            throw new UnsupportedOperationException();
        }

        @Override
        public HouseholdResult<HouseholdProfile> updateHousehold(String maHo, HouseholdUpdateForm form, boolean confirmAreaChange) {
            throw new UnsupportedOperationException();
        }

        @Override
        public HouseholdResult<HouseholdProfile> getHouseholdById(String maHo) {
            return HouseholdResult.success("OK", PROFILE_1);
        }

        @Override
        public HouseholdResult<HouseholdProfile> getHouseholdByApartment(String soCanHo) {
            return HouseholdResult.success("OK", PROFILE_1);
        }
    }
}
