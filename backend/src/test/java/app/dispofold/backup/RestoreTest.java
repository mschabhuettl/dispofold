package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;

import app.dispofold.api.FakeFacadeProfile;
import app.dispofold.api.FakePlanningFacade;
import app.dispofold.store.FailingConnections;
import app.dispofold.store.FailingConnections.Fault;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

/**
 * Restoring a full backup over the API, on the database of the test run (the CI runs it on PostgreSQL and on H2).
 * Every test leaves the data as it found them: it restores the backup taken before it.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class RestoreTest {

    static final String PASSWORD = "ein langes Passwort für die Sicherung";
    static final String MONTH = "2027-01";

    @Inject
    DataSource dataSource;

    @Inject
    ObjectMapper mapper;

    @Inject
    Store store;

    @Inject
    RestoreSchema schema;

    @Inject
    BackupService service;

    @Inject
    RestoreService restoreService;

    @ConfigProperty(name = "dispofold.backup.temp-dir")
    Path temp;

    @ConfigProperty(name = "dispofold.backup.auto-dir")
    Optional<Path> autoDir;

    byte[] initial;

    @BeforeEach
    void start() {
        given().post("/api/import/demo?replace=true").then().statusCode(anyOf(is(200), is(409)));
        initial = backup();
    }

    @AfterEach
    void leaveAsFound() throws Exception {
        RestoreService.failpoint = null;
        RestoreService.staged = null;
        RestoreService.stores = Files::getFileStore;
        BackupService.opener = Files::newOutputStream;
        io.quarkus.arc.ClientProxy.unwrap(restoreService).autoDir = autoDir;
        Store.writerWait = Store.WRITER_WAIT;
        BackupService.maxValue = BackupTables.MAX_VALUE;
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.analyzeMillis = 0;
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        restore(initial, PASSWORD).then().statusCode(200);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            if (Files.isDirectory(temp)) {
                try (Stream<Path> s = Files.list(temp)) {
                    assertThat(s.toList()).isEmpty();
                }
            }
        });
        assertThat(auxSchemas()).isZero();
        // every restore keeps the data it replaces; these are the test's own
        if (autoDir.isPresent() && Files.isDirectory(autoDir.get())) {
            try (Stream<Path> s = Files.list(autoDir.get())) {
                for (Path f : s.toList()) {
                    Files.delete(f);
                }
            }
        }
    }

    byte[] backup() {
        return given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                .statusCode(200).extract().asByteArray();
    }

    static Response restore(byte[] file, String password) {
        var request = given().contentType("application/octet-stream").body(file);
        if (password != null) {
            request = request.header(BackupResource.PASSWORD, BackupResourceTest.header(password));
        }
        return request.post("/api/backup/restore");
    }

    boolean solving() {
        return given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving");
    }

    long revision(String path) {
        return given().get(path).then().statusCode(200).extract().jsonPath().getLong("revision");
    }

    /** The rows of the real tables, the revisions left out (a restore raises them). */
    JsonNode tables() throws Exception {
        StringWriter out = new StringWriter();
        try (Connection c = dataSource.getConnection(); JsonGenerator g = mapper.createGenerator(out)) {
            BackupTables.dump(c, c.getSchema(), g);
        }
        JsonNode content = mapper.readTree(out.toString());
        for (JsonNode table : content.path("tables")) {
            ArrayNode columns = (ArrayNode) table.path("columns");
            for (int i = 0; i < columns.size(); i++) {
                if (columns.get(i).asText().endsWith("revision")) {
                    for (JsonNode row : table.path("rows")) {
                        ((ArrayNode) row).set(i, com.fasterxml.jackson.databind.node.NullNode.getInstance());
                    }
                }
            }
        }
        return content;
    }

    long count(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    long auxSchemas() throws Exception {
        return count("select count(*) from information_schema.schemata where lower(schema_name) = '"
                + RestoreSchema.SCHEMA + "'");
    }

    String periodBody() {
        String body = given().get("/api/periods/" + MONTH).then().statusCode(200).extract().asString();
        return body.replaceAll(",?\"revision\":[0-9]+", "");
    }

    /** A backup of no data: every table of the program's schema, with all its columns and no rows. */
    byte[] emptyBackup() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            var tables = TestContent.tables(c, c.getSchema());
            return TestContent.file(PASSWORD, schema.programVersion(), tables, TestContent.empty(tables));
        }
    }

    static final String EMPTY_PERIOD = "{\"month\":null,\"absences\":[],\"wishes\":[],\"fixed\":[],"
            + "\"previousDuties\":[]}";

    long put(String month, long ifMatch, int status) {
        return given().contentType(ContentType.JSON).header("If-Match", ifMatch).body(EMPTY_PERIOD)
                .put("/api/periods/" + month).then().statusCode(status).extract().jsonPath().getLong("revision");
    }

    @Test
    void theBackupsBeforeARestoreOfATestRunLieInItsOwnBuildFolder() {
        // not in the shared java.io.tmpdir: each test here removes them, also those of another run at the same time
        java.util.List<String> parts = new java.util.ArrayList<>();
        autoDir.orElseThrow().toAbsolutePath().normalize().forEach(part -> parts.add(part.toString()));
        assertThat(parts).as(autoDir.get().toString()).contains("target");
    }

    @Test
    void aPageOpenedBeforeTwoRestoresConflictsEvenAfterAnEmptyOne() throws Exception {
        byte[] file = backup();
        // a page holds the month at the revision of one more save
        long held = put(MONTH, revision("/api/periods/" + MONTH), 200);
        // the empty backup leaves no revision behind; the next restore still starts above every one handed out
        restore(emptyBackup(), PASSWORD).then().statusCode(200);
        restore(file, PASSWORD).then().statusCode(200);
        assertThat(revision("/api/periods/" + MONTH)).isGreaterThan(held);
        given().contentType(ContentType.JSON).header("If-Match", held).body(EMPTY_PERIOD).put("/api/periods/" + MONTH)
                .then().statusCode(409).body("code", equalTo("period.conflict"));
    }

    @Test
    void aMonthCreatedAgainAfterARestoreStartsAboveEveryRevisionBefore() throws Exception {
        String month = "2041-02";
        byte[] without = backup();
        long held = put(month, 0, 200);
        restore(without, PASSWORD).then().statusCode(200);
        given().get("/api/periods/" + month).then().body("revision", equalTo(0));
        // created again from no month: above the revision the page of the first one holds
        long again = put(month, 0, 200);
        assertThat(again).isGreaterThan(held);
        given().contentType(ContentType.JSON).header("If-Match", held).body(EMPTY_PERIOD).put("/api/periods/" + month)
                .then().statusCode(409).body("code", equalTo("period.conflict"));
    }

    @Test
    void aBackupBeforeTheRestoreThatFailsNamesItsCauseAndNothingChanges() throws Exception {
        byte[] file = backup();
        given().contentType(ContentType.JSON).header("If-Match", revision("/api/periods/" + MONTH))
                .body(periodBody()).put("/api/periods/" + MONTH).then().statusCode(200);
        JsonNode before = tables();
        long kept = autoBackups();
        // a stored value longer than a backup takes: the backup of the replaced data says so by its own code
        BackupService.maxValue = 10;
        restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("backup.valueTooLarge"))
                .body("params.maxValue", is(10));
        BackupService.maxValue = BackupTables.MAX_VALUE;
        assertThat(tables()).isEqualTo(before);
        assertThat(autoBackups()).isEqualTo(kept);
        assertThat(auxSchemas()).isZero();
    }

    @Test
    void aSystemThatCannotNameTheStoreOfTheFolderStillKeepsTheDataAndRestores() throws Exception {
        // a snap's mount namespace: Files.getFileStore says "Mount point not found" for any folder
        byte[] file = backup();
        long kept = autoBackups();
        RestoreService.stores = path -> {
            throw new java.io.IOException("Mount point not found");
        };
        restore(file, PASSWORD).then().statusCode(200).body("autoBackup", org.hamcrest.Matchers.notNullValue());
        assertThat(autoBackups()).isEqualTo(kept + 1);
    }

    @Test
    void onlyTheLastFiveBackupsBeforeARestoreAreKept() throws Exception {
        Path dir = autoDir.get();
        Files.createDirectories(dir);
        // only the files of this test, whatever ran before
        try (Stream<Path> s = Files.list(dir)) {
            for (Path f : s.toList()) {
                Files.delete(f);
            }
        }
        // five of the program, by name the other way round than by time, and one of another name, older than all
        java.util.List<Path> kept = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            // named as now (UTC, with Z) and as up to 0.82.0
            Path f = dir.resolve("Dispofold-Sicherung-2020-01-0" + (i + 1) + "-1200" + (i % 2 == 0 ? "Z" : "")
                    + "-vor-Wiederherstellen.dfsicherung");
            Files.writeString(f, "alt");
            Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime
                    .from(Instant.parse("2020-02-01T00:00:00Z").minus(Duration.ofDays(i))));
            kept.add(f);
        }
        Path other = dir.resolve("eigene-Sicherung.dfsicherung");
        Files.writeString(other, "eigen");
        Files.setLastModifiedTime(other, java.nio.file.attribute.FileTime.from(Instant.parse("2019-01-01T00:00:00Z")));
        String name = restore(backup(), PASSWORD).then().statusCode(200).extract().path("autoBackup");
        // the newest and the four next to it; the oldest by time goes, the file of another name stays
        assertThat(dir.resolve(name)).exists();
        assertThat(kept.get(4)).doesNotExist();
        for (Path f : kept.subList(0, 4)) {
            assertThat(f).exists();
        }
        assertThat(other).exists();
    }

    @Test
    void restoresTheDataOfTheBackup() throws Exception {
        // the rules stored with the value the test changes, whatever ran before (or nothing, on a new database)
        com.fasterxml.jackson.databind.node.ObjectNode stored = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(given().get("/api/rules").then().extract().asString());
        stored.put("minDailyRestHours", 11.0);
        given().contentType(ContentType.JSON).body(stored.toString()).put("/api/rules").then().statusCode(200);
        JsonNode saved = tables();
        long periods = count("select count(*) from period");
        byte[] file = backup();
        long flyway = count("select count(*) from \"flyway_schema_history\"");
        // changes after the backup
        String rules = given().get("/api/rules").then().extract().asString();
        given().contentType(ContentType.JSON).body(rules.replace("\"minDailyRestHours\":11.0",
                "\"minDailyRestHours\":12.0")).put("/api/rules").then().statusCode(200);
        given().contentType(ContentType.JSON).header("If-Match", revision("/api/periods/" + MONTH))
                .body(periodBody()).put("/api/periods/" + MONTH).then().statusCode(200);
        store.addPickedRoot("/restore-test/folder");
        assertThat(tables()).isNotEqualTo(saved);

        restore(file, PASSWORD).then().statusCode(200).body("format", equalTo(BackupFile.FORMAT))
                .body("verified", is(true)).body("schema", equalTo(schema.programVersion()))
                .body("tables.dataset", is(1)).body("tables.period", is((int) periods))
                .body("millis", greaterThanOrEqualTo(0));

        assertThat(tables()).isEqualTo(saved);
        given().get("/api/rules").then().body("minDailyRestHours", equalTo(11.0f));
        // what belongs to this computer and to the database itself stays
        assertThat(store.pickedRoots()).contains("/restore-test/folder");
        assertThat(count("select count(*) from \"flyway_schema_history\"")).isEqualTo(flyway);
    }

    @Test
    void pagesOpenBeforeTheRestoreConflictWhenTheySave() throws Exception {
        // as on a new database, whatever ran before: no rules stored yet; the test stores them before its backup
        sql("delete from rules");
        given().contentType(ContentType.JSON).body(given().get("/api/rules").then().extract().asString())
                .put("/api/rules").then().statusCode(200);
        byte[] file = backup();
        String rules = given().get("/api/rules").then().extract().asString();
        long rulesRevision = revision("/api/rules");
        long periodRevision = revision("/api/periods/" + MONTH);
        long datasetRevision = revision("/api/dataset");
        String period = periodBody();

        restore(file, PASSWORD).then().statusCode(200);

        // the restored revisions are above every revision a page can know
        assertThat(revision("/api/rules")).isGreaterThan(rulesRevision);
        assertThat(revision("/api/periods/" + MONTH)).isGreaterThan(periodRevision);
        assertThat(revision("/api/dataset")).isGreaterThan(datasetRevision);
        given().contentType(ContentType.JSON).body(rules).put("/api/rules").then().statusCode(409)
                .body("code", equalTo("rules.conflict"));
        given().contentType(ContentType.JSON).header("If-Match", periodRevision).body(period)
                .put("/api/periods/" + MONTH).then().statusCode(409).body("code", equalTo("period.conflict"));
        given().contentType(ContentType.JSON).header("If-Match", datasetRevision)
                .body(Map.of("id", "AN", "name", "Anders", "color", "#0F766E")).put("/api/dataset/areas/AN").then()
                .statusCode(409).body("code", equalTo("masterdata.conflict"));
        // "changed since the import" is kept
        JsonNode state = mapper.readTree(given().get("/api/dataset").then().extract().asString());
        assertThat(state.path("revision").asLong()).isGreaterThan(0);
    }

    @Test
    void aMonthThatComesBackConflictsWithAPageThatSawNone() {
        byte[] without = backup();
        String next = "2027-02";
        String empty = "{\"absences\":[],\"wishes\":[],\"fixed\":[],\"previousDuties\":[]}";
        given().contentType(ContentType.JSON).header("If-Match", 0).body(empty).put("/api/periods/" + next).then()
                .statusCode(200);
        byte[] with = backup();
        restore(without, PASSWORD).then().statusCode(200);
        // a page opened now sees no month (revision 0)
        given().get("/api/periods/" + next).then().statusCode(200).body("revision", is(0));
        restore(with, PASSWORD).then().statusCode(200);
        given().contentType(ContentType.JSON).header("If-Match", 0).body(empty).put("/api/periods/" + next).then()
                .statusCode(409);
    }

    @Test
    void anAbortedRestoreLeavesTheOldState() throws Exception {
        byte[] file = backup();
        given().contentType(ContentType.JSON).header("If-Match", revision("/api/periods/" + MONTH))
                .body(periodBody()).put("/api/periods/" + MONTH).then().statusCode(200);
        JsonNode before = tables();
        long revision = revision("/api/periods/" + MONTH);
        // after the old rows are deleted and before the new ones are in
        RestoreService.failpoint = () -> {
            throw new IllegalStateException("abort for the test");
        };
        restore(file, PASSWORD).then().statusCode(500).body("code", equalTo("backup.rolledBack"));
        RestoreService.failpoint = null;
        assertThat(tables()).isEqualTo(before);
        assertThat(revision("/api/periods/" + MONTH)).isEqualTo(revision);
        assertThat(auxSchemas()).isZero();
    }

    @Test
    void aWrongPasswordChangesNothing() throws Exception {
        byte[] file = backup();
        JsonNode before = tables();
        restore(file, "ein anderes langes Passwort").then().statusCode(400).body("code", equalTo("backup.password"));
        // the password of the backup as given, as a check takes it: also with characters a later Unicode assigns
        // (U+113C2 since 16.0; not assigned in Java 21), which a new backup refuses
        String later = new String(Character.toChars(0x113C2));
        assertThat(Character.getType(0x113C2)).isEqualTo(Character.UNASSIGNED);
        restore(file, "ein anderes langes Passwort" + later).then().statusCode(400)
                .body("code", equalTo("backup.password"));
        // no minimum, as in a check; without a password nothing opens the file
        restore(file, null).then().statusCode(400).body("code", equalTo("backup.password"));
        restore("keine Sicherung".getBytes(), PASSWORD).then().statusCode(400).body("code", equalTo("backup.invalid"));
        assertThat(tables()).isEqualTo(before);
        assertThat(auxSchemas()).isZero();
    }

    @Test
    void rowCountsOtherThanTheHeaderSaysAreRefused() throws Exception {
        JsonNode before = tables();
        Map<String, Long> counts = new TreeMap<>();
        for (JsonNode table : before.path("tables")) {
            counts.put(table.path("name").asText(), (long) table.path("rows").size());
        }
        counts.put("dataset", 2L);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BackupFile.LIMITS.write(out, PASSWORD, new BackupFile.Header(Instant.now(), "0.0.1", schema.programVersion(),
                "server", counts), content -> {
                    try (Connection c = dataSource.getConnection();
                            JsonGenerator g = mapper.getFactory().createGenerator(content)) {
                        BackupTables.dump(c, c.getSchema(), g);
                    } catch (java.sql.SQLException e) {
                        throw new java.io.IOException(e);
                    }
                });
        restore(out.toByteArray(), PASSWORD).then().statusCode(400).body("code", equalTo("backup.invalid"));
        assertThat(tables()).isEqualTo(before);
    }

    @Test
    void aRestoreWaitsOnlyAFewSecondsForARequestThatChangesData() throws Exception {
        byte[] file = backup();
        // a solve start reads the month, analyses it (slowly here) and saves: a request holding the lock longer than
        // a restore waits for it
        FakePlanningFacade.analyzeMillis = 15_000;
        FakePlanningFacade.analyzing = new CountDownLatch(1);
        CompletableFuture<Integer> solve = CompletableFuture.supplyAsync(() -> given().contentType(ContentType.JSON)
                .body("{}").post("/api/plans/" + MONTH + "/solve").statusCode());
        assertThat(FakePlanningFacade.analyzing.await(10, TimeUnit.SECONDS)).isTrue();
        restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("backup.busy"));
        assertThat(solve.get(30, TimeUnit.SECONDS)).isEqualTo(202);
        FakePlanningFacade.analyzeMillis = 0;
    }

    @Test
    void aRestoreWaitsForAShortRequestThatChangesData() throws Exception {
        byte[] file = backup();
        CountDownLatch writing = new CountDownLatch(1);
        CompletableFuture<Boolean> write = CompletableFuture.supplyAsync(() -> store.writingIn(store.generation(),
                () -> {
                    writing.countDown();
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
        assertThat(writing.await(10, TimeUnit.SECONDS)).isTrue();
        // the write ends within the wait: the restore goes on after it, not refused with busy
        restore(file, PASSWORD).then().statusCode(200);
        assertThat(write.get(10, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void aRequestThatChangesDataWaitsForARestoreOnlySoLongThenItIsAConflict() throws Exception {
        String rules = given().get("/api/rules").then().extract().asString();
        Store.writerWait = Duration.ofSeconds(1);
        CompletableFuture<io.restassured.response.ExtractableResponse<Response>> save;
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            save = CompletableFuture.supplyAsync(() -> given().contentType(ContentType.JSON).body(rules)
                    .put("/api/rules").then().extract());
            var answer = save.get(10, TimeUnit.SECONDS);
            assertThat(answer.statusCode()).isEqualTo(409);
            assertThat(answer.<String> path("code")).isEqualTo("data.restoring");
        }
        // nothing was saved: the revision is as before
        Store.writerWait = Store.WRITER_WAIT;
        given().contentType(ContentType.JSON).body(rules).put("/api/rules").then().statusCode(200);
    }

    @Test
    void requestsThatChangeDataWaitWhileARestoreHoldsTheLock() throws Exception {
        String rules = given().get("/api/rules").then().extract().asString();
        CompletableFuture<Integer> save;
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            save = CompletableFuture.supplyAsync(() -> given().contentType(ContentType.JSON).body(rules)
                    .put("/api/rules").statusCode());
            Thread.sleep(400);
            assertThat(save.isDone()).isFalse();
            // reading does not wait
            given().get("/api/rules").then().statusCode(200);
        }
        assertThat(save.get(10, TimeUnit.SECONDS)).isEqualTo(200);
    }

    @Test
    void aWindowThatSawThePlanAfterTheBackupCannotPinOrUnpinAfterTheRestore() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        byte[] file = backup();
        String old = given().get("/api/plans/" + MONTH).then().extract().jsonPath().getString("plan.updated");
        // the window pins everything: it shows (and holds the version of) the plan after that
        String shown = given().header("If-Match", old).post("/api/plans/" + MONTH + "/pin").then().statusCode(200)
                .extract().jsonPath().getString("updated");
        assertThat(shown).isNotEqualTo(old);
        restore(file, PASSWORD).then().statusCode(200);
        for (String action : new String[] { "pin", "unpin" }) {
            given().header("If-Match", shown).post("/api/plans/" + MONTH + "/" + action).then().statusCode(409)
                    .body("code", equalTo("plan.changed"));
        }
    }

    @Test
    void anExportReadsOnlyAfterARestoreThatHoldsTheLock() throws Exception {
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        CompletableFuture<String> export;
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            export = CompletableFuture.supplyAsync(() -> given().get("/api/plans/" + MONTH + "/export?format=json")
                    .then().statusCode(200).extract().path("status"));
            Thread.sleep(400);
            assertThat(export.isDone()).isFalse();
            // what a restore brings: here no plan for the month
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.executeUpdate("delete from plan where ym = '" + MONTH + "'");
            }
        }
        // the export notes that it was issued: it reads the plan after the restore, not before
        assertThat(export.get(10, TimeUnit.SECONDS)).isEqualTo("EMPTY");
    }

    @Test
    void aRequestThatChangesDataWaitsEvenWhereItEndsWithoutWriting() throws Exception {
        CompletableFuture<Integer> preview;
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            // the interceptor, not the store's write, holds it back: this request writes nothing
            preview = CompletableFuture.supplyAsync(() -> given().contentType(ContentType.JSON).body("{}")
                    .post("/api/plans/" + MONTH + "/swap/preview").statusCode());
            Thread.sleep(400);
            assertThat(preview.isDone()).isFalse();
        }
        assertThat(preview.get(10, TimeUnit.SECONDS)).isNotNull();
    }

    @Test
    void aRestoreIsRefusedWhileAPlanIsSolved() throws Exception {
        byte[] file = backup();
        JsonNode before = tables();
        FakePlanningFacade.solveMillis = 20_000;
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("backup.solving"));
        given().post("/api/plans/" + MONTH + "/stop").then().statusCode(200);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        assertThat(tables().path("tables").size()).isEqualTo(before.path("tables").size());
    }

    @Test
    void aPlanStillSolvedInTheBackupComesBackStopped() {
        FakePlanningFacade.solveMillis = 20_000;
        given().contentType(ContentType.JSON).body("{}").post("/api/plans/" + MONTH + "/solve").then()
                .statusCode(202);
        byte[] during = backup();
        given().post("/api/plans/" + MONTH + "/stop").then().statusCode(200);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());

        restore(during, PASSWORD).then().statusCode(200);
        given().get("/api/plans/" + MONTH).then().body("solving", is(false)).body("plan.status", equalTo("STOPPED"))
                .body("plan.stopReason", equalTo("RESTART"));
    }

    static Response check(byte[] file, String password) {
        return given().contentType("application/octet-stream")
                .header(BackupResource.PASSWORD, BackupResourceTest.header(password)).body(file)
                .post(BackupResource.CHECK);
    }

    long autoBackups() throws Exception {
        if (!Files.isDirectory(autoDir.get())) {
            return 0;
        }
        try (Stream<Path> s = Files.list(autoDir.get())) {
            return s.count();
        }
    }

    @Test
    void aBackupMadeWithDecomposedCharactersIsRestoredWithComposedOnesAndSoIsTheBackupBeforeIt() throws Exception {
        // twelve code points, in NFC the same bytes as six: the minimum holds for a new backup only
        String decomposed = "e\u0301".repeat(6);
        String composed = "\u00e9".repeat(6);
        assertThat(java.text.Normalizer.normalize(decomposed, java.text.Normalizer.Form.NFC)).isEqualTo(composed);
        byte[] file = given().contentType(ContentType.JSON).body(Map.of("password", decomposed)).post("/api/backup")
                .then().statusCode(200).extract().asByteArray();
        assertThat(autoDir).isPresent();
        String name = restore(file, composed).then().statusCode(200).extract().path("autoBackup");
        Path kept = autoDir.get().resolve(name);
        try {
            // the backup of the replaced data has the same password, in either form
            for (String password : java.util.List.of(decomposed, composed)) {
                check(Files.readAllBytes(kept), password).then().statusCode(200).body("verified", is(true));
            }
        } finally {
            Files.deleteIfExists(kept);
        }
    }

    @Test
    void aBackupOfAnotherWriterWithACharacterUnicode15DoesNotAssignIsRefusedBeforeAnythingChanges() throws Exception {
        // Dispofold makes no such backup (a new password has only characters of Unicode 15.0); another writer may
        String foreign = PASSWORD + new String(Character.toChars(0x113C2));
        assertThat(Character.getType(0x113C2)).isEqualTo(Character.UNASSIGNED);
        Path made = Files.createTempFile("fremd-", ".dfsicherung");
        byte[] file;
        try {
            service.write(made, foreign);
            file = Files.readAllBytes(made);
        } finally {
            Files.delete(made);
        }
        given().contentType(ContentType.JSON).header("If-Match", revision("/api/periods/" + MONTH))
                .body(periodBody()).put("/api/periods/" + MONTH).then().statusCode(200);
        JsonNode before = tables();
        long kept = autoBackups();
        // a check takes the password as given
        check(file, foreign).then().statusCode(200).body("verified", is(true));
        // a wrong one is wrong first; the right one opens the file, but the backup before the restore would not
        // stay readable with it
        restore(file, PASSWORD).then().statusCode(400).body("code", equalTo("backup.password"));
        restore(file, foreign).then().statusCode(400).body("code", equalTo("backup.passwordInvalid"));
        assertThat(tables()).isEqualTo(before);
        assertThat(autoBackups()).isEqualTo(kept);
        assertThat(auxSchemas()).isZero();
    }

    @Test
    void theDataBeforeARestoreAreKeptInABackupWithTheSamePassword() throws Exception {
        byte[] file = backup();
        // a value the backup does not have: the backup before the restore must hold it (written before the copy)
        com.fasterxml.jackson.databind.node.ObjectNode rules = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(given().get("/api/rules").then().extract().asString());
        double changed = rules.path("minDailyRestHours").asDouble() + 1;
        rules.put("minDailyRestHours", changed);
        given().contentType(ContentType.JSON).body(rules.toString()).put("/api/rules").then().statusCode(200);
        JsonNode before = tables();
        assertThat(autoDir).isPresent();

        String name = restore(file, PASSWORD).then().statusCode(200)
                .body("autoBackup", matchesPattern(
                        "Dispofold-Sicherung-\\d{4}-\\d{2}-\\d{2}-\\d{4}Z-vor-Wiederherstellen(-\\d+)?\\.dfsicherung"))
                .extract().path("autoBackup");
        Path kept = autoDir.get().resolve(name);
        try {
            assertThat(kept).exists();
            // it holds the data the restore replaced, under the password of the restored file
            restore(file, PASSWORD).then().statusCode(200);
            given().get("/api/rules").then().body("minDailyRestHours", equalTo((float) changed - 1));
            restore(Files.readAllBytes(kept), PASSWORD).then().statusCode(200);
            assertThat(tables()).isEqualTo(before);
            given().get("/api/rules").then().body("minDailyRestHours", equalTo((float) changed));
        } finally {
            Files.deleteIfExists(kept);
        }
    }

    @Test
    void aDatabaseUserWithoutTheRightToCreateASchemaIsAnsweredWithTheGrant() throws Exception {
        var config = org.eclipse.microprofile.config.ConfigProvider.getConfig();
        org.junit.jupiter.api.Assumptions.assumeTrue(
                config.getValue("quarkus.datasource.db-kind", String.class).startsWith("postgres"),
                "a right of PostgreSQL");
        byte[] file = backup();
        String role = "dispofold_nocreate_check";
        String database;
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            database = c.getCatalog();
            s.execute("drop role if exists " + role);
            s.execute("create role " + role + " login password 'synthetic-test-role'");
        }
        // the migrations of the auxiliary schema as a user of a database of its own who may only connect
        RestoreSchema.migrationLogin = new String[] { config.getValue("quarkus.datasource.jdbc.url", String.class),
                role, "synthetic-test-role" };
        try {
            given().contentType("application/octet-stream").header(BackupResource.PASSWORD,
                    BackupResourceTest.header(PASSWORD)).body(file).post(BackupResource.CHECK).then().statusCode(503)
                    .body("code", equalTo("backup.noCreateRight"))
                    .body("params.grant", equalTo("GRANT CREATE ON DATABASE " + RestoreSchema.ident(database)
                            + " TO " + role + ";"))
                    .body("error", org.hamcrest.Matchers.containsString("GRANT CREATE ON DATABASE"));
            assertThat(auxSchemas()).isZero();
        } finally {
            RestoreSchema.migrationLogin = null;
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.execute("drop role " + role);
            }
        }
    }

    @Test
    void aCheckReadsIntoTheAuxiliarySchemaAndLeavesTheRealTablesAsTheyWere() throws Exception {
        byte[] file = backup();
        long periods = count("select count(*) from period");
        given().contentType(ContentType.JSON).header("If-Match", revision("/api/periods/" + MONTH))
                .body(periodBody()).put("/api/periods/" + MONTH).then().statusCode(200);
        String before = everything();
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD,
                BackupResourceTest.header(PASSWORD)).body(file).post(BackupResource.CHECK).then().statusCode(200)
                .body("verified", is(true)).body("tables.period", is((int) periods))
                .body("millis", greaterThanOrEqualTo(0));
        assertThat(everything()).isEqualTo(before);
        assertThat(auxSchemas()).isZero();
    }

    /** Every row of the real tables with their revisions, and every column of the applied migrations. */
    String everything() throws Exception {
        StringWriter out = new StringWriter();
        try (Connection c = dataSource.getConnection(); JsonGenerator g = mapper.createGenerator(out)) {
            BackupTables.dump(c, c.getSchema(), g);
        }
        StringBuilder all = new StringBuilder(out.toString());
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery(
                        "select * from public.\"flyway_schema_history\" order by \"installed_rank\"")) {
            int n = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                all.append('\n');
                for (int i = 1; i <= n; i++) {
                    all.append(rs.getString(i)).append('|');
                }
            }
        }
        return all.toString();
    }

    @Test
    void aBackupBeforeTheRestoreThatCannotBeWrittenChangesNothing() throws Exception {
        byte[] file = backup();
        // a value the backup does not have, and the revisions with the floor: all of it stays
        changeRules();
        JsonNode before = rows();
        // its folder is a file
        Path notAFolder = Files.createTempFile(temp.getParent(), "kein-ordner-", ".txt");
        try {
            io.quarkus.arc.ClientProxy.unwrap(restoreService).autoDir = Optional.of(notAFolder);
            restore(file, PASSWORD).then().statusCode(500).body("code", equalTo("backup.autoFailed"));
            assertThat(rows()).isEqualTo(before);
            assertThat(auxSchemas()).isZero();
        } finally {
            io.quarkus.arc.ClientProxy.unwrap(restoreService).autoDir = autoDir;
            Files.deleteIfExists(notAFolder);
        }
    }

    @Test
    void withoutAFolderForItARestoreRunsWithoutABackupBefore() throws Exception {
        // the server's container: no writable data folder
        byte[] file = backup();
        long kept = autoBackups();
        io.quarkus.arc.ClientProxy.unwrap(restoreService).autoDir = Optional.empty();
        restore(file, PASSWORD).then().statusCode(200).body("autoBackup", nullValue());
        io.quarkus.arc.ClientProxy.unwrap(restoreService).autoDir = autoDir;
        assertThat(autoBackups()).isEqualTo(kept);
    }

    @Test
    void aSolveStartedWhileTheBackupIsLoadedRefusesTheRestore() throws Exception {
        byte[] file = backup();
        JsonNode before = tables();
        FakePlanningFacade.solveMillis = 20_000;
        // the solve starts after the first look at running solves and before the lock
        RestoreService.staged = () -> given().contentType(ContentType.JSON).body("{}")
                .post("/api/plans/" + MONTH + "/solve").then().statusCode(202);
        restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("backup.solving"));
        RestoreService.staged = null;
        given().post("/api/plans/" + MONTH + "/stop").then().statusCode(200);
        await().atMost(Duration.ofSeconds(20)).until(() -> !solving());
        assertThat(tables().path("tables").size()).isEqualTo(before.path("tables").size());
    }

    /** The rows of the real tables with their revisions, and the floor of the revisions. */
    JsonNode rows() throws Exception {
        StringWriter out = new StringWriter();
        try (Connection c = dataSource.getConnection(); JsonGenerator g = mapper.createGenerator(out)) {
            BackupTables.dump(c, c.getSchema(), g);
        }
        com.fasterxml.jackson.databind.node.ObjectNode rows = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(out.toString());
        rows.put("floor", count("select revision from revision_floor where id = 1"));
        return rows;
    }

    /** Saves the rules with one more hour of daily rest than stored; returns the hours saved. */
    double changeRules() throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode rules = (com.fasterxml.jackson.databind.node.ObjectNode) mapper
                .readTree(given().get("/api/rules").then().extract().asString());
        double changed = rules.path("minDailyRestHours").asDouble() + 1;
        rules.put("minDailyRestHours", changed);
        given().contentType(ContentType.JSON).body(rules.toString()).put("/api/rules").then().statusCode(200);
        return changed;
    }

    @Test
    void aBackupBeforeTheRestoreWithoutSpaceInItsFolderChangesNothing() throws Exception {
        // a folder on another file system without any space left (on Linux /proc takes nothing)
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(Path.of("/proc/self")), "Linux");
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        try {
            io.quarkus.arc.ClientProxy.unwrap(restoreService).autoDir = Optional.of(Path.of("/proc/self"));
            restore(file, PASSWORD).then().statusCode(503).body("code", equalTo("backup.noSpace"))
                    .body("params.path", equalTo("/proc/self"));
            assertThat(rows()).isEqualTo(before);
            assertThat(auxSchemas()).isZero();
        } finally {
            io.quarkus.arc.ClientProxy.unwrap(restoreService).autoDir = autoDir;
        }
    }

    @Test
    void aBackupBeforeTheRestoreWhoseTemporaryFileFailsNamesTheReasonAndChangesNothing() throws Exception {
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        for (String[] c : new String[][] { { "Input/output error", "backup.writeFailed" },
                { "Permission denied", "backup.noWriteRight" } }) {
            BackupService.opener = path -> new java.io.OutputStream() {
                @Override
                public void write(int b) throws java.io.IOException {
                    throw new java.io.IOException(c[0]);
                }
            };
            restore(file, PASSWORD).then().statusCode(503).body("code", equalTo(c[1]))
                    .body("params.path", equalTo(temp.toAbsolutePath().toString()));
            assertThat(rows()).isEqualTo(before);
            assertThat(auxSchemas()).isZero();
        }
        BackupService.opener = Files::newOutputStream;
    }

    @Test
    void rulesCreatedAgainAfterARestoreStartAboveEveryRevisionBefore() throws Exception {
        sql("delete from rules");
        byte[] without = backup();
        String rules = given().get("/api/rules").then().extract().asString();
        given().contentType(ContentType.JSON).body(rules).put("/api/rules").then().statusCode(200);
        long held = revision("/api/rules");
        String page = given().get("/api/rules").then().extract().asString();
        restore(without, PASSWORD).then().statusCode(200);
        assertThat(revision("/api/rules")).isZero();
        given().contentType(ContentType.JSON).body(rules).put("/api/rules").then().statusCode(200);
        assertThat(revision("/api/rules")).isGreaterThan(held);
        // the page that saw the first rules does not match the new ones
        given().contentType(ContentType.JSON).body(page).put("/api/rules").then().statusCode(409)
                .body("code", equalTo("rules.conflict"));
    }

    @Test
    void masterDataCreatedAgainAfterARestoreStartAboveEveryRevisionBefore() throws Exception {
        sql("delete from dataset");
        byte[] without = backup();
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        long held = revision("/api/dataset");
        restore(without, PASSWORD).then().statusCode(200);
        assertThat(revision("/api/dataset")).isZero();
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        assertThat(revision("/api/dataset")).isGreaterThan(held);
        given().contentType(ContentType.JSON).header("If-Match", held)
                .body(Map.of("id", "AN", "name", "Anders", "color", "#0F766E")).put("/api/dataset/areas/AN").then()
                .statusCode(409).body("code", equalTo("masterdata.conflict"));
    }

    @Test
    void masterDataFirstSavedByAnEditAfterARestoreStartAboveEveryRevisionBefore() throws Exception {
        sql("delete from dataset");
        byte[] without = backup();
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        long held = revision("/api/dataset");
        app.dispofold.model.Dataset demo = store.dataset().orElseThrow();
        restore(without, PASSWORD).then().statusCode(200);
        assertThat(revision("/api/dataset")).isZero();
        // The API edits only master data there are (409 dataset.missing), so it never reaches this case; the test
        // calls the store's save of an edit directly.
        synchronized (Store.DATASET_LOCK) {
            assertThat(store.saveDataset(demo, Store.Ids.empty(), false)).isGreaterThan(held);
        }
        // the master data as other tests expect them
        given().post("/api/import/demo?replace=true").then().statusCode(200);
    }

    @Test
    void anErrorAfterTheDeleteCommitsNothing() throws Exception {
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        java.util.List<Long> counts = freshCounts();
        try {
            RestoreService.failpoint = () -> {
                throw new FailingConnections.InjectedError("after the delete");
            };
            restore(file, PASSWORD).then().statusCode(500);
        } finally {
            RestoreService.failpoint = null;
        }
        assertThat(freshCounts()).isEqualTo(counts);
        assertThat(rows()).isEqualTo(before);
    }

    /**
     * Shows that the connection of a failed load into the auxiliary schema is closed when its rollback fails (its
     * session ends). It does not show anything about the data, which a check does not write. With a plain rollback in
     * RestoreSchema.build it turned red (measured in a review).
     */
    @Test
    void aCheckWhoseLoadAndRollbackFailDropsTheConnection() throws Exception {
        byte[] file = backup();
        RestoreSchema real = io.quarkus.arc.ClientProxy.unwrap(schema);
        DataSource was = real.dataSource;
        try {
            real.dataSource = failing(was, Fault.BATCH, Fault.ROLLBACK_BEFORE);
            check(file, PASSWORD).then().statusCode(500);
        } finally {
            real.dataSource = was;
        }
        assertThat(broken).isNotEmpty();
        for (long s : broken) {
            await("session " + s + " of the connection whose rollback failed").atMost(Duration.ofSeconds(10))
                    .until(() -> !alive(s));
        }
    }

    @Test
    void aCheckWhoseLoadThrowsAnErrorRollsBack() throws Exception {
        byte[] file = backup();
        RestoreSchema real = io.quarkus.arc.ClientProxy.unwrap(schema);
        DataSource was = real.dataSource;
        int before = FailingConnections.rollbacks.get();
        try {
            real.dataSource = failing(was, Fault.BATCH_ERROR);
            check(file, PASSWORD).then().statusCode(500);
        } finally {
            real.dataSource = was;
        }
        assertThat(FailingConnections.rollbacks.get()).isGreaterThan(before);
    }

    @Test
    void anErrorThatTheRollbackThrowsAgainCommitsNothing() throws Exception {
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        java.util.List<Long> counts = freshCounts();
        RestoreService real = io.quarkus.arc.ClientProxy.unwrap(restoreService);
        DataSource was = real.dataSource;
        FailingConnections.same = new FailingConnections.InjectedError("the same");
        try {
            real.dataSource = failing(was, Fault.ROLLBACK_SAME);
            RestoreService.failpoint = () -> {
                throw FailingConnections.same;
            };
            restore(file, PASSWORD).then().statusCode(500);
        } finally {
            real.dataSource = was;
            RestoreService.failpoint = null;
        }
        assertThat(freshCounts()).isEqualTo(counts);
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void aRestoreWhoseStatementDoesNotCloseChangesNothingAndSaysSo() throws Exception {
        // committed first, the data would be restored although the answer is a failure
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        java.util.List<Long> counts = freshCounts();
        RestoreService real = io.quarkus.arc.ClientProxy.unwrap(restoreService);
        DataSource was = real.dataSource;
        try {
            real.dataSource = failing(was, Fault.CLOSE_AFTER_WRITE);
            restore(file, PASSWORD).then().statusCode(500);
        } finally {
            real.dataSource = was;
        }
        assertThat(freshCounts()).isEqualTo(counts);
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void aRestoreWhoseCommitAnswerIsLostSaysTheOutcomeIsUnknown() throws Exception {
        byte[] file = backup();
        RestoreService real = io.quarkus.arc.ClientProxy.unwrap(restoreService);
        DataSource was = real.dataSource;
        try {
            real.dataSource = failing(was, Fault.COMMIT_LOST);
            restore(file, PASSWORD).then().statusCode(500).body("code", equalTo("data.outcomeUnknown"));
        } finally {
            real.dataSource = was;
        }
    }

    @Test
    void aCheckWhoseLoadRollbackAndCloseFailDoesNotSayTheOutcomeOfTheDataIsUnknown() throws Exception {
        byte[] file = backup();
        JsonNode before = rows();
        RestoreSchema real = io.quarkus.arc.ClientProxy.unwrap(schema);
        DataSource was = real.dataSource;
        try {
            // only the auxiliary schema was written: the data are known to be as they were
            real.dataSource = failing(was, Fault.BATCH, Fault.ROLLBACK_BEFORE, Fault.DISCARD);
            check(file, PASSWORD).then().statusCode(500).body(not(containsString("data.outcomeUnknown")));
        } finally {
            real.dataSource = was;
        }
        assertThat(rows()).isEqualTo(before);
    }

    /** The rules stored as they are read (on a new database: stored at all). */
    void saveRules() {
        given().contentType(ContentType.JSON).body(given().get("/api/rules").then().extract().asString())
                .put("/api/rules").then().statusCode(200);
    }

    @Test
    void aSaveReachesTheLimitItself() throws Exception {
        month();
        try {
            sql("update period set revision = " + (RestoreSchema.MAX_REVISION - 1) + " where ym = '" + MONTH + "'");
            assertThat(put(MONTH, RestoreSchema.MAX_REVISION - 1, 200)).isEqualTo(RestoreSchema.MAX_REVISION);
        } finally {
            sql("update period set revision = 1 where ym = '" + MONTH + "'");
        }
    }

    @Test
    void aFloorAtTheLimitAloneRefusesARestore() throws Exception {
        byte[] file = backup();
        long floor = floor();
        try {
            sql("update revision_floor set revision = " + RestoreSchema.MAX_REVISION + " where id = 1");
            JsonNode before = rows();
            long kept = autoBackups();
            restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("data.revisionLimit"));
            assertThat(rows()).isEqualTo(before);
            assertThat(autoBackups()).isEqualTo(kept);
        } finally {
            sql("update revision_floor set revision = " + floor + " where id = 1");
        }
    }

    @Test
    void rulesAndMasterDataAtTheLimitAreNotSaved() throws Exception {
        saveRules();
        try {
            sql("update rules set revision = " + RestoreSchema.MAX_REVISION + " where id = 1");
            given().contentType(ContentType.JSON).body(given().get("/api/rules").then().extract().asString())
                    .put("/api/rules").then().statusCode(409).body("code", equalTo("data.revisionLimit"));
            sql("update dataset set revision = " + RestoreSchema.MAX_REVISION);
            JsonNode before = rows();
            // the edit of master data and the import
            given().contentType(ContentType.JSON).header("If-Match", RestoreSchema.MAX_REVISION)
                    .body(Map.of("id", "AN", "name", "Anders", "color", "#0F766E")).put("/api/dataset/areas/AN")
                    .then().statusCode(409).body("code", equalTo("data.revisionLimit"));
            given().post("/api/import/demo?replace=true").then().statusCode(409)
                    .body("code", equalTo("data.revisionLimit"));
            assertThat(rows()).isEqualTo(before);
        } finally {
            sql("update rules set revision = 1 where id = 1");
            sql("update dataset set revision = 1, imported_revision = 1");
        }
    }

    @Test
    void aRestoreWhoseAuxiliarySchemaCannotBeDroppedStillAnswersAndTheNextOneWorks() throws Exception {
        byte[] file = backup();
        RestoreSchema real = io.quarkus.arc.ClientProxy.unwrap(schema);
        DataSource was = real.dataSource;
        try {
            // the drop before loading works, the one after the restore fails
            real.dataSource = failing(was, Fault.DROP_AFTER_FIRST);
            restore(file, PASSWORD).then().statusCode(200);
        } finally {
            real.dataSource = was;
        }
        assertThat(auxSchemas()).isOne();
        // the next one drops what was left before it loads
        restore(file, PASSWORD).then().statusCode(200);
        assertThat(auxSchemas()).isZero();
    }

    /** The month {@link #MONTH} stored, whatever ran before. */
    void month() {
        put(MONTH, revision("/api/periods/" + MONTH), 200);
    }

    @Test
    void aBackupOfARevisionAboveTheLimitIsRefused() throws Exception {
        month();
        try {
            sql("update period set revision = " + (RestoreSchema.MAX_REVISION + 1) + " where ym = '" + MONTH + "'");
            given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                    .statusCode(409).body("code", equalTo("data.revisionLimit"))
                    .body("params.max", equalTo(RestoreSchema.MAX_REVISION));
        } finally {
            sql("update period set revision = 1 where ym = '" + MONTH + "'");
        }
    }

    @Test
    void olderBackupsBeforeARestoreStayWhenItFails() throws Exception {
        Path dir = autoDir.get();
        Files.createDirectories(dir);
        try (Stream<Path> s = Files.list(dir)) {
            for (Path f : s.toList()) {
                Files.delete(f);
            }
        }
        java.util.List<Path> older = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Path f = dir.resolve("Dispofold-Sicherung-2020-01-0" + (i + 1) + "-1200-vor-Wiederherstellen.dfsicherung");
            Files.writeString(f, "alt " + i);
            Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime
                    .from(Instant.parse("2020-02-01T00:00:00Z").minus(Duration.ofDays(i))));
            older.add(f);
        }
        RestoreService.failpoint = () -> {
            throw new IllegalStateException("abort for the test");
        };
        restore(backup(), PASSWORD).then().statusCode(500);
        RestoreService.failpoint = null;
        // the data did not change: no older state goes for a copy of them
        for (Path f : older) {
            assertThat(f).exists();
        }
        assertThat(autoBackups()).isEqualTo(6);
    }

    @Test
    void aRestoreWhoseRollbackFailsAnswersWithItsOwnFailureAndChangesNothing() throws Exception {
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        RestoreService real = io.quarkus.arc.ClientProxy.unwrap(restoreService);
        DataSource was = real.dataSource;
        try {
            real.dataSource = failing(was, Fault.ROLLBACK_AFTER);
            // a failure with an answer of its own, so that the answer shows which failure it is
            RestoreService.failpoint = () -> {
                throw new Store.RestoringException();
            };
            restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("data.restoring"));
        } finally {
            real.dataSource = was;
            RestoreService.failpoint = null;
        }
        assertThat(rows()).isEqualTo(before);
    }

    @Test
    void aCheckWhoseAuxiliarySchemaCannotBeDroppedStillAnswers() throws Exception {
        byte[] file = backup();
        RestoreSchema real = io.quarkus.arc.ClientProxy.unwrap(schema);
        DataSource was = real.dataSource;
        try {
            // the drop before loading works, the one after it fails
            real.dataSource = failing(was, Fault.DROP_AFTER_FIRST);
            check(file, PASSWORD).then().statusCode(200).body("verified", is(true));
        } finally {
            real.dataSource = was;
            schema.drop();
        }
    }

    /** The database sessions of the connections whose rollback failed before taking back (see {@link #failing}). */
    final java.util.List<Long> broken = new java.util.concurrent.CopyOnWriteArrayList<>();

    DataSource failing(DataSource real, Fault... faults) {
        return FailingConnections.failing(real, broken, faults);
    }

    boolean alive(long id) throws Exception {
        return FailingConnections.alive(id);
    }

    /** The rows of the tables with revisions and of the plans, counted over a connection of its own. */
    static java.util.List<Long> freshCounts() throws java.sql.SQLException {
        java.util.List<Long> counts = new java.util.ArrayList<>();
        for (String table : java.util.List.of("period", "rules", "dataset", "plan")) {
            counts.add(FailingConnections.freshCount("select count(*) from " + table));
        }
        return counts;
    }

    @Test
    void aRollbackThatFailsBeforeTakingBackDropsTheConnectionAndTheDataStay() throws Exception {
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        java.util.List<Long> counts = freshCounts();
        RestoreService real = io.quarkus.arc.ClientProxy.unwrap(restoreService);
        DataSource was = real.dataSource;
        try {
            real.dataSource = failing(was, Fault.ROLLBACK_BEFORE);
            RestoreService.failpoint = () -> {
                throw new Store.RestoringException();
            };
            restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("data.restoring"));
        } finally {
            real.dataSource = was;
            RestoreService.failpoint = null;
        }
        // given back as it was, the pool would commit the deleted rows when it turns auto-commit on again
        assertThat(freshCounts()).isEqualTo(counts);
        assertThat(rows()).isEqualTo(before);
        assertThat(broken).isNotEmpty();
        for (long s : broken) {
            // a closed connection's session ends on the server soon after
            await("session " + s + " of the connection whose rollback failed").atMost(Duration.ofSeconds(10))
                    .until(() -> !alive(s));
        }
    }

    @Test
    void aConnectionThatFailsWhileCopyingIsDroppedAndTheDataStay() throws Exception {
        byte[] file = backup();
        changeRules();
        JsonNode before = rows();
        java.util.List<Long> counts = freshCounts();
        RestoreService real = io.quarkus.arc.ClientProxy.unwrap(restoreService);
        DataSource was = real.dataSource;
        try {
            real.dataSource = failing(was, Fault.INSERT, Fault.ROLLBACK_BEFORE);
            restore(file, PASSWORD).then().statusCode(500);
        } finally {
            real.dataSource = was;
        }
        assertThat(freshCounts()).isEqualTo(counts);
        assertThat(rows()).isEqualTo(before);
        assertThat(broken).isNotEmpty();
        for (long s : broken) {
            // a closed connection's session ends on the server soon after
            await("session " + s + " of the connection whose rollback failed").atMost(Duration.ofSeconds(10))
                    .until(() -> !alive(s));
        }
    }

    @Test
    void whenClosingTheConnectionFailsTooTheAnswerSaysTheOutcomeIsUnknownAndThePoolCommitsTheDelete() throws Exception {
        byte[] file = backup();
        java.util.List<Long> counts = freshCounts();
        RestoreService real = io.quarkus.arc.ClientProxy.unwrap(restoreService);
        DataSource was = real.dataSource;
        try {
            real.dataSource = failing(was, Fault.ROLLBACK_BEFORE, Fault.DISCARD);
            RestoreService.failpoint = () -> {
                throw new Store.RestoringException();
            };
            restore(file, PASSWORD).then().statusCode(500).body("code", equalTo("data.outcomeUnknown"));
        } finally {
            real.dataSource = was;
            RestoreService.failpoint = null;
        }
        // what "unknown" means here: the connection, still open, went back to the pool, which turned auto-commit on
        // again and so committed the deleted rows (measured on H2 and PostgreSQL, CI run 49942145540); the backup
        // from before the restore is what is left
        assertThat(counts).isNotEqualTo(java.util.List.of(0L, 0L, 0L, 0L));
        assertThat(freshCounts()).containsOnly(0L);
    }

    long floor() throws Exception {
        return count("select revision from revision_floor where id = 1");
    }

    @Test
    void twoRestoresInARowRaiseTheRevisionsByOneEach() throws Exception {
        // the month created at the end must not be there yet: another class may have left it (ImportTest plans
        // 2041-03), and a backup would bring it back (#93)
        sql("delete from plan where ym = '2041-03'");
        sql("delete from period where ym = '2041-03'");
        // a month and stored rules, as on a new database: whatever ran before
        month();
        saveRules();
        byte[] file = backup();
        restore(file, PASSWORD).then().statusCode(200);
        long first = revision("/api/periods/" + MONTH);
        // every restored row has the one new revision, which is the floor now
        assertThat(revision("/api/rules")).isEqualTo(first);
        assertThat(revision("/api/dataset")).isEqualTo(first);
        assertThat(floor()).isEqualTo(first);
        restore(file, PASSWORD).then().statusCode(200);
        long second = revision("/api/periods/" + MONTH);
        assertThat(second).isEqualTo(first + 1);
        assertThat(revision("/api/rules")).isEqualTo(second);
        assertThat(revision("/api/dataset")).isEqualTo(second);
        assertThat(floor()).isEqualTo(second);
        // a month created after it starts above it
        assertThat(put("2041-03", 0, 200)).isEqualTo(second + 1);
    }

    @Test
    void masterDataKeepWhetherTheyChangedSinceTheImport() throws Exception {
        // the demo data as imported, whatever ran before
        sql("delete from dataset");
        given().post("/api/import/demo?replace=true").then().statusCode(200);
        given().get("/api/dataset").then().body("changedSinceImport", is(false));
        byte[] unchanged = backup();
        given().contentType(ContentType.JSON).header("If-Match", revision("/api/dataset"))
                .body(Map.of("id", "AN", "name", "Anders", "color", "#0F766E")).put("/api/dataset/areas/AN").then()
                .statusCode(200);
        given().get("/api/dataset").then().body("changedSinceImport", is(true));
        byte[] changed = backup();
        restore(unchanged, PASSWORD).then().statusCode(200);
        given().get("/api/dataset").then().body("changedSinceImport", is(false));
        assertThat(count("select imported_revision from dataset")).isEqualTo(floor());
        restore(changed, PASSWORD).then().statusCode(200);
        given().get("/api/dataset").then().body("changedSinceImport", is(true));
        assertThat(count("select imported_revision from dataset")).isEqualTo(floor() - 1);
    }

    @Test
    void aBackupWithRevisionsAtTheLimitIsRestoredBelowIt() throws Exception {
        month();
        long before = floor();
        sql("update period set revision = " + RestoreSchema.MAX_REVISION + " where ym = '" + MONTH + "'");
        byte[] highest = backup();
        sql("update period set revision = 1 where ym = '" + MONTH + "'");
        restore(highest, PASSWORD).then().statusCode(200);
        long restored = revision("/api/periods/" + MONTH);
        assertThat(restored).isGreaterThan(before).isLessThan(RestoreSchema.MAX_REVISION);
        assertThat(restored).isEqualTo(floor());
    }

    @Test
    void aRestoreWhoseRevisionWouldPassTheLimitChangesNothing() throws Exception {
        month();
        byte[] file = backup();
        long floor = floor();
        try {
            sql("update period set revision = " + RestoreSchema.MAX_REVISION + " where ym = '" + MONTH + "'");
            JsonNode before = rows();
            long kept = autoBackups();
            restore(file, PASSWORD).then().statusCode(409).body("code", equalTo("data.revisionLimit"))
                    .body("params.max", equalTo(RestoreSchema.MAX_REVISION));
            assertThat(rows()).isEqualTo(before);
            assertThat(autoBackups()).isEqualTo(kept);
        } finally {
            sql("update period set revision = 1 where ym = '" + MONTH + "'");
            sql("update revision_floor set revision = " + floor + " where id = 1");
        }
    }

    @Test
    void aSaveWhoseRevisionWouldPassTheLimitIsRefused() throws Exception {
        month();
        long floor = floor();
        try {
            sql("update period set revision = " + RestoreSchema.MAX_REVISION + " where ym = '" + MONTH + "'");
            given().contentType(ContentType.JSON).header("If-Match", RestoreSchema.MAX_REVISION).body(periodBody())
                    .put("/api/periods/" + MONTH).then().statusCode(409).body("code", equalTo("data.revisionLimit"));
            sql("update revision_floor set revision = " + RestoreSchema.MAX_REVISION + " where id = 1");
            given().contentType(ContentType.JSON).header("If-Match", 0).body(EMPTY_PERIOD).put("/api/periods/2041-04")
                    .then().statusCode(409).body("code", equalTo("data.revisionLimit"));
            given().get("/api/periods/2041-04").then().body("revision", equalTo(0));
        } finally {
            sql("update period set revision = 1 where ym = '" + MONTH + "'");
            sql("update revision_floor set revision = " + floor + " where id = 1");
        }
    }

    void sql(String statement) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate(statement);
        }
    }

    @Test
    void onlyABackupWithARestingShiftHasVersion2WhichAnOlderProgramRefuses() throws Exception {
        assertThat(BackupFile.VERSION).isEqualTo(1);
        check(initial, PASSWORD).then().statusCode(200).body("version", equalTo(1));
        io.restassured.path.json.JsonPath data = given().get("/api/dataset").then().extract().jsonPath();
        Map<String, Object> shift = new java.util.HashMap<>(data.getMap("shifts[0]"));
        shift.put("resting", true);
        given().contentType(ContentType.JSON).header("If-Match", data.getLong("revision")).body(shift)
                .put("/api/dataset/shifts/" + shift.get("id")).then().statusCode(200);
        byte[] resting = backup();
        check(resting, PASSWORD).then().statusCode(200).body("version", equalTo(2));
        // in the baseline only: an older program would take it over from there
        sql("update dataset set baseline = doc");
        shift.put("resting", false);
        given().contentType(ContentType.JSON).header("If-Match", revision("/api/dataset")).body(shift)
                .put("/api/dataset/shifts/" + shift.get("id")).then().statusCode(200);
        check(backup(), PASSWORD).then().statusCode(200).body("version", equalTo(2));
        restore(initial, PASSWORD).then().statusCode(200);
        check(backup(), PASSWORD).then().statusCode(200).body("version", equalTo(1));
        restore(resting, PASSWORD).then().statusCode(200);
        given().get("/api/dataset").then().body("shifts[0].resting", is(true));
    }

    @Test
    void onlyABackupWithANextDayRuleHasVersion3WhichAnOlderProgramRefuses() throws Exception {
        check(initial, PASSWORD).then().statusCode(200).body("version", equalTo(1));
        io.restassured.path.json.JsonPath data = given().get("/api/dataset").then().extract().jsonPath();
        int rules = data.getList("demand").size();
        Map<String, Object> rule = Map.of("areaId", data.getString("areas[0].id"), "days", java.util.List.of("MON"),
                "from", "05:00", "to", "07:00", "min", 1, "nextDay", true);
        given().contentType(ContentType.JSON).header("If-Match", data.getLong("revision")).body(rule)
                .post("/api/dataset/demand").then().statusCode(200);
        byte[] nextDay = backup();
        check(nextDay, PASSWORD).then().statusCode(200).body("version", equalTo(3));
        // with a resting shift in the baseline only: the higher version counts
        sql("update dataset set baseline = '{\"format\":\"dispofold/dataset\",\"version\":3}'");
        check(backup(), PASSWORD).then().statusCode(200).body("version", equalTo(3));
        // in the baseline only
        sql("update dataset set baseline = doc");
        given().header("If-Match", revision("/api/dataset")).delete("/api/dataset/demand/" + rules).then()
                .statusCode(200);
        check(backup(), PASSWORD).then().statusCode(200).body("version", equalTo(3));
        restore(initial, PASSWORD).then().statusCode(200);
        check(backup(), PASSWORD).then().statusCode(200).body("version", equalTo(1));
        restore(nextDay, PASSWORD).then().statusCode(200);
        given().get("/api/dataset").then().body("demand.size()", equalTo(rules + 1))
                .body("demand[" + rules + "].nextDay", is(true));
    }

    @Test
    void aBackupWithWeightsOrPluginSettingsNewerThanThisProgramKnowsIsRefused() throws Exception {
        given().contentType(ContentType.JSON).body(given().get("/api/rules").then().extract().asString())
                .put("/api/rules").then().statusCode(200);
        int weights = app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION;
        sql("update rules set weights_version = " + (weights + 1));
        byte[] newerWeights = backup();
        sql("update rules set weights_version = " + weights);
        sql("delete from plugin_state where id = 'beispiel'");
        sql("insert into plugin_state (id, enabled, settings_version, settings) values ('beispiel', false, 99, '{}')");
        byte[] newerSettings = backup();
        // a plugin this program does not have: its settings stay as they are, whatever their version
        sql("delete from plugin_state where id = 'beispiel'");
        sql("insert into plugin_state (id, enabled, settings_version, settings) values ('unbekannt', false, 99, '{}')");
        byte[] unknownPlugin = backup();
        sql("delete from plugin_state where id = 'unbekannt'");
        JsonNode before = tables();
        for (byte[] file : java.util.List.of(newerWeights, newerSettings)) {
            check(file, PASSWORD).then().statusCode(400).body("code", equalTo("backup.newer"));
            restore(file, PASSWORD).then().statusCode(400).body("code", equalTo("backup.newer"));
        }
        assertThat(tables()).isEqualTo(before);
        check(unknownPlugin, PASSWORD).then().statusCode(200).body("verified", is(true));
    }

    /** What a start refuses (StoredVersionCheck) is not restored either: the next start would refuse it. */
    @Test
    void aBackupWithAPlanOrLoadedCorrectionsNewerThanThisProgramKnowsIsRefused() throws Exception {
        sql("delete from plan where ym = '2031-07'");
        sql("insert into plan (ym, doc) values ('2031-07', '{\"format\":\"dispofold/plan\",\"version\":2}')");
        byte[] plan = backup();
        sql("delete from plan where ym = '2031-07'");
        sql("delete from loaded_corrections");
        sql("insert into loaded_corrections (id, doc, loaded) values (1,"
                + " '{\"format\":\"dispofold/corrections\",\"version\":3,\"people\":{}}', current_timestamp)");
        byte[] corrections = backup();
        sql("delete from loaded_corrections");
        JsonNode before = tables();
        for (byte[] file : java.util.List.of(plan, corrections)) {
            check(file, PASSWORD).then().statusCode(400).body("code", equalTo("backup.newer"));
            restore(file, PASSWORD).then().statusCode(400).body("code", equalTo("backup.newer"));
        }
        assertThat(tables()).isEqualTo(before);
    }

    @Test
    void aRevisionBelowZeroOrAbove2To53Minus1IsInvalid() throws Exception {
        // files of another writer: this program writes no such revision (aBackupOfARevisionAboveTheLimitIsRefused)
        for (long wrong : new long[] { -1, RestoreSchema.MAX_REVISION + 1 }) {
            check(monthAt(wrong), PASSWORD).then().statusCode(400).body("code", equalTo("backup.invalid"));
        }
        check(monthAt(RestoreSchema.MAX_REVISION), PASSWORD).then().statusCode(200).body("verified", is(true));
    }

    /** A backup of the month {@link #MONTH} alone at {@code revision}, written without the program's writer. */
    byte[] monthAt(long revision) throws Exception {
        try (Connection c = dataSource.getConnection()) {
            Map<String, java.util.List<String>> tables = TestContent.tables(c, c.getSchema());
            String period = tables.get("period").stream().map(column -> switch (column) {
                case "ym" -> "\"" + MONTH + "\"";
                case "doc" -> "\"{}\"";
                case "revision" -> String.valueOf(revision);
                default -> "null";
            }).collect(java.util.stream.Collectors.joining(",", "[", "]"));
            String content = TestContent.empty(tables).replace(
                    "{\"name\":\"period\",\"columns\":" + columns(tables.get("period")) + ",\"rows\":[]}",
                    "{\"name\":\"period\",\"columns\":" + columns(tables.get("period")) + ",\"rows\":[" + period
                            + "]}");
            TreeMap<String, Long> rows = new TreeMap<>();
            tables.keySet().forEach(t -> rows.put(t, t.equals("period") ? 1L : 0L));
            return TestContent.file(PASSWORD, schema.programVersion(), rows,
                    content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    static String columns(java.util.List<String> columns) {
        return columns.stream().map(x -> "\"" + x + "\"").collect(java.util.stream.Collectors.joining(",", "[", "]"));
    }

    @Test
    void theAutomaticBackupIsNamedOnlyWhereThereIsAFolderForIt() {
        // the server's container has no writable data folder: there the answer names none
        restore(backup(), PASSWORD).then().statusCode(200).body("autoBackup", autoDir.isPresent()
                ? matchesPattern(".+\\.dfsicherung") : nullValue());
    }
}
