package app.dispofold.plugins.sp5;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The maximum at the minimum in an area whose demand was changed by hand: a take-over without keeping the changes
 * brings the area's demand from Dispofold back as a correction, and its windows with minimum 0 stay without a maximum.
 * Folder and mapping of {@link Sp5NewAreaRunTest}; Disposition (B) has only windows with minimum 0 there.
 */
@QuarkusTest
@TestProfile(Sp5Profile.class)
@TestSecurity(user = "planer", roles = "planner")
class Sp5MaxAtMinimumByHandTest {

    static final String MONTH = "{\"month\":\"2027-01\",\"to\":null}";

    @Inject
    Store store;

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @BeforeAll
    static void folder() throws Exception {
        Files.createDirectories(Sp5NewAreaRunTest.FOLDER);
        app.dispofold.plugins.sp5.port.Sp5NewAreaTest.folder(Sp5NewAreaRunTest.FOLDER);
    }

    @Test
    void aWindowSetByHandKeepsTheOtherWindowsWithMinimumZeroWithoutAMaximum() throws Exception {
        Sp5NewAreaRunTest.prepare(dataSource, store, mapper);
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then()
                .statusCode(200).extract().asString());
        ((ObjectNode) s.get("options")).put("newAreaMonths", 0).put("demandMin", "whole").put("demandMax", "min");
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        takeOver();
        List<JsonNode> fresh = rules("DR");
        assertThat(fresh).hasSizeGreaterThan(1)
                .allSatisfy(r -> assertThat(r.path("min").asInt() == 0 && !r.hasNonNull("max")).as(r.toString())
                        .isTrue());
        // a planner sets the first of them to at least one, as the help on "fell to 0" suggests
        JsonNode all = dataset().path("demand");
        int index = 0;
        while (!all.get(index).path("areaId").asText().equals("DR")) {
            index++;
        }
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(((ObjectNode) all.get(index).deepCopy()).put("min", 1)).put("/api/dataset/demand/" + index)
                .then().statusCode(200);
        // a take-over without keeping the changes: the area's demand comes back as a correction
        takeOver();
        List<JsonNode> after = rules("DR");
        assertThat(after).hasSameSizeAs(fresh);
        assertThat(after).filteredOn(r -> r.path("min").asInt() > 0).singleElement()
                .satisfies(r -> assertThat(r.path("min").asInt()).isEqualTo(1));
        assertThat(after).filteredOn(r -> r.path("min").asInt() == 0).hasSize(fresh.size() - 1)
                .allSatisfy(r -> assertThat(r.hasNonNull("max")).as(r.toString()).isFalse());
    }

    void takeOver() throws Exception {
        JsonNode run = mapper.readTree(given().contentType(ContentType.JSON).body(MONTH).post("/api/plugins/sp5/lauf")
                .then().statusCode(200).extract().asString());
        given().contentType(ContentType.JSON).body(Sp5DemandFromSourceTest.importing(run))
                .post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
    }

    JsonNode dataset() throws Exception {
        return mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
    }

    long revision() {
        return given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
    }

    List<JsonNode> rules(String area) throws Exception {
        List<JsonNode> rules = new ArrayList<>();
        dataset().path("demand").forEach(r -> {
            if (r.path("areaId").asText().equals(area)) {
                rules.add(r);
            }
        });
        return rules;
    }
}
