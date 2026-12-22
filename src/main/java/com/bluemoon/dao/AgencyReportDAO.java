package com.bluemoon.dao;

import com.bluemoon.models.*;
import com.bluemoon.services.AgencyReportResult;
import com.bluemoon.services.AgencyReportResult.Field;
import com.bluemoon.services.AgencyReportResult.Status;
import com.bluemoon.services.AgencyReportWork;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** US017 Dev-2: scoped read-only projection, synthetic admission, bounded verified replay. */
public final class AgencyReportDAO implements AgencyReportRepository {
    private static final ScheduledExecutorService WATCH = Executors.newScheduledThreadPool(1, r -> {
        var t = new Thread(r, "agency-report-jdbc-watch"); t.setDaemon(true); return t;
    });
    private static final ExecutorService ABORT = Executors.newSingleThreadExecutor(r -> {
        var t = new Thread(r, "agency-report-jdbc-abort"); t.setDaemon(true); return t;
    });
    private final AgencyReportConnections connections;
    private final AgencyReportSyntheticSource source;
    private final Clock clock;

    public AgencyReportDAO(AgencyReportConnections connections, AgencyReportSyntheticSource source) {
        this(connections, source, Clock.systemUTC());
    }
    AgencyReportDAO(AgencyReportConnections connections, AgencyReportSyntheticSource source, Clock clock) {
        this.connections = Objects.requireNonNull(connections);
        this.source = Objects.requireNonNull(source); this.clock = Objects.requireNonNull(clock);
    }

    @Override public AgencyReportResult<AgencyReportSourceSnapshot> snapshot(AgencyReportScope scope, AgencyReportWork work) {
        if (scope == null || work == null) { return AgencyReportResult.failure(Status.VALIDATION_ERROR, Field.SCOPE); }
        try {
            check(work);
            try (Connection c = connections.open(work)) {
                check(work);
                // No source reads until explicit catalog admission. No default database or privileged fallback.
                if (!source.catalog().equals(c.getCatalog()) || c.getMetaData().getDatabaseMajorVersion() != 8) { throw new Refusal(Status.INCOMPLETE_DATA); }
                int millis = (int) Math.max(1, Math.min(5000, TimeUnit.NANOSECONDS.toMillis(work.remainingNanos())));
                c.setNetworkTimeout(ABORT, millis);
                c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                c.setReadOnly(true); c.setAutoCommit(false);
                var aborted = new AtomicBoolean();
                var task = WATCH.scheduleAtFixedRate(() -> {
                    if (work.expired() && aborted.compareAndSet(false, true)) { try { c.abort(ABORT); } catch (SQLException ignored) { } }
                }, 1, 10, TimeUnit.MILLISECONDS);
                boolean completed = false;
                try {
                    var budget = new Budget();
                    budget.reserve(262144L + source.residents().size() * 128L + source.households().size() * 256L);
                    var fingerprint = AgencyReportSyntheticSource.digest();
                    admit(c, work, budget, fingerprint);
                    budget.reserve(scope.householdCodes().size() * 256L);
                    var households = new ArrayList<>(scope.householdCodes());
                    Collections.sort(households);
                    var statuses = new ArrayList<>(scope.statuses()); statuses.sort(Comparator.naturalOrder());
                    for (var status : statuses) { hash(fingerprint, status.name()); }
                    var output = new ArrayList<AgencyReportRow>();
                    boolean overRows = false;
                    Instant asOf = clock.instant();
                    for (String household : households) {
                        check(work); hash(fingerprint, household);
                        String apartment = apartment(c, household, work);
                        if (!source.households().contains(household)) { throw new Refusal(Status.INCOMPLETE_DATA); }
                        hash(fingerprint, apartment);
                        long after = 0;
                        while (true) {
                            var page = residents(c, household, after, work);
                            if (page.isEmpty()) { break; }
                            for (var row : page) {
                                check(work); after = row.id();
                                hash(fingerprint, Long.toString(row.id())); hash(fingerprint, row.name());
                                hash(fingerprint, household);
                                long beforeHistory = budget.used;
                                ResidenceStatus status = status(c, row.id(), household, work, budget, fingerprint);
                                budget.used = beforeHistory; // per-resident replay structures are no longer retained
                                hash(fingerprint, status.name());
                                if (scope.statuses().contains(status)) {
                                    if (output.size() == AgencyReportLimits.MAX_ROWS) { overRows = true; }
                                    else {
                                        budget.reserve(1024L + row.name().length() * 4L);
                                        output.add(new AgencyReportRow(row.id(), row.name(), household, apartment, status));
                                    }
                                }
                            }
                        }
                    }
                    // Complete all source validation even after the matching-row sentinel.
                    if (overRows) { throw new Refusal(Status.RESOURCE_LIMIT); }
                    output.sort(Comparator.comparing(AgencyReportRow::apartmentCode).thenComparingLong(AgencyReportRow::residentCode));
                    check(work);
                    var result = AgencyReportResult.success(new AgencyReportSourceSnapshot(output, asOf,
                            HexFormat.of().formatHex(fingerprint.digest())));
                    completed = true;
                    return result;
                } finally {
                    task.cancel(false);
                    // Preserve the primary failure if abort/timeout has already closed the connection.
                    try { c.rollback(); }
                    catch (SQLException cleanup) { if (completed && !work.expired()) { throw cleanup; } }
                    if (completed) { check(work); }
                }
            }
        } catch (Refusal refusal) {
            return AgencyReportResult.failure(refusal.status, Field.SOURCE);
        } catch (SQLTimeoutException timeout) {
            return AgencyReportResult.failure(Status.TIMEOUT, Field.SOURCE);
        } catch (SQLException failure) {
            return AgencyReportResult.failure(work.expired() || timeout(failure) ? Status.TIMEOUT : Status.SYSTEM_ERROR, Field.SOURCE);
        } catch (ResidenceTimeline.Invalid | IllegalArgumentException | NullPointerException invalid) {
            return AgencyReportResult.failure(Status.INCOMPLETE_DATA, Field.SOURCE);
        }
    }

