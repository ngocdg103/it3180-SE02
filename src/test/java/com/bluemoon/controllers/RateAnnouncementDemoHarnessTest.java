package com.bluemoon.controllers;

import static org.junit.jupiter.api.Assertions.*;

import com.bluemoon.models.FeeRateAnnouncementView;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.RateAnnouncementExportService;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.SessionAuditTrail;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * TEST/DEMO harness that renders the real CR-024 / US-024 JavaFX module with synthetic announcements
 * and captures the four demonstration screenshots (without javafx-swing).
 */
class RateAnnouncementDemoHarnessTest {
    private RateAnnouncementModule module;

    @BeforeAll
    static void toolkit() throws Exception {
        var ready = new CompletableFuture<Void>();
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                ready.complete(null);
            });
        } catch (IllegalStateException started) {
            ready.complete(null);
        }
        ready.get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void cleanup() throws Exception {
        if (module != null) {
            fx(() -> {
                module.close();
                return null;
            });
            module = null;
        }
        FeeCategorySessionFixture.use(null);
    }

    @Test
    void capturesFourSyntheticDemoScreenshots(@TempDir Path tempDir) throws Exception {
        String configured = System.getProperty("bluemoon.demo.screenshots");
        Path outDir = (configured == null || configured.isBlank()) ? tempDir : Path.of(configured);
        Files.createDirectories(outDir);

        // 1. Staff view (ADMIN)
        open(Role.ADMIN);
        waitIdle();
        Path staffShot = outDir.resolve("01-staff-announcement-view.png");
        capture(module.view(), staffShot);

        // 4. Staff printable HTML preview
        fx(() -> {
            ((Button) module.view().lookup("#previewHtmlButton")).fire();
            return null;
        });
        until(() -> ((VBox) module.view().lookup("#previewSection")).isVisible());
        Path previewShot = outDir.resolve("04-staff-printable-html-preview.png");
        capture(module.view(), previewShot);

        // 2. Resident read-only list with initial rate (oldRate == null -> "Áp dụng lần đầu") selected
        fx(() -> {
            module.close();
            module = null;
            return null;
        });
        open(Role.RESIDENT);
        waitIdle();
        fx(() -> {
            @SuppressWarnings("unchecked")
            TableView<FeeRateAnnouncementView> table =
                    (TableView<FeeRateAnnouncementView>) module.view().lookup("#announcementTable");
            table.getSelectionModel().select(2);
            return null;
        });
        until(() -> ((Label) module.view().lookup("#detailOldRate")).getText().contains("Chưa có"));
        Path residentShot = outDir.resolve("02-resident-readonly-list.png");
        capture(module.view(), residentShot);

        // 3. Detail view highlighting old rate, new rate, delta, future effective date, and reason
        fx(() -> {
            @SuppressWarnings("unchecked")
            TableView<FeeRateAnnouncementView> table =
                    (TableView<FeeRateAnnouncementView>) module.view().lookup("#announcementTable");
            table.getSelectionModel().select(0);
            return null;
        });
        until(() -> ((Label) module.view().lookup("#detailOldRate")).getText().contains("7.000"));
        Path detailShot = outDir.resolve("03-announcement-detail-old-new-effective.png");
        capture(module.view(), detailShot);

        for (Path shot : new Path[]{staffShot, residentShot, detailShot, previewShot}) {
            assertTrue(Files.exists(shot), "Missing screenshot: " + shot);
            assertTrue(Files.size(shot) > 5_000L, "Screenshot unexpectedly small: " + shot);
        }
    }

    private void open(Role role) throws Exception {
        FeeCategorySessionFixture.use(role);
        var auth = new RoleBasedAuthorizationService(null);
        var exporter = new RateAnnouncementExportService(
                auth, entry -> { }, new SessionAuditTrail(), RateAnnouncementDemoMain.DEMO_CLOCK);
        module = fx(() -> {
            RateAnnouncementModule opened = RateAnnouncementModule.open(
                    RateAnnouncementDemoMain.syntheticService(), exporter, auth, RateAnnouncementDemoMain.DEMO_CLOCK);
            new Scene(opened.view(), 1200, 720);
            opened.view().applyCss();
            opened.view().layout();
            return opened;
        });
    }

    private void capture(Parent root, Path target) throws Exception {
        WritableImage image = fx(() -> {
            root.applyCss();
            root.layout();
            return root.snapshot(new SnapshotParameters(), null);
        });
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        assertTrue(width >= 800 && height >= 500, "Unexpected snapshot size: " + width + "x" + height);
        PixelReader reader = image.getPixelReader();
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffered.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        ImageIO.write(buffered, "png", target.toFile());
    }

    private void waitIdle() throws Exception {
        until(() -> !module.busyProperty().get());
    }

    private void until(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (fx(condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(10);
        }
        fail("Timed out waiting for demo UI condition");
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        var done = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                done.complete(action.call());
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
        return done.get(10, TimeUnit.SECONDS);
    }
}
