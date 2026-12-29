package app.dispofold;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * A sandbox (snap, Flatpak, AppImage, MSIX) can answer differently where the file system is asked about itself: in a
 * snap {@code Files.getFileStore} throws "Mount point not found" for any folder, which once failed every restore
 * (the backup before it counted the failure as a failed backup). So the store of a path is only asked in the classes
 * below, each of which treats a failed lookup as "unknown" and goes on (tests: RestoreTest for the restore,
 * ShellProtocolTest for the folders; the lookup of the backup service is guarded by its catch only). New code that needs it goes there or is added here with its own test.
 */
class StoreLookupArchitectureTest {

    static final Set<String> TOLERANT = Set.of("app/dispofold/backup/RestoreService.java",
            "app/dispofold/backup/BackupService.java", "app/dispofold/desktop/launcher/Folders.java");

    static boolean asksForTheStore(String text) {
        return text.matches("(?s).*\\bgetFileStore\\s*\\(.*") || text.matches("(?s).*::\\s*getFileStore\\b.*");
    }

    @Test
    void theMatcherSeesBothFormsAndNothingElse() {
        assertThat(asksForTheStore("long u = Files.getFileStore(p).getUsableSpace();")).isTrue();
        assertThat(asksForTheStore("StoreOf s = Files::getFileStore;")).isTrue();
        assertThat(asksForTheStore("long u = p.toFile().getUsableSpace();")).isFalse();
    }

    @Test
    void onlyTheToleratingClassesAskForTheStoreOfAPath() throws Exception {
        List<Path> roots = new ArrayList<>(List.of(Path.of("src/main/java")));
        try (Stream<Path> plugins = Files.list(Path.of("../plugins"))) {
            plugins.map(p -> p.resolve("backend/src/main/java")).filter(Files::isDirectory).forEach(roots::add);
        }
        List<String> found = new ArrayList<>();
        int files = 0;
        for (Path root : roots) {
            try (Stream<Path> s = Files.walk(root)) {
                for (Path f : s.filter(p -> p.toString().endsWith(".java")).toList()) {
                    files++;
                    String name = root.relativize(f).toString().replace('\\', '/');
                    if (asksForTheStore(Files.readString(f)) && !TOLERANT.contains(name)) {
                        found.add(name);
                    }
                }
            }
        }
        assertThat(files).isGreaterThan(100);
        assertThat(found).as("code that asks for the store of a path outside the tolerant classes").isEmpty();
    }
}
