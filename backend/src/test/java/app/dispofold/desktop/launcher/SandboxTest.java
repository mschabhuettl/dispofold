package app.dispofold.desktop.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SandboxTest {

    @TempDir
    Path program;

    @Test
    void theMarkerNamesTheUpdateCommand() throws IOException {
        Path marker = program.resolve(Sandbox.PACKAGE_MARKER);
        assertThat(Sandbox.packageManager(marker)).isEmpty();
        Files.writeString(marker, "\nyay -Syu dispofold-bin  \nsecond line\n");
        assertThat(Sandbox.packageManager(marker)).contains("yay -Syu dispofold-bin");
        Files.writeString(marker, "");
        assertThat(Sandbox.packageManager(marker)).contains("");
    }

    @Test
    void theMarkerLiesInTheProgramFolderNextToTheRuntime() {
        Path home = Path.of(System.getProperty("java.home"));
        assertThat(Sandbox.packageMarker()).isEqualTo(home.getParent().resolve("PACKAGE_MANAGER"));
    }
}
