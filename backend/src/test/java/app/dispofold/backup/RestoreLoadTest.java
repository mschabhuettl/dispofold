package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

import app.dispofold.api.FakeFacadeProfile;

/**
 * Restores while months (their own lock each), master data (the master data lock) and rules are saved at the same
 * time: nothing waits for ever, and every answer is a result or a refusal, never an error.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class RestoreLoadTest {

    static final long MILLIS = 6000;

    @Test
    void restoresAndWritesTogetherFinish() throws Exception {
        given().post("/api/import/demo?replace=true").then().statusCode(org.hamcrest.Matchers.anyOf(
                org.hamcrest.Matchers.is(200), org.hamcrest.Matchers.is(409)));
        byte[] file = given().contentType(ContentType.JSON).body(Map.of("password", RestoreTest.PASSWORD))
                .post("/api/backup").then().statusCode(200).extract().asByteArray();
        long end = System.currentTimeMillis() + MILLIS;
        Set<String> answers = ConcurrentHashMap.newKeySet();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<?>> work = new ArrayList<>();
        for (String month : List.of("2027-01", "2027-02", "2027-03")) {
            work.add(pool.submit(() -> {
                String empty = "{\"absences\":[],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
                while (System.currentTimeMillis() < end) {
                    Integer revision = given().get("/api/periods/" + month).then().extract().path("revision");
                    int status = given().contentType(ContentType.JSON).header("If-Match",
                            revision == null ? 0 : revision).body(empty).put("/api/periods/" + month).statusCode();
                    answers.add("period " + status);
                }
            }));
        }
        work.add(pool.submit(() -> {
            while (System.currentTimeMillis() < end) {
                long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
                answers.add("master " + given().contentType(ContentType.JSON).header("If-Match", revision)
                        .body(Map.of("id", "AN", "name", "Notrufannahme", "color", "#0F766E"))
                        .put("/api/dataset/areas/AN").statusCode());
            }
        }));
        work.add(pool.submit(() -> {
            while (System.currentTimeMillis() < end) {
                String rules = given().get("/api/rules").then().extract().asString();
                answers.add("rules " + given().contentType(ContentType.JSON).body(rules).put("/api/rules")
                        .statusCode());
            }
        }));
        work.add(pool.submit(() -> {
            while (System.currentTimeMillis() < end) {
                answers.add("restore " + RestoreTest.restore(file, RestoreTest.PASSWORD).statusCode());
            }
        }));
        pool.shutdown();
        assertThat(pool.awaitTermination(MILLIS + 60_000, TimeUnit.MILLISECONDS)).as("no deadlock").isTrue();
        for (Future<?> f : work) {
            f.get();
        }
        assertThat(answers).allSatisfy(a -> assertThat(a).matches(".* (200|409|404)"));
        assertThat(answers).contains("restore 200");
        // leave the data as found
        RestoreTest.restore(file, RestoreTest.PASSWORD).then().statusCode(200);
    }
}
