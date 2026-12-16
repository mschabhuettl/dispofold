package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.io.StringWriter;
import java.sql.Connection;
import java.util.List;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.Dataset;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;
import app.dispofold.model.Plan;
import app.dispofold.model.Rules;
import io.quarkus.test.junit.QuarkusTest;

/**
 * The auxiliary schema a backup is restored through, on the database of the test run (the CI runs it on PostgreSQL
 * and on H2): a backup of schema version 10 (synthetic data) goes in and comes out unchanged, rows of an older schema
 * get the later migrations, and the real tables stay as they were.
 */
@QuarkusTest
class RestoreSchemaTest {

    static final String FIXTURE = "/backup/schema10.synthetic.json";

    @Inject
    RestoreSchema schema;

    @Inject
    DataSource dataSource;

    @Inject
    ObjectMapper mapper;

    @AfterEach
    void drop() throws Exception {
        schema.drop();
    }

    @Inject
    org.flywaydb.core.Flyway flyway;

    @Test
    void aDatabaseUserWithoutTheRightToCreateASchemaIsToldSo() throws Exception {
        var config = org.eclipse.microprofile.config.ConfigProvider.getConfig();
        org.junit.jupiter.api.Assumptions.assumeTrue(
                config.getValue("quarkus.datasource.db-kind", String.class).startsWith("postgres"),
                "a right of PostgreSQL");
        String url = config.getValue("quarkus.datasource.jdbc.url", String.class);
        String role = "dispofold_nocreate";
        String password = "synthetic-test-role";
        try (Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            s.execute("drop role if exists " + role);
            s.execute("create role " + role + " login password '" + password + "'");
        }
        try {
            // as RestoreSchema runs the migrations, as a user of a database of its own who may only connect
            var e = org.assertj.core.api.Assertions.catchThrowable(() -> org.flywaydb.core.Flyway
                    .configure(flyway.getConfiguration().getClassLoader()).configuration(flyway.getConfiguration())
                    .dataSource(url, role, password).schemas(RestoreSchema.SCHEMA)
                    .defaultSchema(RestoreSchema.SCHEMA).createSchemas(true).load().migrate());
            assertThat(e).isInstanceOf(org.flywaydb.core.api.FlywayException.class);
            assertThat(RestoreSchema.noCreateRight(e)).as(String.valueOf(e)).isTrue();
            assertThat(RestoreSchema.noCreateRight(new java.sql.SQLException("other", "08006"))).isFalse();
        } finally {
            try (Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
                s.execute("drop role " + role);
            }
        }
    }

    JsonNode fixture() throws Exception {
        try (InputStream in = getClass().getResourceAsStream(FIXTURE)) {
            return mapper.readTree(in);
        }
    }

    JsonNode dump(String name) throws Exception {
        StringWriter out = new StringWriter();
        try (Connection c = dataSource.getConnection(); JsonGenerator g = mapper.createGenerator(out)) {
            BackupTables.dump(c, name, g);
        }
        return mapper.readTree(out.toString());
    }

    void build(String version, JsonNode rows) throws Exception {
        try (JsonParser p = mapper.createParser(mapper.writeValueAsString(rows))) {
            schema.build(version, p);
        }
    }

    static ArrayNode columns(JsonNode tables, String table) {
        for (JsonNode t : tables.path("tables")) {
            if (t.path("name").asText().equals(table)) {
                return (ArrayNode) t.path("columns");
            }
        }
        throw new AssertionError("no table " + table);
    }

    static List<String> names(ArrayNode columns) {
        List<String> names = new java.util.ArrayList<>();
        columns.forEach(c -> names.add(c.asText()));
        return names;
    }

    /** The applied migrations of the real tables: rank, version, checksum, success. */
    List<List<Object>> migrations() throws Exception {
        List<List<Object>> rows = new java.util.ArrayList<>();
        try (Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement();
                java.sql.ResultSet rs = s.executeQuery("select \"installed_rank\", \"version\", \"checksum\","
                        + " \"success\" from public.\"flyway_schema_history\" order by \"installed_rank\"")) {
            while (rs.next()) {
                rows.add(java.util.Arrays.asList(rs.getInt(1), rs.getString(2), rs.getObject(3), rs.getBoolean(4)));
            }
        }
        assertThat(rows).isNotEmpty();
        return rows;
    }

    static ArrayNode rows(JsonNode tables, String table) {
        for (JsonNode t : tables.path("tables")) {
            if (t.path("name").asText().equals(table)) {
                return (ArrayNode) t.path("rows");
            }
        }
        throw new AssertionError("no table " + table);
    }

