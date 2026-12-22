package com.bluemoon.services;

import com.bluemoon.models.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import static com.bluemoon.models.AgencyReportLimits.*;
import static com.bluemoon.services.AgencyReportResult.Status.*;
import static com.bluemoon.services.AgencyReportResult.Field.DOCUMENT;

/** Dev-1 internal staging only. A staged document cannot be presented until terminal audit succeeds. */
final class AgencyReportHtmlRenderer {
    AgencyReportResult<StagedDocument> stage(List<AgencyReportRow> rows, Instant asOf,
                                            AgencyReportWork work, Runnable publicationCheck) {
        Objects.requireNonNull(work);
        Objects.requireNonNull(publicationCheck);
        var buffer = new CappedUtf8(work);
        try {
            if (rows == null || rows.isEmpty() || asOf == null) { return AgencyReportResult.failure(VALIDATION_ERROR, DOCUMENT); }
            if (rows.size() > MAX_ROWS) { return AgencyReportResult.failure(RESOURCE_LIMIT, DOCUMENT); }
            buffer.literal("<!doctype html><html><head><meta charset=\"UTF-8\"><title>SYNTHETIC DEMO</title></head><body><h1>SYNTHETIC DEMO</h1><p>");
            buffer.text(RECEIVER); buffer.literal(" / "); buffer.text(UNIT); buffer.literal("</p><p>");
            buffer.text(REFERENCE); buffer.literal(" / "); buffer.text(PURPOSE); buffer.literal("</p><p>asOf: ");
            buffer.text(asOf.toString()); buffer.literal("; count: "); buffer.text(Integer.toString(rows.size()));
            buffer.literal("</p><table><thead><tr><th>Resident code</th><th>Full name</th><th>Household code</th><th>Apartment code</th><th>Residence status</th></tr></thead><tbody>");
            for (AgencyReportRow row : rows) {
                if (row == null) { throw new Halt(INCOMPLETE_DATA); }
                buffer.literal("<tr><td>"); buffer.text(Long.toString(row.residentCode()));
                buffer.literal("</td><td>"); buffer.text(row.fullName());
                buffer.literal("</td><td>"); buffer.text(row.householdCode());
                buffer.literal("</td><td>"); buffer.text(row.apartmentCode());
                buffer.literal("</td><td>"); buffer.text(row.status().name());
                buffer.literal("</td></tr>");
            }
            buffer.literal("</tbody></table></body></html>");
            buffer.check();
            return AgencyReportResult.success(new StagedDocument(buffer.detach(), buffer.size, rows.size(), asOf, publicationCheck));
        } catch (Halt refusal) {
            return AgencyReportResult.failure(refusal.status, DOCUMENT);
        } finally { buffer.release(); }
    }

    static final class StagedDocument implements AgencyReportDocument {
        private byte[] content;
        private final int bytes;
        private final int count;
        private final Instant asOf;
        private Runnable publicationCheck;
        private boolean published;
        StagedDocument(byte[] content, int bytes, int count, Instant asOf, Runnable publicationCheck) {
            this.content = content; this.bytes = bytes; this.count = count; this.asOf = asOf; this.publicationCheck = publicationCheck;
        }
        /** Orchestrator calls ONLY after durable terminal SUCCESS and fresh session/source/deadline checks. */
        synchronized void publish() {
            if (content == null) { throw new AccessDeniedException("AGENCY_REPORT_CLOSED"); }
            try { publicationCheck.run(); published = true; }
            catch (RuntimeException invalid) { close(); throw invalid; }
        }
        public int count() { return count; }
        public Instant asOf() { return asOf; }
        public int utf8Bytes() { return bytes; }
        public synchronized boolean isClosed() { return content == null; }
        public synchronized void present(Consumer<String> internalViewer) {
            Objects.requireNonNull(internalViewer);
            if (!published || content == null) { throw new AccessDeniedException("AGENCY_REPORT_NOT_PUBLISHED"); }
            try {
                publicationCheck.run();
                internalViewer.accept(new String(content, 0, bytes, StandardCharsets.UTF_8));
            } catch (RuntimeException invalid) { close(); throw invalid; }
        }
        public synchronized void close() {
            if (content != null) { Arrays.fill(content, (byte)0); content = null; }
            published = false; publicationCheck = null;
        }
        @Override public String toString() { return "AgencyReportDocument[redacted]"; }
    }

    private static final class Halt extends RuntimeException {
        final AgencyReportResult.Status status;
        Halt(AgencyReportResult.Status status) { super(status.name(), null, false, false); this.status = status; }
    }
    /** Bytes checked before every append/growth, including multibyte Unicode and escaped expansion. */
    private static final class CappedUtf8 {
        private byte[] data = new byte[4096];
        private int size;
        private int appends;
        private final AgencyReportWork work;
        CappedUtf8(AgencyReportWork work) { this.work = work; }
        void check() { if (work.expired()) { throw new Halt(TIMEOUT); } }
        void literal(String fixedAscii) { for (int i = 0; i < fixedAscii.length(); i++) { append(fixedAscii.charAt(i)); } }
        void text(String text) {
            for (int i = 0; i < text.length();) {
                int cp = text.codePointAt(i); i += Character.charCount(cp);
                switch (cp) {
                    case '&' -> literal("&amp;");
                    case '<' -> literal("&lt;");
                    case '>' -> literal("&gt;");
                    case '"' -> literal("&quot;");
                    case '\'' -> literal("&#39;");
                    default -> append(cp);
                }
            }
        }
        void append(int cp) {
            if ((appends++ & 1023) == 0) { check(); }
            if (cp >= 0xD800 && cp <= 0xDFFF) { throw new Halt(INCOMPLETE_DATA); }
            int bytes = cp <= 0x7F ? 1 : cp <= 0x7FF ? 2 : cp <= 0xFFFF ? 3 : 4;
            if (size > MAX_DOCUMENT_BYTES - bytes) { throw new Halt(RESOURCE_LIMIT); }
            if (size + bytes > data.length) {
                int capacity = Math.min(MAX_DOCUMENT_BYTES, Math.max(size + bytes, data.length * 2));
                var grown = Arrays.copyOf(data, capacity);
                Arrays.fill(data, (byte)0); data = grown;
            }
            if (bytes == 1) { data[size++] = (byte)cp; }
            else {
                if (bytes == 2) { data[size++] = (byte)(0xC0 | cp >> 6); }
                else if (bytes == 3) { data[size++] = (byte)(0xE0 | cp >> 12); data[size++] = (byte)(0x80 | cp >> 6 & 0x3F); }
                else { data[size++] = (byte)(0xF0 | cp >> 18); data[size++] = (byte)(0x80 | cp >> 12 & 0x3F); data[size++] = (byte)(0x80 | cp >> 6 & 0x3F); }
                data[size++] = (byte)(0x80 | cp & 0x3F);
            }
        }
        byte[] detach() { var owned = data; data = null; return owned; }
        void release() { if (data != null) { Arrays.fill(data, (byte)0); data = null; } }
    }
}
