package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.bluemoon.services.AgencyReportResult.Status.*;
import static com.bluemoon.models.ResidenceStatus.*;

class AgencyReportFoundationTest {
    final Account admin = new Account(17, "demo-admin", "Synthetic operator", Role.ADMIN);
    final AgencyReportSessionGuard guard = new AgencyReportSessionGuard(new RoleBasedAuthorizationService(null));
    final List<AgencyReportServiceImpl> services = new ArrayList<>();
    final List<AuditEntry> entries = new CopyOnWriteArrayList<>();
    @BeforeEach void login() { SessionContext.setCurrentUser(admin); }
    @AfterEach void cleanup() { services.forEach(AgencyReportServiceImpl::close); SessionContext.clear(); }
    AgencyReportRow row(String name) { return new AgencyReportRow(101, name, "H1", "A1", THUONG_TRU); }
    AgencyReportScope scope() { return new AgencyReportScope(List.of("H1"), List.of(THUONG_TRU)); }
    AgencyReportSourceSnapshot source(String fingerprint) { return new AgencyReportSourceSnapshot(List.of(row("Synthetic Demo")), Instant.EPOCH, fingerprint); }
    AgencyReportServiceImpl service(AgencyReportRepository repo, AgencyReportAudit.Appender appender) {
        var service = new AgencyReportServiceImpl(repo, guard, new AgencyReportAudit(appender, (id, work) -> AgencyReportAudit.RequestState.ABSENT, guard, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)));
        services.add(service); return service;
    }
    AgencyReportServiceImpl service(AgencyReportRepository repo) { return service(repo, (entry, work) -> entries.add(entry)); }
    AgencyReportRequest request(AgencyReportPreview p) { return new AgencyReportRequest(p.previewToken(), List.of(101L), UUID.randomUUID()); }
    AgencyReportHtmlRenderer.StagedDocument render(String name) {
        var result = new AgencyReportHtmlRenderer().stage(List.of(row(name)), Instant.EPOCH, new AgencyReportWork(), () -> {});
        assertEquals(SUCCESS, result.status()); return result.payload();
    }
    @Test void stagingEscapesAllTextAndHasOnlyFiveCellsNoActiveContent() {
        var doc = render("A&<>\"'\uD83D\uDE00");
        assertThrows(AccessDeniedException.class, () -> doc.present(html -> fail("staged visible")));
        doc.publish();
        doc.present(html -> {
            assertTrue(html.contains("A&amp;&lt;&gt;&quot;&#39;\uD83D\uDE00"));
            assertTrue(html.contains("SYNTHETIC DEMO"));
            assertTrue(html.contains(AgencyReportLimits.REFERENCE));
            assertEquals(5, html.split("<td>", -1).length - 1);
            assertEquals(doc.utf8Bytes(), html.getBytes(StandardCharsets.UTF_8).length);
            for (String excluded : List.of("<script", "<a ", "href=", "src=", "<form", "<iframe", "http:", "https:")) { assertFalse(html.contains(excluded)); }
        });
        doc.close(); doc.close(); assertTrue(doc.isClosed());
        assertThrows(AccessDeniedException.class, () -> doc.present(html -> fail("closed visible")));
    }
    @Test void completeEscapedUtf8ExactFourMiBAcceptedPlusOneRejected() {
        int overhead;
        try (var doc = render("x")) { overhead = doc.utf8Bytes() - 1; }
        String prefix = "&\uD83D\uDE00"; // escaped &:5 bytes and supplementary character:4 bytes
        int padding = AgencyReportLimits.MAX_DOCUMENT_BYTES - overhead - 9;
        String exact = prefix + "x".repeat(padding);
        try (var doc = render(exact)) { assertEquals(4_194_304, doc.utf8Bytes()); }
        var excess = new AgencyReportHtmlRenderer().stage(List.of(row(exact + "x")), Instant.EPOCH, new AgencyReportWork(), () -> {});
        assertEquals(RESOURCE_LIMIT, excess.status()); assertNull(excess.payload());
    }
    @Test void cancelledRendererAndMalformedUnicodeNeverReturnDocument() {
        var work = new AgencyReportWork(); work.cancel();
        var result = new AgencyReportHtmlRenderer().stage(List.of(row("Synthetic")), Instant.EPOCH, work, () -> {});
        assertEquals(TIMEOUT, result.status()); assertNull(result.payload());
        var malformed = new AgencyReportHtmlRenderer().stage(List.of(row("Synthetic\uD800")), Instant.EPOCH, new AgencyReportWork(), () -> {});
        assertEquals(INCOMPLETE_DATA, malformed.status());
    }
    @Test void thousandRowsRenderWithExactlyFiveCellsEachAndNextRowRejectsWholeDocument() {
        var rows = java.util.stream.LongStream.rangeClosed(1, 1000)
                .mapToObj(id -> new AgencyReportRow(id, "Synthetic", "H1", "A1", THUONG_TRU)).toList();
        var renderer = new AgencyReportHtmlRenderer();
        try (var doc = renderer.stage(rows, Instant.EPOCH, new AgencyReportWork(), () -> {}).payload()) {
            assertEquals(1000, doc.count()); doc.publish();
            doc.present(html -> assertEquals(5000, html.split("<td>", -1).length - 1));
        }
        var over = new ArrayList<>(rows); over.add(new AgencyReportRow(1001, "Synthetic", "H1", "A1", THUONG_TRU));
        var result = renderer.stage(over, Instant.EPOCH, new AgencyReportWork(), () -> {});
        assertEquals(RESOURCE_LIMIT, result.status()); assertNull(result.payload());
    }
    @Test void cancellationAfterSourceReadReturnsTimeoutWithoutAuditOrLateSuccess() {
        var service = service((scope, work) -> { work.cancel(); return AgencyReportResult.success(source("same")); });
        var result = service.preview(scope()); assertEquals(TIMEOUT, result.status()); assertNull(result.payload());
        assertTrue(entries.isEmpty());
    }
    @Test void successfulGenerationHasIntentThenTerminalAuditBeforeVisibilityAndRevokes() {
        var calls = new AtomicInteger();
        var service = service((scope, work) -> { calls.incrementAndGet(); return AgencyReportResult.success(source("same")); });
        var p = service.preview(scope()).payload();
        var result = service.exportResidentsWithScope(request(p));
        assertEquals(SUCCESS, result.status());
        assertEquals(3, calls.get()); // preview and two fresh confirmation snapshots
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS), entries.stream().map(AuditEntry::outcome).toList());
        var doc = result.payload(); doc.present(html -> assertTrue(html.contains("Synthetic Demo")));
        service.close(); assertTrue(doc.isClosed());
    }
    @Test void auditMetadataHasOnlyApprovedKeysAndTrustedOriginalActor() {
        var lease = guard.capture();
        var audit = new AgencyReportAudit((entry, work) -> entries.add(entry), (id, work) -> AgencyReportAudit.RequestState.ABSENT, guard, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        var id = UUID.randomUUID();
        assertEquals(SUCCESS, audit.append(lease, id, AuditOutcome.FAILED, 1, STALE_PREVIEW, new AgencyReportWork()).status());
        var entry = entries.get(0);
        assertEquals(17, entry.actorUserId()); assertEquals(Instant.EPOCH, entry.occurredAt());
        assertEquals(AuditAction.AGENCY_REPORT_GENERATE, entry.action());
        assertEquals(AgencyReportLimits.REFERENCE, entry.objectId()); assertNull(entry.beforeData());
        assertEquals(Set.of("request_id", "pham_vi", "so_dong", "loi"),
                Arrays.stream(entry.afterData().substring(1, entry.afterData().length() - 1).split(","))
                        .map(pair -> pair.substring(1, pair.indexOf('"', 1))).collect(java.util.stream.Collectors.toSet()));
        assertTrue(entry.afterData().contains("SYNTHETIC_EXPLICIT_SELECTION"));
        assertFalse(entry.afterData().contains("H1"));
    }
    @Test void unauthorizedNeverCallsSourceOrAuditAndSameUserReloginInvalidatesLease() {
        var lease = guard.capture();
        SessionContext.setCurrentUser(admin);
        assertThrows(AccessDeniedException.class, () -> guard.requireLive(lease));
        for (Role role : List.of(Role.ACCOUNTANT, Role.RESIDENT)) {
            SessionContext.setCurrentUser(new Account(19, "synthetic", "Demo", role));
            assertThrows(AccessDeniedException.class, () -> service((scope, work) -> { fail("DAO reached"); return null; }));
        }
        SessionContext.clear(); assertThrows(AccessDeniedException.class, guard::capture);
    }
    @Test void sourceChangeRequiresNewPreviewAndCannotGenerateOrAudit() {
        var calls = new AtomicInteger();
        var service = service((scope, work) -> AgencyReportResult.success(source(calls.incrementAndGet() == 1 ? "old" : "changed")));
        var p = service.preview(scope()).payload();
        var result = service.exportResidentsWithScope(request(p));
        assertEquals(STALE_PREVIEW, result.status()); assertNull(result.payload()); assertTrue(entries.isEmpty());
    }
    @Test void sourceChangeAfterStagingReleasesDocumentAndAuditsFailure() {
        var calls = new AtomicInteger();
        var service = service((scope, work) -> AgencyReportResult.success(source(calls.incrementAndGet() < 3 ? "same" : "changed")));
        var result = service.exportResidentsWithScope(request(service.preview(scope()).payload()));
        assertEquals(STALE_PREVIEW, result.status()); assertNull(result.payload());
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.FAILED), entries.stream().map(AuditEntry::outcome).toList());
    }
    @Test void forgedSelectionRejectedAndScopeProjectionViolationIsIncomplete() {
        var service = service((scope, work) -> AgencyReportResult.success(source("same")));
        var p = service.preview(scope()).payload();
        var forged = new AgencyReportRequest(p.previewToken(), List.of(103L), UUID.randomUUID());
        assertEquals(VALIDATION_ERROR, service.exportResidentsWithScope(forged).status());
        assertTrue(entries.isEmpty());
        var wrong = service((scope, work) -> AgencyReportResult.success(new AgencyReportSourceSnapshot(
                List.of(new AgencyReportRow(103, "Synthetic", "H2", "A2", THUONG_TRU)), Instant.EPOCH, "wrong")));
        assertEquals(INCOMPLETE_DATA, wrong.preview(scope()).status());
    }
    @Test void verifiedEmptyAndUnavailableSourceRemainDistinct() {
        var empty = service((scope, work) -> AgencyReportResult.success(new AgencyReportSourceSnapshot(List.of(), Instant.EPOCH, "verified-empty")));
        var p = empty.preview(scope()).payload(); assertEquals(0, p.count()); assertFalse(p.canConfirm());
        var unavailable = service((scope, work) -> AgencyReportResult.failure(INCOMPLETE_DATA, AgencyReportResult.Field.SOURCE));
        var result = unavailable.preview(scope()); assertEquals(INCOMPLETE_DATA, result.status()); assertNull(result.payload());
    }
    @Test void auditIntentAndTerminalDefiniteFailuresNeverReturnDocument() {
        for (int failAt : List.of(1, 2)) {
            var calls = new AtomicInteger();
            var service = service((scope, work) -> AgencyReportResult.success(source("same")), (entry, work) -> {
                if (calls.incrementAndGet() == failAt) { throw new AgencyReportAudit.NotWrittenException(); }
                entries.add(entry);
            });
            var result = service.exportResidentsWithScope(request(service.preview(scope()).payload()));
            assertEquals(AUDIT_ERROR, result.status()); assertNull(result.payload());
            assertFalse(entries.stream().anyMatch(e -> e.outcome() == AuditOutcome.SUCCESS));
        }
    }
    @Test void ambiguousAuditCommitNeverRegeneratesSameUuidAfterFreshPreview() {
        var calls = new AtomicInteger();
        var service = service((scope, work) -> AgencyReportResult.success(source("same")), (entry, work) -> {
            calls.incrementAndGet(); throw new SQLException("sensitive raw SQL/path must not escape");
        });
        var originalRequest = request(service.preview(scope()).payload());
        var result = service.exportResidentsWithScope(originalRequest);
        assertEquals(UNKNOWN, result.status()); assertNull(result.payload());
        var fresh = service.preview(scope()).payload();
        var retry = service.exportResidentsWithScope(new AgencyReportRequest(fresh.previewToken(), List.of(101L), originalRequest.requestId()));
        assertEquals(BUSY, retry.status()); assertEquals(1, calls.get());
    }
    @Test void durableMetadataPreventsRegenerationAfterRestartOrRelogin() {
        for (var state : List.of(AgencyReportAudit.RequestState.STARTED, AgencyReportAudit.RequestState.SUCCESS,
                AgencyReportAudit.RequestState.FAILED, AgencyReportAudit.RequestState.UNKNOWN)) {
            SessionContext.setCurrentUser(admin);
            var audit = new AgencyReportAudit((entry, work) -> fail("duplicate generation"), (id, work) -> state, guard, Clock.systemUTC());
            var service = new AgencyReportServiceImpl((scope, work) -> AgencyReportResult.success(source("same")), guard, audit);
            services.add(service);
            var result = service.exportResidentsWithScope(request(service.preview(scope()).payload()));
            assertEquals(state == AgencyReportAudit.RequestState.STARTED || state == AgencyReportAudit.RequestState.UNKNOWN ? UNKNOWN : BUSY, result.status());
            assertNull(result.payload());
        }
    }
    @Test void logoutDuringSourceAndAfterTerminalAuditCannotPublishOrAppendFalseFailed() {
        var service = service((scope, work) -> { SessionContext.clear(); return AgencyReportResult.success(source("same")); });
        assertThrows(AccessDeniedException.class, () -> service.preview(scope())); assertTrue(entries.isEmpty());
        SessionContext.setCurrentUser(admin);
        var afterAudit = service((scope, work) -> AgencyReportResult.success(source("same")), (entry, work) -> {
            entries.add(entry); if (entry.outcome() == AuditOutcome.SUCCESS) { SessionContext.setCurrentUser(admin); }
        });
        var request = request(afterAudit.preview(scope()).payload());
        assertThrows(AccessDeniedException.class, () -> afterAudit.exportResidentsWithScope(request));
        assertEquals(List.of(AuditOutcome.STARTED, AuditOutcome.SUCCESS), entries.stream().map(AuditEntry::outcome).toList());
    }
    @Test void liveDocumentRevokedOnSameUserReloginAndFilterChange() {
        var service = service((scope, work) -> AgencyReportResult.success(source("same")));
        var doc = service.exportResidentsWithScope(request(service.preview(scope()).payload())).payload();
        SessionContext.setCurrentUser(admin); assertTrue(doc.isClosed());
        assertThrows(AccessDeniedException.class, () -> doc.present(html -> fail("stale content")));
        var fresh = service((scope, work) -> AgencyReportResult.success(source("same")));
        var report = fresh.exportResidentsWithScope(request(fresh.preview(scope()).payload())).payload();
        assertEquals(SUCCESS, fresh.preview(scope()).status()); assertTrue(report.isClosed());
    }
    @Test void oneProcessWorkerRejectsOtherViewWithoutAccumulatingQueue() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var first = service((scope, work) -> {
            entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) { throw new IllegalStateException(); } }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            return AgencyReportResult.success(source("same"));
        });
        var second = service((scope, work) -> { fail("queued DAO"); return null; });
        var caller = Executors.newSingleThreadExecutor();
        try {
            var running = caller.submit(() -> first.preview(scope()));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(BUSY, second.preview(scope()).status());
            assertEquals(BUSY, first.preview(scope()).status());
            release.countDown(); assertEquals(SUCCESS, running.get(5, TimeUnit.SECONDS).status());
        } finally { release.countDown(); caller.shutdownNow(); }
    }
}
