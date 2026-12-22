package com.bluemoon.controllers;

import com.bluemoon.controllers.UtilityController.DialogPrompter;
import com.bluemoon.models.Role;
import com.bluemoon.models.UtilityConfirmFullRequest;
import com.bluemoon.models.UtilityField;
import com.bluemoon.models.UtilityFilter;
import com.bluemoon.models.UtilityFullConfirmation;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityPage;
import com.bluemoon.models.UtilityProvider;
import com.bluemoon.models.UtilityRecordRequest;
import com.bluemoon.models.UtilityResult;
import com.bluemoon.models.UtilityResult.ConflictReason;
import com.bluemoon.models.UtilityResult.Status;
import com.bluemoon.models.UtilityStatus;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.UtilityService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deterministic JavaFX UI tests for US-023 (UI-U01..UI-U12) against mock {@link UtilityService}.
 */
class UtilityUiTest {
    private static final Instant T_CREATED = Instant.parse("2027-01-05T02:00:00Z");
    private static final Instant T_CONFIRMED = Instant.parse("2027-01-06T03:00:00Z");
    private static final BigDecimal AMT_250K = new BigDecimal("250000.00");

    private UtilityController ui;
    private UtilityModule module;

    @BeforeAll
    static void startFx() throws Exception {
        var done = new CompletableFuture<Void>();
        try {
            Platform.startup(() -> {
                Platform.setImplicitExit(false);
                done.complete(null);
            });
        } catch (IllegalStateException alreadyRunning) {
            done.complete(null);
        }
        done.get(10, TimeUnit.SECONDS);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (module != null) {
            UtilityModule toClose = module;
            module = null;
            ui = null;
            fx(toClose::close);
        } else if (ui != null) {
            UtilityController toClose = ui;
            ui = null;
            fx(toClose::close);
        }
        FeeCategorySessionFixture.use(null);
    }

