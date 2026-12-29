package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The prepared full backup for a demonstration (docs/rundgang.md): the demo data with December 2026 planned and
 * closed and January 2027 open. Made here with the real solver, restored over an empty database and checked;
 * {@code -Ddemo.backup.out=<file>} also writes it (scripts/demo/make-demo-backup.sh).
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class DemoBackupTest {

    /** The password of the prepared backup: invented data only, so docs/rundgang.md names it. */
    static final String PASSWORD = "Demodaten zum Zeigen";
    static final String CLOSED = "2026-12";
    static final String OPEN = "2027-01";
    /** The same seed, data and number of moves give the same plan on any machine; about 15 seconds. */
    static final long MOVES = 50_000;

    @Inject
    DataSource dataSource;

    @Inject
    ObjectMapper mapper;

    @Inject
    Store store;

    @Inject
    RestoreSchema schema;

    @ConfigProperty(name = "dispofold.backup.auto-dir")
    Optional<Path> autoDir;

    byte[] initial;

    @BeforeEach
    void startWithoutData() throws Exception {
        initial = backup("the data of other tests");
        RestoreTest.restore(emptyBackup(), PASSWORD).then().statusCode(200);
    }

    @AfterEach
    void leaveAsFound() throws Exception {
        await().atMost(Duration.ofMinutes(1)).until(() -> !solving());
        RestoreTest.restore(initial, "the data of other tests").then().statusCode(200);
        // every restore keeps the data it replaces; these are the test's own
        try (Stream<Path> s = Files.list(autoDir.orElseThrow())) {
            for (Path f : s.toList()) {
                Files.delete(f);
            }
        }
    }

    @Test
    void theDemoBackupShowsAClosedDecemberAndAnOpenJanuary() throws Exception {
        given().contentType(ContentType.JSON).body(withDecember().toString()).post("/api/import/dataset").then()
                .statusCode(200);
        given().contentType(ContentType.JSON).body(Map.of("seed", 1, "moveLimit", MOVES))
                .post("/api/plans/" + CLOSED + "/solve").then().statusCode(202);
        await().atMost(Duration.ofMinutes(10)).pollInterval(Duration.ofSeconds(1)).until(() -> !solving());
        given().get("/api/plans/" + CLOSED + "/analysis").then().statusCode(200).body("hardViolations", is(0))
                .body("gaps", empty());
        given().post("/api/plans/" + CLOSED + "/finalize").then().statusCode(200);
        byte[] file = backup(PASSWORD);

        RestoreTest.restore(emptyBackup(), PASSWORD).then().statusCode(200);
        given().get("/api/months").then().statusCode(200).body("", empty());
        RestoreTest.restore(file, PASSWORD).then().statusCode(200);

        given().get("/api/plans/" + CLOSED).then().statusCode(200).body("plan.status", equalTo("CLOSED"))
                .body("plan.assignments", not(empty()));
        given().get("/api/plans/" + OPEN).then().statusCode(200).body("plan.status", equalTo("EMPTY"));
        // the figures of December come from its closed plan, and January settles the hours accounts it ended with
        Map<String, Double> accounts = new HashMap<>();
        store.history().forEach(e -> {
            assertThat(e.month()).isEqualTo(CLOSED);
            accounts.put(e.personId(), e.hoursAccountAfter());
        });
        assertThat(accounts).hasSize(150);
        Map<String, Double> settled = new HashMap<>();
        mapper.readTree(given().get("/api/plans/" + OPEN + "/analysis").then().statusCode(200).extract().asString())
                .path("people")
                .forEach(p -> settled.put(p.path("personId").asText(), p.path("periodBalance").asDouble()));
        assertThat(settled).containsExactlyInAnyOrderEntriesOf(accounts);

        String out = System.getProperty("demo.backup.out");
        if (out != null) {
            Files.write(Path.of(out), file);
        }
        // December opens again, as the demonstration shows it
        given().post("/api/plans/" + CLOSED + "/reopen").then().statusCode(200).body("plan.status", not("CLOSED"));
        assertThat(store.history()).isEmpty();
    }

    /**
     * The built-in demo data with inputs for December: those of January mirrored within the month (both have 31
     * days), so that the two months do not look alike and leave goes on over New Year. The imported figures of
     * December are left out: they would win over those of the closed plan.
     */
    private JsonNode withDecember() throws Exception {
        ObjectNode demo;
        try (InputStream in = getClass().getResourceAsStream("/demo/demo-dataset-2027-01.synthetic.json")) {
            demo = (ObjectNode) mapper.readTree(in);
        }
        ArrayNode history = mapper.createArrayNode();
        demo.path("history").forEach(h -> {
            if (!CLOSED.equals(h.path("month").asText())) {
                history.add(h);
            }
        });
        demo.set("history", history);
        Map<String, String> entry = new HashMap<>();
        demo.path("people").forEach(p -> entry.put(p.path("id").asText(), p.path("entryDate").asText("")));
        JsonNode january = demo.path("periods").path(0);
        assertThat(january.path("month").asText()).isEqualTo(OPEN);
        UnaryOperator<LocalDate> mirrored = d -> LocalDate.of(2026, 12, 32 - d.getDayOfMonth());
        ObjectNode december = mapper.createObjectNode().put("month", CLOSED);
        december.set("absences", moved(january.path("absences"), mirrored, entry));
        december.set("wishes", moved(january.path("wishes"), mirrored, entry));
        december.putArray("fixed");
        december.set("previousDuties", moved(january.path("previousDuties"), d -> d.minusDays(31), entry));
        ((ArrayNode) demo.path("periods")).insert(0, december);
        return demo;
    }

    /** The entries on their new days, without those before the person joined. */
    private ArrayNode moved(JsonNode entries, UnaryOperator<LocalDate> day, Map<String, String> entry) {
        ArrayNode result = mapper.createArrayNode();
        for (JsonNode e : entries) {
            String date = day.apply(LocalDate.parse(e.path("date").asText())).toString();
            if (date.compareTo(entry.get(e.path("personId").asText())) >= 0) {
                result.add(((ObjectNode) e.deepCopy()).put("date", date));
            }
        }
        return result;
    }

    private static boolean solving() {
        return given().get("/api/plans/" + CLOSED).then().extract().<Boolean> path("solving");
    }

    private static byte[] backup(String password) {
        return given().contentType(ContentType.JSON).body(Map.of("password", password)).post("/api/backup").then()
                .statusCode(200).extract().asByteArray();
    }

    /** A backup of no data, see {@link RestoreTest#emptyBackup()}. */
    private byte[] emptyBackup() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            var tables = TestContent.tables(c, c.getSchema());
            return TestContent.file(PASSWORD, schema.programVersion(), tables, TestContent.empty(tables));
        }
    }
}
