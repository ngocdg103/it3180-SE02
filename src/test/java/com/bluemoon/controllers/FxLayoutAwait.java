package com.bluemoon.controllers;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.Scene;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Wait for observable UI state after CSS/skin/layout, always on the FX thread. */
final class FxLayoutAwait {
    private FxLayoutAwait() { }

    static void until(Supplier<Scene> scene, BooleanSupplier condition) throws Exception {
        var done = new CompletableFuture<Void>();
        var timer = new AnimationTimer() {
            @Override public void handle(long now) {
                try {
                    var current = scene.get();
                    if (current != null) {
                        // ScrollPane content joins the lookup tree when its skin is created.
                        current.getRoot().applyCss();
                        current.getRoot().layout();
                        if (condition.getAsBoolean()) { stop(); done.complete(null); }
                    }
                } catch (Throwable failure) { stop(); done.completeExceptionally(failure); }
            }
        };
        Platform.runLater(timer::start);
        try { done.get(20, TimeUnit.SECONDS); }
        catch (TimeoutException timeout) { throw new AssertionError("UI condition did not settle after CSS/layout pulses", timeout); }
        finally { Platform.runLater(timer::stop); }
    }
}
