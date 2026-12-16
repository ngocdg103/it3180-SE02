package com.bluemoon.controllers;

import com.bluemoon.models.ContributionCampaign;
import com.bluemoon.models.Role;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.views.ContributionReportGateway;
import com.bluemoon.views.ContributionReportGateway.DetailRow;
import com.bluemoon.views.ContributionReportGateway.Filter;
import com.bluemoon.views.ContributionReportGateway.HouseholdGroup;
import com.bluemoon.views.ContributionReportGateway.Outcome;
import com.bluemoon.views.ContributionReportGateway.Report;
import com.bluemoon.views.ContributionReportGateway.Result;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * UI, strict validation, worker thread, and session-lifecycle tests for US-020 (WBS 2.4.4.2.2).
 * Uses injected test gateway fixtures only; no production wiring or US-020 DONE claim.
 */
class ContributionReportUiTest {
    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z"); // 2026-12-16 10:00 Asia/Bangkok
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ContributionReportController.ZONE);
    private static final ContributionCampaign CAMPAIGN = new ContributionCampaign(
            "C_A", "Quy Tet 2026", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
    private static final UUID UUID_1 = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID UUID_2 = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private ContributionReportController ui;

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
            var toClose = ui;
            ui = null;
            fx(toClose::close);
        }
        FeeCategorySessionFixture.use(null);
    }

    @Test
    void requiresFxThreadNonNullGatewayAndDeniesUnauthorizedSessionsBeforeGateway() throws Exception {
        var calls = new AtomicInteger();
        ContributionReportGateway gateway = filter -> {
            calls.incrementAndGet();
            return new Result(Outcome.SUCCESS, emptyReport(null));
        };

        // Off FX thread rejected
        FeeCategorySessionFixture.use(Role.ADMIN);
        assertThrows(IllegalStateException.class, () -> new ContributionReportController(gateway, FIXED_CLOCK));

        // Null gateway rejected (no fake production default)
        fx(() -> assertThrows(NullPointerException.class, () -> new ContributionReportController(null, FIXED_CLOCK)));

        // No session & RESIDENT denied without calling gateway
        for (Role role : new Role[]{null, Role.RESIDENT}) {
            FeeCategorySessionFixture.use(role);
            fx(() -> {
                ui = new ContributionReportController(gateway, FIXED_CLOCK);
                new Scene(ui.view(), 1100, 700);
                assertTrue(ui.isClosed());
                assertTrue(ui.view().isDisabled());
                this.<TextField>node("CampaignCode").setText("C_A");
                this.<Button>node("Load").fire();
                assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            });
            fx(ui::close);
            ui = null;
        }
        assertEquals(0, calls.get());
    }

    @Test
    void loadsReportOffFxThreadFormats20DigitBigDecimalAndClearsOnFilterChangeOrReset() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var seenFilter = new AtomicReference<Filter>();
        var calls = new AtomicInteger();
        var d1 = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("9999999999999999999"));
        var d2 = new DetailRow(UUID_2, "C_A", "H2", LocalDate.of(2026, 12, 16), BigDecimal.ONE);
        var sum20 = new BigDecimal("10000000000000000000");
        var report = new Report(CAMPAIGN, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 16), null, NOW,
                sum20, 2L, 2L,
                List.of(new HouseholdGroup("H1", 1L, new BigDecimal("9999999999999999999")),
                        new HouseholdGroup("H2", 1L, BigDecimal.ONE)),
                List.of(d1, d2));

        open(filter -> {
            assertFalse(Platform.isFxApplicationThread(), "Gateway must not run on JavaFX thread");
            seenFilter.set(filter);
            calls.incrementAndGet();
            return new Result(Outcome.SUCCESS, report);
        });

        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<TextField>node("FromDate").setText("2026-12-01");
            this.<TextField>node("ToDate").setText("2026-12-16");
            this.<Button>node("Load").fire();
        });
        waitIdle();

        assertEquals(1, calls.get());
        assertEquals(new Filter("C_A", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 16), null), seenFilter.get());
        fx(() -> {
            assertEquals("Tổng tiền: 10,000,000,000,000,000,000 VNĐ", this.<Label>node("TotalAmount").getText());
            assertEquals("Số giao dịch: 2", this.<Label>node("TransactionCount").getText());
            assertEquals("Số hộ đóng góp: 2", this.<Label>node("HouseholdCount").getText());
            assertEquals(2, this.<TableView<HouseholdGroup>>node("HouseholdTable").getItems().size());
            assertEquals(2, this.<TableView<DetailRow>>node("DetailTable").getItems().size());
            // PII-free detail table has exactly 5 columns (UUID, campaign, household, paidOn, amount)
            assertEquals(5, this.<TableView<DetailRow>>node("DetailTable").getColumns().size());

            // Changing any filter clears previous totals and rows immediately
            this.<TextField>node("HouseholdCode").setText("H1");
            assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            assertEquals("Số giao dịch: —", this.<Label>node("TransactionCount").getText());
            assertTrue(this.<TableView<HouseholdGroup>>node("HouseholdTable").getItems().isEmpty());
            assertTrue(this.<TableView<DetailRow>>node("DetailTable").getItems().isEmpty());

            // Reset clears inputs without calling gateway
            this.<Button>node("Reset").fire();
            assertEquals("", this.<TextField>node("CampaignCode").getText());
            assertEquals("", this.<TextField>node("FromDate").getText());
            assertEquals("", this.<TextField>node("ToDate").getText());
            assertEquals("", this.<TextField>node("HouseholdCode").getText());
        });
        assertEquals(1, calls.get());
    }

    @Test
    void emptySuccessShowsZeroButErrorsAndExceptionsClearDisplayWithoutSecretLeak() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var nextResult = new AtomicReference<>(new Result(Outcome.SUCCESS, emptyReport("H3")));
        var shouldThrow = new AtomicBoolean(false);

        open(filter -> {
            if (shouldThrow.get()) {
                throw new IllegalStateException("jdbc:mysql://secret-password-123");
            }
            return nextResult.get();
        });

        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<TextField>node("HouseholdCode").setText("H3");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        fx(() -> {
            assertEquals("Tổng tiền: 0 VNĐ", this.<Label>node("TotalAmount").getText());
            assertEquals("Số giao dịch: 0", this.<Label>node("TransactionCount").getText());
            assertEquals("Số hộ đóng góp: 0", this.<Label>node("HouseholdCount").getText());
            assertTrue(this.<Label>node("Message").getText().contains("Không có giao dịch"));
        });

        for (Outcome failure : List.of(
                Outcome.VALIDATION_ERROR, Outcome.NOT_FOUND, Outcome.INCOMPLETE_DATA,
                Outcome.DENIED, Outcome.SYSTEM_ERROR)) {
            nextResult.set(new Result(failure, null));
            fx(() -> this.<Button>node("Load").fire());
            waitIdle();
            fx(() -> {
                assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
                assertEquals("Số giao dịch: —", this.<Label>node("TransactionCount").getText());
                assertEquals("Số hộ đóng góp: —", this.<Label>node("HouseholdCount").getText());
                assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
            });
        }

        // Null gateway result and runtime exception never leak secrets or show 0
        nextResult.set(null);
        fx(() -> this.<Button>node("Load").fire());
        waitIdle();
        fx(() -> assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText()));

        shouldThrow.set(true);
        fx(() -> this.<Button>node("Load").fire());
        waitIdle();
        fx(() -> {
            assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            assertFalse(this.<Label>node("Message").getText().contains("secret-password"));
        });
    }

    @Test
    void strictValidationRejectsBadDatesHalfPairsFutureAndBadCodesBeforeGateway() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var calls = new AtomicInteger();
        var seen = new AtomicReference<Filter>();

        open(filter -> {
            calls.incrementAndGet();
            seen.set(filter);
            return new Result(Outcome.SUCCESS, emptyReport(null));
        });

        List<String[]> invalidInputs = List.of(
                new String[]{"", "", "", ""},
                new String[]{" C_A", "", "", ""},
                new String[]{"C_A ", "", "", ""},
                new String[]{"x".repeat(21), "", "", ""},
                new String[]{"C_A;DROP", "", "", ""},
                new String[]{"C_A", "2026-12-01", "", ""},          // half pair
                new String[]{"C_A", "", "2026-12-16", ""},          // half pair
                new String[]{"C_A", "2025-02-29", "2025-03-01", ""},// invalid non-leap date
                new String[]{"C_A", "2026-12-16", "2026-12-01", ""},// from > to
                new String[]{"C_A", "2026-12-01", "2026-12-17", ""},// future to > today
                new String[]{"C_A", "0999-12-31", "2026-12-01", ""},// year < 1000
                new String[]{"C_A", " 2026-12-01", "2026-12-16", ""},// padded date
                new String[]{"C_A", "", "", " "},                   // blank household
                new String[]{"C_A", "", "", " H1"},                 // leading space
                new String[]{"C_A", "", "", "H".repeat(21)}         // > 20 chars
        );

        for (String[] input : invalidInputs) {
            fx(() -> {
                this.<TextField>node("CampaignCode").setText(input[0]);
                this.<TextField>node("FromDate").setText(input[1]);
                this.<TextField>node("ToDate").setText(input[2]);
                this.<TextField>node("HouseholdCode").setText(input[3]);
                this.<Button>node("Load").fire();
                assertFalse(ui.busyProperty().get(), "Invalid input must not start worker");
                assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            });
        }
        assertEquals(0, calls.get());

        // Leap day 2024-02-29 is accepted by strict ISO parser
        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<TextField>node("FromDate").setText("2024-02-29");
            this.<TextField>node("ToDate").setText("2024-02-29");
            this.<TextField>node("HouseholdCode").setText("");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        assertEquals(1, calls.get());
        assertEquals(new Filter("C_A", LocalDate.of(2024, 2, 29), LocalDate.of(2024, 2, 29), null), seen.get());
    }

    @Test
    void loadingPreventsDoubleSubmitAndFilterChangeOrCloseDiscardsStaleResult() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var sampleRow = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("100000"));
        var loadedReport = new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("100000"), 1L, 1L,
                List.of(new HouseholdGroup("H1", 1L, new BigDecimal("100000"))),
                List.of(sampleRow));

        open(filter -> {
            calls.incrementAndGet();
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return new Result(Outcome.SUCCESS, loadedReport);
        });

        try {
            fx(() -> {
                this.<TextField>node("CampaignCode").setText("C_A");
                this.<Button>node("Load").fire();
                this.<Button>node("Load").fire(); // ignored while busy
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            fx(() -> {
                assertTrue(ui.busyProperty().get());
                assertTrue(this.<ProgressIndicator>node("Progress").isVisible());
                assertTrue(this.<Button>node("Load").isDisabled());
                // Mutate filter while worker is in flight -> invalidates stale response
                this.<TextField>node("HouseholdCode").setText("H2");
            });
            release.countDown();
            waitIdle();
            assertEquals(1, calls.get());
            fx(() -> {
                assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
                assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
            });
        } finally {
            release.countDown();
        }
    }

    @Test
    void logoutSameUserReloginAndRoleChangeClearOldDataAndDiscardInFlightResult() throws Exception {
        var sampleRow = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("100000"));
        var loadedReport = new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("100000"), 1L, 1L,
                List.of(new HouseholdGroup("H1", 1L, new BigDecimal("100000"))),
                List.of(sampleRow));

        // 1) Logout clears previously loaded data and disables view
        FeeCategorySessionFixture.use(Role.ADMIN);
        open(filter -> new Result(Outcome.SUCCESS, loadedReport));
        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        fx(() -> assertEquals("Tổng tiền: 100,000 VNĐ", this.<Label>node("TotalAmount").getText()));

        FeeCategorySessionFixture.use(null);
        waitUntil(() -> ui.isClosed());
        fx(() -> {
            assertTrue(ui.view().isDisabled());
            assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
            assertEquals("", this.<TextField>node("CampaignCode").getText());
        });
        fx(ui::close);
        ui = null;

        // 2) Same-account logout + relogin during in-flight query discards stale result
        FeeCategorySessionFixture.use(Role.ADMIN);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        open(filter -> {
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return new Result(Outcome.SUCCESS, loadedReport);
        });
        try {
            fx(() -> {
                this.<TextField>node("CampaignCode").setText("C_A");
                this.<Button>node("Load").fire();
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            // Logout and re-login same ADMIN user (advances SessionContext sessionId!)
            FeeCategorySessionFixture.use(null);
            FeeCategorySessionFixture.use(Role.ADMIN);
            waitUntil(() -> ui.isClosed());
            release.countDown();
            waitIdle();
            fx(() -> {
                assertTrue(ui.view().isDisabled());
                assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
                assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
            });
        } finally {
            release.countDown();
        }
        fx(ui::close);
        ui = null;

        // 3) Switching session from ADMIN to ACCOUNTANT also clears and closes the old view
        FeeCategorySessionFixture.use(Role.ADMIN);
        open(filter -> new Result(Outcome.SUCCESS, loadedReport));
        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        fx(() -> assertEquals("Tổng tiền: 100,000 VNĐ", this.<Label>node("TotalAmount").getText()));

        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        waitUntil(() -> ui.isClosed());
        fx(() -> {
            assertTrue(ui.view().isDisabled());
            assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
        });
    }

    @Test
    void gatewayDtosEnforceInvariantsAndRejectFailurePayloads() {
        var row = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("50000"));
        var empty = emptyReport(null);

        assertThrows(IllegalArgumentException.class, () -> new Result(Outcome.INCOMPLETE_DATA, empty));
        assertThrows(IllegalArgumentException.class, () -> new Result(Outcome.SUCCESS, null));
        assertThrows(IllegalArgumentException.class, () -> new Report(
                CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("100000"), 2L, 1L,
                List.of(new HouseholdGroup("H1", 2L, new BigDecimal("100000"))),
                List.of(row, row)));

        var mutableDetails = new ArrayList<>(List.of(row));
        var report = new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("50000"), 1L, 1L,
                List.of(new HouseholdGroup("H1", 1L, new BigDecimal("50000"))),
                mutableDetails);
        mutableDetails.clear();
        assertEquals(1, report.details().size());
        assertThrows(UnsupportedOperationException.class, () -> report.details().clear());
        assertThrows(UnsupportedOperationException.class, () -> report.households().clear());
    }

    @Test
    void sameAccountLogoutReloginAfterLoadClearsOldReportImmediately() throws Exception {
        var row = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("100000"));
        var loaded = new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("100000"), 1L, 1L,
                List.of(new HouseholdGroup("H1", 1L, new BigDecimal("100000"))),
                List.of(row));

        FeeCategorySessionFixture.use(Role.ADMIN);
        open(filter -> new Result(Outcome.SUCCESS, loaded));
        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<Button>node("Load").fire();
        });
        waitIdle();
        fx(() -> assertEquals("Tổng tiền: 100,000 VNĐ", this.<Label>node("TotalAmount").getText()));

        // Logout and immediately re-login the exact same ADMIN account (advances sessionId)
        FeeCategorySessionFixture.use(null);
        FeeCategorySessionFixture.use(Role.ADMIN);
        waitUntil(() -> ui.isClosed());
        fx(() -> {
            assertTrue(ui.view().isDisabled());
            assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            assertEquals("Số giao dịch: —", this.<Label>node("TransactionCount").getText());
            assertTrue(this.<TableView<?>>node("HouseholdTable").getItems().isEmpty());
            assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
            assertEquals("", this.<TextField>node("CampaignCode").getText());
        });
    }

    @Test
    void roleChangeWhileWorkerInFlightDiscardsResponseForBothAccountantAndResident() throws Exception {
        var row = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("100000"));
        var loaded = new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("100000"), 1L, 1L,
                List.of(new HouseholdGroup("H1", 1L, new BigDecimal("100000"))),
                List.of(row));

        for (Role switchedRole : List.of(Role.ACCOUNTANT, Role.RESIDENT)) {
            FeeCategorySessionFixture.use(Role.ADMIN);
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            open(filter -> {
                entered.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return new Result(Outcome.SUCCESS, loaded);
            });
            try {
                fx(() -> {
                    this.<TextField>node("CampaignCode").setText("C_A");
                    this.<Button>node("Load").fire();
                });
                assertTrue(entered.await(5, TimeUnit.SECONDS));

                // Change role while worker thread is still executing gateway call
                FeeCategorySessionFixture.use(switchedRole);
                waitUntil(() -> ui.isClosed());
                release.countDown();
                waitIdle();
                fx(() -> {
                    assertTrue(ui.view().isDisabled());
                    assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
                    assertTrue(this.<TableView<?>>node("HouseholdTable").getItems().isEmpty());
                    assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
                });
            } finally {
                release.countDown();
                fx(ui::close);
                ui = null;
            }
        }
    }

    @Test
    void resultReturningAfterModuleCloseOnFxOrBackgroundThreadIsDiscarded() throws Exception {
        var row = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("100000"));
        var loaded = new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("100000"), 1L, 1L,
                List.of(new HouseholdGroup("H1", 1L, new BigDecimal("100000"))),
                List.of(row));

        for (boolean closeOnFxThread : List.of(true, false)) {
            FeeCategorySessionFixture.use(Role.ACCOUNTANT);
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            open(filter -> {
                entered.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return new Result(Outcome.SUCCESS, loaded);
            });
            try {
                fx(() -> {
                    this.<TextField>node("CampaignCode").setText("C_A");
                    this.<Button>node("Load").fire();
                });
                assertTrue(entered.await(5, TimeUnit.SECONDS));

                if (closeOnFxThread) {
                    fx(ui::close);
                } else {
                    ui.close(); // called off FX thread, as a host module teardown might do
                }
                release.countDown();
                waitIdle();
                fx(() -> {
                    assertTrue(ui.isClosed());
                    assertTrue(ui.view().isDisabled());
                    assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
                    assertEquals("Số giao dịch: —", this.<Label>node("TransactionCount").getText());
                    assertTrue(this.<TableView<?>>node("HouseholdTable").getItems().isEmpty());
                    assertTrue(this.<TableView<?>>node("DetailTable").getItems().isEmpty());
                });
            } finally {
                release.countDown();
                fx(ui::close);
                ui = null;
            }
        }
    }

    @Test
    void dateAndHouseholdBoundaryValidationAcceptsValidEdgesAndRejectsMalformed() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var calls = new AtomicInteger();
        var lastFilter = new AtomicReference<Filter>();
        open(filter -> {
            calls.incrementAndGet();
            lastFilter.set(filter);
            return new Result(Outcome.SUCCESS, emptyReport(filter.householdCode()));
        });

        // Malformed dates and household codes rejected before gateway
        List<String[]> invalid = List.of(
                new String[]{"C_A", "2026-04-31", "2026-05-01", ""}, // April has 30 days
                new String[]{"C_A", "2026-13-01", "2026-12-16", ""}, // invalid month
                new String[]{"C_A", "2026-1-1", "2026-12-16", ""},   // non-ISO single digits
                new String[]{"C_A", "2026-12-01 ", "2026-12-16", ""},// trailing space on date
                new String[]{"C_A", "2026-12-01", "2026-12-16 ", ""},// trailing space on toDate
                new String[]{"C_A", "", "", "H1 "},                  // trailing space on household
                new String[]{"C_A", "", "", " H1"},                  // leading space on household
                new String[]{"C_A", "", "", "\u2000H1"}              // Unicode leading whitespace on household
        );
        for (String[] input : invalid) {
            fx(() -> {
                this.<TextField>node("CampaignCode").setText(input[0]);
                this.<TextField>node("FromDate").setText(input[1]);
                this.<TextField>node("ToDate").setText(input[2]);
                this.<TextField>node("HouseholdCode").setText(input[3]);
                this.<Button>node("Load").fire();
                assertFalse(ui.busyProperty().get(), "Invalid input must not start worker");
                assertEquals("Tổng tiền: —", this.<Label>node("TotalAmount").getText());
            });
        }
        assertEquals(0, calls.get());

        // Valid boundaries: from == to == today (2026-12-16) and exact 20-char household code
        String household20 = "H1234567890123456789";
        assertEquals(20, household20.length());
        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<TextField>node("FromDate").setText("2026-12-16");
            this.<TextField>node("ToDate").setText("2026-12-16");
            this.<TextField>node("HouseholdCode").setText(household20);
            this.<Button>node("Load").fire();
        });
        waitIdle();
        assertEquals(1, calls.get());
        assertEquals(new Filter("C_A", LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 16), household20),
                lastFilter.get());
    }

    @Test
    void detailTableExcludesPayerAndNoteAndHouseholdTablePreservesAscendingOrder() throws Exception {
        // DetailRow contract strictly excludes payer/note/PII fields
        var components = java.util.Arrays.stream(DetailRow.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName)
                .toList();
        assertEquals(List.of("requestId", "campaignCode", "householdCode", "paidOn", "amount"), components);

        // Unsorted household groups rejected by Report invariant
        var dH1 = new DetailRow(UUID_1, "C_A", "H1", LocalDate.of(2026, 12, 1), new BigDecimal("10000"));
        var dH2 = new DetailRow(UUID_2, "C_A", "H2", LocalDate.of(2026, 12, 2), new BigDecimal("20000"));
        assertThrows(IllegalArgumentException.class, () -> new Report(
                CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("30000"), 2L, 2L,
                List.of(new HouseholdGroup("H2", 1L, new BigDecimal("20000")),
                        new HouseholdGroup("H1", 1L, new BigDecimal("10000"))),
                List.of(dH1, dH2)));

        // UI renders householdTable in ascending householdCode order and detailTable with zero PII columns
        UUID u3 = UUID.fromString("33333333-3333-4333-8333-333333333333");
        UUID u4 = UUID.fromString("44444444-4444-4444-8444-444444444444");
        var dH10 = new DetailRow(u3, "C_A", "H10", LocalDate.of(2026, 12, 3), new BigDecimal("30000"));
        var dH3 = new DetailRow(u4, "C_A", "H3", LocalDate.of(2026, 12, 4), new BigDecimal("40000"));
        var orderedReport = new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), null, NOW,
                new BigDecimal("100000"), 4L, 4L,
                List.of(
                        new HouseholdGroup("H1", 1L, new BigDecimal("10000")),
                        new HouseholdGroup("H10", 1L, new BigDecimal("30000")),
                        new HouseholdGroup("H2", 1L, new BigDecimal("20000")),
                        new HouseholdGroup("H3", 1L, new BigDecimal("40000"))),
                List.of(dH1, dH2, dH10, dH3));

        FeeCategorySessionFixture.use(Role.ADMIN);
        open(filter -> new Result(Outcome.SUCCESS, orderedReport));
        fx(() -> {
            this.<TextField>node("CampaignCode").setText("C_A");
            this.<Button>node("Load").fire();
        });
        waitIdle();

        fx(() -> {
            var groupTable = this.<TableView<HouseholdGroup>>node("HouseholdTable");
            assertEquals(List.of("H1", "H10", "H2", "H3"),
                    groupTable.getItems().stream().map(HouseholdGroup::householdCode).toList());

            var detailTable = this.<TableView<DetailRow>>node("DetailTable");
            var titles = detailTable.getColumns().stream()
                    .map(javafx.scene.control.TableColumn::getText)
                    .toList();
            assertEquals(List.of("Mã giao dịch (UUID)", "Mã đợt", "Mã hộ", "Ngày nộp", "Số tiền (VNĐ)"), titles);
            for (String title : titles) {
                String lower = title.toLowerCase(java.util.Locale.ROOT);
                assertFalse(lower.contains("người nộp") || lower.contains("payer")
                        || lower.contains("ghi chú") || lower.contains("note")
                        || lower.contains("cccd") || lower.contains("xuất") || lower.contains("export"),
                        "Unexpected PII/export column: " + title);
            }
        });
    }

    private static Report emptyReport(String householdFilter) {
        return new Report(CAMPAIGN, CAMPAIGN.startsOn(), CAMPAIGN.endsOn(), householdFilter, NOW,
                BigDecimal.ZERO, 0L, 0L, List.of(), List.of());
    }

    private void open(ContributionReportGateway gateway) throws Exception {
        fx(() -> {
            ui = new ContributionReportController(gateway, FIXED_CLOCK);
            new Scene(ui.view(), 1100, 720);
            ui.view().applyCss();
        });
    }

    @SuppressWarnings("unchecked")
    private <T> T node(String suffix) {
        return (T) ui.view().lookup("#report" + suffix);
    }

    private void waitIdle() throws Exception {
        waitUntil(() -> {
            var b = new AtomicBoolean();
            fx(() -> b.set(ui.busyProperty().get()));
            return !b.get();
        });
    }

    private static void waitUntil(Check condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (condition.ok()) {
                return;
            }
            Thread.sleep(15);
        }
        fail("Timed out waiting for FX condition");
    }

    @FunctionalInterface
    private interface Check {
        boolean ok() throws Exception;
    }

    private static void fx(Runnable action) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        try {
            done.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof Error err) {
                throw err;
            }
            if (ex.getCause() instanceof RuntimeException re) {
                throw re;
            }
            throw ex;
        }
    }
}
