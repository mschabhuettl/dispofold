package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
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

    @ConfigProperty(name = "dispofold.backup.temp-dir")
    Path temp;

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
                        "attachment; filename=\"Dispofold-Sicherung-\\d{4}-\\d{2}-\\d{2}-\\d{4}\\.dfsicherung\""))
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
    void withoutThePasswordTheCheckShowsTheUnverifiedHeaderOnly() throws Exception {
        byte[] file = backup();
        JsonNode checked = mapper.readTree(given().contentType("application/octet-stream").body(file)
                .post("/api/backup/check").then().statusCode(200).extract().asString());
        assertThat(checked.path("verified").asBoolean()).isFalse();
        assertThat(checked.has("created")).isTrue();
        assertThat(checked.has("tables")).isFalse();
    }

    @Test
    void aWrongPasswordAGarbageFileAndANewerBackupAreRefused() throws Exception {
        byte[] file = backup();
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD, header(PASSWORD + "x"))
                .body(file).post("/api/backup/check").then().statusCode(400).body("code", equalTo("backup.unreadable"));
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
    @TestSecurity(user = "leser", roles = "viewer")
    void viewersMayNeitherBackUpNorCheckAndTheBodyIsNotTaken() throws Exception {
        given().contentType(ContentType.JSON).body(Map.of("password", PASSWORD)).post("/api/backup").then()
                .statusCode(403);
        // with "Expect: 100-continue" the client sends the body only if the server asks for it: the refusal comes
        // from the role, before any of the body is taken
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(
                "http://localhost:" + io.restassured.RestAssured.port + BackupResource.CHECK))
                .header("Content-Type", "application/octet-stream").expectContinue(true)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(new byte[60 << 20])).build();
        assertThat(java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build()
                .send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
    }
}
