package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import java.sql.Connection;
import java.sql.Statement;
import java.time.YearMonth;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Dataset;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** An import and a change of the master data store everything or nothing. */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class AtomicChangesTest {

    @Inject
    ObjectMapper mapper;

    @Inject
    Store store;

    @Inject
    DataSource dataSource;

    /** Makes every write to the table that breaks the condition fail inside its transaction. */
    void failWritesTo(String table, String condition) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("alter table " + table + " add constraint test_fail check (" + condition + ")");
        }
    }

    @AfterEach
    void dropFaults() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("alter table period drop constraint if exists test_fail");
            s.execute("alter table dataset drop constraint if exists test_fail");
        }
    }

    void importOf(Dataset d, int status) throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(d))
                .post("/api/import/dataset?replace=true").then().statusCode(status);
    }

    @Test
    void anImportFailingAfterTheMasterDataKeepsTheOldMasterData() throws Exception {
        YearMonth month = YearMonth.of(2039, 5);
        importOf(TestData.dataset(month.minusMonths(1)), 200);
        // writing the imported month fails, after the new master data (without P0006) were written
        failWritesTo("period", "ym <> '" + month + "' or doc not like '%\"typeCode\":\"U\"%'");
        Dataset d = TestData.dataset(month);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(new Dataset(d.format(), d.version(),
                d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(), d.absenceTypes(), d.people().subList(0, 5),
                d.restrictions(), d.history(), d.periods()))).post("/api/import/dataset?replace=true").then()
                .statusCode(not(equalTo(200)));
        given().get("/api/dataset").then().body("people.size()", equalTo(6));
        assertThat(store.period(month)).isEmpty();
    }

    @Test
    void aRemovalFailingAfterThePlanKeepsThePlan() throws Exception {
        YearMonth month = YearMonth.of(2039, 7);
        importOf(TestData.dataset(month), 200);
        given().contentType(ContentType.JSON)
                .body("{\"personId\":\"P0006\",\"date\":\"" + month.atDay(5) + "\",\"shiftId\":\"AN-T\"}")
                .put("/api/plans/" + month + "/cells").then().statusCode(200);
        // writing the master data without P0006 fails, after the plan without its cell was written
        failWritesTo("dataset", "doc like '%\"id\":\"P0006\"%'");
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        given().header("If-Match", String.valueOf(revision)).delete("/api/dataset/people/P0006?confirm=true").then()
                .statusCode(not(equalTo(200)));
        given().get("/api/plans/" + month).then()
                .body("plan.assignments.find { it.personId == 'P0006' && it.shiftId != null }.shiftId",
                        equalTo("AN-T"));
    }
}
