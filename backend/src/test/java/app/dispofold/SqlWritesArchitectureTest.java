package app.dispofold;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Data is written only through the store, which refuses a value longer than a backup takes (data.tooLarge), and by
 * the restore's load of a backup, which reads values of that limit only, and its copy of those rows from the
 * auxiliary schema into the real tables (that one method of its file): no other code of the program or of its plugins
 * writes or deletes a row.
 */
class SqlWritesArchitectureTest {

    /** A string with a statement that writes or deletes rows. */
    static final Pattern WRITE = Pattern.compile("\"[^\"]*\\b(insert\\s+into|update\\s+[\\w.\"\\\\%$?{}]+(?:\\s+(?:as\\s+)?\\w+)?\\s+set"
            + "|merge\\s+into|delete\\s+from|truncate)\\b", Pattern.CASE_INSENSITIVE);

    /**
     * A string that begins with a statement that writes and is joined to more with a plus or continues in a call of
     * {@code concat}, {@code append} or {@code formatted} (a table name, a schema).
     */
    static final Pattern WRITE_JOINED = Pattern.compile("\"\\s*(insert\\s+into|update|delete\\s+from|merge\\s+into|truncate)\\b"
            + "(?:[^\"\\\\]|\\\\.)*\"\\s*\\)?\\s*(?:\\+|\\.\\s*(?:concat|append|formatted)\\s*\\()", Pattern.CASE_INSENSITIVE);

    /**
     * Strings joined with a plus, {@code concat} or {@code append} are one string; then a statement is found whole,
     * and one that is joined to a name or built with {@code formatted} or a {@code StringBuilder}. Not found: a
     * statement whose words come from variables or constants, or that is put together in separate statements ({@code sb.append("update "); sb.append(table);}).
     */
    static boolean writes(String text) {
        String flat = text.replaceAll("\"\\s*(?:\\+|\\)?\\s*\\.\\s*(?:concat|append)\\s*\\()\\s*\"", "");
        return WRITE.matcher(flat).find() || WRITE_JOINED.matcher(flat).find();
    }

    static final List<String> ALLOWED = List.of("app/dispofold/store/Store.java");

    /** Files that may write in one method only: the restore's copy into the real tables. */
    static final Map<String, String> ALLOWED_METHOD = Map.of("app/dispofold/backup/RestoreService.java",
            "void copy() throws SQLException, BackupException {", "app/dispofold/backup/BackupTables.java",
            "static void load(Connection c, String schema, JsonParser p, long batchCharacters) throws SQLException, IOException {");

    /** The text without the method that begins with {@code head}, its comment and up to its closing brace. */
    static String without(String text, String head) {
        int method = text.indexOf(head);
        assertThat(method).as(head).isNotNegative();
        int start = method;
        int comment = text.lastIndexOf("/**", method);
        if (comment >= 0 && text.substring(text.indexOf("*/", comment) + 2, method).isBlank()) {
            start = comment;
        }
        int depth = 0;
        for (int i = text.indexOf('{', method); i < text.length(); i++) {
            if (text.charAt(i) == '{') {
                depth++;
            } else if (text.charAt(i) == '}' && --depth == 0) {
                return text.substring(0, start) + text.substring(i + 1);
            }
        }
        throw new AssertionError("no end of " + head);
    }

    @Test
    void theCopyOfARestoreIsTheOnlyPlaceOfItsFileThatWrites() {
        String file = "class A { /** DELETE, not {@code TRUNCATE} */ void copy() throws SQLException { "
                + "s.executeUpdate(\"delete from x\"); } void other() { s.executeUpdate(\"truncate table y\"); } }";
        assertThat(WRITE.matcher(without(file, "void copy() throws SQLException {")).find()).isTrue();
        assertThat(WRITE.matcher(without(file, "void other() {")).find()).isTrue();
        assertThat(WRITE.matcher(without(without(file, "void other() {"), "void copy() throws SQLException {"))
                .find()).isFalse();
    }

    @Test
    void sqlJoinedWithPlusIsFoundToo() {
        // the keyword split between two strings, and a statement whose table name is joined in
        assertThat(writes("s.executeUpdate(\"insert \" + \"into x values (1)\");")).isTrue();
        assertThat(writes("s.executeUpdate(\"delete\"\n + \" from x\");")).isTrue();
        assertThat(writes("String q = \"update \" + table + \" set a = 1\";")).isTrue();
        assertThat(writes("String q = \"upd\" + \"ate \" + table;")).isTrue();
        assertThat(writes("String q = \"update \\\"\" + table + \"\\\" set a = 1\";")).isTrue();
        assertThat(writes("String q = \"insert into \" + schema + \".\" + table + \" (a) values (?)\";")).isTrue();
        // found by the plain pattern already
        assertThat(writes("String q = \"delete from \".concat(table);")).isTrue();
        // reading, and words that only look like it
        assertThat(writes("String q = \"select a from \" + table;")).isFalse();
        assertThat(writes("log.info(\"the update of \" + name + \" ended\");")).isFalse();
    }

    @Test
    void sqlBuiltWithFormattedConcatOrAStringBuilderIsFoundToo() {
        // a name or a placeholder between the keyword and the rest, the statement continued by a call
        assertThat(writes("String q = \"update %s set a = 1\".formatted(table);")).isTrue();
        assertThat(writes("String q = String.format(\"delete from %s where a = ?\", table);")).isTrue();
        assertThat(writes("String q = \"update \".concat(table).concat(\" set a = 1\");")).isTrue();
        assertThat(writes("sb.append(\"update \").append(table).append(\" set a = 1\");")).isTrue();
        assertThat(writes("new StringBuilder(\"insert \").append(\"into \").append(table);")).isTrue();
        assertThat(writes("sb.append(\"insert\").append(\" into x values (1)\");")).isTrue();
        assertThat(writes("sb.append(\"truncate \").append(table);")).isTrue();
        assertThat(writes("String q = String.format(\"update \\\"%s\\\" set a = 1\", t);")).isTrue();
        assertThat(writes("String q = String.format(\"update %s as d set a = 1\", t);")).isTrue();
        // reading and words that only look like it, built the same way
        assertThat(writes("String q = \"select a from %s\".formatted(table);")).isFalse();
        assertThat(writes("sb.append(\"select \").append(columns).append(\" from \").append(table);")).isFalse();
        assertThat(writes("sb.append(\"the update of \").append(name).append(\" ended\");")).isFalse();
        assertThat(writes("log.info(\"updated {} rows\".formatted(n));")).isFalse();
    }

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
                    String text = Files.readString(f);
                    if (ALLOWED_METHOD.containsKey(name)) {
                        text = without(text, ALLOWED_METHOD.get(name));
                    }
                    if (writes(text) && !ALLOWED.contains(name)) {
                        found.add(name);
                    }
                }
            }
        }
        assertThat(files).isGreaterThan(100);
        assertThat(found).as("code that writes rows outside the store").isEmpty();
    }
}
