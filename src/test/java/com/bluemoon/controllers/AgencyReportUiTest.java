package com.bluemoon.controllers;

import com.bluemoon.controllers.AgencyReportController.PreviewRowItem;
import com.bluemoon.models.Account;
import com.bluemoon.models.AgencyReportDocument;
import com.bluemoon.models.AgencyReportLimits;
import com.bluemoon.models.AgencyReportPreview;
import com.bluemoon.models.AgencyReportRequest;
import com.bluemoon.models.AgencyReportRow;
import com.bluemoon.models.AgencyReportScope;
import com.bluemoon.models.ResidenceStatus;
import com.bluemoon.models.Role;
import com.bluemoon.services.AgencyReportResult;
import com.bluemoon.services.AgencyReportResult.Field;
import com.bluemoon.services.AgencyReportResult.Status;
import com.bluemoon.services.AgencyReportService;
import com.bluemoon.services.FeeCategorySessionFixture;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Focused JavaFX UI tests for US-017 (AC01..AC04, T01..T12) using the approved mockable
 * {@link AgencyReportService} interface and synthetic-only fixtures.
 */
class AgencyReportUiTest {
    private static final Instant AS_OF = Instant.parse("2026-12-21T05:00:00Z");

    private AgencyReportController ui;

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
        if (ui != null) {
            AgencyReportController toClose = ui;
            ui = null;
            fx(toClose::close);
        }
        FeeCategorySessionFixture.use(null);
    }

    // AC01 / T01 / T02 / T03: initial empty scope, fixed receiver/purpose/reference, 5-field preview,
    // explicit resident selection, off-FX execution, and controlled internal HTML presentation.
    @Test
    void ac01HappyPathExplicitSelectionAndInternalHtmlViewer() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var previewThreadFx = new AtomicBoolean(true);
        var confirmThreadFx = new AtomicBoolean(true);
        var presentedDoc = new AtomicReference<MockDocument>();
        var createdServices = new AtomicInteger();

        var row1 = new AgencyReportRow(1001L, "Nguyen Synthetic A", "HO-001", "A101", ResidenceStatus.THUONG_TRU);
        var row2 = new AgencyReportRow(1002L, "Tran Synthetic B", "HO-001", "A101", ResidenceStatus.TAM_TRU);
        UUID token = UUID.randomUUID();

        Supplier<AgencyReportService> factory = () -> {
            createdServices.incrementAndGet();
            return new AgencyReportService() {
                @Override
                public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                    previewThreadFx.set(Platform.isFxApplicationThread());
                    return AgencyReportResult.success(new AgencyReportPreview(List.of(row1, row2), 2, AS_OF, token));
                }

                @Override
                public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                    confirmThreadFx.set(Platform.isFxApplicationThread());
                    assertEquals(token, request.previewToken());
                    assertEquals(List.of(1002L), request.selectedResidentCodes());
                    MockDocument doc = new MockDocument(buildStaticHtml(List.of(row2)), 1, AS_OF);
                    presentedDoc.set(doc);
                    return AgencyReportResult.success(doc);
                }

                @Override
                public AgencyReportResult<Boolean> close() {
                    return AgencyReportResult.success(true);
                }
            };
        };

        fx(() -> {
            ui = new AgencyReportController(factory);
            Parent root = ui.view();
            assertEquals("SYNTHETIC DEMO — Báo cáo nội bộ cung cấp thông tin cho cơ quan chức năng",
                    label(root, "#agencyReportBanner").getText());
            assertTrue(label(root, "#agencyReportReceiver").getText().contains(AgencyReportLimits.RECEIVER));
            assertTrue(label(root, "#agencyReportUnit").getText().contains(AgencyReportLimits.UNIT));
            assertTrue(label(root, "#agencyReportReference").getText().contains(AgencyReportLimits.REFERENCE));
            assertTrue(label(root, "#agencyReportPurpose").getText().contains(AgencyReportLimits.PURPOSE));

            // Initial empty scope and disabled confirm
            assertEquals("", textField(root, "#agencyReportHouseholdInput").getText());
            for (ResidenceStatus st : ResidenceStatus.values()) {
                assertFalse(checkBox(root, "#agencyReportStatus_" + st.name()).isSelected());
            }
            assertTrue(button(root, "#agencyReportConfirmButton").isDisabled());
            assertFalse(node(root, "#agencyReportViewer").isVisible());

            // Preview table has selection + exact 5 approved resident columns
            TableView<PreviewRowItem> table = table(root, "#agencyReportPreviewTable");
            assertEquals(List.of("Chọn", "Mã cư dân", "Họ và tên", "Mã hộ", "Mã căn hộ", "Trạng thái cư trú"),
                    table.getColumns().stream().map(c -> c.getText()).toList());

            textField(root, "#agencyReportHouseholdInput").setText("HO-001");
            checkBox(root, "#agencyReportStatus_THUONG_TRU").setSelected(true);
            checkBox(root, "#agencyReportStatus_TAM_TRU").setSelected(true);
            button(root, "#agencyReportPreviewButton").fire();
        });

        waitUntil(() -> fxGet(() -> !ui.busyProperty().get()
                && table(ui.view(), "#agencyReportPreviewTable").getItems().size() == 2));
        assertFalse(previewThreadFx.get(), "preview() must execute off FX thread");

        fx(() -> {
            Parent root = ui.view();
            TableView<PreviewRowItem> table = table(root, "#agencyReportPreviewTable");
            // Explicit selection required: initially none selected, confirm still disabled
            assertFalse(table.getItems().get(0).selectedProperty().get());
            assertFalse(table.getItems().get(1).selectedProperty().get());
            assertTrue(button(root, "#agencyReportConfirmButton").isDisabled());

            // Select only row 2
            table.getItems().get(1).selectedProperty().set(true);
            assertFalse(button(root, "#agencyReportConfirmButton").isDisabled());
            button(root, "#agencyReportConfirmButton").fire();
        });

        waitUntil(() -> fxGet(() -> !ui.busyProperty().get() && node(ui.view(), "#agencyReportViewer").isVisible()));
        assertFalse(confirmThreadFx.get(), "exportResidentsWithScope() must execute off FX thread");

        fx(() -> {
            Parent root = ui.view();
            TableView<?> viewerTable = table(root, "#agencyReportViewerTable");
            assertEquals(1, viewerTable.getItems().size());
            assertTrue(label(root, "#agencyReportViewerHeader").getText().contains("SYNTHETIC DEMO"));
            assertTrue(label(root, "#agencyReportViewerHeader").getText().contains(AgencyReportLimits.REFERENCE));
            assertEquals(4, createdServices.get());

            // Close report revokes document and clears viewer
            button(root, "#agencyReportCloseReportButton").fire();
            assertFalse(node(root, "#agencyReportViewer").isVisible());
            assertEquals(0, viewerTable.getItems().size());
            assertTrue(presentedDoc.get().isClosed());
        });
    }

    // AC02 / T04 / T05 / T06 / T07: invalid input, stale preview, error handling, CLEANUP_ERROR blocking
    @Test
    void ac02ValidationErrorsStalePreviewAndCleanupErrorBlocking() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var serviceCalls = new AtomicInteger();
        var nextConfirmStatus = new AtomicReference<>(Status.STALE_PREVIEW);
        var nextCloseStatus = new AtomicReference<>(Status.SUCCESS);
        var row1 = new AgencyReportRow(2001L, "Synthetic C", "HO-002", "B201", ResidenceStatus.THUONG_TRU);
        UUID token = UUID.randomUUID();

        Supplier<AgencyReportService> factory = () -> new AgencyReportService() {
            @Override
            public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                serviceCalls.incrementAndGet();
                return AgencyReportResult.success(new AgencyReportPreview(List.of(row1), 1, AS_OF, token));
            }

            @Override
            public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                serviceCalls.incrementAndGet();
                return AgencyReportResult.failure(nextConfirmStatus.get(), Field.PREVIEW_TOKEN);
            }

            @Override
            public AgencyReportResult<Boolean> close() {
                Status s = nextCloseStatus.get();
                return s == Status.SUCCESS ? AgencyReportResult.success(true)
                        : AgencyReportResult.failure(s, Field.DOCUMENT);
            }
        };

        fx(() -> {
            ui = new AgencyReportController(factory);
            Parent root = ui.view();
            // Empty household & status rejected without calling service
            button(root, "#agencyReportPreviewButton").fire();
            assertEquals(0, serviceCalls.get());
            assertTrue(label(root, "#agencyReportMessage").getText().contains("VALIDATION_ERROR"));

            // Duplicate household code rejected without calling service
            textField(root, "#agencyReportHouseholdInput").setText("HO-002, HO-002");
            checkBox(root, "#agencyReportStatus_THUONG_TRU").setSelected(true);
            button(root, "#agencyReportPreviewButton").fire();
            assertEquals(0, serviceCalls.get());

            // Valid scope calls preview
            textField(root, "#agencyReportHouseholdInput").setText("HO-002");
            button(root, "#agencyReportPreviewButton").fire();
        });

        waitUntil(() -> fxGet(() -> !ui.busyProperty().get()
                && table(ui.view(), "#agencyReportPreviewTable").getItems().size() == 1));

        fx(() -> {
            TableView<PreviewRowItem> previewTable = table(ui.view(), "#agencyReportPreviewTable");
            previewTable.getItems().get(0).selectedProperty().set(true);
            button(ui.view(), "#agencyReportConfirmButton").fire();
        });

        waitUntil(() -> fxGet(() -> !ui.busyProperty().get()
                && label(ui.view(), "#agencyReportMessage").getText().contains("STALE_PREVIEW")));

        fx(() -> {
            // STALE_PREVIEW clears stale preview & disables confirm
            assertEquals(0, table(ui.view(), "#agencyReportPreviewTable").getItems().size());
            assertTrue(button(ui.view(), "#agencyReportConfirmButton").isDisabled());

            // CLEANUP_ERROR on service rotation blocks view
            nextCloseStatus.set(Status.CLEANUP_ERROR);
            textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-003");
            assertTrue(ui.view().isDisable());
            assertTrue(label(ui.view(), "#agencyReportMessage").getText().contains("CLEANUP_ERROR"));
        });
    }

    // AC02 / T06 + P2: controlled viewer preserves escaped URL-like text and rejects unsafe HTML/external resources
    @Test
    void ac02ViewerPreservesEscapedUrlLikeTextAndRejectsUnsafeHtml() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        AgencyReportInternalViewer viewer = new AgencyReportInternalViewer();
        fx(() -> {
            var escapedRow = new AgencyReportRow(
                    2101L, "Nguyen https://demo.test &amp; &lt;unit&gt;", "HO-URL", "B101", ResidenceStatus.THUONG_TRU);
            String validHtml = buildStaticHtml(List.of(escapedRow));
            assertTrue(viewer.displayHtml(validHtml, 1, AS_OF, validHtml.getBytes(StandardCharsets.UTF_8).length));
            assertTrue(viewer.hasContent());
            TableView<?> viewerTable = (TableView<?>) viewer.view().lookup("#agencyReportViewerTable");
            assertEquals(1, viewerTable.getItems().size());
            assertTrue(viewerTable.getItems().get(0).toString().contains("https://demo.test & <unit>"));

            List<String> unsafeSamples = List.of(
                    buildRawHtmlWithBody("<script>alert(1)</script>"),
                    buildRawHtmlWithBody("<iframe src=\"https://evil.test\"></iframe>"),
                    buildRawHtmlWithBody("<a href=\"https://evil.test\">link</a>"),
                    buildRawHtmlWithBody("<img src=\"x\" onerror=\"alert(1)\">"),
                    "<!doctype html><html><head><meta charset=\"UTF-8\"><title>SYNTHETIC DEMO</title></head><body>"
                            + "<h1>SYNTHETIC DEMO</h1><p>" + AgencyReportLimits.REFERENCE + "</p>"
                            + "<table><tbody><tr><td>1</td><td>bad<tag</td><td>H</td><td>P</td><td>THUONG_TRU</td></tr></tbody></table></body></html>"
            );
            for (String unsafe : unsafeSamples) {
                boolean ok = viewer.displayHtml(unsafe, 1, AS_OF, unsafe.getBytes(StandardCharsets.UTF_8).length);
                assertFalse(ok, "Viewer must reject unsafe HTML: " + unsafe);
                assertFalse(viewer.hasContent());
            }
        });
    }

    // P1: document-close failure surfaces CLEANUP_ERROR and blocks subsequent generation
    @Test
    void p1DocumentCloseFailureBlocksSubsequentGeneration() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var row = new AgencyReportRow(2201L, "Synthetic Close Fail", "HO-CLOSE", "B202", ResidenceStatus.THUONG_TRU);
        UUID token = UUID.randomUUID();

        Supplier<AgencyReportService> factory = () -> new AgencyReportService() {
            @Override
            public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                return AgencyReportResult.success(new AgencyReportPreview(List.of(row), 1, AS_OF, token));
            }

            @Override
            public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                return AgencyReportResult.success(new MockDocument(buildStaticHtml(List.of(row)), 1, AS_OF) {
                    @Override
                    public void close() {
                        throw new IllegalStateException("close failed");
                    }
                });
            }

            @Override
            public AgencyReportResult<Boolean> close() {
                return AgencyReportResult.success(true);
            }
        };

        fx(() -> {
            ui = new AgencyReportController(factory);
            textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-CLOSE");
            checkBox(ui.view(), "#agencyReportStatus_THUONG_TRU").setSelected(true);
            button(ui.view(), "#agencyReportPreviewButton").fire();
        });

        waitUntil(() -> fxGet(() -> !ui.busyProperty().get()
                && table(ui.view(), "#agencyReportPreviewTable").getItems().size() == 1));

        fx(() -> {
            TableView<PreviewRowItem> previewTable = table(ui.view(), "#agencyReportPreviewTable");
            previewTable.getItems().get(0).selectedProperty().set(true);
            button(ui.view(), "#agencyReportConfirmButton").fire();
        });

        waitUntil(() -> fxGet(() -> !ui.busyProperty().get() && node(ui.view(), "#agencyReportViewer").isVisible()));

        fx(() -> {
            button(ui.view(), "#agencyReportCloseReportButton").fire();
            assertTrue(ui.view().isDisable());
            assertTrue(label(ui.view(), "#agencyReportMessage").getText().contains("CLEANUP_ERROR"));
            assertTrue(button(ui.view(), "#agencyReportPreviewButton").isDisabled());
            assertTrue(button(ui.view(), "#agencyReportConfirmButton").isDisabled());
        });
    }

    // P1: service cleanup failure during session invalidation surfaces CLEANUP_ERROR and blocks view
    @Test
    void p1ServiceCleanupFailureDuringSessionInvalidationSurfacesCleanupError() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        Supplier<AgencyReportService> factory = () -> new AgencyReportService() {
            @Override
            public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                return AgencyReportResult.failure(Status.NOT_FOUND, Field.SCOPE);
            }

            @Override
            public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                return AgencyReportResult.failure(Status.NOT_FOUND, Field.SCOPE);
            }

            @Override
            public AgencyReportResult<Boolean> close() {
                return AgencyReportResult.failure(Status.CLEANUP_ERROR, Field.DOCUMENT);
            }
        };

        fx(() -> ui = new AgencyReportController(factory));

        // Trigger session invalidation via logout
        FeeCategorySessionFixture.use(null);
        waitUntil(() -> fxGet(() -> ui.view().isDisable()));

        fx(() -> {
            String msg = label(ui.view(), "#agencyReportMessage").getText();
            assertTrue(msg.contains("CLEANUP_ERROR"), "Expected CLEANUP_ERROR, got: " + msg);
            assertFalse(msg.contains("Dữ liệu báo cáo đã được xóa"), "Must not claim cleanup success");
        });
    }

    // P1: late document-close failure after cancellation observer completes must still surface
    // CLEANUP_ERROR and block further generation in the replacement view.
    @Test
    void p1LateDocumentCloseFailureAfterCancellationObserverCompletesBlocksReplacementView() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var confirmStarted = new CountDownLatch(1);
        var releaseConfirm = new CountDownLatch(1);
        var observerCompleted = new CountDownLatch(1);
        var lateDocCloseAttempted = new CountDownLatch(1);
        var cleanupErrorObserved = new CountDownLatch(1);
        var events = Collections.synchronizedList(new ArrayList<String>());
        var previewCalls = new AtomicInteger();
        var confirmCalls = new AtomicInteger();
        var row = new AgencyReportRow(2301L, "Synthetic Late Fail", "HO-RACE", "B203", ResidenceStatus.THUONG_TRU);
        UUID token = UUID.randomUUID();

        Supplier<AgencyReportService> factory = () -> new AgencyReportService() {
            @Override
            public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                previewCalls.incrementAndGet();
                return AgencyReportResult.success(new AgencyReportPreview(List.of(row), 1, AS_OF, token));
            }

            @Override
            public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                confirmCalls.incrementAndGet();
                events.add("confirm-started");
                confirmStarted.countDown();
                // Cancellation calls task.cancel(true) and interrupts this worker; do not release
                // the delayed document until the test explicitly releases it after observer completion.
                long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                boolean interrupted = false;
                try {
                    while (releaseConfirm.getCount() > 0) {
                        long remainingNanos = deadlineNanos - System.nanoTime();
                        if (remainingNanos <= 0L) {
                            fail("Timed out waiting to release delayed document");
                        }
                        try {
                            if (releaseConfirm.await(remainingNanos, TimeUnit.NANOSECONDS)) {
                                break;
                            }
                        } catch (InterruptedException e) {
                            interrupted = true;
                        }
                    }
                } finally {
                    if (interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
                events.add("doc-returned");
                return AgencyReportResult.success(new MockDocument(buildStaticHtml(List.of(row)), 1, AS_OF) {
                    @Override
                    public void close() {
                        events.add("doc-close-failed");
                        lateDocCloseAttempted.countDown();
                        throw new IllegalStateException("late close failed");
                    }
                });
            }

            @Override
            public AgencyReportResult<Boolean> close() {
                return AgencyReportResult.success(true);
            }
        };

        try {
            // 1. Start report confirmation
            fx(() -> {
                ui = new AgencyReportController(factory);
                textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-RACE");
                checkBox(ui.view(), "#agencyReportStatus_THUONG_TRU").setSelected(true);
                button(ui.view(), "#agencyReportPreviewButton").fire();
            });

            waitUntil(() -> fxGet(() -> !ui.busyProperty().get()
                    && table(ui.view(), "#agencyReportPreviewTable").getItems().size() == 1));

            fx(() -> {
                TableView<PreviewRowItem> previewTable = table(ui.view(), "#agencyReportPreviewTable");
                previewTable.getItems().get(0).selectedProperty().set(true);
                button(ui.view(), "#agencyReportConfirmButton").fire();
            });
            assertTrue(confirmStarted.await(5, TimeUnit.SECONDS), "Confirm task did not start");

            // 2. Cancel/invalidate the operation while confirm is in flight and listen for observer + cleanup error
            fx(() -> {
                ui.busyProperty().addListener(new ChangeListener<>() {
                    @Override
                    public void changed(ObservableValue<? extends Boolean> obs, Boolean wasBusy, Boolean isBusy) {
                        if (Boolean.FALSE.equals(isBusy)) {
                            ui.busyProperty().removeListener(this);
                            events.add("observer-completed");
                            observerCompleted.countDown();
                        }
                    }
                });
                Label message = label(ui.view(), "#agencyReportMessage");
                message.textProperty().addListener(new ChangeListener<>() {
                    @Override
                    public void changed(ObservableValue<? extends String> obs, String oldText, String newText) {
                        if (newText != null && newText.contains("CLEANUP_ERROR")) {
                            message.textProperty().removeListener(this);
                            cleanupErrorObserved.countDown();
                        }
                    }
                });
                events.add("invalidate-issued");
                textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-NEXT");
            });

            // 3. Synchronize cancellation observer completion in the replacement view
            assertTrue(observerCompleted.await(5, TimeUnit.SECONDS), "Cancellation observer did not complete");
            fx(() -> {
                assertFalse(ui.busyProperty().get());
                assertFalse(ui.view().isDisable(), "Replacement view starts enabled before late cleanup failure");
            });

            int previewsBeforeLateFail = previewCalls.get();
            int confirmsBeforeLateFail = confirmCalls.get();

            // 4. Release the delayed document result only after observer completion and 5. Force document-close failure
            releaseConfirm.countDown();
            assertTrue(lateDocCloseAttempted.await(5, TimeUnit.SECONDS), "Delayed document close was not attempted");

            // 6. Assert CLEANUP_ERROR, ordering, and blocked subsequent generation in the replacement view
            assertTrue(cleanupErrorObserved.await(5, TimeUnit.SECONDS), "Late CLEANUP_ERROR was not surfaced");
            fx(() -> {
                assertTrue(ui.view().isDisable());
                assertTrue(label(ui.view(), "#agencyReportMessage").getText().contains("CLEANUP_ERROR"));
                assertTrue(button(ui.view(), "#agencyReportPreviewButton").isDisabled());
                assertTrue(button(ui.view(), "#agencyReportConfirmButton").isDisabled());
                assertTrue(button(ui.view(), "#agencyReportResetButton").isDisabled());
                assertFalse(node(ui.view(), "#agencyReportViewer").isVisible());

                button(ui.view(), "#agencyReportPreviewButton").fire();
                button(ui.view(), "#agencyReportConfirmButton").fire();
                assertEquals(previewsBeforeLateFail, previewCalls.get());
                assertEquals(confirmsBeforeLateFail, confirmCalls.get());
                events.add("cleanup-error-observed");
            });

            assertEquals(
                    List.of(
                            "confirm-started",
                            "invalidate-issued",
                            "observer-completed",
                            "doc-returned",
                            "doc-close-failed",
                            "cleanup-error-observed"),
                    events);
        } finally {
            releaseConfirm.countDown();
        }
    }

    // AC03 / T08 / T09 / T10: non-ADMIN denied, session relogin/logout invalidates,
    // and in-flight stale result is rejected and its document closed.
    @Test
    void ac03RbacDenialSessionInvalidationAndStaleResultRejection() throws Exception {
        // 1. Non-ADMIN cannot open controller
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var calls = new AtomicInteger();
        Supplier<AgencyReportService> unusedFactory = () -> {
            calls.incrementAndGet();
            return null;
        };
        fx(() -> {
            ui = new AgencyReportController(unusedFactory);
            assertTrue(ui.view().isDisable());
            assertEquals(0, calls.get());
            ui.close();
            ui = null;
        });

        // 2. Stale result rejection when filter changes while preview & confirm are in flight,
        // including actual late-confirmation document cleanup (T09) and same-user relogin
        FeeCategorySessionFixture.use(Role.ADMIN);
        var inFlightPreviewStarted = new CountDownLatch(1);
        var releaseInFlightPreview = new CountDownLatch(1);
        var inFlightConfirmStarted = new CountDownLatch(1);
        var releaseInFlightConfirm = new CountDownLatch(1);
        var lateDocClosed = new AtomicBoolean(false);
        var rowOld = new AgencyReportRow(3001L, "Old Synthetic", "HO-OLD", "C101", ResidenceStatus.THUONG_TRU);
        var rowNew = new AgencyReportRow(3002L, "New Synthetic", "HO-NEW", "C102", ResidenceStatus.THUONG_TRU);

        Supplier<AgencyReportService> factory = () -> new AgencyReportService() {
            @Override
            public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                if (scope.householdCodes().contains("HO-OLD")) {
                    inFlightPreviewStarted.countDown();
                    try {
                        releaseInFlightPreview.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                    }
                    return AgencyReportResult.success(
                            new AgencyReportPreview(List.of(rowOld), 1, AS_OF, UUID.randomUUID()));
                }
                return AgencyReportResult.success(
                        new AgencyReportPreview(List.of(rowNew), 1, AS_OF, UUID.randomUUID()));
            }

            @Override
            public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                inFlightConfirmStarted.countDown();
                try {
                    releaseInFlightConfirm.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
                return AgencyReportResult.success(new MockDocument(buildStaticHtml(List.of(rowNew)), 1, AS_OF) {
                    @Override
                    public void close() {
                        super.close();
                        lateDocClosed.set(true);
                    }
                });
            }

            @Override
            public AgencyReportResult<Boolean> close() {
                return AgencyReportResult.success(true);
            }
        };

        fx(() -> {
            ui = new AgencyReportController(factory);
            textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-OLD");
            checkBox(ui.view(), "#agencyReportStatus_THUONG_TRU").setSelected(true);
            button(ui.view(), "#agencyReportPreviewButton").fire();
        });

        assertTrue(inFlightPreviewStarted.await(5, TimeUnit.SECONDS));

        // Change filter while HO-OLD preview is still in flight -> invalidates old generation
        fx(() -> textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-NEW"));
        releaseInFlightPreview.countDown();

        // Wait for old task to finish; stale result must NOT populate table
        Thread.sleep(150);
        fx(() -> assertEquals(0, table(ui.view(), "#agencyReportPreviewTable").getItems().size()));

        // Run HO-NEW preview, select row, start confirm, and change filter while confirm is in flight
        fx(() -> button(ui.view(), "#agencyReportPreviewButton").fire());
        waitUntil(() -> fxGet(() -> !ui.busyProperty().get()
                && table(ui.view(), "#agencyReportPreviewTable").getItems().size() == 1));

        fx(() -> {
            TableView<PreviewRowItem> previewTable = table(ui.view(), "#agencyReportPreviewTable");
            previewTable.getItems().get(0).selectedProperty().set(true);
            button(ui.view(), "#agencyReportConfirmButton").fire();
        });

        assertTrue(inFlightConfirmStarted.await(5, TimeUnit.SECONDS));
        fx(() -> textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-NEWER"));
        releaseInFlightConfirm.countDown();

        // Late-confirmation document MUST be closed and NOT presented in viewer
        waitUntil(lateDocClosed::get);
        fx(() -> assertFalse(node(ui.view(), "#agencyReportViewer").isVisible()));

        // Same-user relogin (new sessionId) invalidates session
        FeeCategorySessionFixture.use(Role.ADMIN);
        waitUntil(() -> fxGet(() -> ui.view().isDisable()));
        fx(() -> {
            assertEquals(0, table(ui.view(), "#agencyReportPreviewTable").getItems().size());
            assertFalse(node(ui.view(), "#agencyReportViewer").isVisible());
        });
    }

    // AC04 / T11 / T12: verified empty disables confirmation; controller close revokes document & service
    @Test
    void ac04VerifiedEmptyDisablesConfirmAndCloseRevokesDocument() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var serviceClosed = new AtomicBoolean(false);

        Supplier<AgencyReportService> factory = () -> new AgencyReportService() {
            @Override
            public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                return AgencyReportResult.success(
                        new AgencyReportPreview(List.of(), 0, AS_OF, UUID.randomUUID()));
            }

            @Override
            public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                return AgencyReportResult.failure(Status.VALIDATION_ERROR, Field.SELECTION);
            }

            @Override
            public AgencyReportResult<Boolean> close() {
                serviceClosed.set(true);
                return AgencyReportResult.success(true);
            }
        };

        fx(() -> {
            ui = new AgencyReportController(factory);
            textField(ui.view(), "#agencyReportHouseholdInput").setText("HO-EMPTY");
            checkBox(ui.view(), "#agencyReportStatus_THUONG_TRU").setSelected(true);
            button(ui.view(), "#agencyReportPreviewButton").fire();
        });

        waitUntil(() -> fxGet(() -> !ui.busyProperty().get()
                && label(ui.view(), "#agencyReportPreviewMeta").getText().contains("Số dòng: 0")));

        fx(() -> {
            assertTrue(button(ui.view(), "#agencyReportConfirmButton").isDisabled());
            assertTrue(button(ui.view(), "#agencyReportSelectAllButton").isDisabled());
            ui.close();
            assertTrue(serviceClosed.get());
            assertTrue(ui.view().isDisable());
        });
    }

    private static String buildStaticHtml(List<AgencyReportRow> rows) {
        var sb = new StringBuilder();
        sb.append("<!doctype html><html><head><meta charset=\"UTF-8\"><title>SYNTHETIC DEMO</title></head><body>");
        sb.append("<h1>SYNTHETIC DEMO</h1><p>").append(AgencyReportLimits.RECEIVER).append(" / ")
                .append(AgencyReportLimits.UNIT).append("</p>");
        sb.append("<p>").append(AgencyReportLimits.REFERENCE).append(" / ")
                .append(AgencyReportLimits.PURPOSE).append("</p>");
        sb.append("<table><thead><tr><th>Resident code</th><th>Full name</th><th>Household code</th>"
                + "<th>Apartment code</th><th>Residence status</th></tr></thead><tbody>");
        for (AgencyReportRow row : rows) {
            sb.append("<tr><td>").append(row.residentCode())
                    .append("</td><td>").append(row.fullName())
                    .append("</td><td>").append(row.householdCode())
                    .append("</td><td>").append(row.apartmentCode())
                    .append("</td><td>").append(row.status().name())
                    .append("</td></tr>");
        }
        sb.append("</tbody></table></body></html>");
        return sb.toString();
    }

    private static String buildRawHtmlWithBody(String extraTag) {
        return "<!doctype html><html><head><meta charset=\"UTF-8\"><title>SYNTHETIC DEMO</title></head><body>"
                + "<h1>SYNTHETIC DEMO</h1><p>" + AgencyReportLimits.REFERENCE + "</p>"
                + extraTag
                + "<table><tbody><tr><td>1</td><td>A</td><td>H</td><td>P</td><td>THUONG_TRU</td></tr></tbody></table>"
                + "</body></html>";
    }

    private static class MockDocument implements AgencyReportDocument {
        private String html;
        private final int count;
        private final Instant asOf;
        private final int bytes;
        private boolean closed;

        MockDocument(String html, int count, Instant asOf) {
            this.html = html;
            this.count = count;
            this.asOf = asOf;
            this.bytes = html.getBytes(StandardCharsets.UTF_8).length;
        }

        @Override public int count() { return count; }
        @Override public Instant asOf() { return asOf; }
        @Override public int utf8Bytes() { return bytes; }
        @Override public boolean isClosed() { return closed; }

        @Override
        public void present(Consumer<String> internalViewer) {
            if (closed || html == null) {
                throw new IllegalStateException("closed");
            }
            internalViewer.accept(html);
        }

        @Override
        public void close() {
            closed = true;
            html = null;
        }
    }

    private static Node node(Parent root, String selector) {
        Node found = root.lookup(selector);
        assertNotNull(found, "Missing node: " + selector);
        return found;
    }

    private static Label label(Parent root, String selector) {
        return (Label) node(root, selector);
    }

    private static TextField textField(Parent root, String selector) {
        return (TextField) node(root, selector);
    }

    private static CheckBox checkBox(Parent root, String selector) {
        return (CheckBox) node(root, selector);
    }

    private static Button button(Parent root, String selector) {
        return (Button) node(root, selector);
    }

    @SuppressWarnings("unchecked")
    private static <T> TableView<T> table(Parent root, String selector) {
        return (TableView<T>) node(root, selector);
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

    private static <T> T fxGet(Supplier<T> supplier) throws Exception {
        var done = new CompletableFuture<T>();
        Platform.runLater(() -> {
            try {
                done.complete(supplier.get());
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        return done.get(10, TimeUnit.SECONDS);
    }

    private static void waitUntil(CheckedBooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        fail("Condition not met within 5 seconds");
    }

    @FunctionalInterface
    private interface CheckedBooleanSupplier {
        boolean getAsBoolean() throws Exception;
    }
}
