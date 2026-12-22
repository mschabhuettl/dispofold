package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;

import java.sql.Connection;
import java.sql.Statement;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;

/**
 * The order of the people of an area (Person#areaPriority) and how it counts (Area#priorityMode): set per area, kept
 * by every import, carried by the dataset file, no change since the import. Viewers are refused in RolesTest.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class AreaPriorityTest {

    static final YearMonth MONTH = YearMonth.of(2035, 5);

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    /** A clean store with the small test dataset: P0001 to P0006 in AN, the even ones also in DR. */
    @BeforeEach
    void importData() throws Exception {
        clear();
        load(file(), "").statusCode(200);
    }

    /** Also afterwards: an import of another test class would keep the order. */
    @AfterEach
    void clear() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String table : List.of("period", "plan", "history", "dataset")) {
                s.executeUpdate("delete from " + table);
            }
        }
    }

    private String file() throws Exception {
        return mapper.writeValueAsString(TestData.dataset(MONTH));
    }

    private static ValidatableResponse load(String body, String query) {
        return given().contentType(ContentType.JSON).body(body).post("/api/import/dataset" + query).then();
    }

    private JsonNode dataset() throws Exception {
        return mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
    }

    private ValidatableResponse order(String area, String mode, List<List<String>> groups) throws Exception {
        return given().contentType(ContentType.JSON).header("If-Match", dataset().path("revision").asText())
                .body(Map.of("mode", mode, "groups", groups)).put("/api/dataset/areas/" + area + "/priority").then();
    }

    /** The person's places as JSON, "" without any. */
    private String places(String person) throws Exception {
        for (JsonNode p : dataset().path("people")) {
            if (p.path("id").asText().equals(person)) {
                return p.path("areaPriority").toString();
            }
        }
        throw new AssertionError("no person " + person);
    }

    /** The mode as stored, "" for the default. */
    private String mode(String area) throws Exception {
        for (JsonNode a : dataset().path("areas")) {
            if (a.path("id").asText().equals(area)) {
                return a.path("priorityMode").asText();
            }
        }
        throw new AssertionError("no area " + area);
    }

    @Test
    void theOrderIsSetPerAreaWithGroupsAndClearedAgain() throws Exception {
        order("AN", "SOFT", List.of(List.of("P0002"), List.of("P0001", "P0003"), List.of("P0004"))).statusCode(200);
        order("DR", "HARD", List.of(List.of("P0004", "P0006"), List.of("P0002"))).statusCode(200);
        // first in one area, last in the other
        assertThat(places("P0002")).isEqualTo("{\"AN\":1,\"DR\":2}");
        assertThat(places("P0004")).isEqualTo("{\"AN\":3,\"DR\":1}");
        assertThat(places("P0001")).isEqualTo("{\"AN\":2}");
        assertThat(places("P0003")).isEqualTo("{\"AN\":2}");
        assertThat(places("P0005")).as("not in the order").isEmpty();
        assertThat(mode("AN")).as("the default is not written").isEmpty();
        assertThat(mode("DR")).isEqualTo("HARD");
        // the whole order of one area is replaced, the other stays
        order("AN", "SOFT", List.of(List.of("P0005"))).statusCode(200);
        assertThat(places("P0002")).isEqualTo("{\"DR\":2}");
        assertThat(places("P0005")).isEqualTo("{\"AN\":1}");
        order("AN", "SOFT", List.of()).statusCode(200);
        order("DR", "SOFT", List.of()).statusCode(200);
        assertThat(places("P0005")).isEmpty();
        assertThat(places("P0002")).isEmpty();
        assertThat(mode("DR")).isEmpty();
    }

    @Test
    void anOrderWithSomebodyElseTwiceOrUnknownIsRefused() throws Exception {
        order("AN", "SOFT", List.of(List.of("P0002"))).statusCode(200);
        order("DR", "SOFT", List.of(List.of("P0001"))).statusCode(400).body("code", equalTo("masterdata.priority"));
        order("AN", "SOFT", List.of(List.of("P0002"), List.of("P0002"))).statusCode(400)
                .body("code", equalTo("masterdata.priority"));
        order("AN", "SOFT", List.of(List.of(), List.of("P0002"))).statusCode(400)
                .body("code", equalTo("masterdata.priority"));
        order("AN", "SOFT", List.of(List.of("NOPE"))).statusCode(404);
        order("XX", "SOFT", List.of()).statusCode(404);
        // an old revision
        given().contentType(ContentType.JSON).header("If-Match", "0").body(Map.of("mode", "SOFT", "groups",
                List.of())).put("/api/dataset/areas/AN/priority").then().statusCode(409);
        assertThat(places("P0002")).isEqualTo("{\"AN\":1}");
    }

    @Test
    void savingThePersonOrTheAreaWithoutTheFieldsKeepsThem() throws Exception {
        order("AN", "HARD", List.of(List.of("P0002"), List.of("P0004"))).statusCode(200);
        order("DR", "SOFT", List.of(List.of("P0004"), List.of("P0002"))).statusCode(200);
        JsonNode d = dataset();
        for (JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals("P0002")) {
                ObjectNode body = ((ObjectNode) p).without("areaPriority");
                body.putArray("areaIds").add("AN"); // no longer in DR: the place there goes
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(body)
                        .put("/api/dataset/people/P0002").then().statusCode(200);
            }
        }
        assertThat(places("P0002")).isEqualTo("{\"AN\":1}");
        given().contentType(ContentType.JSON).header("If-Match", dataset().path("revision").asText())
                .body(Map.of("id", "AN", "name", "Annahme neu", "color", "#0F766E")).put("/api/dataset/areas/AN")
                .then().statusCode(200);
        assertThat(mode("AN")).isEqualTo("HARD");
        assertThat(places("P0004")).isEqualTo("{\"AN\":2,\"DR\":1}");
    }

    @Test
    void everyImportWithoutAnOrderKeepsTheOneSetInDispofold() throws Exception {
        order("AN", "HARD", List.of(List.of("P0002"), List.of("P0001", "P0004"))).statusCode(200);
        // no change that an import would have to carry over, and nothing the corrections cannot express
        load(file(), "?keep=true").statusCode(200)
                .body("notes.findAll { it.code == 'corrections.master' }.size()", equalTo(0));
        assertThat(places("P0002")).isEqualTo("{\"AN\":1}");
        assertThat(mode("AN")).isEqualTo("HARD");
        load(file(), "?replace=true").statusCode(200);
        assertThat(places("P0002")).isEqualTo("{\"AN\":1}");
        assertThat(places("P0004")).isEqualTo("{\"AN\":2}");
        assertThat(places("P0003")).isEmpty();
        assertThat(mode("AN")).isEqualTo("HARD");
        // part of what was taken over: the next import has nothing to ask
        load(file(), "").statusCode(200);
        assertThat(mode("AN")).isEqualTo("HARD");
    }

    @Test
    void keepingTheChangesKeepsThePlaceInAnAreaAddedInDispofold() throws Exception {
        // the source has P0001 in AN only; DR is added here, with the first place there
        JsonNode d = dataset();
        for (JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals("P0001")) {
                ((ObjectNode) p).putArray("areaIds").add("AN").add("DR");
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(p)
                        .put("/api/dataset/people/P0001").then().statusCode(200);
            }
        }
        order("DR", "HARD", List.of(List.of("P0001"), List.of("P0002"))).statusCode(200);
        order("AN", "SOFT", List.of(List.of("P0002"), List.of("P0001"))).statusCode(200);
        load(file(), "?keep=true").statusCode(200);
        assertThat(places("P0001")).isEqualTo("{\"AN\":2,\"DR\":1}");
        // without keeping the changes the area goes, and the place with it
        load(file(), "?replace=true").statusCode(200);
        assertThat(places("P0001")).isEqualTo("{\"AN\":2}");
    }

    @Test
    void aFileWithItsOwnOrderGetsNoPlaceOfSomebodyKeptWithoutIt() throws Exception {
        order("AN", "HARD", List.of(List.of("P0005"), List.of("P0001"))).statusCode(200);
        given().contentType(ContentType.JSON).header("If-Match", dataset().path("revision").asText()).body("true")
                .put("/api/dataset/people/P0005/excluded").then().statusCode(200);
        ObjectNode file = (ObjectNode) mapper.readTree(file());
        ArrayNode people = (ArrayNode) file.path("people");
        people.remove(4);
        ((ObjectNode) people.get(1)).putObject("areaPriority").put("AN", 1);
        load(mapper.writeValueAsString(file), "?replace=true").statusCode(200);
        assertThat(places("P0002")).isEqualTo("{\"AN\":1}");
        assertThat(places("P0005")).as("kept as excluded, not in the order of the file").isEmpty();
        assertThat(mode("AN")).isEmpty();
    }

    @Test
    void theExportedDatasetBringsTheOrderBack() throws Exception {
        order("AN", "SOFT", List.of(List.of("P0002"), List.of("P0001", "P0004"))).statusCode(200);
        order("DR", "HARD", List.of(List.of("P0006"), List.of("P0002"))).statusCode(200);
        String people = dataset().path("people").toString();
        String areas = dataset().path("areas").toString();
        String exported = given().get("/api/dataset/export").then().statusCode(200).extract().asString();
        clear();
        load(exported, "").statusCode(200);
        assertThat(dataset().path("people").toString()).isEqualTo(people);
        assertThat(dataset().path("areas").toString()).isEqualTo(areas);
        // a file with an order of its own is taken as it is: nothing of the stored one is mixed in
        order("AN", "HARD", List.of(List.of("P0005"))).statusCode(200);
        load(exported, "?replace=true").statusCode(200);
        assertThat(dataset().path("people").toString()).isEqualTo(people);
        assertThat(dataset().path("areas").toString()).isEqualTo(areas);
    }

    @Test
    void aPlaceBelowOneIsNoOrder() throws Exception {
        ObjectNode d = (ObjectNode) mapper.readTree(file());
        ((ObjectNode) d.path("people").get(0)).putObject("areaPriority").put("AN", 0);
        load(mapper.writeValueAsString(d), "?replace=true").statusCode(400)
                .body("errors.code", hasItem("import.areaPriority"));
        ((ObjectNode) d.path("people").get(0)).putObject("areaPriority").putNull("AN");
        load(mapper.writeValueAsString(d), "?replace=true").statusCode(400)
                .body("errors.code", hasItem("import.areaPriority"));
    }
}
