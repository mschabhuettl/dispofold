package app.dispofold.plugins.sp5;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.plugins.sp5.port.Sp5ExportTest;
import app.dispofold.plugins.sp5.port.Sp5NightWindowsTest;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The first take-over after an update that writes the demand after midnight on the day after its start day: the data
 * taken over before have the windows of the versions until 0.80.0, which all start before midnight. Folder of
 * {@link Sp5NightWindowsTest}: two until 01:00, then one (Tuesdays at most two).
 */
@QuarkusTest
@TestProfile(Sp5Profile.class)
@TestSecurity(user = "planer", roles = "planner")
class Sp5NightUpdateTest {

    static final Path FOLDER = Sp5Profile.ROOT.resolve("naechte");
    static final String MONTH = "{\"month\":\"2027-01\",\"to\":null}";

    @Inject
    Store store;

    @Inject
    Sp5Runs runs;

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @BeforeAll
    static void folder() throws Exception {
        Files.createDirectories(FOLDER);
        Sp5NightWindowsTest.nights(FOLDER);
    }

    @BeforeEach
    void on() throws Exception {
        Sp5NewAreaRunTest.prepare(dataSource, store, mapper);
        ObjectNode s = (ObjectNode) read(given().get("/api/plugins/sp5/einstellungen"));
        s.put("path", "naechte");
        s.set("mapping", mapper.readTree(Sp5ExportTest.MAPPING));
        ((ObjectNode) s.get("options")).put("historyMonths", 1).put("newAreaMonths", 0);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
    }

    /** The rules as the versions until 0.80.0 wrote them for this folder: days, to, min and max from 22:00. */
    static final Object[][] BEFORE = { { "MON,WED,THU,FRI,SAT,SUN", "01:00", 1, 1 },
        { "MON,WED,THU,FRI,SAT,SUN", "07:00", 1, 1 }, { "TUE", "01:00", 1, 1 }, { "TUE", "07:00", 1, 2 },
        { "HOL", "01:00", 1, 1 }, { "HOL", "07:00", 1, 1 } };

    static final List<String> NOW = List.of("AN [MON,WED,THU,FRI,SAT,SUN] 22:00-01:00 2/2",
            "AN [MON,WED,THU,FRI,SAT,SUN] 01:00-07:00 the day after 1/1", "AN [TUE] 22:00-01:00 2/2",
            "AN [TUE] 01:00-07:00 the day after 1/2", "AN [HOL] 22:00-01:00 2/2",
            "AN [HOL] 01:00-07:00 the day after 1/1");

    /** The data as a version before took them over: the same with its demand rules (every maximum at the minimum). */
    void takenOverBefore(boolean maxAtMinimum) throws Exception {
        run();
        ObjectNode data = mapper.valueToTree(runs.last().dataset);
        ArrayNode demand = data.put("version", 2).putArray("demand");
        for (Object[] r : BEFORE) {
            ObjectNode rule = demand.addObject().put("areaId", "AN");
            ArrayNode days = rule.putArray("days");
            List.of(((String) r[0]).split(",")).forEach(days::add);
            rule.putNull("date").put("from", "22:00").put("to", (String) r[1]).put("min", (int) r[2])
                    .put("max", (int) r[maxAtMinimum ? 2 : 3]);
        }
        given().contentType(ContentType.JSON).body(data).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
    }

    @Test
    void unchangedDataTakenOverAgainIsNoDifference() throws Exception {
        takeOver();
        assertThat(rules()).containsExactlyInAnyOrderElementsOf(NOW);
        JsonNode run = run();
        assertThat(comparison()).isEmpty();
        assertThat(preview(run).path("demandAreas")).isEmpty();
    }

    @Test
    void theFirstTakeOverAfterTheUpdateChangesTheWindowsOfTheNightOnce() throws Exception {
        takenOverBefore(false);
        JsonNode run = run();
        // each old and each new rule is a row, those on the day after as such
        assertThat(comparison()).hasSize(9).contains(
                "AN [TUE] 01:00-07:00 the day after [] -> [{\"min\":1,\"max\":2}]",
                "AN [TUE] 22:00-01:00 [{\"min\":1,\"max\":1}] -> [{\"min\":2,\"max\":2}]",
                "AN [TUE] 22:00-07:00 [{\"min\":1,\"max\":2}] -> []");
        JsonNode preview = preview(run);
        assertThat(preview.path("demandAreas").toString()).isEqualTo("[\"AN\"]");
        assertThat(preview.path("conflicts")).isEmpty();
        takeOver();
        assertThat(rules()).containsExactlyInAnyOrderElementsOf(NOW);
        // once: the next one has nothing to change
        run = run();
        assertThat(comparison()).isEmpty();
        assertThat(preview(run).path("demandAreas")).isEmpty();
    }

    /** One such duty in the history must not make the take-over refuse the whole dataset. */
    @Test
    void aSpecialDutyWithOverlappingSpansGivesWindowsThatCanBeTakenOver() throws Exception {
        Path table = Sp5NightWindowsTest.overlappingSpans(FOLDER);
        try {
            takeOver();
            assertThat(rules()).anySatisfy(r -> assertThat(r).endsWith("23:59 the day after 0/1"));
        } finally {
            Files.delete(table);
        }
    }

