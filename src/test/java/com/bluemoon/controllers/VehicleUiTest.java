package com.bluemoon.controllers;

import com.bluemoon.controllers.VehicleController.DialogPrompter;
import com.bluemoon.controllers.VehicleController.StatusFilter;
import com.bluemoon.controllers.VehicleController.TypeFilter;
import com.bluemoon.models.Role;
import com.bluemoon.models.VehicleCorrectRequest;
import com.bluemoon.models.VehicleCorrectionReason;
import com.bluemoon.models.VehicleEndRequest;
import com.bluemoon.models.VehicleField;
import com.bluemoon.models.VehicleIdentityRevision;
import com.bluemoon.models.VehicleMembershipRevision;
import com.bluemoon.models.VehiclePlate;
import com.bluemoon.models.VehicleRegisterRequest;
import com.bluemoon.models.VehicleResult;
import com.bluemoon.models.VehicleResult.ConflictReason;
import com.bluemoon.models.VehicleResult.Status;
import com.bluemoon.models.VehicleTransferRequest;
import com.bluemoon.models.VehicleType;
import com.bluemoon.models.VehicleTypeRevision;
import com.bluemoon.models.VehicleViewRow;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.VehicleService;
import java.time.Instant;
import java.time.LocalDate;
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
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deterministic JavaFX UI tests for US-022 (UI-V01..UI-V12) against mock {@link VehicleService}.
 */
class VehicleUiTest {
    private static final Instant T_DEC_01 = Instant.parse("2026-11-30T17:00:00Z"); // 2026-12-01 00:00+07:00
    private static final Instant T_CUTOFF = Instant.parse("2026-12-31T17:00:00Z"); // 2027-01-01 00:00+07:00
    private static final Instant T_CREATED = Instant.parse("2026-12-01T01:00:00Z");

