package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.time.YearMonth;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The flag volunteer: set in Dispofold it stays through every import as long as it differs from what the last import
 * brought; otherwise the import's value counts (hand change before source).
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class VolunteerImportTest {

    @jakarta.inject.Inject
    ObjectMapper mapper;

    @jakarta.inject.Inject
    javax.sql.DataSource dataSource;

    private String dataset;

    private void clean() throws Exception {
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            for (String table : List.of("period", "plan", "history", "dataset")) {
                s.executeUpdate("delete from " + table);
            }
        }
        dataset = mapper.writeValueAsString(TestData.dataset(YearMonth.of(2033, 12)));
    }

    /** The dataset with the flag of a person set as the source delivers it. */
    private String fromSource(String id, boolean flag) throws Exception {
        ObjectNode d = (ObjectNode) mapper.readTree(dataset);
        for (JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals(id) && flag) {
                ((ObjectNode) p).put("volunteer", true);
            }
        }
        return mapper.writeValueAsString(d);
    }

    private void setByHand(String id, boolean flag) throws Exception {
        JsonNode d = mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
        for (JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals(id)) {
                ((ObjectNode) p).put("volunteer", flag);
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(p)
                        .put("/api/dataset/people/" + id).then().statusCode(200);
            }
        }
    }

    private void flag(String id, Boolean expected) {
        given().get("/api/dataset").then().body("people.find { it.id == '" + id + "' }.volunteer", equalTo(expected));
    }

    private void importBody(String body, String query) {
        given().contentType(ContentType.JSON).body(body).post("/api/import/dataset" + query).then().statusCode(200);
    }

    @Test
    void aFlagSetInDispofoldStaysThroughEveryImport() throws Exception {
        clean();
        importBody(dataset, "?replace=true");
        flag("P0002", null);
        setByHand("P0002", true);
        flag("P0002", true);
        for (String query : List.of("?keep=true", "?replace=true", "?keep=true")) {
            importBody(dataset, query);
            flag("P0002", true);
        }
        // what the import kept is no change since the import: the next one asks nothing
        importBody(dataset, "");
        flag("P0002", true);
        // the one who was never flagged is still none
        flag("P0001", null);
        // taken back by hand: the source brings none, so none
        setByHand("P0002", false);
        importBody(dataset, "?replace=true");
        flag("P0002", null);
    }

    @Test
    void aFlagTheSourceBringsComesAndGoesWithTheSourceUntilDispofoldChangesIt() throws Exception {
        clean();
        importBody(dataset, "?replace=true");
        // the source marks P0003: taken over
        importBody(fromSource("P0003", true), "?replace=true");
        flag("P0003", true);
        // the source stops marking, nothing was changed here: follows the source
        importBody(dataset, "?replace=true");
        flag("P0003", null);
        // marked again, then taken back by hand: the hand wins while the source keeps marking
        importBody(fromSource("P0003", true), "?replace=true");
        flag("P0003", true);
        setByHand("P0003", false);
        for (String query : List.of("?keep=true", "?replace=true", "?replace=true")) {
            importBody(fromSource("P0003", true), query);
            flag("P0003", null);
        }
    }

    @Test
    void aPageThatDoesNotKnowTheFlagKeepsIt() throws Exception {
        clean();
        importBody(dataset, "?replace=true");
        setByHand("P0002", true);
        JsonNode d = mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
        for (JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals("P0002")) {
                ((ObjectNode) p).remove("volunteer");
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(p)
                        .put("/api/dataset/people/P0002").then().statusCode(200);
            }
        }
        flag("P0002", true);
    }

    @Test
    void aFlagSetByHandSurvivesAMonthWhereTheSourceLeftThePersonOut() throws Exception {
        YearMonth closed = YearMonth.of(2051, 6);
        dataset = mapper.writeValueAsString(TestData.dataset(closed));
        importBody(dataset, "?replace=true");
        setByHand("P0006", true);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + closed + "/solve").then().statusCode(202);
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).until(() -> !given()
                .get("/api/plans/" + closed).then().extract().jsonPath().getBoolean("solving"));
        given().contentType(ContentType.JSON).body("{\"personId\":\"P0006\",\"date\":\"" + closed.atDay(5)
                + "\",\"shiftId\":\"AN-T\"}").put("/api/plans/" + closed + "/cells").then().statusCode(200);
        given().post("/api/plans/" + closed + "/finalize").then().statusCode(200);
        try {
            // the source leaves the person out (kept for the closed month), then brings her again without the flag
            String text = mapper.writeValueAsString(TestData.dataset(closed.plusMonths(1)));
            JsonNode next = mapper.readTree(text);
            ObjectNode without = (ObjectNode) mapper.readTree(text);
            com.fasterxml.jackson.databind.node.ArrayNode people = without.putArray("people");
            for (JsonNode p : next.path("people")) {
                if (!p.path("id").asText().equals("P0006")) {
                    people.add(p);
                }
            }
            importBody(mapper.writeValueAsString(without), "?replace=true");
            flag("P0006", true);
            importBody(mapper.writeValueAsString(TestData.dataset(closed.plusMonths(2))), "?replace=true");
            flag("P0006", true);
        } finally {
            given().post("/api/plans/" + closed + "/reopen").then().statusCode(200);
        }
    }
}
