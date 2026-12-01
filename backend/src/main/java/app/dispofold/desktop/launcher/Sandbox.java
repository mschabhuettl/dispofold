package app.dispofold.desktop.launcher;

import java.nio.file.Files;
import java.nio.file.Path;

/** Whether the program runs as a Flatpak: then Flatpak installs its updates, never the program itself. */
public final class Sandbox {

    private static final Path FLATPAK_INFO = Path.of("/.flatpak-info");

    private Sandbox() {
    }

    /** Flatpak puts {@code /.flatpak-info} into every sandbox. */
    public static boolean flatpak() {
        return Files.isRegularFile(FLATPAK_INFO);
    }
}