    // UI-U01: ACCOUNTANT off-FX manual record with Unicode trim and UNPAID detail separation
    @Test
    void uiU01AccountantRecordsObligationOffFxWithTrimmedInvoice() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var recordOnFx = new AtomicBoolean(true);
        var captured = new AtomicReference<UtilityRecordRequest>();
        var rows = new ArrayList<UtilityObligationView>();
        var refreshed = new CountDownLatch(1);
        UUID reqId = UUID.randomUUID();
        UtilityRecordRequest request = UtilityDialogs.buildRecordRequest(
                reqId, UtilityProvider.PWR_DEMO, " \u00A0000Ab-01 ", "H-DEMO", "2027-01", "250000");

        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                try {
                    return okPage(List.copyOf(rows), filter.page(), filter.pageSize(), rows.size(), false);
                } finally {
                    refreshed.countDown();
                }
            }

            @Override
            public UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest req) {
                recordOnFx.set(Platform.isFxApplicationThread());
                captured.set(req);
                UtilityObligationView created = unpaidRow(1L, req.provider(), req.externalInvoiceNumber(),
                        req.maHo(), "A-DEMO-01", req.period(), req.amount(), 0L);
                rows.add(created);
                return ok(created);
            }
        };

        open(() -> svc, registerPrompter(Optional.of(request)));
        fireButton("#utilityRegisterButton");
        assertTrue(refreshed.await(5, TimeUnit.SECONDS));
        awaitIdle();

        assertFalse(recordOnFx.get());
        assertEquals("000Ab-01", captured.get().externalInvoiceNumber());
        assertEquals(AMT_250K, captured.get().amount());
        assertEquals(1, table().getItems().size());
        assertEquals("A-DEMO-01", table().getItems().get(0).entryApartmentCode());
        assertEquals(UtilityStatus.UNPAID, table().getItems().get(0).status());
        assertTrue(labelText("#utilityDetailConfirmation").contains("Chưa có xác nhận thu"));
    }

    // UI-U02: Separate full-payment confirmation & post-mutation refresh to PAID
    @Test
    void uiU02SeparateFullConfirmationRefreshesRowToPaid() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var confirmOnFx = new AtomicBoolean(true);
        var rows = new ArrayList<UtilityObligationView>();
        var listCalls = new AtomicInteger();
        var refreshed = new CountDownLatch(1);
        UtilityObligationView initial = unpaidRow(10L, UtilityProvider.PWR_DEMO, "000Ab-01",
                "H-DEMO", "A-DEMO-01", "2027-01", AMT_250K, 0L);
        rows.add(initial);
        UUID confirmUuid = UUID.randomUUID();
        UtilityConfirmFullRequest confirmReq = new UtilityConfirmFullRequest(confirmUuid, 10L, 0L);

        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                UtilityResult<UtilityPage<UtilityObligationView>> r =
                        okPage(List.copyOf(rows), filter.page(), filter.pageSize(), rows.size(), false);
                if (listCalls.incrementAndGet() >= 2) {
                    refreshed.countDown();
                }
                return r;
            }

            @Override
            public UtilityResult<UtilityObligationView> confirmFullReceipt(UtilityConfirmFullRequest req) {
                confirmOnFx.set(Platform.isFxApplicationThread());
                UtilityObligationView paid = paidRow(10L, UtilityProvider.PWR_DEMO, "000Ab-01",
                        "H-DEMO", "A-DEMO-01", "2027-01", AMT_250K, 1L, 99L);
                rows.set(0, paid);
                return ok(paid);
            }
        };

        open(() -> svc, confirmPrompter(Optional.of(confirmReq)));
        fireButton("#utilityRefreshButton");
        awaitIdle();
        fx(() -> table().getSelectionModel().select(0));
        fireButton("#utilityConfirmFullButton");
        assertTrue(refreshed.await(5, TimeUnit.SECONDS));
        awaitIdle();

        assertFalse(confirmOnFx.get());
        assertEquals(UtilityStatus.PAID, table().getItems().get(0).status());
        fx(() -> table().getSelectionModel().select(0));
        assertTrue(labelText("#utilityDetailConfirmation").contains("#99"));
        assertTrue(labelText("#utilityDetailConfirmation").contains("không phải chứng từ thanh toán ngân hàng"));
    }

    // UI-U03: Duplicate equal payload (UUID C -> PAID/v1) vs changed payload (PAYLOAD_MISMATCH) & UUID A replay
    @Test
    void uiU03DuplicateEqualPayloadReconcilesCurrentStateAndMismatchConflicts() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        UtilityObligationView paidV1 = paidRow(10L, UtilityProvider.PWR_DEMO, "000Ab-01",
                "H-DEMO", "A-DEMO-01", "2027-01", AMT_250K, 1L, 50L);
        UtilityRecordRequest uuidC = UtilityDialogs.buildRecordRequest(
                UUID.randomUUID(), UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "2027-01", "250000");
        UtilityRecordRequest mismatch = UtilityDialogs.buildRecordRequest(
                UUID.randomUUID(), UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "2027-01", "300000");
        var nextReq = new AtomicReference<>(uuidC);
        var refreshed = new CountDownLatch(1);

        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                try {
                    return okPage(List.of(paidV1), 0, filter.pageSize(), 1L, false);
                } finally {
                    refreshed.countDown();
                }
            }

            @Override
            public UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest req) {
                if (req.amount().compareTo(AMT_250K) == 0) {
                    return ok(paidV1);
                }
                return fail(Status.CONFLICT, ConflictReason.PAYLOAD_MISMATCH, UtilityField.AMOUNT);
            }
        };

        open(() -> svc, new DialogPrompter() {
            @Override
            public Optional<UtilityRecordRequest> promptRegister() {
                return Optional.of(nextReq.get());
            }

            @Override
            public Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
                return Optional.empty();
            }
        });

        fireButton("#utilityRegisterButton");
        assertTrue(refreshed.await(5, TimeUnit.SECONDS));
        awaitIdle();
        assertTrue(labelText("#utilityMessage").contains("1"));
        assertEquals(UtilityStatus.PAID, table().getItems().get(0).status());

        nextReq.set(mismatch);
        fireButton("#utilityRegisterButton");
        awaitIdle();
        assertTrue(labelText("#utilityMessage").contains("PAYLOAD_MISMATCH"));
        assertFalse(button("#utilityRetryPendingButton").isVisible());
    }

    // UI-U04: Invoice case/leading-zero preservation, 1..50 code points, control chars, period validation
    @Test
    void uiU04ClientValidationPreservesCaseAndRejectsInvalidInvoiceOrPeriod() throws Exception {
        assertEquals("000Ab-01", UtilityDialogs.trimUnicodeWhitespace(" \u00A0000Ab-01\t"));
        assertNotEquals("000Ab-01", UtilityDialogs.trimUnicodeWhitespace("000ab-01"));
        assertTrue(UtilityDialogs.validateRegisterInputs(
                UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "2027-01", "250000").isEmpty());
        assertTrue(UtilityDialogs.validateRegisterInputs(
                null, "000Ab-01", "H-DEMO", "2027-01", "250000").isPresent());
        assertTrue(UtilityDialogs.validateRegisterInputs(
                UtilityProvider.PWR_DEMO, "   ", "H-DEMO", "2027-01", "250000").isPresent());
        assertTrue(UtilityDialogs.validateRegisterInputs(
                UtilityProvider.PWR_DEMO, "A".repeat(51), "H-DEMO", "2027-01", "250000").isPresent());
        assertTrue(UtilityDialogs.validateRegisterInputs(
                UtilityProvider.PWR_DEMO, "00\u0007Ab", "H-DEMO", "2027-01", "250000").isPresent());
        assertTrue(UtilityDialogs.validateRegisterInputs(
                UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "2027-13", "250000").isPresent());

        // Invalid period filter blocks list call with 0 service calls
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var listCalls = new AtomicInteger();
        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                listCalls.incrementAndGet();
                return okPage(List.of(), 0, filter.pageSize(), 0L, false);
            }
        };
        open(() -> svc, emptyPrompter());
        fx(() -> textField("#utilityPeriodFilter").setText("2027-99"));
        fireButton("#utilityRefreshButton");
        assertEquals(0, listCalls.get());
        assertTrue(labelText("#utilityMessage").contains("VALIDATION_ERROR"));
    }

    // UI-U05: Whole-VND BigDecimal bounds (max 17 digits, reject 0/negative/fraction/overflow/scientific)
    @Test
    void uiU05WholeVndMoneyBoundsEnforcedWithoutRounding() {
        assertEquals(Optional.of(new BigDecimal("250000.00")), UtilityDialogs.parsePositiveWholeVnd("250000"));
        assertEquals(Optional.of(new BigDecimal("250000.00")), UtilityDialogs.parsePositiveWholeVnd("250000.00"));
        assertEquals(Optional.of(new BigDecimal("99999999999999999.00")),
                UtilityDialogs.parsePositiveWholeVnd("99999999999999999.00"));
        assertTrue(UtilityDialogs.parsePositiveWholeVnd("0").isEmpty());
        assertTrue(UtilityDialogs.parsePositiveWholeVnd("-1").isEmpty());
        assertTrue(UtilityDialogs.parsePositiveWholeVnd("250000.01").isEmpty());
        assertTrue(UtilityDialogs.parsePositiveWholeVnd("100000000000000000").isEmpty());
        assertTrue(UtilityDialogs.parsePositiveWholeVnd("1e5").isEmpty());
    }

    // UI-U06: First-attempt definitive pre-admission rejections keep pending empty
    @Test
    void uiU06FirstAttemptDefinitiveRejectionKeepsPendingEmptyAndClearsSelection() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        UtilityObligationView initial = unpaidRow(11L, UtilityProvider.PWR_DEMO, "000Ab-01",
                "H-DEMO", "A-DEMO-01", "2027-01", AMT_250K, 0L);
        UtilityConfirmFullRequest req = new UtilityConfirmFullRequest(UUID.randomUUID(), 11L, 0L);

        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                return okPage(List.of(initial), 0, filter.pageSize(), 1L, false);
            }

            @Override
            public UtilityResult<UtilityObligationView> confirmFullReceipt(UtilityConfirmFullRequest r) {
                return fail(Status.CONFLICT, ConflictReason.ALREADY_CONFIRMED, UtilityField.OBLIGATION);
            }
        };

        open(() -> svc, confirmPrompter(Optional.of(req)));
        fireButton("#utilityRefreshButton");
        awaitIdle();
        fx(() -> table().getSelectionModel().select(0));
        fireButton("#utilityConfirmFullButton");
        awaitIdle();

        assertTrue(labelText("#utilityMessage").contains("ALREADY_CONFIRMED"));
        assertFalse(button("#utilityRetryPendingButton").isVisible());
        assertNull(table().getSelectionModel().getSelectedItem());
        assertFalse(button("#utilityRegisterButton").isDisable());
    }

    // UI-U07: First-attempt ambiguous SYSTEM_ERROR/AUDIT_ERROR + strict retry retention until authoritative SUCCESS
    @Test
    void uiU07AmbiguousFirstAttemptAndStrictRetryRetainExactUuidAndDto() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var seenReqs = new ArrayList<UtilityRecordRequest>();
        var step = new AtomicInteger();
        var refreshed = new CountDownLatch(1);
        UtilityRecordRequest original = UtilityDialogs.buildRecordRequest(
                UUID.randomUUID(), UtilityProvider.PWR_DEMO, "000Ab-01", "H-DEMO", "2027-01", "250000");
        UtilityObligationView matching = unpaidRow(20L, UtilityProvider.PWR_DEMO, "000Ab-01",
                "H-DEMO", "A-DEMO-01", "2027-01", AMT_250K, 0L);
        UtilityObligationView unrelated = unpaidRow(99L, UtilityProvider.NET_DEMO, "OTHER-99",
                "H-OTHER", "A-OTHER", "2027-01", AMT_250K, 0L);

        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                try {
                    return okPage(List.of(matching), 0, filter.pageSize(), 1L, false);
                } finally {
                    refreshed.countDown();
                }
            }

            @Override
            public UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest req) {
                seenReqs.add(req);
                return switch (step.getAndIncrement()) {
                    case 0 -> fail(Status.SYSTEM_ERROR, ConflictReason.NONE, UtilityField.NONE);
                    case 1 -> fail(Status.AUDIT_ERROR, ConflictReason.NONE, UtilityField.AUDIT);
                    case 2 -> fail(Status.CONFLICT, ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH, UtilityField.REQUEST_ID);
                    case 3 -> ok(unrelated);
                    case 4 -> null;
                    default -> ok(matching);
                };
            }
        };

        open(() -> svc, registerPrompter(Optional.of(original)));
        fireButton("#utilityRegisterButton"); // first-attempt SYSTEM_ERROR -> UNKNOWN_PENDING
        awaitIdle();
        assertNull(lookup("#utilityDiscardPendingButton"));
        assertTrue(button("#utilityRetryPendingButton").isVisible());
        assertTrue(button("#utilityRegisterButton").isDisable());
        assertTrue(textField("#utilityHouseholdFilter").isDisable());

        // Retry 1: AUDIT_ERROR -> still pending
        fireButton("#utilityRetryPendingButton");
        awaitIdle();
        assertTrue(button("#utilityRetryPendingButton").isVisible());

        // Retry 2: IDEMPOTENCY_PAYLOAD_MISMATCH -> still pending
        fireButton("#utilityRetryPendingButton");
        awaitIdle();
        assertTrue(button("#utilityRetryPendingButton").isVisible());

        // Retry 3: unrelated SUCCESS -> rejected, still pending
        fireButton("#utilityRetryPendingButton");
        awaitIdle();
        assertTrue(button("#utilityRetryPendingButton").isVisible());

        // Retry 4: malformed SUCCESS (payload == null) -> rejected, still pending
        fireButton("#utilityRetryPendingButton");
        awaitIdle();
        assertTrue(button("#utilityRetryPendingButton").isVisible());

        // Retry 5: authoritative matching SUCCESS -> clears pending & refreshes
        fireButton("#utilityRetryPendingButton");
        assertTrue(refreshed.await(5, TimeUnit.SECONDS));
        awaitIdle();
        assertFalse(button("#utilityRetryPendingButton").isVisible());
        assertFalse(button("#utilityRegisterButton").isDisable());
        assertEquals(6, seenReqs.size());
        for (UtilityRecordRequest seen : seenReqs) {
            assertSame(original, seen);
            assertEquals(original.requestId(), seen.requestId());
        }
    }

    // UI-U08: RBAC — ADMIN read-only, RESIDENT/unauthenticated zero service calls
    @Test
    void uiU08RbacEnforcesAdminReadOnlyAndUnauthorizedZeroServiceCalls() throws Exception {
        var serviceCalls = new AtomicInteger();
        UtilityService countingSvc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                serviceCalls.incrementAndGet();
                return okPage(List.of(), 0, filter.pageSize(), 0L, false);
            }
        };

        // RESIDENT -> disabled at construction, 0 calls
        FeeCategorySessionFixture.use(Role.RESIDENT);
        open(() -> {
            serviceCalls.incrementAndGet();
            return countingSvc;
        }, emptyPrompter());
        assertTrue(ui.view().isDisable());
        assertEquals(0, serviceCalls.get());
        fx(ui::close);
        ui = null;

        // ADMIN -> read-only, write buttons hidden/unmanaged/disabled
        FeeCategorySessionFixture.use(Role.ADMIN);
        open(() -> countingSvc, emptyPrompter());
        assertFalse(button("#utilityRegisterButton").isVisible());
        assertFalse(button("#utilityRegisterButton").isManaged());
        assertFalse(button("#utilityConfirmFullButton").isVisible());
        assertFalse(button("#utilityConfirmFullButton").isManaged());
        fireButton("#utilityRefreshButton");
        awaitIdle();
        assertEquals(1, serviceCalls.get());
    }

    // UI-U09: Session invalidation in flight suppresses stale callback & clears local UI
    @Test
    void uiU09SessionInvalidationClearsUiAndSuppressesStaleCallback() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        UtilityObligationView row = unpaidRow(31L, UtilityProvider.PWR_DEMO, "000Ab-01",
                "H-DEMO", "A-DEMO-01", "2027-01", AMT_250K, 0L);

        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                return okPage(List.of(row), 0, filter.pageSize(), 1L, false);
            }
        };

        open(() -> svc, emptyPrompter());
        fireButton("#utilityRefreshButton");
        assertTrue(entered.await(5, TimeUnit.SECONDS));

        // Same-role replacement / logout invalidates original session
        FeeCategorySessionFixture.use(null);
        awaitFx();
        release.countDown();
        awaitFx();

        assertTrue(ui.view().isDisable());
        assertTrue(table().getItems().isEmpty());
    }

    // UI-U10: Entry-time apartment snapshot preserved across relocation
    @Test
    void uiU10DisplaysImmutableEntryApartmentSnapshot() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        UtilityObligationView oldInv = unpaidRow(41L, UtilityProvider.PWR_DEMO, "000Ab-01",
                "H-DEMO", "A-DEMO-01", "2027-01", AMT_250K, 0L);
        UtilityObligationView newInv = unpaidRow(42L, UtilityProvider.PWR_DEMO, "000Ab-02",
                "H-DEMO", "A-DEMO-02", "2027-02", AMT_250K, 0L);
        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                return okPage(List.of(oldInv, newInv), 0, filter.pageSize(), 2L, false);
            }
        };
        open(() -> svc, emptyPrompter());
        fireButton("#utilityRefreshButton");
        awaitIdle();
        assertEquals("A-DEMO-01", table().getItems().get(0).entryApartmentCode());
        assertEquals("A-DEMO-02", table().getItems().get(1).entryApartmentCode());
    }

    // UI-U11: Verified empty vs out-of-range empty vs INCOMPLETE_DATA
    @Test
    void uiU11DistinguishesVerifiedEmptyOutOfRangeAndIncompleteData() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var mode = new AtomicInteger(0);
        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                return switch (mode.get()) {
                    case 0 -> okPage(List.of(), 0, filter.pageSize(), 0L, false);
                    case 1 -> okPage(List.of(), 2, filter.pageSize(), 5L, false);
                    default -> fail(Status.INCOMPLETE_DATA, ConflictReason.NONE, UtilityField.NONE);
                };
            }
        };
        open(() -> svc, emptyPrompter());

        fireButton("#utilityRefreshButton");
        awaitIdle();
        assertTrue(labelText("#utilityMessage").contains("0 bản ghi"));

        mode.set(1);
        fireButton("#utilityRefreshButton");
        awaitIdle();
        assertTrue(labelText("#utilityMessage").contains("tổng 5"));

        mode.set(2);
        fireButton("#utilityRefreshButton");
        awaitIdle();
        assertTrue(labelText("#utilityMessage").contains("INCOMPLETE_DATA"));
        assertTrue(labelText("#utilityPageInfo").contains("--"));
    }

    // UI-U12: Module open() + close() cancels in-flight read and leaves busy == false
    @Test
    void uiU12ModuleCloseCancelsInFlightReadAndDisablesRoot() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        UtilityService svc = new StubUtilityService() {
            @Override
            public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                return okPage(List.of(), 0, filter.pageSize(), 0L, false);
            }
        };
        fx(() -> {
            module = UtilityModule.open(() -> svc);
        });
        fx(() -> ((Button) module.view().lookup("#utilityRefreshButton")).fire());
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        fx(module::close);
        release.countDown();
        awaitFx();

        assertFalse(module.busyProperty().get());
        assertTrue(module.view().isDisable());
    }

    // ---- helpers ----

    private void open(Supplier<UtilityService> factory, DialogPrompter prompter) throws Exception {
        fx(() -> ui = new UtilityController(factory, prompter));
    }

    private void fireButton(String selector) throws Exception {
        fx(() -> button(selector).fire());
    }

    private Button button(String selector) {
        return (Button) lookup(selector);
    }

    private TextField textField(String selector) {
        return (TextField) lookup(selector);
    }

    private TableView<UtilityObligationView> table() {
        @SuppressWarnings("unchecked")
        TableView<UtilityObligationView> t = (TableView<UtilityObligationView>) lookup("#utilityTable");
        return t;
    }

    private String labelText(String selector) throws Exception {
        var ref = new AtomicReference<String>();
        fx(() -> ref.set(((Label) lookup(selector)).getText()));
        return ref.get();
    }

    private Node lookup(String selector) {
        Parent root = module != null ? module.view() : ui.view();
        return root.lookup(selector);
    }

    private void awaitIdle() throws Exception {
        var done = new CountDownLatch(1);
        fx(() -> {
            if (!ui.busyProperty().get()) {
                done.countDown();
                return;
            }
            ChangeListener<Boolean> listener = new ChangeListener<>() {
                @Override
                public void changed(ObservableValue<? extends Boolean> obs, Boolean oldV, Boolean newV) {
                    if (!newV) {
                        obs.removeListener(this);
                        done.countDown();
                    }
                }
            };
            ui.busyProperty().addListener(listener);
        });
        assertTrue(done.await(5, TimeUnit.SECONDS), "Timed out waiting for UI idle");
        awaitFx();
    }

    private static void awaitFx() throws Exception {
        fx(() -> { });
    }

    private static void fx(Runnable action) throws Exception {
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        done.get(10, TimeUnit.SECONDS);
    }

    private static UtilityObligationView unpaidRow(long id, UtilityProvider provider, String invoice,
            String maHo, String apt, String period, BigDecimal amount, long version) {
        return new UtilityObligationView(id, provider, invoice, maHo, apt, period, amount,
                UtilityStatus.UNPAID, version, 10L, T_CREATED, Optional.empty());
    }

    private static UtilityObligationView paidRow(long id, UtilityProvider provider, String invoice,
            String maHo, String apt, String period, BigDecimal amount, long version, long confId) {
        UtilityFullConfirmation conf = new UtilityFullConfirmation(
                confId, id, amount, 10L, T_CONFIRMED);
        return new UtilityObligationView(id, provider, invoice, maHo, apt, period, amount,
                UtilityStatus.PAID, version, 10L, T_CREATED, Optional.of(conf));
    }

    private static UtilityResult<UtilityObligationView> ok(UtilityObligationView row) {
        return new UtilityResult<>(Status.SUCCESS, row, ConflictReason.NONE, UtilityField.NONE);
    }

    private static UtilityResult<UtilityPage<UtilityObligationView>> okPage(
            List<UtilityObligationView> items, int page, int size, long total, boolean hasNext) {
        return new UtilityResult<>(Status.SUCCESS, new UtilityPage<>(items, page, size, total, hasNext),
                ConflictReason.NONE, UtilityField.NONE);
    }

    private static <T> UtilityResult<T> fail(Status status, ConflictReason reason, UtilityField field) {
        return new UtilityResult<>(status, null, reason, field);
    }

    private static DialogPrompter emptyPrompter() {
        return new DialogPrompter() {
            @Override
            public Optional<UtilityRecordRequest> promptRegister() {
                return Optional.empty();
            }

            @Override
            public Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
                return Optional.empty();
            }
        };
    }

    private static DialogPrompter registerPrompter(Optional<UtilityRecordRequest> req) {
        return new DialogPrompter() {
            @Override
            public Optional<UtilityRecordRequest> promptRegister() {
                return req;
            }

            @Override
            public Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
                return Optional.empty();
            }
        };
    }

    private static DialogPrompter confirmPrompter(Optional<UtilityConfirmFullRequest> req) {
        return new DialogPrompter() {
            @Override
            public Optional<UtilityRecordRequest> promptRegister() {
                return Optional.empty();
            }

            @Override
            public Optional<UtilityConfirmFullRequest> promptConfirmFull(UtilityObligationView row) {
                return req;
            }
        };
    }

    private static class StubUtilityService implements UtilityService {
        @Override
        public UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter) {
            throw new UnsupportedOperationException();
        }

        @Override
        public UtilityResult<UtilityObligationView> getObligation(long obligationId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public UtilityResult<UtilityObligationView> confirmFullReceipt(UtilityConfirmFullRequest request) {
            throw new UnsupportedOperationException();
        }
    }
}
