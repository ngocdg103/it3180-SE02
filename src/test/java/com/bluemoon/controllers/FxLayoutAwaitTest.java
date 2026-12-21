package com.bluemoon.controllers;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class FxLayoutAwaitTest {
    @BeforeAll static void toolkit() throws Exception { ProductionNavigationTest.toolkit(); }

    @Test void scrollPaneContentBecomesLookupableAfterCssAndLayout() throws Exception {
        var window = new AtomicReference<Stage>();
        var content = new AtomicReference<Button>();
        try {
            ProductionNavigationTest.fx(() -> {
                var button = new Button("Fees"); content.set(button); button.setId("feesButton");
                var scene = new Scene(new ScrollPane(button), 400, 300);
                // No pulse/skin yet: the content property alone does not make Scene.lookup work.
                assertNull(scene.lookup("#feesButton"));
                var stage = new Stage(); window.set(stage); stage.setScene(scene); stage.show();
            });
            FxLayoutAwait.until(() -> window.get().getScene(),
                    () -> window.get().getScene().lookup("#feesButton") != null);
            ProductionNavigationTest.fx(() -> assertSame(content.get(), window.get().getScene().lookup("#feesButton")));
        } finally {
            ProductionNavigationTest.fx(() -> { if (window.get() != null) window.get().hide(); });
        }
    }
}