    @Test
    void theProgramIsAtSchemaVersion10() {
        // the fixture is of this version; a new migration needs no new fixture, it runs over this one
        assertThat(Integer.parseInt(schema.programVersion())).isGreaterThanOrEqualTo(10);
    }

    @Test
    void theDocumentsOfTheFixtureAreReadByTheProgram() throws Exception {
        JsonNode f = fixture();
        mapper.readValue(rows(f, "dataset").get(0).get(1).asText(), Dataset.class);
        mapper.readValue(rows(f, "period").get(0).get(1).asText(), Period.class);
        mapper.readValue(rows(f, "plan").get(0).get(1).asText(), Plan.class);
        mapper.readValue(rows(f, "history").get(0).get(2).asText(), HistoryEntry.class);
        assertThat(mapper.readValue(rows(f, "rules").get(0).get(1).asText(), Rules.class)).isEqualTo(Rules.defaults());
    }

    @Test
    void aBackupOfSchema10GoesThroughTheAuxiliarySchemaUnchangedAndLeavesTheRealTablesAlone() throws Exception {
        JsonNode before = dump("public");
        List<List<Object>> history = migrations();
        build("10", fixture());
        if (schema.programVersion().equals("10")) {
            assertThat(dump(RestoreSchema.SCHEMA)).isEqualTo(fixture());
        } else {
            // later migrations may add columns: every value of the fixture is still there, in its column
            JsonNode out = dump(RestoreSchema.SCHEMA);
            for (JsonNode t : fixture().path("tables")) {
                String table = t.path("name").asText();
                List<String> columns = names(columns(out, table));
                ArrayNode got = rows(out, table);
                assertThat(got.size()).as(table).isEqualTo(t.path("rows").size());
                for (int r = 0; r < got.size(); r++) {
                    int c = 0;
                    for (JsonNode column : t.path("columns")) {
                        assertThat(got.get(r).get(columns.indexOf(column.asText())))
                                .as(table + "." + column.asText()).isEqualTo(t.path("rows").get(r).get(c++));
                    }
                }
            }
        }
        assertThat(dump("public")).isEqualTo(before);
        // the bookkeeping of the real migrations, too, which a backup does not hold
        assertThat(migrations()).isEqualTo(history);
    }

    @Test
    void rowsOfAnOlderSchemaGetTheLaterMigrationsDataMigrationsIncluded() throws Exception {
        // the fixture cut to schema version 6: without the columns of V7 to V10
        ObjectNode old = (ObjectNode) fixture().deepCopy();
        cut(old, "rules", List.of("weights_version", "revision"));
        cut(old, "plan", List.of("issued", "time_limit_reached"));
        build("6", old);
        JsonNode out = dump(RestoreSchema.SCHEMA);
        JsonNode rules = rows(out, "rules").get(0);
        // V7 sets the version of the weights of existing rules to 1, V10 starts the revision at 0
        assertThat(rules.get(2).asInt()).isEqualTo(1);
        assertThat(rules.get(3).asLong()).isZero();
        JsonNode plan = rows(out, "plan").get(0);
        assertThat(plan.get(6).isNull()).isTrue();
        assertThat(plan.get(7).asBoolean()).isFalse();
        assertThat(rows(out, "period").get(0).get(2).asLong()).isEqualTo(5);
    }

    @Test
    void anUnknownTableOrColumnIsRefusedAndTheRealTablesStayAsTheyWere() throws Exception {
        JsonNode before = dump("public");
        ObjectNode table = (ObjectNode) fixture().deepCopy();
        ((ObjectNode) table.path("tables").get(0)).put("name", "flyway_schema_history");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> build("10", table))
                .isInstanceOf(IllegalArgumentException.class);
        schema.drop();
        ObjectNode column = (ObjectNode) fixture().deepCopy();
        ((ArrayNode) column.path("tables").get(0).path("columns")).set(1, mapper.getNodeFactory().textNode("x"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> build("10", column))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(dump("public")).isEqualTo(before);
    }

    void cut(ObjectNode tables, String table, List<String> columns) {
        for (JsonNode t : tables.path("tables")) {
            if (!t.path("name").asText().equals(table)) {
                continue;
            }
            ArrayNode names = (ArrayNode) t.path("columns");
            for (String column : columns) {
                int i = 0;
                while (!names.get(i).asText().equals(column)) {
                    i++;
                }
                names.remove(i);
                for (JsonNode row : t.path("rows")) {
                    ((ArrayNode) row).remove(i);
                }
            }
        }
    }
}