    /** The corrections replace the whole demand of the area, so its new windows never reach the take-over. */
    @Test
    void demandChangedByHandKeepsItsWindowsFromBeforeWithoutAConflict() throws Exception {
        takenOverBefore(false);
        List<String> before = rules();
        addByHand(Map.of("areaId", "AN", "days", List.of("SAT"), "from", "08:00", "to", "14:00", "min", 1));
        List<String> edited = rules();
        assertThat(edited).hasSize(before.size() + 1);
        for (int i = 0; i < 2; i++) {
            JsonNode run = run();
            JsonNode preview = preview(run);
            assertThat(comparison()).isEqualTo(i == 0 ? List.of("AN [SAT] 08:00-14:00 [] -> [{\"min\":1,\"max\":null}]")
                    : List.of());
            assertThat(preview.path("kept").asInt()).isEqualTo(1 - i);
            assertThat(preview.path("conflicts")).isEmpty();
            assertThat(preview.path("demandAreas")).isEmpty();
            takeOver();
            assertThat(rules()).isEqualTo(edited);
        }
        // from the source again: the windows of now
        JsonNode chosen = read(given().contentType(ContentType.JSON)
                .body("{\"month\":\"2027-01\",\"to\":null,\"demandFromSource\":[\"AN\"]}")
                .post("/api/plugins/sp5/lauf"));
        assertThat(preview(chosen).path("demandAreas").toString()).isEqualTo("[\"AN\"]");
        given().contentType(ContentType.JSON).body(Sp5DemandFromSourceTest.importing(chosen))
                .post("/api/import/plugin/sp5?keep=true").then().statusCode(200);
        assertThat(rules()).containsExactlyInAnyOrderElementsOf(NOW);
    }

    @Test
    void withTheMaximumAtTheMinimumOnlyARuleByHandWithoutAMaximumIsAConflict() throws Exception {
        ObjectNode s = (ObjectNode) read(given().get("/api/plugins/sp5/einstellungen"));
        ((ObjectNode) s.get("options")).put("demandMax", "min");
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        takenOverBefore(true);
        addByHand(Map.of("areaId", "AN", "days", List.of("SAT"), "from", "08:00", "to", "14:00", "min", 1, "max", 1));
        List<String> edited = rules();
        // the first take-over after the update: the windows of the night are none
        JsonNode preview = preview(run());
        assertThat(preview.path("kept").asInt()).isEqualTo(1);
        assertThat(preview.path("conflicts")).isEmpty();
        assertThat(preview.path("demandAreas")).isEmpty();
        takeOver();
        assertThat(rules()).isEqualTo(edited);
        // the option gives the rule a maximum: a conflict at any take-over, and the rule by hand stays
        addByHand(Map.of("areaId", "AN", "days", List.of("SUN"), "from", "08:00", "to", "14:00", "min", 1));
        edited = rules();
        assertThat(preview(run()).path("conflicts").findValuesAsText("areaId")).containsExactly("AN");
        takeOver();
        assertThat(rules()).isEqualTo(edited);
    }

    void addByHand(Map<String, Object> rule) throws Exception {
        given().contentType(ContentType.JSON).header("If-Match", read(given().get("/api/dataset")).path("revision")
                .asText()).body(rule).post("/api/dataset/demand").then().statusCode(200);
    }

    JsonNode run() throws Exception {
        return read(given().contentType(ContentType.JSON).body(MONTH).post("/api/plugins/sp5/lauf"));
    }

    void takeOver() throws Exception {
        given().contentType(ContentType.JSON).body(Sp5DemandFromSourceTest.importing(run()))
                .post("/api/import/plugin/sp5?keep=true").then().statusCode(200);
    }

    JsonNode preview(JsonNode run) throws Exception {
        return read(given().contentType(ContentType.JSON).body(Sp5DemandFromSourceTest.importing(run))
                .post("/api/import/plugin/sp5/preview"));
    }

    /** The changed demand of the comparison with the last take-over. */
    List<String> comparison() throws Exception {
        List<String> rows = new ArrayList<>();
        read(given().get("/api/plugins/sp5/vergleich")).path("demand").forEach(r -> rows.add(words(r) + " "
                + r.path("old") + " -> " + r.path("new")));
        return rows;
    }

    List<String> rules() throws Exception {
        List<String> rows = new ArrayList<>();
        read(given().get("/api/dataset")).path("demand").forEach(r -> rows.add(words(r) + " " + r.path("min") + "/"
                + r.path("max")));
        return rows;
    }

    static String words(JsonNode r) {
        return r.path("areaId").asText() + " " + r.path("days").toString().replace("\"", "") + " "
                + r.path("from").asText() + "-" + r.path("to").asText()
                + (r.path("nextDay").asBoolean() ? " the day after" : "");
    }

    JsonNode read(io.restassured.response.Response r) throws Exception {
        return mapper.readTree(r.then().statusCode(200).extract().asString());
    }
}
