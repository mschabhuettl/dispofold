package app.dispofold.plugins.sp5;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import java.nio.file.Files;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

import app.dispofold.plugins.sp5.port.Sp5NewAreaTest;
import app.dispofold.store.Store;

/**
 * What a planner loses when taking over a run of the import plugin after changing master data in Dispofold, on the
 * folder of {@link Sp5NewAreaTest}: one person's fields and the demand of one area changed by hand after the first
 * import, then a run and its import in the ways Daten übernehmen offers. "Lost" is a value set by hand that the
 * dataset no longer has after the import; person fields and demand areas are counted apart.
 */
@QuarkusTest
@TestProfile(Sp5Profile.class)
@TestSecurity(user = "planer", roles = "planner")
class Sp5TakeOverLossTest {

    static final String RUN = "{\"month\":\"2027-01\",\"to\":null}";
    static final String PERSON = "E1";
    static final List<String> FIELDS = List.of("weeklyHours", "areaIds", "exitDate");
    static final List<String> IDENTITY = List.of("lastName", "shortName");

    @Inject
    Store store;

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    /** The values set by hand, as GET /api/dataset gives them right after the changes (demand: null if untouched). */
    record Hand(List<String> fields, JsonNode person, List<String> demand) {
    }

    @BeforeAll
    static void folder() throws Exception {
        Files.createDirectories(Sp5NewAreaRunTest.FOLDER);
        Sp5NewAreaTest.folder(Sp5NewAreaRunTest.FOLDER);
    }

