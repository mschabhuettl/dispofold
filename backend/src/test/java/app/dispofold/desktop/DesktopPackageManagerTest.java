package app.dispofold.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

/** Installed from a package with the marker: as in a Flatpak, nothing is checked, asked, downloaded or staged. */
@QuarkusTest
@TestProfile(DesktopPackageManagerTest.Packaged.class)
class DesktopPackageManagerTest {

    public static class Packaged extends DesktopProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Path marker = Path.of(BASE, "programm", "PACKAGE_MANAGER");
            try {
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, "yay -Syu dispofold-bin\n");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            Map<String, String> m = new HashMap<>(super.getConfigOverrides());
            m.put("dispofold.update.package-marker", marker.toString());
            return m;
        }
    }

    @Inject
    RecordingExit exit;

    @Test
    void infoNamesThePackageManager() {
        DesktopProfile.local().get("/api/desktop/info").then().statusCode(200)
                .body("edition", equalTo("packageManager"));
    }

    @Test
    void everyUpdateActionIsRefusedAndNothingIsAsked() {
        DesktopProfile.local().get("/api/desktop/update?check=true").then().statusCode(200)
                .body("flatpak", is(false)).body("packageManager", equalTo("yay -Syu dispofold-bin"))
                .body("ask", is(false)).body("available", nullValue()).body("errorCode", nullValue())
                .body("releases", nullValue());
        DesktopProfile.local().contentType(ContentType.JSON).body("{\"source\":\"\",\"checkOnStart\":true}")
                .put("/api/desktop/update/settings").then().statusCode(400)
                .body("code", equalTo("desktop.update.packageManager"))
                .body("params.command", equalTo("yay -Syu dispofold-bin"));
        DesktopProfile.local().post("/api/desktop/update/install").then().statusCode(400)
                .body("code", equalTo("desktop.update.packageManager"));
        DesktopProfile.local().contentType("application/octet-stream").body(new byte[] { 'P', 'K', 3, 4 })
                .post("/api/desktop/update/file").then().statusCode(400)
                .body("code", equalTo("desktop.update.packageManager"));
        assertThat(exit.codes()).isEmpty();
        Path incoming = Path.of(DesktopProfile.BASE, "versionen/eingang");
        assertThat(!Files.exists(incoming) || incoming.toFile().list().length == 0).isTrue();
    }
}
