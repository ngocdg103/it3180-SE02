package com.bluemoon.services;

import javafx.application.Platform;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test-only mock adapter for {@link HouseholdImportService} (Task 22239).
 * Enables independent UI development and testing before Dev-1's backend implementation lands.
 */
public final class MockHouseholdImportService implements HouseholdImportService {
    public final AtomicInteger importCalls = new AtomicInteger();
    public final AtomicInteger templateCalls = new AtomicInteger();
    public final CountDownLatch entered = new CountDownLatch(1);
    public final CountDownLatch release = new CountDownLatch(1);

    public volatile boolean block;
    public volatile boolean deny;
    public volatile boolean crash;
    public volatile boolean calledOnFxThread;
    public volatile Path lastImportFile;
    public volatile Path lastTemplatePath;
    public volatile HouseholdImportResult importResult =
            HouseholdImportResult.success("Đã nhập thành công 3 hồ sơ hộ gia đình.", 3, 3);
    public volatile HouseholdImportResult templateResult =
            HouseholdImportResult.success("Đã lưu tệp mẫu Excel thành công.", 0, 0);

    private void beforeCall() {
        calledOnFxThread = Platform.isFxApplicationThread();
        entered.countDown();
        if (block) {
            try {
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("MockHouseholdImportService timed out waiting for release");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting in mock", interrupted);
            }
        }
        if (deny) {
            throw new AccessDeniedException("Sensitive RBAC detail should not leak");
        }
        if (crash) {
            throw new IllegalStateException("SELECT * FROM ho_khau password=secret");
        }
    }

    @Override
    public HouseholdImportResult importHouseholds(Path xlsxFile) {
        importCalls.incrementAndGet();
        lastImportFile = xlsxFile;
        beforeCall();
        return importResult;
    }

    @Override
    public HouseholdImportResult writeTemplate(Path destination) {
        templateCalls.incrementAndGet();
        lastTemplatePath = destination;
        beforeCall();
        return templateResult;
    }
}
