package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

/** Real JavaFX controls against a scripted Service, never a pretend production DAO. */
class ResidentEditUiTest {
    private static final String HOUSE="UI_US003_2801";
    private com.bluemoon.dao.HouseholdRepository households;
    private com.bluemoon.dao.ResidentRepository residents;
    private ResidentPanelController panel;
    private Stage stage;
    private boolean busy;
    private Stub updates;
    @BeforeAll static void toolkit() throws Exception { ResidentPanelUiTest.toolkit(); }
    @BeforeEach void setup() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        households=new com.bluemoon.dao.InMemoryHouseholdRepository();
        residents=new com.bluemoon.dao.InMemoryResidentRepository(households);
        households.insert(new HouseholdProfile(new Apartment("P2801",28,new java.math.BigDecimal("80"),ApartmentStatus.DANG_O),
                new Household(HOUSE,"P2801",java.time.LocalDate.of(2024,1,1))));
        var original = new ResidentServiceImpl(residents, households, new RoleBasedAuthorizationService(null));
        var created = original.createForHousehold(new ResidentForm(HOUSE,"Nguyễn Văn An","1990-01-01",Gender.NAM,
                "028001000001",RelationToHead.CHU_HO,"2024-01-01"),null).data().orElseThrow();
        updates = new Stub(original, new ResidentSnapshot(created, 4));
        fx(() -> { panel = new ResidentPanelController(updates,HOUSE,v -> busy=v);
            stage = new Stage(); stage.setScene(new Scene(panel.view(),1100,750));
            stage.getScene().getStylesheets().add(getClass().getResource("/com/bluemoon/views/bluemoon-theme.css").toExternalForm());
            stage.show(); }); until(() -> !busy);
    }
    @AfterEach void teardown() throws Exception { fx(() -> {panel.close();stage.close();}); FeeCategorySessionFixture.use(null); }
    private static void fx(Runnable action) throws Exception { ResidentPanelUiTest.fx(action); }
    private void until(BooleanSupplier condition) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(System.nanoTime()<deadline) {boolean[] done={false};fx(() -> done[0]=condition.getAsBoolean());if(done[0])return;Thread.sleep(15);} fail("UI timed out");
    }
    private javafx.scene.Node node(String id) {
        for(var window:javafx.stage.Window.getWindows()) if(window.isShowing() && window.getScene()!=null) {
            var found=window.getScene().lookup("#"+id);if(found!=null)return found;
        } return null;
    }
    private void click(String id) {((Button)node(id)).fire();}
    @SuppressWarnings("unchecked") private void open() throws Exception {
        fx(() -> { ((TableView<Resident>)node("residentTable")).getSelectionModel().select(0); click("editResidentButton"); });
        until(() -> node("saveResidentEdit") != null && !node("saveResidentEdit").isDisabled());
    }
    @Test void readsDetailAndSavesAllowlistedFields() throws Exception {
        open(); fx(() -> {
            assertEquals("Nguyễn Văn An", ((TextField)node("editResidentName")).getText());
            ((TextField)node("editResidentName")).setText("Nguyễn Văn Bình"); click("saveResidentEdit"); click("saveResidentEdit");
        }); until(() -> !busy && node("saveResidentEdit") == null);
        assertEquals(1, updates.writes); assertEquals(4, updates.sent.expectedVersion());
        assertEquals("Nguyễn Văn Bình", updates.sent.hoTen());
        fx(() -> {assertTrue(((Label)node("residentStatus")).getText().contains("thành công"));
            assertEquals("Nguyễn Văn Bình",((Resident)((TableView<?>)node("residentTable")).getItems().get(0)).hoTen());});
    }
    @Test void validationAndStaleDoNotEraseInputOrAdvanceVersion() throws Exception {
        updates.failure = ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,"Thiếu họ tên",Map.of("ho_ten","Bắt buộc"));
        open(); fx(() -> { ((TextField)node("editResidentName")).clear(); click("saveResidentEdit"); });
        until(() -> !((Label)node("editResidentError_ho_ten")).getText().isEmpty());
        updates.failure = ResidentResult.failure(ResidentResult.Status.CONFLICT,"Hồ sơ đã thay đổi. Hãy đọc lại.",Map.of());
        fx(() -> { ((TextField)node("editResidentName")).setText("Nguyễn Văn Bình"); click("saveResidentEdit"); });
        until(() -> ((Label)node("editResidentMessage")).getText().contains("đã thay đổi"));
        fx(() -> assertEquals("Nguyễn Văn Bình",((TextField)node("editResidentName")).getText()));
        assertEquals(4,updates.sent.expectedVersion());
    }
    @Test void exceptionRetainsDraftAndRetryWorks() throws Exception {
        updates.throwFailure = true; open(); fx(() -> { ((TextField)node("editResidentCccd")).setText("028001000009"); click("saveResidentEdit"); });
        until(() -> ((Label)node("editResidentMessage")).getText().contains("giữ lại"));
        fx(() -> assertEquals("028001000009",((TextField)node("editResidentCccd")).getText()));
        updates.throwFailure = false; fx(() -> click("saveResidentEdit")); until(() -> !busy);
    }
    @Test void eligibilityRefusalDisplaysServerErrorAndRetainsDraft() throws Exception {
        updates.failure=ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,"Dữ liệu không hợp lệ",
                Map.of("eligibility","Người thay chưa có lịch sử cư trú đã xác minh"));
        open();fx(() -> {((TextField)node("editResidentName")).setText("Nguyễn Văn Bình");click("saveResidentEdit");});
        until(() -> ((Label)node("editResidentError_replacement_head")).getText().contains("xác minh"));
        fx(() -> assertEquals("Nguyễn Văn Bình",((TextField)node("editResidentName")).getText()));
        assertEquals(4,updates.sent.expectedVersion());
    }
    @Test void accountantCannotOpenEditorAndEmptyListHasNoSelection() throws Exception {
        fx(() -> { FeeCategorySessionFixture.use(Role.ACCOUNTANT); click("reloadResidentsButton"); }); until(() -> !busy);
        fx(() -> { assertTrue(node("editResidentButton").isDisabled());
            ((TableView<?>)node("residentTable")).getItems().clear(); assertTrue(node("editResidentButton").isDisabled()); });
    }
    @Test void loadingDisablesSubmissionAndCloseIgnoresLateResult() throws Exception {
        updates.gate = new CountDownLatch(1); open();
        fx(() -> click("saveResidentEdit")); until(() -> node("saveResidentEdit").isDisabled());
        fx(() -> { assertTrue(busy); panel.close(); }); updates.gate.countDown();
        until(() -> !busy); fx(() -> assertNull(node("saveResidentEdit")));
    }
    @Test void screenshotOfEditorForReview() throws Exception {
        open(); fx(() -> {
            try {
                var scene = node("editResidentName").getScene(); scene.getRoot().applyCss(); scene.getRoot().layout();
                var pixels = scene.snapshot(null); var buffered = new java.awt.image.BufferedImage((int)pixels.getWidth(),(int)pixels.getHeight(),java.awt.image.BufferedImage.TYPE_INT_ARGB);
                for(int y=0;y<buffered.getHeight();y++) for(int x=0;x<buffered.getWidth();x++) buffered.setRGB(x,y,pixels.getPixelReader().getArgb(x,y));
                var output = java.nio.file.Path.of("target","us003-editor.png"); java.nio.file.Files.createDirectories(output.getParent());
                javax.imageio.ImageIO.write(buffered,"png",output.toFile());
            } catch(java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        });
    }
    @Test void missingProfileShowsFailureAndCanBeRetried() throws Exception {
        updates.missing=true;
        fx(() -> { ((TableView<?>)node("residentTable")).getSelectionModel().select(0);click("editResidentButton"); });
        until(() -> node("editResidentMessage")!=null && ((Label)node("editResidentMessage")).getText().contains("Không tìm"));
        fx(() -> {assertTrue(node("saveResidentEdit").isDisabled());assertFalse(node("reloadResidentEdit").isDisabled());});
        updates.missing=false;fx(() -> click("reloadResidentEdit"));until(() -> !node("saveResidentEdit").isDisabled());
    }
    @Test void emptyListAndRevokedPermissionCannotSave() throws Exception {
        open();fx(() -> {FeeCategorySessionFixture.use(Role.ACCOUNTANT);click("saveResidentEdit");});
        assertEquals(0,updates.writes);
        fx(() -> {assertTrue(node("saveResidentEdit").isDisabled());panel.close();
            panel=new ResidentPanelController(new Stub(updates.delegate,updates.snapshot) {
                @Override public ResidentResult<HouseholdMembers> getHousehold(String key) {return ResidentResult.success("Chưa có nhân khẩu",new HouseholdMembers(key,List.of()));}
            },HOUSE,v -> busy=v);stage.getScene().setRoot(panel.view());});until(() -> !busy);
        fx(() -> {assertEquals(0,((TableView<?>)node("residentTable")).getItems().size());assertTrue(node("editResidentButton").isDisabled());});
    }
    @Test @SuppressWarnings("unchecked") void replacementRequiresFreshReadAndExplicitConfirmation() throws Exception {
        updates.delegate.createForHousehold(new ResidentForm(HOUSE,"Trần Văn Bình","1991-01-01",Gender.NAM,"028001000002",RelationToHead.CON,"2024-01-01"),null);
        open();fx(() -> {var box=(ComboBox<Resident>)node("editResidentReplacement");assertEquals(1,box.getItems().size());box.getSelectionModel().select(0);click("saveResidentEdit");});
        until(() -> !node("editResidentConfirm").isDisabled());assertEquals(0,updates.writes);
        fx(() -> {click("saveResidentEdit");assertTrue(((Label)node("editResidentError_replacement_head")).getText().contains("xác nhận"));
            ((CheckBox)node("editResidentConfirm")).setSelected(true);click("saveResidentEdit");});until(() -> !busy);
        assertNotNull(updates.sent.replacementHeadId());assertEquals(0,updates.sent.replacementHeadVersion());assertTrue(updates.sent.confirmHeadReplacement());
    }
    private static class Stub implements ResidentUpdateService {
        final ResidentService delegate; volatile ResidentSnapshot snapshot;
        volatile ResidentResult<ResidentSnapshot> failure; volatile boolean throwFailure,missing;
        volatile CountDownLatch gate; volatile int writes; volatile ResidentEditForm sent;
        Stub(ResidentService delegate,ResidentSnapshot snapshot) {this.delegate=delegate;this.snapshot=snapshot;}
        public ResidentResult<ResidentSnapshot> get(long id) {
            if(missing)return ResidentResult.failure(ResidentResult.Status.NOT_FOUND,"Không tìm thấy nhân khẩu",Map.of());
            if(id==snapshot.resident().maNhanKhau())return ResidentResult.success("Đã tải",snapshot);
            var member=delegate.getHousehold(HOUSE).data().orElseThrow().members().stream().filter(r -> r.maNhanKhau()==id).findFirst().orElseThrow();
            return ResidentResult.success("Đã tải",new ResidentSnapshot(member,0));
        }
        public ResidentResult<ResidentSnapshot> update(ResidentEditForm form) {
            sent=form; writes++; if(gate!=null) try {gate.await(5,TimeUnit.SECONDS);} catch(InterruptedException interrupted) {Thread.currentThread().interrupt();}
            if(throwFailure) throw new IllegalStateException("private DB failure");
            if(failure!=null)return failure;
            var r=snapshot.resident();snapshot=new ResidentSnapshot(new Resident(r.maNhanKhau(),r.maHo(),form.hoTen(),java.time.LocalDate.parse(form.ngaySinh()),
                    form.gioiTinh(),form.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen()),snapshot.version()+1);
            return ResidentResult.success("Cập nhật thành công",snapshot);
        }
        public ResidentResult<Resident> createForHousehold(ResidentForm form,Long confirmed) {return delegate.createForHousehold(form,confirmed);}
        public ResidentResult<HouseholdMembers> getHousehold(String maHo) {
            var result=delegate.getHousehold(maHo);if(!result.isSuccess())return result;
            return ResidentResult.success(result.message(),new HouseholdMembers(maHo,result.data().orElseThrow().members().stream()
                    .map(r -> r.maNhanKhau()==snapshot.resident().maNhanKhau()?snapshot.resident():r).toList()));
        }
    }
}
