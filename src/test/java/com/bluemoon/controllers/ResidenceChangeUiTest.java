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
    private final List<Resident> household = new CopyOnWriteArrayList<>(List.of(HEAD, WIFE, SON));
    private Function<ResidenceChangeForm, ResidentResult<ResidenceChange>> recorder;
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
            if (unverified.contains(id)) {
                return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR, "Chưa có mốc BASELINE được BQT xác nhận.",
                        Map.of("loai_su_kien", "Chưa có mốc BASELINE được BQT xác nhận."));
            }
            return ResidentResult.success("Đã tải lịch sử biến động.", histories.get(id));
        }
        @Override public ResidentResult<ResidenceChange> record(ResidenceChangeForm form) {
            recorded.add(form);
            return recorder.apply(form);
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
        fx(() -> { eventBox().setValue(ResidenceEventType.CHUYEN_DI); ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2025, 6, 1)); click("recordResidenceChange"); });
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
            eventBox().setValue(ResidenceEventType.DINH_CHINH); // a correction gets no date exception
            table().getSelectionModel().select(1);
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2025, 1, 10));
            click("recordResidenceChange");
        });
        fx(() -> {
            assertEquals("Ngày hiệu lực không được trước sự kiện cuối (01/03/2025).", text("residenceError_ngay_hieu_luc"));
            assertTrue(dialog().isEmpty());
        });
        assertTrue(recorded.isEmpty());
    }

    @Test void headTransferSendsTargetAndReplacementThenReloadsWithoutTheMovedResident() throws Exception {
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.CHUYEN_HO);
            assertFalse(node("residenceTarget").isDisabled());
            assertFalse(replacementBox().isDisabled());
            assertTrue(node("residenceNewStatus").isDisabled());
            ((TextField) node("residenceTarget")).setText("HK-0508");
            replacementBox().setValue(WIFE);
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1));
            click("recordResidenceChange");
        });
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
            assertEquals(List.of(WIFE, SON), replacementBox().getItems());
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

    @Test void correctionReferencesTheSelectedHistoryRow() throws Exception {
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.DINH_CHINH);
            assertTrue(text("residenceCorrection").contains("Chọn dòng"));
            table().getSelectionModel().select(1);
            assertTrue(text("residenceCorrection").startsWith("#11"));
            click("recordResidenceChange");
        });
        answer(ButtonType.OK);
        until(() -> !recorded.isEmpty());
        assertEquals(11L, recorded.get(0).correctsEventId());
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
        });
        assertTrue(recorded.isEmpty());
    }

    @Test void residentWithoutBaselineIsShownAsUnverifiedAndCannotBeRecorded() throws Exception {
        unverified.add(3L);
        histories.put(1L, new ResidenceHistory(HEAD, ResidenceStatus.THUONG_TRU, List.of(
                event(31, 1, ResidenceEventType.BASELINE, "2026-12-01", null, ResidenceStatus.THUONG_TRU))));
        fx(() -> members().getSelectionModel().select(SON));
        until(() -> !busy && text("residenceCurrentStatus").startsWith("Lịch sử chưa xác minh"));
        fx(() -> {
            assertTrue(table().getItems().isEmpty());
            assertTrue(((Label) table().getPlaceholder()).getText().contains("BASELINE"));
            assertFalse(node("residenceRetry").isVisible()); // retrying cannot verify history
            assertTrue(node("recordResidenceChange").isDisabled());
            assertTrue(eventBox().getItems().isEmpty());
        });
        select(HEAD);
        fx(() -> {
            assertEquals("Trạng thái hiện tại: Thường trú · đã xác minh từ mốc BQT 01/12/2026", text("residenceCurrentStatus"));
            assertEquals("Mốc xác nhận BQT", table().getColumns().get(1).getCellData(0));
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

    /** Evidence only: mvn test -Dtest=ResidenceChangeUiTest -Dbluemoon.evidence=docs/test/evidence/s2-us004-residence-ui.png */
    @Test @EnabledIfSystemProperty(named = "bluemoon.evidence", matches = ".+")
    void screenshot() throws Exception {
        select(HEAD);
        fx(() -> {
            eventBox().setValue(ResidenceEventType.CHUYEN_HO);
            ((TextField) node("residenceTarget")).setText("HK-0508");
            replacementBox().setValue(WIFE);
            ((DatePicker) node("residenceDate")).setValue(LocalDate.of(2026, 12, 1));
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
