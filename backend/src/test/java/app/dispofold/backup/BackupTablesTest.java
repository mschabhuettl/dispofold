package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;

/** The content of a backup (docs/datenformat.md, "Vollsicherung", Klartext), on an H2 database in memory. */
class BackupTablesTest {

    Connection c;

    @BeforeEach
    void open() throws SQLException {
        c = DriverManager.getConnection("jdbc:h2:mem:tables" + System.nanoTime(), "sa", "");
        try (Statement s = c.createStatement()) {
            s.execute("create schema a");
            s.execute("create schema b");
            for (String schema : List.of("a", "b")) {
                s.execute("create table " + schema + ".dataset (id int primary key, doc text not null)");
                s.execute("create table " + schema + ".period (ym varchar(7) primary key, doc text not null,"
                        + " revision bigint not null)");
            }
        }
    }

    @AfterEach
    void close() throws SQLException {
        c.close();
    }

    static JsonParser parser(String json) throws IOException {
        return BackupTables.FACTORY.createParser(json.getBytes(StandardCharsets.UTF_8));
    }

    /** {@code head}, then {@code part(0)}, {@code part(1)} and so on; reading more than 1 MiB of it fails the test. */
    static InputStream endless(String head, java.util.function.IntFunction<String> part) {
        java.io.SequenceInputStream all = new java.io.SequenceInputStream(new java.util.Enumeration<InputStream>() {
            int i = -1;

            @Override
            public boolean hasMoreElements() {
                return true;
            }

            @Override
            public InputStream nextElement() {
                String next = i < 0 ? head : part.apply(i);
                i++;
                return new java.io.ByteArrayInputStream(next.getBytes(StandardCharsets.UTF_8));
            }
        });
        return new InputStream() {
            long pos;

            @Override
            public int read() throws IOException {
                if (pos++ >= 1 << 20) {
                    throw new IOException("read more than 1 MiB: not refused at once");
                }
                return all.read();
            }
        };
    }

    /** {@code head}, then {@code repeated} again and again; reading more than 10 MB of it fails the test. */
    static InputStream endless(String head, String repeated) {
        byte[] start = head.getBytes(StandardCharsets.UTF_8);
        byte[] again = repeated.getBytes(StandardCharsets.UTF_8);
        return new InputStream() {
            long pos;

            @Override
            public int read() throws IOException {
                if (pos >= 10L << 20) {
                    throw new IOException("read more than 10 MB: not refused at once");
                }
                long p = pos++;
                if (p < start.length) {
                    return start[(int) p] & 0xFF;
                }
                return again[(int) ((p - start.length) % again.length)] & 0xFF;
            }
        };
    }

