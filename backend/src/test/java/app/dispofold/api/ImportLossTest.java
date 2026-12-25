package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.time.YearMonth;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.inject.Inject;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * An import that would replace what was entered by hand names it first and asks (askLoss=true, as the program's
 * pages send it); without the question it works as before.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class ImportLossTest {

    @Inject
    ObjectMapper mapper;

    @Inject
    javax.sql.DataSource dataSource;

    private String load(YearMonth month) throws Exception {
        String dataset = mapper.writeValueAsString(TestData.dataset(month));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        return dataset;
    }

    @Test
    void beforeTheFirstImportThereIsNothingToLose() throws Exception {
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement st = c.createStatement()) {
            for (String table : java.util.List.of("period", "plan", "history", "dataset")) {
                st.executeUpdate("delete from " + table);
            }
        }
        String dataset = mapper.writeValueAsString(TestData.dataset(YearMonth.of(2046, 2)));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/preview").then().statusCode(200)
                .body("lost.empty", equalTo(true));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?askLoss=true").then()
                .statusCode(200);
    }

    @Test
    void anImportThatLosesNothingIsNotAsked() throws Exception {
        String dataset = load(YearMonth.of(2046, 3));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?askLoss=true").then()
                .statusCode(200);
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/preview").then().statusCode(200)
                .body("lost.empty", equalTo(true));
    }

    @Test
    void aNameAndShortNameChangedByHandAreNamedBeforeTheyAreReplaced() throws Exception {
        String dataset = load(YearMonth.of(2046, 4));
        JsonNode d = mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
        for (JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals("P0003")) {
                ObjectNode body = ((ObjectNode) p).deepCopy();
                body.put("lastName", "Geaendert");
                body.put("shortName", "ZZ");
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(body)
                        .put("/api/dataset/people/P0003").then().statusCode(200);
            }
        }
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/preview").then().statusCode(200)
                .body("lost.people", equalTo(1)).body("lost.empty", equalTo(false));
        // asked: nothing changes
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?askLoss=true&replace=true")
                .then().statusCode(409).body("code", equalTo("import.lossAsk")).body("params.people", equalTo(1));
        given().get("/api/dataset").then().body("people.find { it.id == 'P0003' }.lastName", equalTo("Geaendert"));
        // confirmed (no question): replaced as before
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("people.find { it.id == 'P0003' }.lastName",
                org.hamcrest.Matchers.not(equalTo("Geaendert")));
    }

    @Test
    void inputsOfTheMonthEnteredByHandAreCountedByKind() throws Exception {
        YearMonth month = YearMonth.of(2046, 5);
        String dataset = load(month);
        long revision = given().get("/api/periods/" + month).then().extract().jsonPath().getLong("revision");
        given().contentType(ContentType.JSON).header("If-Match", revision).body("{\"absences\":["
                + "{\"personId\":\"P0001\",\"date\":\"" + month + "-12\",\"typeCode\":\"U\"}],"
                + "\"wishes\":[{\"personId\":\"P0002\",\"date\":\"" + month + "-20\",\"kind\":\"OFF\"}],"
                + "\"fixed\":[],\"previousDuties\":[]}").put("/api/periods/" + month).then().statusCode(200);
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/preview").then().statusCode(200)
                .body("lost.absences", equalTo(1)).body("lost.wishes", equalTo(1)).body("lost.people", equalTo(0));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?askLoss=true").then()
                .statusCode(409).body("code", equalTo("import.lossAsk")).body("params.absences", equalTo(1))
                .body("params.wishes", equalTo(1));
        given().get("/api/periods/" + month).then().body("absences.findAll { it.date == '" + month + "-12' }.size()", equalTo(1));
        // with the question left out and with keeping the changes it is replaced as before
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?keep=true&askLoss=true").then()
                .statusCode(409);
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?keep=true").then()
                .statusCode(200);
        given().get("/api/periods/" + month).then().body("absences.findAll { it.date == '" + month + "-12' }.size()", equalTo(0));
    }
}
