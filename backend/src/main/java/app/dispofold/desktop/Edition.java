package app.dispofold.desktop;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/** For one commit: the tests first. */
final class Edition {

    private Edition() {
    }

    static String of(boolean flatpak, Optional<String> packageManager, boolean windows, boolean portable,
            boolean appImage) {
        throw new UnsupportedOperationException("not yet");
    }

    static Path dataDir(String edition, Path dataDir, Path programDir, Map<String, String> env) {
        throw new UnsupportedOperationException("not yet");
    }
}
