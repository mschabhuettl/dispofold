package app.dispofold.desktop.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Whether something outside the program brings its updates: Flatpak, or a package manager whose package put the
 * marker {@value #PACKAGE_MARKER} into the program folder. Then the program never updates itself.
 */
public final class Sandbox {

    private static final Path FLATPAK_INFO = Path.of("/.flatpak-info");
    /** File in the program folder (next to runtime/ and app/); its first line is the update command, if any. */
    public static final String PACKAGE_MARKER = "PACKAGE_MANAGER";

    private Sandbox() {
    }

    /** Flatpak puts {@code /.flatpak-info} into every sandbox. */
    public static boolean flatpak() {
        return Files.isRegularFile(FLATPAK_INFO);
    }

    /** The marker of this program: launcher and app run on the bundled Java, {@code <program folder>/runtime}. */
    public static Path packageMarker() {
        return Path.of(System.getProperty("java.home")).resolveSibling(PACKAGE_MARKER);
    }

    /** Without the marker empty; else the command its first line names (empty when it names none). */
    public static Optional<String> packageManager(Path marker) {
        if (!Files.isRegularFile(marker)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(marker).strip().lines().findFirst().orElse("").strip());
        } catch (IOException e) {
            return Optional.of("");
        }
    }
}
