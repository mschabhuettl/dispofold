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
    void theDemoDataNeverReplaceRealData() throws Exception {
        // real data: any source other than the demo data's; the demo import would drop their plans and inputs
        java.time.YearMonth month = java.time.YearMonth.of(2052, 7);
        com.fasterxml.jackson.databind.node.ObjectNode real = mapper.valueToTree(TestData.dataset(month));
        real.put("source", "Beispielquelle");
        int people = real.get("people").size();
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(real))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        try {
            for (String query : List.of("", "?replace=true")) {
                given().post("/api/import/demo" + query).then().statusCode(409)
                        .body("code", equalTo("import.demoRealData"));
            }
            given().get("/api/dataset").then().body("people.size()", equalTo(people));
        } finally {
            // the other tests start from data the demo import may replace
            given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(month)))
                    .post("/api/import/dataset?replace=true").then().statusCode(200);
        }
        given().post("/api/import/demo?replace=true").then().statusCode(200).body("people", equalTo(150));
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

    @jakarta.inject.Inject
    javax.sql.DataSource dataSource;

    @jakarta.inject.Inject
    app.dispofold.store.Store store;

    @Test
    void usualLengthsSetInDispofoldSurviveEveryImportAsLongAsThePersonStays() throws Exception {
        // a clean store: a month closed by another test would keep a person the file leaves out
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            for (String table : List.of("period", "plan", "history", "dataset")) {
                s.executeUpdate("delete from " + table);
            }
        }
        // no source delivers them: no import may drop them, with or without keeping the changes
        String dataset = mapper.writeValueAsString(TestData.dataset(java.time.YearMonth.of(2033, 12)));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        setUsualLengths("P0002", List.of(12));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?keep=true").then()
                .statusCode(200).body("notes.findAll { it.code == 'corrections.master' }.size()", equalTo(0));
        given().get("/api/dataset").then().body("people.find { it.id == 'P0002' }.usualLengths", equalTo(List.of(12)))
                .body("people.find { it.id == 'P0001' }.usualLengths", equalTo(null));
        // "Trotzdem übernehmen": the changes since the import are replaced, the usual lengths stay
        setUsualLengths("P0002", List.of(10, 12));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("people.find { it.id == 'P0002' }.usualLengths",
                equalTo(List.of(10, 12)));
        // they are part of what was taken over: the next import has nothing to ask
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset").then().statusCode(200);
        given().get("/api/dataset").then().body("people.find { it.id == 'P0002' }.usualLengths",
                equalTo(List.of(10, 12)));
        // a dataset with its own value: that one
        com.fasterxml.jackson.databind.node.ObjectNode own = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(dataset);
        for (com.fasterxml.jackson.databind.JsonNode person : own.path("people")) {
            if (person.path("id").asText().equals("P0002")) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) person).putArray("usualLengths").add(8);
            }
        }
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(own))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().get("/api/dataset").then().body("people.find { it.id == 'P0002' }.usualLengths", equalTo(List.of(8)));
        // a person the import leaves out is gone, and so are her usual lengths when she comes back
        com.fasterxml.jackson.databind.node.ObjectNode without = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(dataset);
        removePerson(without, "P0002");
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(without))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("people.find { it.id == 'P0002' }.usualLengths", equalTo(null));
    }

    @Test
    void usualLengthsAreLengthClassesByTheirLowerBound() throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode d = mapper.valueToTree(TestData.dataset(
                java.time.YearMonth.of(2034, 1)));
        ((com.fasterxml.jackson.databind.node.ObjectNode) d.path("people").get(0)).putArray("usualLengths").add(9);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(d))
                .post("/api/import/dataset?replace=true").then().statusCode(400)
                .body("errors.code", hasItem("import.usualLengths"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) d.path("people").get(0)).putArray("usualLengths").add(12)
                .add(12);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(d))
                .post("/api/import/dataset?replace=true").then().statusCode(400)
                .body("errors.code", hasItem("import.usualLengths"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) d.path("people").get(0)).putArray("usualLengths").add(0).add(8)
                .add(10).add(12);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(d))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        // a missing value: rejected, not a failure of the server
        ((com.fasterxml.jackson.databind.node.ObjectNode) d.path("people").get(0)).putArray("usualLengths").add(12)
                .addNull();
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(d))
                .post("/api/import/dataset?replace=true").then().statusCode(400)
                .body("errors.code", hasItem("import.usualLengths"));
        // later imports of other tests would keep them
        setUsualLengths(d.path("people").get(0).path("id").asText(), List.of());
    }

    @Test
    void aPersonSavedWithoutUsualLengthsKeepsThemAndAnEmptySetClearsThem() throws Exception {
        String dataset = mapper.writeValueAsString(TestData.dataset(java.time.YearMonth.of(2034, 2)));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        setUsualLengths("P0003", List.of(12));
        com.fasterxml.jackson.databind.JsonNode d = mapper.readTree(given().get("/api/dataset").then().statusCode(200)
                .extract().asString());
        for (com.fasterxml.jackson.databind.JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals("P0003")) {
                com.fasterxml.jackson.databind.node.ObjectNode body = ((com.fasterxml.jackson.databind.node.ObjectNode) p)
                        .deepCopy();
                body.remove("usualLengths");
                body.put("weeklyHours", 30.0);
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(body)
                        .put("/api/dataset/people/P0003").then().statusCode(200);
            }
        }
        given().get("/api/dataset").then().body("people.find { it.id == 'P0003' }.usualLengths", equalTo(List.of(12)))
                .body("people.find { it.id == 'P0003' }.weeklyHours", equalTo(30.0f));
        setUsualLengths("P0003", List.of());
    }

    /** Sets the person's usual lengths in Dispofold, as the person page does (empty: from the history again). */
    private void setUsualLengths(String id, List<Integer> lengths) throws Exception {
        com.fasterxml.jackson.databind.JsonNode d = mapper.readTree(given().get("/api/dataset").then().statusCode(200)
                .extract().asString());
        for (com.fasterxml.jackson.databind.JsonNode p : d.path("people")) {
            if (p.path("id").asText().equals(id)) {
                ((com.fasterxml.jackson.databind.node.ObjectNode) p).set("usualLengths", mapper.valueToTree(lengths));
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(p)
                        .put("/api/dataset/people/" + id).then().statusCode(200);
            }
        }
        given().get("/api/dataset").then().body("people.find { it.id == '" + id + "' }.usualLengths",
                equalTo(lengths.isEmpty() ? null : lengths));
    }

    /** The dataset without the person and everything of hers (restrictions, history, absences, wishes). */
    private static void removePerson(com.fasterxml.jackson.databind.JsonNode node, String id) {
        if (node.isArray()) {
            java.util.Iterator<com.fasterxml.jackson.databind.JsonNode> it = node.elements();
            while (it.hasNext()) {
                com.fasterxml.jackson.databind.JsonNode e = it.next();
                if (id.equals(e.path("personId").asText(null)) || (e.has("firstName") && id.equals(e.path("id")
                        .asText()))) {
                    it.remove();
                } else {
                    removePerson(e, id);
                }
            }
        } else if (node.isObject()) {
            node.elements().forEachRemaining(e -> removePerson(e, id));
        }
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
    void aTypeChangedOnlyInWhatAnImportKeepsIsNoNote() throws Exception {
        String dataset = mapper.writeValueAsString(TestData.dataset(java.time.YearMonth.of(2033, 11)));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String vacation = "{\"code\":\"U\",\"name\":\"Urlaub\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":false,\"color\":\"#A3C585\",\"wholeDay\":false,\"credit\":\"PLANNED_DUTY\"}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(vacation)
                .put("/api/dataset/absenceTypes/U").then().statusCode(200);
        revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String rest = "{\"code\":\"ER\",\"name\":\"Ersatzruhetag\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":true,\"color\":\"#8FD3C7\"}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(rest)
                .put("/api/dataset/absenceTypes/ER").then().statusCode(200);
        // the import keeps the whole day setting and the credit of U, not the new name of ER
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?keep=true").then()
                .statusCode(200)
                .body("notes.findAll { it.code == 'corrections.master' }.params.key", equalTo(List.of("ER")));
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.wholeDay", equalTo(false))
                .body("absenceTypes.find { it.code == 'U' }.credit", equalTo("PLANNED_DUTY"));
    }

    @Test
    void theWholeDaySettingOfATypeSetInDispofoldSurvivesAnImportWithoutOne() throws Exception {
        String dataset = mapper.writeValueAsString(TestData.dataset(java.time.YearMonth.of(2033, 10)));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String vacation = "{\"code\":\"U\",\"name\":\"Urlaub\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":false,\"color\":\"#A3C585\",\"wholeDay\":false}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(vacation)
                .put("/api/dataset/absenceTypes/U").then().statusCode(200);
        // carrying the changes over, and replacing them
        for (String mode : List.of("keep", "replace")) {
            given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?" + mode + "=true").then()
                    .statusCode(200);
            given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.wholeDay", equalTo(false))
                    .body("absenceTypes.find { it.code == 'ER' }.wholeDay", equalTo(null));
        }
        // a setting in the import wins
        String withSetting = dataset.replace("\"code\":\"U\",", "\"code\":\"U\",\"wholeDay\":true,");
        org.assertj.core.api.Assertions.assertThat(withSetting).isNotEqualTo(dataset);
        given().contentType(ContentType.JSON).body(withSetting).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.wholeDay", equalTo(true));
    }

    @Test
    void aPersonLeavingAfterAClosedMonthStaysExcludedAndComesBackOnce() throws Exception {
        java.time.YearMonth closed = java.time.YearMonth.of(2037, 6);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(closed)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + closed + "/solve").then()
                .statusCode(202);
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).until(() -> !given()
                .get("/api/plans/" + closed).then().extract().jsonPath().getBoolean("solving"));
        cell(closed, "P0006", 5, "AN-T");
        given().post("/api/plans/" + closed + "/finalize").then().statusCode(200);
        try {
            // the next import from the source no longer has P0006 (left after the closed month)
            app.dispofold.model.Dataset next = TestData.dataset(closed.plusMonths(1));
            app.dispofold.model.Dataset without = new app.dispofold.model.Dataset(next.format(), next.version(),
                    next.source(), next.areas(), next.shifts(), next.demand(), next.holidays(), next.absenceTypes(),
                    next.people().stream().filter(p -> !p.id().equals("P0006")).toList(), next.restrictions(),
                    next.history(), next.periods());
            io.restassured.path.json.JsonPath summary = given().contentType(ContentType.JSON)
                    .body(mapper.writeValueAsString(without)).post("/api/import/dataset?replace=true").then()
                    .statusCode(200).extract().jsonPath();
            // the closed month keeps the person: excluded from the month after it, so plans and exports still have it
            given().get("/api/dataset").then().body("people.size()", equalTo(6))
                    .body("people.find { it.id == 'P0006' }.excludedFrom",
                            equalTo(closed.plusMonths(1).atDay(1).toString()));
            // the closed month's analysis still counts the person's duty
            given().get("/api/plans/" + closed + "/analysis").then().statusCode(200)
                    .body("people.find { it.personId == 'P0006' }.plannedHours", org.hamcrest.Matchers.greaterThan(0f));
            // and the summary names it
            org.assertj.core.api.Assertions.assertThat(summary.getList(
                    "warnings.findAll { it.code == 'import.keptForClosedMonth' }.params.personId"))
                    .containsExactly("P0006");
            // a later import with the person again has the person once, no longer excluded
            given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(closed.plusMonths(2))))
                    .post("/api/import/dataset?replace=true").then().statusCode(200);
            given().get("/api/dataset").then().body("people.findAll { it.id == 'P0006' }.size()", equalTo(1))
                    .body("people.find { it.id == 'P0006' }.excludedFrom", equalTo(null));
        } finally {
            given().post("/api/plans/" + closed + "/reopen").then().statusCode(200);
        }
    }

    @Test
    void aPersonKeptForAClosedMonthLosesThePreviousDutiesAfterTheExclusion() throws Exception {
        java.time.YearMonth closed = java.time.YearMonth.of(2045, 6);
        java.time.YearMonth open = closed.plusMonths(2);
        reimport(TestData.dataset(closed));
        cell(closed, "P0006", 5, "AN-T");
        given().post("/api/plans/" + closed + "/finalize").then().statusCode(200);
        try {
            // the inputs of a later month name a duty of P0006 on the day before it
            given().contentType(ContentType.JSON).header("If-Match", "0").body("{\"absences\":[],\"wishes\":[],"
                    + "\"fixed\":[],\"previousDuties\":[{\"personId\":\"P0006\",\"date\":\""
                    + open.minusMonths(1).atEndOfMonth() + "\",\"shiftId\":\"AN-T\"},{\"personId\":\"P0001\","
                    + "\"date\":\"" + open.minusMonths(1).atEndOfMonth() + "\",\"shiftId\":\"AN-T\"}]}")
                    .put("/api/periods/" + open).then().statusCode(200);
            app.dispofold.model.Dataset d = TestData.dataset(open.plusMonths(1));
            reimport(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(),
                    d.demand(), d.holidays(), d.absenceTypes(), d.people().subList(0, 5), d.restrictions(),
                    d.history(), d.periods()));
            // P0006 is excluded from the month after the closed one: its duty after that leaves the inputs
            given().get("/api/periods/" + open).then().body("previousDuties.personId", equalTo(List.of("P0001")));
        } finally {
            given().post("/api/plans/" + closed + "/reopen").then().statusCode(200);
        }
    }

    @Test
    void previousDutiesOfAShiftNoLongerThereAreShown() throws Exception {
        java.time.YearMonth month = java.time.YearMonth.of(2038, 3);
        java.time.YearMonth previous = month.minusMonths(1);
        app.dispofold.model.Dataset d = TestData.dataset(month);
        reimport(d);
        cell(previous, "P0002", previous.lengthOfMonth(), "DR-N");
        given().post("/api/plans/" + previous + "/finalize").then().statusCode(200);
        try {
            // the shift leaves the source; the closed previous month keeps its duty
            reimport(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                    d.shifts().stream().filter(s -> !s.id().equals("DR-N")).toList(), d.demand(), d.holidays(),
                    d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods()));
            // it rests from then on, so the rest at the month start is still checked against it
            given().get("/api/plans/" + month).then().statusCode(200).body("previousUnknownShifts", equalTo(0));
            // an import of an older version left the master data without it: the state says it cannot be checked
            app.dispofold.model.Dataset now = store.dataset().orElseThrow();
            store.saveDataset(now.withShifts(now.shifts().stream().filter(s -> !s.id().equals("DR-N")).toList()),
                    store.datasetState().ids(), true);
            given().get("/api/plans/" + month).then().statusCode(200).body("previousUnknownShifts", equalTo(1));
        } finally {
            given().post("/api/plans/" + previous + "/reopen").then().statusCode(200);
        }
    }

    @Test
    void anImportIsRefusedWhileAnyMonthIsBeingPlanned() throws Exception {
        java.time.YearMonth planned = java.time.YearMonth.of(2034, 5);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(planned)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        FakePlanningFacade.solveMillis = 3000;
        try {
            given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + planned + "/solve").then()
                    .statusCode(202);
            // a dataset of another month: the run would store its plan on the master data before the import
            given().contentType(ContentType.JSON)
                    .body(mapper.writeValueAsString(TestData.dataset(planned.plusMonths(2))))
                    .post("/api/import/dataset?replace=true").then().statusCode(409)
                    .body("code", equalTo("import.solving")).body("params.month", equalTo(planned.toString()));
        } finally {
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(15)).until(() -> !given()
                    .get("/api/plans/" + planned).then().extract().jsonPath().getBoolean("solving"));
            FakePlanningFacade.solveMillis = 100;
        }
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
        // a plan left without any cell is empty
        given().get("/api/plans/" + gone).then().statusCode(200).body("plan.assignments.size()", equalTo(0));
        // the closed month stays as it is
        given().get("/api/plans/" + closed).then().body("plan.status", equalTo("CLOSED"))
                .body("plan.assignments.find { it.personId == 'P0004' }.shiftId", equalTo("AN-T"));
        given().post("/api/plans/" + closed + "/reopen").then().statusCode(200);
    }

    @Test
    void reimportIntoAnOpenMonthKeepsTheDutiesOfPeopleAndShiftsStillThere() throws Exception {
        java.time.YearMonth month = java.time.YearMonth.of(2041, 6);
        java.time.YearMonth inputs = java.time.YearMonth.of(2041, 8);
        app.dispofold.model.Dataset d = TestData.dataset(month);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(d))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        cell(month, "P0001", 7, "AN-T");
        cell(month, "P0002", 5, "DR-T");
        cell(month, "P0002", 9, "AN-T");
        cell(month, "P0005", 6, "AN-T");
        // the inputs of a month the file does not bring
        given().contentType(ContentType.JSON).header("If-Match", "0").body("{\"absences\":["
                + "{\"personId\":\"P0006\",\"date\":\"2041-08-03\",\"typeCode\":\"U\"},"
                + "{\"personId\":\"P0001\",\"date\":\"2041-08-04\",\"typeCode\":\"U\"}],"
                + "\"wishes\":[{\"personId\":\"P0006\",\"date\":\"2041-08-05\",\"kind\":\"OFF\"},"
                + "{\"personId\":\"P0002\",\"date\":\"2041-08-06\",\"kind\":\"SHIFT\",\"shiftId\":\"DR-T\"}],"
                + "\"fixed\":[{\"personId\":\"P0002\",\"date\":\"2041-08-07\",\"shiftId\":\"DR-T\"},"
                + "{\"personId\":\"P0004\",\"date\":\"2041-08-08\",\"shiftId\":\"AN-T\"}],\"previousDuties\":[]}")
                .put("/api/periods/" + inputs).then().statusCode(200);

        // nothing gone: the same file again keeps every duty (the Vorgabe of P0003 stays an input: the plan came
        // after the first import, and an unchanged Vorgabe is not written into it again)
        reimport(d);
        assertDuties(month, "P0001/7/AN-T", "P0002/5/DR-T", "P0002/9/AN-T", "P0005/6/AN-T");
        given().get("/api/periods/" + inputs).then().body("absences.size()", equalTo(2)).body("wishes.size()", equalTo(2))
                .body("fixed.size()", equalTo(2));

        // a shift gone: only its duties go, also from the inputs of the other month
        app.dispofold.model.Dataset noShift = new app.dispofold.model.Dataset(d.format(), d.version(), d.source(),
                d.areas(), d.shifts().stream().filter(s -> !s.id().equals("DR-T")).toList(), d.demand(), d.holidays(),
                d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
        reimport(noShift);
        assertDuties(month, "P0001/7/AN-T", "P0002/9/AN-T", "P0005/6/AN-T");
        given().get("/api/periods/" + inputs).then().body("absences.size()", equalTo(2))
                .body("wishes.personId", equalTo(List.of("P0006"))).body("fixed.personId", equalTo(List.of("P0004")));

        // people gone: only their duties and inputs go, the others keep theirs
        app.dispofold.model.Dataset noPeople = new app.dispofold.model.Dataset(d.format(), d.version(), d.source(),
                d.areas(), noShift.shifts(), d.demand(), d.holidays(), d.absenceTypes(), d.people().subList(0, 4),
                d.restrictions(), d.history(), d.periods());
        reimport(noPeople);
        assertDuties(month, "P0001/7/AN-T", "P0002/9/AN-T");
        given().get("/api/periods/" + inputs).then().body("absences.personId", equalTo(List.of("P0001")))
                .body("wishes.size()", equalTo(0)).body("fixed.personId", equalTo(List.of("P0004")));
    }

    private void reimport(app.dispofold.model.Dataset d) throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(d))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
    }

    /** The duties of the plan as person/day/shift, and its stored score is the one the plan has with the new data. */
    private void assertDuties(java.time.YearMonth month, String... duties) {
        io.restassured.path.json.JsonPath plan = given().get("/api/plans/" + month).then().statusCode(200).extract()
                .jsonPath();
        List<String> found = plan.<java.util.Map<String, Object>>getList("plan.assignments").stream()
                .filter(a -> a.get("shiftId") != null)
                .map(a -> a.get("personId") + "/" + java.time.LocalDate.parse((String) a.get("date")).getDayOfMonth()
                        + "/" + a.get("shiftId"))
                .sorted().toList();
        org.assertj.core.api.Assertions.assertThat(found).containsExactly(duties);
        given().get("/api/plans/" + month + "/analysis").then().statusCode(200)
                .body("score", equalTo(plan.getString("plan.score")));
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

    @Test
    void aNoSetForCompensatoryRestByHandIsStoredAndSurvivesTheNextImport() throws Exception {
        String dataset = mapper.writeValueAsString(TestData.dataset(java.time.YearMonth.of(2033, 11)));
        given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?replace=true").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'ER' }.wholeDay", equalTo(null));
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        String rest = "{\"code\":\"ER\",\"name\":\"Ersatzruhe\",\"reducesTarget\":true,\"chargesAccount\":false,"
                + "\"compensatoryRest\":true,\"color\":\"#8FD3C7\",\"wholeDay\":false}";
        given().contentType(ContentType.JSON).header("If-Match", revision).body(rest)
                .put("/api/dataset/absenceTypes/ER").then().statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'ER' }.wholeDay", equalTo(false));
        for (String mode : List.of("keep", "replace")) {
            given().contentType(ContentType.JSON).body(dataset).post("/api/import/dataset?" + mode + "=true").then()
                    .statusCode(200);
            given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'ER' }.wholeDay", equalTo(false));
        }
        // back to the type without a setting, which later imports in this database keep
        revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        given().contentType(ContentType.JSON).header("If-Match", revision).body(rest.replace(",\"wholeDay\":false", ""))
                .put("/api/dataset/absenceTypes/ER").then().statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'ER' }.wholeDay", equalTo(null));
    }
}
