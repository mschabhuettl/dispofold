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

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamReadConstraints;

/**
 * The rows of the tables of one schema as the content of a backup:
 * {@code {"tables":[{"name":…,"columns":[…],"rows":[[…],…]},…]}}, tables by name, rows by primary key. Values are
 * null, booleans, whole numbers and strings; a timestamp with time zone is an ISO-8601 string in UTC
 * ({@code 2027-01-02T08:00:00Z}), one without a local ISO-8601 string ({@code 2027-01-03T10:00:00}).
 */
public final class BackupTables {

    /**
     * The longest value, in UTF-16 units: above anything the program stores itself (an import may have 50 MB, and
     * lands whole in one value of the dataset).
     */
    public static final int MAX_VALUE = 64 << 20;
    /** Reads and writes the content of a backup. */
    static final JsonFactory FACTORY = factory(MAX_VALUE);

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
                String stored = rs.getString("TABLE_NAME");
                String name = stored.toLowerCase(Locale.ROOT);
                if (!EXCLUDED.contains(name)) {
                    names.add(plain(meta, stored, "table"));
                }
            }
        }
        return new ArrayList<>(names);
    }

    /** Columns per table at most. */
    static final int MAX_COLUMNS = 256;
    /**
     * The characters of the values a batch of the load holds before it is sent: at most this much and the row that
     * goes beyond it, so the memory holds the largest row and up to this much besides.
     */
    static final long BATCH_CHARACTERS = 1 << 20;
    /** Rows fetched per step from the database while writing. */
    /** Rows per step of the cursor: one, as a single row may carry values of up to {@link #MAX_VALUE} each. */
    static final int FETCH = 1;

    /**
     * A parser of the content {@code in}: UTF-8 only, starting with the object (no byte order mark, no space); what
     * Jackson would detect by itself otherwise (UTF-16, UTF-32) is refused, malformed UTF-8 too
     * ({@link java.nio.charset.CharacterCodingException}).
     */
    static JsonParser parser(java.io.InputStream in) throws IOException {
        java.io.PushbackInputStream start = new java.io.PushbackInputStream(in, 1);
        int first = start.read();
        if (first != '{') {
            throw new IllegalArgumentException("content does not start with {");
        }
        start.unread(first);
        return FACTORY.createParser(new java.io.InputStreamReader(start, java.nio.charset.StandardCharsets.UTF_8
                .newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)));
    }

    /** A factory whose parsers take strings of up to {@code maxValue} UTF-16 units. */
    static JsonFactory factory(int maxValue) {
        return JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder().maxStringLength(maxValue).build()).build();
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

    /**
     * Writes the rows of all tables of {@code schema} (see the class), with a cursor in steps of {@value #FETCH}
     * rows (autocommit is off); a value longer than {@code maxValue} is refused (backup.valueTooLarge), a column of a
     * type the format does not know stops the writer.
     */
    static void dump(Connection c, String schema, JsonGenerator g, int maxValue) throws SQLException, IOException {
        g.writeStartObject();
        g.writeArrayFieldStart("tables");
        for (String table : tables(c, schema)) {
            List<String> key = primaryKey(c, schema, table);
            try (Statement s = c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
                s.setFetchSize(FETCH);
                try (ResultSet rs = s.executeQuery("select * from " + schema + "." + table
                        + (key.isEmpty() ? "" : " order by " + String.join(", ", key)))) {
                    ResultSetMetaData meta = rs.getMetaData();
                    List<Kind> kinds = new ArrayList<>();
                    g.writeStartObject();
                    g.writeStringField("name", table);
                    g.writeArrayFieldStart("columns");
                    if (meta.getColumnCount() > MAX_COLUMNS) {
                        throw new IllegalArgumentException("more columns than the format holds in " + table);
                    }
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        g.writeString(plain(c.getMetaData(), meta.getColumnName(i), "column"));
                        kinds.add(kind(meta, i));
                    }
                    g.writeEndArray();
                    g.writeArrayFieldStart("rows");
                    while (rs.next()) {
                        g.writeStartArray();
                        for (int i = 1; i <= kinds.size(); i++) {
                            write(g, rs, i, kinds.get(i - 1), maxValue, table);
                        }
                        g.writeEndArray();
                    }
                    g.writeEndArray();
                    g.writeEndObject();
                }
            }
        }
        g.writeEndArray();
        g.writeEndObject();
    }

    /** Writes the rows of all tables of {@code schema} (see the class). */
    public static void dump(Connection c, String schema, JsonGenerator g) throws SQLException, IOException {
        dump(c, schema, g, MAX_VALUE);
    }

    /**
     * Inserts the rows {@code p} stands before (see the class) into the tables of {@code schema}. A table or column
     * the schema does not have, a value of the wrong kind, a missing part or anything after the document is refused
     * with an {@link IllegalArgumentException} as soon as it is read; the caller rolls back.
     */
    public static void load(Connection c, String schema, JsonParser p) throws SQLException, IOException {
        load(c, schema, p, BATCH_CHARACTERS);
    }

    /** As {@link #load(Connection, String, JsonParser)}, a batch sent once its values reach {@code batchCharacters}. */
    static void load(Connection c, String schema, JsonParser p, long batchCharacters) throws SQLException, IOException {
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
            Map<String, Kind> schemaColumns = columnKinds(c, schema, table);
            expectField(p, "columns");
            List<String> columns = columns(p, schemaColumns.keySet());
            List<Kind> kinds = columns.stream().map(schemaColumns::get).toList();
            String insert = "insert into " + schema + "." + table + " (" + String.join(", ", columns) + ") values ("
                    + String.join(", ", columns.stream().map(x -> "?").toList()) + ")";
            expectField(p, "rows");
            expect(p, JsonToken.START_ARRAY);
            try (PreparedStatement ps = c.prepareStatement(insert)) {
                int batch = 0;
                long held = 0;
                while (p.nextToken() == JsonToken.START_ARRAY) {
                    for (int i = 0; i < columns.size(); i++) {
                        if (p.nextToken() == JsonToken.VALUE_STRING) {
                            held += p.getTextLength();
                        }
                        set(ps, i + 1, kinds.get(i), p);
                    }
                    expect(p, JsonToken.END_ARRAY);
                    ps.addBatch();
                    // a batch keeps its values until it is sent: at most 100 rows, and few rows of large values
                    if (++batch == 100 || held >= batchCharacters) {
                        ps.executeBatch();
                        batch = 0;
                        held = 0;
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
        end(p);
    }

    /**
     * The rows per table of the content {@code p} stands before (see the class), without a database: only the
     * tables of the manifest ({@code tables}), each once, column names of the short pattern, each row with a value
     * per column, every value read as the restore reads it. Anything else is refused with an
     * {@link IllegalArgumentException} as soon as it is read.
     */
    static Map<String, Long> count(JsonParser p, Set<String> tables) throws IOException {
        Map<String, Long> rows = new TreeMap<>();
        expect(p, JsonToken.START_OBJECT);
        expectField(p, "tables");
        expect(p, JsonToken.START_ARRAY);
        while (p.nextToken() == JsonToken.START_OBJECT) {
            expectField(p, "name");
            String table = text(p);
            if (!tables.contains(table) || rows.containsKey(table)) {
                throw new IllegalArgumentException("unexpected or repeated table " + table);
            }
            expectField(p, "columns");
            int columns = columns(p, null).size();
            expectField(p, "rows");
            expect(p, JsonToken.START_ARRAY);
            long n = 0;
            while (p.nextToken() == JsonToken.START_ARRAY) {
                for (int i = 0; i < columns; i++) {
                    value(p.nextToken(), p);
                }
                expect(p, JsonToken.END_ARRAY);
                n++;
            }
            current(p, JsonToken.END_ARRAY);
            rows.put(table, n);
            expect(p, JsonToken.END_OBJECT);
        }
        current(p, JsonToken.END_ARRAY);
        expect(p, JsonToken.END_OBJECT);
        end(p);
        return rows;
    }

    /** The column names, each checked as it is read: the short pattern, once each, of {@code allowed} if given. */
    private static List<String> columns(JsonParser p, Set<String> allowed) throws IOException {
        expect(p, JsonToken.START_ARRAY);
        List<String> columns = new ArrayList<>();
        while (p.nextToken() == JsonToken.VALUE_STRING) {
            String name = p.getText();
            if (!BackupFile.NAME.matcher(name).matches() || columns.contains(name) || columns.size() == MAX_COLUMNS
                    || (allowed != null && !allowed.contains(name))) {
                throw new IllegalArgumentException("unknown, repeated or too many columns: " + name);
            }
            columns.add(name);
        }
        current(p, JsonToken.END_ARRAY);
        return columns;
    }

    /** A value as the restore takes it: null, a truth value, a whole number of 64 bits or a string. */
    private static void value(JsonToken t, JsonParser p) throws IOException {
        if (t == JsonToken.VALUE_STRING) {
            // decoded whole, within the limit of the factory
            p.getText();
        } else if (t == JsonToken.VALUE_NUMBER_INT) {
            wholeNumber(p);
        } else if (t != JsonToken.VALUE_NULL && t != JsonToken.VALUE_TRUE && t != JsonToken.VALUE_FALSE) {
            throw new IllegalArgumentException("value expected, found " + t);
        }
    }

    private static void wholeNumber(JsonParser p) throws IOException {
        JsonParser.NumberType type = p.getNumberType();
        if (type != JsonParser.NumberType.INT && type != JsonParser.NumberType.LONG) {
            throw new IllegalArgumentException("whole number of 64 bits expected");
        }
    }

    /** Nothing after the document, not even white space. */
    private static void end(JsonParser p) throws IOException {
        long at = offset(p);
        if (p.nextToken() != null || offset(p) != at) {
            throw new IllegalArgumentException("content after the end of the document");
        }
    }

    private static long offset(JsonParser p) {
        com.fasterxml.jackson.core.JsonLocation l = p.currentLocation();
        return l.getByteOffset() >= 0 ? l.getByteOffset() : l.getCharOffset();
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
            case Types.CHAR, Types.VARCHAR, Types.LONGVARCHAR, Types.CLOB, Types.NCHAR, Types.NVARCHAR,
                    Types.LONGNVARCHAR, Types.NCLOB -> Kind.TEXT;
            // a new kind of value needs a new version of the format
            default -> throw new IllegalStateException("column " + meta.getColumnName(i) + " of type " + name
                    + " is not in the format of a backup");
        };
    }

    private static void write(JsonGenerator g, ResultSet rs, int i, Kind kind, int maxValue, String table)
            throws SQLException, IOException {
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
                } else if (v.length() > maxValue) {
                    // not to happen (the limit is above what the program stores): named, so that it can be reported
                    String column = rs.getMetaData().getColumnName(i).toLowerCase(Locale.ROOT);
                    throw new BackupFile.Refused(new BackupException("backup.valueTooLarge",
                            Map.of("table", table, "column", column, "length", v.length(), "maxValue", maxValue),
                            "Ein Wert in " + table + "." + column + " ist mit " + v.length()
                                    + " Zeichen zu lang für eine Sicherung (höchstens " + maxValue + ")"));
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
                wholeNumber(p);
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
    /**
     * The name {@code stored} as the format holds it: an unquoted name of the short pattern. Another (quoted, mixed
     * case, too long) is a fault of the program; the reader would refuse it.
     */
    static String plain(DatabaseMetaData meta, String stored, String what) throws SQLException {
        String name = stored.toLowerCase(Locale.ROOT);
        if (!BackupFile.NAME.matcher(name).matches() || !identifier(meta, name).equals(stored)) {
            throw new IllegalArgumentException("a " + what + " name the format cannot hold: " + stored);
        }
        return name;
    }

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
