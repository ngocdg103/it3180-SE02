package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import static com.bluemoon.models.ResidenceStatus.*;
import static com.bluemoon.services.AgencyReportResult.Status.*;
import static com.bluemoon.services.AgencyReportResult.Field.*;

class AgencyReportContractTest {
    static AgencyReportRow row(long id) { return new AgencyReportRow(id, "Synthetic & <demo>", "H1", "A1", THUONG_TRU); }
    static AgencyReportScope scope() { return new AgencyReportScope(List.of("H1"), List.of(THUONG_TRU)); }
    static AgencyReportPreview preview(List<AgencyReportRow> rows) {
        return new AgencyReportPreview(rows, rows.size(), Instant.EPOCH, UUID.randomUUID());
    }
    @Test void exactOrderedAllowlistAndTypes() {
        var fields = AgencyReportRow.class.getRecordComponents();
        assertEquals(List.of("residentCode", "fullName", "householdCode", "apartmentCode", "status"),
                Arrays.stream(fields).map(java.lang.reflect.RecordComponent::getName).toList());
        assertEquals(List.of(long.class, String.class, String.class, String.class, ResidenceStatus.class),
                Arrays.stream(fields).map(java.lang.reflect.RecordComponent::getType).toList());
        assertEquals(5, Arrays.stream(AgencyReportRow.class.getDeclaredFields()).filter(f -> !java.lang.reflect.Modifier.isStatic(f.getModifiers())).count());
    }
    @Test void explicitFiltersRejectMissingMalformedAndDuplicates() {
        for (List<String> codes : Arrays.asList(List.<String>of(), List.of(" "), List.of(" H1"), List.of("H1 "),
                List.of("x".repeat(21)), List.of("H1", "H1"), Arrays.asList((String)null))) {
            assertThrows(IllegalArgumentException.class, () -> new AgencyReportScope(codes, List.of(THUONG_TRU)));
        }
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportScope(null, List.of(THUONG_TRU)));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportScope(List.of("H1"), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportScope(List.of("H1"), List.of(TAM_TRU, TAM_TRU)));
        assertEquals(List.of(ResidenceStatus.values()), new AgencyReportScope(List.of("H1"), List.of(ResidenceStatus.values())).statuses());
    }
    @Test void requiredRequestRejectsEmptyDuplicateInvalidAndMissingIdentity() {
        UUID token = UUID.randomUUID(), request = UUID.randomUUID();
        for (List<Long> ids : Arrays.asList(List.<Long>of(), List.of(1L, 1L), List.of(0L), List.of(-1L), Arrays.asList((Long)null))) {
            assertThrows(IllegalArgumentException.class, () -> new AgencyReportRequest(token, ids, request));
        }
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportRequest(null, List.of(1L), request));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportRequest(token, List.of(1L), null));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportRequest(token, null, request));
    }
    @Test void collectionsAreDefensiveAndDiagnosticsContainNoPayload() {
        var codes = new ArrayList<>(List.of("H1"));
        var statuses = new ArrayList<>(List.of(THUONG_TRU));
        var scope = new AgencyReportScope(codes, statuses);
        codes.clear(); statuses.clear();
        assertEquals(List.of("H1"), scope.householdCodes());
        assertThrows(UnsupportedOperationException.class, () -> scope.statuses().clear());
        var rows = new ArrayList<>(List.of(row(1)));
        var p = preview(rows); rows.clear();
        assertEquals(1, p.count());
        assertThrows(UnsupportedOperationException.class, () -> p.rows().clear());
        var ids = new ArrayList<>(List.of(1L));
        var r = new AgencyReportRequest(p.previewToken(), ids, UUID.randomUUID()); ids.clear();
        assertEquals(List.of(1L), r.selectedResidentCodes());
        for (Object dto : List.of(row(1), scope, p, r, new AgencyReportSourceSnapshot(p.rows(), p.asOf(), "secret-evidence"), AgencyReportResult.success(p))) {
            assertFalse(dto.toString().contains("Synthetic &"));
            assertFalse(dto.toString().contains("secret-evidence"));
            assertFalse(dto.toString().contains(p.previewToken().toString()));
        }
    }
    @Test void exactRowLimitAndOverflowNoTruncation() {
        var rows = IntStream.rangeClosed(1, 1000).mapToObj(AgencyReportContractTest::row).toList();
        assertEquals(1000, preview(rows).count());
        assertTrue(preview(rows).canConfirm());
        assertFalse(preview(List.of()).canConfirm());
        var over = new ArrayList<>(rows); over.add(row(1001));
        assertEquals("RESOURCE_LIMIT", assertThrows(IllegalArgumentException.class, () -> preview(over)).getMessage());
        var ids = rows.stream().map(AgencyReportRow::residentCode).toList();
        assertEquals(1000, new AgencyReportRequest(UUID.randomUUID(), ids, UUID.randomUUID()).selectedResidentCodes().size());
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportRequest(UUID.randomUUID(), over.stream().map(AgencyReportRow::residentCode).toList(), UUID.randomUUID()));
    }
    @Test void rowCountOrderingIdentityAndSourceIntegrity() {
        assertThrows(IllegalArgumentException.class, () -> preview(List.of(row(2), row(1))));
        assertThrows(IllegalArgumentException.class, () -> preview(List.of(row(1), row(1))));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportPreview(List.of(row(1)), 0, Instant.EPOCH, UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportSourceSnapshot(List.of(), Instant.EPOCH, ""));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportRow(0, "Demo", "H1", "A1", THUONG_TRU));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportRow(1, "Demo", "H1", "A1", null));
    }
    @Test void errorsHaveNullOutputFixedKeysAndClosedVocabulary() {
        assertEquals(List.of("SUCCESS", "VALIDATION_ERROR", "NOT_FOUND", "INCOMPLETE_DATA", "STALE_PREVIEW", "RESOURCE_LIMIT", "TIMEOUT", "BUSY", "AUDIT_ERROR", "IO_ERROR", "CLEANUP_ERROR", "UNKNOWN", "SYSTEM_ERROR"),
                Arrays.stream(AgencyReportResult.Status.values()).map(Enum::name).toList());
        for (var status : AgencyReportResult.Status.values()) {
            if (status == SUCCESS) { continue; }
            var result = AgencyReportResult.failure(status, SOURCE);
            assertNull(result.payload());
            assertEquals("agencyReport." + status.name(), result.messageKey());
            assertThrows(IllegalArgumentException.class, () -> new AgencyReportResult<>(status, row(1), SOURCE));
        }
        assertThrows(IllegalArgumentException.class, () -> AgencyReportResult.failure(SUCCESS, NONE));
        assertThrows(IllegalArgumentException.class, () -> new AgencyReportResult<>(SUCCESS, null, NONE));
    }
    @Test void approvedTechnicalEnvelopeAndMonotonicDeadline() {
        assertEquals(4_194_304, AgencyReportLimits.MAX_DOCUMENT_BYTES);
        assertEquals(16_777_216, AgencyReportLimits.MAX_SOURCE_SCRATCH_BYTES);
        assertEquals(1000, AgencyReportLimits.MAX_SQL_BINDS);
        assertEquals(256, AgencyReportLimits.MAX_FETCH_ROWS);
        assertEquals(1000, AgencyReportLimits.MAX_REQUEST_IDS);
        assertEquals(5, AgencyReportLimits.MAX_STATEMENT_SECONDS);
        var now = new AtomicLong(100);
        var work = new AgencyReportWork(now::get);
        now.addAndGet(29_999_999_999L); assertFalse(work.expired());
        now.incrementAndGet(); assertTrue(work.expired());
        var cancelled = new AgencyReportWork(); cancelled.cancel(); assertTrue(cancelled.expired());
    }
    @Test void fixedSimulatedMandateCannotBeOverriddenByRequest() {
        assertEquals("BM-US017-DEMO-001", AgencyReportLimits.REFERENCE);
        assertTrue(AgencyReportLimits.RECEIVER.startsWith("Simulated"));
        assertTrue(AgencyReportLimits.UNIT.startsWith("Simulated"));
        assertEquals(List.of("previewToken", "selectedResidentCodes", "requestId"),
                Arrays.stream(AgencyReportRequest.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList());
    }
    @Test void daoServiceAndUiMockCompileAgainstSingleContract() {
        AgencyReportRepository dao = (scope, work) -> AgencyReportResult.success(new AgencyReportSourceSnapshot(List.of(row(1)), Instant.EPOCH, "internal-only"));
        AgencyReportService mock = new AgencyReportService() {
            public AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope) {
                var snapshot = dao.snapshot(scope, new AgencyReportWork()).payload();
                return AgencyReportResult.success(new AgencyReportPreview(snapshot.rows(), snapshot.count(), snapshot.asOf(), UUID.randomUUID()));
            }
            public AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request) {
                return AgencyReportResult.failure(STALE_PREVIEW, PREVIEW_TOKEN);
            }
            public AgencyReportResult<Boolean> close() { return AgencyReportResult.success(true); }
        };
        var p = mock.preview(scope()).payload();
        assertEquals(1, p.rows().get(0).residentCode());
        assertNull(mock.exportResidentsWithScope(new AgencyReportRequest(p.previewToken(), List.of(1L), UUID.randomUUID())).payload());
        assertTrue(mock.close().payload());
    }
}
