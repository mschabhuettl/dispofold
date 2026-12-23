package app.dispofold.security;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.api.TestData;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAssignment;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.http.Cookie;

/**
 * With the real solver: the hits of a plan by constraint are the hits of the person explanations, for planners and
 * (with the same constraints left out) for viewers.
 */
@QuarkusTest
class PlanHitsTest {

    static final YearMonth MONTH = YearMonth.of(2034, 3);

    @Inject
    ObjectMapper mapper;

    @Test
    void hitsOfThePlanAreThoseOfThePeople() throws Exception {
        Cookie planner = LoginTest.login("planer", "planpw");
        Cookie viewer = LoginTest.login("leser", "geheim");
        given().cookie(planner).contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(TestData.dataset(MONTH))).post("/api/import/dataset?replace=true")
                .then().statusCode(200);
        given().cookie(planner).contentType(ContentType.JSON).body("{\"seed\": 1, \"timeLimitSeconds\": 3}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(500)).until(() -> !given()
                .cookie(planner).get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
        // a duty on the absence day of P0001: a hit with the absence type, which viewers must not get
        given().cookie(planner).contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0001", MONTH.atDay(3), "AN-T", false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);

        Map<String, List<Map<String, Object>>> all = hits(planner, "");
        assertThat(all).containsKey("absence");
        // the planner sees constraints that viewers do not, so the viewer check below has something to catch
        assertThat(all.keySet()).anyMatch(ViewerFilter.HIDDEN_CONSTRAINTS::contains);
        same(all, personHits(planner));

        Map<String, List<Map<String, Object>>> visible = hits(viewer, "");
        assertThat(visible).isNotEmpty();
        assertThat(visible.keySet()).noneMatch(ViewerFilter.HIDDEN_CONSTRAINTS::contains);
        same(visible, personHits(viewer));
        ViewerFilterTest.clean(given().cookie(viewer).get("/api/plans/" + MONTH + "/hits").asString());

        // one constraint
        String id = visible.keySet().iterator().next();
        same(hits(planner, "?constraint=" + id), Map.of(id, all.get(id)));
        String hidden = all.keySet().stream().filter(ViewerFilter.HIDDEN_CONSTRAINTS::contains).findFirst()
                .orElseThrow();
        assertThat(hits(viewer, "?constraint=" + hidden)).isEmpty();
        assertThat(hits(planner, "?constraint=unknown")).isEmpty();

        // The problem list: the penalties among the hits, and overstaffing without a person; planners only.
        given().cookie(planner).contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0002", MONTH.atDay(5), "DR-N", false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        given().cookie(planner).contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0004", MONTH.atDay(5), "DR-N", false, true)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
        List<Map<String, Object>> problems = given().cookie(planner).get("/api/plans/" + MONTH + "/problems").then()
                .statusCode(200).extract().path("$");
        List<Map<String, Object>> penalties = new ArrayList<>();
        hits(planner, "").values().forEach(list -> list.stream()
                .filter(h -> ((Number) h.get("score")).longValue() < 0).forEach(penalties::add));
        assertThat(problems).filteredOn(p -> p.get("personId") != null)
                .containsExactlyInAnyOrderElementsOf(penalties);
        assertThat(problems).filteredOn(p -> p.get("personId") == null).isNotEmpty()
                .allSatisfy(p -> assertThat(p).containsEntry("constraintId", "overstaffing")
                        .containsEntry("level", "MEDIUM"));
        assertThat(problems).anyMatch(p -> "absence".equals(p.get("constraintId")));
        given().cookie(viewer).get("/api/plans/" + MONTH + "/problems").then().statusCode(403);

        // an order in both areas, preferred and strict: planners see what it costs, viewers nothing of it anywhere
        try {
            order(planner, "AN", "SOFT", List.of(List.of("P0002"), List.of("P0001")));
            order(planner, "DR", "HARD", List.of(List.of("P0006"), List.of("P0002", "P0004")));
            assertThat(hits(planner, "")).containsKeys("areaPriority", "areaPriorityFirst");
            List<String> paths = new ArrayList<>(List.of("/api/dataset", "/api/plans/" + MONTH + "/analysis",
                    "/api/plans/" + MONTH + "/hits", "/api/plans/" + MONTH + "/hits?constraint=areaPriority",
                    "/api/plans/" + MONTH + "/hits?constraint=areaPriorityFirst"));
            TestData.dataset(MONTH).people().forEach(p -> paths.add("/api/plans/" + MONTH + "/people/" + p.id()));
            for (String path : paths) {
                assertThat(given().cookie(viewer).get(path).then().statusCode(200).extract().asString()).as(path)
                        .doesNotContain("areaPriority").doesNotContain("priorityMode");
            }
        } finally {
            order(planner, "AN", "SOFT", List.of());
            order(planner, "DR", "SOFT", List.of());
        }
    }

    private static void order(Cookie planner, String area, String mode, List<List<String>> groups) {
        String revision = given().cookie(planner).get("/api/dataset").then().statusCode(200).extract()
                .path("revision").toString();
        given().cookie(planner).contentType(ContentType.JSON).header("If-Match", revision)
                .body(Map.of("mode", mode, "groups", groups)).put("/api/dataset/areas/" + area + "/priority").then()
                .statusCode(200);
    }

    private static Map<String, List<Map<String, Object>>> hits(Cookie who, String query) {
        return given().cookie(who).get("/api/plans/" + MONTH + "/hits" + query).then().statusCode(200).extract()
                .path("$");
    }

    /** The hits of every person explanation by constraint, each with its person id. */
    private static Map<String, List<Map<String, Object>>> personHits(Cookie who) {
        Map<String, List<Map<String, Object>>> union = new LinkedHashMap<>();
        for (Person p : TestData.dataset(MONTH).people()) {
            List<Map<String, Object>> hits = given().cookie(who).get("/api/plans/" + MONTH + "/people/" + p.id())
                    .then().statusCode(200).extract().path("hits");
            for (Map<String, Object> hit : hits) {
                Map<String, Object> withPerson = new LinkedHashMap<>(hit);
                withPerson.put("personId", p.id());
                union.computeIfAbsent((String) hit.get("constraintId"), k -> new ArrayList<>()).add(withPerson);
            }
        }
        return union;
    }

    private static void same(Map<String, List<Map<String, Object>>> actual,
            Map<String, List<Map<String, Object>>> expected) {
        assertThat(actual.keySet()).containsExactlyInAnyOrderElementsOf(expected.keySet());
        expected.forEach((id, hits) -> assertThat(actual.get(id)).as(id).containsExactlyInAnyOrderElementsOf(hits));
    }
}
