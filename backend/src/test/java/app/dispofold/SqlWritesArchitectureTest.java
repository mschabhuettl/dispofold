package app.dispofold;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Data is written only through the store, which refuses a value longer than a backup takes (data.tooLarge), and by
 * the restore's load of a backup, which reads values of that limit only, and its copy of those rows from the
 * auxiliary schema into the real tables: no other code of the program or of its plugins writes a row.
 */
class SqlWritesArchitectureTest {

    static final Pattern WRITE = Pattern.compile(
            "\"[^\"]*\\b(insert\\s+into|update\\s+[\\w.\"]+\\s+set|merge\\s+into)\\b", Pattern.CASE_INSENSITIVE);

    static final List<String> ALLOWED = List.of("app/dispofold/store/Store.java",
            "app/dispofold/backup/BackupTables.java", "app/dispofold/backup/RestoreService.java");

    @Test
    void onlyTheStoreAndTheLoadOfABackupWriteRows() throws Exception {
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
                    if (WRITE.matcher(Files.readString(f)).find() && !ALLOWED.contains(name)) {
                        found.add(name);
                    }
                }
            }
        }
        assertThat(files).isGreaterThan(100);
        assertThat(found).as("code that writes rows outside the store").isEmpty();
    }
}
