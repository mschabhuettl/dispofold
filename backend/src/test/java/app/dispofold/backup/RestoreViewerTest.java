package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import app.dispofold.api.FakeFacadeProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;

/**
 * The restore and the check with a password are for the role {@code planner} only; apart from {@link RestoreTest},
 * which sets up data as a planner before each test.
 */
@QuarkusTest
@TestProfile(FakeFacadeProfile.class)
@TestSecurity(user = "leser", roles = "viewer")
class RestoreViewerTest {

    static final String PASSWORD = RestoreTest.PASSWORD;

    @Test
    void viewersMayNotCheckWithAPassword() {
        given().contentType("application/octet-stream").header(BackupResource.PASSWORD,
                BackupResourceTest.header(PASSWORD)).body(new byte[10]).post(BackupResource.CHECK).then()
                .statusCode(403);
    }

    @Test
    void viewersMayNotRestoreAndTheBodyIsNotTaken() throws Exception {
        java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(
                "http://localhost:" + io.restassured.RestAssured.port + BackupResource.RESTORE))
                .header("Content-Type", "application/octet-stream").expectContinue(true)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(new byte[60 << 20])).build();
        assertThat(java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build()
                .send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
    }
}
