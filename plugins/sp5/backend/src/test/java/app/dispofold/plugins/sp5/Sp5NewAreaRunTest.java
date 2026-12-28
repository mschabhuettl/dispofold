package app.dispofold.plugins.sp5;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

import app.dispofold.plugins.sp5.port.Sp5ExportTest;
import app.dispofold.plugins.sp5.port.Sp5NewAreaTest;
import app.dispofold.store.Store;

/**
 * An area started within the history (the folder of {@link Sp5NewAreaTest}: Disposition only from the 9th of 12
 * months): the run's report names it, anfrage.json lists it, and the files are those of the command line; with the
 * option, the area's demand is that of the last 3 months. Both results through sp5-vergleich.py, against the export
 * program: {@link LoadedCorrectionsCompareTest#newAreasThroughTheComparisonScript}.
 */
@QuarkusTest
@TestProfile(Sp5Profile.class)
@TestSecurity(user = "planer", roles = "planner")
class Sp5NewAreaRunTest {

    static final String RUN = "{\"month\":\"2027-01\",\"to\":null,\"options\":{\"newAreaDemand\":false}}";
    static final String TAKEN = "{\"month\":\"2027-01\",\"to\":null,\"options\":{\"newAreaDemand\":true}}";
    static final Path FOLDER = Sp5Profile.ROOT.resolve("neuer-bereich");
    static final String NAMED = "Neue Bereiche (Mindestbedarf nur in den letzten 3 Monaten): 1 Bereich; ihr Bedarf "
            + "kommt wie bei sp5_export.py aus der ganzen Historie";
    static final String TAKEN_LINE = "Bedarf neuer Bereiche aus den letzten 3 Monaten: 1 Bereich; für den Vergleich "
            + "ist im Ergebnis von sp5_export.py ihr Bedarf aus einem Lauf mit --history-months 3 genommen";

    @Inject
    Store store;

    @Inject
    Sp5Runs runs;

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @BeforeAll
    static void folder() throws Exception {
        Files.createDirectories(FOLDER);
        Sp5NewAreaTest.folder(FOLDER);
    }

    @BeforeEach
    void on() throws Exception {
        prepare(dataSource, store, mapper);
    }

