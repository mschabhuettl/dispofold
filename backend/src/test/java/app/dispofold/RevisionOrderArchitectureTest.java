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
 * of its plugins or of the pages may compare revisions by size, take their largest or sort by them. The store, which
 * guards the limit of a revision, and the restore, which takes the base above every revision in use, are the
 * exceptions. A guard by pattern, not a proof: a comparison through a helper method goes unnoticed.
 */
class RevisionOrderArchitectureTest {

    /** The direct forms of ordering revisions, each by itself. */
    static final List<Pattern> ORDER = List.of(
            // a revision left of <, >, <=, >= (not ->, =>, <<, >>, a closing tag, a type name as in List<Revision>)
            Pattern.compile("(?<![\\w$])(?:[a-z_$][\\w$.]*[rR]|r)evision\\w*(\\(\\))?\\s*[<>](?![<>/])"),
            // a revision right of it, after an operand that is no type name (List<String> revisions is none)
            Pattern.compile("(?:(?<![\\w$.])[a-z_$][\\w$.]*(\\(\\))?|\\b\\d+|\\))\\s*[<>]=?\\s*"
                    + "([a-z_$][\\w$.]*)?[rR]evision"),
            Pattern.compile("Math\\.(max|min)\\([^;\\n]*[rR]evision"),
            // streams and comparators
            Pattern.compile("[rR]evision[^;\\n]*\\)\\s*\\.\\s*(max|min)\\("),
            Pattern.compile("Comparator\\.comparing(Long|Int)?\\([^;\\n]*[rR]evision"),
            Pattern.compile("(Long|Integer)\\.compare\\([^;\\n]*[rR]evision"),
            // SQL
            Pattern.compile("(?i)\\b(max|min)\\s*\\(\\s*\\w*revision\\w*\\s*\\)|order\\s+by\\s+[\\w.]*revision"),
            // sorting by subtraction (JavaScript)
            Pattern.compile("[rR]evision\\w*(\\(\\))?\\s*-\\s*[\\w$.]*[rR]evision"));

    static final List<String> ALLOWED = List.of("app/dispofold/store/Store.java",
            "app/dispofold/backup/RestoreService.java", "app/dispofold/backup/RestoreSchema.java");

    static boolean orders(String line) {
        return ORDER.stream().anyMatch(p -> p.matcher(line).find());
    }

    @Test
    void noRevisionIsComparedBySize() throws Exception {
        List<Path> roots = new ArrayList<>(List.of(Path.of("src/main/java"), Path.of("../frontend/src")));
        try (Stream<Path> plugins = Files.list(Path.of("../plugins"))) {
            for (Path plugin : plugins.toList()) {
                Stream.of(plugin.resolve("backend/src/main/java"), plugin.resolve("frontend"))
                        .filter(Files::isDirectory).forEach(roots::add);
            }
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
                        if (orders(lines.get(i)) && !ALLOWED.contains(name)) {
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
    void thePatternsFindTheDirectFormsAndNothingElse() {
        for (String order : List.of("if (revision > known)", "a.revision() >= b", "x < periodRevision",
                "Math.max(revision, 1)", "next <= rulesRevision", "if (revision>known)", "known<revision",
                "rows.stream().mapToLong(Row::revision).max()", "Comparator.comparingLong(Period::revision)",
                "list.sorted(Comparator.comparing(Row::revision))", "select max(revision) from period",
                "SELECT MAX(imported_revision) FROM dataset", "order by revision desc",
                "list.sort((a, b) => a.revision - b.revision)", "Long.compare(a.revision(), b.revision())")) {
            assertThat(orders(order)).as(order).isTrue();
        }
        for (String other : List.of("revision -> revision + 1", "Set<String> REVISIONS", "revision == known",
                "(r) => r.revision", "List<Revision> all", "revision != importedRevision",
                "List<String> revisions = List.of()", "Map<String, Long> revisions", "<td>${revision}</td>",
                "x.revision</b>", "revision - 1", "update period set revision = 1")) {
            assertThat(orders(other)).as(other).isFalse();
        }
    }
}
