package app.dispofold.plugins.sp5;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.equalTo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;

import app.dispofold.plugins.sp5.port.PyCsv;
import app.dispofold.plugins.sp5.port.PyJson;
import app.dispofold.plugins.sp5.port.Sp5Export;
import app.dispofold.plugins.sp5.port.Sp5ExportTest;
import app.dispofold.store.Store;

/** A run without an import on the synthetic folder: its summary, report, the mapping's check and the comparison. */
@QuarkusTest
@TestProfile(Sp5Profile.class)
@TestSecurity(user = "planer", roles = "planner")
class Sp5RunTest {

    static final String RUN = "{\"month\":\"2027-01\",\"to\":null}";

    @Inject
    Store store;

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @Inject
    Sp5Runs runs;

    @Inject
    Sp5Plugin plugin;

    @BeforeAll
    static void folder() throws Exception {
        Path folder = Sp5Profile.ROOT.resolve("lauf");
        Files.createDirectories(folder);
        Sp5ExportTest.folder(folder);
    }

    @BeforeEach
    void on() throws Exception {
        store.setPluginEnabled(Sp5Plugin.ID, true);
        ObjectNode s = mapper.createObjectNode();
        s.put("root", Sp5Profile.ROOT.toString());
        s.put("path", "lauf");
        s.set("mapping", mapper.readTree(Sp5ExportTest.MAPPING));
        s.putObject("options").put("historyMonths", 1).put("mixMinDuties", 1);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
    }

    static RequestSpecification json() {
        return given().contentType(ContentType.JSON);
    }

