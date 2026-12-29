package app.dispofold.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EditionTest {

    @Test
    void flatpakBeforeEverythingElse() {
        assertThat(Edition.of(true, Optional.of("x"), false, true, true)).isEqualTo("flatpak");
    }

    @Test
    void anEmptyMarkerOnWindowsIsTheStorePackageElseAPackageManager() {
        assertThat(Edition.of(false, Optional.of(""), true, false, false)).isEqualTo("store");
        assertThat(Edition.of(false, Optional.of(""), false, false, false)).isEqualTo("packageManager");
        assertThat(Edition.of(false, Optional.of("choco upgrade dispofold"), true, false, false))
                .isEqualTo("packageManager");
        assertThat(Edition.of(false, Optional.of("yay -Syu dispofold-bin"), false, false, true))
                .isEqualTo("packageManager");
    }

    @Test
    void portableThenAppImageThenInstalled() {
        assertThat(Edition.of(false, Optional.empty(), true, true, false)).isEqualTo("portable");
        assertThat(Edition.of(false, Optional.empty(), false, false, true)).isEqualTo("appimage");
        assertThat(Edition.of(false, Optional.empty(), true, false, false)).isEqualTo("installer");
        assertThat(Edition.of(false, Optional.empty(), false, false, false)).isEqualTo("installer");
    }

    @Test
    void theStorePackageNamesItsOwnCopyOfTheDataWhenWindowsRedirectsThere(@TempDir Path tmp) throws IOException {
        Path local = tmp.resolve("Local");
        Path program = tmp.resolve("WindowsApps").resolve("Dispofold.Test_1.2.3.0_x64__abc123xyz");
        Path data = local.resolve("Dispofold").resolve("daten");
        Path copy = local.resolve("Packages").resolve("Dispofold.Test_abc123xyz").resolve("LocalCache")
                .resolve("Local").resolve("Dispofold").resolve("daten");
        Map<String, String> env = Map.of("LOCALAPPDATA", local.toString());
        // the data in the real folder (no redirection)
        assertThat(Edition.dataDir("store", data, program, env)).isEqualTo(data);
        assertThat(Edition.packageCopy("store", data, program, env)).isFalse();
        Files.createDirectories(copy);
        assertThat(Edition.dataDir("store", data, program, env)).isEqualTo(copy);
        assertThat(Edition.packageCopy("store", data, program, env)).isTrue();
        assertThat(Edition.packageCopy("installer", data, program, env)).isFalse();
        // only the Store package is redirected
        assertThat(Edition.dataDir("installer", data, program, env)).isEqualTo(data);
        // a data folder outside %LOCALAPPDATA% (--data) is never redirected
        Path elsewhere = tmp.resolve("elsewhere").resolve("daten");
        assertThat(Edition.dataDir("store", elsewhere, program, env)).isEqualTo(elsewhere);
    }
}
