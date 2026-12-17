package app.dispofold.backup;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Contents and files of backups for tests, made from the tables of a schema. */
final class TestContent {

    private TestContent() {
    }

    /** Every table a backup of {@code schema} holds, with all its columns, by name. */
    static Map<String, List<String>> tables(Connection c, String schema) throws SQLException {
        Map<String, List<String>> tables = new TreeMap<>();
        for (String table : BackupTables.tables(c, schema)) {
            tables.put(table, List.copyOf(BackupTables.columnKinds(c, schema, table).keySet()));
        }
        return tables;
    }

    /** The content of a backup with these tables and columns and no rows. */
    static String empty(Map<String, List<String>> tables) {
        return tables.entrySet().stream()
                .map(t -> "{\"name\":\"" + t.getKey() + "\",\"columns\":["
                        + t.getValue().stream().map(x -> "\"" + x + "\"").collect(Collectors.joining(","))
                        + "],\"rows\":[]}")
                .collect(Collectors.joining(",", "{\"tables\":[", "]}"));
    }

    /** A backup of {@code content} under {@code password}, its header naming {@code tables} with no rows each. */
    static byte[] file(String password, String schemaVersion, Map<String, List<String>> tables, byte[] content)
            throws IOException, BackupException {
        TreeMap<String, Long> rows = new TreeMap<>();
        tables.keySet().forEach(t -> rows.put(t, 0L));
        return file(password, schemaVersion, rows, content);
    }

    /** A backup of {@code content} under {@code password}, its header naming {@code rows} per table. */
    static byte[] file(String password, String schemaVersion, TreeMap<String, Long> rows, byte[] content)
            throws IOException, BackupException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BackupFile.LIMITS.write(out, password, new BackupFile.Header(Instant.parse("2027-01-02T08:00:00Z"), "0.1.0",
                schemaVersion, "server", rows), o -> o.write(content));
        return out.toByteArray();
    }

    static byte[] file(String password, String schemaVersion, Map<String, List<String>> tables, String content)
            throws IOException, BackupException {
        return file(password, schemaVersion, tables, content.getBytes(StandardCharsets.UTF_8));
    }
}
