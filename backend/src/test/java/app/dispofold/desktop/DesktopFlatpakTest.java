package app.dispofold.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

/** Installed as a Flatpak: no update is checked, asked for, downloaded or staged. */
@QuarkusTest
@TestProfile(DesktopFlatpakTest.Flatpak.class)
class DesktopFlatpakTest {

    public static class Flatpak extends DesktopProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> m = new HashMap<>(super.getConfigOverrides());
            m.put("dispofold.update.flatpak", "true");
            return m;
        }
    }

    @Inject
    RecordingExit exit;

    @Test
    void infoNamesTheFlatpak() {
        DesktopProfile.local().get("/api/desktop/info").then().statusCode(200).body("edition", equalTo("flatpak"));
    }

    @Test
    void everyUpdateActionIsRefusedAndNothingIsAsked() {
        DesktopProfile.local().get("/api/desktop/update?check=true").then().statusCode(200)
                .body("flatpak", is(true)).body("ask", is(false)).body("available", nullValue())
                .body("errorCode", nullValue()).body("releases", nullValue());
        DesktopProfile.local().contentType(ContentType.JSON).body("{\"source\":\"\",\"checkOnStart\":true}")
                .put("/api/desktop/update/settings").then().statusCode(400)
                .body("code", equalTo("desktop.update.flatpak"));
        DesktopProfile.local().post("/api/desktop/update/install").then().statusCode(400)
                .body("code", equalTo("desktop.update.flatpak"));
        DesktopProfile.local().contentType("application/octet-stream").body(new byte[] { 'P', 'K', 3, 4 })
                .post("/api/desktop/update/file").then().statusCode(400)
                .body("code", equalTo("desktop.update.flatpak"));
        assertThat(exit.codes()).isEmpty();
        Path incoming = Path.of(DesktopProfile.BASE, "versionen/eingang");
        assertThat(!Files.exists(incoming) || incoming.toFile().list().length == 0).isTrue();
    }
}