    private VehicleController ui;
    private VehicleModule module;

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
            VehicleModule toClose = module;
            module = null;
            ui = null;
            fx(toClose::close);
        } else if (ui != null) {
            VehicleController toClose = ui;
            ui = null;
            fx(toClose::close);
        }
        FeeCategorySessionFixture.use(null);
    }

    // UI-V01: household-scoped listing, client filters, and off-FX register
    @Test
    void uiV01HouseholdScopedListingClientFiltersAndOffFxRegister() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var listCalls = new AtomicInteger();
        var listOnFx = new AtomicBoolean(true);
        var registerOnFx = new AtomicBoolean(true);
        var rows = new ArrayList<VehicleViewRow>();
        rows.add(sampleRow(101L, 501L, 1001L, 2001L, 0L, "29A-123.45", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, null));
        rows.add(sampleRow(102L, 502L, 1002L, 2002L, 0L, "30C-999.99", VehicleType.CAR, "HO-SYN-01", T_DEC_01, T_CUTOFF));

        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                listCalls.incrementAndGet();
                listOnFx.set(Platform.isFxApplicationThread());
                assertEquals("HO-SYN-01", maHo);
                return VehicleResult.success(List.copyOf(rows));
            }

            @Override
            public VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request) {
                registerOnFx.set(Platform.isFxApplicationThread());
                VehicleViewRow added = sampleRow(103L, 503L, 1003L, 2003L, 0L,
                        request.rawPlate(), request.type(), request.maHo(), request.validFrom(), request.validTo());
                rows.add(added);
                return VehicleResult.success(added);
            }
        };

        var regReq = new VehicleRegisterRequest(UUID.randomUUID(), "29B 67890", VehicleType.MOTO, "HO-SYN-01", T_CUTOFF, null);
        DialogPrompter prompter = new StubPrompter() {
            @Override
            public Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo) {
                assertEquals("HO-SYN-01", defaultMaHo);
                return Optional.of(regReq);
            }
        };

        fx(() -> {
            ui = new VehicleController(() -> svc, prompter);
            button(ui.view(), "#vehicleLoadButton").fire();
            assertEquals(0, listCalls.get(), "Blank maHo must not call service");
            assertTrue(label(ui.view(), "#vehicleMessage").getText().contains("VALIDATION_ERROR"));
            textField(ui.view(), "#vehicleHouseholdInput").setText("HO-SYN-01");
        });

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleLoadButton").fire());
        assertFalse(listOnFx.get());

        fx(() -> {
            assertEquals(2, table(ui.view(), "#vehicleTable").getItems().size());
            combo(ui.view(), "#vehicleTypeFilter").setValue(TypeFilter.CAR);
            assertEquals(1, table(ui.view(), "#vehicleTable").getItems().size());
            combo(ui.view(), "#vehicleTypeFilter").setValue(TypeFilter.ALL);
            textField(ui.view(), "#vehiclePlateSearch").setText("29a123");
            assertEquals(1, table(ui.view(), "#vehicleTable").getItems().size());
            button(ui.view(), "#vehicleClearFilterButton").fire();
            assertEquals(2, table(ui.view(), "#vehicleTable").getItems().size());
        });

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRegisterButton").fire());
        assertFalse(registerOnFx.get());

        fx(() -> assertEquals(3, table(ui.view(), "#vehicleTable").getItems().size()));
    }

    // UI-V02: revision-aware end & transfer with Asia/Bangkok +-1s cutoff precision
    @Test
    void uiV02RevisionAwareEndAndTransferWithBangkokCutoffPrecision() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        Instant minus1s = VehicleMutationDialogs.toBangkokInstant(LocalDate.of(2026, 12, 31), "23:59:59");
        assertEquals(T_CUTOFF.minusSeconds(1), minus1s);

        VehicleViewRow initial = sampleRow(101L, 501L, 1001L, 2001L, 1L, "29A-123.45", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, null);
        var current = new AtomicReference<>(initial);
        var capturedEnd = new AtomicReference<VehicleEndRequest>();
        var capturedTransfer = new AtomicReference<VehicleTransferRequest>();

        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                VehicleViewRow row = current.get();
                return maHo.equals(row.membershipRevision().maHo())
                        ? VehicleResult.success(List.of(row))
                        : VehicleResult.success(List.of());
            }

            @Override
            public VehicleResult<VehicleViewRow> endMembership(VehicleEndRequest request) {
                capturedEnd.set(request);
                VehicleViewRow updated = sampleRow(101L, 502L, 1001L, 2002L, 2L,
                        "29A-123.45", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, request.endAt());
                current.set(updated);
                return VehicleResult.success(updated);
            }

            @Override
            public VehicleResult<VehicleViewRow> transfer(VehicleTransferRequest request) {
                capturedTransfer.set(request);
                VehicleViewRow updated = sampleRow(101L, 503L, 1001L, 2003L, 3L,
                        "29A-123.45", VehicleType.MOTO, request.targetMaHo(), request.effectiveAt(), null);
                current.set(updated);
                return VehicleResult.success(updated);
            }
        };

        DialogPrompter prompter = new StubPrompter() {
            @Override
            public Optional<VehicleEndRequest> promptEnd(VehicleViewRow row) {
                return Optional.of(new VehicleEndRequest(UUID.randomUUID(), row.identity().vehicleId(),
                        row.identity().vehicleVersion(), row.identity().identityRevisionId(),
                        row.membershipRevision().membershipRevisionId(), minus1s));
            }

            @Override
            public Optional<VehicleTransferRequest> promptTransfer(VehicleViewRow row) {
                return Optional.of(new VehicleTransferRequest(UUID.randomUUID(), row.identity().vehicleId(),
                        row.identity().vehicleVersion(), row.identity().identityRevisionId(),
                        row.membershipRevision().membershipRevisionId(), "HO-SYN-02", T_CUTOFF));
            }
        };

        fx(() -> {
            ui = new VehicleController(() -> svc, prompter);
            textField(ui.view(), "#vehicleHouseholdInput").setText("HO-SYN-01");
        });
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleLoadButton").fire());

        runAndAwaitIdle(() -> {
            table(ui.view(), "#vehicleTable").getSelectionModel().select(0);
            button(ui.view(), "#vehicleEndButton").fire();
        });
        assertNotNull(capturedEnd.get());
        assertEquals(501L, capturedEnd.get().expectedIdentityRevisionId());
        assertEquals(2001L, capturedEnd.get().expectedMembershipRevisionId());
        assertEquals(1L, capturedEnd.get().expectedVersion());
        assertEquals(minus1s, capturedEnd.get().endAt());

        runAndAwaitIdle(() -> {
            table(ui.view(), "#vehicleTable").getSelectionModel().select(0);
            button(ui.view(), "#vehicleTransferButton").fire();
        });
        assertNotNull(capturedTransfer.get());
        assertEquals(502L, capturedTransfer.get().expectedIdentityRevisionId());
        assertEquals(2002L, capturedTransfer.get().expectedMembershipRevisionId());
        assertEquals(2L, capturedTransfer.get().expectedVersion());
        assertEquals("HO-SYN-02", capturedTransfer.get().targetMaHo());
        fx(() -> {
            assertTrue(table(ui.view(), "#vehicleTable").getItems().isEmpty(),
                    "Post-transfer refresh must remove obsolete source-household revision");
            assertNull(table(ui.view(), "#vehicleTable").getSelectionModel().getSelectedItem());
        });
    }

    // UI-V03: versioned correct with closed VehicleCorrectionReason enum & all 3 expected revision IDs
    @Test
    void uiV03VersionedCorrectWithClosedReasonEnumAndExpectedRevisions() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        VehicleViewRow initial = sampleRow(101L, 501L, 1001L, 2001L, 0L, "29A-123.45", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, null);
        var captured = new AtomicReference<VehicleCorrectRequest>();

        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                return VehicleResult.success(List.of(initial));
            }

            @Override
            public VehicleResult<VehicleViewRow> correct(VehicleCorrectRequest request) {
                captured.set(request);
                return VehicleResult.success(sampleRow(101L, 502L, 1002L, 2002L, 1L,
                        request.rawPlate(), request.type(), request.maHo(), request.validFrom(), request.validTo()));
            }
        };

        DialogPrompter prompter = new StubPrompter() {
            @Override
            public Optional<VehicleCorrectRequest> promptCorrect(VehicleViewRow row) {
                return Optional.of(new VehicleCorrectRequest(UUID.randomUUID(), row.identity().vehicleId(),
                        row.identity().vehicleVersion(), row.identity().identityRevisionId(),
                        row.typeRevision().typeRevisionId(), row.membershipRevision().membershipRevisionId(),
                        "29A-12345", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, null, VehicleCorrectionReason.PLATE_TYPO));
            }
        };

        fx(() -> {
            ui = new VehicleController(() -> svc, prompter);
            textField(ui.view(), "#vehicleHouseholdInput").setText("HO-SYN-01");
        });
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleLoadButton").fire());
        runAndAwaitIdle(() -> {
            table(ui.view(), "#vehicleTable").getSelectionModel().select(0);
            button(ui.view(), "#vehicleCorrectButton").fire();
        });

        assertNotNull(captured.get());
        assertEquals(501L, captured.get().expectedIdentityRevisionId());
        assertEquals(1001L, captured.get().expectedTypeRevisionId());
        assertEquals(2001L, captured.get().expectedMembershipRevisionId());
        assertEquals(VehicleCorrectionReason.PLATE_TYPO, captured.get().reason());
        assertTrue(VehicleMutationDialogs.reasonLabel(VehicleCorrectionReason.PLATE_TYPO).contains("PLATE_TYPO"));
    }

    // UI-V04: client validation rejects invalid plate, inverted interval, and missing reason with 0 service calls
    @Test
    void uiV04ClientValidationRejectsInvalidInputsWithZeroServiceCalls() {
        assertThrows(IllegalArgumentException.class, () -> VehiclePlate.of("29A-ĐỒNG"));
        assertThrows(IllegalArgumentException.class, () -> VehiclePlate.of("123456789012345678901"));
        assertThrows(IllegalArgumentException.class,
                () -> VehicleMutationDialogs.toBangkokInstant(LocalDate.of(2027, 1, 1), "99:00:00"));
        assertThrows(IllegalArgumentException.class, () -> new VehicleRegisterRequest(
                UUID.randomUUID(), "29A-12345", VehicleType.MOTO, "HO-SYN-01", T_CUTOFF, T_DEC_01));
        assertThrows(NullPointerException.class, () -> new VehicleCorrectRequest(
                UUID.randomUUID(), 1L, 0L, 1L, 1L, 1L, "29A-12345", VehicleType.MOTO, "HO-SYN-01",
                T_DEC_01, null, null));
    }

    // UI-V05: typed VehicleField and ConflictReason mapping including MUTATION_CAPABILITY_DISABLED
    @Test
    void uiV05TypedFieldAndConflictErrorMappingIncludingDisabledCapability() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var nextResult = new AtomicReference<VehicleResult<VehicleViewRow>>(
                VehicleResult.conflict(ConflictReason.MUTATION_CAPABILITY_DISABLED, VehicleField.FENCE));
        VehicleViewRow row = sampleRow(101L, 501L, 1001L, 2001L, 0L, "29A-123.45", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, null);

        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                return VehicleResult.success(List.of(row));
            }

            @Override
            public VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request) {
                return nextResult.get();
            }

            @Override
            public VehicleResult<VehicleViewRow> endMembership(VehicleEndRequest request) {
                return nextResult.get();
            }
        };

        DialogPrompter prompter = new StubPrompter() {
            @Override
            public Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo) {
                return Optional.of(new VehicleRegisterRequest(UUID.randomUUID(), "29A-123.45", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, null));
            }

            @Override
            public Optional<VehicleEndRequest> promptEnd(VehicleViewRow r) {
                return Optional.of(new VehicleEndRequest(UUID.randomUUID(), r.identity().vehicleId(),
                        r.identity().vehicleVersion(), r.identity().identityRevisionId(),
                        r.membershipRevision().membershipRevisionId(), T_CUTOFF));
            }
        };

        fx(() -> {
            ui = new VehicleController(() -> svc, prompter);
            textField(ui.view(), "#vehicleHouseholdInput").setText("HO-SYN-01");
        });
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleLoadButton").fire());

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRegisterButton").fire());
        fx(() -> {
            String msg = label(ui.view(), "#vehicleMessage").getText();
            assertTrue(msg.contains("MUTATION_CAPABILITY_DISABLED"));
            assertTrue(msg.contains("FENCE"));
            assertFalse(ui.view().isDisable(), "List remains usable when capability is disabled");
        });

        nextResult.set(VehicleResult.conflict(ConflictReason.STALE_REVISION, VehicleField.REVISION));
        runAndAwaitIdle(() -> {
            table(ui.view(), "#vehicleTable").getSelectionModel().select(0);
            button(ui.view(), "#vehicleEndButton").fire();
        });
        fx(() -> {
            String msg = label(ui.view(), "#vehicleMessage").getText();
            assertTrue(msg.contains("STALE_REVISION"));
            assertTrue(msg.contains("REVISION"));
            assertNull(table(ui.view(), "#vehicleTable").getSelectionModel().getSelectedItem());
        });
    }

    // UI-V06: UNKNOWN retains exact immutable DTO + UUID across SYSTEM_ERROR, IDEMPOTENCY_PAYLOAD_MISMATCH,
    // MUTATION_CAPABILITY_DISABLED, and other non-SUCCESS retry responses until authoritative SUCCESS.
    @Test
    void uiV06UnknownRetainsExactImmutableDtoAndUuidForRetryAndHandlesMismatch() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var sentRequests = new ArrayList<VehicleRegisterRequest>();
        var callCount = new AtomicInteger();

        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                return VehicleResult.success(List.of());
            }

            @Override
            public VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request) {
                sentRequests.add(request);
                return switch (callCount.incrementAndGet()) {
                    case 1 -> VehicleResult.failure(Status.UNKNOWN, VehicleField.REQUEST_ID);
                    case 2 -> VehicleResult.failure(Status.SYSTEM_ERROR, VehicleField.NONE);
                    case 3 -> VehicleResult.failure(Status.UNKNOWN, VehicleField.REQUEST_ID);
                    case 4 -> VehicleResult.success(sampleRow(105L, 505L, 1005L, 2005L, 0L,
                            request.rawPlate(), request.type(), request.maHo(), request.validFrom(), request.validTo()));
                    case 5 -> VehicleResult.failure(Status.UNKNOWN, VehicleField.REQUEST_ID);
                    case 6 -> VehicleResult.conflict(ConflictReason.IDEMPOTENCY_PAYLOAD_MISMATCH, VehicleField.REQUEST_ID);
                    case 7 -> VehicleResult.conflict(ConflictReason.MUTATION_CAPABILITY_DISABLED, VehicleField.FENCE);
                    case 8 -> VehicleResult.failure(Status.AUDIT_ERROR, VehicleField.AUDIT);
                    default -> VehicleResult.success(sampleRow(106L, 506L, 1006L, 2006L, 0L,
                            request.rawPlate(), request.type(), request.maHo(), request.validFrom(), request.validTo()));
                };
            }
        };

        UUID fixedId = UUID.randomUUID();
        var originalReq = new VehicleRegisterRequest(fixedId, "29E-555.55", VehicleType.CAR, "HO-SYN-01", T_CUTOFF, null);
        var nextReq = new AtomicReference<>(originalReq);
        DialogPrompter prompter = new StubPrompter() {
            @Override
            public Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo) {
                return Optional.of(nextReq.get());
            }
        };

        fx(() -> {
            ui = new VehicleController(() -> svc, prompter);
            textField(ui.view(), "#vehicleHouseholdInput").setText("HO-SYN-01");
        });

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRegisterButton").fire());
        assertPendingLocked("UNKNOWN");

        // Retry gets SYSTEM_ERROR -> must NOT clear pendingMutation or enable new writes
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("SYSTEM_ERROR");

        // Repeated UNKNOWN keeps pendingMutation locked; firing new mutation buttons does not dispatch
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("UNKNOWN");
        fx(() -> {
            button(ui.view(), "#vehicleRegisterButton").fire();
            button(ui.view(), "#vehicleEndButton").fire();
            button(ui.view(), "#vehicleTransferButton").fire();
            button(ui.view(), "#vehicleCorrectButton").fire();
        });
        assertEquals(3, sentRequests.size());

        // Exact retry succeeds -> clears pendingMutation and re-enables UI
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertEquals(4, sentRequests.size());
        for (int i = 0; i < 4; i++) {
            assertSame(originalReq, sentRequests.get(i));
            assertEquals(fixedId, sentRequests.get(i).requestId());
        }
        fx(() -> {
            assertFalse(button(ui.view(), "#vehicleRetryPendingButton").isVisible());
            assertFalse(button(ui.view(), "#vehicleRegisterButton").isDisabled());
        });

        // Second cycle: UNKNOWN -> IDEMPOTENCY_PAYLOAD_MISMATCH -> MUTATION_CAPABILITY_DISABLED -> AUDIT_ERROR -> SUCCESS
        UUID secondId = UUID.randomUUID();
        var secondReq = new VehicleRegisterRequest(secondId, "29E-666.66", VehicleType.MOTO, "HO-SYN-01", T_CUTOFF, null);
        nextReq.set(secondReq);
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRegisterButton").fire());
        assertPendingLocked("UNKNOWN");

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("IDEMPOTENCY_PAYLOAD_MISMATCH");

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("MUTATION_CAPABILITY_DISABLED");

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("AUDIT_ERROR");

        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertEquals(9, sentRequests.size());
        for (int i = 4; i < 9; i++) {
            assertSame(secondReq, sentRequests.get(i));
            assertEquals(secondId, sentRequests.get(i).requestId());
        }
        fx(() -> {
            assertFalse(button(ui.view(), "#vehicleRetryPendingButton").isVisible());
            assertFalse(button(ui.view(), "#vehicleRegisterButton").isDisabled());
        });
    }

    private void assertPendingLocked(String expectedToken) throws Exception {
        fx(() -> {
            assertTrue(label(ui.view(), "#vehicleMessage").getText().contains(expectedToken));
            assertNull(ui.view().lookup("#vehicleDiscardPendingButton"),
                    "Must not expose discard button for unresolved UNKNOWN mutation");
            assertTrue(button(ui.view(), "#vehicleRetryPendingButton").isVisible());
            assertTrue(button(ui.view(), "#vehicleRegisterButton").isDisabled());
            assertTrue(button(ui.view(), "#vehicleEndButton").isDisabled());
            assertTrue(button(ui.view(), "#vehicleTransferButton").isDisabled());
            assertTrue(button(ui.view(), "#vehicleCorrectButton").isDisabled());
            assertTrue(textField(ui.view(), "#vehicleHouseholdInput").isDisabled());
            assertTrue(button(ui.view(), "#vehicleLoadButton").isDisabled());
        });
    }

    // UI-V07: ACCOUNTANT read-only mode hides & disables all mutation buttons with 0 write calls
    @Test
    void uiV07AccountantReadOnlyModeHidesAndDisablesAllMutations() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var writeCalls = new AtomicInteger();
        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                return VehicleResult.success(List.of(sampleRow(
                        101L, 501L, 1001L, 2001L, 0L, "29A-123.45", VehicleType.MOTO, "HO-SYN-01", T_DEC_01, null)));
            }

            @Override
            public VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request) {
                writeCalls.incrementAndGet();
                return VehicleResult.failure(Status.SYSTEM_ERROR, VehicleField.NONE);
            }
        };

        fx(() -> {
            ui = new VehicleController(() -> svc);
            textField(ui.view(), "#vehicleHouseholdInput").setText("HO-SYN-01");
        });
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleLoadButton").fire());

        fx(() -> {
            assertEquals(1, table(ui.view(), "#vehicleTable").getItems().size());
            for (String id : List.of("#vehicleRegisterButton", "#vehicleEndButton",
                    "#vehicleTransferButton", "#vehicleCorrectButton")) {
                Button btn = button(ui.view(), id);
                assertFalse(btn.isVisible());
                assertFalse(btn.isManaged());
                assertTrue(btn.isDisabled());
            }
            assertEquals(0, writeCalls.get());
        });
    }

    // UI-V08: unauthorized role denied at construction with 0 service calls
    @Test
    void uiV08UnauthorizedRoleDeniedAtConstructionWithZeroServiceCalls() throws Exception {
        FeeCategorySessionFixture.use(Role.RESIDENT);
        var factoryCalls = new AtomicInteger();
        Supplier<VehicleService> unusedFactory = () -> {
            factoryCalls.incrementAndGet();
            return new StubVehicleService();
        };
        fx(() -> {
            ui = new VehicleController(unusedFactory);
            assertTrue(ui.view().isDisable());
            assertEquals(0, factoryCalls.get());
        });
    }

    // UI-V09: session invalidation clears pending mutation & data immediately, suppresses late callbacks
    @Test
    void uiV09SessionInvalidationClearsPendingMutationAndSuppressesLateCallbacks() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var mutateStarted = new CountDownLatch(1);
        var releaseMutate = new CountDownLatch(1);
        var lateCallbackDone = new CountDownLatch(1);

        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request) {
                mutateStarted.countDown();
                try {
                    assertTrue(releaseMutate.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                lateCallbackDone.countDown();
                return VehicleResult.success(sampleRow(
                        109L, 509L, 1009L, 2009L, 0L, request.rawPlate(), request.type(), request.maHo(),
                        request.validFrom(), request.validTo()));
            }
        };

        DialogPrompter prompter = new StubPrompter() {
            @Override
            public Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo) {
                return Optional.of(new VehicleRegisterRequest(
                        UUID.randomUUID(), "29F-888.88", VehicleType.MOTO, "HO-SYN-01", T_CUTOFF, null));
            }
        };

        try {
            fx(() -> {
                ui = new VehicleController(() -> svc, prompter);
                button(ui.view(), "#vehicleRegisterButton").fire();
            });
            assertTrue(mutateStarted.await(5, TimeUnit.SECONDS));

            // Same-user relogin invalidates bound session immediately
            FeeCategorySessionFixture.use(Role.ADMIN);
            fx(() -> {
                assertTrue(ui.view().isDisable());
                assertEquals(0, table(ui.view(), "#vehicleTable").getItems().size());
                assertTrue(label(ui.view(), "#vehicleMessage").getText().contains("Phiên đăng nhập"));
            });

            releaseMutate.countDown();
            assertTrue(lateCallbackDone.await(5, TimeUnit.SECONDS));
            fx(() -> {
                assertTrue(ui.view().isDisable());
                assertEquals(0, table(ui.view(), "#vehicleTable").getItems().size());
                assertTrue(label(ui.view(), "#vehicleMessage").getText().contains("Phiên đăng nhập"));
            });
        } finally {
            releaseMutate.countDown();
        }
    }

    // UI-V10: stale read callback discarded when a newer household load is triggered
    @Test
    void uiV10StaleReadCallbackDiscardedOnHouseholdReload() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var firstStarted = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        VehicleViewRow oldRow = sampleRow(101L, 501L, 1001L, 2001L, 0L, "29A-OLD", VehicleType.MOTO, "HO-OLD", T_DEC_01, null);
        VehicleViewRow newRow = sampleRow(102L, 502L, 1002L, 2002L, 0L, "29B-NEW", VehicleType.CAR, "HO-NEW", T_CUTOFF, null);

        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                if ("HO-OLD".equals(maHo)) {
                    firstStarted.countDown();
                    try {
                        releaseFirst.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                    }
                    return VehicleResult.success(List.of(oldRow));
                }
                return VehicleResult.success(List.of(newRow));
            }
        };

        try {
            fx(() -> {
                ui = new VehicleController(() -> svc);
                textField(ui.view(), "#vehicleHouseholdInput").setText("HO-OLD");
                button(ui.view(), "#vehicleLoadButton").fire();
            });
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));

            runAndAwaitIdle(() -> {
                textField(ui.view(), "#vehicleHouseholdInput").setText("HO-NEW");
                button(ui.view(), "#vehicleLoadButton").fire();
            });
            releaseFirst.countDown();

            fx(() -> {
                TableView<VehicleViewRow> tbl = table(ui.view(), "#vehicleTable");
                assertEquals(1, tbl.getItems().size());
                assertEquals("HO-NEW", tbl.getItems().get(0).membershipRevision().maHo());
            });
        } finally {
            releaseFirst.countDown();
        }
    }

    // UI-V11: verified empty list distinguished from INCOMPLETE_DATA failure
    @Test
    void uiV11VerifiedEmptyDistinguishedFromIncompleteData() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var next = new AtomicReference<VehicleResult<List<VehicleViewRow>>>(VehicleResult.success(List.of()));
        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                return next.get();
            }
        };

        fx(() -> {
            ui = new VehicleController(() -> svc);
            textField(ui.view(), "#vehicleHouseholdInput").setText("HO-EMPTY");
        });
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleLoadButton").fire());
        fx(() -> assertTrue(label(ui.view(), "#vehicleMessage").getText().contains("0 phương tiện")));

        next.set(VehicleResult.failure(Status.INCOMPLETE_DATA, VehicleField.HOUSEHOLD));
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleLoadButton").fire());
        fx(() -> assertTrue(label(ui.view(), "#vehicleMessage").getText().contains("INCOMPLETE_DATA")));
    }

    // UI-V12: VehicleModule & close() cancel pending read task and disable controls
    @Test
    void uiV12CloseAndVehicleModuleLifecycleCancelReadTaskAndDisableControls() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        VehicleService svc = new StubVehicleService() {
            @Override
            public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
                started.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
                return VehicleResult.success(List.of());
            }
        };

        try {
            fx(() -> {
                module = VehicleModule.open(() -> svc);
                textField(module.view(), "#vehicleHouseholdInput").setText("HO-CLOSE");
                button(module.view(), "#vehicleLoadButton").fire();
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));

            fx(() -> {
                module.close();
                assertTrue(module.view().isDisable());
                assertFalse(module.busyProperty().get());
            });
        } finally {
            release.countDown();
        }
    }

    private void runAndAwaitIdle(Runnable fxTrigger) throws Exception {
        var idle = new CountDownLatch(1);
        fx(() -> {
            ChangeListener<Boolean> listener = new ChangeListener<>() {
                @Override
                public void changed(ObservableValue<? extends Boolean> obs, Boolean wasBusy, Boolean isBusy) {
                    if (Boolean.FALSE.equals(isBusy)) {
                        Platform.runLater(() -> {
                            if (!ui.busyProperty().get()) {
                                ui.busyProperty().removeListener(this);
                                idle.countDown();
                            }
                        });
                    }
                }
            };
            ui.busyProperty().addListener(listener);
            fxTrigger.run();
            if (!ui.busyProperty().get()) {
                Platform.runLater(() -> {
                    if (!ui.busyProperty().get()) {
                        ui.busyProperty().removeListener(listener);
                        idle.countDown();
                    }
                });
            }
        });
        assertTrue(idle.await(5, TimeUnit.SECONDS), "Timed out waiting for UI idle");
        fx(() -> assertFalse(ui.busyProperty().get()));
    }

    private static VehicleViewRow sampleRow(long vehicleId, long idRevId, long typeRevId, long memRevId,
            long version, String rawPlate, VehicleType type, String maHo, Instant validFrom, Instant validTo) {
        String canonical = VehiclePlate.canonicalize(rawPlate);
        return new VehicleViewRow(
                new VehicleIdentityRevision(idRevId, vehicleId, canonical, rawPlate, version, null, null, T_CREATED),
                new VehicleTypeRevision(typeRevId, vehicleId, type, validFrom, validTo, null, null, T_CREATED),
                new VehicleMembershipRevision(memRevId, vehicleId, maHo, validFrom, validTo, null, null, T_CREATED));
    }

    private static class StubVehicleService implements VehicleService {
        @Override
        public VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo) {
            return VehicleResult.success(List.of());
        }

        @Override
        public VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request) {
            return VehicleResult.failure(Status.SYSTEM_ERROR, VehicleField.NONE);
        }

        @Override
        public VehicleResult<VehicleViewRow> endMembership(VehicleEndRequest request) {
            return VehicleResult.failure(Status.SYSTEM_ERROR, VehicleField.NONE);
        }

        @Override
        public VehicleResult<VehicleViewRow> transfer(VehicleTransferRequest request) {
            return VehicleResult.failure(Status.SYSTEM_ERROR, VehicleField.NONE);
        }

        @Override
        public VehicleResult<VehicleViewRow> correct(VehicleCorrectRequest request) {
            return VehicleResult.failure(Status.SYSTEM_ERROR, VehicleField.NONE);
        }
    }

    private static class StubPrompter implements DialogPrompter {
        @Override public Optional<VehicleRegisterRequest> promptRegister(String defaultMaHo) { return Optional.empty(); }
        @Override public Optional<VehicleEndRequest> promptEnd(VehicleViewRow row) { return Optional.empty(); }
        @Override public Optional<VehicleTransferRequest> promptTransfer(VehicleViewRow row) { return Optional.empty(); }
        @Override public Optional<VehicleCorrectRequest> promptCorrect(VehicleViewRow row) { return Optional.empty(); }
    }

    private static Node node(Parent root, String selector) {
        Node found = root.lookup(selector);
        assertNotNull(found, "Missing node: " + selector);
        return found;
    }

    private static Label label(Parent root, String selector) { return (Label) node(root, selector); }
    private static TextField textField(Parent root, String selector) { return (TextField) node(root, selector); }
    private static Button button(Parent root, String selector) { return (Button) node(root, selector); }

    @SuppressWarnings("unchecked")
    private static <T> ComboBox<T> combo(Parent root, String selector) { return (ComboBox<T>) node(root, selector); }

    @SuppressWarnings("unchecked")
    private static <T> TableView<T> table(Parent root, String selector) { return (TableView<T>) node(root, selector); }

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
}
