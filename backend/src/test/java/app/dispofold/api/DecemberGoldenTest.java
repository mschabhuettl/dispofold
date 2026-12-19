package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Dataset;
import app.dispofold.model.Holiday;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.Rules;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * A December with duties on and around the 24th and the 31st shows the same target, analysis, export and fingerprint
 * as version 0.56.0. The expected files in tests/fixtures/synthetic were written by this test on v0.56.0 (system
 * property golden.write = a folder); they are not computed by the code under test. Key figures added after 0.56.0
 * (see {@link #since0560}) are taken out of the answers before they are compared. Only the fingerprint is the one of
 * 0.59.0: the version of how the rules count went from 1 to 2 there (a usual length needs a share of the duties), which
 * makes every planned month stale once, as intended; and the default weight of personLengths was halved there (a length
 * not worked costs twice the weight), which the fingerprint covers as every weight that applies. It is the fingerprint
 * of 0.56.0 with that version and that weight. In the analysis the weight of personLengths is the one of 0.59.0 for the
 * same reason; the rule has no match in this December.
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class DecemberGoldenTest {

    static final YearMonth MONTH = YearMonth.of(2064, 12);
    static final Path EXPECTED = Path.of("..", "tests", "fixtures", "synthetic", "golden-december-0.56.0");

    @Inject
    ObjectMapper mapper;

    @Inject
    Store store;

    @Inject
    PlanService plans;

    @Test
    void aDecemberIsAsIn0560() throws Exception {
        // 0.56.0 wrote the files without a closed month: the closing entries of another test's month would count
        ClosedMonths.reopenAll(store);
        // the test checks that the setting for 24 and 31 December, off, changes nothing, not the other defaults: the
        // weekly rest of 36 h is set explicitly, as the 0.56.0 default (written as JSON, so that 0.56.0 runs it too)
        store.saveRules(mapper.readValue(mapper.writeValueAsString(Rules.defaults())
                .replaceFirst("\"minWeeklyRestHours\":[0-9.]+", "\"minWeeklyRestHours\":36.0"), Rules.class));
        Dataset d = TestData.withVacationProtectingTheWholeDay(TestData.dataset(MONTH));
        Period p = d.periods().get(0);
        List<Absence> absences = new ArrayList<>(p.absences());
        absences.add(new Absence("P0005", MONTH.atDay(24), "U"));
        absences.add(new Absence("P0003", MONTH.atDay(31), "U"));
        Period period = new Period(MONTH, absences, p.wishes(), p.fixed(), p.previousDuties());
        Dataset dataset = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                List.of(new Holiday(MONTH.atDay(8), "Mariä Empfängnis"), new Holiday(MONTH.atDay(25), "Christtag"),
                        new Holiday(MONTH.atDay(26), "Stefanitag")),
                // the test checks that the setting for 24 and 31 December, off, changes nothing, not the other defaults:
                // compensatory rest without whole day protection is set explicitly, as the 0.56.0 default
                d.absenceTypes().stream().map(t -> t.compensatoryRest() ? new AbsenceType(t.code(), t.name(),
                        t.reducesTarget(), t.chargesAccount(), true, t.color(), t.credit(), t.sick(), false) : t)
                        .toList(),
                d.people(), d.restrictions(), d.history(), List.of(period));
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(dataset))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        cell("P0002", 23, "DR-N"); // into the 24th
        cell("P0004", 24, "DR-T");
        cell("P0006", 24, "DR-N"); // into the 25th, a holiday
        cell("P0001", 24, "AN-T");
        cell("P0004", 30, "DR-N"); // into the 31st
        cell("P0002", 31, "AN-T");
        cell("P0006", 31, "DR-N"); // into the next year
        cell("P0001", 10, "AN-T");

        Map<String, byte[]> actual = new LinkedHashMap<>();
        actual.put("analysis.json", since0560(given().get("/api/plans/" + MONTH + "/analysis").then()
                .statusCode(200).extract().asByteArray()));
        for (String person : List.of("P0002", "P0004", "P0005", "P0006")) {
            actual.put("person-" + person + ".json", since0560(given()
                    .get("/api/plans/" + MONTH + "/people/" + person).then().statusCode(200).extract().asByteArray()));
        }
        actual.put("export.csv", given().get("/api/plans/" + MONTH + "/export?format=csv").then().statusCode(200)
                .extract().asByteArray());
        for (Map.Entry<String, byte[]> e : unzip(given().get("/api/plans/" + MONTH + "/export?format=xlsx").then()
                .statusCode(200).extract().asByteArray()).entrySet()) {
            actual.put("export.xlsx/" + e.getKey(), e.getValue());
        }
        actual.put("fingerprint.txt", plans.inputHash(MONTH).getBytes(StandardCharsets.UTF_8));

        String write = System.getProperty("golden.write");
        if (write != null) {
            Files.createDirectories(Path.of(write));
            for (Map.Entry<String, byte[]> e : actual.entrySet()) {
                Files.write(Path.of(write, file(e.getKey())), e.getValue());
            }
            return;
        }
        for (Map.Entry<String, byte[]> e : actual.entrySet()) {
            Path expected = EXPECTED.resolve(file(e.getKey()));
            assertThat(expected).as(e.getKey()).exists();
            assertThat(new String(e.getValue(), StandardCharsets.UTF_8)).as(e.getKey())
                    .isEqualTo(Files.readString(expected));
        }
    }

    /**
     * The answer without the key figures added after 0.56.0, which only add to it: the absence hours of the month and
     * those to expect (0.59.0, per person) and the person hours of the minimum demand (0.59.0, the analysis).
     */
    static byte[] since0560(byte[] json) {
        return new String(json, StandardCharsets.UTF_8)
                .replaceAll(",\"(absenceHours|expectedAbsenceHours|demandHours)\":"
                        + "-?[0-9]+(\\.[0-9]+)?([eE][-+]?[0-9]+)?", "")
                .getBytes(StandardCharsets.UTF_8);
    }

    /** The flat file name of an output, marked synthetic as every fixture. */
    static String file(String key) {
        String flat = key.replaceAll("[^A-Za-z0-9.-]+", "-").replaceAll("^-|-$", "");
        int dot = flat.lastIndexOf('.');
        return flat.substring(0, dot) + ".synthetic" + flat.substring(dot);
    }

    private void cell(String person, int day, String shift) throws Exception {
        LocalDate date = MONTH.atDay(day);
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment(person, date, shift, false, false)))
                .put("/api/plans/" + MONTH + "/cells").then().statusCode(200);
    }

    /** The entries of the workbook but its document properties (they carry the time of writing). */
    private static Map<String, byte[]> unzip(byte[] xlsx) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                if (!e.getName().startsWith("docProps/")) {
                    entries.put(e.getName(), zip.readAllBytes());
                }
            }
        }
        return entries;
    }
}
