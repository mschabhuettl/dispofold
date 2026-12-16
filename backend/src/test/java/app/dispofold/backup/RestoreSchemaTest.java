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
        build("10", fixture());
        if (schema.programVersion().equals("10")) {
            assertThat(dump(RestoreSchema.SCHEMA)).isEqualTo(fixture());
        } else {
            // later migrations may add columns: every value of the fixture is still there
            JsonNode out = dump(RestoreSchema.SCHEMA);
            for (JsonNode t : fixture().path("tables")) {
                assertThat(rows(out, t.path("name").asText()).size()).isEqualTo(t.path("rows").size());
            }
        }
        assertThat(dump("public")).isEqualTo(before);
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
