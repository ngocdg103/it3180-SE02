package com.bluemoon.controllers;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;

class TablePagerTest {
    private record Row(int id, int group) {}
    @BeforeAll static void toolkit() throws Exception {
        var ready = new CompletableFuture<Void>();
        try { Platform.startup(() -> { Platform.setImplicitExit(false); ready.complete(null); }); }
        catch (IllegalStateException started) { ready.complete(null); }
        ready.get(10, TimeUnit.SECONDS);
    }
    private void fx(Runnable work) throws Exception {
        var done = new CompletableFuture<Void>();
        Platform.runLater(() -> { try { work.run(); done.complete(null); } catch (Throwable e) { done.completeExceptionally(e); } });
        done.get(10, TimeUnit.SECONDS);
    }
    private void click(TablePager<?> pager, String id) { ((Button)pager.view().lookup("#" + id)).fire(); }
    @Test void boundariesDirectJumpAndMutation() throws Exception { fx(() -> {
        var table = new TableView<Integer>();
        var pager = new TablePager<>(table, Comparator.naturalOrder());
        for (int count : new int[]{0, 1, 10, 11, 25}) {
            pager.reset(); pager.setRows(IntStream.range(0, count).boxed().toList());
            assertEquals(Math.min(10, count), table.getItems().size());
            assertTrue(((Button)pager.view().lookup("#previousPage")).isDisabled());
            click(pager, "lastPage");
            assertEquals(count == 0 ? 0 : (count - 1) % 10 + 1, table.getItems().size());
            assertTrue(((Button)pager.view().lookup("#nextPage")).isDisabled());
        }
        click(pager, "firstPage"); click(pager, "page3");
        assertEquals(List.of(20,21,22,23,24), table.getItems());
        table.getSelectionModel().selectFirst();
        pager.setRows(IntStream.range(0, 11).boxed().toList());
        assertEquals(List.of(10), table.getItems());
        assertNull(table.getSelectionModel().getSelectedItem());
        pager.setRows(IntStream.range(0, 25).boxed().toList());
        click(pager, "lastPage"); assertEquals(5, table.getItems().size());
        @SuppressWarnings("unchecked") var size = (ComboBox<Integer>)pager.view().lookup("#pageSize");
        size.setValue(20); assertEquals(20, table.getItems().size());
        assertEquals(0, table.getItems().get(0));
        size.setValue(50); assertEquals(25, table.getItems().size());
    }); }
    @Test void sortingCoversAllPagesAndUsesPrimaryKeyForTies() throws Exception { fx(() -> {
        var table = new TableView<Row>();
        var column = new TableColumn<Row,Integer>("Group");
        column.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().group()));
        table.getColumns().add(column);
        var pager = new TablePager<Row>(table, Comparator.comparingInt((Row row) -> row.id()));
        pager.setRows(IntStream.range(0,25).mapToObj(i -> new Row(i, i % 2)).toList());
        table.getSortOrder().add(column); table.sort();
        assertEquals(List.of(0,2,4,6,8,10,12,14,16,18), table.getItems().stream().map(Row::id).toList());
        click(pager,"page3");
        assertEquals(List.of(15,17,19,21,23), table.getItems().stream().map(Row::id).toList());
    }); }
    @Test void manyPagesUseBoundedWindowAndFirstLastNavigation() throws Exception { fx(() -> {
        var table = new TableView<Integer>();
        var pager = new TablePager<>(table, Comparator.naturalOrder());
        pager.setRows(IntStream.range(0,1001).boxed().toList());
        click(pager,"lastPage"); assertEquals(List.of(1000),table.getItems());
        assertNotNull(pager.view().lookup("#page97"));
        assertNull(pager.view().lookup("#page96"));
        click(pager,"page99"); assertEquals(980,table.getItems().get(0));
        click(pager,"previousPage"); assertEquals(970,table.getItems().get(0));
        click(pager,"firstPage"); assertEquals(0,table.getItems().get(0));
        assertNull(pager.view().lookup("#page6"));
    }); }
}
