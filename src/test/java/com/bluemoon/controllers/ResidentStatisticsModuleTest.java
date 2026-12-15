package com.bluemoon.controllers;

import com.bluemoon.models.Account;
import com.bluemoon.models.Gender;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import com.bluemoon.services.AccessDeniedException;
import com.bluemoon.services.AuthResult;
import com.bluemoon.services.AuthenticationService;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.SessionContext;
import com.bluemoon.views.ModuleRegistration;
import com.bluemoon.views.ResidentStatisticsGateway;
import com.bluemoon.views.ResidentStatisticsGateway.Outcome;
import com.bluemoon.views.ResidentStatisticsGateway.Result;
import com.bluemoon.views.ResidentStatisticsGateway.Row;
import com.bluemoon.views.ResidentStatisticsGateway.Snapshot;
import com.bluemoon.views.ResidentStatisticsGateway.Status;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** UI/Module lifecycle and Dashboard session-guard integration tests for US-015 (WBS 2.4.1.2.3). */
class ResidentStatisticsModuleTest {
    private static final Row SAMPLE_ROW = new Row(
            1L, "Nguyễn Văn A", Gender.NAM, "HK-01", "P0101", 1, Status.THUONG_TRU);

    @BeforeAll
    static void startFx() throws Exception {
        var started = new CompletableFuture<Void>();
        try {
            Platform.startup(() -> { Platform.setImplicitExit(false); started.complete(null); });
        } catch (IllegalStateException running) {
            started.complete(null);
        }
        started.get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void cleanup() {
        FeeCategorySessionFixture.use(null);
    }

    @Test
    void openRequiresFxThreadAndStaffPermissionWithoutCallingGateway() throws Exception {
        var calls = new AtomicInteger();
        ResidentStatisticsGateway gateway = filter -> {
            calls.incrementAndGet();
            return new Result(Outcome.SUCCESS, new Snapshot(List.of()));
        };
        var auth = new RoleBasedAuthorizationService(null);

        FeeCategorySessionFixture.use(Role.ADMIN);
        assertThrows(IllegalStateException.class, () -> new ResidentStatisticsModule(gateway, auth));

        FeeCategorySessionFixture.use(null);
        fx(() -> assertThrows(AccessDeniedException.class, () -> new ResidentStatisticsModule(gateway, auth)));

        FeeCategorySessionFixture.use(Role.RESIDENT);
        fx(() -> assertThrows(AccessDeniedException.class, () -> new ResidentStatisticsModule(gateway, auth)));
        assertEquals(0, calls.get());
    }

    @Test
    void logoutAndSessionReplacementAutoCloseModuleAndDiscardInFlightResult() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var moduleRef = new AtomicReference<ResidentStatisticsModule>();
        try {
            fx(() -> {
                var module = new ResidentStatisticsModule(filter -> {
                    entered.countDown();
                    try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    return new Result(Outcome.SUCCESS, new Snapshot(List.of(SAMPLE_ROW)));
                }, new RoleBasedAuthorizationService(null));
                moduleRef.set(module);
                new Scene(module.view(), 1000, 650);
                ((Button) module.view().lookup("#statisticsRefresh")).fire();
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            // Logout while request is in flight: module auto-closes on FX thread.
            FeeCategorySessionFixture.use(null);
            waitUntil(() -> moduleRef.get().isClosed());
            release.countDown();
            waitUntil(() -> !busy(moduleRef.get()));
            fx(() -> {
                assertTrue(moduleRef.get().view().isDisabled());
                assertEquals("Số cư dân: —", ((Label) moduleRef.get().view().lookup("#statisticsCount")).getText());
                assertTrue(((TableView<?>) moduleRef.get().view().lookup("#statisticsTable")).getItems().isEmpty());
            });
        } finally {
            release.countDown();
            if (moduleRef.get() != null) {
                fx(() -> moduleRef.get().close());
            }
        }

        // Session replacement (ADMIN -> ACCOUNTANT) also closes the previous session's module.
        FeeCategorySessionFixture.use(Role.ADMIN);
        var module2Ref = new AtomicReference<ResidentStatisticsModule>();
        try {
            fx(() -> {
                var module = new ResidentStatisticsModule(
                        filter -> new Result(Outcome.SUCCESS, new Snapshot(List.of(SAMPLE_ROW))),
                        new RoleBasedAuthorizationService(null));
                module2Ref.set(module);
                new Scene(module.view(), 1000, 650);
                ((Button) module.view().lookup("#statisticsRefresh")).fire();
            });
            waitUntil(() -> !busy(module2Ref.get()));
            fx(() -> assertEquals("Số cư dân: 1", ((Label) module2Ref.get().view().lookup("#statisticsCount")).getText()));

            FeeCategorySessionFixture.use(Role.ACCOUNTANT);
            waitUntil(() -> module2Ref.get().isClosed());
            fx(() -> {
                assertTrue(module2Ref.get().view().isDisabled());
                assertEquals("Số cư dân: —", ((Label) module2Ref.get().view().lookup("#statisticsCount")).getText());
                assertTrue(((TableView<?>) module2Ref.get().view().lookup("#statisticsTable")).getItems().isEmpty());
            });
        } finally {
            if (module2Ref.get() != null) {
                fx(() -> module2Ref.get().close());
            }
        }
    }

    @Test
    void dashboardHostEnforcesRbacNavigationAndLogoutLifecycle() throws Exception {
        var calls = new AtomicInteger();
        var opened = new AtomicReference<ResidentStatisticsModule>();
        var authz = new RoleBasedAuthorizationService(null);
        ResidentStatisticsGateway gateway = filter -> {
            calls.incrementAndGet();
            return new Result(Outcome.SUCCESS, new Snapshot(List.of(SAMPLE_ROW)));
        };
        var registration = new ModuleRegistration(
                ResidentStatisticsModule.MODULE_ID,
                ResidentStatisticsModule.MODULE_TITLE,
                Permission.RESIDENT_PROFILE_VIEW,
                () -> {
                    var module = new ResidentStatisticsModule(gateway, authz);
                    opened.set(module);
                    return module;
                });

        // 1) RESIDENT cannot see button and direct openModule is denied.
        FeeCategorySessionFixture.use(Role.RESIDENT);
        Account resident = SessionContext.getCurrentUser().orElseThrow();
        var resDash = loadDashboard(resident, authz, List.of(registration), new AtomicInteger());
        try {
            fx(() -> {
                Button btn = (Button) resDash.root.lookup("#" + ResidentStatisticsModule.MODULE_ID + "Button");
                assertNotNull(btn);
                assertFalse(btn.isVisible());
                resDash.controller.openModule(ResidentStatisticsModule.MODULE_ID);
                assertNull(opened.get());
            });
            assertEquals(0, calls.get());
        } finally {
            fx(resDash.controller::close);
        }

        // 2) ACCOUNTANT opens module, loads snapshot, navigates home (closes module), re-opens, then logs out (closes module).
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        Account accountant = SessionContext.getCurrentUser().orElseThrow();
        var logouts = new AtomicInteger();
        var accDash = loadDashboard(accountant, authz, List.of(registration), logouts);
        try {
            fx(() -> {
                Button btn = (Button) accDash.root.lookup("#" + ResidentStatisticsModule.MODULE_ID + "Button");
                assertTrue(btn.isVisible());
                btn.fire();
                assertNotNull(opened.get());
                assertFalse(opened.get().isClosed());
                ((Button) opened.get().view().lookup("#statisticsRefresh")).fire();
            });
            waitUntil(() -> !busy(opened.get()));
            fx(() -> {
                assertEquals("Số cư dân: 1", ((Label) opened.get().view().lookup("#statisticsCount")).getText());
                ((Button) accDash.root.lookup("#homeButton")).fire();
                assertTrue(opened.get().isClosed());
            });

            // Re-open and logout via Dashboard logout button.
            fx(() -> {
                accDash.controller.openModule(ResidentStatisticsModule.MODULE_ID);
                assertFalse(opened.get().isClosed());
                ((Button) accDash.root.lookup("#logoutButton")).fire();
                assertTrue(opened.get().isClosed());
                assertEquals(1, logouts.get());
                assertTrue(SessionContext.getCurrentUser().isEmpty());
            });
        } finally {
            fx(accDash.controller::close);
        }
    }

    private record LoadedDashboard(DashboardController controller, Parent root) { }

    private static LoadedDashboard loadDashboard(Account account, RoleBasedAuthorizationService authz,
                                                 List<ModuleRegistration> modules, AtomicInteger logouts) throws Exception {
        var holder = new AtomicReference<LoadedDashboard>();
        AuthenticationService auth = new AuthenticationService() {
            @Override public AuthResult login(String u, String p) { throw new UnsupportedOperationException(); }
            @Override public void logout() { FeeCategorySessionFixture.use(null); }
            @Override public Optional<Account> currentUser() { return SessionContext.getCurrentUser(); }
        };
        fx(() -> {
            var controller = new DashboardController(auth, account, logouts::incrementAndGet, authz, modules);
            var loader = new FXMLLoader(ResidentStatisticsModuleTest.class.getResource("/com/bluemoon/views/DashboardView.fxml"));
            loader.setControllerFactory(t -> controller);
            try {
                Parent root = loader.load();
                new Scene(root, 1100, 760);
                root.applyCss();
                root.layout();
                holder.set(new LoadedDashboard(controller, root));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        return holder.get();
    }

    private static boolean busy(ResidentStatisticsModule module) throws Exception {
        var value = new AtomicBoolean();
        fx(() -> value.set(module.busyProperty().get()));
        return value.get();
    }

    private static void waitUntil(Check condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (condition.ok()) { return; }
            Thread.sleep(15);
        }
        fail("Timed out waiting for FX condition");
    }

    @FunctionalInterface
    private interface Check { boolean ok() throws Exception; }

    private static void fx(Runnable action) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> {
            try { action.run(); done.complete(null); }
            catch (Throwable t) { done.completeExceptionally(t); }
        });
        try { done.get(10, TimeUnit.SECONDS); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof Error err) throw err;
            if (e.getCause() instanceof RuntimeException re) throw re;
            throw e;
        }
    }
}