    void sql(String statement) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate(statement);
        }
    }

    JsonNode post(String path, Object body) throws Exception {
        return mapper.readTree(json().body(body).post("/api/plugins/sp5/" + path).then().statusCode(200).extract()
                .asString());
    }

    JsonNode get(String path) throws Exception {
        return mapper.readTree(given().get("/api/plugins/sp5/" + path).then().statusCode(200).extract().asString());
    }

    @Test
    void aRunImportsNothingAndCountsWhatTheResultHolds() throws Exception {
        long revision = store.datasetState().revision();
        JsonNode summary = post("lauf", RUN);
        assertThat(store.datasetState().revision()).isEqualTo(revision);
        assertThat(summary.path("request").path("month").asText()).isEqualTo("2027-01");
        assertThat(summary.path("request").path("to").isNull()).isTrue();
        List<String> keys = new ArrayList<>();
        summary.path("request").path("options").fieldNames().forEachRemaining(keys::add);
        assertThat(keys).containsExactlyInAnyOrder("historyMonths", "areasFromHistory", "shiftsFromHistory",
                "demand", "mixMinDuties", "shiftMix", "hiddenShiftsMonths", "recentMonths", "nightsFair", "areaSource",
                "historyAreaDuties", "demandMax", "demandMin", "newAreaMonths", "newAreaDemand");
        assertThat(summary.path("request").path("options").path("historyMonths").asInt()).isEqualTo(1);
        assertThat(summary.path("months")).containsExactly(mapper.readTree("\"2027-01\""));
        assertThat(summary.path("ranAt").asText()).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ");
        assertThat(summary.path("corrections").asBoolean()).isEqualTo(store.baseline().isPresent());
        assertThat(get("lauf")).isEqualTo(summary);

        Map<String, byte[]> zip = Sp5PluginTest.unzip(json().body(RUN).post("/api/plugins/sp5/ergebnis").then()
                .statusCode(200).extract().asByteArray());
        JsonNode dataset = mapper.readTree(zip.get("dataset.json"));
        JsonNode period = dataset.path("periods").get(0);
        JsonNode counts = summary.path("counts");
        assertThat(counts.path("people").asInt()).isEqualTo(dataset.path("people").size()).isPositive();
        assertThat(counts.path("areas").asInt()).isEqualTo(dataset.path("areas").size());
        assertThat(counts.path("shifts").asInt()).isEqualTo(dataset.path("shifts").size());
        assertThat(counts.path("demandRules").asInt()).isEqualTo(dataset.path("demand").size());
        assertThat(counts.path("duties").asInt()).isEqualTo(period.path("fixed").size());
        assertThat(counts.path("previousDuties").asInt()).isEqualTo(period.path("previousDuties").size());
        assertThat(counts.path("absences").asInt()).isEqualTo(period.path("absences").size());
        String warnings = new String(zip.get("warnings.txt"), StandardCharsets.UTF_8);
        assertThat(counts.path("warnings").asInt()).isEqualTo(warnings.lines().count());
        String report = new String(zip.get("report.csv"), StandardCharsets.UTF_8);
        assertThat(counts.path("reportRows").asInt()).isEqualTo(report.split("\r\n").length - 1);
        assertThat(counts.path("corrections").asInt()).isEqualTo(Arrays.stream(report.split("\r\n"))
                .filter(l -> l.startsWith("korrektur;")).count());
    }

    @Test
    void theQuestionFileNamesTheOptionsOfTheMinimumOfTheDemand() throws Exception {
        post("lauf", RUN);
        Map<String, byte[]> zip = Sp5PluginTest.unzip(json().body(RUN).post("/api/plugins/sp5/ergebnis").then()
                .statusCode(200).extract().asByteArray());
        JsonNode question = mapper.readTree(zip.get("anfrage.json"));
        assertThat(question.path("wholeMinimum").isBoolean()).isTrue();
        assertThat(question.path("nightMinima").isBoolean()).isTrue();
    }

    @Test
    void theComparisonScriptNamesTheOptionsOfTheMinimumPerPost() throws Exception {
        try {
            org.junit.jupiter.api.Assumptions.assumeTrue(new ProcessBuilder("python3", "--version").start().waitFor() == 0);
        } catch (java.io.IOException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "no python3");
        }
        String line = "Mindestbedarf aus der Historie je Dienstplatz (ganz abgedeckt, Nachtfenster): nur Dispofold";
        assertThat(comparison("[\"--history-months\", \"1\"]")).contains(line);
        // the demand taken from SP5 itself has no such minimum: no such line
        assertThat(comparison("[\"--demand\", \"sp5\"]")).doesNotContain("Mindestbedarf aus der Historie");
        // groups of volunteers: the flag and the list are taken out for the Python export, which knows neither
        String printed = comparison("[]", Map.of("mapping.json", "{\"volunteerGroups\": [\"Team\"]}", "dataset.json",
                "{\n \"people\": [\n  {\n   \"id\": \"E1\",\n   \"volunteer\": true,\n   \"externalId\": \"1\"\n  }\n ]\n}\n"));
        assertThat(printed).contains("Freiwillige: 1 Personen aus den Gruppen der Freiwilligen");
    }

    /** What the comparison script prints for a result with these arguments, against an export program that fails. */
    private String comparison(String args) throws Exception {
        return comparison(args, Map.of());
    }

    private String comparison(String args, Map<String, String> files) throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("vergleich");
        java.nio.file.Path export = java.nio.file.Files.createDirectory(dir.resolve("export"));
        // an export program that ends at once: the lines before it are what is looked at
        java.nio.file.Files.writeString(export.resolve("sp5_export.py"), "import sys\nsys.exit(1)\n");
        java.nio.file.Path zip = dir.resolve("ergebnis.zip");
        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(zip))) {
            out.putNextEntry(new java.util.zip.ZipEntry("anfrage.json"));
            out.write(("{\"args\": " + args + ", \"wholeMinimum\": true, \"nightMinima\": true}")
                    .getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            for (Map.Entry<String, String> file : files.entrySet()) {
                out.putNextEntry(new java.util.zip.ZipEntry(file.getKey()));
                out.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        java.nio.file.Path script = java.nio.file.Path.of("../plugins/sp5/tools/sp5-vergleich.py").toAbsolutePath().normalize();
        Process p = new ProcessBuilder("python3", "-X", "utf8", script.toString(), "--ergebnis", zip.toString(),
                "--daten", dir.toString(), "--sp5-export", export.toString(), "--ausgabe", dir.resolve("v.txt").toString())
                .directory(dir.toFile()).redirectErrorStream(true).start();
        String printed = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return printed;
    }

    @Test
    void theReportIsTheRowsAndWarningsOfTheFiles() throws Exception {
        post("lauf", RUN);
        Map<String, byte[]> zip = Sp5PluginTest.unzip(json().body(RUN).post("/api/plugins/sp5/ergebnis").then()
                .statusCode(200).extract().asByteArray());
        JsonNode report = get("lauf/bericht");
        List<String> columns = new ArrayList<>();
        report.path("columns").forEach(c -> columns.add(c.asText()));
        assertThat(columns).hasSize(Sp5Export.REPORT_COLUMNS).isEqualTo(Sp5Export.REPORT_HEADER);
        // written back as the CSV writes them, the rows are the file
        StringBuilder csv = new StringBuilder();
        PyCsv.row(csv, columns);
        for (JsonNode row : report.path("rows")) {
            row.fields().forEachRemaining(e -> assertThat(e.getValue().asText()).isNotEmpty());
            PyCsv.row(csv, columns.stream().map(c -> row.path(c).asText("")).toList());
        }
        assertThat(report.path("rows").size()).isPositive();
        // not in the file: the names of the areas, for the ids the counts of the information show
        assertThat(report.path("areas").size()).isPositive();
        report.path("areas").forEach(a -> assertThat(a.path("name").asText()).isNotEmpty());
        assertThat(csv.toString().getBytes(StandardCharsets.UTF_8)).isEqualTo(zip.get("report.csv"));
        List<String> warnings = new ArrayList<>();
        report.path("warnings").forEach(w -> warnings.add(w.asText()));
        assertThat(warnings).isNotEmpty().containsExactlyElementsOf(
                new String(zip.get("warnings.txt"), StandardCharsets.UTF_8).lines().toList());

        byte[] file = given().get("/api/plugins/sp5/lauf/bericht.csv").then().statusCode(200)
                .contentType("text/csv; charset=utf-8")
                .header("Content-Disposition", "attachment; filename=\"dispofold-sp5-bericht-2027-01.csv\"")
                .extract().asByteArray();
        assertThat(file).isEqualTo(zip.get("report.csv"))
                .isEqualTo(Sp5Export.reportBytes(runs.last().result));
    }

    @Test
    void theImportOfARunLoadsOnlyThatRunUnchanged() throws Exception {
        sql("delete from dataset");
        JsonNode first = post("lauf", RUN);
        ObjectNode request = ((ObjectNode) first.path("request").deepCopy()).put("run", first.path("id").asText());
        json().body(request).post("/api/import/plugin/sp5/preview").then().statusCode(200);
        json().body(request).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);

        // another run since: the first one is no longer offered
        JsonNode second = post("lauf", RUN);
        json().body(request).post("/api/import/plugin/sp5/preview").then().statusCode(409)
                .body("code", equalTo("plugin.sp5.staleRun")).body("params.href", equalTo("#/uebernehmen/sp5/monat"));
        ObjectNode latest = ((ObjectNode) second.path("request").deepCopy()).put("run", second.path("id").asText());
        json().body(latest).post("/api/import/plugin/sp5/preview").then().statusCode(200);

        // the mapping changed since the run: neither its import nor its comparison without the corrections
        ObjectNode s = (ObjectNode) mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings());
        ((com.fasterxml.jackson.databind.node.ArrayNode) s.get("mapping").get("ignoreShifts")).add("Z9");
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        json().body(latest).post("/api/import/plugin/sp5/preview").then().statusCode(409)
                .body("code", equalTo("plugin.sp5.staleRun"));
        given().get("/api/plugins/sp5/vergleich?korrekturen=false").then().statusCode(409)
                .body("code", equalTo("plugin.sp5.staleRun"));
        // without a run id (the Daten page): read as it is now
        json().body(RUN).post("/api/import/plugin/sp5/preview").then().statusCode(200);
        sql("delete from dataset");
    }

    @Test
    void theImportOfARunWithOlderSettingsThatLackOptionsIsNotTakenForChangedOptions() throws Exception {
        sql("delete from dataset");
        // settings saved by an older version: options, but none of the later ones (filled with their defaults on reading)
        ObjectNode s = (ObjectNode) mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings());
        s.putObject("options").put("historyMonths", 1).put("mixMinDuties", 1).put("shiftMix", true).put("nightsFair", false);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        JsonNode stored = mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings()).path("options");
        assertThat(stored.has("areaSource") || stored.has("demandMax") || stored.has("newAreaDemand")).isFalse();
        JsonNode run = post("lauf", RUN);
        assertThat(run.path("request").path("options").has("areaSource")).isTrue();
        ObjectNode request = ((ObjectNode) run.path("request").deepCopy()).put("run", run.path("id").asText());
        json().body(request).post("/api/import/plugin/sp5/preview").then().statusCode(200);
        json().body(request).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        sql("delete from dataset");
    }

    @Test
    void theImportOfARunIsRefusedWhenAnOptionWasSavedSinceThoughTheRequestCarriesTheRunsOwnOptions() throws Exception {
        sql("delete from dataset");
        JsonNode run = post("lauf", RUN);
        ObjectNode request = ((ObjectNode) run.path("request").deepCopy()).put("run", run.path("id").asText());
        // an option saved under Für Fachleute → Einlesen after the browser asked for the run (its save still on the
        // way then): the request has the run's options, the stored ones are others now
        ObjectNode s = (ObjectNode) mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings());
        int months = run.path("request").path("options").path("historyMonths").asInt();
        ((ObjectNode) s.get("options")).put("historyMonths", months == 2 ? 3 : 2);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        json().body(request).post("/api/import/plugin/sp5/preview").then().statusCode(409)
                .body("code", equalTo("plugin.sp5.optionsChanged")).body("params.href", equalTo("#/uebernehmen/sp5/monat"));
        json().body(request).post("/api/import/plugin/sp5?replace=true").then().statusCode(409)
                .body("code", equalTo("plugin.sp5.optionsChanged"));
        // read again with the stored options: imported
        JsonNode again = post("lauf", RUN);
        ObjectNode latest = ((ObjectNode) again.path("request").deepCopy()).put("run", again.path("id").asText());
        json().body(latest).post("/api/import/plugin/sp5/preview").then().statusCode(200);
        sql("delete from dataset");
    }

    @Test
    void theLastRunSaysWhetherTheStoredSettingsStillReadWhatItShowed() throws Exception {
        assertThat(post("lauf", RUN).path("current").asBoolean()).isTrue();
        assertThat(get("lauf").path("current").asBoolean()).isTrue();

        // the mapping saved since (the tab Zuordnung, another session): no longer current, until read again
        ObjectNode s = (ObjectNode) mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings());
        ((ArrayNode) s.get("mapping").get("ignoreShifts")).add("Z9");
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        assertThat(get("lauf").path("current").asBoolean()).isFalse();
        assertThat(post("lauf", RUN).path("current").asBoolean()).isTrue();

        // an option saved since
        ((ObjectNode) s.get("options")).put("historyMonths", 2);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        assertThat(get("lauf").path("current").asBoolean()).isFalse();
        assertThat(post("lauf", RUN).path("current").asBoolean()).isTrue();

        // a corrections file loaded since (Daten übernehmen, Für Fachleute)
        byte[] file = "{\"format\": \"dispofold/corrections\", \"version\": 2, \"people\": {\"E999999\": {\"weeklyHours\": 20}}}"
                .getBytes(StandardCharsets.UTF_8);
        json().body(file).put("/api/data/corrections/loaded").then().statusCode(200);
        try {
            assertThat(get("lauf").path("current").asBoolean()).isFalse();
            assertThat(post("lauf", RUN).path("current").asBoolean()).isTrue();
        } finally {
            given().header("If-Match", given().get("/api/data/corrections/state").then().extract().jsonPath().getString("loaded"))
                    .delete("/api/data/corrections/loaded").then().statusCode(204);
        }
        assertThat(get("lauf").path("current").asBoolean()).isFalse();

        // the folder gone: not current, and still the run to show
        s.put("path", "nicht-da");
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        JsonNode gone = get("lauf");
        assertThat(gone.path("current").asBoolean(true)).isFalse();
        assertThat(gone.path("id").asText()).isNotEmpty();
    }

    @Test
    void theLastRunAnswersInTimeWhenTheFolderHangsAndReadsTheFolderOnceForABurstOfRequests() throws Exception {
        assertThat(post("lauf", RUN).path("current").asBoolean()).isTrue();
        Sp5Runs real = io.quarkus.arc.ClientProxy.unwrap(runs);
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.CountDownLatch hang = new java.util.concurrent.CountDownLatch(1);
        // a folder on a share that does not answer: its reading hangs until released (at most 10 s)
        real.readNow = asked -> {
            reads.incrementAndGet();
            try {
                hang.await(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return real.plugin.inputs(asked);
        };
        // another setting, so that nothing of before is reused
        ObjectNode s = (ObjectNode) mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings());
        ((ObjectNode) s.get("options")).put("recentMonths", 2);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        try {
            long start = System.nanoTime();
            JsonNode hanging = get("lauf");
            long waited = (System.nanoTime() - start) / 1_000_000;
            // within the deadline: neither current nor stale, the folder cannot be checked right now
            assertThat(waited).isLessThan(real.deadline.toMillis() + 2000);
            assertThat(hanging.has("current")).isTrue();
            assertThat(hanging.get("current").isNull()).isTrue();
            assertThat(hanging.path("id").asText()).isNotEmpty();
            // asked again meanwhile: the hanging reading is not started a second time
            get("lauf");
            assertThat(reads.get()).isEqualTo(1);
        } finally {
            hang.countDown();
            real.readNow = null;
        }
        // the folder answering again, read anew: one reading for a burst of requests
        assertThat(post("lauf", RUN).path("current").asBoolean()).isTrue();
        reads.set(0);
        real.readNow = asked -> {
            reads.incrementAndGet();
            return real.plugin.inputs(asked);
        };
        try {
            for (int i = 0; i < 4; i++) {
                assertThat(get("lauf").path("current").asBoolean()).isTrue();
            }
            assertThat(reads.get()).isLessThanOrEqualTo(1);
        } finally {
            real.readNow = null;
        }
    }

    @Test
    void theLastRunAnswersInTimeWhileItsReadingWithoutCorrectionsHangs() throws Exception {
        post("lauf", RUN);
        Sp5Runs real = io.quarkus.arc.ClientProxy.unwrap(runs);
        Sp5Runs.Run run = real.last();
        java.util.concurrent.CountDownLatch hang = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
        // as withoutCorrections holds the run while it reads from a share that does not answer
        Thread.ofPlatform().daemon().start(() -> {
            synchronized (run) {
                held.countDown();
                await(hang);
            }
        });
        held.await();
        real.readNow = asked -> {
            await(hang);
            return real.plugin.inputs(asked);
        };
        // another setting, so that nothing of before is reused
        ObjectNode s = (ObjectNode) mapper.readTree(store.plugin(Sp5Plugin.ID).orElseThrow().settings());
        ((ObjectNode) s.get("options")).put("recentMonths", 3);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        try {
            long start = System.nanoTime();
            assertThat(run.current()).isNull();
            assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(real.deadline.toMillis() + 2000);
        } finally {
            hang.countDown();
            real.readNow = null;
        }
    }

    /** Waits until released, at most 10 s. */
    private static void await(java.util.concurrent.CountDownLatch released) {
        try {
            released.await(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void theImportOfARunLoadsWhatTheRunShowedThoughAFileChangedInPlace() throws Exception {
        sql("delete from dataset");
        Path people = Sp5Profile.ROOT.resolve("lauf/5EMPL.DBF");
        byte[] before = Files.readAllBytes(people);
        java.nio.file.attribute.FileTime time = Files.getLastModifiedTime(people);
        JsonNode run = post("lauf", RUN);
        try {
            // one name changed in place: the same length, the same time of change
            byte[] old = "Muster".getBytes(StandardCharsets.UTF_16LE);
            byte[] changed = before.clone();
            int at = indexOf(before, old);
            assertThat(at).isPositive();
            System.arraycopy("Mustor".getBytes(StandardCharsets.UTF_16LE), 0, changed, at, old.length);
            Files.write(people, changed);
            Files.setLastModifiedTime(people, time);
            ObjectNode request = ((ObjectNode) run.path("request").deepCopy()).put("run", run.path("id").asText());
            json().body(request).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
            assertThat(store.dataset().orElseThrow().people()).extracting(p -> p.lastName()).contains("Muster")
                    .doesNotContain("Mustor");
        } finally {
            Files.write(people, before);
            Files.setLastModifiedTime(people, time);
            sql("delete from dataset");
        }
    }

    static int indexOf(byte[] data, byte[] part) {
        for (int i = 0; i + part.length <= data.length; i++) {
            if (Arrays.equals(data, i, i + part.length, part, 0, part.length)) {
                return i;
            }
        }
        return -1;
    }

    @Test
    void aGroupOfVolunteersMarksItsMembers() throws Exception {
        long without = volunteers(Sp5ExportTest.MAPPING);
        assertThat(without).isZero();
        ObjectNode marked = (ObjectNode) mapper.readTree(Sp5ExportTest.MAPPING);
        marked.set("volunteerGroups", mapper.readTree("[\"Team Annahme\"]"));
        long some = volunteers(mapper.writeValueAsString(marked));
        assertThat(some).isPositive();
        // a pattern that matches no group marks nobody
        marked.set("volunteerGroups", mapper.readTree("[\"Keine Gruppe\"]"));
        assertThat(volunteers(mapper.writeValueAsString(marked))).isZero();
    }

    private long volunteers(String mapping) throws Exception {
        ObjectNode s = mapper.createObjectNode();
        s.put("root", Sp5Profile.ROOT.toString());
        s.put("path", "lauf");
        s.set("mapping", mapper.readTree(mapping));
        s.putObject("options").put("historyMonths", 1).put("mixMinDuties", 1);
        store.savePluginSettings(Sp5Plugin.ID, 1, mapper.writeValueAsString(s));
        Map<String, byte[]> zip = Sp5PluginTest.unzip(json().body(RUN).post("/api/plugins/sp5/ergebnis").then()
                .statusCode(200).extract().asByteArray());
        long count = 0;
        for (JsonNode person : mapper.readTree(zip.get("dataset.json")).path("people")) {
            count += person.path("volunteer").asBoolean() ? 1 : 0;
        }
        return count;
    }

    @Test
    void aTooCostlyPatternIsAnErrorOfTheMappingPages() throws Exception {
        // twenty .* before an x: over the step budget on a group name of twelve characters
        ObjectNode costly = (ObjectNode) mapper.readTree(Sp5ExportTest.MAPPING);
        costly.set("groups", mapper.createArrayNode().add(mapper.createObjectNode()
                .put("match", "re:" + ".*".repeat(20) + "x").set("areaIds", mapper.createArrayNode().add("AN"))));
        json().body(costly).post("/api/plugins/sp5/zuordnung/codes").then().statusCode(400)
                .body("code", equalTo("plugin.sp5.failed"))
                .body("error", equalTo("Ein Muster der Zuordnung (re:) ist zu aufwendig für die Werte der Tabellen"));
    }

    @Test
    void optionsOfTheRequestOverrideTheSettingsAndTheImportLoadsTheSame() throws Exception {
        for (String[] bad : List.of(new String[] { "historyMonths", "25" }, new String[] { "demand", "\"plan\"" },
                new String[] { "shiftMix", "1" })) {
            json().body("{\"month\":\"2027-01\",\"options\":{\"" + bad[0] + "\":" + bad[1] + "}}")
                    .post("/api/plugins/sp5/lauf").then().statusCode(400).body("code", equalTo("plugin.sp5.setting"))
                    .body("params.field", equalTo(bad[0]));
        }
        json().body("{\"month\":\"2027-01\",\"options\":[]}").post("/api/plugins/sp5/lauf").then().statusCode(400)
                .body("code", equalTo("plugin.sp5.setting")).body("params.field", equalTo("options"));

        JsonNode summary = post("lauf", "{\"month\":\"2027-01\",\"options\":{\"demand\":\"sp5\",\"shiftMix\":false}}");
        JsonNode options = summary.path("request").path("options");
        assertThat(options.path("demand").asText()).isEqualTo("sp5");
        assertThat(options.path("shiftMix").asBoolean()).isFalse();
        assertThat(options.path("historyMonths").asInt()).isEqualTo(1);
        // the summary's request, given to the import, loads the dataset of the run
        assertThat(plugin.load(summary.path("request")).dataset()).isEqualTo(runs.last().dataset);
        Map<String, byte[]> zip = Sp5PluginTest.unzip(json().body(summary.path("request"))
                .post("/api/plugins/sp5/ergebnis").then().statusCode(200).extract().asByteArray());
        assertThat(mapper.readTree(zip.get("anfrage.json")).path("args").toString()).contains("\"--demand\",\"sp5\"",
                "\"--no-shift-mix\"");
        json().body(summary.path("request")).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        assertThat(mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString())
                .path("demand").size()).isEqualTo(runs.last().dataset.demand().size());
        // without options, the settings as they are
        assertThat(post("lauf", RUN).path("request").path("options").path("demand").asText()).isEqualTo("history");
    }

    @Test
    void theCheckNamesWhatTheImportWouldRefuse() throws Exception {
        assertThat(post("zuordnung/pruefen", Sp5ExportTest.MAPPING).path("errors").isEmpty()).isTrue();
        String bad = "{\"areas\": [{\"id\": \"AN\", \"name\": \"Annahme\"}], \"shifts\": [{\"areaId\": \"XX\"}],"
                + " \"groups\": [{\"match\": \"T*\", \"areaIds\": []}], \"ignoreShifts\": [\"re:*x\", 3],"
                + " \"extra\": true}";
        List<String> errors = new ArrayList<>();
        post("zuordnung/pruefen", bad).path("errors").forEach(e -> errors.add(e.asText()));
        assertThat(errors).hasSizeGreaterThan(3);
        // the problems the import names, in plain German
        assertThatThrownBy(() -> Sp5Export.validateMapping(PyJson.load(bad))).isInstanceOf(Sp5Export.Sp5Error.class)
                .hasMessage(String.join("; ", Sp5Export.mappingErrors(PyJson.load(bad))));
        assertThat(errors).isEqualTo(Sp5MappingText.plain(Sp5Export.mappingErrors(PyJson.load(bad))))
                .contains("Schichtregel 1: Das Muster fehlt.", "Gruppenregel 1: Es ist kein Bereich angekreuzt.");
        assertThat(post("zuordnung/pruefen", "[]").path("errors")).containsExactly(mapper.readTree(
                "\"Die Zuordnung muss ein JSON-Objekt sein, also mit { beginnen und mit } enden.\""));
        assertThat(post("zuordnung/pruefen", "{\"areas\": [], \"shifts\": [], \"groups\": []}").path("errors"))
                .containsExactly(mapper.readTree("\"Es ist noch kein Bereich eingetragen.\""));
    }

    @Test
    void codesSayWhichRuleMatches() throws Exception {
        JsonNode codes = post("zuordnung/codes", Sp5ExportTest.MAPPING);
        assertThat(codes.path("errors").isEmpty()).isTrue();
        // the people of the folder, every row of its table of employees (the run may leave some out)
        assertThat(codes.path("people").asInt()).isGreaterThanOrEqualTo(post("lauf", RUN).path("counts").path("people").asInt())
                .isPositive();
        assertThat(shift(codes, "A1")).isEqualTo(mapper.readTree("{\"sp5Id\": \"1\", \"code\": \"A1\", \"name\":"
                + " \"Dienst A1\", \"hidden\": false, \"result\": {\"kind\": \"rule\", \"index\": 0, \"areaId\":"
                + " \"AN\", \"category\": null}}"));
        assertThat(shift(codes, "N1").path("result").path("index").asInt()).isEqualTo(1);
        assertThat(shift(codes, "X2").path("result")).isEqualTo(mapper.readTree("{\"kind\":\"ignored\",\"index\":0}"));
        assertThat(shift(codes, "Q9").path("result")).isEqualTo(mapper.readTree("{\"kind\":\"none\"}"));
        assertThat(group(codes, "Team Annahme")).isEqualTo(mapper.readTree("{\"sp5Id\": \"1\", \"name\": \"Team "
                + "Annahme\", \"members\": 2, \"result\": {\"kind\": \"rule\", \"index\": 0, \"areaIds\": [\"AN\"]}}"));
        assertThat(group(codes, "Verwaltung").path("result"))
                .isEqualTo(mapper.readTree("{\"kind\":\"excluded\",\"index\":0}"));
        assertThat(group(codes, "Verwaltung").path("members").asInt()).isEqualTo(1);
        assertThat(codes.path("absenceTypes")).containsExactly(mapper.readTree("{\"sp5Id\": \"1\", \"code\": \"U\","
                + " \"name\": \"Urlaub\", \"result\": {\"kind\": \"none\"}}"));

        // an invalid pattern matches nothing; a group the rules leave is ignored; absences: ignored before rest
        ObjectNode other = (ObjectNode) mapper.readTree(Sp5ExportTest.MAPPING);
        other.set("shifts", mapper.readTree("[{\"match\": \"re:*x\", \"areaId\": \"AN\"}, 7, {\"match\": \"A*\","
                + " \"areaId\": \"AN\", \"category\": \"EARLY\"}]"));
        other.set("groups", mapper.readTree("[{\"match\": \"Keine\", \"areaIds\": [\"AN\"]}]"));
        other.remove("excludeGroups");
        other.set("ignoreGroups", mapper.readTree("[\"re:(\", \"Team*\"]"));
        other.set("compensatoryRestAbsences", mapper.readTree("[\"U\"]"));
        codes = post("zuordnung/codes", other);
        assertThat(codes.path("errors").size()).isEqualTo(3);
        assertThat(shift(codes, "A1").path("result")).isEqualTo(mapper.readTree("{\"kind\": \"rule\", \"index\": 2,"
                + " \"areaId\": \"AN\", \"category\": \"EARLY\"}"));
        assertThat(group(codes, "Team Annahme").path("result"))
                .isEqualTo(mapper.readTree("{\"kind\":\"ignored\",\"index\":1}"));
        assertThat(group(codes, "Verwaltung").path("result")).isEqualTo(mapper.readTree("{\"kind\":\"none\"}"));
        assertThat(codes.path("absenceTypes").get(0).path("result"))
                .isEqualTo(mapper.readTree("{\"kind\":\"compensatoryRest\",\"index\":0}"));
        other.set("ignoreAbsences", mapper.readTree("[\"X\", \"U\"]"));
        assertThat(post("zuordnung/codes", other).path("absenceTypes").get(0).path("result"))
                .isEqualTo(mapper.readTree("{\"kind\":\"ignored\",\"index\":1}"));
        // a group of volunteers is named by the group's own name, besides the rule that decides its areas
        other.set("volunteerGroups", mapper.readTree("[\"Nichts\", \"Verwaltung\"]"));
        codes = post("zuordnung/codes", other);
        assertThat(group(codes, "Verwaltung").path("volunteer").asInt()).isEqualTo(1);
        assertThat(group(codes, "Team Annahme").has("volunteer")).isFalse();
        // any JSON: nothing matches
        codes = post("zuordnung/codes", "[]");
        assertThat(codes.path("errors").size()).isEqualTo(1);
        assertThat(shift(codes, "A1").path("result")).isEqualTo(mapper.readTree("{\"kind\":\"none\"}"));
    }

    static JsonNode shift(JsonNode codes, String code) {
        for (JsonNode s : codes.path("shifts")) {
            if (s.path("code").asText().equals(code)) {
                return s;
            }
        }
        throw new AssertionError("no shift " + code);
    }

    static JsonNode group(JsonNode codes, String name) {
        for (JsonNode g : codes.path("groups")) {
            if (g.path("name").asText().equals(name)) {
                return g;
            }
        }
        throw new AssertionError("no group " + name);
    }

    static JsonNode person(JsonNode list, String id) {
        for (JsonNode p : list) {
            if (p.path("id").asText().equals(id)) {
                return p;
            }
        }
        return null;
    }

    @Test
    void comparedWithTheLastImportWithAndWithoutTheCorrections() throws Exception {
        sql("delete from dataset");
        post("lauf", RUN);
        given().get("/api/plugins/sp5/vergleich").then().statusCode(409).body("code", equalTo("plugin.sp5.noBaseline"));
        json().body(RUN).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        JsonNode same = get("vergleich");
        assertThat(same.path("against").asText()).isEqualTo("import");
        assertThat(same.path("corrections").asBoolean()).isTrue();
        assertThat(same.path("people").path("changed").isEmpty()).isTrue();
        assertThat(same.path("duties").isEmpty()).isTrue();
        assertThat(same.path("demand").isEmpty()).isTrue();
        same.path("counts").forEach(c -> assertThat(c.path("old")).as(c.path("section").asText())
                .isEqualTo(c.path("new")));

        // a change in Dispofold: in the run with the corrections, not in the run without them
        JsonNode d = mapper.readTree(given().get("/api/dataset").then().statusCode(200).extract().asString());
        JsonNode e1 = person(d.path("people"), "E1");
        ((ObjectNode) e1).put("weeklyHours", 12.5);
        json().header("If-Match", d.path("revision").asText()).body(e1).put("/api/dataset/people/E1").then()
                .statusCode(200);
        assertThat(post("lauf", RUN).path("corrections").asBoolean()).isTrue();
        JsonNode on = get("vergleich?korrekturen=true");
        JsonNode changed = person(on.path("people").path("changed"), "E1");
        assertThat(changed.path("name").asText()).isEqualTo("Muster Anna");
        assertThat(changed.path("fields")).containsExactly(mapper.readTree("{\"field\": \"weeklyHours\", \"old\":"
                + " 40.0, \"new\": 12.5}"));
        JsonNode off = get("vergleich?korrekturen=false");
        assertThat(off.path("corrections").asBoolean()).isFalse();
        assertThat(person(off.path("people").path("changed"), "E1")).isNull();

        // a person excluded in Dispofold: the run leaves her out, the import keeps her; no difference
        long revision = given().get("/api/dataset").then().extract().jsonPath().getLong("revision");
        json().header("If-Match", revision).body("true").put("/api/dataset/people/E2/excluded").then()
                .statusCode(200);
        post("lauf", RUN);
        json().body(RUN).post("/api/import/plugin/sp5?replace=true").then().statusCode(200);
        JsonNode excluded = get("vergleich");
        assertThat(person(excluded.path("people").path("removed"), "E2")).isNull();
        assertThat(excluded.path("people").path("changed").isEmpty()).isTrue();
        excluded.path("counts").forEach(c -> assertThat(c.path("old")).as(c.path("section").asText())
                .isEqualTo(c.path("new")));
        // the correction is not left for the other tests of this database
        sql("delete from dataset");
    }

    @Test
    void comparedWithAFile() throws Exception {
        post("lauf", RUN);
        ObjectNode old = mapper.valueToTree(runs.last().dataset);
        assertThat(person(old.path("people"), "E1")).isNotNull();
        ArrayNode people = (ArrayNode) old.path("people");
        ObjectNode e1 = (ObjectNode) person(people, "E1");
        ObjectNode gone = e1.deepCopy().put("id", "E99").put("lastName", "Fort").put("firstName", "Fritz");
        // E1 as the run has it (a change in Dispofold by another test may be applied as a correction)
        double hours = e1.path("weeklyHours").asDouble();
        e1.put("weeklyHours", hours + 1).put("shortName", "XX");
        people.removeAll();
        people.add(e1).add(gone);
        ObjectNode restriction = mapper.createObjectNode().put("personId", "E1").put("shiftId", "S1")
                .putNull("category").put("weekday", 2).put("kind", "NEVER").putNull("validFrom").putNull("validTo");
        old.putArray("restrictions").add(restriction).add(restriction.deepCopy());
        ObjectNode period = (ObjectNode) old.path("periods").get(0);
        int fixed = period.path("fixed").size();
        ((ArrayNode) period.path("fixed")).add(mapper.createObjectNode().put("personId", "E1")
                .put("date", "2027-01-07").put("shiftId", "S77")).add(mapper.createObjectNode().put("personId", "E1")
                .put("date", "2027-01-08").put("shiftId", "S1"));
        ObjectNode rule = (ObjectNode) old.path("demand").get(0);
        rule.put("min", rule.path("min").asInt() + 1);
        ((ArrayNode) old.path("demand")).add(mapper.createObjectNode().put("areaId", "AN").putNull("days")
                .put("date", "2027-01-06").put("from", "07:00").put("to", "08:00").put("min", 1).putNull("max"));

        JsonNode diff = mapper.readTree(json().body(old).post("/api/plugins/sp5/vergleich").then().statusCode(200)
                .extract().asString());
        assertThat(diff.path("against").asText()).isEqualTo("datei");
        assertThat(diff.path("counts").get(0)).isEqualTo(mapper.readTree("{\"section\": \"people\", \"old\": 2,"
                + " \"new\": " + runs.last().dataset.people().size() + "}"));
        assertThat(diff.path("counts")).contains(mapper.readTree("{\"section\": \"restrictions\", \"old\": 2,"
                + " \"new\": 0}"));
        assertThat(person(diff.path("people").path("removed"), "E99")).isEqualTo(mapper.readTree("{\"id\": \"E99\","
                + " \"name\": \"Fort Fritz\"}"));
        assertThat(diff.path("people").path("added").toString()).doesNotContain("\"E1\"");
        JsonNode changed = person(diff.path("people").path("changed"), "E1");
        assertThat(changed.path("fields")).containsExactly(
                mapper.readTree("{\"field\": \"shortName\", \"old\": \"XX\", \"new\": \"AM\"}"),
                mapper.createObjectNode().put("field", "weeklyHours").put("old", hours + 1).put("new", hours),
                mapper.readTree("{\"field\": \"restrictions\", \"added\": [], \"removed\": [" + restriction + ","
                        + restriction + "]}"));
        assertThat(diff.path("duties")).containsExactly(
                mapper.createObjectNode().put("month", "2027-01").put("areaId", "AN").put("old", fixed + 1)
                        .put("new", fixed),
                mapper.readTree("{\"month\": \"2027-01\", \"areaId\": null, \"old\": 1, \"new\": 0}"));
        JsonNode first = runs.last().dataset.demand().isEmpty() ? null : mapper.valueToTree(runs.last().dataset
                .demand().get(0));
        assertThat(diff.path("demand").toString()).contains("\"date\":\"2027-01-06\",\"from\":\"07:00\",\"to\":"
                + "\"08:00\",\"old\":[{\"min\":1,\"max\":null}],\"new\":[]");
        assertThat(diff.path("demand").toString()).contains("\"from\":" + first.path("from") + ",\"to\":"
                + first.path("to"));
        assertThat(diff.path("demand").size()).isEqualTo(2);

        // a file with a resting shift (version 3), one the run does not have
        ArrayNode shifts = (ArrayNode) old.path("shifts");
        int before = shifts.size();
        shifts.add(((ObjectNode) shifts.get(0)).deepCopy().put("id", "S99").put("resting", true));
        old.put("version", 3);
        assertThat(mapper.readTree(json().body(old).post("/api/plugins/sp5/vergleich").then().statusCode(200)
                .extract().asString()).path("counts")).contains(mapper.createObjectNode().put("section", "shifts")
                        .put("old", before).put("new", before));

        // a file with a demand rule for the day after (version 4), one the run does not have
        ArrayNode demand = (ArrayNode) old.path("demand");
        int rules = demand.size();
        demand.add(((ObjectNode) demand.get(0)).deepCopy().put("from", "05:00").put("to", "07:00").put("nextDay", true));
        old.put("version", 4);
        assertThat(mapper.readTree(json().body(old).post("/api/plugins/sp5/vergleich").then().statusCode(200)
                .extract().asString()).path("counts")).anySatisfy(c -> {
                    assertThat(c.path("section").asText()).isEqualTo("demand");
                    assertThat(c.path("old").asInt()).isEqualTo(rules + 1);
                });

        for (String bad : List.of("{}", "[1]", "kein JSON", "{\"format\": \"dispofold/korrekturen\"}",
                "{\"format\": \"dispofold/dataset\", \"version\": 1}",
                "{\"format\": \"dispofold/dataset\", \"version\": 5}",
                "{\"format\": \"dispofold/dataset\", \"version\": 2, \"people\": [null]}",
                "{\"format\": \"dispofold/dataset\", \"version\": 2, \"periods\": [{\"month\": \"2027-01\", \"fixed\": [null]}]}",
                "{\"format\": \"dispofold/dataset\", \"version\": 2, \"periods\": [{\"month\": \"2027-01\", \"absences\": [null]}]}")) {
            json().body(bad).post("/api/plugins/sp5/vergleich").then().statusCode(400)
                    .body("code", equalTo("plugin.sp5.dataset"));
        }
    }

    @Test
    void withoutARunThereIsNothingToShow() {
        runs.forget();
        for (String path : List.of("lauf", "lauf/bericht", "lauf/bericht.csv", "vergleich")) {
            given().get("/api/plugins/sp5/" + path).then().statusCode(404).body("code", equalTo("plugin.sp5.noRun"));
        }
        json().body("{}").post("/api/plugins/sp5/vergleich").then().statusCode(404)
                .body("code", equalTo("plugin.sp5.noRun"));
    }

    @Test
    @TestSecurity(user = "leser", roles = "viewer")
    void readersGetNoneOfTheNewRoutes() {
        for (String path : List.of("lauf", "zuordnung/pruefen", "zuordnung/codes", "vergleich")) {
            json().body("{}").post("/api/plugins/sp5/" + path).then().statusCode(403);
        }
        for (String path : List.of("lauf", "lauf/bericht", "lauf/bericht.csv", "vergleich",
                "vergleich?korrekturen=false")) {
            given().get("/api/plugins/sp5/" + path).then().statusCode(403);
        }
    }
}