    private void admit(Connection c, AgencyReportWork work, Budget budget, MessageDigest hash) throws SQLException {
        int transactionalTables = 0;
        try (var s = query(c, "SELECT engine FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('residents','households','apartments','residence_changes','residence_baseline_evidence')", work);
             var r = s.executeQuery()) {
            while (r.next()) {
                check(work);
                if (!"InnoDB".equalsIgnoreCase(r.getString(1))) { throw new Refusal(Status.INCOMPLETE_DATA); }
                transactionalTables++;
            }
        }
        if (transactionalTables != 5) { throw new Refusal(Status.INCOMPLETE_DATA); }
        // Refuse schema drift before retrieving text. Widths also bound driver-side row allocations.
        Map<String, Integer> widths = Map.ofEntries(
                Map.entry("residents.ma_ho",20), Map.entry("residents.ho_ten",50),
                Map.entry("households.ma_ho",20), Map.entry("households.so_can_ho",10), Map.entry("apartments.so_can_ho",10),
                Map.entry("residence_changes.loai_su_kien",20), Map.entry("residence_changes.trang_thai_truoc",20),
                Map.entry("residence_changes.trang_thai_sau",20), Map.entry("residence_changes.previous_present_status",20),
                Map.entry("residence_changes.ma_ho_nguon",20), Map.entry("residence_changes.ma_ho_dich",20),
                Map.entry("residence_baseline_evidence.evidence_reference",200), Map.entry("residence_baseline_evidence.evidence_sha256",64),
                Map.entry("residence_baseline_evidence.evidence_kind",30), Map.entry("residence_baseline_evidence.verified_by",100));
        int found = 0;
        try (var s = query(c, "SELECT table_name,column_name,character_maximum_length FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name IN ('residents','households','apartments','residence_changes','residence_baseline_evidence')", work);
             var r = s.executeQuery()) {
            while (r.next()) {
                check(work); Integer max = widths.get(r.getString(1) + "." + r.getString(2));
                if (max != null) {
                    long width = r.getLong(3);
                    if (r.wasNull() || width <= 0 || width > max) { throw new Refusal(Status.INCOMPLETE_DATA); }
                    found++;
                }
            }
        }
        if (found != widths.size()) { throw new Refusal(Status.INCOMPLETE_DATA); }
        try (var s = query(c, "SELECT COUNT(*) FROM residents", work); var r = s.executeQuery()) {
            r.next(); if (r.getLong(1) != source.residents().size()) { throw new Refusal(Status.INCOMPLETE_DATA); }
        }
        // IDs/membership only: no broad Resident entity or unrelated PII, before any name read.
        long after = 0; long count = 0;
        while (true) {
            int page = 0;
            try (var s = query(c, "SELECT ma_nhan_khau,ma_ho FROM residents WHERE ma_nhan_khau>? ORDER BY ma_nhan_khau LIMIT 256", work)) {
                s.setLong(1, after);
                try (var r = s.executeQuery()) {
                    while (r.next()) {
                        check(work); page++; count++; after = r.getLong(1);
                        if (after <= 0 || !source.residents().contains(after)
                                || !source.households().contains(text(r, 2, 20, false))) {
                            throw new Refusal(Status.INCOMPLETE_DATA);
                        }
                    }
                }
            }
            if (page == 0) { break; }
        }
        if (count != source.residents().size()) { throw new Refusal(Status.INCOMPLETE_DATA); }
        hash(hash, source.reference()); hash(hash, source.hash());
    }

