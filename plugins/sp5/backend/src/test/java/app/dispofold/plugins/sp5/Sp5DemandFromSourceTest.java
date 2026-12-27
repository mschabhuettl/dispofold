package app.dispofold.plugins.sp5;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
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
import com.fasterxml.jackson.databind.node.ObjectNode;
import app.dispofold.plugins.sp5.port.PostMinimaFailure;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The demand of chosen areas from the source again ("demandFromSource" in the run and in its import): after the
 * demand of Annahme (A) and Disposition (B) was changed in Dispofold, a person excluded and the usual lengths of
 * another set, a take-over that chooses only B gives B the demand of the history and keeps A's change, the exclusion
 * and the usual lengths, with and without keeping the changes made in Dispofold; without the choice all stay. Folder
 * and mapping of {@link Sp5NewAreaRunTest}.
 */
@QuarkusTest
@TestProfile(Sp5Profile.class)
@TestSecurity(user = "planer", roles = "planner")
class Sp5DemandFromSourceTest {

    static final String MONTH = "\"month\":\"2027-01\",\"to\":null";

    @Inject
    Store store;

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @BeforeAll
    static void folder() throws Exception {
        Files.createDirectories(Sp5NewAreaRunTest.FOLDER);
        app.dispofold.plugins.sp5.port.Sp5NewAreaTest.folder(Sp5NewAreaRunTest.FOLDER);
    }

