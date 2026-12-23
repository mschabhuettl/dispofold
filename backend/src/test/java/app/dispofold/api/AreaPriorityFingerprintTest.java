package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Rules;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The input fingerprint that says whether a plan is out of date: the order of an area counts as soon as there is one,
 * and without any order nothing of it does (the fingerprint of before the order existed: DecemberGoldenTest).
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class AreaPriorityFingerprintTest {

    static final YearMonth MONTH = YearMonth.of(2066, 4);

    @Inject
    ObjectMapper mapper;

    @Inject
    Store store;

    @Inject
    PlanService plans;

    private void order(String mode, List<List<String>> groups) {
        String revision = given().get("/api/dataset").then().statusCode(200).extract().path("revision").toString();
        given().contentType(ContentType.JSON).header("If-Match", revision).body(Map.of("mode", mode, "groups", groups))
                .put("/api/dataset/areas/AN/priority").then().statusCode(200);
    }

    /** Test classes share one database, and an import keeps an order: nothing of it stays, also after a failure. */
    @AfterEach
    void noOrder() {
        order("SOFT", List.of());
        store.saveRules(Rules.defaults());
    }

    @Test
    void onlyAnOrderChangesTheFingerprintAndItsWeightCountsOnlyWithOne() throws Exception {
        ClosedMonths.reopenAll(store);
        store.saveRules(Rules.defaults());
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        order("SOFT", List.of());
        String without = plans.inputHash(MONTH);
        // the rules page saves every weight: without an order this one changes nothing
        store.saveRules(Rules.defaults().withWeights(Map.of("areaPriority", 11L)));
        assertThat(plans.inputHash(MONTH)).as("weight without an order").isEqualTo(without);
        store.saveRules(Rules.defaults());
        // a mode alone orders nobody
        order("HARD", List.of());
        assertThat(plans.inputHash(MONTH)).as("mode without an order").isEqualTo(without);

        order("SOFT", List.of(List.of("P0002"), List.of("P0004")));
        String soft = plans.inputHash(MONTH);
        assertThat(soft).isNotEqualTo(without);
        store.saveRules(Rules.defaults().withWeights(Map.of("areaPriority", 11L)));
        assertThat(plans.inputHash(MONTH)).as("weight with an order").isNotEqualTo(soft);
        store.saveRules(Rules.defaults());
        order("HARD", List.of(List.of("P0002"), List.of("P0004")));
        assertThat(plans.inputHash(MONTH)).as("mode").isNotEqualTo(soft);
        order("SOFT", List.of(List.of("P0004"), List.of("P0002")));
        assertThat(plans.inputHash(MONTH)).as("order").isNotEqualTo(soft);

        // taken back: as if there had never been one
        order("SOFT", List.of());
        assertThat(plans.inputHash(MONTH)).isEqualTo(without);
    }
}
