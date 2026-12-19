package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import java.time.YearMonth;
import java.util.List;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

/**
 * Today's behaviour: the inputs (absences, wishes) entered by hand in Dispofold for a month that was taken over but
 * not planned yet are replaced by a second import of the same month, in every way the import offers. Inputs are no
 * master data change, so the import without a flag is not refused, and keeping the changes from Dispofold carries
 * only master data over (Corrections.diff), never inputs. Each test uses its own month: test classes share one
 * database.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class SecondImportMonthInputsTest {

    @Inject
    ObjectMapper mapper;

    @Test
    void handInputsOfATakenOverMonthAreReplacedByASecondImportWithoutFlags() throws Exception {
        // no import.masterChanged: the hand inputs left the master data as imported
        secondImport(YearMonth.of(2062, 3), "");
    }

    @Test
    void handInputsOfATakenOverMonthAreReplacedByASecondImportWithReplace() throws Exception {
        secondImport(YearMonth.of(2062, 5), "?replace=true");
    }

    @Test
    void handInputsOfATakenOverMonthAreReplacedByASecondImportEvenWithKeep() throws Exception {
        JsonPath summary = secondImport(YearMonth.of(2062, 7), "?keep=true");
        // nothing to carry over: the hand inputs are no master data change
        assertThat(summary.getInt("kept")).isZero();
        assertThat(summary.getList("notes")).isEmpty();
    }

    /**
     * Takes the month over, adds an absence and a wish by hand, imports the same file again with {@code query} and
     * checks that the month has only the file's inputs again; the summary of the second import.
     */
    private JsonPath secondImport(YearMonth month, String query) throws Exception {
        String dataset = mapper.writeValueAsString(TestData.dataset(month));
        // the month taken over, no plan made (replace: start from the import whatever earlier tests changed)
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        given().get("/api/months").then().statusCode(200)
                .body("find { it.month == '" + month + "' }.hasPeriod", equalTo(true))
                .body("find { it.month == '" + month + "' }.status", equalTo("EMPTY"));

        // by hand, as the Eingaben page saves: the whole month with the new entries, based on its revision
        ObjectNode period = (ObjectNode) mapper
                .readTree(given().get("/api/periods/" + month).then().statusCode(200).extract().asString());
        String revision = period.path("revision").asText();
        ((ArrayNode) period.get("absences")).addObject().put("personId", "P0004")
                .put("date", month.atDay(10).toString()).put("typeCode", "U");
        ((ArrayNode) period.get("wishes")).addObject().put("personId", "P0004")
                .put("date", month.atDay(12).toString()).put("kind", "OFF");
        given().contentType(ContentType.JSON).header("If-Match", revision).body(mapper.writeValueAsString(period))
                .put("/api/periods/" + month).then().statusCode(200);
        given().get("/api/periods/" + month).then().statusCode(200)
                .body("absences.personId", equalTo(List.of("P0001", "P0004")))
                .body("absences.find { it.personId == 'P0004' }.date", equalTo(month.atDay(10).toString()))
                .body("wishes.personId", equalTo(List.of("P0002", "P0004")))
                .body("wishes.find { it.personId == 'P0004' }.date", equalTo(month.atDay(12).toString()));

        // the same file again
        JsonPath summary = given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset" + query)
                .then().statusCode(200).body("months", equalTo(List.of(month.toString()))).extract().jsonPath();

        // the hand absence and the hand wish are gone, the file's inputs are there
        given().get("/api/periods/" + month).then().statusCode(200)
                .body("absences.personId", equalTo(List.of("P0001")))
                .body("wishes.personId", equalTo(List.of("P0002")))
                .body("fixed.personId", equalTo(List.of("P0003")));
        given().get("/api/months").then().statusCode(200)
                .body("find { it.month == '" + month + "' }.status", equalTo("EMPTY"));
        return summary;
    }
}