    private String apartment(Connection c, String household, AgencyReportWork work) throws SQLException {
        try (var s = query(c, "SELECT h.so_can_ho,a.so_can_ho FROM households h LEFT JOIN apartments a ON a.so_can_ho=h.so_can_ho WHERE BINARY h.ma_ho=BINARY ?", work)) {
            s.setString(1, household);
            try (var r = s.executeQuery()) {
                if (!r.next()) { throw new Refusal(Status.NOT_FOUND); }
                String apartment = text(r, 1, 10, false);
                if (r.getString(2) == null) { throw new Refusal(Status.NOT_FOUND); }
                if (!AgencyReportLimits.validCode(apartment, 10) || r.next()) { throw new Refusal(Status.INCOMPLETE_DATA); }
                return apartment;
            }
        }
    }

    private record ResidentRow(long id, String name) { }
    private List<ResidentRow> residents(Connection c, String household, long after, AgencyReportWork work) throws SQLException {
        var page = new ArrayList<ResidentRow>();
        try (var s = query(c, "SELECT ma_nhan_khau,ho_ten FROM residents WHERE BINARY ma_ho=BINARY ? AND ma_nhan_khau>? ORDER BY ma_nhan_khau LIMIT 256", work)) {
            s.setString(1, household); s.setLong(2, after);
            try (var r = s.executeQuery()) {
                while (r.next()) {
                    check(work); String name = text(r, 2, 50, false);
                    if (name.isBlank()) { throw new Refusal(Status.INCOMPLETE_DATA); }
                    page.add(new ResidentRow(r.getLong(1), name));
                }
            }
        }
        return page;
    }

