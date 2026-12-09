package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.*;

/** US-004 UI against a scripted ResidenceService; the real Service path is ResidenceUiIntegratedMySqlIT (#48). */
class ResidenceChangeUiTest {
    private static final String HOUSE = "HK-0101";
    private static final Resident HEAD = new Resident(1, HOUSE, "Nguyễn Văn An", LocalDate.of(1980, 1, 1), Gender.NAM,
            "001080000001", RelationToHead.CHU_HO, LocalDate.of(2023, 6, 1));
    private static final Resident WIFE = new Resident(2, HOUSE, "Trần Thị Bình", LocalDate.of(1982, 2, 2), Gender.NU,
            "001082000002", RelationToHead.VO, LocalDate.of(2023, 6, 1));
    private static final Resident SON = new Resident(3, HOUSE, "Nguyễn Văn Cường", LocalDate.of(2010, 3, 3), Gender.NAM,
            null, RelationToHead.CON, LocalDate.of(2023, 6, 1));

    private final Map<Long, ResidenceHistory> histories = new HashMap<>();
    private final List<ResidenceChangeForm> recorded = new CopyOnWriteArrayList<>();
    private final AtomicInteger historyFailures = new AtomicInteger();
    private final Set<Long> unverified = ConcurrentHashMap.newKeySet();
    private final List<ResidenceCorrectionForm> corrections = new CopyOnWriteArrayList<>();
    private final List<ResidenceNewResidentForm> registrations = new CopyOnWriteArrayList<>();
    private final Map<Long, ResidenceVerificationStatus> verifications = new ConcurrentHashMap<>();
    private Function<ResidenceNewResidentForm, ResidentResult<ResidenceChange>> registrar;
    private volatile Function<Long, ResidentResult<ResidenceHistory>> historyRule;
    private final List<Resident> household = new CopyOnWriteArrayList<>(List.of(HEAD, WIFE, SON));
    private Function<ResidenceChangeForm, ResidentResult<ResidenceChange>> recorder;
    private final List<ResidenceCorrectionForm> previews = new CopyOnWriteArrayList<>();
    private volatile Function<ResidenceCorrectionForm, ResidentResult<ResidenceCorrectionPreview>> previewRule;
    private volatile Function<ResidenceCorrectionForm, ResidentResult<ResidenceChange>> corrector;
    private final List<String> candidateCalls = new CopyOnWriteArrayList<>();
    private volatile Function<Long, ResidentResult<List<Long>>> candidates; // AC14 record path
    private ResidenceChangeController controller;
    private Stage stage;
    private volatile boolean busy;

