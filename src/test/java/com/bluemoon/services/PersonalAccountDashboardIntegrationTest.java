package com.bluemoon.services;

import com.bluemoon.controllers.DashboardController;
import com.bluemoon.views.DashboardModule;
import com.bluemoon.views.ModuleRegistration;
import com.bluemoon.dao.AccountRepository;
import com.bluemoon.models.Account;
import com.bluemoon.models.PasswordChangeForm;
import com.bluemoon.models.Permission;
import com.bluemoon.models.PersonalAccountResult.Status;
import com.bluemoon.models.Role;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

/**
 * UI composition regression tests for Issue #66 (US-013 AC01/AC04):
 * real PersonalAccountServiceImpl + real AuthService + real SessionContext + real DashboardController/FXML.
 */
class PersonalAccountDashboardIntegrationTest {
    private static final String PASSWORD = PersonalAccountServiceTest.OLD;
    private Stage stage;
    private DashboardController dashboard;

    @BeforeAll static void toolkit() throws Exception {
        var ready = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); ready.complete(null); }); }
        catch (IllegalStateException started) { ready.complete(null); }
        ready.get(15, TimeUnit.SECONDS);
    }

    @AfterEach void tearDown() throws Exception {
        fx(() -> {
            if (dashboard != null) { dashboard.close(); dashboard = null; }
            if (stage != null) { stage.close(); stage = null; }
        });
        SessionContext.clear();
    }

    private static void fx(Runnable action) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> { try { action.run(); done.complete(null); } catch (Throwable t) { done.completeExceptionally(t); } });
        try { done.get(15, TimeUnit.SECONDS); }
        catch (ExecutionException e) {
            if (e.getCause() instanceof Error err) throw err;
            if (e.getCause() instanceof Exception ex) throw ex;
            throw e;
        }
    }

    private static <T> T node(Parent root, String id, Class<T> type) { return type.cast(root.lookup("#" + id)); }

    private static AuthService authFor(PersonalAccountServiceTest.Repo repo) {
        return new AuthService(new AccountRepository() {
            @Override public <T> T inTransaction(String username, Work<T> work) throws SQLException {
                var account = repo.row.account();
                var stored = account.username().equals(username)
                        ? Optional.of(new StoredAccount(account, repo.hash, State.ACTIVE, 0, null))
                        : Optional.<StoredAccount>empty();
                return work.apply(stored, (id, state, failures, lockedUntil) -> { });
            }
        });
    }

    private Parent openDashboard(AuthService auth, Account initial, AtomicInteger logouts, List<ModuleRegistration> modules) throws Exception {
        Parent[] root = {null};
        fx(() -> {
            stage = new Stage();
            dashboard = new DashboardController(auth, initial, logouts::incrementAndGet,
                    new RoleBasedAuthorizationService(null), modules);
            var loader = new FXMLLoader(getClass().getResource("/com/bluemoon/views/DashboardView.fxml"));
            loader.setControllerFactory(t -> dashboard);
            try { root[0] = loader.load(); } catch (Exception e) { throw new RuntimeException(e); }
            stage.setScene(new Scene(root[0], 1000, 760));
            stage.show();
        });
        return root[0];
    }

    @Test void renameRefreshesOpenDashboardAndHomeAndModuleNavigationKeepSessionAlive() throws Exception {
        var repo = new PersonalAccountServiceTest.Repo(new Account(42, "admin42", "Tên Gốc", Role.ADMIN));
        var auth = authFor(repo);
        var service = new PersonalAccountServiceImpl(repo);
        assertTrue(auth.login("admin42", PASSWORD).isSuccess());

        var moduleOpens = new AtomicInteger();
        var registration = new ModuleRegistration("fees", "Khoản thu", Permission.FEE_CATEGORY_VIEW, () -> {
            moduleOpens.incrementAndGet();
            return new StubModule();
        });
        var logouts = new AtomicInteger();
        Parent root = openDashboard(auth, SessionContext.getCurrentUser().orElseThrow(), logouts, List.of(registration));

        // 1. Rename on background/caller thread while Dashboard is on Home.
        var renamed = service.updateName(5, "Nguyễn Ánh Dương");
        assertEquals(Status.SUCCESS, renamed.status());
        fx(() -> {
            assertEquals("Nguyễn Ánh Dương", node(root, "greeting", Label.class).getText());
            assertEquals("ND", node(root, "avatar", Label.class).getText());
            assertEquals("Xin chào, Nguyễn Ánh Dương", node(root, "pageTitle", Label.class).getText());
            node(root, "homeButton", Button.class).fire();
            assertEquals(0, logouts.get());
            assertTrue(SessionContext.getCurrentUser().isPresent());
            assertEquals("Nguyễn Ánh Dương", SessionContext.getCurrentUser().orElseThrow().hoTen());
        });

        // 2. Open a permitted module, rename again, ensure module pageTitle is preserved and Home reflects the latest name.
        fx(() -> {
            node(root, "feesButton", Button.class).fire();
            assertEquals(1, moduleOpens.get());
            assertEquals("Khoản thu", node(root, "pageTitle", Label.class).getText());
        });
        assertEquals(Status.SUCCESS, service.updateName(6, "Trần Minh Khôi").status());
        fx(() -> {
            assertEquals("Trần Minh Khôi", node(root, "greeting", Label.class).getText());
            assertEquals("TK", node(root, "avatar", Label.class).getText());
            assertEquals("Khoản thu", node(root, "pageTitle", Label.class).getText());
            node(root, "homeButton", Button.class).fire();
            assertEquals("Xin chào, Trần Minh Khôi", node(root, "pageTitle", Label.class).getText());
            assertEquals(0, logouts.get());
            assertTrue(SessionContext.getCurrentUser().isPresent());
        });
    }

    @Test void passwordChangeLogoutAndRoleMismatchAndReloginStaleDashboardStillTriggerLogout() throws Exception {
        // Case A: password change clears session -> pressing Home on open Dashboard triggers logout.
        var repo = new PersonalAccountServiceTest.Repo(new Account(42, "admin42", "Admin Gốc", Role.ADMIN));
        var auth = authFor(repo);
        var service = new PersonalAccountServiceImpl(repo);
        assertTrue(auth.login("admin42", PASSWORD).isSuccess());
        var logouts = new AtomicInteger();
        Parent root = openDashboard(auth, SessionContext.getCurrentUser().orElseThrow(), logouts, List.of());

        assertEquals(Status.SIGNED_OUT, service.changePassword(new PasswordChangeForm(5, PASSWORD, "new-secret-9", "new-secret-9")).status());
        assertTrue(SessionContext.getCurrentUser().isEmpty());
        fx(() -> {
            node(root, "homeButton", Button.class).fire();
            assertEquals(1, logouts.get());
            assertTrue(SessionContext.getCurrentUser().isEmpty());
        });

        // Case B: logout and re-login as the SAME user -> old Dashboard from prior session is rejected as stale.
        fx(() -> { if (dashboard != null) { dashboard.close(); dashboard = null; } if (stage != null) { stage.close(); stage = null; } });
        assertTrue(auth.login("admin42", "new-secret-9").isSuccess());
        var staleLogouts = new AtomicInteger();
        Parent staleRoot = openDashboard(auth, SessionContext.getCurrentUser().orElseThrow(), staleLogouts, List.of());
        auth.logout();
        assertTrue(auth.login("admin42", "new-secret-9").isSuccess());
        fx(() -> {
            node(staleRoot, "homeButton", Button.class).fire();
            assertEquals(1, staleLogouts.get(), "stale Dashboard bound to an earlier login session must be logged out");
        });

        // Case C: role mismatch in SessionContext -> Dashboard does not refresh and Home logs out.
        fx(() -> { if (dashboard != null) { dashboard.close(); dashboard = null; } if (stage != null) { stage.close(); stage = null; } });
        assertTrue(auth.login("admin42", "new-secret-9").isSuccess());
        var roleLogouts = new AtomicInteger();
        Parent roleRoot = openDashboard(auth, SessionContext.getCurrentUser().orElseThrow(), roleLogouts, List.of());
        SessionContext.setCurrentUser(new Account(42, "admin42", "Forged Resident", Role.RESIDENT));
        fx(() -> {
            assertEquals("Admin Gốc", node(roleRoot, "greeting", Label.class).getText());
            node(roleRoot, "homeButton", Button.class).fire();
            assertEquals(1, roleLogouts.get(), "role change must invalidate Dashboard navigation");
        });

        // Case D: custom AuthenticationService (not AuthService) where role changes without session-id tracking.
        fx(() -> { if (dashboard != null) { dashboard.close(); dashboard = null; } if (stage != null) { stage.close(); stage = null; } });
        Account[] customSession = {new Account(42, "admin42", "Admin Gốc", Role.ADMIN)};
        AuthenticationService customAuth = new AuthenticationService() {
            @Override public AuthResult login(String u, String p) { throw new UnsupportedOperationException(); }
            @Override public void logout() { customSession[0] = null; }
            @Override public Optional<Account> currentUser() { return Optional.ofNullable(customSession[0]); }
        };
        var customLogouts = new AtomicInteger();
        Parent[] customRoot = {null};
        fx(() -> {
            stage = new Stage();
            dashboard = new DashboardController(customAuth, customSession[0], customLogouts::incrementAndGet);
            var loader = new FXMLLoader(getClass().getResource("/com/bluemoon/views/DashboardView.fxml"));
            loader.setControllerFactory(t -> dashboard);
            try { customRoot[0] = loader.load(); } catch (Exception e) { throw new RuntimeException(e); }
            stage.setScene(new Scene(customRoot[0], 1000, 760));
            stage.show();
        });
        customSession[0] = new Account(42, "admin42", "Admin Gốc", Role.RESIDENT);
        fx(() -> {
            node(customRoot[0], "homeButton", Button.class).fire();
            assertEquals(1, customLogouts.get(), "role change on custom AuthenticationService must trigger logout");
        });
    }

    private static final class StubModule implements DashboardModule {
        private final SimpleBooleanProperty busy = new SimpleBooleanProperty();
        private final Parent view = new StackPane(new Label("Stub"));
        @Override public Parent view() { return view; }
        @Override public SimpleBooleanProperty busyProperty() { return busy; }
        @Override public void close() { }
    }
}