    private ResidenceStatus status(Connection c, long id, String household, AgencyReportWork work,
            Budget budget, MessageDigest hash) throws SQLException {
        var rows = new ArrayList<ResidenceTimeline.Row>(); long after = 0;
        ResidenceTimeline.Row first = null;
        while (true) {
            int page = 0;
            // Explicit narrow projection: no notes, raw verifier names, resident birth/CCCD/gender or accounts.
            String sql = "SELECT e.id,e.loai_su_kien,e.ngay_hieu_luc,e.effective_at,e.trang_thai_truoc,e.trang_thai_sau,"
                    + "e.previous_present_status,e.ma_ho_nguon,e.ma_ho_dich,e.corrects_event_id,"
                    + "p.evidence_reference,p.evidence_sha256,p.evidence_kind,"
                    + "CASE WHEN p.verified_by IS NULL OR TRIM(p.verified_by)='' THEN 0 ELSE 1 END,"
                    + "SHA2(COALESCE(p.verified_by,''),256) FROM residence_changes e "
                    + "LEFT JOIN residence_baseline_evidence p ON p.event_id=e.id "
                    + "WHERE e.ma_nhan_khau=? AND e.id>? ORDER BY e.id LIMIT 128";
            try (var s = query(c, sql, work)) {
                s.setLong(1, id); s.setLong(2, after);
                try (var r = s.executeQuery()) {
                    while (r.next()) {
                        check(work); budget.reserve(2048); page++; after = r.getLong(1);
                        String type = text(r, 2, 20, false);
                        LocalDate day = r.getObject(3, LocalDate.class);
                        LocalDateTime effective = r.getObject(4, LocalDateTime.class);
                        if (day == null || effective == null) { throw new Refusal(Status.INCOMPLETE_DATA); }
                        String before = text(r, 5, 20, true), next = text(r, 6, 20, false), prior = text(r, 7, 20, true);
                        String from = text(r, 8, 20, true), to = text(r, 9, 20, false);
                        long corrects = r.getLong(10); Long correction = r.wasNull() ? null : corrects;
                        String reference = text(r, 11, 200, true), sha = text(r, 12, 64, true), kind = text(r, 13, 30, true);
                        int verified = r.getInt(14); String verifierDigest = text(r, 15, 64, false);
                        for (String value : Arrays.asList(Long.toString(after), type, day.toString(), effective.toString(),
                                before, next, prior, from, to, correction == null ? null : correction.toString(), reference, sha, kind,
                                Integer.toString(verified), verifierDigest)) { hash(hash, value); }
                        var event = new ResidenceChange(after, id, ResidenceEventType.valueOf(type), day,
                                before == null ? null : ResidenceStatus.valueOf(before), ResidenceStatus.valueOf(next),
                                from, to, correction, null, Instant.EPOCH, null);
                        var row = new ResidenceTimeline.Row(event, effective.toInstant(ZoneOffset.UTC),
                                prior == null ? null : ResidenceStatus.valueOf(prior));
                        if (correction == null && (first == null || row.effectiveAt().isBefore(first.effectiveAt())
                                || row.effectiveAt().equals(first.effectiveAt()) && after < first.event().id())) {
                            first = row;
                        }
                        if (event.loaiSuKien() == ResidenceEventType.BASELINE) {
                            if (!"SYNTHETIC_TEST_ONLY".equals(kind) || !source.reference().equals(reference)
                                    || !source.hash().equalsIgnoreCase(Objects.toString(sha, "")) || verified != 1
                                    || (row.priorPresent() != ResidenceStatus.THUONG_TRU && row.priorPresent() != ResidenceStatus.TAM_TRU
                                        && event.trangThaiSau() == ResidenceStatus.TAM_VANG)
                                    || ((event.trangThaiSau() == ResidenceStatus.THUONG_TRU || event.trangThaiSau() == ResidenceStatus.TAM_TRU)
                                        && event.trangThaiSau() != row.priorPresent())) {
                                throw new Refusal(Status.INCOMPLETE_DATA);
                            }
                        }
                        rows.add(row);
                    }
                }
            }
            if (page == 0) { break; }
        }
        if (first == null) { throw new Refusal(Status.INCOMPLETE_DATA); }
        // Replay reuses the merged US004 correction/transition/household rules, not a copied lifecycle engine.
        var states = ResidenceTimeline.replay(rows);
        check(work);
        if (states.isEmpty()) { throw new Refusal(Status.INCOMPLETE_DATA); }
        var current = states.get(states.size() - 1);
        if (!household.equals(current.household())) { throw new Refusal(Status.INCOMPLETE_DATA); }
        return current.after();
    }

    private static PreparedStatement query(Connection c, String sql, AgencyReportWork work) throws SQLException {
        check(work);
        var s = c.prepareStatement(sql, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
        try {
            s.setFetchSize(AgencyReportLimits.MAX_FETCH_ROWS);
            s.setQueryTimeout((int) Math.max(1, Math.min(AgencyReportLimits.MAX_STATEMENT_SECONDS,
                    (work.remainingNanos() + 999_999_999L) / 1_000_000_000L)));
            return s;
        } catch (SQLException failure) { s.close(); throw failure; }
    }
    private static String text(ResultSet r, int col, int max, boolean nullable) throws SQLException {
        // Schema width bounds these columns; check again for drift/invalid mocked sources.
        String value = r.getString(col);
        if (value == null ? !nullable : value.length() > max) { throw new Refusal(Status.INCOMPLETE_DATA); }
        return value;
    }
    private static void hash(MessageDigest digest, String value) {
        if (value == null) { digest.update(ByteBuffer.allocate(4).putInt(-1).array()); return; }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
    }
    private static void check(AgencyReportWork work) {
        if (work.expired()) { throw new Refusal(Status.TIMEOUT); }
    }
    private static boolean timeout(SQLException failure) {
        if ("HYT00".equals(failure.getSQLState()) || "S1T00".equals(failure.getSQLState())) { return true; }
        Throwable cause = failure;
        for (int i=0; i<8 && cause!=null; i++,cause=cause.getCause()) {
            if (cause instanceof SQLTimeoutException || cause instanceof java.net.SocketTimeoutException) { return true; }
        }
        return false;
    }
    static final class Budget {
        long used;
        void reserve(long bytes) {
            if (bytes < 0 || bytes > AgencyReportLimits.MAX_SOURCE_SCRATCH_BYTES - used) { throw new Refusal(Status.RESOURCE_LIMIT); }
            used += bytes;
        }
    }
    static final class Refusal extends RuntimeException {
        final Status status;
        Refusal(Status status) { super(status.name(), null, false, false); this.status = status; }
    }
}
