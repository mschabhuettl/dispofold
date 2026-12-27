package app.dispofold.plugins.sp5;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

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
import io.restassured.specification.RequestSpecification;

import app.dispofold.plugins.sp5.port.Sp5ExportTest;
import app.dispofold.store.Store;

/** The plugin on a small synthetic folder: settings, the folder check, the import and the result to compare. */
@QuarkusTest
@TestProfile(Sp5Profile.class)
@TestSecurity(user = "planer", roles = "planner")
class Sp5PluginTest {

    static final String ROOT = Sp5Profile.ROOT.toString();

    @Inject
    Store store;

    @Inject
    ObjectMapper mapper;

    @Inject
    Sp5Plugin plugin;

    @Inject
    javax.sql.DataSource dataSource;

    @Inject
    app.dispofold.plugin.api.PluginHost host;

    @BeforeAll
    static void folders() throws Exception {
        Path folder = Sp5Profile.ROOT.resolve("ordner");
        Path linked = Sp5Profile.ROOT.resolve("verlinkt");
        Files.createDirectories(folder);
        Files.createDirectories(linked);
        Files.createDirectories(Sp5Profile.OUTSIDE);
        Sp5ExportTest.folder(folder);
        Sp5ExportTest.folder(Sp5Profile.OUTSIDE);
        Files.createDirectories(Sp5Profile.ROOT.resolve("vorschlag"));
        app.dispofold.plugins.sp5.port.ProposalFolder.write(Sp5Profile.ROOT.resolve("vorschlag"), "2027-01");
        // the same folder, but one table is a link out of the allowed folder
        try (Stream<Path> files = Files.list(folder)) {
            for (Path f : files.toList()) {
                Files.copy(f, linked.resolve(f.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Files.delete(linked.resolve("5EMPL.DBF"));
        Files.createSymbolicLink(linked.resolve("5EMPL.DBF"), Sp5Profile.OUTSIDE.resolve("5EMPL.DBF"));
        Path spans = Sp5Profile.ROOT.resolve("zeitspanne");
        Files.createDirectories(spans);
        app.dispofold.plugins.sp5.port.Sp5TimeSpanTest.folder(spans);
    }

    @BeforeEach
    void on() throws Exception {
        // no dataset of an earlier test class (a person excluded, corrections): the order of the classes is random
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement st = c.createStatement()) {
            for (String sql : List.of("delete from period", "delete from plan", "delete from history",
                    "delete from dataset", "delete from loaded_corrections")) {
                st.executeUpdate(sql);
            }
        }
        store.setPluginEnabled(Sp5Plugin.ID, true);
        store.savePluginSettings(Sp5Plugin.ID, 1, "{}");
    }

    static RequestSpecification json() {
        return given().contentType(ContentType.JSON);
    }

    ObjectNode settings(String path) throws IOException {
        ObjectNode s = mapper.createObjectNode();
        s.put("root", ROOT);
        s.put("path", path);
        s.set("mapping", mapper.readTree(Sp5ExportTest.MAPPING));
        // the areas from the groups, as the command line computes them
        s.putObject("options").put("historyMonths", 1).put("mixMinDuties", 1).put("areaSource", "groups");
        return s;
    }

    @Test
    void thePluginTakesNoAbsenceWithATimeSpanAndSaysHowMany() throws Exception {
        // unlike the command line: the absences and the warnings differ from sp5_export.py, anfrage.json says so
        json().body(settings("zeitspanne")).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        Map<String, byte[]> zip = unzip(json().body("{\"month\":\"2027-01\",\"to\":null}")
                .post("/api/plugins/sp5/ergebnis").then().statusCode(200).extract().asByteArray());
        JsonNode question = mapper.readTree(zip.get("anfrage.json"));
        assertThat(question.path("skipTimeSpans").asBoolean()).isTrue();
        assertThat(question.path("timeSpanAbsences").asInt()).isEqualTo(3);
        assertThat(new String(zip.get("warnings.txt"), StandardCharsets.UTF_8))
                .contains(app.dispofold.plugins.sp5.port.Sp5TimeSpanTest.SPANS + "\n");
        List<String> absences = new ArrayList<>();
        mapper.readTree(zip.get("dataset.json")).path("periods").get(0).path("absences").forEach(a -> absences.add(
                a.path("personId").asText() + " " + a.path("date").asText() + " " + a.path("typeCode").asText()));
        assertThat(absences).containsExactly("E1 2027-01-10 U", "E2 2027-01-15 U", "E2 2027-01-20 U");
    }

    @Test
    void theTypeForDutiesOnIgnoredShiftsNeverProtectsTheWholeDay() {
        // a real duty stands behind it: a night before it runs into no free day; other types keep the default
        Map<String, Object> vacation = new java.util.LinkedHashMap<>(app.dispofold.plugins.sp5.port.Sp5Export
                .ignoredShiftAbsence());
        vacation.put("code", "U");
        vacation.put("name", "Urlaub");
        var types = plugin.data(new app.dispofold.plugins.sp5.port.Sp5Export.Result(Map.of("absenceTypes", List.of(
                app.dispofold.plugins.sp5.port.Sp5Export.ignoredShiftAbsence(), vacation)), List.of(), List.of()))
                .dataset().absenceTypes();
        assertThat(types).extracting(t -> t.code() + " " + t.wholeDay()).containsExactly("EXT false", "U null");
        assertThat(types.get(0).protectsWholeDay()).isFalse();
    }

    @Test
    void defaultsAreTheOptionsOfTheProgram() {
        given().get("/api/plugins/sp5/einstellungen").then().statusCode(200).body("root", equalTo(""))
                .body("mapping", equalTo(null)).body("options.historyMonths", equalTo(12))
                .body("options.areasFromHistory", equalTo(null)).body("options.shiftsFromHistory", equalTo(null))
                .body("options.demand", equalTo("history")).body("options.mixMinDuties", equalTo(10))
                .body("options.shiftMix", equalTo(true)).body("options.hiddenShiftsMonths", equalTo(3))
                .body("options.nightsFair", equalTo(false))
                // Dispofold's own: new settings take the history with the groups as a reserve, and areas without a
                // duty in the last 6 months (the program: 3) by hand
                .body("options.recentMonths", equalTo(6))
                .body("options.areaSource", equalTo("reserve")).body("options.historyAreaDuties", equalTo(3));
    }

    @Test
    void aSaveWithoutTheAreaSourceKeepsTheStoredOne() throws IOException {
        ObjectNode s = settings("vorschlag");
        ((ObjectNode) s.get("options")).put("areaSource", "history").put("historyAreaDuties", 5);
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("options.areaSource", equalTo("history"));
        // a page that does not know the option yet
        ObjectNode older = settings("vorschlag");
        ((ObjectNode) older.get("options")).remove("areaSource");
        json().body(older).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("options.areaSource", equalTo("history")).body("options.historyAreaDuties", equalTo(5));
    }

    @Test
    void aSaveWithoutTheMinimumOfTheDemandKeepsTheStoredOne() throws IOException {
        ObjectNode s = settings("vorschlag");
        ((ObjectNode) s.get("options")).put("demandMin", "segment");
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("options.demandMin", equalTo("segment"));
        // a page that does not know the option: the stored one, not the default of new settings
        json().body(settings("vorschlag")).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("options.demandMin", equalTo("segment"));
    }

    @Test
    void aSaveWithoutTheMonthsForAreasByHandKeepsTheStoredOnes() throws IOException {
        ObjectNode s = settings("vorschlag");
        ((ObjectNode) s.get("options")).put("recentMonths", 3);
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("options.recentMonths", equalTo(3));
        // a client that sends only some options: the stored 3, not the default 6
        ObjectNode partial = settings("vorschlag");
        ((ObjectNode) partial.get("options")).remove("recentMonths");
        json().body(partial).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("options.recentMonths", equalTo(3));
    }

    @Test
    void settingsAreChecked() throws IOException {
        for (String[] bad : List.of(new String[] { "historyMonths", "25" }, new String[] { "historyMonths", "1.5" },
                new String[] { "areasFromHistory", "0" }, new String[] { "areasFromHistory", "4294967297" },
                new String[] { "demand", "\"plan\"" }, new String[] { "mixMinDuties", "0" },
                new String[] { "recentMonths", "-1" }, new String[] { "shiftMix", "1" }, new String[] { "nightsFair", "null" })) {
            ObjectNode s = settings("ordner");
            ((ObjectNode) s.get("options")).set(bad[0], mapper.readTree(bad[1]));
            json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(400)
                    .body("code", equalTo("plugin.sp5.setting")).body("params.field", equalTo(bad[0]))
                    .body("params.label", not(equalTo(bad[0])));
        }
        // the label names the setting as the page does
        ObjectNode months = settings("ordner");
        ((ObjectNode) months.get("options")).put("historyMonths", 25);
        json().body(months).put("/api/plugins/sp5/einstellungen").then().statusCode(400)
                .body("params.label", equalTo("Monate Historie (0 bis 24)"));
        for (String options : List.of("null", "[]", "3")) {
            ObjectNode o = settings("ordner");
            o.set("options", mapper.readTree(options));
            json().body(o).put("/api/plugins/sp5/einstellungen").then().statusCode(400)
                    .body("code", equalTo("plugin.sp5.setting")).body("params.field", equalTo("options"));
        }
        ObjectNode s = settings("ordner");
        ((ObjectNode) s.get("mapping")).putArray("ignoreGroups").add("re:*x");
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(400)
                .body("code", equalTo("plugin.sp5.mapping")).body("error", equalTo("Ignorierte Gruppe 1: Das Muster "
                        + "„re:*x“ ist kein gültiger regulärer Ausdruck (nothing to repeat, Position 0)."));
        json().body(settings("../sp5-geheim")).put("/api/plugins/sp5/einstellungen").then().statusCode(404)
                .body("code", equalTo("files.notFound"));
        json().body(settings("ordner")).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("path", equalTo("ordner")).body("options.historyMonths", equalTo(1))
                .body("options.recentMonths", equalTo(6));
    }

    @Test
    void aTableLinkedOutOfTheFolderIsRefused() throws IOException {
        json().body(settings("verlinkt")).put("/api/plugins/sp5/einstellungen").then().statusCode(404)
                .body("code", equalTo("files.notFound"));
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(settings("verlinkt")));
        json().body("{\"month\":\"2027-01\"}").post("/api/import/plugin/sp5/preview").then().statusCode(404)
                .body("code", equalTo("files.notFound"));
    }

    @Test
    void importNeedsAFolderAndAMapping() throws IOException {
        json().body("{\"month\":\"2027-01\"}").post("/api/import/plugin/sp5/preview").then().statusCode(400)
                .body("code", equalTo("plugin.sp5.noMapping"))
                .body("error", equalTo("Die Zuordnung fehlt (Daten übernehmen → Zuordnung)"));
        ObjectNode s = settings("ordner");
        s.put("root", "");
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        json().body("{\"month\":\"2027-01\"}").post("/api/import/plugin/sp5/preview").then().statusCode(400)
                .body("code", equalTo("plugin.sp5.noFolder"))
                .body("error", equalTo("Der Ordner fehlt (Daten übernehmen → Ordner)"));
        json().body(settings("ordner")).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        json().body("{\"month\":\"2027-13\"}").post("/api/import/plugin/sp5/preview").then().statusCode(400)
                .body("code", equalTo("plugin.sp5.failed"))
                .body("error", equalTo("ungültiger Monat '2027-13', erwartet YYYY-MM"));
    }

    /**
     * Imports the folder, excludes a person (a correction), then saves the result: the ZIP is what the command line
     * of the port writes with the options and files the ZIP names.
     */
    @Test
    void importThenTheResultIsWhatTheCommandLineWrites(@TempDir Path dir) throws Exception {
        // the command line marks night shifts without a value in the mapping; the plugin does so with this option.
        // The command line takes the minimum of the demand of each segment, new settings per post of duties.
        ObjectNode nights = settings("ordner");
        ((ObjectNode) nights.get("options")).put("nightsFair", true);
        ((ObjectNode) nights.get("options")).put("demandMin", "segment");
        json().body(nights).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        json().body("{\"month\":\"2027-01\",\"to\":null}").post("/api/import/plugin/sp5?replace=true").then()
                .statusCode(200).body("months", equalTo(List.of("2027-01")));
        // the two people of the folder (an excluded person of an earlier dataset in this database stays as well)
        given().get("/api/dataset").then().statusCode(200).body("people.id", org.hamcrest.Matchers.hasItems("E1",
                "E2")).body("people.id", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("E3")));
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        json().header("If-Match", revision).body("true").put("/api/dataset/people/E2/excluded").then()
                .statusCode(200);

        Map<String, byte[]> zip = unzip(json().body("{\"month\":\"2027-01\",\"to\":\"2027-02\"}")
                .post("/api/plugins/sp5/ergebnis").then().statusCode(200).contentType("application/zip").extract()
                .asByteArray());
        assertThat(zip).containsOnlyKeys("dataset.json", "report.csv", "warnings.txt", "anfrage.json",
                "mapping.json", "korrekturen.json", "vorschlag-vergleich.json");
        JsonNode question = mapper.readTree(zip.get("anfrage.json"));
        assertThat(question.path("format").asText()).isEqualTo("dispofold/sp5-ergebnis");
        assertThat(question.path("nightsFair").asBoolean()).isTrue();
        // the restrictions as rows and as the pages show them, numbers only
        assertThat(question.path("restrictionCounts").path("rows").asInt()).isGreaterThanOrEqualTo(
                question.path("restrictionCounts").path("exceptions").asInt());
        assertThat(question.path("restrictionCounts").has("statesOnRequest")).isTrue();
        List<String> args = new ArrayList<>();
        question.path("args").forEach(a -> args.add(a.asText()));
        // (--recent-months: the plugin's default 6, the program's is 3)
        assertThat(args).containsExactly("--month", "2027-01", "--to", "2027-02", "--history-months", "1",
                "--demand", "history", "--mix-min-duties", "1", "--hidden-shifts-months", "3", "--recent-months",
                "6");
        assertThat(mapper.readTree(zip.get("korrekturen.json")).path("people").path("E2").path("exclude")
                .asBoolean()).isTrue();

        for (String name : List.of("mapping.json", "korrekturen.json")) {
            Files.write(dir.resolve(name), zip.get(name));
        }
        args.addAll(List.of("--data", Sp5Profile.ROOT.resolve("ordner").toString(), "--mapping",
                dir.resolve("mapping.json").toString(), "--corrections", dir.resolve("korrekturen.json").toString(),
                "--out", dir.resolve("d.json").toString(), "--report", dir.resolve("r.csv").toString()));
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertThat(Sp5ExportTest.commandLine(args.toArray(String[]::new), new PrintStream(err, true, StandardCharsets.UTF_8)))
                .isZero();
        // the shares of the shifts are the plugin's own (anfrage.json says so); without them, the same bytes
        assertThat(question.path("shiftUsage").asBoolean()).isTrue();
        assertThat(question.path("dutyHistory").asBoolean()).isTrue();
        String own = new String(zip.get("dataset.json"), StandardCharsets.UTF_8);
        assertThat(own).contains("\"usage\": ");
        assertThat(Sp5ExportTest.withoutOwnFields(own)).isEqualTo(Files.readString(dir.resolve("d.json")));
        assertThat(zip.get("report.csv")).isEqualTo(Files.readAllBytes(dir.resolve("r.csv")));
        String warnings = err.toString(StandardCharsets.UTF_8).lines().filter(l -> l.startsWith("Warnung: "))
                .map(l -> l.substring("Warnung: ".length()) + "\n").collect(Collectors.joining());
        assertThat(new String(zip.get("warnings.txt"), StandardCharsets.UTF_8)).isEqualTo(warnings)
                .contains("Korrekturen: 1 Mitarbeiter korrigiert");
        // the next import keeps the person excluded, and the corrections are listed as applied
        json().body("{\"month\":\"2027-01\"}").post("/api/import/plugin/sp5?keep=true").then().statusCode(200);
        given().get("/api/dataset").then().statusCode(200)
                .body("people.find { it.id == 'E2' }.excludedFrom", org.hamcrest.Matchers.notNullValue());
        assertThat(store.appliedCorrections().orElseThrow().path("people").path("E2").path("exclude").asBoolean())
                .isTrue();
    }

    @Test
    @TestSecurity(user = "leser", roles = "viewer")
    void readersGetNeitherSettingsNorTheResult() {
        given().get("/api/plugins/sp5/einstellungen").then().statusCode(403);
        json().body("{}").put("/api/plugins/sp5/einstellungen").then().statusCode(403);
        json().body("{\"month\":\"2027-01\"}").post("/api/plugins/sp5/ergebnis").then().statusCode(403);
        json().body("{\"month\":\"2027-01\"}").post("/api/import/plugin/sp5/preview").then().statusCode(403);
    }

    @Test
    void theOptionsOfTheCommandLine() {
        assertThat(Sp5Resource.args(new app.dispofold.plugins.sp5.port.Sp5Export.Request(null, "2027-01", null, 0, 2,
                5, "sp5", null, 0, 1, null, null, false))).containsExactly("--month", "2027-01", "--history-months", "0",
                        "--areas-from-history", "2", "--shifts-from-history", "5", "--demand", "sp5",
                        "--no-shift-mix", "--hidden-shifts-months", "0", "--recent-months", "1");
    }

    static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(data))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                files.put(e.getName(), in.readAllBytes());
            }
        }
        return files;
    }

    @Test
    void proposalsAreMadeDiscardedAndResetAndASaveKeepsTheDiscarded() throws IOException {
        given().get("/api/plugins/sp5/einstellungen").then().statusCode(200).body("proposals.share", equalTo(80))
                .body("proposals.minDuties", equalTo(3)).body("proposals.months", equalTo(0))
                .body("proposals.restWords", equalTo(List.of("Ersatzruhe")))
                .body("proposals.discarded", equalTo(List.of()));
        ObjectNode s = settings("vorschlag");
        s.putNull("mapping");
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        json().body("{}").post("/api/plugins/sp5/zuordnung/vorschlaege").then().statusCode(200)
                .body("shifts.find { it.code == 'Z1' }.kind", equalTo("ignored"))
                .body("areas.id", equalTo(List.of("TA", "TD", "TE", "NO", "SU"))).body("discarded", equalTo(0));
        json().body("{\"key\": \"shift:Z1\"}").post("/api/plugins/sp5/zuordnung/vorschlaege/verwerfen").then()
                .statusCode(200).body("proposals.discarded", equalTo(List.of("shift:Z1")));
        json().body("{}").post("/api/plugins/sp5/zuordnung/vorschlaege/verwerfen").then().statusCode(400);
        // a page with an older copy of the settings saves: the discarded one stays, the other settings change
        // (the codes of this folder have no time range: without that rule, as 0.24.0)
        ((ObjectNode) s.putObject("proposals")).put("share", 50).put("ignoreUntimed", false).putArray("discarded");
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200)
                .body("proposals.share", equalTo(50)).body("proposals.discarded", equalTo(List.of("shift:Z1")));
        json().body("{}").post("/api/plugins/sp5/zuordnung/vorschlaege").then().statusCode(200)
                .body("shifts.find { it.code == 'Z1' }", equalTo(null)).body("discarded", equalTo(1))
                .body("shifts.find { it.code == 'M1' }.areaId", equalTo("TA"));
        given().post("/api/plugins/sp5/zuordnung/vorschlaege/zuruecksetzen").then().statusCode(200)
                .body("proposals.discarded", equalTo(List.of()));
        json().body("{}").post("/api/plugins/sp5/zuordnung/vorschlaege").then().statusCode(200)
                .body("shifts.find { it.code == 'Z1' }.kind", equalTo("ignored"));
        for (String[] bad : List.of(new String[] { "share", "0" }, new String[] { "share", "101" },
                new String[] { "minDuties", "-1" }, new String[] { "months", "1.5" },
                new String[] { "restWords", "[\"\"]" }, new String[] { "restWords", "\"Ersatzruhe\"" })) {
            ObjectNode b = settings("vorschlag");
            b.putObject("proposals").set(bad[0], mapper.readTree(bad[1]));
            json().body(b).put("/api/plugins/sp5/einstellungen").then().statusCode(400)
                    .body("params.field", equalTo("proposals." + bad[0]));
        }
    }

    @Test
    void aNoSetByHandForACompensatoryRestTypeOfTheFolderSurvivesTheNextTakeOver() throws Exception {
        // its own starting state: a whole day setting of U that another class stored stays through every take over
        // (#94), so it goes first, as at the end
        Map<String, Object> stored = given().get("/api/dataset").then().extract().jsonPath()
                .getMap("absenceTypes.find { it.code == 'U' }");
        if (stored != null && stored.get("wholeDay") != null) {
            Map<String, Object> without = new java.util.LinkedHashMap<>(stored);
            without.remove("wholeDay");
            long before = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
            json().header("If-Match", before).body(without).put("/api/dataset/absenceTypes/U").then().statusCode(200);
        }
        ObjectNode s = settings("ordner");
        ((ObjectNode) s.get("mapping")).set("compensatoryRestAbsences", mapper.readTree("[\"U\"]"));
        json().body(s).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        json().body("{\"month\":\"2027-01\",\"to\":null}").post("/api/import/plugin/sp5?replace=true").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.compensatoryRest", equalTo(true))
                .body("absenceTypes.find { it.code == 'U' }.wholeDay", equalTo(null));
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        Map<String, Object> type = new java.util.LinkedHashMap<>(given().get("/api/dataset").then().extract()
                .jsonPath().getMap("absenceTypes.find { it.code == 'U' }"));
        type.put("wholeDay", false);
        json().header("If-Match", revision).body(type).put("/api/dataset/absenceTypes/U").then().statusCode(200);
        for (String mode : List.of("keep", "replace")) {
            json().body("{\"month\":\"2027-01\",\"to\":null}").post("/api/import/plugin/sp5?" + mode + "=true")
                    .then().statusCode(200);
            given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.wholeDay", equalTo(false));
        }
        // back to the type without a setting, which later take overs in this database keep
        type.remove("wholeDay");
        revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        json().header("If-Match", revision).body(type).put("/api/dataset/absenceTypes/U").then().statusCode(200);
        given().get("/api/dataset").then().body("absenceTypes.find { it.code == 'U' }.wholeDay", equalTo(null));
    }

    @Test
    void aChangeOfTheSettingsWaitsForARestoreAndIsRefusedForTheCopyFromBeforeIt() throws Exception {
        json().body(settings("ordner")).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        ObjectNode change = settings("ordner");
        java.util.concurrent.CompletableFuture<Integer> save;
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            save = java.util.concurrent.CompletableFuture
                    .supplyAsync(() -> json().body(change).put("/api/plugins/sp5/einstellungen").statusCode());
            Thread.sleep(400);
            assertThat(save.isDone()).isFalse();
            // what the restore brings: a discarded proposal the change keeps (it reads the stored settings)
            Store.PluginRow row = store.plugin(Sp5Plugin.ID).orElseThrow();
            ObjectNode restored = (ObjectNode) mapper.readTree(row.settings());
            ((ObjectNode) restored.path("proposals")).putArray("discarded").add("aus-der-sicherung");
            store.savePluginSettings(Sp5Plugin.ID, row.settingsVersion(), mapper.writeValueAsString(restored));
        }
        // the copy it changes is from before the restore: refused, so nothing of the old state is written over the new one
        assertThat(save.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(409);
        assertThat(mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings()).path("proposals")
                .path("discarded").toString()).isEqualTo("[\"aus-der-sicherung\"]");
    }

    @Test
    void aSaveNeedsTheRevisionOfTheSettingsThePageRead() throws IOException {
        String seen = json().get("/api/plugins/sp5/einstellungen").then().statusCode(200).extract().path("revision");
        assertThat(seen).hasSize(24);
        ObjectNode body = settings("ordner");
        json().body(body.deepCopy().put("revision", "")).put("/api/plugins/sp5/einstellungen").then().statusCode(428)
                .body("code", equalTo("plugin.sp5.settingsRevisionMissing"));
        json().body(body.deepCopy().put("revision", seen)).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        // another window saved meanwhile: the copy of the first is refused and changes nothing
        json().body(settings("zeitspanne")).put("/api/plugins/sp5/einstellungen").then().statusCode(200);
        String stored = store.plugin(Sp5Plugin.ID).orElseThrow().settings();
        json().body(settings("ordner").put("revision", seen)).put("/api/plugins/sp5/einstellungen").then().statusCode(409)
                .body("code", equalTo("plugin.sp5.settingsChanged"));
        assertThat(store.plugin(Sp5Plugin.ID).orElseThrow().settings()).isEqualTo(stored);
    }

    @Test
    void aPluginWritesOnlyUnderTheLockAgainstARestore() {
        String before = store.plugin(Sp5Plugin.ID).orElseThrow().settings();
        ObjectNode changed = mapper.createObjectNode().put("root", "anders");
        // outside a request that changes data, e.g. in a GET: refused, nothing written
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> host.saveSettings(Sp5Plugin.ID, changed)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(store.plugin(Sp5Plugin.ID).orElseThrow().settings()).isEqualTo(before);
        store.writing(() -> {
            host.saveSettings(Sp5Plugin.ID, changed);
            return null;
        });
        assertThat(store.plugin(Sp5Plugin.ID).orElseThrow().settings()).contains("anders");
    }
}