    /** The plugin on the folder, new areas not looked for (DR an ordinary area), the first run taken over. */
    @BeforeEach
    void on() throws Exception {
        Sp5NewAreaRunTest.prepare(dataSource, store, mapper);
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .extract().asString());
        ((ObjectNode) s.get("options")).put("newAreaMonths", 0);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        importRun(post("lauf", RUN), "?replace=true").statusCode(200);
        assertThat(dataset().path("changedSinceImport").asBoolean()).isFalse();
    }

    /** The changes are not left for the other tests of this database (a run applies them as corrections). */
    @AfterEach
    void off() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String sql : List.of("delete from period", "delete from plan", "delete from history",
                    "delete from dataset", "delete from loaded_corrections")) {
                s.executeUpdate(sql);
            }
        }
    }

    @Test
    void anImportWithoutReplaceOrKeepIsRefusedAndNothingIsLost() throws Exception {
        Hand hand = changePersonAndDemand();
        importRun(post("lauf", RUN), "").statusCode(409).body("code", equalTo("import.masterChanged"));
        assertThat(lost(hand)).as("person fields, demand areas").containsExactly(0, 0);
        assertThat(dataset().path("changedSinceImport").asBoolean()).isTrue();
    }

    @Test
    void aRunAfterTheChangesTakenOverWithReplaceKeepsFieldsAndDemandAsCorrections() throws Exception {
        Hand hand = changePersonAndDemand();
        // the run applies the changes as corrections (host.corrections()), so the dataset taken over has them
        // (predicted from CorrectionsService.java:73-77, Sp5Plugin.java:169-171)
        importRun(post("lauf", RUN), "?replace=true").statusCode(200);
        assertThat(lost(hand)).as("person fields, demand areas").containsExactly(0, 0);
    }

    @Test
    void aRunAfterTheChangesTakenOverWithKeepKeepsFieldsAndDemand() throws Exception {
        Hand hand = changePersonAndDemand();
        // the run has them already, and keep applies the same values once more
        // (predicted from ImportResource.java:267-275 and 314-315)
        importRun(post("lauf", RUN), "?keep=true").statusCode(200);
        assertThat(lost(hand)).as("person fields, demand areas").containsExactly(0, 0);
    }

    @Test
    void namesAndAnAreaNameChangedInDispofoldAreLostWithReplace() throws Exception {
        Hand hand = changeIdentityAndAreaName();
        importRun(post("lauf", RUN), "?replace=true").statusCode(200);
        // lost today: the corrections file cannot carry names (only a note), so the source's names come back
        // (predicted from Corrections.java:223-226 and 510-511)
        assertThat(lost(hand)).as("person fields, demand areas").containsExactly(2, 0);
        // lost today as well: a changed area is only a note (corrections.master), the mapping's name comes back
        // (predicted from Corrections.java:251)
        assertThat(area(dataset(), "DR").path("name").asText()).isEqualTo("Disposition");
    }

    @Test
    void namesAndAnAreaNameChangedInDispofoldAreLostWithKeepAndOnlyNoted() throws Exception {
        Hand hand = changeIdentityAndAreaName();
        JsonNode summary = mapper.readTree(importRun(post("lauf", RUN), "?keep=true").statusCode(200).extract()
                .asString());
        // nothing to carry over, only notes (predicted from Corrections.java:223-226, 251 and
        // ImportResource.java:430-432)
        assertThat(summary.path("kept").asInt()).isZero();
        List<String> notes = new ArrayList<>();
        summary.path("notes").forEach(n -> notes.add(n.path("code").asText()));
        assertThat(notes).containsExactly("corrections.identity", "corrections.identity", "corrections.master");
        // lost today, as with replace
        assertThat(lost(hand)).as("person fields, demand areas").containsExactly(2, 0);
        assertThat(area(dataset(), "DR").path("name").asText()).isEqualTo("Disposition");
    }

    @Test
    void aRunMadeBeforeTheChangesIsRefusedAsStaleAndNothingIsLost() throws Exception {
        JsonNode earlier = post("lauf", RUN);
        Hand hand = changePersonAndDemand();
        // the corrections in effect are part of the run's fingerprint and changed since
        // (predicted from Sp5Runs.java:350-352 and 377-380, Sp5Plugin.java:79-85)
        importRun(earlier, "?replace=true").statusCode(409).body("code", equalTo("plugin.sp5.staleRun"));
        assertThat(lost(hand)).as("person fields, demand areas").containsExactly(0, 0);
    }

    @Test
    void aRunMadeBeforeNamesWereChangedIsNotStaleAndTheNamesAreLost() throws Exception {
        JsonNode earlier = post("lauf", RUN);
        Hand hand = changeIdentityAndAreaName();
        // lost today without a word of staleness: names give no correction, so the corrections in the run's
        // fingerprint stay the same and the earlier run is still taken (predicted from Corrections.java:223-226,
        // Sp5Runs.java:350-352)
        importRun(earlier, "?replace=true").statusCode(200);
        assertThat(lost(hand)).as("person fields, demand areas").containsExactly(2, 0);
        assertThat(area(dataset(), "DR").path("name").asText()).isEqualTo("Disposition");
    }

    /** Weekly hours, areas (DR added) and exit date of E1, and a rule with a minimum for DR (Stammdaten → Bedarf). */
    Hand changePersonAndDemand() throws Exception {
        JsonNode before = dataset();
        ObjectNode p = (ObjectNode) person(before, PERSON).deepCopy();
        p.put("weeklyHours", 30.0).put("exitDate", "2028-06-30");
        p.putArray("areaIds").add("AN").add("DR");
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision())).body(p)
                .put("/api/dataset/people/" + PERSON).then().statusCode(200);
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(Map.of("areaId", "DR", "days", List.of("MON", "TUE", "WED", "THU", "FRI"), "from", "07:00",
                        "to", "19:00", "min", 1))
                .post("/api/dataset/demand").then().statusCode(200);
        JsonNode after = dataset();
        assertThat(after.path("changedSinceImport").asBoolean()).isTrue();
        assertThat(changed(FIELDS, person(before, PERSON), person(after, PERSON))).isEqualTo(FIELDS.size());
        assertThat(rules(after, "DR")).isNotEqualTo(rules(before, "DR"));
        return new Hand(FIELDS, person(after, PERSON), rules(after, "DR"));
    }

    /** Last name and short name of E1 and the name of DR. */
    Hand changeIdentityAndAreaName() throws Exception {
        JsonNode before = dataset();
        ObjectNode p = (ObjectNode) person(before, PERSON).deepCopy();
        p.put("lastName", "Beispiel").put("shortName", "BX");
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision())).body(p)
                .put("/api/dataset/people/" + PERSON).then().statusCode(200);
        ObjectNode a = (ObjectNode) area(before, "DR").deepCopy();
        a.put("name", "Disposition Nord");
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision())).body(a)
                .put("/api/dataset/areas/DR").then().statusCode(200);
        JsonNode after = dataset();
        assertThat(after.path("changedSinceImport").asBoolean()).isTrue();
        assertThat(changed(IDENTITY, person(before, PERSON), person(after, PERSON))).isEqualTo(IDENTITY.size());
        assertThat(area(after, "DR").path("name").asText()).isEqualTo("Disposition Nord");
        return new Hand(IDENTITY, person(after, PERSON), null);
    }

    /** Lost after the import: the person's touched fields, and the demand areas (DR) whose rules differ. */
    List<Integer> lost(Hand hand) throws Exception {
        JsonNode now = dataset();
        int areas = hand.demand() == null || rules(now, "DR").equals(hand.demand()) ? 0 : 1;
        return List.of(changed(hand.fields(), hand.person(), person(now, PERSON)), areas);
    }

    static int changed(List<String> fields, JsonNode a, JsonNode b) {
        return (int) fields.stream().filter(f -> !a.path(f).equals(b.path(f))).count();
    }

    ObjectNode request(JsonNode summary) {
        return ((ObjectNode) summary.path("request").deepCopy()).put("run", summary.path("id").asText());
    }

    ValidatableResponse importRun(JsonNode summary, String query) {
        return given().contentType(ContentType.JSON).body(request(summary)).post("/api/import/plugin/sp5" + query)
                .then();
    }

    JsonNode post(String path, String body) throws Exception {
        return mapper.readTree(given().contentType(ContentType.JSON).body(body).post("/api/plugins/sp5/" + path)
                .then().statusCode(200).extract().asString());
    }

    JsonNode dataset() throws Exception {
        return mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
    }

    long revision() {
        return given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
    }

    static JsonNode person(JsonNode dataset, String id) {
        for (JsonNode p : dataset.path("people")) {
            if (p.path("id").asText().equals(id)) {
                return p;
            }
        }
        throw new AssertionError("no person " + id);
    }

    static JsonNode area(JsonNode dataset, String id) {
        for (JsonNode a : dataset.path("areas")) {
            if (a.path("id").asText().equals(id)) {
                return a;
            }
        }
        throw new AssertionError("no area " + id);
    }

    /** The demand rules of an area in words, sorted: "MON,TUE  07:00-19:00 min 1 max 7". */
    static List<String> rules(JsonNode dataset, String area) {
        List<String> rules = new ArrayList<>();
        for (JsonNode r : dataset.path("demand")) {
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
