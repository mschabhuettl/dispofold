package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.matchesPattern;

import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/** Full backup over the API, on the database of the test run (the CI runs it on PostgreSQL and on H2). */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class BackupResourceTest {

    static final String PASSWORD = "ein langes Passwort für die Sicherung";

    @Inject
    DataSource dataSource;

    @Inject
    ObjectMapper mapper;

    @Inject
    RestoreSchema schema;

    @Inject
    BackupService service;

    @ConfigProperty(name = "dispofold.backup.temp-dir")
    Path temp;

    @Test
    void theTemporaryFilesOfATestRunLieInItsOwnBuildFolder() {
        // not in the shared java.io.tmpdir: the start of another run at the same time would remove them (onStart)
        java.util.List<String> parts = new java.util.ArrayList<>();
        temp.toAbsolutePath().normalize().forEach(part -> parts.add(part.toString()));
        assertThat(parts).as(temp.toString()).contains("target");
    }

    @AfterEach
    void noTemporaryFileIsLeft() {
        // a download removes its file once the last byte is sent, which may be just after the client has it
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10)).untilAsserted(() -> {
            if (Files.isDirectory(temp)) {
                try (Stream<Path> s = Files.list(temp)) {
                    assertThat(s.toList()).isEmpty();
                }
            }
        });
    }

    static String header(String password) {
        return Base64.getEncoder().encodeToString(password.getBytes(StandardCharsets.UTF_8));
    }

    JsonNode tables() throws Exception {
        StringWriter out = new StringWriter();
        try (Connection c = dataSource.getConnection(); JsonGenerator g = mapper.createGenerator(out)) {
            BackupTables.dump(c, "public", g);
        }
        return mapper.readTree(out.toString());
    }

    byte[] backup() {
        return given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                .statusCode(200).contentType("application/octet-stream")
                .header("Content-Disposition", matchesPattern(
                        "attachment; filename=\"Dispofold-Sicherung-\\d{4}-\\d{2}-\\d{2}-\\d{4}Z\\.dfsicherung\""))
                .extract().asByteArray();
    }

    @Test
    void aBackupIsCheckedWithItsPasswordAndNothingChanges() throws Exception {
        // demo data, unless an earlier test left data the demo would replace
        given().post("/api/import/demo").then().statusCode(anyOf(is(200), is(409)));
        JsonNode before = tables();
        byte[] file = backup();
        JsonNode checked = mapper.readTree(given().contentType("application/octet-stream")
                .header(BackupResource.PASSWORD, header(PASSWORD)).body(file).post("/api/backup/check").then()
                .statusCode(200).extract().asString());
        assertThat(checked.path("format").asText()).isEqualTo(BackupFile.FORMAT);
        assertThat(checked.path("version").asInt()).isEqualTo(1);
        assertThat(checked.path("verified").asBoolean()).isTrue();
        assertThat(checked.path("schema").asText()).isEqualTo(schema.programVersion());
        assertThat(checked.path("edition").asText()).isEqualTo("server");
        assertThat(Instant.parse(checked.path("created").asText())).isBefore(Instant.now().plusSeconds(1));
        for (JsonNode t : before.path("tables")) {
            assertThat(checked.path("tables").path(t.path("name").asText()).asLong())
                    .as(t.path("name").asText()).isEqualTo(t.path("rows").size());
        }
        assertThat(checked.path("tables").has("picked_root")).isFalse();
        assertThat(tables()).isEqualTo(before);
    }

    @Test
    void withoutThePasswordTheCheckAnswersOnlyThatTheProgramCanReadTheFile() throws Exception {
        byte[] file = backup();
        JsonNode checked = mapper.readTree(given().contentType("application/octet-stream").body(file)
                .post("/api/backup/check").then().statusCode(200).extract().asString());
        // nothing of the manifest is verified yet: no date, program, schema, edition or tables
        assertThat(checked).isEqualTo(mapper.readTree("{\"format\":\"dispofold/backup\",\"version\":1,"
                + "\"verified\":false}"));
    }

    @Test
    void aWrongPasswordAGarbageFileAndANewerBackupAreRefused() throws Exception {
        byte[] file = backup();
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD, header(PASSWORD + "x"))
                .body(file).post("/api/backup/check").then().statusCode(400).body("code", equalTo("backup.password"));
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD, header(PASSWORD))
                .body("kein ZIP".getBytes(StandardCharsets.UTF_8)).post("/api/backup/check").then().statusCode(400)
                .body("code", equalTo("backup.invalid"));
        ByteArrayOutputStream newer = new ByteArrayOutputStream();
        BackupFile.LIMITS.write(newer, PASSWORD,
                new BackupFile.Header(Instant.now(), "9.0.0", "999", "server", Map.of()), c -> c.write('{'));
        given().contentType("application/octet-stream").body(newer.toByteArray()).post("/api/backup/check").then()
                .statusCode(400).body("code", equalTo("backup.newer")).body("params.program", equalTo("9.0.0"));
    }

    @Test
    void anEmptyPasswordIsAWrongOneForCheckAndRestore() {
        byte[] file = given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup")
                .then().statusCode(200).extract().asByteArray();
        for (String path : java.util.List.of(BackupResource.CHECK, "/api/backup/restore")) {
            given().contentType("application/octet-stream").header(BackupResource.PASSWORD, "").body(file).post(path)
                    .then().statusCode(400).body("code", equalTo("backup.password"));
        }
        // without the header a check still shows what it can without one
        given().contentType("application/octet-stream").body(file).post(BackupResource.CHECK).then().statusCode(200)
                .body("verified", is(false));
    }

    @Test
    void aShortPasswordIsRefused() {
        given().contentType(ContentType.JSON).body(Map.of("password", "zu kurz")).post("/api/backup").then()
                .statusCode(400).body("code", equalTo("backup.passwordShort"));
    }

    @Test
    void aFileLargerThanTheUsualLimitOfRequestsIsAcceptedHere() {
        // the server takes request bodies up to 50 MB; a backup may be larger (up to 1 GiB)
        byte[] large = new byte[60 << 20];
        given().contentType("application/octet-stream").body(large).post("/api/backup/check").then().statusCode(400)
                .body("code", equalTo("backup.invalid"));
    }

    @Test
    void aMalformedPasswordHeaderIsRefused() {
        // Base64 of bytes that are no UTF-8: a password that is no Unicode; no Base64 at all: no password header
        given().contentType("application/octet-stream")
                .header(BackupResource.PASSWORD, Base64.getEncoder().encodeToString(new byte[] { 'a', (byte) 0xFF }))
                .body(backup()).post("/api/backup/check").then().statusCode(400)
                .body("code", equalTo("backup.passwordInvalid"));
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD, "kein Base64!")
                .body(backup()).post("/api/backup/check").then().statusCode(400)
                .body("code", equalTo("backup.invalid"));
    }

    @Test
    void theDownloadIsNotCachedAndNamedAfterTheTimeInItsManifest() throws Exception {
        io.restassured.response.Response r = given().contentType(ContentType.JSON)
                .body(Map.of("password", PASSWORD)).post("/api/backup");
        r.then().statusCode(200).header("Cache-Control", "no-store");
        JsonNode checked = mapper.readTree(given().contentType("application/octet-stream")
                .header(BackupResource.PASSWORD, header(PASSWORD)).body(r.asByteArray()).post("/api/backup/check")
                .then().statusCode(200).extract().asString());
        assertThat(r.header("Content-Disposition")).isEqualTo("attachment; filename=\""
                + BackupService.fileName(Instant.parse(checked.path("created").asText())) + "\"");
    }

    /**
     * An upload that sends 64 KiB (more than the 10 KiB Quarkus REST collects before it calls the method) and then
     * waits for {@code go}; {@code fail} lets it break off instead.
     */
    static final int SENT_FIRST = 64 << 10;

    static java.util.concurrent.CompletableFuture<java.net.http.HttpResponse<String>> upload(
            java.util.concurrent.CountDownLatch go, boolean fail) {
        java.io.InputStream body = new java.io.InputStream() {
            int sent;

            @Override
            public int read() throws java.io.IOException {
                byte[] b = new byte[1];
                return read(b, 0, 1) < 0 ? -1 : b[0];
            }

            @Override
            public int read(byte[] b, int off, int len) throws java.io.IOException {
                if (sent < SENT_FIRST) {
                    // what is there now, so that the client sends it before the wait
                    int n = Math.min(len, SENT_FIRST - sent);
                    java.util.Arrays.fill(b, off, off + n, (byte) 'P');
                    sent += n;
                    return n;
                }
                try {
                    go.await();
                } catch (InterruptedException e) {
                    throw new java.io.IOException(e);
                }
                if (fail) {
                    throw new java.io.IOException("broken off");
                }
                return -1;
            }
        };
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(
                "http://localhost:" + io.restassured.RestAssured.port + BackupResource.CHECK))
                .header("Content-Type", "application/octet-stream")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofInputStream(() -> body)).build();
        return java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build()
                .sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Waits until the upload holds the turn, by asking the service: a request to the API would itself take a free turn
     * (and a backup that long) and make the upload, still on its way, find it taken.
     */
    void busy() {
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(60)).until(service::turnTaken);
        given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                .statusCode(409).body("code", equalTo("backup.busy"));
        given().contentType("application/octet-stream").body(new byte[10]).post("/api/backup/check").then()
                .statusCode(409).body("code", equalTo("backup.busy"));
    }

    void free() {
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(90)).until(() -> !service.turnTaken());
        given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                .statusCode(200);
    }

    @Test
    void oneBackupOrCheckAtATimeAndABrokenOffUploadFreesTheTurn() throws Exception {
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        var running = upload(go, false);
        busy();
        go.countDown();
        assertThat(running.get(60, java.util.concurrent.TimeUnit.SECONDS).statusCode()).isEqualTo(400);
        free();
        java.util.concurrent.CountDownLatch breakOff = new java.util.concurrent.CountDownLatch(1);
        var broken = upload(breakOff, true);
        busy();
        breakOff.countDown();
        assertThatThrownBy(() -> broken.get(60, java.util.concurrent.TimeUnit.SECONDS))
                .isInstanceOf(java.util.concurrent.ExecutionException.class);
        free();
    }

    @Test
    void aBrokenOffDownloadFreesTheTurn() throws Exception {
        try {
            brokenOffDownload();
        } finally {
            BackupService.afterWrite = null;
        }
        free();
    }

    void brokenOffDownload() throws Exception {
        // far more than the buffers between server and client take
        BackupService.afterWrite = () -> {
            try (Stream<Path> s = Files.list(temp)) {
                for (Path f : s.filter(f -> f.getFileName().toString().startsWith("sichern-")).toList()) {
                    try (var out = Files.newOutputStream(f, java.nio.file.StandardOpenOption.APPEND)) {
                        out.write(new byte[64 << 20]);
                    }
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        };
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(
                "http://localhost:" + io.restassured.RestAssured.port + "/api/backup"))
                .header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"password\":\"" + PASSWORD + "\"}"))
                .build();
        java.net.http.HttpResponse<java.io.InputStream> r = java.net.http.HttpClient.newBuilder()
                .version(java.net.http.HttpClient.Version.HTTP_1_1).build()
                .send(request, java.net.http.HttpResponse.BodyHandlers.ofInputStream());
        assertThat(r.statusCode()).isEqualTo(200);
        try (java.io.InputStream in = r.body()) {
            assertThat(in.read()).isEqualTo('P');
            // the rest waits in the server under backpressure: the turn stays taken while the client holds it
            busy();
        }
    }

    @Test
    void aDownloadThatMakesNoProgressForTheIdleLimitIsClosedAndCleanedUp() throws Exception {
        long before = BackupResource.idleMillis;
        long fileSize = 64L << 20;
        BackupService.afterWrite = () -> {
            try (Stream<Path> s = Files.list(temp)) {
                for (Path f : s.filter(f -> f.getFileName().toString().startsWith("sichern-")).toList()) {
                    try (var out = Files.newOutputStream(f, java.nio.file.StandardOpenOption.APPEND)) {
                        out.write(new byte[(int) fileSize]);
                    }
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        };
        BackupResource.idleMillis = 1500;
        try (java.net.Socket socket = new java.net.Socket("localhost", io.restassured.RestAssured.port)) {
            String body = "{\"password\":\"" + PASSWORD + "\"}";
            socket.getOutputStream().write(("POST /api/backup HTTP/1.1\r\nHost: localhost\r\n"
                    + "Content-Type: application/json\r\nContent-Length: "
                    + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body).getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            // the client reads nothing: the server's buffers fill and its writes stand still
            busy();
            Thread.sleep(6_000);
            BackupResource.idleMillis = before;
            // the server closed the connection: what was buffered arrives, then the end, far short of the file
            socket.setSoTimeout(30_000);
            long read = 0;
            try (java.io.InputStream in = socket.getInputStream()) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0;) {
                    read += n;
                }
            } catch (java.io.IOException reset) {
                // a reset is an end as well
            }
            assertThat(read).isLessThan(fileSize / 2);
        } finally {
            BackupResource.idleMillis = before;
            BackupService.afterWrite = null;
        }
        // the turn is free and the temporary file gone
        free();
    }

    @Test
    void aClientThatLeftBeforeTheEndHandlerWasRegisteredFreesTheTurn() throws Exception {
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        BackupResource.beforeHandler = () -> {
            entered.countDown();
            try {
                go.await(30, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            try (java.net.Socket socket = new java.net.Socket("localhost", io.restassured.RestAssured.port)) {
                String body = "{\"password\":\"" + PASSWORD + "\"}";
                socket.getOutputStream().write(("POST /api/backup HTTP/1.1\r\nHost: localhost\r\n"
                        + "Content-Type: application/json\r\nContent-Length: "
                        + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body)
                        .getBytes(StandardCharsets.UTF_8));
                socket.getOutputStream().flush();
                assertThat(entered.await(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            }
            // the connection's close has reached the server before the handler is there
            Thread.sleep(500);
            go.countDown();
            free();
        } finally {
            BackupResource.beforeHandler = null;
            go.countDown();
        }
    }

    @Test
    void anUploadThatDoesNotEndInTimeIsRefusedAndFreesTheTurn() throws Exception {
        long before = BackupService.uploadMillis;
        BackupService.uploadMillis = 2000;
        java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            // 64 KiB, then a byte every 200 ms for a minute
            java.io.InputStream trickle = new java.io.InputStream() {
                int sent;

                @Override
                public int read() throws java.io.IOException {
                    byte[] b = new byte[1];
                    return read(b, 0, 1) < 0 ? -1 : b[0];
                }

                @Override
                public int read(byte[] b, int off, int len) throws java.io.IOException {
                    if (stop.get() || sent > SENT_FIRST + 300) {
                        return -1;
                    }
                    if (sent < SENT_FIRST) {
                        int n = Math.min(len, SENT_FIRST - sent);
                        java.util.Arrays.fill(b, off, off + n, (byte) 'P');
                        sent += n;
                        return n;
                    }
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException e) {
                        throw new java.io.IOException(e);
                    }
                    b[off] = 'P';
                    sent++;
                    return 1;
                }
            };
            java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(
                    "http://localhost:" + io.restassured.RestAssured.port + BackupResource.CHECK))
                    .header("Content-Type", "application/octet-stream")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofInputStream(() -> trickle)).build();
            var running = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1)
                    .build().sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofString());
            busy();
            // long before the upload would end, the turn is free again
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(8)).untilAsserted(() -> given()
                    .contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                    .statusCode(200));
            // the client sends no more, so that it takes the answer
            stop.set(true);
            try {
                var r = running.get(10, java.util.concurrent.TimeUnit.SECONDS);
                assertThat(r.statusCode()).isEqualTo(400);
                assertThat(r.body()).contains("backup.uploadTimeout");
            } catch (java.util.concurrent.ExecutionException e) {
                // the server may close the connection while the client still sends
            }
        } finally {
            stop.set(true);
            BackupService.uploadMillis = before;
        }
    }

    @Test
    void theBodyOfABackupRequestIsSmall() {
        // also with a matrix part (sent as it is, not encoded), which the routing of Quarkus REST drops
        for (String path : java.util.List.of("/api/backup", "/api/backup/", "/api/backup;x=1", "/api/backup/;x=1")) {
            given().urlEncodingEnabled(false).contentType(ContentType.JSON)
                    .body("{\"password\":\"" + "a".repeat(20 << 10) + "\"}").post(path).then().statusCode(413);
        }
        // the request with a matrix part reaches the backup: a short password is its answer
        given().urlEncodingEnabled(false).contentType(ContentType.JSON).body("{\"password\":\"kurz\"}")
                .post("/api/backup;x=1").then().statusCode(400).body("code", equalTo("backup.passwordShort"));
    }

    @Test
    void aPasswordThatIsNotWellFormedOrTooLongIsRefused() {
        given().contentType(ContentType.JSON).body("{\"password\":\"ein langes Passwort\\uD800\"}")
                .post("/api/backup").then().statusCode(400).body("code", equalTo("backup.passwordInvalid"));
        given().contentType(ContentType.JSON).body(Map.of("password", "a".repeat(1025))).post("/api/backup").then()
                .statusCode(400).body("code", equalTo("backup.passwordLong")).body("params.max", is(1024));
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD, header("a".repeat(1025)))
                .body(new byte[10]).post(BackupResource.CHECK).then().statusCode(400)
                .body("code", equalTo("backup.passwordLong"));
    }

    @Test
    void anUploadThatTookTooLongIsABadRequestWhichNoBrowserSendsAgain() {
        // a browser sends a request answered with 408 again (Chromium up to six times): each a whole upload
        assertThat(BackupResource.error(new BackupException("backup.uploadTimeout", Map.of("seconds", 1024L),
                "Das Hochladen der Sicherung dauert zu lange")).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void aContentWithoutATableOrAColumnOfItsSchemaIsInvalid() throws Exception {
        // every table of the backup's schema version with all its columns, as the header lists them
        Map<String, java.util.List<String>> tables;
        try (java.sql.Connection c = dataSource.getConnection()) {
            tables = TestContent.tables(c, c.getSchema());
        }
        assertThat(tables).containsKey("rules");
        assertThat(tables.get("dataset")).contains("baseline");
        Map<String, java.util.List<String>> withoutTable = new java.util.TreeMap<>(tables);
        withoutTable.remove("rules");
        Map<String, java.util.List<String>> withoutColumn = new java.util.TreeMap<>(tables);
        withoutColumn.put("dataset", tables.get("dataset").stream().filter(x -> !x.equals("baseline")).toList());
        for (var content : java.util.List.of(withoutTable, withoutColumn)) {
            byte[] file = TestContent.file(PASSWORD, schema.programVersion(), tables, TestContent.empty(content));
            given().contentType("application/octet-stream").header(BackupResource.PASSWORD, header(PASSWORD))
                    .body(file).post(BackupResource.CHECK).then().statusCode(400)
                    .body("code", equalTo("backup.invalid"));
        }
        byte[] whole = TestContent.file(PASSWORD, schema.programVersion(), tables, TestContent.empty(tables));
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD, header(PASSWORD))
                .body(whole).post(BackupResource.CHECK).then().statusCode(200).body("verified", is(true));
    }

    @Test
    void aContentInAnotherEncodingThanUtf8IsRefused() throws Exception {
        // a check loads into the auxiliary schema: the schema of this program, every table with no rows
        Map<String, java.util.List<String>> tables;
        try (java.sql.Connection c = dataSource.getConnection()) {
            tables = TestContent.tables(c, c.getSchema());
        }
        String json = TestContent.empty(tables);
        byte[] bom = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
        Map<String, byte[]> contents = new java.util.LinkedHashMap<>();
        contents.put("UTF-8 with BOM", (new String(bom, StandardCharsets.ISO_8859_1) + json)
                .getBytes(StandardCharsets.ISO_8859_1));
        contents.put("UTF-16LE", json.getBytes(StandardCharsets.UTF_16LE));
        contents.put("UTF-16 with BOM", json.getBytes(StandardCharsets.UTF_16));
        contents.put("UTF-32BE", json.getBytes(java.nio.charset.Charset.forName("UTF-32BE")));
        contents.put("space before", (" " + json).getBytes(StandardCharsets.UTF_8));
        contents.put("UTF-8", json.getBytes(StandardCharsets.UTF_8));
        for (Map.Entry<String, byte[]> c : contents.entrySet()) {
            byte[] file = TestContent.file(PASSWORD, schema.programVersion(), tables, c.getValue());
            var answer = given().contentType("application/octet-stream")
                    .header(BackupResource.PASSWORD, header(PASSWORD)).body(file)
                    .post(BackupResource.CHECK).then();
            if (c.getKey().equals("UTF-8")) {
                answer.statusCode(200).body("verified", is(true));
            } else {
                answer.statusCode(400).body("code", equalTo("backup.invalid"));
            }
        }
    }

    @Test
    void aStoredValueLongerThanABackupTakesIsAConflictNamingItsTableAndColumn() {
        // one stored by an older version, before the store refused such values; some data at all, whatever ran before
        given().post("/api/import/demo").then().statusCode(anyOf(is(200), is(409)));
        int before = BackupService.maxValue;
        BackupService.maxValue = 10;
        try {
            given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                    .statusCode(409).body("code", equalTo("backup.valueTooLarge"))
                    .body("params.table", matchesPattern("[a-z_]+")).body("params.column", matchesPattern("[a-z_]+"))
                    .body("params.maxValue", is(10));
        } finally {
            BackupService.maxValue = before;
        }
        free();
    }

    @Test
    void aFullDiskIsNamedWhenABackupIsWritten() {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(Path.of("/dev/full")), "Linux");
        assertThatThrownBy(() -> service.write(Path.of("/dev/full"), PASSWORD)).isInstanceOf(BackupException.class)
                .satisfies(e -> assertThat(((BackupException) e).code()).isEqualTo("backup.noSpace"));
    }

    @Test
    void aDownloadWhoseClientLeftWhileItWasWrittenFreesTheTurn() throws Exception {
        java.util.concurrent.CountDownLatch left = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch writing = new java.util.concurrent.CountDownLatch(1);
        BackupService.afterWrite = () -> {
            writing.countDown();
            try {
                left.await(30, java.util.concurrent.TimeUnit.SECONDS);
                // the connection's close has reached the server
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try (java.net.Socket socket = new java.net.Socket("localhost", io.restassured.RestAssured.port)) {
            String body = "{\"password\":\"" + PASSWORD + "\"}";
            socket.getOutputStream().write(("POST /api/backup HTTP/1.1\r\nHost: localhost\r\n"
                    + "Content-Type: application/json\r\nContent-Length: "
                    + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body)
                    .getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            assertThat(writing.await(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } finally {
            left.countDown();
        }
        try {
            free();
        } finally {
            BackupService.afterWrite = null;
        }
    }

    @Test
    void aFailureWhileWritingABackupFreesTheTurnWhateverItIs() {
        // also an Error, such as running out of memory
        BackupService.afterWrite = () -> {
            throw new StackOverflowError("in the test");
        };
        try {
            given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                    .statusCode(500);
        } finally {
            BackupService.afterWrite = null;
        }
        free();
    }

    @Test
    void aFolderOfTemporaryFilesThatCannotBeClearedDoesNotStopTheStart() throws Exception {
        Files.createDirectories(temp);
        Path left = Files.writeString(temp.resolve("pruefen-5678.dfsicherung"), "x");
        java.util.Set<java.nio.file.attribute.PosixFilePermission> before = Files.getPosixFilePermissions(temp);
        Files.setPosixFilePermissions(temp, java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(temp), "runs as root");
            service.cleanTemporary();
        } finally {
            Files.setPosixFilePermissions(temp, before);
            Files.deleteIfExists(left);
        }
    }

    @Test
    void aFolderForTheTemporaryFileThatTakesNoneIsNamed() throws Exception {
        // as after an update with an own Compose file without the volume: the folder of the image is read-only
        Files.createDirectories(temp);
        java.util.Set<java.nio.file.attribute.PosixFilePermission> before = Files.getPosixFilePermissions(temp);
        Files.setPosixFilePermissions(temp, java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(temp), "runs as root");
            given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                    .statusCode(503).body("code", equalTo("backup.noTempDir"))
                    .body("params.path", equalTo(temp.toString()));
            given().contentType("application/octet-stream").body(new byte[10]).post("/api/backup/check").then()
                    .statusCode(503).body("code", equalTo("backup.noTempDir"));
        } finally {
            Files.setPosixFilePermissions(temp, before);
        }
        free();
    }

    @Test
    void aTemporaryFileNamesItsProgram() throws Exception {
        Path file = service.tempFile("sichern-");
        try {
            assertThat(file.getFileName().toString())
                    .matches("sichern-p" + ProcessHandle.current().pid() + "-[0-9]+\\.dfsicherung");
            assertThat(BackupService.TEMPORARY.matcher(file.getFileName().toString()).matches()).isTrue();
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void temporaryFilesOfAnEarlierRunAreRemovedAtStartAndNothingElse() throws Exception {
        Files.createDirectories(temp);
        Path left = Files.writeString(temp.resolve("pruefen-1234.dfsicherung"), "x");
        Path sub = Files.createDirectories(temp.resolve("sichern-ordner.dfsicherung"));
        Path foreign = Files.writeString(temp.resolve("notiz.txt"), "x");
        try {
            service.cleanTemporary();
            assertThat(left).doesNotExist();
            assertThat(sub).exists();
            assertThat(foreign).exists();
        } finally {
            Files.deleteIfExists(sub);
            Files.deleteIfExists(foreign);
        }
    }

    @Test
    void theBackupKnowsEveryTableAndColumnOfTheSchema() throws Exception {
        // written out, not taken from the program: a migration that adds a table or a column fails here until the
        // format is checked for it (a new kind of value needs a new version of the format)
        Map<String, String> expected = new java.util.TreeMap<>(Map.of(
                "dataset", "id:NUMBER doc:TEXT updated:TIMESTAMP_UTC revision:NUMBER imported_revision:NUMBER"
                        + " ids:TEXT baseline:TEXT",
                "history", "person_id:TEXT ym:TEXT doc:TEXT",
                "loaded_corrections", "id:NUMBER doc:TEXT loaded:TIMESTAMP",
                "period", "ym:TEXT doc:TEXT revision:NUMBER",
                "plan", "ym:TEXT doc:TEXT hard_violations:NUMBER elapsed_millis:NUMBER input_hash:TEXT"
                        + " previous_hash:TEXT issued:TIMESTAMP time_limit_reached:BOOLEAN",
                "plugin_state", "id:TEXT enabled:BOOLEAN settings_version:NUMBER settings:TEXT",
                "rules", "id:NUMBER doc:TEXT weights_version:NUMBER revision:NUMBER"));
        Map<String, String> actual = new java.util.TreeMap<>();
        try (Connection c = dataSource.getConnection()) {
            for (String table : BackupTables.tables(c, "public")) {
                actual.put(table, String.join(" ", BackupTables.columnKinds(c, "public", table).entrySet().stream()
                        .map(e -> e.getKey() + ":" + e.getValue()).toList()));
            }
        }
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    @TestSecurity(user = "leser", roles = "viewer")
    void viewersMayNeitherBackUpNorCheckAndTheBodyIsNotTaken() throws Exception {
        given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                .statusCode(403);
        // with "Expect: 100-continue" the client sends the body only if the server asks for it: the refusal comes
        // from the role, before any of the body is taken; the publisher counts what the client took of it
        java.util.concurrent.atomic.AtomicLong taken = new java.util.concurrent.atomic.AtomicLong();
        java.net.http.HttpRequest.BodyPublisher counting = java.net.http.HttpRequest.BodyPublishers
                .ofInputStream(() -> new java.io.InputStream() {
                    long left = 60L << 20;

                    @Override
                    public int read() {
                        if (left == 0) {
                            return -1;
                        }
                        left--;
                        taken.incrementAndGet();
                        return 0;
                    }
                });
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(
                "http://localhost:" + io.restassured.RestAssured.port + BackupResource.CHECK))
                .header("Content-Type", "application/octet-stream").expectContinue(true).POST(counting).build();
        assertThat(java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build()
                .send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
        assertThat(taken.get()).as("bytes of the body taken").isZero();
    }
}
