package app.dispofold.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import app.dispofold.desktop.UpdateService.UpdateException;

class PackageRefusalTest {

    @Test
    void theRefusalNamesTheCommandOfTheMarkerAndNoOtherPackageManager() {
        // the first line of the marker as the AUR, Chocolatey and Snap packages write it
        for (String command : new String[] { "yay -Syu dispofold-bin", "choco upgrade dispofold",
                "snap refresh dispofold (aus dem Snap Store), sonst die neue Snap-Datei installieren" }) {
            UpdateException e = UpdateService.packageRefusal(command);
            assertThat(e.code()).isEqualTo("update.packageManager");
            assertThat(e.params()).isEqualTo(Map.of("command", command));
            assertThat(e.getMessage()).contains(command);
            assertThat(e.getMessage().replace(command, "")).doesNotContainPattern("yay|choco|snap|apt|dnf|zypper");
        }
    }

    @Test
    void anEmptyMarkerAsInTheStorePackageNamesNoCommand() {
        UpdateException e = UpdateService.packageRefusal("");
        assertThat(e.code()).isEqualTo("update.packageSource");
        assertThat(e.params()).isEmpty();
        assertThat(e.getMessage()).contains("Store").doesNotContainPattern("yay|choco|snap|apt|dnf|zypper");
    }
}