    /** Loads {@code json} into the emptied schema b, as the check and the restore do; the rows per table. */
    Map<String, Long> load(String json) throws IOException, SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("delete from b.dataset");
            s.execute("delete from b.period");
        }
        try (JsonParser p = parser(json)) {
            BackupTables.load(c, "b", p);
        }
        return BackupService.counts(c, "b");
    }

    void refusedByLoad(String json) {
        assertThatThrownBy(() -> load(json)).as(json).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theLoadTakesTheTablesOfTheSchemaAndNothingElse() throws Exception {
        assertThat(load("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"doc\"],\"rows\":[[1,\"{}\"]]},"
                + "{\"name\":\"period\",\"columns\":[\"ym\",\"doc\",\"revision\"],"
                + "\"rows\":[[\"2027-01\",\"{}\",1],[\"2027-02\",\"{}\",2]]}]}"))
                .isEqualTo(Map.of("dataset", 1L, "period", 2L));
        // a table the schema does not have, a name twice, a name of another shape
        refusedByLoad("{\"tables\":[{\"name\":\"plan\",\"columns\":[],\"rows\":[]}]}");
        refusedByLoad("{\"tables\":[{\"name\":\"dataset\",\"columns\":[],\"rows\":[]},"
                + "{\"name\":\"dataset\",\"columns\":[],\"rows\":[]}]}");
        refusedByLoad("{\"tables\":[{\"name\":\"Dataset\",\"columns\":[],\"rows\":[]}]}");
        // column names: the short pattern, each once
        refusedByLoad("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"Id\"],\"rows\":[]}]}");
        refusedByLoad("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"id\"],\"rows\":[]}]}");
        refusedByLoad("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"" + "a".repeat(64) + "\"],\"rows\":[]}]}");
    }

    @Test
    void theLoadTakesEveryTableOfTheSchemaWithEveryColumnAndNoFewer() throws Exception {
        String period = "{\"name\":\"period\",\"columns\":[\"ym\",\"doc\",\"revision\"],\"rows\":[]}";
        // the columns in any order
        assertThat(load("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"doc\",\"id\"],\"rows\":[[\"{}\",1]]},"
                + period + "]}")).isEqualTo(Map.of("dataset", 1L, "period", 0L));
        // a column fewer, a table fewer, no table
        refusedByLoad("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\"],\"rows\":[[1]]}," + period + "]}");
        refusedByLoad("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"doc\"],\"rows\":[]}]}");
        refusedByLoad("{\"tables\":[" + period + "]}");
        refusedByLoad("{\"tables\":[]}");
    }

    @Test
    void endlessNamesAreRefusedAtOnce() {
        // a crafted content: millions of distinct tables or columns in a few compressed bytes, refused within 1 MiB
        assertThatThrownBy(() -> {
            try (JsonParser p = BackupTables.FACTORY.createParser(endless("{\"tables\":[",
                    i -> "{\"name\":\"t" + i + "\",\"columns\":[],\"rows\":[]},"))) {
                BackupTables.load(c, "b", p);
            }
        }).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> {
            try (JsonParser p = BackupTables.FACTORY.createParser(endless(
                    "{\"tables\":[{\"name\":\"dataset\",\"columns\":[", i -> "\"c" + i + "\","))) {
                BackupTables.load(c, "b", p);
            }
        }).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theLoadReadsEveryValueByTheKindOfItsColumn() {
        String head = "{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"doc\"],\"rows\":[]},"
                + "{\"name\":\"period\",\"columns\":[\"ym\",\"doc\",\"revision\"],\"rows\":[";
        // as many values as columns, each of the kind of its column
        refusedByLoad(head + "[\"2027-01\",\"{}\"]]}]}");
        refusedByLoad(head + "[\"2027-01\",\"{}\",1,2]]}]}");
        refusedByLoad(head + "[\"2027-01\",\"{}\",1.5]]}]}");
        refusedByLoad(head + "[\"2027-01\",\"{}\",{}]]}]}");
        refusedByLoad(head + "[\"2027-01\",\"{}\",[1]]]}]}");
        refusedByLoad(head + "[\"2027-01\",\"{}\",99999999999999999999]]}]}");
        refusedByLoad(head + "[\"2027-01\",\"{}\",\"1\"]]}]}");
        refusedByLoad(head + "[\"2027-01\",1,1]]}]}");
        // nothing after the document
        refusedByLoad(head + "[\"2027-01\",\"{}\",1]]}]} ");
        refusedByLoad(head + "[\"2027-01\",\"{}\",1]]}]}{}");
        // the fields in their order, no others
        refusedByLoad("{\"tables\":[{\"columns\":[],\"name\":\"period\",\"rows\":[]}]}");
        refusedByLoad("{\"tables\":[{\"name\":\"period\",\"columns\":[],\"rows\":[],\"x\":1}]}");
        refusedByLoad("{\"tables\":[],\"x\":1}");
    }

    @Test
    void aValueLongerThanTheMaximumIsRefusedWhenWritingAndWhenReading() throws Exception {
        try (Statement s = c.createStatement()) {
            s.execute("insert into a.dataset values (1, '" + "x".repeat(11) + "')");
        }
        assertThatThrownBy(() -> dump("a", 10)).isInstanceOf(BackupFile.Refused.class).satisfies(e -> {
            // named, so that it can be reported: it is not to happen
            BackupException refusal = ((BackupFile.Refused) e).refusal;
            assertThat(refusal.code()).isEqualTo("backup.valueTooLarge");
            assertThat(refusal.params()).containsEntry("table", "dataset").containsEntry("column", "doc")
                    .containsEntry("length", 11).containsEntry("maxValue", 10);
        });
        byte[] json = dump("a", 11);
        assertThatThrownBy(() -> {
            try (JsonParser p = BackupTables.factory(10).createParser(json)) {
                BackupTables.load(c, "b", p);
            }
        }).isInstanceOf(StreamConstraintsException.class);
        try (JsonParser p = BackupTables.factory(11).createParser(json)) {
            BackupTables.load(c, "b", p);
        }
        // counted in UTF-16 units, as Java strings
        assertThat(BackupTables.MAX_VALUE).isEqualTo(64 << 20);
    }

    @Test
    void aValueAboveTwentyMillionCharactersGoesThroughWritingCheckingAndLoading() throws Exception {
        // the default limit of the JSON library is 20 000 000 characters per string
        String big = "{\"a\":\"" + "y".repeat(21_000_000) + "\"}";
        try (PreparedStatement ps = c.prepareStatement("insert into a.dataset values (1, ?)")) {
            ps.setString(1, big);
            ps.executeUpdate();
        }
        byte[] json = dump("a", BackupTables.MAX_VALUE);
        try (JsonParser p = BackupTables.FACTORY.createParser(json)) {
            BackupTables.load(c, "b", p);
        }
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("select doc from b.dataset")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo(big);
        }
    }

    @Test
    void aColumnTypeTheFormatDoesNotKnowStopsTheWriter() throws Exception {
        try (Statement s = c.createStatement()) {
            s.execute("alter table a.period add column share double precision");
            s.execute("insert into a.period values ('2027-01', '{}', 1, 0.5)");
        }
        assertThatThrownBy(() -> dump("a", BackupTables.MAX_VALUE)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theWriterRefusesNamesAndColumnsItsReaderWouldRefuse() throws Exception {
        try (Statement s = c.createStatement()) {
            s.execute("create schema c");
            s.execute("create table c.\"Gross\" (id int primary key)");
        }
        assertThatThrownBy(() -> dump("c", BackupTables.MAX_VALUE)).isInstanceOf(IllegalArgumentException.class);
        try (Statement s = c.createStatement()) {
            s.execute("drop table c.\"Gross\"");
            StringBuilder columns = new StringBuilder("id int primary key");
            for (int i = 0; i < BackupTables.MAX_COLUMNS; i++) {
                columns.append(", c").append(i).append(" int");
            }
            s.execute("create table c.wide (" + columns + ")");
        }
        assertThatThrownBy(() -> dump("c", BackupTables.MAX_VALUE)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theLoadSendsItsRowsInBatchesBoundedByTheirCharacters() throws Exception {
        // a batch holds its values until it is sent: rows of large values go in small batches
        AtomicInteger batches = new AtomicInteger();
        Connection counting = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { Connection.class }, (proxy, m, args) -> {
                    Object result = m.invoke(c, args);
                    if (result instanceof PreparedStatement s) {
                        return Proxy.newProxyInstance(getClass().getClassLoader(),
                                new Class<?>[] { PreparedStatement.class }, (sp, sm, sargs) -> {
                                    if (sm.getName().equals("executeBatch")) {
                                        batches.incrementAndGet();
                                    }
                                    return sm.invoke(s, sargs);
                                });
                    }
                    return result;
                });
        StringBuilder rows = new StringBuilder();
        for (int i = 1; i <= 5; i++) {
            rows.append(i > 1 ? "," : "").append("[").append(i).append(",\"abcdef\"]");
        }
        try (JsonParser p = parser("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"doc\"],\"rows\":["
                + rows + "]},{\"name\":\"period\",\"columns\":[\"ym\",\"doc\",\"revision\"],\"rows\":[]}]}")) {
            BackupTables.load(counting, "b", p, 10);
        }
        // 12 characters after two rows reach the bound of 10: [1, 2], [3, 4], [5]
        assertThat(batches.get()).isEqualTo(3);
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("select count(*) from b.dataset")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(5);
        }
    }

    @Test
    void theDumpReadsWithACursorInBoundedSteps() throws Exception {
        // PostgreSQL's driver reads a whole result into memory unless a fetch size is set (autocommit is off)
        List<Integer> sizes = new ArrayList<>();
        AtomicInteger queries = new AtomicInteger();
        Connection counting = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { Connection.class }, (proxy, m, args) -> {
                    Object result = m.invoke(c, args);
                    if (result instanceof Statement s) {
                        int[] size = { 0 };
                        return Proxy.newProxyInstance(getClass().getClassLoader(),
                                new Class<?>[] { m.getReturnType() }, (sp, sm, sargs) -> {
                                    if (sm.getName().equals("setFetchSize")) {
                                        size[0] = (Integer) sargs[0];
                                    }
                                    if (sm.getName().equals("executeQuery")) {
                                        queries.incrementAndGet();
                                        sizes.add(size[0]);
                                        assertThat(s.getResultSetType()).isEqualTo(ResultSet.TYPE_FORWARD_ONLY);
                                    }
                                    return sm.invoke(s, sargs);
                                });
                    }
                    return result;
                });
        c.setAutoCommit(false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = BackupTables.FACTORY.createGenerator(out)) {
            BackupTables.dump(counting, "a", g);
        }
        assertThat(queries.get()).isEqualTo(2);
        // one row at a time: a single row may carry values of up to 32 Mi characters each
        assertThat(sizes).allSatisfy(n -> assertThat(n).isEqualTo(1));
    }

    byte[] dump(String schema, int maxValue) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JsonGenerator g = BackupTables.FACTORY.createGenerator(out)) {
            BackupTables.dump(c, schema, g, maxValue);
        }
        return out.toByteArray();
    }
}
