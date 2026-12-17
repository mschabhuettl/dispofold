package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.eclipse.microprofile.config.inject.ConfigProperty;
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

    @ConfigProperty(name = "dispofold.backup.auto-dir")
    Optional<Path> autoDir;

    @Test
    void restoresAndWritesTogetherFinish() throws Exception {
        given().post("/api/import/demo?replace=true").then().statusCode(org.hamcrest.Matchers.anyOf(
                org.hamcrest.Matchers.is(200), org.hamcrest.Matchers.is(409)));
        byte[] file = given().contentType(ContentType.JSON).body(Map.of("password", RestoreTest.PASSWORD))
                .post("/api/backup").then().statusCode(200).extract().asByteArray();
        long end = System.currentTimeMillis() + MILLIS;
        // the writers go on until a restore got through among them (a restore that finds the lock held is refused)
        AtomicBoolean restored = new AtomicBoolean();
        long last = end + 60_000;
        Set<String> answers = ConcurrentHashMap.newKeySet();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<?>> work = new ArrayList<>();
        for (String month : List.of("2027-01", "2027-02", "2027-03")) {
            work.add(pool.submit(() -> {
                String empty = "{\"absences\":[],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
                while (writing(end, last, restored)) {
                    Integer revision = given().get("/api/periods/" + month).then().extract().path("revision");
                    int status = given().contentType(ContentType.JSON).header("If-Match",
                            revision == null ? 0 : revision).body(empty).put("/api/periods/" + month).statusCode();
                    answers.add("period " + status);
                }
            }));
        }
        work.add(pool.submit(() -> {
            while (writing(end, last, restored)) {
                long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
                answers.add("master " + given().contentType(ContentType.JSON).header("If-Match", revision)
                        .body(Map.of("id", "AN", "name", "Notrufannahme", "color", "#0F766E"))
                        .put("/api/dataset/areas/AN").statusCode());
            }
        }));
        work.add(pool.submit(() -> {
            while (writing(end, last, restored)) {
                String rules = given().get("/api/rules").then().extract().asString();
                answers.add("rules " + given().contentType(ContentType.JSON).body(rules).put("/api/rules")
                        .statusCode());
            }
        }));
        work.add(pool.submit(() -> {
            while (writing(end, last, restored)) {
                int status = RestoreTest.restore(file, RestoreTest.PASSWORD).statusCode();
                answers.add("restore " + status);
                restored.compareAndSet(false, status == 200);
            }
        }));
        pool.shutdown();
        assertThat(pool.awaitTermination(MILLIS + 120_000, TimeUnit.MILLISECONDS)).as("no deadlock").isTrue();
        for (Future<?> f : work) {
            f.get();
        }
        assertThat(answers).allSatisfy(a -> assertThat(a).matches(".* (200|409|404)"));
        assertThat(answers).contains("restore 200");
        // leave the data as found, without the backups each restore kept of the data it replaced
        RestoreTest.restore(file, RestoreTest.PASSWORD).then().statusCode(200);
        if (autoDir.isPresent() && Files.isDirectory(autoDir.get())) {
            try (Stream<Path> kept = Files.list(autoDir.get())) {
                for (Path f : kept.toList()) {
                    Files.delete(f);
                }
            }
        }
    }

    static boolean writing(long end, long last, AtomicBoolean restored) {
        long now = System.currentTimeMillis();
        return now < end || (!restored.get() && now < last);
    }
}
