package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import java.util.List;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class ImportTest {

    @jakarta.inject.Inject
    com.fasterxml.jackson.databind.ObjectMapper mapper;

    @Test
    void demoDataIsTheBundledSyntheticMonth() {
        given().post("/api/import/demo?replace=true").then().statusCode(200).body("source", equalTo("synthetic"))
                .body("people", equalTo(150)).body("areas", equalTo(5)).body("months", equalTo(List.of("2027-01")))
                .body("warnings.size()", equalTo(0));
        given().get("/api/dataset").then().body("people.size()", equalTo(150));
        given().get("/api/periods/2027-01").then().statusCode(200).body("month", equalTo("2027-01"));
    }

    @Test
    void theCreditOfAnAbsenceTypeSetInDispofoldSurvivesTheNextImport() {
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String sick = "{\"code\":\"K\",\"name\":\"Krankenstand\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":false,\"color\":\"#E39B8F\",\"credit\":\"PLANNED_DUTY\"}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(sick).put("/api/dataset/absenceTypes/K")
                .then().statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'K' }.credit", equalTo("PLANNED_DUTY"));
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'K' }.credit", equalTo("PLANNED_DUTY"))
                .body("absenceTypes.find { it.code == 'U' }.credit", equalTo(null));
    }

    @Test
    void theSickTypeMarkedInDispofoldSurvivesAnImportWithoutOneAndIsUnique() throws Exception {
        String dataset = mapper.writeValueAsString(TestData.dataset(java.time.YearMonth.of(2033, 9)));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String vacation = "{\"code\":\"U\",\"name\":\"Urlaub\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":false,\"color\":\"#A3C585\",\"sick\":true}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(vacation)
                .put("/api/dataset/absenceTypes/U").then().statusCode(200);
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.sick", equalTo(true))
                .body("absenceTypes.find { it.code == 'ER' }.sick", equalTo(null));
        // a second sick type is refused
        revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String rest = "{\"code\":\"ER\",\"name\":\"Ersatzruhe\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":true,\"color\":\"#8FD3C7\",\"sick\":true}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(rest)
                .put("/api/dataset/absenceTypes/ER").then().statusCode(400)
                .body("errors.code", hasItem("import.sickTwice"));
    }

    @Test
    void anImportBringsNoReplacedDutyToItsAbsences() {
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/2027-01/solve").then().statusCode(202);
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).until(() -> !given()
                .get("/api/plans/2027-01").then().extract().jsonPath().getBoolean("solving"));
        // the month has a plan now; the next import of the same absences adds nothing to them
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        given().get("/api/periods/2027-01").then().statusCode(200)
                .body("absences.findAll { it.replacedHours != null }.size()", equalTo(0))
                .body("absences.size()", org.hamcrest.Matchers.greaterThan(0));
    }

    @Test
    void replacedMasterDataTakeTheirCellsOutOfThePlansOfOpenMonths() throws Exception {
        java.time.YearMonth closed = java.time.YearMonth.of(2041, 1);
        java.time.YearMonth open = java.time.YearMonth.of(2041, 3);
        java.time.YearMonth gone = java.time.YearMonth.of(2041, 4);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(closed)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        cell(closed, "P0004", 5, "AN-T");
        given().post("/api/plans/" + closed + "/finalize").then().statusCode(200);
        cell(open, "P0001", 7, "AN-T");
        cell(open, "P0002", 5, "DR-T");
        cell(open, "P0004", 6, "AN-T");
        cell(gone, "P0004", 6, "AN-T");

        // another dataset: without P0004 to P0006 and without the shift DR-T
        app.dispofold.model.Dataset d = TestData.dataset(open);
        app.dispofold.model.Dataset other = new app.dispofold.model.Dataset(d.format(), d.version(), d.source(),
                d.areas(), d.shifts().stream().filter(s -> !s.id().equals("DR-T")).toList(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people().subList(0, 3), d.restrictions(), d.history(), d.periods());
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(other))
                .post("/api/import/dataset?replace=true").then().statusCode(200);

        // the open month keeps only the cells of people and shifts that are still there, and the Vorgabe of the
        // imported month (P0003 on the 1st) that saving the month wrote into its plan
        given().get("/api/plans/" + open).then().statusCode(200)
                .body("plan.assignments.findAll { it.shiftId != null }.personId", equalTo(List.of("P0001", "P0003")))
                .body("plan.assignments.find { it.personId == 'P0001' }.shiftId", equalTo("AN-T"))
                .body("plan.assignments.find { it.personId == 'P0003' }.shiftId", equalTo("AN-T"));
        // a plan left without any cell is gone
        given().get("/api/plans/" + gone).then().statusCode(200).body("plan.status", equalTo("EMPTY"))
                .body("plan.assignments.size()", equalTo(0));
        // the closed month stays as it is
        given().get("/api/plans/" + closed).then().body("plan.status", equalTo("CLOSED"))
                .body("plan.assignments.find { it.personId == 'P0004' }.shiftId", equalTo("AN-T"));
        given().post("/api/plans/" + closed + "/reopen").then().statusCode(200);
    }

    private void cell(java.time.YearMonth month, String person, int day, String shift) {
        given().contentType(ContentType.JSON)
                .body("{\"personId\":\"" + person + "\",\"date\":\"" + month.atDay(day) + "\",\"shiftId\":\"" + shift + "\"}")
                .put("/api/plans/" + month + "/cells").then().statusCode(200);
    }

    @Test
    void brokenUploadsAnswerWithoutContent() {
        // not JSON at all, and a type error inside: the answer names the position, never the content
        given().contentType(ContentType.JSON).body("{\"format\": Muster").post("/api/import/dataset").then()
                .statusCode(400).body("code", equalTo("import.parse")).body("params.line", equalTo(1))
                .body(not(containsString("Muster")));
        given().contentType(ContentType.JSON)
                .body("{\"format\":\"dispofold/dataset\",\"version\":\"Muster\"}")
                .post("/api/import/dataset").then().statusCode(400).body(not(containsString("Muster")));
    }

    @Test
    void uploadedDatasetIsValidated() {
        given().contentType(ContentType.JSON).body("{\"format\":\"other\",\"version\":2}").post("/api/import/dataset")
                .then().statusCode(400).body("code", equalTo("import.invalid"))
                .body("errors.code", hasItem("import.format"));
        String dataset = "{\"format\":\"dispofold/dataset\",\"version\":2,\"source\":\"synthetic\","
                + "\"areas\":[{\"id\":\"A\",\"name\":\"A\",\"color\":\"#000000\"}],"
                + "\"shifts\":[{\"id\":\"S1\",\"areaId\":\"B\",\"code\":\"X\",\"name\":\"x\",\"start\":\"08:00\","
                + "\"end\":\"18:00\",\"category\":null,\"color\":null,\"unpopular\":false}],"
                + "\"people\":[{\"id\":\"P1\",\"firstName\":\"Erika\",\"lastName\":\"Muster\",\"shortName\":\"EM\","
                + "\"weeklyHours\":40,\"areaIds\":[\"A\",\"Z\"],\"hoursAccount\":0,\"compRestBalance\":0},"
                + "{\"id\":\"P1\",\"firstName\":\"Erika\",\"lastName\":\"Muster\",\"weeklyHours\":40,\"areaIds\":[]}]}";
        // a broken dataset is rejected as a whole with codes and ids, never names
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset").then().statusCode(400)
                .body("code", equalTo("import.invalid"))
                .body("errors.code", hasItem("import.unknownArea"))
                .body("errors.code", hasItem("import.duplicateId"))
                .body(not(containsString("Muster")));
        given().get("/api/dataset").then().body("people.size()", not(equalTo(1)));
    }
}
