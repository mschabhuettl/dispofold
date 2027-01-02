package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.BooleanNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.api.FakeFacadeProfile;
import app.dispofold.model.Dataset;
import app.dispofold.model.HistoryEntry;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * Every backup and every dataset a release ever wrote stays readable. The files in {@code compat/} were written by the
 * releases in their names (tools/compat/make-fixture.py, compat/README.md), and so were the expected values next to
 * them: they are the answers of those releases, not of the code under test. A failure here means that users lose the
 * files they have; the files and the expected values must not be changed to make it pass.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class OldReleaseFilesTest {

    static final Path FILES = Path.of("src", "test", "resources", "compat");
    static final String BACKUP = ".dfsicherung";
    /** The password of the files: invented data only (tools/compat/make-fixture.py). */
    static final String PASSWORD = "Sicherung aus alten Zeiten";

    /** The fields compared per list: those every release has, named the same in tools/compat/make-fixture.py. */
    static final Map<String, List<String>> FIELDS = Map.ofEntries(
            Map.entry("areas", List.of("id", "name", "color")),
            Map.entry("shifts", List.of("id", "areaId", "code", "name", "start", "end", "category", "color",
                    "unpopular", "resting")),
            Map.entry("demand", List.of("areaId", "days", "date", "from", "to", "min", "max", "nextDay")),
            Map.entry("holidays", List.of("date", "name")),
            Map.entry("absenceTypes", List.of("code", "name", "reducesTarget", "chargesAccount", "compensatoryRest",
                    "color")),
            Map.entry("people", List.of("id", "firstName", "lastName", "shortName", "weeklyHours", "areaIds",
                    "hoursAccount", "compRestBalance", "familyRules", "externalId", "entryDate", "exitDate")),
            Map.entry("restrictions", List.of("personId", "shiftId", "category", "weekday", "kind", "validFrom",
                    "validTo")),
            Map.entry("history", List.of("personId", "month", "source", "nights", "weekendsWorked", "holidays",
                    "unpopular", "wishes", "wishesMet", "hours", "hoursAccountAfter", "compRestBalanceAfter",
                    "compRestUsed", "compRestEarned")),
            Map.entry("absences", List.of("personId", "date", "typeCode")),
            Map.entry("wishes", List.of("personId", "date", "kind", "shiftId")),
            Map.entry("fixed", List.of("personId", "date", "shiftId")),
            Map.entry("previousDuties", List.of("personId", "date", "shiftId")),
            Map.entry("assignments", List.of("personId", "date", "shiftId", "pinned")));

    @Inject
    DataSource dataSource;

    @Inject
    Store store;

    @Inject
    ObjectMapper mapper;

    @Inject
    RestoreSchema schema;

    @ConfigProperty(name = "dispofold.backup.auto-dir")
    Optional<Path> autoDir;

    @TempDir
    Path temp;

    byte[] initial;

    @BeforeEach
    void startWithoutData() throws Exception {
        initial = backup();
        RestoreTest.restore(emptyBackup(), PASSWORD).then().statusCode(200);
        given().get("/api/months").then().statusCode(200).body("", empty());
    }

    @AfterEach
    void leaveAsFound() throws Exception {
        RestoreTest.restore(initial, PASSWORD).then().statusCode(200);
        // every restore keeps the data it replaces; these are the test's own
        try (Stream<Path> s = Files.list(autoDir.orElseThrow())) {
            for (Path f : s.toList()) {
                Files.delete(f);
            }
        }
    }

    static List<String> backups() throws IOException {
        return files("backup-v", BACKUP);
    }

    static List<String> datasets() throws IOException {
        return files("dataset-v", ".json");
    }

    private static List<String> files(String prefix, String suffix) throws IOException {
        try (Stream<Path> s = Files.list(FILES)) {
            return s.map(f -> f.getFileName().toString())
                    .filter(f -> f.startsWith(prefix) && f.endsWith(suffix) && !f.endsWith(".expected.json"))
                    .map(f -> f.substring(0, f.length() - suffix.length())).sorted().toList();
        }
    }

    /** The version in a name like backup-v2-0.80.0. */
    private static int version(String name) {
        return Integer.parseInt(name.substring(name.indexOf("-v") + 2, name.lastIndexOf('-')));
    }

    /** So that no generation gets lost; a new one gets its file with the release that first writes it. */
    @Test
    void everyGenerationHasAFile() throws Exception {
        assertThat(new TreeSet<>(backups().stream().map(OldReleaseFilesTest::version).toList())).contains(1, 2, 3);
        assertThat(new TreeSet<>(datasets().stream().map(OldReleaseFilesTest::version).toList())).contains(2, 3, 4);
    }

    @ParameterizedTest
    @MethodSource("backups")
    void anOldBackupIsStillReadable(String name) throws Exception {
        byte[] file = Files.readAllBytes(FILES.resolve(name + BACKUP));
        JsonNode expected = expected(name);
        Map<String, Integer> rows = RestoreTest.check(file, PASSWORD).then().statusCode(200)
                .body("verified", is(true)).body("version", equalTo(version(name)))
                .body("program", equalTo(name.substring(name.lastIndexOf('-') + 1))).extract().path("tables");

        RestoreTest.restore(file, PASSWORD).then().statusCode(200);
        assertThat(everything(expected)).as("the data of %s after the restore", name).isEqualTo(expected);

        // what this version makes of them is a backup of the same generation with the same data
        byte[] again = backup();
        Map<String, Integer> rowsAgain = RestoreTest.check(again, PASSWORD).then().statusCode(200)
                .body("verified", is(true)).body("version", equalTo(version(name))).extract().path("tables");
        assertThat(rowsAgain).containsAllEntriesOf(rows);
        assertThat(datasetVersion(again)).isEqualTo(expected.path("version").asInt());
        RestoreTest.restore(emptyBackup(), PASSWORD).then().statusCode(200);
        RestoreTest.restore(again, PASSWORD).then().statusCode(200);
        assertThat(everything(expected)).as("the data of %s after a second backup and restore", name).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("datasets")
    void anOldDatasetIsStillImported(String name) throws Exception {
        String file = Files.readString(FILES.resolve(name + ".json"));
        assertThat(mapper.readTree(file).path("version").asInt()).isEqualTo(version(name));
        // the calls of the page Daten übernehmen: the preview, and the import that asks before it replaces inputs
        given().contentType(ContentType.JSON).body(file).post("/api/import/preview").then().statusCode(200);
        given().contentType(ContentType.JSON).body(file).post("/api/import/dataset?askLoss=true").then()
                .statusCode(200);
        assertThat(master()).as("the data of %s after the import", name).isEqualTo(expected(name));
        given().get("/api/dataset/export").then().statusCode(200).body("version", equalTo(version(name)));
    }

    /** Not from a release: the newest backup, sealed again under the version after the last one. */
    @Test
    void aBackupOfTheNextVersionIsRefusedAndChangesNothing() throws Exception {
        RestoreTest.restore(newest(), PASSWORD).then().statusCode(200);
        String before = rows();
        byte[] newer = sealedAs(BackupFile.VERSION_NEXT_DAY + 1);
        RestoreTest.check(newer, PASSWORD).then().statusCode(400).body("code", equalTo("backup.newer"));
        RestoreTest.restore(newer, PASSWORD).then().statusCode(400).body("code", equalTo("backup.newer"));
        assertThat(rows()).isEqualTo(before);
        // only the version stood in the way
        RestoreTest.check(sealedAs(BackupFile.VERSION_NEXT_DAY), PASSWORD).then().statusCode(200);
    }

    /** Not from a release: the newest dataset under the version after the last one. */
    @Test
    void aDatasetOfTheNextVersionIsRefusedAndChangesNothing() throws Exception {
        RestoreTest.restore(newest(), PASSWORD).then().statusCode(200);
        String before = rows();
        ObjectNode newer = (ObjectNode) mapper.readTree(FILES.resolve(datasets().getLast() + ".json").toFile());
        newer.put("version", Dataset.MAX_VERSION + 1);
        given().contentType(ContentType.JSON).body(newer.toString()).post("/api/import/dataset?replace=true").then()
                .statusCode(400).body("code", equalTo("import.invalid"))
                .body("errors.code", equalTo(List.of("import.version")));
        assertThat(rows()).isEqualTo(before);
    }

    private JsonNode expected(String name) throws IOException {
        return mapper.readTree(FILES.resolve(name + ".expected.json").toFile());
    }

    private static byte[] newest() throws IOException {
        return Files.readAllBytes(FILES.resolve(backups().getLast() + BACKUP));
    }

    /** What master() in tools/compat/make-fixture.py reads from the old release, the same way. */
    private ObjectNode master() throws Exception {
        JsonNode data = get("/api/dataset");
        ObjectNode result = mapper.createObjectNode();
        result.put("version", data.path("version").asInt());
        result.put("nextDayRules", (int) data.path("demand").valueStream().filter(r -> r.path("nextDay").asBoolean())
                .count());
        var resting = result.putArray("restingShifts");
        data.path("shifts").valueStream().filter(s -> s.path("resting").asBoolean())
                .forEach(s -> resting.add(s.path("id")));
        ObjectNode lists = result.putObject("lists");
        for (String list : List.of("areas", "shifts", "demand", "holidays", "absenceTypes", "people", "restrictions",
                "history")) {
            lists.put(list, digest(list, data.path(list)));
        }
        ObjectNode periods = result.putObject("periods");
        for (String month : List.of("2027-01", "2027-02")) {
            JsonNode period = get("/api/periods/" + month);
            ObjectNode inputs = periods.putObject(month);
            for (String list : List.of("absences", "wishes", "fixed", "previousDuties")) {
                inputs.put(list, digest(list, period.path(list)));
            }
        }
        return reread(result);
    }

    /**
     * What everything() in tools/compat/make-fixture.py reads from the old release, the same way; of the rules the
     * values {@code expected} names.
     */
    private JsonNode everything(JsonNode expected) throws Exception {
        ObjectNode result = master();
        result.set("changedSinceImport", get("/api/dataset").path("changedSinceImport"));
        JsonNode rules = get("/api/rules");
        ObjectNode values = result.putObject("rules");
        expected.path("rules").fieldNames().forEachRemaining(rule -> values.put(rule, text(rules.path(rule))));
        result.put("wishesWeight", rules.path("weights").path("wishes").asInt());
        result.put("corrections", text(get("/api/data/corrections").path("file").path("people")));
        result.put("closedMonth", digest("history", mapper.valueToTree(
                store.history().stream().filter(h -> HistoryEntry.PLAN.equals(h.source())).toList())));
        ObjectNode plans = result.putObject("plans");
        for (JsonNode month : get("/api/months")) {
            String id = month.path("month").asText();
            JsonNode plan = get("/api/plans/" + id).path("plan");
            plans.putObject(id).put("status", plan.path("status").asText()).put("score", plan.path("score").asText())
                    .put("assignments", digest("assignments", plan.path("assignments")));
        }
        return reread(result);
    }

    /** Number and SHA-256 of the entries, in no particular order. */
    private static String digest(String kind, JsonNode entries) throws Exception {
        List<String> lines = entries.valueStream()
                .map(e -> text(((ObjectNode) e.deepCopy()).retain(FIELDS.get(kind))) + "\n").sorted().toList();
        return lines.size() + " " + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(String.join("", lines).getBytes(StandardCharsets.UTF_8)));
    }

    /** A value as text; members of an object by name, without those that are null or false (the same as missing). */
    private static String text(JsonNode value) {
        if (value.isObject()) {
            return value.properties().stream().filter(e -> !e.getValue().isNull() && !e.getValue().equals(BooleanNode.FALSE))
                    .sorted(Map.Entry.comparingByKey()).map(e -> e.getKey() + "=" + text(e.getValue()))
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (value.isArray()) {
            return value.valueStream().map(OldReleaseFilesTest::text).collect(Collectors.joining(",", "[", "]"));
        }
        return value.isNumber() ? Double.toString(value.asDouble()) : value.asText();
    }

    /** Through text, so that numbers compare as those of a file. */
    private ObjectNode reread(ObjectNode node) throws IOException {
        return (ObjectNode) mapper.readTree(node.toString());
    }

    private JsonNode get(String path) throws IOException {
        return mapper.readTree(given().get(path).then().statusCode(200).extract().asString());
    }

    private static byte[] backup() {
        return given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                .statusCode(200).extract().asByteArray();
    }

    /** The version of the master data in a backup. */
    private int datasetVersion(byte[] file) throws Exception {
        AtomicReference<JsonNode> content = new AtomicReference<>();
        BackupFile.LIMITS.read(Files.write(temp.resolve("again" + BACKUP), file), PASSWORD, schema.programVersion(),
                (header, in) -> content.set(mapper.readTree(in.readAllBytes())));
        JsonNode table = content.get().path("tables").valueStream()
                .filter(t -> "dataset".equals(t.path("name").asText())).findFirst().orElseThrow();
        int doc = table.path("columns").valueStream().map(JsonNode::asText).toList().indexOf("doc");
        return mapper.readTree(table.path("rows").path(0).path(doc).asText()).path("version").asInt();
    }

    /** The data as they are now in a backup that says it has {@code version}. */
    private byte[] sealedAs(int version) throws Exception {
        byte[] content = rows().getBytes(StandardCharsets.UTF_8);
        TreeMap<String, Long> counts = new TreeMap<>();
        mapper.readTree(content).path("tables")
                .forEach(t -> counts.put(t.path("name").asText(), (long) t.path("rows").size()));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BackupFile.LIMITS.write(out, PASSWORD, new BackupFile.Header(Instant.parse("2027-01-02T08:00:00Z"), "9.0.0",
                schema.programVersion(), "server", counts, version), o -> o.write(content));
        return out.toByteArray();
    }

    /** Every row of every table of a backup, as its content. */
    private String rows() throws Exception {
        StringWriter out = new StringWriter();
        try (Connection c = dataSource.getConnection(); JsonGenerator g = mapper.createGenerator(out)) {
            BackupTables.dump(c, c.getSchema(), g);
        }
        return out.toString();
    }

    /** A backup of no data, see {@link RestoreTest#emptyBackup()}. */
    private byte[] emptyBackup() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            var tables = TestContent.tables(c, c.getSchema());
            return TestContent.file(PASSWORD, schema.programVersion(), tables, TestContent.empty(tables));
        }
    }
}
