package app.dispofold.backup;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

/**
 * The rows of the tables of one schema as the content of a backup:
 * {@code {"tables":[{"name":…,"columns":[…],"rows":[[…],…]},…]}}, tables by name, rows by primary key. Values are
 * null, booleans, whole numbers and strings; a timestamp with time zone is an ISO-8601 string in UTC
 * ({@code 2027-01-02T08:00:00Z}), one without a local ISO-8601 string ({@code 2027-01-03T10:00:00}).
 */
public final class BackupTables {

    /** The longest value, in UTF-16 units. */
    static final int MAX_VALUE = 32 << 20;
    /** Reads and writes the content of a backup. */
    static final com.fasterxml.jackson.core.JsonFactory FACTORY = factory(MAX_VALUE);

    /** Not in a backup: the bookkeeping of the migrations, and folders picked on this machine. */
    static final Set<String> EXCLUDED = Set.of("flyway_schema_history", "picked_root");

    private BackupTables() {
    }

    /** The tables of {@code schema} a backup holds, by name (lower case). */
    static List<String> tables(Connection c, String schema) throws SQLException {
        DatabaseMetaData meta = c.getMetaData();
        Set<String> names = new TreeSet<>();
        try (ResultSet rs = meta.getTables(null, identifier(meta, schema), "%", new String[] { "TABLE" })) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME").toLowerCase(Locale.ROOT);
                if (!EXCLUDED.contains(name)) {
                    names.add(name);
                }
            }
        }
        return new ArrayList<>(names);
    }

    static com.fasterxml.jackson.core.JsonFactory factory(int maxValue) {
        return new com.fasterxml.jackson.core.JsonFactory();
    }

    /** The columns of {@code table} with the kinds of their values, in the table's order. */
    static Map<String, Kind> columnKinds(Connection c, String schema, String table) throws SQLException {
        try (Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("select * from " + schema + "." + table + " where 1 = 0")) {
            ResultSetMetaData meta = rs.getMetaData();
            Map<String, Kind> kinds = new java.util.LinkedHashMap<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                kinds.put(meta.getColumnName(i).toLowerCase(Locale.ROOT), kind(meta, i));
            }
            return kinds;
        }
    }

    static void dump(Connection c, String schema, JsonGenerator g, int maxValue) throws SQLException, IOException {
        dump(c, schema, g);
    }

    /** Writes the rows of all tables of {@code schema} (see the class). */
    public static void dump(Connection c, String schema, JsonGenerator g) throws SQLException, IOException {
        g.writeStartObject();
        g.writeArrayFieldStart("tables");
        for (String table : tables(c, schema)) {
            List<String> key = primaryKey(c, schema, table);
            try (Statement s = c.createStatement();
                    ResultSet rs = s.executeQuery("select * from " + schema + "." + table
                            + (key.isEmpty() ? "" : " order by " + String.join(", ", key)))) {
                ResultSetMetaData meta = rs.getMetaData();
                g.writeStartObject();
                g.writeStringField("name", table);
                g.writeArrayFieldStart("columns");
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    g.writeString(meta.getColumnName(i).toLowerCase(Locale.ROOT));
                }
                g.writeEndArray();
                g.writeArrayFieldStart("rows");
                while (rs.next()) {
                    g.writeStartArray();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        write(g, rs, i, kind(meta, i));
                    }
                    g.writeEndArray();
                }
                g.writeEndArray();
                g.writeEndObject();
            }
        }
        g.writeEndArray();
        g.writeEndObject();
    }

    /**
     * Inserts the rows {@code p} stands before (see the class) into the tables of {@code schema}. A table or column
     * the schema does not have, a value of the wrong kind or a missing part is refused with an
     * {@link IllegalArgumentException}; the caller rolls back.
     */
    public static void load(Connection c, String schema, JsonParser p) throws SQLException, IOException {
        List<String> known = tables(c, schema);
        expect(p, JsonToken.START_OBJECT);
        expectField(p, "tables");
        expect(p, JsonToken.START_ARRAY);
        Set<String> seen = new TreeSet<>();
        while (p.nextToken() == JsonToken.START_OBJECT) {
            expectField(p, "name");
            String table = text(p);
            if (!known.contains(table) || !seen.add(table)) {
                throw new IllegalArgumentException("unknown or repeated table " + table);
            }
            expectField(p, "columns");
            expect(p, JsonToken.START_ARRAY);
            List<String> columns = new ArrayList<>();
            while (p.nextToken() == JsonToken.VALUE_STRING) {
                columns.add(p.getText());
            }
            current(p, JsonToken.END_ARRAY);
            List<Kind> kinds = kinds(c, schema, table, columns);
            String insert = "insert into " + schema + "." + table + " (" + String.join(", ", columns) + ") values ("
                    + String.join(", ", columns.stream().map(x -> "?").toList()) + ")";
            expectField(p, "rows");
            expect(p, JsonToken.START_ARRAY);
            try (PreparedStatement ps = c.prepareStatement(insert)) {
                int batch = 0;
                while (p.nextToken() == JsonToken.START_ARRAY) {
                    for (int i = 0; i < columns.size(); i++) {
                        p.nextToken();
                        set(ps, i + 1, kinds.get(i), p);
                    }
                    expect(p, JsonToken.END_ARRAY);
                    ps.addBatch();
                    if (++batch == 100) {
                        ps.executeBatch();
                        batch = 0;
                    }
                }
                current(p, JsonToken.END_ARRAY);
                if (batch > 0) {
                    ps.executeBatch();
                }
            }
            expect(p, JsonToken.END_OBJECT);
        }
        current(p, JsonToken.END_ARRAY);
        expect(p, JsonToken.END_OBJECT);
    }

    /**
     * The rows per table of the content {@code p} stands before (see the class), without a database; a content of
     * another shape is refused with an {@link IllegalArgumentException}.
     */
    static Map<String, Long> count(JsonParser p, Set<String> tables) throws IOException {
        return count(p);
    }

    public static Map<String, Long> count(JsonParser p) throws IOException {
        Map<String, Long> rows = new TreeMap<>();
        expect(p, JsonToken.START_OBJECT);
        expectField(p, "tables");
        expect(p, JsonToken.START_ARRAY);
        while (p.nextToken() == JsonToken.START_OBJECT) {
            expectField(p, "name");
            String table = text(p);
            expectField(p, "columns");
            expect(p, JsonToken.START_ARRAY);
            p.skipChildren();
            expectField(p, "rows");
            expect(p, JsonToken.START_ARRAY);
            long n = 0;
            while (p.nextToken() == JsonToken.START_ARRAY) {
                p.skipChildren();
                n++;
            }
            current(p, JsonToken.END_ARRAY);
            if (rows.put(table, n) != null) {
                throw new IllegalArgumentException("repeated table " + table);
            }
            expect(p, JsonToken.END_OBJECT);
        }
        current(p, JsonToken.END_ARRAY);
        expect(p, JsonToken.END_OBJECT);
        return rows;
    }

    /** How a column's values are written and read. */
    enum Kind {
        BOOLEAN, NUMBER, TIMESTAMP_UTC, TIMESTAMP, TEXT
    }

    static Kind kind(ResultSetMetaData meta, int i) throws SQLException {
        String name = meta.getColumnTypeName(i).toLowerCase(Locale.ROOT);
        return switch (meta.getColumnType(i)) {
            case Types.BOOLEAN, Types.BIT -> Kind.BOOLEAN;
            case Types.SMALLINT, Types.INTEGER, Types.BIGINT -> Kind.NUMBER;
            case Types.TIMESTAMP_WITH_TIMEZONE -> Kind.TIMESTAMP_UTC;
            // PostgreSQL reports timestamptz as TIMESTAMP
            case Types.TIMESTAMP -> name.contains("tz") || name.contains("time zone") ? Kind.TIMESTAMP_UTC
                    : Kind.TIMESTAMP;
            default -> Kind.TEXT;
        };
    }

    private static List<Kind> kinds(Connection c, String schema, String table, List<String> columns)
            throws SQLException {
        try (Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("select * from " + schema + "." + table + " where 1 = 0")) {
            ResultSetMetaData meta = rs.getMetaData();
            List<String> names = new ArrayList<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                names.add(meta.getColumnName(i).toLowerCase(Locale.ROOT));
            }
            List<Kind> kinds = new ArrayList<>();
            for (String column : columns) {
                int i = names.indexOf(column);
                if (i < 0 || columns.indexOf(column) != columns.lastIndexOf(column)) {
                    throw new IllegalArgumentException("unknown or repeated column " + table + "." + column);
                }
                kinds.add(kind(meta, i + 1));
            }
            return kinds;
        }
    }

    private static void write(JsonGenerator g, ResultSet rs, int i, Kind kind) throws SQLException, IOException {
        switch (kind) {
            case BOOLEAN -> {
                boolean v = rs.getBoolean(i);
                if (rs.wasNull()) {
                    g.writeNull();
                } else {
                    g.writeBoolean(v);
                }
            }
            case NUMBER -> {
                long v = rs.getLong(i);
                if (rs.wasNull()) {
                    g.writeNull();
                } else {
                    g.writeNumber(v);
                }
            }
            case TIMESTAMP_UTC -> {
                OffsetDateTime v = rs.getObject(i, OffsetDateTime.class);
                if (v == null) {
                    g.writeNull();
                } else {
                    g.writeString(DateTimeFormatter.ISO_OFFSET_DATE_TIME
                            .format(v.withOffsetSameInstant(ZoneOffset.UTC)));
                }
            }
            case TIMESTAMP -> {
                LocalDateTime v = rs.getObject(i, LocalDateTime.class);
                if (v == null) {
                    g.writeNull();
                } else {
                    g.writeString(DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(v));
                }
            }
            case TEXT -> {
                String v = rs.getString(i);
                if (v == null) {
                    g.writeNull();
                } else {
                    g.writeString(v);
                }
            }
        }
    }

    private static void set(PreparedStatement ps, int i, Kind kind, JsonParser p) throws SQLException, IOException {
        JsonToken t = p.currentToken();
        if (t == JsonToken.VALUE_NULL) {
            ps.setObject(i, null);
            return;
        }
        switch (kind) {
            case BOOLEAN -> {
                if (!t.isBoolean()) {
                    throw new IllegalArgumentException("boolean expected");
                }
                ps.setBoolean(i, p.getBooleanValue());
            }
            case NUMBER -> {
                if (t != JsonToken.VALUE_NUMBER_INT) {
                    throw new IllegalArgumentException("whole number expected");
                }
                ps.setLong(i, p.getLongValue());
            }
            case TIMESTAMP_UTC -> ps.setObject(i, OffsetDateTime.parse(text(t, p)));
            case TIMESTAMP -> ps.setObject(i, LocalDateTime.parse(text(t, p)));
            case TEXT -> ps.setString(i, text(t, p));
        }
    }

    private static List<String> primaryKey(Connection c, String schema, String table) throws SQLException {
        DatabaseMetaData meta = c.getMetaData();
        List<String> key = new ArrayList<>();
        List<Short> order = new ArrayList<>();
        try (ResultSet rs = meta.getPrimaryKeys(null, identifier(meta, schema), identifier(meta, table))) {
            while (rs.next()) {
                key.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
                order.add(rs.getShort("KEY_SEQ"));
            }
        }
        List<String> sorted = new ArrayList<>(key);
        sorted.sort((a, b) -> Short.compare(order.get(key.indexOf(a)), order.get(key.indexOf(b))));
        return sorted;
    }

    /** An unquoted name as the database stores it (H2 upper case, PostgreSQL lower case). */
    static String identifier(DatabaseMetaData meta, String name) throws SQLException {
        return meta.storesUpperCaseIdentifiers() ? name.toUpperCase(Locale.ROOT) : name.toLowerCase(Locale.ROOT);
    }

    private static String text(JsonParser p) throws IOException {
        return text(p.nextToken(), p);
    }

    private static String text(JsonToken t, JsonParser p) throws IOException {
        if (t != JsonToken.VALUE_STRING) {
            throw new IllegalArgumentException("text expected");
        }
        return p.getText();
    }

    private static void expect(JsonParser p, JsonToken token) throws IOException {
        current(p.nextToken(), token);
    }

    private static void current(JsonParser p, JsonToken token) {
        current(p.currentToken(), token);
    }

    private static void current(JsonToken t, JsonToken token) {
        if (t != token) {
            throw new IllegalArgumentException(token + " expected, found " + t);
        }
    }

    private static void expectField(JsonParser p, String name) throws IOException {
        expect(p, JsonToken.FIELD_NAME);
        if (!p.currentName().equals(name)) {
            throw new IllegalArgumentException("field " + name + " expected, found " + p.currentName());
        }
    }
}
