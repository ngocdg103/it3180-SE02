package com.bluemoon.controllers;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import com.bluemoon.views.HouseholdNavigator;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import org.junit.jupiter.api.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

/** Actual controllers, synthetic service fixtures, no database access. Also emits review screenshots. */
class PaginationScreenTest {
    private Stage stage;
    private ResidentSearchController search;
    private HouseholdNavigator navigator;
    private final AtomicBoolean busy = new AtomicBoolean();
    private static final List<HouseholdProfile> DATA = IntStream.rangeClosed(1,25).mapToObj(i -> {
        String room = "P" + (1000+i);
        return new HouseholdProfile(new Apartment(room,10,new BigDecimal("75.50"),ApartmentStatus.DANG_O),
                new Household("HK-"+i,room,LocalDate.of(2025,1,1)));
    }).toList();
    @BeforeAll static void toolkit() throws Exception {
        var ready = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); ready.complete(null); }); }
        catch (IllegalStateException started) { ready.complete(null); }
        ready.get(10,TimeUnit.SECONDS);
    }
    private static void fx(Runnable work) throws Exception {
        var done=new CompletableFuture<Void>();
        Platform.runLater(() -> {try{work.run();done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}});
        done.get(10,TimeUnit.SECONDS);
    }
    private void settled() throws Exception {
        for(int n=0;n<500;n++) { if(!busy.get()) {fx(() -> {});return;} Thread.sleep(10); }
        fail("UI did not settle");
    }
    private void show(Parent root) {
        var scroll = new ScrollPane(root); scroll.setFitToWidth(true); scroll.setFitToHeight(true);
        stage = new Stage(); stage.setScene(new Scene(scroll,1200,650)); stage.show();
    }
    private void capture(String name) throws Exception {
        for(int width : new int[]{1366,900}) {
            fx(() -> { stage.setWidth(width); stage.setHeight(width==1366?768:600); });
            Thread.sleep(150);
            fx(() -> {try {
                var root=stage.getScene().getRoot(); root.applyCss();root.layout();
                assertTrue(((TableView<?>)root.lookup(".table-view")).getHeight()>100);
                var img=stage.getScene().snapshot(null);
                var output=new BufferedImage((int)img.getWidth(),(int)img.getHeight(),BufferedImage.TYPE_INT_ARGB);
                for(int y=0;y<output.getHeight();y++) for(int x=0;x<output.getWidth();x++) output.setRGB(x,y,img.getPixelReader().getArgb(x,y));
                var folder=Path.of(System.getProperty("pagination.evidence","target/pagination-evidence"));
                Files.createDirectories(folder);ImageIO.write(output,"png",folder.resolve(name+"-"+width+".png").toFile());
            } catch(java.io.IOException e) {throw new RuntimeException(e);} });
        }
    }
    @AfterEach void close() throws Exception {fx(() -> {if(search!=null)search.close();if(navigator!=null)navigator.dispose();if(stage!=null)stage.close();});FeeCategorySessionFixture.use(null);}
    @Test void residentSearchPagesRetainQueryAndResetOnEdit() throws Exception {
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        fx(() -> {
            search=new ResidentSearchController((field,text) -> {
                calls.incrementAndGet();
                assertEquals("P10",text);
                return ResidentResult.success("25 kết quả",DATA.stream().map(p -> new ResidentSearchHit(p.maHo(),p.soCanHo(),p.tang(),p.dienTich(),p.trangThai(),null,null)).toList());
            },busy::set,k -> {},() -> {});
            show(search.view());
            ((TextField)stage.getScene().lookup("#searchKeyword")).setText("P10");
            ((Button)stage.getScene().lookup("#residentSearchButton")).fire();
        });
        settled();capture("resident-search");
        if(Boolean.getBoolean("pagination.baseline"))return;
        fx(() -> {
            var table=(TableView<?>)stage.getScene().lookup("#residentSearchResults");
            assertEquals(10,table.getItems().size());
            ((Button)stage.getScene().lookup("#page3")).fire();assertEquals(5,table.getItems().size());
            assertEquals("P10",((TextField)stage.getScene().lookup("#searchKeyword")).getText());
            assertEquals(1,calls.get());
            ((TextField)stage.getScene().lookup("#searchKeyword")).setText("P11");
            assertTrue(table.getItems().isEmpty());
        });
    }
    @Test void householdRefreshClampsAndFilterResets() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        var rows=new java.util.concurrent.atomic.AtomicReference<>(DATA);
        HouseholdService service=(HouseholdService)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{HouseholdService.class},(p,m,a) -> {
            if(m.getName().equals("listHouseholds"))return HouseholdResult.success("Loaded",rows.get());
            throw new UnsupportedOperationException(m.getName());
        });
        fx(() -> {navigator=new HouseholdNavigator(service,root -> show(root));navigator.showList();});
        for(int i=0;i<500;i++) {boolean[] done={false};fx(() -> done[0]=!((ProgressIndicator)stage.getScene().lookup("#progress")).isVisible());if(done[0])break;Thread.sleep(10);}
        capture("households");
        if(Boolean.getBoolean("pagination.baseline"))return;
        fx(() -> {
            ((Button)stage.getScene().lookup("#page3")).fire();
            assertEquals(5,((TableView<?>)stage.getScene().lookup("#households")).getItems().size());
            rows.set(DATA.subList(0,11));((Button)stage.getScene().lookup("#reloadButton")).fire();
        });
        Thread.sleep(200);fx(() -> assertEquals(1,((TableView<?>)stage.getScene().lookup("#households")).getItems().size()));
        fx(() -> ((ComboBox<?>)stage.getScene().lookup("#statusFilter")).getSelectionModel().select(1));
        Thread.sleep(200);fx(() -> assertEquals(10,((TableView<?>)stage.getScene().lookup("#households")).getItems().size()));
    }
}
