package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.AuditAction;
import com.bluemoon.models.AuditOutcome;
import com.bluemoon.models.Permission;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;

/**
 * US-019 backup/restore of the sample dataset (WBS 2.3.2.2.4). ADMIN only.
 *
 * Backup = one TSV file per table + manifest.properties (columns, row count, SHA-256 per table), read in one
 * REPEATABLE READ snapshot. users.password_hash is replaced by a placeholder: no credential leaves the DB.
 * Restore only into a clean database whose name ends in _test and is not the application's own database;
 * manifest, checksums, schema and emptiness are all checked before the first write, the rows go in through
 * one transaction, and the restored data is re-read and compared with the manifest before commit.
 * Intent (STARTED) and result (SUCCESS/FAILED) are audited in the application database.
 */
public final class BackupRestoreService {
    public static final String FORMAT = "bluemoon-backup-1";
    /** FK parent-first order: restore inserts in this order with FK checks left on. */
    public static final List<String> TABLES = List.of("users", "apartments", "households", "residents",
            "fee_types", "fee_rates", "billing_periods", "invoices", "invoice_lines", "phieu_thu",
            "apartment_credit", "audit_logs");
    static final String NO_CREDENTIAL = "!restored-without-credential";
    static final String MANIFEST = "manifest.properties";
    private static final DateTimeFormatter ID = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    /** A refused or failed backup/restore; the message is safe to show to the ADMIN. */
    public static final class Refused extends Exception {
        Refused(String message) { super(message); }
        Refused(String message, Throwable cause) { super(message, cause); }
    }

    /** Rows per table, in TABLES order. */
    public record Report(String backupId, Map<String, Long> rows) {
        public Report { rows = Map.copyOf(rows); }
    }

    private final DatabaseConnection source;
    private final AuthorizationService authorization;
    private final SessionAuditTrail trail;
    private final AuditLogDAO auditLog;
    private final Clock clock;

    public BackupRestoreService(DatabaseConnection source, AuthorizationService authorization) {
        this(source, authorization, new SessionAuditTrail(), Clock.systemUTC());
    }

    // Test seam: controlled audit actor / clock.
    BackupRestoreService(DatabaseConnection source, AuthorizationService authorization, SessionAuditTrail trail, Clock clock) {
        this.source = Objects.requireNonNull(source);
        this.authorization = Objects.requireNonNull(authorization);
        this.trail = Objects.requireNonNull(trail);
        this.auditLog = new AuditLogDAO(source);
        this.clock = Objects.requireNonNull(clock);
    }

    public Report backup(Path directory) throws Refused {
        authorization.requirePermission(Permission.DATA_BACKUP);
        Objects.requireNonNull(directory);
        try {
            if (Files.exists(directory)) {
                boolean empty;
                try (var entries = Files.list(directory)) { empty = entries.findAny().isEmpty(); }
                if (!empty) { throw new Refused("Thư mục sao lưu phải là thư mục trống hoặc chưa tồn tại."); }
            }
        } catch (IOException unreadable) {
            throw new Refused("Không đọc được thư mục sao lưu.", unreadable);
        }
        var id = "BK-" + ID.format(clock.instant());
        audit(AuditAction.DATA_BACKUP, id, AuditOutcome.STARTED, Map.of("backup_id", id),
                "Không ghi được nhật ký; chưa thực hiện sao lưu.");
        try {
            Files.createDirectories(directory);
            var manifest = new Properties();
            var rows = new LinkedHashMap<String, Long>();
            try (var c = source.getConnection()) {
                c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                c.setReadOnly(true);
                c.setAutoCommit(false);
                try {
                    manifest.setProperty("source_database", c.getCatalog());
                    for (var table : TABLES) {
                        var columns = columns(c, table);
                        if (columns.isEmpty()) { throw new SQLException("Missing table " + table); }
                        var lines = dump(c, table, columns);
                        var bytes = String.join("", lines).getBytes(StandardCharsets.UTF_8);
                        Files.write(directory.resolve(table + ".tsv"), bytes);
                        manifest.setProperty(table + ".columns", String.join(",", columns));
                        manifest.setProperty(table + ".rows", String.valueOf(lines.size()));
                        manifest.setProperty(table + ".sha256", sha256(bytes));
                        rows.put(table, (long) lines.size());
                    }
                } finally {
                    c.rollback();
                }
            }
            manifest.setProperty("format", FORMAT);
            manifest.setProperty("backup_id", id);
            manifest.setProperty("created_at", clock.instant().toString());
            manifest.setProperty("tables", String.join(",", TABLES));
            manifest.setProperty("redacted", "users.password_hash");
            try (Writer out = Files.newBufferedWriter(directory.resolve(MANIFEST), StandardCharsets.UTF_8)) {
                manifest.store(out, "BlueMoon US-019 backup");
            }
            var report = new Report(id, rows);
            audit(AuditAction.DATA_BACKUP, id, AuditOutcome.SUCCESS, summary(id, null, report),
                    "Đã ghi bản sao lưu nhưng không ghi được nhật ký kết quả; không coi là thành công.");
            return report;
        } catch (IOException | SQLException | RuntimeException failure) {
            auditFailure(AuditAction.DATA_BACKUP, id, null);
            throw new Refused("Sao lưu thất bại; không có bản sao lưu hợp lệ.", failure);
        }
    }

