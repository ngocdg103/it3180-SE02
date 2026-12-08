package com.bluemoon.controllers;

import javafx.collections.FXCollections;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import java.util.*;

/** Pages an already loaded result snapshot; table sorting always covers the entire snapshot. */
final class TablePager<T> {
    private final TableView<T> table;
    private final Comparator<T> keyOrder;
    private final List<T> rows = new ArrayList<>();
    private final FlowPane controls = new FlowPane(8, 8);
    private final ComboBox<Integer> size = new ComboBox<>(FXCollections.observableArrayList(10, 20, 50));
    private int page;

    TablePager(TableView<T> table, Comparator<T> keyOrder) {
        this.table = table;
        this.keyOrder = keyOrder;
        controls.setId("pagination");
        size.setId("pageSize");
        size.setValue(10);
        size.valueProperty().addListener((o, old, value) -> { page = 0; render(); });
        table.setSortPolicy(t -> { page = 0; render(); return true; });
        render();
    }

    FlowPane view() { return controls; }
    void setDisabled(boolean disabled) { controls.setDisable(disabled); }
    void reset() { page = 0; render(); }
    void setRows(Collection<T> values) { rows.clear(); rows.addAll(values); render(); }
    private int pages() { return Math.max(1, (rows.size() + size.getValue() - 1) / size.getValue()); }
    private Button button(String text, String id, int target, boolean disabled) {
        Button button = new Button(text);
        button.setId(id);
        button.setDisable(disabled);
        button.setOnAction(e -> { page = target; render(); });
        return button;
    }
    private void render() {
        page = Math.max(0, Math.min(page, pages() - 1));
        Comparator<T> sort = table.getComparator();
        rows.sort(sort == null ? keyOrder : sort.thenComparing(keyOrder));
        int from = Math.min(rows.size(), page * size.getValue());
        table.getSelectionModel().clearSelection();
        table.getItems().setAll(rows.subList(from, Math.min(rows.size(), from + size.getValue())));
        controls.getChildren().setAll(new Label("Dòng/trang"), size,
                new Label("Trang " + (page + 1) + "/" + pages() + " · " + rows.size() + " kết quả"),
                button("Đầu", "firstPage", 0, page == 0),
                button("Previous", "previousPage", page - 1, page == 0));
        int start = Math.max(0, Math.min(page - 2, pages() - 5));
        for (int p = start; p < Math.min(pages(), start + 5); p++) {
            controls.getChildren().add(button(Integer.toString(p + 1), "page" + (p + 1), p, p == page));
        }
        controls.getChildren().addAll(button("Next", "nextPage", page + 1, page == pages() - 1),
                button("Cuối", "lastPage", pages() - 1, page == pages() - 1));
    }
}
