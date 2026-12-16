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

    static final Set<String> TABLES = Set.of("dataset", "period");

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

    static Map<String, Long> count(String json) throws IOException {
        try (JsonParser p = parser(json)) {
            return BackupTables.count(p, TABLES);
        }
    }

    static void refusedByCount(String json) {
        assertThatThrownBy(() -> count(json)).as(json).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theCountTakesTheTablesOfTheManifestAndNothingElse() throws Exception {
        assertThat(count("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"doc\"],\"rows\":[[1,\"{}\"]]},"
                + "{\"name\":\"period\",\"columns\":[\"ym\"],\"rows\":[[\"2027-01\"],[null]]}]}"))
                .isEqualTo(Map.of("dataset", 1L, "period", 2L));
        // a table the manifest does not name, a name twice, a name of another shape
        refusedByCount("{\"tables\":[{\"name\":\"plan\",\"columns\":[],\"rows\":[]}]}");
        refusedByCount("{\"tables\":[{\"name\":\"dataset\",\"columns\":[],\"rows\":[]},"
                + "{\"name\":\"dataset\",\"columns\":[],\"rows\":[]}]}");
        refusedByCount("{\"tables\":[{\"name\":\"Dataset\",\"columns\":[],\"rows\":[]}]}");
        // column names: the short pattern, each once
        refusedByCount("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"Id\"],\"rows\":[]}]}");
        refusedByCount("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"id\",\"id\"],\"rows\":[]}]}");
        refusedByCount("{\"tables\":[{\"name\":\"dataset\",\"columns\":[\"" + "a".repeat(64) + "\"],\"rows\":[]}]}");
    }

    @Test
    void endlessNamesAreRefusedAtOnce() {
        // a crafted content: millions of tables or columns in a few compressed bytes
        assertThatThrownBy(() -> {
            try (JsonParser p = BackupTables.FACTORY.createParser(endless("{\"tables\":[",
                    "{\"name\":\"t\",\"columns\":[],\"rows\":[]},"))) {
                BackupTables.count(p, TABLES);
            }
        }).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> {
            try (JsonParser p = BackupTables.FACTORY.createParser(endless(
                    "{\"tables\":[{\"name\":\"dataset\",\"columns\":[", "\"c\","))) {
                BackupTables.count(p, TABLES);
            }
        }).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> {
            try (JsonParser p = BackupTables.FACTORY.createParser(endless(
                    "{\"tables\":[{\"name\":\"dataset\",\"columns\":[", "\"c\","))) {
                BackupTables.load(c, "b", p);
            }
        }).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theCountReadsTheValuesAsTheRestoreDoes() {
        String head = "{\"tables\":[{\"name\":\"period\",\"columns\":[\"ym\",\"revision\"],\"rows\":[";
        // as many values as columns, each null, a truth value, a whole number or a string
        refusedByCount(head + "[\"2027-01\"]]}]}");
        refusedByCount(head + "[\"2027-01\",1,2]]}]}");
        refusedByCount(head + "[\"2027-01\",1.5]]}]}");
        refusedByCount(head + "[\"2027-01\",{}]]}]}");
        refusedByCount(head + "[\"2027-01\",[1]]]}]}");
        refusedByCount(head + "[\"2027-01\",99999999999999999999]]}]}");
        // nothing after the document
        refusedByCount(head + "[\"2027-01\",1]]}]} ");
        refusedByCount(head + "[\"2027-01\",1]]}]}{}");
        // the fields in their order, no others
        refusedByCount("{\"tables\":[{\"columns\":[],\"name\":\"period\",\"rows\":[]}]}");
        refusedByCount("{\"tables\":[{\"name\":\"period\",\"columns\":[],\"rows\":[],\"x\":1}]}");
        refusedByCount("{\"tables\":[],\"x\":1}");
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
                BackupTables.count(p, TABLES);
            }
        }).isInstanceOf(StreamConstraintsException.class);
        try (JsonParser p = BackupTables.factory(11).createParser(json)) {
            assertThat(BackupTables.count(p, TABLES)).containsEntry("dataset", 1L);
        }
        // counted in UTF-16 units, as Java strings
        assertThat(BackupTables.MAX_VALUE).isEqualTo(64 << 20);
    }

    @Test
    void everyValueTheProgramStoresFitsIntoABackup() {
        // an import may have up to the request limit and lands whole in one value (dataset.doc, the baseline); its
        // bytes are at least as many as its characters
        assertThat((long) BackupTables.MAX_VALUE).isGreaterThan(app.dispofold.security.BodyLimit.SMALL);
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
            assertThat(BackupTables.count(p, TABLES)).containsEntry("dataset", 1L);
        }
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
