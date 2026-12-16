package app.dispofold.store;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;

import java.io.StringWriter;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.api.FakeFacadeProfile;
import app.dispofold.api.FakePlanningFacade;
import app.dispofold.api.TestData;
import app.dispofold.backup.BackupTables;
import app.dispofold.model.Dataset;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PlanStatus;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The longest value the store writes ({@link Store#MAX_VALUE}, lowered here through {@link Store#maxValue}): a longer
 * one is refused before anything of the write is stored, as 422 data.tooLarge, and whatever the store holds fits
 * into a backup.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class StoreLimitTest {

    static final YearMonth MONTH = YearMonth.of(2031, 5);

    @Inject
    Store store;

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @BeforeEach
    void data() throws Exception {
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
    }

    @AfterEach
    void limit() {
        Store.maxValue = Store.MAX_VALUE;
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
    }

    String text(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    /** The data set with the last name of its first person {@code length} characters long. */
    Dataset longName(Dataset d, int length) throws Exception {
        ObjectNode tree = mapper.valueToTree(d);
        ((ObjectNode) tree.path("people").get(0)).put("lastName", "x".repeat(length));
        return mapper.treeToValue(tree, Dataset.class);
    }

    @Test
    void theTwoValuesOfAnImportAreRefusedTogetherWhenTheSecondIsTooLong() throws Exception {
        Dataset d = store.dataset().orElseThrow();
        String doc = text("select doc from dataset where id = 1");
        String baseline = text("select baseline from dataset where id = 1");
        String revision = text("select revision from dataset where id = 1");
        Store.maxValue = doc.length() + 500;
        // the master data fit, the raw import (stored second) does not
        assertThatThrownBy(() -> store.saveImport(d, store.datasetState().ids(), longName(d, 2000), null, false))
                .isInstanceOf(Store.TooLargeException.class).satisfies(e -> {
                    Store.TooLargeException t = (Store.TooLargeException) e;
                    assertThat(t.table()).isEqualTo("dataset");
                    assertThat(t.length()).isGreaterThan(Store.maxValue);
                });
        assertThat(text("select doc from dataset where id = 1")).isEqualTo(doc);
        assertThat(text("select baseline from dataset where id = 1")).isEqualTo(baseline);
        assertThat(text("select revision from dataset where id = 1")).isEqualTo(revision);
    }

    @Test
    void aMonthAndItsPlanAreRefusedTogetherWhenThePlanIsTooLong() throws Exception {
        var period = store.period(MONTH).orElseThrow();
        String doc = text("select doc from period where ym = '" + MONTH + "'");
        String revision = text("select revision from period where ym = '" + MONTH + "'");
        List<PlanAssignment> cells = new ArrayList<>();
        for (int i = 0; i < 4000; i++) {
            cells.add(new PlanAssignment("P" + i, MONTH.atDay(1 + i % 28), "AN-T", false, false));
        }
        Plan plan = new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.SOLVED, "0hard/0medium/0soft", 1, Instant.now(), cells,
                null);
        assertThat(mapper.writeValueAsString(plan).length()).isGreaterThan(doc.length() + 1000);
        Store.maxValue = doc.length() + 1000;
        // the month is written first, the plan in the same transaction after it
        assertThatThrownBy(() -> store.savePeriod(period, null, plan, 0, 0))
                .isInstanceOf(Store.TooLargeException.class)
                .satisfies(e -> assertThat(((Store.TooLargeException) e).table()).isEqualTo("plan"));
        assertThat(text("select doc from period where ym = '" + MONTH + "'")).isEqualTo(doc);
        assertThat(text("select revision from period where ym = '" + MONTH + "'")).isEqualTo(revision);
    }

    @Test
    void aChangeThatWouldMakeAValueTooLongIsAnsweredWithItsCodeAndChangesNothing() throws Exception {
        JsonNode d = mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
        String doc = text("select doc from dataset where id = 1");
        Store.maxValue = doc.length() + 100;
        ObjectNode person = (ObjectNode) d.path("people").get(0);
        person.put("lastName", "x".repeat(1000));
        given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText()).body(person)
                .put("/api/dataset/people/" + person.path("id").asText()).then().statusCode(422)
                .body("code", equalTo("data.tooLarge")).body("params.table", equalTo("dataset"))
                .body("params.maxValue", is(Store.maxValue));
        assertThat(text("select doc from dataset where id = 1")).isEqualTo(doc);
    }

    @Test
    void whateverTheStoreHoldsFitsIntoABackup() throws Exception {
        // a value of exactly the limit in UTF-16 units, with characters beyond the BMP (two units each): stored, and
        // a backup with the same limit takes it; one unit more is refused by the store, one less by the backup
        int max = longest() + 1000;
        Store.maxValue = max;
        String emoji = new String(Character.toChars(0x1F600));
        String filler = emoji.repeat(100) + "\u20ac".repeat(100);
        String value = "{\"x\":\"" + filler + "x".repeat(max - 8 - filler.length()) + "\"}";
        assertThat(value.length()).isEqualTo(max);
        assertThatThrownBy(() -> store.saveLoadedCorrections(value + " ")).isInstanceOf(Store.TooLargeException.class);
        store.saveLoadedCorrections(value);
        try {
            assertThat(BackupTables.MAX_VALUE).isEqualTo(Store.MAX_VALUE);
            try (Connection c = dataSource.getConnection();
                    JsonGenerator g = mapper.createGenerator(new StringWriter())) {
                c.setAutoCommit(false);
                try {
                    BackupTables.dump(c, c.getSchema(), g, max);
                } finally {
                    c.rollback();
                }
            }
            try (Connection c = dataSource.getConnection();
                    JsonGenerator g = mapper.createGenerator(new StringWriter())) {
                c.setAutoCommit(false);
                try {
                    assertThatThrownBy(() -> BackupTables.dump(c, c.getSchema(), g, max - 1))
                            .isInstanceOf(java.io.IOException.class)
                            .hasMessageContaining(".doc ist mit " + max + " ");
                } finally {
                    c.rollback();
                }
            }
        } finally {
            store.clearLoadedCorrections();
        }
    }

    /** The longest value of all tables, as a backup writes them. */
    int longest() throws Exception {
        StringWriter out = new StringWriter();
        try (Connection c = dataSource.getConnection(); JsonGenerator g = mapper.createGenerator(out)) {
            c.setAutoCommit(false);
            try {
                BackupTables.dump(c, c.getSchema(), g);
            } finally {
                c.rollback();
            }
        }
        int[] longest = { 0 };
        mapper.readTree(out.toString()).path("tables").forEach(t -> t.path("rows").forEach(r -> r.forEach(v -> {
            if (v.isTextual()) {
                longest[0] = Math.max(longest[0], v.asText().length());
            }
        })));
        return longest[0];
    }

    boolean solving() {
        return given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving");
    }

    @Test
    void aRefusedPlanOfTheSolverEndsTheRunAndTheNextOneStarts() throws Exception {
        FakePlanningFacade.solveMillis = 3000;
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("delete from plan where ym = '" + MONTH + "'");
        }
        // the start stores the plan without cells (a few hundred characters); the run's, with a cell for each of six
        // people on every day, have more than 10 000: refused, and the run ends as failed with the plan as stored
        // (which fits), not as solved and not hanging
        Store.maxValue = 2000;
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("solving", is(false)).body("plan.status", equalTo("FAILED"));
        Store.maxValue = Store.MAX_VALUE;
        FakePlanningFacade.solveMillis = 100;
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("plan.status", equalTo("SOLVED"));
    }

    @Test
    void aFailedRunKeepsTheTimeOfThePlanSoThatAPlanAtTheLimitDoesNotGrow() throws Exception {
        given().post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        // filling gaps keeps the stored plan as the start until the end; this run fails at its end
        FakePlanningFacade.fail = true;
        FakePlanningFacade.solveMillis = 3000;
        given().contentType(ContentType.JSON).body("{\"gapsOnly\":true}").post("/api/plans/" + MONTH + "/solve")
                .then().statusCode(202);
        // the stored start at a whole second, and exactly at the limit
        String doc = text("select doc from plan where ym = '" + MONTH + "'");
        String atSecond = doc.replaceFirst("\"updated\":\"[^\"]+\"", "\"updated\":\"2031-05-01T00:00:00Z\"");
        assertThat(atSecond).isNotEqualTo(doc).contains("\"status\":\"SOLVING\"");
        try (Connection c = dataSource.getConnection();
                java.sql.PreparedStatement ps = c.prepareStatement("update plan set doc = ? where ym = ?")) {
            ps.setString(1, atSecond);
            ps.setString(2, MONTH.toString());
            assertThat(ps.executeUpdate()).isEqualTo(1);
        }
        Store.maxValue = atSecond.length();
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        given().get("/api/plans/" + MONTH).then().body("solving", is(false)).body("plan.status", equalTo("FAILED"))
                .body("plan.updated", equalTo("2031-05-01T00:00:00Z"));
    }
}