    @BeforeAll static void toolkit() throws Exception {
        var ready = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); ready.complete(null); }); }
        catch (IllegalStateException started) { ready.complete(null); }
        ready.get(10, TimeUnit.SECONDS);
    }

    private static ResidenceChange event(long id, long who, ResidenceEventType type, String day,
                                         ResidenceStatus before, ResidenceStatus after) {
        return new ResidenceChange(id, who, type, LocalDate.parse(day), before, after, null, null, null, null,
                Instant.parse(day + "T02:00:00Z"), "admin");
    }

    private final ResidenceService residence = new ResidenceService() {
        @Override public ResidentResult<ResidenceHistory> history(long id) {
            new RoleBasedAuthorizationService(null).requirePermission(Permission.RESIDENT_PROFILE_VIEW); // as the real Service
            if (historyFailures.getAndDecrement() > 0) { throw new IllegalStateException("db down"); }
            if (historyRule != null) { return historyRule.apply(id); }
            if (unverified.contains(id)) {
                return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Chưa có mốc BASELINE được BQT xác nhận.",
                        Map.of("baseline", "Chưa có mốc BASELINE được BQT xác nhận."));
            }
            return ResidentResult.success("Đã tải lịch sử biến động.", histories.get(id));
        }
        @Override public ResidentResult<ResidenceChange> record(ResidenceChangeForm form) {
            recorded.add(form);
            return recorder.apply(form);
        }
        @Override public ResidentResult<List<Long>> headCandidates(long id, ResidenceEventType type, String day) {
            candidateCalls.add(id + "/" + type.name() + "/" + day);
            return candidates.apply(id);
        }
        @Override public ResidentResult<ResidenceCorrectionPreview> previewCorrection(ResidenceCorrectionForm form) {
            previews.add(form);
            return previewRule.apply(form);
        }
        @Override public ResidentResult<ResidenceChange> correct(ResidenceCorrectionForm form) {
            corrections.add(form);
            if (corrector != null) return corrector.apply(form);
            return ResidentResult.success("Đã ghi đính chính.", new ResidenceChange(98, 1, form.correctedEventType(),
                    LocalDate.parse(form.effectiveDate()), ResidenceStatus.THUONG_TRU, ResidenceStatus.TAM_VANG, form.sourceHousehold(),
                    form.targetHousehold(), form.correctsEventId(), form.reason(), Instant.parse("2026-12-01T02:00:00Z"), "admin"));
        }
        @Override public ResidentResult<ResidenceChange> register(ResidenceNewResidentForm form) {
            registrations.add(form);
            return registrar.apply(form);
        }
        @Override public ResidentResult<ResidenceVerification> verification(long id) {
            var status = verifications.getOrDefault(id, ResidenceVerificationStatus.VERIFIED_BQT);
            return ResidentResult.success("ok", new ResidenceVerification(id, status, "BQT-REF-" + id, "a".repeat(64), "bqt"));
        }
    };

    private final ResidentService residents = new ResidentService() {
        @Override public ResidentResult<Resident> createForHousehold(ResidentForm form, Long confirm) { throw new UnsupportedOperationException(); }
        @Override public ResidentResult<HouseholdMembers> getHousehold(String maHo) {
            return ResidentResult.success("Đã tải " + household.size() + " nhân khẩu của hộ " + maHo, new HouseholdMembers(maHo, household));
        }
    };

    @BeforeEach void open() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        histories.put(1L, new ResidenceHistory(HEAD, ResidenceStatus.THUONG_TRU, List.of(
                event(12, 1, ResidenceEventType.TRO_LAI, "2025-03-01", ResidenceStatus.TAM_VANG, ResidenceStatus.THUONG_TRU),
                event(11, 1, ResidenceEventType.TAM_VANG, "2025-01-10", ResidenceStatus.THUONG_TRU, ResidenceStatus.TAM_VANG))));
        histories.put(2L, new ResidenceHistory(WIFE, ResidenceStatus.TAM_VANG, List.of(
                event(21, 2, ResidenceEventType.TAM_VANG, "2026-11-02", ResidenceStatus.THUONG_TRU, ResidenceStatus.TAM_VANG))));
        histories.put(3L, new ResidenceHistory(SON, ResidenceStatus.THUONG_TRU, List.of()));
        previewRule = form -> ResidentResult.success("ok", new ResidenceCorrectionPreview(List.of(new ResidenceCorrectionPreview.Household(HOUSE,
                snapshots(HEAD, WIFE, SON), after(1, 2, 3), 1L, List.of(2L, 3L)))));
        registrar = form -> ResidentResult.failure(ResidentResult.Status.SYSTEM_ERROR, "not scripted", Map.of());
        candidates = id -> ResidentResult.success("Đã tải người thay chủ hộ đủ điều kiện.", List.of(2L, 3L));
        recorder = form -> ResidentResult.success("Đã ghi nhận biến động cư trú.",
                event(99, form.maNhanKhau(), form.loaiSuKien(), "2026-12-01", ResidenceStatus.THUONG_TRU, ResidenceStatus.DA_CHUYEN_DI));
        fx(() -> {
            controller = new ResidenceChangeController(residence, residents, HOUSE, value -> busy = value);
            var scene = new Scene(controller.view(), 1180, 760);
            scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/com/bluemoon/views/bluemoon-theme.css")).toExternalForm());
            controller.view().getStyleClass().addAll("bm-ui", "bm-module-host");
            stage = new Stage(); stage.setScene(scene); stage.show();
        });
        until(() -> !busy && members().getItems().size() == 3);
    }

    @AfterEach void close() throws Exception {
        fx(() -> { controller.close(); stage.close(); closeDialogs(); });
        FeeCategorySessionFixture.use(null);
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private static void fx(Runnable work) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> { try { work.run(); done.complete(null); } catch (Throwable e) { done.completeExceptionally(e); } });
        done.get(15, TimeUnit.SECONDS);
    }

    private static void until(BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < end) {
            boolean[] ok = {false};
            fx(() -> ok[0] = condition.getAsBoolean());
            if (ok[0]) return;
            Thread.sleep(15);
        }
        fail("UI timed out");
    }

    private Node node(String id) { return stage.getScene().lookup("#" + id); }
    @SuppressWarnings("unchecked") private ListView<Resident> members() { return (ListView<Resident>) node("residenceMembers"); }
    @SuppressWarnings("unchecked") private TableView<ResidenceChange> table() { return (TableView<ResidenceChange>) node("residenceHistory"); }
    @SuppressWarnings("unchecked") private ComboBox<ResidenceEventType> eventBox() { return (ComboBox<ResidenceEventType>) node("residenceEvent"); }
    @SuppressWarnings("unchecked") private ComboBox<Resident> replacementBox() { return (ComboBox<Resident>) node("residenceReplacement"); }
    private String text(String id) { return ((Label) node(id)).getText(); }

    private void select(Resident resident) throws Exception {
        fx(() -> members().getSelectionModel().select(resident));
        until(() -> !busy && text("residenceCurrentStatus").startsWith("Trạng thái hiện tại"));
    }

    private static Optional<DialogPane> dialog() {
        return Window.getWindows().stream().filter(Window::isShowing).map(w -> w.getScene().getRoot())
                .filter(DialogPane.class::isInstance).map(DialogPane.class::cast).findFirst();
    }

    private static void closeDialogs() {
        for (var w : List.copyOf(Window.getWindows())) { if (w.getScene() != null && w.getScene().getRoot() instanceof DialogPane) ((Stage) w).close(); }
    }

    private void answer(ButtonType button) throws Exception {
        until(() -> dialog().isPresent());
        fx(() -> ((Button) dialog().orElseThrow().lookupButton(button)).fire());
    }

    // ---- tests -----------------------------------------------------------------------------------------------

    @Test void selectingAResidentShowsTheirHistoryNewestFirstAndCurrentStatus() throws Exception {
        fx(() -> assertTrue(((Label) table().getPlaceholder()).getText().contains("Chọn một cư dân")));
        select(HEAD);
        fx(() -> {
            assertEquals("Trạng thái hiện tại: Thường trú", text("residenceCurrentStatus"));
            assertEquals(List.of(12L, 11L), table().getItems().stream().map(ResidenceChange::id).toList());
        });
        select(SON);
        fx(() -> {
            assertTrue(table().getItems().isEmpty());
            assertEquals("Chưa có biến động nào được ghi nhận.", ((Label) table().getPlaceholder()).getText());
        });
    }

    @Test void eventChoicesFollowTheApprovedTransitionTable() throws Exception {
        select(WIFE); // TAM_VANG
        fx(() -> assertEquals(List.of(ResidenceEventType.TRO_LAI, ResidenceEventType.CHUYEN_DI, ResidenceEventType.MAT,
                ResidenceEventType.DINH_CHINH), eventBox().getItems()));
        histories.put(3L, new ResidenceHistory(SON, ResidenceStatus.DA_MAT, List.of()));
        select(SON);
        fx(() -> assertEquals(List.of(ResidenceEventType.DINH_CHINH), eventBox().getItems()));
    }

    @Test void serviceValidationIsShownUnderTheFieldAndInputIsKept() throws Exception {
        recorder = form -> ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Dữ liệu không hợp lệ.",
                Map.of("ma_chu_ho_moi", "Hộ còn người: phải chọn chủ hộ thay thế."));
        select(HEAD);
        fx(() -> { eventBox().setValue(ResidenceEventType.CHUYEN_DI); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2025, 6, 1)); });
        until(() -> !busy && !replacementBox().getItems().isEmpty()); // the form is locked while candidates load
        fx(() -> click("recordResidenceChange"));
        answer(ButtonType.OK);
        until(() -> !busy && !text("residenceError_ma_chu_ho_moi").isEmpty());
        fx(() -> {
            assertTrue(text("residenceError_ma_chu_ho_moi").contains("chủ hộ thay thế"));
            assertEquals("Dữ liệu không hợp lệ.", text("residenceFormMessage"));
            assertEquals(ResidenceEventType.CHUYEN_DI, eventBox().getValue());
            assertEquals(LocalDate.of(2025, 6, 1), ((DatePicker) node("residenceDate")).getValue());
        });
        assertEquals("2025-06-01", recorded.get(0).ngayHieuLuc());
    }

    @Test void datesAfterTodayOrBeforeTheLatestEventAreRejectedBeforeSending() throws Exception {
        select(HEAD); // latest event 01/03/2025
        fx(() -> { eventBox().setValue(ResidenceEventType.TAM_VANG); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2025, 2, 28)); click("recordResidenceChange"); });
        fx(() -> {
            assertEquals("Ngày hiệu lực không được trước sự kiện cuối (01/03/2025).", text("residenceError_ngay_hieu_luc"));
            assertTrue(dialog().isEmpty());
            ((DatePicker) node("residenceDate")).setValue(LocalDate.now(java.time.ZoneId.of("Asia/Bangkok")).plusDays(1));
            click("recordResidenceChange");
        });
        fx(() -> {
            assertEquals("Ngày hiệu lực không được sau hôm nay.", text("residenceError_ngay_hieu_luc"));
            assertTrue(dialog().isEmpty());
            eventBox().setValue(ResidenceEventType.DINH_CHINH); // a correction may move a past date, never past today
            table().getSelectionModel().select(1);
            ((DatePicker) node("residenceDate")).setValue(LocalDate.now(java.time.ZoneId.of("Asia/Bangkok")).plusDays(1));
            click("recordResidenceChange");
        });
        fx(() -> {
            assertEquals("Ngày hiệu lực không được sau hôm nay.", text("residenceError_ngay_hieu_luc"));
            assertTrue(dialog().isEmpty());
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2025, 1, 9));
            click("recordResidenceChange");
        });
        answer(ButtonType.CANCEL);
        assertTrue(recorded.isEmpty());
        assertTrue(corrections.isEmpty());
    }

    @Test void headTransferSendsTargetAndReplacementThenReloadsWithoutTheMovedResident() throws Exception {
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.CHUYEN_HO);
            assertFalse(node("residenceTarget").isDisabled());
            assertFalse(replacementBox().isDisabled());
            assertTrue(node("residenceNewStatus").isDisabled());
            ((TextField) node("residenceTarget")).setText("HK-0508");
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1));
        });
        until(() -> !busy && !replacementBox().getItems().isEmpty());
        fx(() -> { replacementBox().setValue(WIFE); click("recordResidenceChange"); });
        household.remove(HEAD);
        answer(ButtonType.OK);
        until(() -> !busy && members().getItems().size() == 2);
        var form = recorded.get(0);
        assertEquals(1, form.maNhanKhau());
        assertEquals(ResidenceEventType.CHUYEN_HO, form.loaiSuKien());
        assertEquals("HK-0508", form.maHoDich());
        assertEquals(2L, form.maChuHoMoi());
        assertNull(form.trangThaiMoi());
        fx(() -> {
            assertTrue(((Label) table().getPlaceholder()).getText().contains("đã chuyển khỏi hộ"));
            assertEquals("Đã ghi nhận biến động cư trú.", text("residenceStatus"));
        });
    }

    @Test void replacementIsOnlyOfferedWhenTheHeadLeaves() throws Exception {
        select(SON);
        fx(() -> { eventBox().setValue(ResidenceEventType.CHUYEN_DI); assertTrue(replacementBox().isDisabled()); });
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.TAM_VANG); assertTrue(replacementBox().isDisabled());
            eventBox().setValue(ResidenceEventType.MAT); assertFalse(replacementBox().isDisabled());
            assertTrue(replacementBox().getItems().isEmpty()); // nothing until the date is known
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1));
        });
        until(() -> !busy && !replacementBox().getItems().isEmpty());
        fx(() -> assertEquals(List.of(WIFE, SON), replacementBox().getItems()));
    }

    /** AC14 record path: only headCandidates() are offered, never preselected, reloaded when the event or date changes. */
    @Test void recordOffersOnlyServiceCandidatesAndReloadsThemWhenInputsChange() throws Exception {
        candidates = id -> ResidentResult.success("Đã tải người thay chủ hộ đủ điều kiện.", List.of(3L)); // WIFE is TAM_VANG
        select(HEAD);
        fx(() -> { eventBox().setValue(ResidenceEventType.MAT); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1)); });
        until(() -> !busy && !replacementBox().getItems().isEmpty());
        fx(() -> {
            assertEquals(List.of(SON), replacementBox().getItems());
            assertNull(replacementBox().getValue());
            assertEquals("", text("residenceCandidatesHint"));
            replacementBox().setValue(SON);
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 2));
            assertNull(replacementBox().getValue()); // the old pick is void for a new date
        });
        until(() -> !busy && !replacementBox().getItems().isEmpty());
        fx(() -> eventBox().setValue(ResidenceEventType.CHUYEN_DI));
        until(() -> !busy && !replacementBox().getItems().isEmpty());
        assertEquals(List.of("1/MAT/2026-12-01", "1/MAT/2026-12-02", "1/CHUYEN_DI/2026-12-02"), candidateCalls);
        select(SON);
        fx(() -> { eventBox().setValue(ResidenceEventType.CHUYEN_DI); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1)); });
        assertEquals(3, candidateCalls.size()); // not a head: no candidate lookup
    }

    @Test void recordWithoutEligibleCandidateSaysSoAndOffersNobody() throws Exception {
        candidates = id -> ResidentResult.success("Đã tải người thay chủ hộ đủ điều kiện.", List.of());
        select(HEAD);
        fx(() -> { eventBox().setValue(ResidenceEventType.CHUYEN_DI); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1)); });
        until(() -> !busy && !text("residenceCandidatesHint").isEmpty());
        fx(() -> {
            assertTrue(replacementBox().getItems().isEmpty());
            assertTrue(text("residenceCandidatesHint").startsWith("Không có người đủ điều kiện thay chủ hộ."));
        });
    }

    @Test void candidateLookupErrorsAreShownInVietnamese() throws Exception {
        candidates = id -> ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Chưa có lịch sử được xác minh.",
                Map.of(ResidenceErrors.BASELINE, "Chưa có lịch sử được xác minh."));
        select(HEAD);
        fx(() -> { eventBox().setValue(ResidenceEventType.MAT); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1)); });
        until(() -> !busy && !text("residenceFormMessage").isEmpty());
        fx(() -> { assertEquals("Chưa có lịch sử được xác minh.", text("residenceFormMessage")); assertTrue(replacementBox().getItems().isEmpty()); });
    }

    /** AC14/AC05: a stale version keeps the input, shows the Vietnamese message, voids the pick and reloads candidates. */
    @Test void staleVersionOnRecordKeepsInputAndReloadsCandidates() throws Exception {
        recorder = form -> ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, ResidenceErrors.STALE,
                Map.of(ResidenceErrors.VERSION, ResidenceErrors.STALE));
        select(HEAD);
        fx(() -> { eventBox().setValue(ResidenceEventType.MAT); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1)); });
        until(() -> !busy && !replacementBox().getItems().isEmpty());
        candidates = id -> ResidentResult.success("Đã tải người thay chủ hộ đủ điều kiện.", List.of(2L)); // SON's status changed meanwhile
        fx(() -> { replacementBox().setValue(SON); click("recordResidenceChange"); });
        answer(ButtonType.OK);
        until(() -> !busy && candidateCalls.size() == 2 && replacementBox().getItems().equals(List.of(WIFE)));
        fx(() -> {
            assertEquals(3L, recorded.get(0).maChuHoMoi());
            assertEquals(ResidenceErrors.STALE, text("residenceFormMessage"));
            assertNull(replacementBox().getValue());
            assertEquals(ResidenceEventType.MAT, eventBox().getValue()); // input kept
            assertEquals(LocalDate.of(2026, 12, 1), ((DatePicker) node("residenceDate")).getValue());
        });
    }

    @Test void cancellingTheConfirmationSendsNothing() throws Exception {
        select(SON);
        fx(() -> { eventBox().setValue(ResidenceEventType.TAM_VANG); click("recordResidenceChange"); });
        answer(ButtonType.CANCEL);
        until(() -> dialog().isEmpty());
        assertTrue(recorded.isEmpty());
    }

    @Test void doubleSubmitWhileSavingRecordsOnce() throws Exception {
        var gate = new CountDownLatch(1);
        recorder = form -> {
            try { gate.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return ResidentResult.success("Đã ghi nhận biến động cư trú.", event(99, 3, ResidenceEventType.TAM_VANG, "2026-12-01",
                    ResidenceStatus.THUONG_TRU, ResidenceStatus.TAM_VANG));
        };
        select(SON);
        fx(() -> { eventBox().setValue(ResidenceEventType.TAM_VANG); click("recordResidenceChange"); });
        answer(ButtonType.OK);
        until(() -> busy);
        fx(() -> { assertTrue(node("recordResidenceChange").isDisabled()); click("recordResidenceChange"); });
        gate.countDown();
        until(() -> !busy && text("residenceStatus").contains("Đã ghi nhận"));
        assertEquals(1, recorded.size());
    }

    @SuppressWarnings("unchecked")
    @Test void correctionSendsOnlyTheAllowlistThroughCorrectPrefilledFromTheOriginal() throws Exception {
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.DINH_CHINH);
            assertTrue(text("residenceCorrection").contains("Chọn dòng"));
            click("recordResidenceChange"); // no row yet: refused in the UI
            assertEquals("Chọn dòng cần đính chính trong bảng lịch sử.", text("residenceError_dinh_chinh"));
            assertFalse(node("residenceCorrectedType").isDisabled());
            assertFalse(node("residenceSource").isDisabled());
            assertTrue(node("residenceNewStatus").isDisabled());
            table().getSelectionModel().select(1); // #11 TAM_VANG 10/01/2025
            assertTrue(text("residenceCorrection").startsWith("#11"));
            var type = (ComboBox<ResidenceEventType>) node("residenceCorrectedType");
            assertEquals(ResidenceEventType.TAM_VANG, type.getValue());
            assertFalse(type.getItems().contains(ResidenceEventType.BASELINE));
            assertFalse(type.getItems().contains(ResidenceEventType.DINH_CHINH));
            assertEquals(LocalDate.of(2025, 1, 10), ((DatePicker) node("residenceDate")).getValue());
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2025, 1, 12));
            ((TextField) node("residenceNote")).setText("Nhập nhầm ngày");
            assertTrue(replacementBox().isDisabled()); // heads are chosen per household in the preview, not here
            click("recordResidenceChange");
        });
        until(() -> !busy && dialog().map(d -> d.lookup("#reconcileSave") != null).orElse(false));
        assertEquals(new ResidenceCorrectionForm(11, ResidenceEventType.TAM_VANG, "2025-01-12", "", "", "Nhập nhầm ngày", null), previews.get(0));
        fx(() -> { tick("reconcileConfirm_" + HOUSE); save().fire(); });
        until(() -> !busy && !corrections.isEmpty());
        assertTrue(recorded.isEmpty()); // never record(DINH_CHINH)
        assertEquals(new ResidenceCorrectionForm(11, ResidenceEventType.TAM_VANG, "2025-01-12", "", "", "Nhập nhầm ngày", null,
                Map.of(HOUSE, new ResidenceHeadConfirmation(snapshots(HEAD, WIFE, SON), 1L, true))), corrections.get(0));
    }

    @Test void eligibilityAndOtherUnplacedServiceErrorsAreShownInTheMessage() throws Exception {
        recorder = form -> ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Không ghi được biến động.",
                Map.of("eligibility", "Chưa có quyết định PO cho người thay đang tạm vắng."));
        select(HEAD);
        fx(() -> { eventBox().setValue(ResidenceEventType.MAT); replacementBox().setValue(WIFE); click("recordResidenceChange"); });
        answer(ButtonType.OK);
        until(() -> !busy && text("residenceFormMessage").contains("PO"));
        fx(() -> assertEquals("Không ghi được biến động. Chưa có quyết định PO cho người thay đang tạm vắng.", text("residenceFormMessage")));
    }

    @Test void verificationBannerNeverCallsSyntheticDataABqtVerification() throws Exception {
        verifications.put(1L, ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY);
        verifications.put(2L, ResidenceVerificationStatus.UNVERIFIED);
        verifications.put(3L, ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT);
        select(HEAD);
        fx(() -> assertEquals("Dữ liệu MÔ PHỎNG, chỉ dùng kiểm thử: KHÔNG phải xác minh BQT.", text("residenceVerification")));
        select(WIFE);
        fx(() -> assertTrue(text("residenceVerification").startsWith("Chưa xác minh")));
        select(SON);
        fx(() -> assertTrue(text("residenceVerification").startsWith("Cư dân mới")));
        verifications.put(1L, ResidenceVerificationStatus.VERIFIED_BQT);
        select(HEAD);
        fx(() -> assertEquals("Đã xác minh: mốc BASELINE có chứng cứ BQT (BQT-REF-1).", text("residenceVerification")));
    }

    @SuppressWarnings("unchecked")
    @Test void newPersonIsRegisteredInOneCallWithAStableRequestIdAndSelectedAfterwards() throws Exception {
        var baby = new Resident(4, HOUSE, "Nguyễn Bé", LocalDate.of(2026, 12, 1), Gender.NU, null, RelationToHead.CON, LocalDate.of(2026, 12, 1));
        registrar = form -> registrations.size() == 1
                ? ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Dữ liệu không hợp lệ.", Map.of("ho_ten", "Vui lòng nhập họ tên."))
                : ResidentResult.success("Đã đăng ký cư dân mới.", event(41, 4, ResidenceEventType.SINH, "2026-12-01", null, ResidenceStatus.THUONG_TRU));
        histories.put(4L, new ResidenceHistory(baby, ResidenceStatus.THUONG_TRU,
                List.of(event(41, 4, ResidenceEventType.SINH, "2026-12-01", null, ResidenceStatus.THUONG_TRU))));
        verifications.put(4L, ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT);
        fx(() -> click("residenceRegister"));
        until(() -> dialog().isPresent());
        fx(() -> {
            var pane = dialog().orElseThrow();
            ((ComboBox<ResidenceEventType>) pane.lookup("#registerEvent")).setValue(ResidenceEventType.SINH);
            ((DatePicker) pane.lookup("#registerDate")).setValue(LocalDate.of(2026, 12, 1));
            ((TextField) pane.lookup("#registerBirth")).setText("2026-12-01");
            ((ComboBox<Gender>) pane.lookup("#registerGender")).setValue(Gender.NU);
            ((ComboBox<RelationToHead>) pane.lookup("#registerRelation")).setValue(RelationToHead.CON);
            ((Button) pane.lookup("#registerSave")).fire();
        });
        until(() -> !busy && dialog().map(p -> !((Label) p.lookup("#registerError_ho_ten")).getText().isEmpty()).orElse(false));
        household.add(baby);
        fx(() -> {
            var pane = dialog().orElseThrow();
            ((TextField) pane.lookup("#registerName")).setText("Nguyễn Bé");
            ((Button) pane.lookup("#registerSave")).fire();
        });
        until(() -> !busy && dialog().isEmpty() && text("residenceCurrentStatus").startsWith("Trạng thái hiện tại"));
        assertEquals(2, registrations.size());
        var sent = registrations.get(1);
        assertEquals(registrations.get(0).requestId(), sent.requestId()); // same dialog = same idempotency key
        assertEquals(UUID.fromString(sent.requestId()).toString(), sent.requestId());
        assertEquals(new ResidentForm(HOUSE, "Nguyễn Bé", "2026-12-01", Gender.NU, "", RelationToHead.CON, "2026-12-01"), sent.resident());
        assertEquals(ResidenceEventType.SINH, sent.eventType());
        assertEquals("2026-12-01", sent.effectiveDate());
        assertTrue(recorded.isEmpty());
        fx(() -> {
            assertEquals(4, members().getSelectionModel().getSelectedItem().maNhanKhau());
            assertEquals("Đã đăng ký cư dân mới.", text("residenceStatus"));
        });
    }

    @Test void otherHistoryValidationErrorsAreNotShownAsUnverified() throws Exception {
        historyRule = id -> ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Mã nhân khẩu không hợp lệ.", Map.of("ma_nhan_khau", "x"));
        fx(() -> members().getSelectionModel().select(HEAD));
        until(() -> !busy && text("residenceStatus").contains("không hợp lệ"));
        fx(() -> {
            assertEquals("", text("residenceCurrentStatus"));
            assertFalse(node("residenceRetry").isVisible());
            assertTrue(node("recordResidenceChange").isDisabled());
        });
    }

    @Test void loadErrorShowsRetryWhichReloadsTheHistory() throws Exception {
        historyFailures.set(1);
        fx(() -> members().getSelectionModel().select(HEAD));
        until(() -> !busy && node("residenceRetry").isVisible());
        fx(() -> { assertTrue(text("residenceStatus").contains("Không tải")); assertTrue(table().getItems().isEmpty()); click("residenceRetry"); });
        until(() -> !busy && table().getItems().size() == 2);
        fx(() -> assertFalse(node("residenceRetry").isVisible()));
    }

    @Test void accountantCanReadHistoryButCannotRecord() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        select(HEAD);
        fx(() -> {
            assertEquals(2, table().getItems().size());
            assertTrue(node("recordResidenceChange").isDisabled());
            assertTrue(text("residenceFormMessage").contains("Chỉ ADMIN"));
            assertTrue(node("residenceRegister").isDisabled());
        });
        assertTrue(recorded.isEmpty());
    }

    @Test void residentWithoutBaselineIsShownAsUnverifiedAndCannotBeRecorded() throws Exception {
        unverified.add(3L);
        verifications.put(3L, ResidenceVerificationStatus.UNVERIFIED);
        histories.put(1L, new ResidenceHistory(HEAD, ResidenceStatus.THUONG_TRU, List.of(
                event(31, 1, ResidenceEventType.BASELINE, "2026-12-01", null, ResidenceStatus.THUONG_TRU))));
        fx(() -> members().getSelectionModel().select(SON));
        until(() -> !busy && text("residenceCurrentStatus").startsWith("Lịch sử chưa xác minh"));
        fx(() -> {
            assertEquals("Chưa xác minh: chưa có chứng cứ BQT hợp lệ cho mốc BASELINE.", text("residenceVerification"));
            assertTrue(table().getItems().isEmpty());
            assertTrue(((Label) table().getPlaceholder()).getText().contains("BASELINE"));
            assertFalse(node("residenceRetry").isVisible()); // retrying cannot verify history
            assertTrue(node("recordResidenceChange").isDisabled());
            assertTrue(eventBox().getItems().isEmpty());
        });
        select(HEAD);
        fx(() -> {
            assertEquals("Trạng thái hiện tại: Thường trú", text("residenceCurrentStatus"));
            assertTrue(text("residenceVerification").startsWith("Đã xác minh"));
            assertEquals("Mốc BASELINE (migration)", table().getColumns().get(1).getCellData(0));
            assertFalse(eventBox().getItems().contains(ResidenceEventType.BASELINE));
        });
    }

    @Test void correctionRowShowsBeforeAndAfterAndTheOriginalStaysMarked() throws Exception {
        var fix = new ResidenceChange(13, 1, ResidenceEventType.TAM_VANG, LocalDate.parse("2025-01-12"), ResidenceStatus.THUONG_TRU,
                ResidenceStatus.TAM_VANG, null, null, 11L, "Nhập nhầm ngày", Instant.parse("2025-03-02T02:00:00Z"), "admin");
        histories.put(1L, new ResidenceHistory(HEAD, ResidenceStatus.THUONG_TRU, List.of(fix,
                event(12, 1, ResidenceEventType.TRO_LAI, "2025-03-01", ResidenceStatus.TAM_VANG, ResidenceStatus.THUONG_TRU),
                event(11, 1, ResidenceEventType.TAM_VANG, "2025-01-10", ResidenceStatus.THUONG_TRU, ResidenceStatus.TAM_VANG))));
        select(HEAD);
        fx(() -> {
            assertEquals("Đính chính #11: Tạm vắng", table().getColumns().get(1).getCellData(0));
            assertEquals("Tạm vắng (đã đính chính bởi #13)", table().getColumns().get(1).getCellData(2));
            table().getSelectionModel().select(0);
            assertEquals("Trước (#11): Tạm vắng · 10/01/2025 · hộ — → —\nSau (#13): Tạm vắng · 12/01/2025 · hộ — → — · lý do: Nhập nhầm ngày",
                    text("residenceCorrectionDetail"));
            table().getSelectionModel().select(1);
            assertEquals("", text("residenceCorrectionDetail"));
        });
    }

    @Test void callerWithoutViewPermissionGetsTheServiceRefusalWithoutRetry() throws Exception {
        FeeCategorySessionFixture.use(Role.RESIDENT);
        fx(() -> members().getSelectionModel().select(HEAD));
        until(() -> !busy && text("residenceStatus").contains("không có quyền"));
        fx(() -> {
            assertFalse(node("residenceRetry").isVisible());
            assertTrue(table().getItems().isEmpty());
            assertTrue(node("recordResidenceChange").isDisabled());
        });
        assertTrue(recorded.isEmpty());
    }

    private void click(String id) { ((Button) node(id)).fire(); }

    private static List<ResidentSnapshot> snapshots(Resident... people) {
        return Arrays.stream(people).map(r -> new ResidentSnapshot(r, 5)).toList();
    }
    private static List<ResidenceCorrectionPreview.Member> after(long... ids) {
        return Arrays.stream(ids).mapToObj(id -> new ResidenceCorrectionPreview.Member(id, ResidenceStatus.THUONG_TRU)).toList();
    }
    private static Node inDialog(String id) { return dialog().orElseThrow().lookup("#" + id); }
    private static String dialogText(String id) { return ((Label) inDialog(id)).getText(); }
    private static void tick(String id) { ((CheckBox) inDialog(id)).setSelected(true); }
    private static Button save() { return (Button) inDialog("reconcileSave"); }

    /** Selects HEAD, picks the original #11 and asks for the preview: the reconciliation dialog opens. */
    private void startCorrection() throws Exception {
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.DINH_CHINH);
            table().getSelectionModel().select(1);
            ((TextField) node("residenceSource")).setText(HOUSE);
            ((TextField) node("residenceTarget")).setText("HK-0508");
            click("recordResidenceChange");
        });
        until(() -> !busy && dialog().map(d -> d.lookup("#reconcileSave") != null).orElse(false));
    }

    // ---- AC14..AC17: previewCorrection -> explicit per-household confirmation -> correct() --------------------

    private static final Resident OTHER_HEAD = new Resident(7, "HK-0508", "Lê Văn Đức", LocalDate.of(1975, 5, 5), Gender.NAM,
            "001075000007", RelationToHead.CHU_HO, LocalDate.of(2023, 6, 1));

    @Test void ac16TwoAffectedHouseholdsEachNeedTheirOwnChoiceAndConfirmation() throws Exception {
        var source = new ResidenceCorrectionPreview.Household(HOUSE, snapshots(HEAD, WIFE, SON), after(2, 3), null, List.of(2L)); // SON ineligible
        var target = new ResidenceCorrectionPreview.Household("HK-0508", snapshots(OTHER_HEAD), after(7, 1), 7L, List.of(7L));
        var emptied = new ResidenceCorrectionPreview.Household("HK-0303", snapshots(), List.of(), null, List.of());
        previewRule = form -> ResidentResult.success("ok", new ResidenceCorrectionPreview(List.of(source, target, emptied)));
        startCorrection();
        assertEquals(1, previews.size());
        assertNull(previews.get(0).replacementHead()); // never the legacy single-head argument
        assertTrue(previews.get(0).householdConfirmations().isEmpty());
        fx(() -> {
            assertTrue(dialogText("reconcileState_" + HOUSE).contains("không còn hợp lệ"));
            assertTrue(dialogText("reconcileState_HK-0508").contains("giữ nguyên: Lê Văn Đức"));
            assertTrue(dialogText("reconcileState_HK-0303").contains("không còn người"));
            @SuppressWarnings("unchecked") var pick = (ComboBox<Long>) inDialog("reconcileHead_" + HOUSE);
            assertEquals(List.of(2L), pick.getItems()); // AC14: only server-computed eligible candidates
            assertNull(pick.getValue());                // never silently preselected
            assertTrue(save().isDisabled());
            tick("reconcileConfirm_" + HOUSE); tick("reconcileConfirm_HK-0508"); tick("reconcileConfirm_HK-0303");
            assertTrue(save().isDisabled());            // a confirmed household without a chosen head is not enough
            pick.setValue(2L);
            ((CheckBox) inDialog("reconcileConfirm_HK-0303")).setSelected(false);
            assertTrue(save().isDisabled());            // no partial confirmation
            tick("reconcileConfirm_HK-0303");
            assertFalse(save().isDisabled());
            save().fire();
        });
        until(() -> !busy && !corrections.isEmpty());
        var sent = corrections.get(0);
        assertNull(sent.replacementHead());
        assertEquals(Set.of(HOUSE, "HK-0508", "HK-0303"), sent.householdConfirmations().keySet()); // ALL affected households
        assertEquals(new ResidenceHeadConfirmation(source.beforeMembers(), 2L, true), sent.householdConfirmations().get(HOUSE));
        assertEquals(new ResidenceHeadConfirmation(target.beforeMembers(), 7L, true), sent.householdConfirmations().get("HK-0508"));
        assertEquals(new ResidenceHeadConfirmation(List.of(), null, true), sent.householdConfirmations().get("HK-0303"));
        assertTrue(recorded.isEmpty());
        until(() -> dialog().isEmpty());
    }

    @Test void ac14HouseholdWithoutAnEligibleCandidateBlocksTheWholeCorrection() throws Exception {
        previewRule = form -> ResidentResult.success("ok", new ResidenceCorrectionPreview(List.of(
                new ResidenceCorrectionPreview.Household(HOUSE, snapshots(HEAD, WIFE), after(2), null, List.of()))));
        startCorrection();
        fx(() -> {
            assertTrue(dialogText("reconcileState_" + HOUSE).contains("không có ứng viên hợp lệ"));
            assertNull(inDialog("reconcileHead_" + HOUSE));
            assertTrue(inDialog("reconcileConfirm_" + HOUSE).isDisabled());
            assertTrue(save().isDisabled());
            save().fire();
        });
        Thread.sleep(100);
        assertTrue(corrections.isEmpty());
    }

    @Test void ac17StaleVersionAsksForAFreshPreviewAndNeverResendsTheOldConfirmation() throws Exception {
        corrector = form -> ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Không ghi được đính chính.",
                Map.of("reconciliation", "Hồ sơ trong hộ đã thay đổi sau khi xem trước."));
        startCorrection();
        fx(() -> { tick("reconcileConfirm_" + HOUSE); save().fire(); });
        until(() -> !busy && dialogText("reconcileMessage").contains("Tải lại preview"));
        fx(() -> {
            assertTrue(dialogText("reconcileMessage").contains("đã thay đổi sau khi xem trước"));
            assertTrue(save().isDisabled());
            assertTrue(inDialog("reconcileConfirm_" + HOUSE).isDisabled());
            save().fire();
        });
        Thread.sleep(100);
        assertEquals(1, corrections.size());
        corrector = null;
        fx(() -> ((Button) inDialog("reconcileReload")).fire());
        until(() -> !busy && previews.size() == 2 && !inDialog("reconcileConfirm_" + HOUSE).isDisabled());
        fx(() -> {
            assertFalse(((CheckBox) inDialog("reconcileConfirm_" + HOUSE)).isSelected()); // must confirm the new preview again
            assertEquals("", dialogText("reconcileMessage"));
            tick("reconcileConfirm_" + HOUSE);
            save().fire();
        });
        until(() -> !busy && corrections.size() == 2);
        until(() -> dialog().isEmpty());
    }

    @Test void ac17SystemErrorSaysNothingWasWrittenAndLocksTheDialog() throws Exception {
        corrector = form -> ResidentResult.failure(ResidentResult.Status.SYSTEM_ERROR, "Lỗi hệ thống, đã hoàn tác.", Map.of());
        startCorrection();
        fx(() -> { tick("reconcileConfirm_" + HOUSE); save().fire(); });
        until(() -> !busy && dialogText("reconcileMessage").contains("Không có thay đổi nào được ghi"));
        fx(() -> assertTrue(save().isDisabled()));
    }

    @Test void previewRefusalIsShownOnTheFormAndOpensNothing() throws Exception {
        previewRule = form -> ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Chuỗi đính chính không hợp lệ.",
                Map.of("dinh_chinh", "Sau đính chính, TRO_LAI không còn hợp lệ."));
        select(HEAD);
        fx(() -> { eventBox().setValue(ResidenceEventType.DINH_CHINH); table().getSelectionModel().select(1); click("recordResidenceChange"); });
        until(() -> !busy && previews.size() == 1);
        fx(() -> {
            assertEquals("Sau đính chính, TRO_LAI không còn hợp lệ.", text("residenceError_dinh_chinh"));
            assertTrue(dialog().isEmpty());
        });
        assertTrue(corrections.isEmpty());
    }

    /** Evidence only: mvn test -Dtest=ResidenceChangeUiTest -Dbluemoon.evidence=docs/test/evidence/s2-us004-residence-ui.png */
    @Test @EnabledIfSystemProperty(named = "bluemoon.evidence", matches = ".+")
    void screenshot() throws Exception {
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.CHUYEN_HO);
            ((TextField) node("residenceTarget")).setText("HK-0508");
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1));
        });
        until(() -> !busy && !replacementBox().getItems().isEmpty());
        fx(() -> {
            replacementBox().setValue(WIFE);
            ((Label) node("residenceError_ma_chu_ho_moi")).setText("Ví dụ lỗi từ Service: hộ còn người, phải chọn chủ hộ thay thế.");
            com.bluemoon.views.TableFill.watch(controller.view());
        });
        Thread.sleep(300);
        var file = Path.of(System.getProperty("bluemoon.evidence"));
        fx(() -> {
            var image = stage.getScene().snapshot(null);
            var out = new BufferedImage((int) image.getWidth(), (int) image.getHeight(), BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < out.getHeight(); y++) for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, image.getPixelReader().getArgb(x, y));
            try { Files.createDirectories(file.toAbsolutePath().getParent()); javax.imageio.ImageIO.write(out, "png", file.toFile()); }
            catch (java.io.IOException e) { throw new IllegalStateException(e); }
        });
        assertTrue(Files.size(file) > 0);
    }
}