    /** No dataset (so no corrections file), the plugin on with the folder and its mapping. */
    static void prepare(DataSource dataSource, Store store, ObjectMapper mapper) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String sql : List.of("delete from period", "delete from plan", "delete from history",
                    "delete from dataset", "delete from loaded_corrections")) {
                s.executeUpdate(sql);
            }
        }
        store.setPluginEnabled(Sp5Plugin.ID, true);
        ObjectNode s = mapper.createObjectNode();
        s.put("root", Sp5Profile.ROOT.toString());
        s.put("path", "neuer-bereich");
        s.set("mapping", mapper.readTree(Sp5NewAreaTest.MAPPING));
        // the defaults (12 months, new areas over the last 3, their demand from the whole history), groups and night
        // shifts as the export program
        s.putObject("options").put("areaSource", "groups").put("nightsFair", true);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
    }

    JsonNode post(String path, String body) throws Exception {
        return mapper.readTree(given().contentType(ContentType.JSON).body(body).post("/api/plugins/sp5/" + path)
                .then().statusCode(200).extract().asString());
    }

    JsonNode report() throws Exception {
        return mapper.readTree(given().get("/api/plugins/sp5/lauf/bericht").then().statusCode(200).extract()
                .asString());
    }

    static Map<String, byte[]> result(String body) throws Exception {
        return Sp5PluginTest.unzip(given().contentType(ContentType.JSON).body(body).post("/api/plugins/sp5/ergebnis")
                .then().statusCode(200).extract().asByteArray());
    }

    /** The command line on the folder with the ZIP's options (and history months): dataset, report, warnings. */
    List<String> commandLine(Map<String, byte[]> zip, Path dir, String historyMonths) throws Exception {
        List<String> args = new ArrayList<>();
        mapper.readTree(zip.get("anfrage.json")).path("args").forEach(a -> args.add(a.asText()));
        args.set(args.indexOf("--history-months") + 1, historyMonths);
        Files.write(dir.resolve("mapping.json"), zip.get("mapping.json"));
        args.addAll(List.of("--data", FOLDER.toString(), "--mapping", dir.resolve("mapping.json").toString(), "--out",
                dir.resolve("d.json").toString(), "--report", dir.resolve("r.csv").toString()));
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertThat(Sp5ExportTest.commandLine(args.toArray(String[]::new), new PrintStream(err, true,
                StandardCharsets.UTF_8))).isZero();
        String warnings = err.toString(StandardCharsets.UTF_8).lines().filter(l -> l.startsWith("Warnung: "))
                .map(l -> l.substring("Warnung: ".length()) + "\n").collect(Collectors.joining());
        return List.of(Files.readString(dir.resolve("d.json")), Files.readString(dir.resolve("r.csv")), warnings);
    }

    List<JsonNode> demand(String dataset, String area) throws Exception {
        List<JsonNode> rules = new ArrayList<>();
        mapper.readTree(dataset).path("demand").forEach(r -> {
            if (r.path("areaId").asText().equals(area)) {
                rules.add(r);
            }
        });
        return rules;
    }

    @Test
    void theReportNamesTheNewAreaAndTheFilesAreThoseOfTheCommandLine(@TempDir Path dir) throws Exception {
        JsonNode summary = post("lauf", RUN);
        // Disposition has no minimum: an area without demand, and new (the verdict names it once, as new)
        assertThat(summary.path("counts").path("areasWithoutDemand").asInt()).isEqualTo(1);
        assertThat(summary.path("counts").path("newAreasWithoutDemand").asInt()).isEqualTo(1);
        assertThat(report().path("newAreas")).isEqualTo(mapper.readTree("""
                [{"areaId": "DR", "name": "Disposition", "days": ["MON", "TUE", "WED", "THU", "FRI"], "months": 3,
                  "taken": false}]"""));
        // the areas without a minimum by name, new ones too, with their duties in the history (its rows Bedarf)
        assertThat(report().path("areasWithoutDemand")).isEqualTo(mapper.readTree(
                "[{\"areaId\": \"DR\", \"name\": \"Disposition\", \"duties\": " + duties(report(), "DR") + "}]"));
        assertThat(duties(report(), "DR")).isPositive();
        Map<String, byte[]> zip = result(RUN);
        JsonNode question = mapper.readTree(zip.get("anfrage.json"));
        assertThat(question.path("newAreaMonths").asInt()).isEqualTo(3);
        assertThat(question.path("newAreaDemand").asBoolean()).isFalse();
        assertThat(question.path("newAreas")).isEqualTo(mapper.readTree("[\"DR\"]"));
        assertThat(zip).doesNotContainKey(Sp5Plugin.CORRECTIONS_FILE);
        // the option off: byte for byte the command line (without the plugin's own fields)
        List<String> files = commandLine(zip, dir, "12");
        assertThat(Sp5ExportTest.withoutOwnFields(new String(zip.get("dataset.json"), StandardCharsets.UTF_8)))
                .isEqualTo(files.get(0));
        assertThat(new String(zip.get("report.csv"), StandardCharsets.UTF_8)).isEqualTo(files.get(1));
        assertThat(new String(zip.get("warnings.txt"), StandardCharsets.UTF_8)).isEqualTo(files.get(2));
    }

    @Test
    void withTheOptionTheNewAreaHasTheDemandOfTheLastMonths(@TempDir Path dir) throws Exception {
        JsonNode summary = post("lauf", TAKEN);
        assertThat(summary.path("counts").path("areasWithoutDemand").asInt()).isZero();
        assertThat(report().path("newAreas").get(0).path("taken").asBoolean()).isTrue();
        Map<String, byte[]> zip = result(TAKEN);
        JsonNode question = mapper.readTree(zip.get("anfrage.json"));
        assertThat(question.path("newAreaDemand").asBoolean()).isTrue();
        assertThat(question.path("newAreas")).isEqualTo(mapper.readTree("[\"DR\"]"));
        String own = Sp5ExportTest.withoutOwnFields(new String(zip.get("dataset.json"), StandardCharsets.UTF_8));
        Path whole = Files.createDirectories(dir.resolve("ganz"));
        Path recent = Files.createDirectories(dir.resolve("letzte"));
        List<String> files = commandLine(zip, whole, "12");
        // Disposition as the command line over the last 3 months, Annahme as over the whole history
        assertThat(demand(own, "DR")).isEqualTo(demand(commandLine(zip, recent, "3").get(0), "DR"))
                .isNotEqualTo(demand(files.get(0), "DR"));
        assertThat(demand(own, "AN")).isEqualTo(demand(files.get(0), "AN"));
        ObjectNode rest = (ObjectNode) mapper.readTree(own);
        rest.set("demand", mapper.readTree(files.get(0)).path("demand"));
        assertThat(rest).isEqualTo(mapper.readTree(files.get(0)));
        // the report stays that of the whole history; so do the warnings but the line of the peaks of the new area,
        // which says what is written: the last 3 months
        assertThat(new String(zip.get("report.csv"), StandardCharsets.UTF_8)).isEqualTo(files.get(1));
        List<String> lastMonths = commandLine(zip, Files.createDirectories(dir.resolve("letzte2")), "3");
        String wholeLine = peakLine(files.get(2), "DR");
        String recentLine = peakLine(lastMonths.get(2), "DR");
        assertThat(wholeLine).contains("in den 12 Monaten davor gezählt");
        assertThat(recentLine).contains("in den 3 Monaten davor gezählt").isNotEqualTo(wholeLine);
        assertThat(new String(zip.get("warnings.txt"), StandardCharsets.UTF_8))
                .isEqualTo(files.get(2).replace(wholeLine, recentLine));
        // Annahme keeps its line
        assertThat(peakLine(new String(zip.get("warnings.txt"), StandardCharsets.UTF_8), "AN"))
                .isEqualTo(peakLine(files.get(2), "AN"));
    }

    /** The line of the peaks per day type of an area in the warnings. */
    static String peakLine(String warnings, String area) {
        return warnings.lines().filter(l -> l.contains("Bedarf im Bereich " + area + ", Spitze je Tagestyp")).findFirst()
                .orElseThrow();
    }

    @Test
    void anAreaWithoutDemandIsNamedAndADemandEnteredInDispofoldStaysAtTheNextRun() throws Exception {
        // new areas not looked for (stored, as an import takes only a run with the stored options): Disposition is
        // an area without minimum demand, not a new one
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .extract().asString());
        ((ObjectNode) s.get("options")).put("newAreaMonths", 0);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        String run = "{\"month\":\"2027-01\",\"to\":null}";
        JsonNode summary = post("lauf", run);
        assertThat(summary.path("counts").path("areasWithoutDemand").asInt()).isEqualTo(1);
        assertThat(summary.path("counts").path("newAreasWithoutDemand").asInt()).isZero();
        JsonNode report = report();
        assertThat(report.path("newAreas").isEmpty()).isTrue();
        assertThat(report.path("areasWithoutDemand")).isEqualTo(mapper.readTree(
                "[{\"areaId\": \"DR\", \"name\": \"Disposition\", \"duties\": " + duties(report, "DR") + "}]"));
        // taken over, then a demand for it entered under Stammdaten → Bedarf
        ObjectNode importing = ((ObjectNode) summary.path("request").deepCopy()).put("run", summary.path("id").asText());
        given().contentType(ContentType.JSON).body(importing).post("/api/import/plugin/sp5?replace=true").then()
                .statusCode(200);
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision))
                .body(Map.of("areaId", "DR", "days", List.of("MON", "TUE", "WED", "THU", "FRI"), "from", "07:00",
                        "to", "19:00", "min", 1))
                .post("/api/dataset/demand").then().statusCode(200);
        // the next run applies it as a correction (all the area's rules as in Dispofold: those of the history with
        // minimum 0 and the new one): the area has its minimum and is named no more, and the import of that run
        // (without keeping changes) keeps the rule
        JsonNode again = post("lauf", run);
        assertThat(again.path("counts").path("areasWithoutDemand").asInt()).isZero();
        assertThat(report().path("areasWithoutDemand").isEmpty()).isTrue();
        ObjectNode next = ((ObjectNode) again.path("request").deepCopy()).put("run", again.path("id").asText());
        given().contentType(ContentType.JSON).body(next).post("/api/import/plugin/sp5?replace=true").then()
                .statusCode(200);
        assertThat(demand(given().get("/api/dataset").then().statusCode(200).extract().asString(), "DR"))
                .filteredOn(r -> r.path("min").asInt() > 0)
                .extracting(r -> r.path("from").asText() + "-" + r.path("to").asText() + " " + r.path("min").asInt())
                .containsExactly("07:00-19:00 1");
    }

    @Test
    void aDemandEnteredInDispofoldStaysWhenACorrectionsFileWithoutItIsLoaded() throws Exception {
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .extract().asString());
        ((ObjectNode) s.get("options")).put("newAreaMonths", 0);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        String run = "{\"month\":\"2027-01\",\"to\":null}";
        JsonNode first = post("lauf", run);
        given().contentType(ContentType.JSON).body(((ObjectNode) first.path("request").deepCopy())
                .put("run", first.path("id").asText())).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(Map.of("areaId", "DR", "days", List.of("MON", "TUE", "WED", "THU", "FRI"), "from", "07:00",
                        "to", "19:00", "min", 1))
                .post("/api/dataset/demand").then().statusCode(200);
        // the next run and its import apply and keep it
        JsonNode second = post("lauf", run);
        assertThat(second.path("counts").path("areasWithoutDemand").asInt()).isZero();
        given().contentType(ContentType.JSON).body(((ObjectNode) second.path("request").deepCopy())
                .put("run", second.path("id").asText())).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        // a corrections file without Disposition loaded under Daten wins per entry: the corrections the last import
        // applied and the file does not name stay, so the demand of Disposition is still there
        given().contentType(ContentType.JSON).body("{\"format\": \"dispofold/corrections\", \"version\": 2, \"people\": {}}")
                .put("/api/data/corrections/loaded").then().statusCode(200);
        JsonNode third = post("lauf", run);
        assertThat(third.path("counts").path("areasWithoutDemand").asInt()).isZero();
    }

    @Test
    void anAreaWithAMinimumOnlyOnSingleDatesIsStillNamedWithThoseDates() throws Exception {
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .extract().asString());
        ((ObjectNode) s.get("options")).put("newAreaMonths", 0);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        String run = "{\"month\":\"2027-01\",\"to\":null}";
        JsonNode summary = post("lauf", run);
        ObjectNode importing = ((ObjectNode) summary.path("request").deepCopy()).put("run", summary.path("id").asText());
        given().contentType(ContentType.JSON).body(importing).post("/api/import/plugin/sp5?replace=true").then()
                .statusCode(200);
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        // a minimum for one single date only: on every other day nobody would be planned there
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision))
                .body(Map.of("areaId", "DR", "date", "2027-01-06", "from", "07:00", "to", "19:00", "min", 1))
                .post("/api/dataset/demand").then().statusCode(200);
        JsonNode again = post("lauf", run);
        assertThat(again.path("counts").path("areasWithoutDemand").asInt()).isEqualTo(1);
        JsonNode named = report().path("areasWithoutDemand");
        assertThat(named).hasSize(1);
        assertThat(named.get(0).path("areaId").asText()).isEqualTo("DR");
        assertThat(named.get(0).path("onlyOn")).isEqualTo(mapper.readTree("[\"2027-01-06\"]"));
    }

    @Test
    void anotherMaximumInARuleOfAnAreaWithDemandFromTheSourceStaysAtTheNextRunAndImport() throws Exception {
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .extract().asString());
        ((ObjectNode) s.get("options")).put("newAreaMonths", 0);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        String run = "{\"month\":\"2027-01\",\"to\":null}";
        JsonNode first = post("lauf", run);
        given().contentType(ContentType.JSON).body(((ObjectNode) first.path("request").deepCopy())
                .put("run", first.path("id").asText())).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        // Stammdaten → Bedarf: one rule of Annahme (whose demand came from the source) gets another maximum
        JsonNode all = mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString())
                .path("demand");
        int index = -1;
        for (int i = 0; i < all.size() && index < 0; i++) {
            if (all.get(i).path("areaId").asText().equals("AN") && all.get(i).path("min").asInt() > 0) {
                index = i;
            }
        }
        assertThat(index).isNotNegative();
        given().contentType(ContentType.JSON).header("If-Match", String.valueOf(revision()))
                .body(((ObjectNode) all.get(index).deepCopy()).put("max", 7)).put("/api/dataset/demand/" + index)
                .then().statusCode(200);
        List<String> edited = rules(given().get("/api/dataset").then().statusCode(200).extract().asString(), "AN");
        assertThat(edited).anyMatch(r -> r.endsWith(" max 7"));
        // the next run applies all of Annahme's rules as a correction, and its import without keeping changes
        // keeps them as edited
        JsonNode again = post("lauf", run);
        given().contentType(ContentType.JSON).body(((ObjectNode) again.path("request").deepCopy())
                .put("run", again.path("id").asText())).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        assertThat(rules(given().get("/api/dataset").then().statusCode(200).extract().asString(), "AN"))
                .isEqualTo(edited);
    }

    long revision() {
        return given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
    }

    /** The demand rules of an area in words, sorted: "MON,TUE  07:00-19:00 min 1 max 7". */
    List<String> rules(String dataset, String area) throws Exception {
        return demand(dataset, area).stream().map(r -> {
            List<String> days = new ArrayList<>();
            r.path("days").forEach(d -> days.add(d.asText()));
            return String.join(",", days) + " " + r.path("date").asText("") + " " + r.path("from").asText() + "-"
                    + r.path("to").asText() + " min " + r.path("min").asInt() + " max " + r.path("max").asText("");
        }).sorted().toList();
    }

    @Test
    void aMonthBeforeTheFirstPlanningMonthWithoutDutiesIsNamedWithTheMonthToChoose() throws Exception {
        // the folder has duties through December 2026: January 2027 follows the last planned month
        assertThat(post("lauf", "{\"month\":\"2027-01\",\"to\":null}").path("previousMonth").isNull()).isTrue();
        // February: January has no duty, so it is not planned yet in the folder and is the month to choose, with the
        // median the folder's months are measured by (as the step Monat einlesen counts them)
        long median = mapper.readTree(given().get("/api/plugins/sp5/monate").then().statusCode(200).extract().asString())
                .path("median").asLong();
        assertThat(median).isPositive();
        assertThat(post("lauf", "{\"month\":\"2027-02\",\"to\":null}").path("previousMonth")).isEqualTo(
                mapper.readTree("{\"month\": \"2027-01\", \"duties\": 0, \"median\": " + median
                        + ", \"suggested\": \"2027-01\"}"));
        // March: January and February empty, the month after December is the one to choose
        assertThat(post("lauf", "{\"month\":\"2027-03\",\"to\":null}").path("previousMonth")).isEqualTo(
                mapper.readTree("{\"month\": \"2027-02\", \"duties\": 0, \"median\": " + median
                        + ", \"suggested\": \"2027-01\"}"));
    }

    @Test
    void theMonthBeforeAndTheEmptyMonthsOfTheHistoryAreNamedWhateverTheMonthsOfHistory() throws Exception {
        // one month of history, February: its only month of history, January, is empty and not planned
        ObjectNode s = (ObjectNode) mapper.readTree(given().get("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .extract().asString());
        ((ObjectNode) s.get("options")).put("historyMonths", 1).put("newAreaMonths", 0);
        s.put("revision", given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then()
                .statusCode(200).extract().path("revision").toString());
        JsonNode february = post("lauf", "{\"month\":\"2027-02\",\"to\":null}");
        assertThat(february.path("previousMonth").path("suggested").asText()).isEqualTo("2027-01");
        assertThat(february.path("emptyHistory")).isEqualTo(mapper.readTree("[\"2027-01\"]"));
        // twelve months of history before June 2026: the folder's duties begin in January 2026, so June to December
        // 2025 are empty; the month before is planned
        ((ObjectNode) s.get("options")).put("historyMonths", 12);
        given().contentType(ContentType.JSON).body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        JsonNode june = post("lauf", "{\"month\":\"2026-06\",\"to\":null}");
        assertThat(june.path("previousMonth").isNull()).isTrue();
        assertThat(june.path("emptyHistory")).isEqualTo(mapper.readTree(
                "[\"2025-06\", \"2025-07\", \"2025-08\", \"2025-09\", \"2025-10\", \"2025-11\", \"2025-12\"]"));
        // the month after the last planned one with a full history: nothing empty
        assertThat(post("lauf", "{\"month\":\"2027-01\",\"to\":null}").path("emptyHistory").isEmpty()).isTrue();
    }

    @Test
    void theMonthsOfTheFolderGiveItsDutiesPerMonthThePlannedOnesAndTheNextOpenMonth() throws Exception {
        JsonNode months = mapper.readTree(given().get("/api/plugins/sp5/monate").then().statusCode(200).extract()
                .asString());
        // every day of 2026 two duties of Annahme, from September two of Disposition on weekdays
        assertThat(months.path("months").size()).isEqualTo(12);
        assertThat(months.path("months").path("2026-01").asInt()).isEqualTo(62);
        assertThat(months.path("months").path("2026-12").asInt()).isEqualTo(62 + 2 * 22);
        assertThat(months.path("planned").size()).isEqualTo(12);
        // planned through December: January 2027 is the next open month
        assertThat(months.path("nextOpen").asText()).isEqualTo("2027-01");
        // the codes of the mapping no longer read the duty tables
        JsonNode codes = post("zuordnung/codes", Sp5NewAreaTest.MAPPING);
        assertThat(codes.has("months")).isFalse();
        assertThat(codes.has("nextOpen")).isFalse();
    }

    @Test
    void theMonthsAreCountedFromTheMonthOfTheBrowserWhenItSendsOne() throws Exception {
        // today in the browser is June 2025, before every month with duties: the list only looks ahead
        JsonNode early = mapper.readTree(given().queryParam("heute", "2025-06").get("/api/plugins/sp5/monate").then()
                .statusCode(200).extract().asString());
        assertThat(early.path("ahead").asBoolean()).isTrue();
        // December 2026: twelve months with duties up to it, nothing ahead
        JsonNode late = mapper.readTree(given().queryParam("heute", "2026-12").get("/api/plugins/sp5/monate").then()
                .statusCode(200).extract().asString());
        assertThat(late.path("ahead").asBoolean()).isFalse();
        assertThat(late.path("median").asLong()).isPositive();
        given().queryParam("heute", "morgen").get("/api/plugins/sp5/monate").then().statusCode(400)
                .body("code", org.hamcrest.Matchers.equalTo("plugin.sp5.todayInvalid"));
    }

    @Test
    void theListOfMonthsAnswersInTimeWhenTheFolderHangsAndDoesNotReadItASecondTimeWhileItHangs() throws Exception {
        Sp5Runs real = io.quarkus.arc.ClientProxy.unwrap(runs);
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.CountDownLatch hang = new java.util.concurrent.CountDownLatch(1);
        java.time.Duration before = real.monthsDeadline;
        real.monthsDeadline = java.time.Duration.ofMillis(300);
        real.readMonths = (folder, today) -> {
            reads.incrementAndGet();
            try {
                hang.await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Sp5Codes.monthsOf(folder, today);
        };
        try {
            long start = System.nanoTime();
            given().queryParam("heute", "2026-12").get("/api/plugins/sp5/monate").then().statusCode(503)
                    .body("code", org.hamcrest.Matchers.equalTo("plugin.sp5.folderSlow"));
            assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(3000);
            // asked again while it hangs: joins the reading, starts none
            given().queryParam("heute", "2026-12").get("/api/plugins/sp5/monate").then().statusCode(503);
            assertThat(reads.get()).isEqualTo(1);
        } finally {
            hang.countDown();
            real.readMonths = null;
            real.monthsDeadline = before;
        }
        given().queryParam("heute", "2026-12").get("/api/plugins/sp5/monate").then().statusCode(200);
    }

    /** The duties of an area in the history: the sum over its report rows Bedarf. */
    static long duties(JsonNode report, String area) {
        long sum = 0;
        for (JsonNode row : report.path("rows")) {
            if (row.path("pruefung").asText().equals("bedarf") && row.path("bereich").asText().equals(area)) {
                sum += row.path("dienste_historie").asLong(0);
            }
        }
        return sum;
    }

    /** sp5-vergleich.py on the ZIP with the export program of the checkout: identical, with the line. */
    static void compare(Map<String, byte[]> zip, Path dir, String line, Path checkout, String python)
            throws Exception {
        Files.createDirectories(dir);
        Path file = dir.resolve("ergebnis.zip");
        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, byte[]> e : zip.entrySet()) {
                out.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
                out.write(e.getValue());
                out.closeEntry();
            }
        }
        Path script = Path.of("../plugins/sp5/tools/sp5-vergleich.py").toAbsolutePath().normalize();
        Path text = dir.resolve("vergleich.txt");
        Path output = dir.resolve("ausgabe.txt");
        Process p = new ProcessBuilder(python, "-X", "utf8", script.toString(), "--ergebnis", file.toString(),
                "--daten", FOLDER.toString(), "--sp5-export", checkout.toString(),
                "--ausgabe", text.toString()).directory(dir.toFile()).redirectErrorStream(true)
                .redirectOutput(output.toFile()).start();
        int code = p.waitFor();
        String printed = Files.readString(output, StandardCharsets.UTF_8);
        assertThat(printed).contains(line).contains("dataset.json: identisch").contains("ERGEBNIS: alles identisch");
        assertThat(code).as(printed).isZero();
    }
}