    public Report restore(Path directory, DatabaseConnection target) throws Refused {
        authorization.requirePermission(Permission.DATA_RESTORE);
        Objects.requireNonNull(directory);
        Objects.requireNonNull(target);
        var manifest = readManifest(directory);
        var id = manifest.getProperty("backup_id", "");
        var data = new LinkedHashMap<String, List<String>>();
        var columns = new LinkedHashMap<String, List<String>>();
        for (var table : TABLES) {
            byte[] bytes;
            try { bytes = Files.readAllBytes(directory.resolve(table + ".tsv")); }
            catch (IOException missing) { throw new Refused("Bản sao lưu thiếu dữ liệu bảng " + table + ".", missing); }
            if (!sha256(bytes).equals(manifest.getProperty(table + ".sha256"))) {
                throw new Refused("Bản sao lưu bị hỏng: checksum bảng " + table + " không khớp manifest.");
            }
            var lines = lines(new String(bytes, StandardCharsets.UTF_8));
            if (!String.valueOf(lines.size()).equals(manifest.getProperty(table + ".rows"))) {
                throw new Refused("Bản sao lưu bị hỏng: số dòng bảng " + table + " không khớp manifest.");
            }
            data.put(table, lines);
            columns.put(table, List.of(manifest.getProperty(table + ".columns", "").split(",")));
        }
        String targetDb;
        try (var t = target.getConnection()) {
            targetDb = t.getCatalog();
            requireSafeTarget(targetDb);
            for (var table : TABLES) {
                if (!Set.copyOf(columns(t, table)).equals(Set.copyOf(columns.get(table)))) {
                    throw new Refused("Schema CSDL đích không tương thích với bản sao lưu (bảng " + table + ").");
                }
                try (var s = t.createStatement(); var r = s.executeQuery("SELECT EXISTS(SELECT 1 FROM `" + table + "`)")) {
                    r.next();
                    if (r.getBoolean(1)) { throw new Refused("CSDL đích không sạch: bảng " + table + " đã có dữ liệu."); }
                }
            }
            audit(AuditAction.DATA_RESTORE, id, AuditOutcome.STARTED, Map.of("backup_id", id, "co_so_du_lieu", targetDb),
                    "Không ghi được nhật ký; chưa thực hiện khôi phục.");
            var rows = new LinkedHashMap<String, Long>();
            t.setAutoCommit(false);
            try {
                for (var table : TABLES) { insert(t, table, columns.get(table), data.get(table)); }
                for (var table : TABLES) {
                    var restored = String.join("", dump(t, table, columns.get(table))).getBytes(StandardCharsets.UTF_8);
                    if (!sha256(restored).equals(manifest.getProperty(table + ".sha256"))) {
                        throw new Refused("Dữ liệu sau khôi phục không khớp manifest (bảng " + table + ").");
                    }
                    rows.put(table, (long) data.get(table).size());
                }
                t.commit();
            } catch (Refused | SQLException | RuntimeException failure) {
                try { t.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                auditFailure(AuditAction.DATA_RESTORE, id, targetDb);
                if (failure instanceof Refused refused) { throw refused; }
                throw new Refused("Khôi phục thất bại; CSDL đích đã được hoàn tác.", failure);
            }
            var report = new Report(id, rows);
            audit(AuditAction.DATA_RESTORE, id, AuditOutcome.SUCCESS, summary(id, targetDb, report),
                    "Đã khôi phục nhưng không ghi được nhật ký kết quả; không coi là thành công.");
            return report;
        } catch (SQLException failure) {
            throw new Refused("Không kết nối/kiểm tra được CSDL đích; chưa ghi dữ liệu.", failure);
        }
    }

    /** AC07: name ends in _test, is not the app's own DB, and does not look like production/demo. */
    private void requireSafeTarget(String targetDb) throws Refused, SQLException {
        String sourceDb;
        try (var c = source.getConnection()) { sourceDb = c.getCatalog(); }
        var name = targetDb == null ? "" : targetDb.toLowerCase(Locale.ROOT);
        if (!name.endsWith("_test") || name.equalsIgnoreCase(sourceDb) || name.contains("prod") || name.contains("demo")) {
            throw new Refused("Chỉ được khôi phục vào CSDL kiểm thử riêng (tên kết thúc _test, khác CSDL ứng dụng).");
        }
    }

    private static Properties readManifest(Path directory) throws Refused {
        var manifest = new Properties();
        try (Reader in = Files.newBufferedReader(directory.resolve(MANIFEST), StandardCharsets.UTF_8)) {
            manifest.load(in);
        } catch (IOException missing) {
            throw new Refused("Không đọc được manifest của bản sao lưu.", missing);
        }
        if (!FORMAT.equals(manifest.getProperty("format"))
                || !String.join(",", TABLES).equals(manifest.getProperty("tables"))) {
            throw new Refused("Bản sao lưu không đúng định dạng/schema " + FORMAT + ".");
        }
        return manifest;
    }

    private void audit(AuditAction action, String id, AuditOutcome outcome, Map<String, ?> after, String refusal)
            throws Refused {
        try {
            auditLog.append(trail.entry(action, id, outcome, null, after));
        } catch (SQLException | RuntimeException failure) {
            if (outcome != AuditOutcome.STARTED) { auditFailure(action, id, null); }
            throw new Refused(refusal, failure);
        }
    }

    private void auditFailure(AuditAction action, String id, String targetDb) {
        var after = new LinkedHashMap<String, Object>();
        after.put("backup_id", id);
        if (targetDb != null) { after.put("co_so_du_lieu", targetDb); }
        try {
            auditLog.append(trail.entry(action, id, AuditOutcome.FAILED, null, after));
        } catch (SQLException | RuntimeException ignored) {
            // The caller already reports failure; nothing is claimed as successful.
        }
    }

    private static Map<String, Object> summary(String id, String targetDb, Report report) {
        var after = new LinkedHashMap<String, Object>();
        after.put("backup_id", id);
        if (targetDb != null) { after.put("co_so_du_lieu", targetDb); }
        after.put("so_bang", report.rows().size());
        after.put("so_dong", report.rows().values().stream().mapToLong(Long::longValue).sum());
        return after;
    }

    /** Stored (non-generated) columns, in table order. Empty if the table does not exist. */
    static List<String> columns(Connection c, String table) throws SQLException {
        var result = new ArrayList<String>();
        try (var s = c.prepareStatement("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
                + "AND TABLE_NAME = ? AND EXTRA NOT LIKE '%GENERATED%' ORDER BY ORDINAL_POSITION")) {
            s.setString(1, table);
            try (var r = s.executeQuery()) { while (r.next()) { result.add(r.getString(1)); } }
        }
        return result;
    }

    /** One encoded line per row, ordered by primary key; password_hash is never read out. */
    // ponytail: whole table in memory, fine for the ~100-apartment sample; stream to file if real volumes appear.
    private static List<String> dump(Connection c, String table, List<String> columns) throws SQLException {
        var keys = new java.util.TreeMap<Short, String>();
        try (var r = c.getMetaData().getPrimaryKeys(c.getCatalog(), null, table)) {
            while (r.next()) { keys.put(r.getShort("KEY_SEQ"), r.getString("COLUMN_NAME")); }
        }
        var order = keys.isEmpty() ? "1" : "`" + String.join("`, `", keys.values()) + "`";
        var lines = new ArrayList<String>();
        try (var s = c.createStatement(); var r = s.executeQuery(
                "SELECT `" + String.join("`, `", columns) + "` FROM `" + table + "` ORDER BY " + order)) {
            while (r.next()) {
                var line = new StringBuilder();
                for (int i = 0; i < columns.size(); i++) {
                    if (i > 0) { line.append('\t'); }
                    var value = "users".equals(table) && "password_hash".equals(columns.get(i)) ? NO_CREDENTIAL : r.getString(i + 1);
                    line.append(encode(value));
                }
                lines.add(line.append('\n').toString());
            }
        }
        return lines;
    }

    private static void insert(Connection c, String table, List<String> columns, List<String> lines) throws SQLException {
        if (lines.isEmpty()) { return; }
        var sql = "INSERT INTO `" + table + "` (`" + String.join("`, `", columns) + "`) VALUES ("
                + "?, ".repeat(columns.size() - 1) + "?)";
        try (var s = c.prepareStatement(sql)) {
            for (var line : lines) {
                var values = decode(line.substring(0, line.length() - 1));
                if (values.size() != columns.size()) { throw new SQLException("Column count mismatch in " + table); }
                for (int i = 0; i < values.size(); i++) {
                    if (values.get(i) == null) { s.setNull(i + 1, Types.VARCHAR); } else { s.setString(i + 1, values.get(i)); }
                }
                s.addBatch();
            }
            s.executeBatch();
        }
    }

    private static List<String> lines(String text) {
        var result = new ArrayList<String>();
        int start = 0;
        for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', start)) {
            result.add(text.substring(start, i + 1));
            start = i + 1;
        }
        return result;
    }

    /** MySQL-style: \N = NULL; backslash, tab, newline and CR escaped. */
    static String encode(String value) {
        if (value == null) { return "\\N"; }
        return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r");
    }

    static List<String> decode(String line) {
        var values = new ArrayList<String>();
        var current = new StringBuilder();
        boolean isNull = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '\t') {
                values.add(isNull ? null : current.toString());
                current.setLength(0);
                isNull = false;
            } else if (ch == '\\' && i + 1 < line.length()) {
                char next = line.charAt(++i);
                switch (next) {
                    case 'N': isNull = true; break;
                    case 't': current.append('\t'); break;
                    case 'n': current.append('\n'); break;
                    case 'r': current.append('\r'); break;
                    default: current.append(next);
                }
            } else {
                current.append(ch);
            }
        }
        values.add(isNull ? null : current.toString());
        return values;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