    /** The plugin on with the folder; taken over once; then A and B edited and a person excluded in Dispofold. */
    @BeforeEach
    void takenOverAndChanged() throws Exception {
        Sp5NewAreaRunTest.prepare(dataSource, store, mapper);
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then()
                .statusCode(200).extract().asString());
        ((ObjectNode) s.get("options")).put("newAreaMonths", 0);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        takeOver("{" + MONTH + "}", "replace=true");
        fromHistory = rules("DR");
        // A: another maximum in a rule with a minimum; B: a rule with minimum 1 added; a person excluded
        JsonNode all = dataset().path("demand");
        int index = -1;
        for (int i = 0; i < all.size() && index < 0; i++) {
            if (all.get(i).path("areaId").asText().equals("AN") && all.get(i).path("min").asInt() > 0) {
                index = i;
            }
        }
        assertThat(index).isNotNegative();
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(((ObjectNode) all.get(index).deepCopy()).put("max", 7)).put("/api/dataset/demand/" + index)
                .then().statusCode(200);
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(Map.of("areaId", "DR", "days", List.of("MON", "TUE", "WED", "THU", "FRI"), "from", "07:00",
                        "to", "19:00", "min", 1))
                .post("/api/dataset/demand").then().statusCode(200);
        person = dataset().path("people").get(0).path("id").asText();
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision())).body("true")
                .put("/api/dataset/people/" + person + "/excluded").then().statusCode(200);
        // and the usual lengths of another person
        other = dataset().path("people").get(1).path("id").asText();
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(List.of(Map.of("personId", other, "usualLengths", List.of(12))))
                .put("/api/dataset/usual-lengths").then().statusCode(200);
        assertThat(usualLengths()).isEqualTo("[12]");
        editedA = rules("AN");
        editedB = rules("DR");
        assertThat(editedA).anyMatch(r -> r.endsWith(" max 7"));
        assertThat(editedB).isNotEqualTo(fromHistory);
    }

    List<String> fromHistory;
    List<String> editedA;
    List<String> editedB;
    String person;
    String other;

    @Test
    void withoutTheChoiceBothChangesStay() throws Exception {
        for (String query : List.of("keep=true", "replace=true")) {
            takeOver("{" + MONTH + "}", query);
            assertThat(rules("AN")).as(query).isEqualTo(editedA);
            assertThat(rules("DR")).as(query).isEqualTo(editedB);
            assertThat(excluded()).as(query).isTrue();
            assertThat(usualLengths()).as(query).isEqualTo("[12]");
        }
    }

    @Test
    void theChosenAreaTakesTheDemandOfTheHistoryKeepingTheChanges() throws Exception {
        // the dry run keeps one change less with the choice: B's demand
        int all = preview(post("{" + MONTH + "}")).path("kept").asInt();
        JsonNode run = post("{" + MONTH + ",\"demandFromSource\":[\"DR\"]}");
        assertThat(preview(run).path("kept").asInt()).isEqualTo(all - 1);
        given().contentType(ContentType.JSON).body(importing(run)).post("/api/import/plugin/sp5?keep=true").then()
                .statusCode(200);
        assertThat(rules("AN")).isEqualTo(editedA);
        assertThat(rules("DR")).isEqualTo(fromHistory);
        assertThat(excluded()).isTrue();
        assertThat(usualLengths()).isEqualTo("[12]");
        // the next take-overs without the choice do not bring B's old change back
        for (String query : List.of("keep=true", "replace=true")) {
            takeOver("{" + MONTH + "}", query);
            assertThat(rules("AN")).as(query).isEqualTo(editedA);
            assertThat(rules("DR")).as(query).isEqualTo(fromHistory);
            assertThat(excluded()).as(query).isTrue();
            assertThat(usualLengths()).as(query).isEqualTo("[12]");
        }
    }

    @Test
    void theWayBackToTheSourceHoldsAfterACorrectionsFileWithoutTheAreaIsLoaded() throws Exception {
        // the file does not name the areas: what the last take-over applied stays (the file wins per entry)
        takeOver("{" + MONTH + "}", "replace=true");
        given().contentType(ContentType.JSON).body("{\"format\": \"dispofold/corrections\", \"version\": 2, \"people\": {}}")
                .put("/api/data/corrections/loaded").then().statusCode(200);
        takeOver("{" + MONTH + "}", "replace=true");
        assertThat(rules("DR")).isEqualTo(editedB);
        // the chosen area comes from the source and stays so at the next runs, the other one keeps its change
        takeOver("{" + MONTH + ",\"demandFromSource\":[\"DR\"]}", "replace=true");
        assertThat(rules("DR")).isEqualTo(fromHistory);
        assertThat(rules("AN")).isEqualTo(editedA);
        for (String query : List.of("keep=true", "replace=true")) {
            takeOver("{" + MONTH + "}", query);
            assertThat(rules("DR")).as(query).isEqualTo(fromHistory);
            assertThat(rules("AN")).as(query).isEqualTo(editedA);
        }
    }

    @Test
    void theChosenAreaTakesTheDemandOfTheHistoryWithoutKeepingTheChanges() throws Exception {
        takeOver("{" + MONTH + ",\"demandFromSource\":[\"DR\"]}", "replace=true");
        assertThat(rules("AN")).isEqualTo(editedA);
        assertThat(rules("DR")).isEqualTo(fromHistory);
        assertThat(excluded()).isTrue();
        assertThat(usualLengths()).isEqualTo("[12]");
    }

    @Test
    void theImportOfARunNamesTheAreasOfTheRun() throws Exception {
        JsonNode run = post("{" + MONTH + ",\"demandFromSource\":[\"DR\"]}");
        ObjectNode other = importing(run);
        other.remove("demandFromSource");
        given().contentType(ContentType.JSON).body(other).post("/api/import/plugin/sp5?keep=true").then()
                .statusCode(409).body("code", org.hamcrest.Matchers.equalTo("plugin.sp5.staleRun"));
        assertThat(rules("DR")).isEqualTo(editedB);
    }

    @Test
    void theReportNamesTheMinimumBothWaysAndTheAreasChangedByHand() throws Exception {
        post("{" + MONTH + "}");
        JsonNode report = report();
        assertThat(report.path("demandMinimum").findValuesAsText("areaId")).contains("AN", "DR");
        assertThat(report.path("demandMinimum").get(0).path("minutesPost").isNumber()).isTrue();
        assertThat(changed(report)).containsExactlyInAnyOrder("AN Annahme false", "DR Disposition false");
        // chosen: still named, as from the source
        post("{" + MONTH + ",\"demandFromSource\":[\"DR\"]}");
        assertThat(changed(report())).containsExactlyInAnyOrder("AN Annahme false", "DR Disposition true");
    }

    @Test
    void anAreaTheRunDoesNotHaveIsNotOfferedToTakeFromTheSource() throws Exception {
        // a loaded corrections file names the demand of an area this dataset does not have
        given().contentType(ContentType.JSON).body("{\"format\": \"dispofold/corrections\", \"version\": 2,"
                + " \"people\": {}, \"demand\": {\"ZZ\": []}}").put("/api/data/corrections/loaded").then()
                .statusCode(200);
        post("{" + MONTH + "}");
        assertThat(changed(report())).noneMatch(a -> a.startsWith("ZZ "));
    }

    @Test
    void theFlagVolunteerSetInDispofoldStaysThroughTheTakeOverOfTheExtension() throws Exception {
        ObjectNode settings = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then()
                .statusCode(200).extract().asString());
        ((ObjectNode) settings.get("mapping")).putArray("volunteerGroups").add("Team Annahme");
        settings.put("revision", given().contentType(ContentType.JSON).body(settings)
                .put("/api/plugins/sp5/einstellungen").then().statusCode(200).extract().path("revision").toString());
        takeOver("{" + MONTH + "}", "replace=true");
        assertThat(volunteers()).containsExactly("E2");
        // by hand: E2 is none, E3 is one
        flag("E2", false);
        flag("E3", true);
        for (String query : List.of("keep=true", "replace=true", "keep=true")) {
            takeOver("{" + MONTH + "}", query);
            assertThat(volunteers()).as(query).containsExactly("E3");
        }
        // the source marks another group now: E4 follows it, E2 stays what was set by hand, E3 is both
        ((ObjectNode) settings.get("mapping")).putArray("volunteerGroups").add("Team Dispo");
        given().contentType(ContentType.JSON).body(settings).put("/api/plugins/sp5/einstellungen").then()
                .statusCode(200);
        takeOver("{" + MONTH + "}", "replace=true");
        assertThat(volunteers()).containsExactly("E3", "E4");
    }

    List<String> volunteers() throws Exception {
        List<String> ids = new ArrayList<>();
        for (JsonNode p : dataset().path("people")) {
            if (p.path("volunteer").asBoolean() && !p.hasNonNull("excludedFrom")) {
                ids.add(p.path("id").asText());
            }
        }
        return ids;
    }

    void flag(String id, boolean value) throws Exception {
        JsonNode d = dataset();
        for (JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals(id)) {
                ((ObjectNode) p).put("volunteer", value);
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(p)
                        .put("/api/dataset/people/" + id).then().statusCode(200);
            }
        }
    }

    static List<String> changed(JsonNode report) {
        List<String> areas = new ArrayList<>();
        report.path("demandChanged").forEach(a -> areas.add(a.path("areaId").asText() + " " + a.path("name").asText()
                + " " + a.path("fromSource").asBoolean()));
        return areas;
    }

    JsonNode report() throws Exception {
        return mapper.readTree(given().get("/api/plugins/sp5/lauf/bericht").then().statusCode(200).extract()
                .asString());
    }

    @Test
    void anythingButAListOfAreasIsRefused() throws Exception {
        for (String value : List.of("{\"x\":\"DR\"}", "\"DR\"", "[1]")) {
            String body = "{" + MONTH + ",\"demandFromSource\":" + value + "}";
            for (String path : List.of("/api/plugins/sp5/lauf", "/api/import/plugin/sp5/preview",
                    "/api/import/plugin/sp5?keep=true")) {
                assertThat(given().contentType(ContentType.JSON).body(body).post(path).statusCode())
                        .as(value + " " + path).isEqualTo(400);
            }
        }
        assertThat(rules("DR")).isEqualTo(editedB);
    }

    @Test
    void thePreviewNamesTheAreasWhoseDemandChanges() throws Exception {
        // A and B were edited: without a choice both stay as they are, nothing changes
        assertThat(names(preview(post("{" + MONTH + "}")).path("demandAreas"))).isEmpty();
        // with B chosen only B changes (back to the derivation); A keeps its change
        JsonNode chosen = preview(post("{" + MONTH + ",\"demandFromSource\":[\"DR\"]}"));
        assertThat(names(chosen.path("demandAreas"))).containsExactly("DR");
    }

    @Test
    void anUnknownAreaOfTheChoiceIsRefusedWithOneCodeAndNothingChanges() throws Exception {
        String body = "{" + MONTH + ",\"demandFromSource\":[\"ZZ\"]}";
        for (String path : List.of("/api/import/plugin/sp5/preview", "/api/import/plugin/sp5?keep=true")) {
            given().contentType(ContentType.JSON).body(body).post(path).then().statusCode(400)
                    .body("code", org.hamcrest.Matchers.equalTo("import.demandArea"))
                    .body("params.areaId", org.hamcrest.Matchers.equalTo("ZZ"));
        }
        // a list of the wrong shape has the same code on both paths
        for (String path : List.of("/api/import/plugin/sp5/preview", "/api/import/plugin/sp5?keep=true")) {
            given().contentType(ContentType.JSON).body("{" + MONTH + ",\"demandFromSource\":\"DR\"}").post(path).then()
                    .statusCode(400).body("code", org.hamcrest.Matchers.equalTo("import.parse"));
        }
        assertThat(rules("DR")).isEqualTo(editedB);
    }

    static List<String> names(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(a -> out.add(a.asText()));
        return out;
    }

    @Test
    void aChangeByHandAfterAChoiceStaysAtTheNextRun() throws Exception {
        takeOver("{" + MONTH + ",\"demandFromSource\":[\"DR\"]}", "keep=true");
        assertThat(rules("DR")).isEqualTo(fromHistory);
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(Map.of("areaId", "DR", "days", List.of("SAT", "SUN"), "from", "08:00", "to", "14:00", "min", 1))
                .post("/api/dataset/demand").then().statusCode(200);
        List<String> again = rules("DR");
        assertThat(again).isNotEqualTo(fromHistory);
        // the choice was for that run only: the next ones start without it
        for (String query : List.of("keep=true", "replace=true")) {
            JsonNode next = post("{" + MONTH + "}");
            assertThat(next.path("request").has("demandFromSource")).as(query).isFalse();
            given().contentType(ContentType.JSON).body(importing(next)).post("/api/import/plugin/sp5?" + query)
                    .then().statusCode(200);
            assertThat(rules("DR")).as(query).isEqualTo(again);
        }
    }

    @Test
    void withTheMinimumOfEachSegmentAFailureOfTheDerivationPerPostIsAWarning() throws Exception {
        options(o -> o.put("demandMin", "segment"));
        JsonNode plain = post("{" + MONTH + "}");
        try (PostMinimaFailure f = new PostMinimaFailure()) {
            JsonNode run = post("{" + MONTH + "}");
            assertThat(run.path("counts").path("demandRules")).isEqualTo(plain.path("counts").path("demandRules"));
            List<String> warnings = new ArrayList<>();
            report().path("warnings").forEach(w -> warnings.add(w.asText()));
            assertThat(warnings).anySatisfy(w -> assertThat(w).startsWith("Mindestbedarf je Dienstplatz im Bereich ")
                    .contains("nicht berechnet"));
        }
    }

    @Test
    void aFailureOfTheDemandPerPostIsTheProgramsErrorNotAServerError() throws Exception {
        options(o -> o.put("demandMin", "whole"));
        try (PostMinimaFailure f = new PostMinimaFailure()) {
            given().contentType(ContentType.JSON).body("{" + MONTH + "}").post("/api/plugins/sp5/lauf").then()
                    .statusCode(400).body("code", org.hamcrest.Matchers.equalTo("plugin.sp5.failed"))
                    .body("error", org.hamcrest.Matchers.startsWith("Mindestbedarf je Dienstplatz im Bereich "));
        }
    }

    /** The stored options changed. */
    void options(java.util.function.Consumer<ObjectNode> change) throws Exception {
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then()
                .statusCode(200).extract().asString());
        change.accept((ObjectNode) s.get("options"));
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
    }

    JsonNode post(String body) throws Exception {
        return mapper.readTree(given().contentType(ContentType.JSON).body(body).post("/api/plugins/sp5/lauf").then()
                .statusCode(200).extract().asString());
    }

    JsonNode preview(JsonNode run) throws Exception {
        return mapper.readTree(given().contentType(ContentType.JSON).body(importing(run))
                .post("/api/import/plugin/sp5/preview").then().statusCode(200).extract().asString());
    }

    /** The import of a run: its request with its id. */
    static ObjectNode importing(JsonNode run) {
        return ((ObjectNode) run.path("request").deepCopy()).put("run", run.path("id").asText());
    }

    void takeOver(String body, String query) throws Exception {
        given().contentType(ContentType.JSON).body(importing(post(body))).post("/api/import/plugin/sp5?" + query)
                .then().statusCode(200);
    }

    JsonNode dataset() throws Exception {
        return mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
    }

    long revision() {
        return given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
    }

    boolean excluded() throws Exception {
        for (JsonNode p : dataset().path("people")) {
            if (p.path("id").asText().equals(person)) {
                return p.hasNonNull("excludedFrom");
            }
        }
        return false;
    }

    String usualLengths() throws Exception {
        for (JsonNode p : dataset().path("people")) {
            if (p.path("id").asText().equals(other)) {
                return p.path("usualLengths").toString();
            }
        }
        return null;
    }

    /** The demand rules of an area in words, sorted: "MON,TUE  07:00-19:00 min 1 max 7". */
    List<String> rules(String area) throws Exception {
        List<String> rules = new ArrayList<>();
        for (JsonNode r : dataset().path("demand")) {
            if (r.path("areaId").asText().equals(area)) {
                List<String> days = new ArrayList<>();
                r.path("days").forEach(d -> days.add(d.asText()));
                rules.add(String.join(",", days) + " " + r.path("date").asText("") + " " + r.path("from").asText()
                        + "-" + r.path("to").asText() + " min " + r.path("min").asInt() + " max "
                        + r.path("max").asText(""));
            }
        }
        return rules.stream().sorted().toList();
    }
}
