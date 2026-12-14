package com.bluemoon.controllers;

import com.bluemoon.models.Gender;
import com.bluemoon.views.ResidentStatisticsGateway.*;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

/** Fixture gateway only; no production authorization or verified-source acceptance claim. */
class ResidentStatisticsUiTest {
    ResidentStatisticsController ui;
    AtomicReference<Filter> filter = new AtomicReference<>();
    AtomicInteger calls = new AtomicInteger();
    volatile Result result = new Result(Outcome.SUCCESS, new Snapshot(List.of()));
    volatile boolean throwing;
    CountDownLatch entered, release;
    static void fx(Runnable action) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(()->{try{action.run();done.complete(null);}catch(Throwable e){done.completeExceptionally(e);}});
        done.get(10,TimeUnit.SECONDS);
    }
    @BeforeAll static void toolkit() throws Exception {
        var done=new CompletableFuture<Void>();
        try { Platform.startup(()->{Platform.setImplicitExit(false);done.complete(null);}); }
        catch(IllegalStateException e){done.complete(null);} done.get(10,TimeUnit.SECONDS);
    }
    @BeforeEach void open() throws Exception {
        fx(()->{ui=new ResidentStatisticsController(f->{
            assertFalse(Platform.isFxApplicationThread()); calls.incrementAndGet();filter.set(f);
            if(entered!=null){entered.countDown();try{release.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
            if(throwing)throw new IllegalStateException("jdbc password secret"); return result;
        });new Scene(ui.view(),1100,650);ui.view().applyCss();});
    }
    @AfterEach void close() throws Exception {if(release!=null)release.countDown();fx(ui::close);}
    @SuppressWarnings("unchecked") <T>T node(String id){return (T)ui.view().lookup("#statistics"+id);}
    void idle() throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
        while(System.nanoTime()<end){var busy=new AtomicBoolean();fx(()->busy.set(ui.busyProperty().get()));if(!busy.get())return;Thread.sleep(10);}fail("UI timeout");
    }
    void click() throws Exception {fx(()->this.<Button>node("Refresh").fire());idle();}
    @Test void defaultAndCombinedFiltersUseOneSnapshot() throws Exception {
        var row=new Row(1,"A",Gender.NAM,"HK-1","P101",1,Status.THUONG_TRU);
        result=new Result(Outcome.SUCCESS,new Snapshot(List.of(row)));click();
        assertEquals(new Filter(null,null,null,null),filter.get());assertEquals(1,calls.get());
        fx(()->{assertEquals("Số cư dân: 1",this.<Label>node("Count").getText());assertEquals(List.of(row),this.<TableView<Row>>node("Table").getItems());
            this.<TextField>node("Household").setText("HK-1");this.<TextField>node("Floor").setText("30");this.<ComboBox<Status>>node("Status").setValue(Status.DA_MAT);this.<ComboBox<Gender>>node("Gender").setValue(Gender.NU);
            assertEquals("Số cư dân: —",this.<Label>node("Count").getText());assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty());});
        click();assertEquals(new Filter("HK-1",30,Status.DA_MAT,Gender.NU),filter.get());
        fx(()->this.<Button>node("Reset").fire());idle();assertEquals(new Filter(null,null,null,null),filter.get());
    }
    @Test void emptyIsZeroButIncompleteAndErrorsNeverAre() throws Exception {
        click();fx(()->assertEquals("Số cư dân: 0",this.<Label>node("Count").getText()));
        for(var outcome:List.of(Outcome.INCOMPLETE_DATA,Outcome.DENIED,Outcome.VALIDATION_ERROR,Outcome.SYSTEM_ERROR)){
            result=new Result(outcome,null);click();fx(()->{assertEquals("Số cư dân: —",this.<Label>node("Count").getText());assertTrue(this.<TableView<Row>>node("Table").getItems().isEmpty());});
        }
        throwing=true;click();fx(()->assertFalse(this.<Label>node("Message").getText().contains("secret")));
    }
    @Test void invalidInputDoesNotCallGateway() throws Exception {
        for(String value:List.of("0","31","1 OR 1=1","-1","1.5")){
            fx(()->this.<TextField>node("Floor").setText(value));click();
        }assertEquals(0,calls.get());
    }
    @Test void everyExplicitStatusAndLowerFloorBoundaryArePreserved() throws Exception {
        for (var value : Status.values()) {
            fx(()->{this.<TextField>node("Floor").setText("1");this.<ComboBox<Status>>node("Status").setValue(value);});
            click();assertEquals(new Filter(null,1,value,null),filter.get());
        }
        result=null;click();fx(()->assertEquals("Số cư dân: —",this.<Label>node("Count").getText()));
    }
    @Test void loadingPreventsDoubleRequestAndCloseDiscardsResponse() throws Exception {
        entered=new CountDownLatch(1);release=new CountDownLatch(1);
        fx(()->{this.<Button>node("Refresh").fire();this.<Button>node("Refresh").fire();});
        assertTrue(entered.await(5,TimeUnit.SECONDS));fx(()->{assertTrue(ui.busyProperty().get());ui.close();});
        release.countDown();idle();assertEquals(1,calls.get());fx(()->assertEquals("Số cư dân: —",this.<Label>node("Count").getText()));
    }
    @Test void snapshotRejectsDuplicateIdentitiesAndFailurePayloads() {
        var row=new Row(1,"A",Gender.NAM,"H","P",1,Status.TAM_TRU);
        assertThrows(IllegalArgumentException.class,()->new Snapshot(List.of(row,row)));
        assertThrows(IllegalArgumentException.class,()->new Result(Outcome.INCOMPLETE_DATA,new Snapshot(List.of())));
        var rows=new ArrayList<>(List.of(row));var snapshot=new Snapshot(rows);rows.clear();assertEquals(1,snapshot.count());
    }
}
