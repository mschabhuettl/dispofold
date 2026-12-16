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
 * Revisions are tokens of optimistic locking (docs/datenformat.md, "Vollsicherung"): only their equality counts. A
 * restore gives every restored row one new revision, whatever their sizes and order were, so no code of the program,
 * of its plugins or of the pages may compare revisions by size or take their largest. The store, which guards the
 * limit of a revision, and the restore, which takes the base above every revision in use, are the exceptions.
 */
class RevisionOrderArchitectureTest {

    /**
     * A revision on either side of {@code <, >, <=, >=} written with spaces around it (not {@code ->}, {@code =>} or
     * generics), or in max/min.
     */
    static final Pattern ORDER = Pattern.compile("[rR]evision\\w*(\\(\\))?\\s+[<>]=?\\s"
            + "|\\s[<>]=?\\s+[\\w.()]*[rR]evision|Math\\.(max|min)\\([^;\\n]*[rR]evision");

    static final List<String> ALLOWED = List.of("app/dispofold/store/Store.java",
            "app/dispofold/backup/RestoreService.java", "app/dispofold/backup/RestoreSchema.java");

    @Test
    void noRevisionIsComparedBySize() throws Exception {
        List<Path> roots = new ArrayList<>(List.of(Path.of("src/main/java"), Path.of("../frontend/src")));
        try (Stream<Path> plugins = Files.list(Path.of("../plugins"))) {
            plugins.map(p -> p.resolve("backend/src/main/java")).filter(Files::isDirectory).forEach(roots::add);
        }
        List<String> found = new ArrayList<>();
        int files = 0;
        for (Path root : roots) {
            try (Stream<Path> s = Files.walk(root)) {
                for (Path f : s.filter(p -> p.toString().matches(".*\\.(java|js|mjs)$")).toList()) {
                    files++;
                    String name = root.relativize(f).toString().replace('\\', '/');
                    List<String> lines = Files.readAllLines(f);
                    for (int i = 0; i < lines.size(); i++) {
                        if (ORDER.matcher(lines.get(i)).find() && !ALLOWED.contains(name)) {
                            found.add(name + ":" + (i + 1) + ": " + lines.get(i).strip());
                        }
                    }
                }
            }
        }
        assertThat(files).isGreaterThan(150);
        assertThat(found).as("revisions compared by size").isEmpty();
    }

    @Test
    void thePatternFindsComparisonsAndNothingElse() {
        for (String order : List.of("if (revision > known)", "a.revision() >= b", "x < periodRevision",
                "Math.max(revision, 1)", "next <= rulesRevision")) {
            assertThat(ORDER.matcher(order).find()).as(order).isTrue();
        }
        for (String other : List.of("revision -> revision + 1", "Set<String> REVISIONS", "revision == known",
                "(r) => r.revision", "List<Revision> all", "revision != importedRevision")) {
            assertThat(ORDER.matcher(other).find()).as(other).isFalse();
        }
    }
}
