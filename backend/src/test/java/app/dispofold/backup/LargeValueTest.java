package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import app.dispofold.security.BodyLimit;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Large values on the database of the test run (PostgreSQL, or H2 in a file as in the desktop program), each in a
 * JVM of its own: the limit of a value in a backup exactly, and the memory the largest row the program can store
 * needs when it is restored and backed up: the row of the data set with both its values ({@code doc} and
 * {@code baseline}) as large as an import can make them, {@link BodyLimit#SMALL} bytes each.
 */
@QuarkusTest
class LargeValueTest {

    /** The heaps tried in turn; the first that suffices is the measured need. */
    static final List<String> HEAPS = List.of("128m", "192m", "256m", "320m", "384m", "448m", "512m", "640m",
            "768m", "1024m", "1536m");

    @TempDir
    Path folder;

    String kind;
    String url;
    String user;
    String password;

    @BeforeEach
    void database() {
        var config = ConfigProvider.getConfig();
        kind = config.getValue("quarkus.datasource.db-kind", String.class);
        url = "jdbc:h2:file:" + folder.resolve("probe");
        user = "sa";
        password = "";
        if (kind.startsWith("postgres")) {
            url = config.getValue("quarkus.datasource.jdbc.url", String.class);
            user = config.getValue("quarkus.datasource.username", String.class);
            password = config.getOptionalValue("quarkus.datasource.password", String.class).orElse("");
        }
    }

    @Test
    void aValueOfExactlyTheLimitGoesThroughAndOneCharacterMoreIsRefused() throws Exception {
        String output = probe("1536m", "limit");
        assertThat(output).contains("limit as stated");
    }

    @Test
    void theLargestValueTheProgramCanStoreIsMeasured() throws Exception {
        // the server with PostgreSQL in a container of 2 GB (75 % for Java), the desktop program with H2 on a
        // computer of 4 GiB (a quarter for Java): the largest value has to fit there
        String bound = kind.startsWith("postgres") ? "1536m" : "1024m";
        for (String character : List.of("a", "€")) {
            int chars = (int) (BodyLimit.SMALL / character.getBytes(StandardCharsets.UTF_8).length);
            List<String> failed = new ArrayList<>();
            String fits = null;
            for (String heap : HEAPS) {
                String output = probe(heap, "measure", String.valueOf(chars), character);
                if (output.contains("loaded and written")) {
                    fits = heap;
                    break;
                }
                failed.add(heap);
                if (heap.equals(bound)) {
                    break;
                }
            }
            System.out.println("LargeValueTest (" + kind + "): two values of " + BodyLimit.SMALL
                    + " bytes in UTF-8, " + chars + " characters '" + character + "': fits with -Xmx" + fits + ", not with " + failed);
            assertThat(fits).as(kind + ", '" + character + "', up to -Xmx" + bound).isNotNull();
        }
    }

    /** The output of the probe in a JVM with {@code heap}; empty if it failed (the reason is in the log). */
    String probe(String heap, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx" + heap, "-cp",
                System.getProperty("java.class.path"), ValueProbe.class.getName(), url, user, password));
        command.addAll(List.of(args));
        Path log = Files.createTempFile(folder, "probe", ".log");
        Process p = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        if (!p.waitFor(2, TimeUnit.MINUTES)) {
            // a run takes seconds; short of memory, H2 may not finish closing its file: does not fit either
            p.destroyForcibly().waitFor();
            System.out.println("LargeValueTest (" + kind + ") -Xmx" + heap + " " + String.join(" ", args)
                    + ": did not end within 2 minutes");
            return "";
        }
        String output = Files.readString(log, StandardCharsets.UTF_8);
        if (p.exitValue() == 0) {
            return output;
        }
        // the exception and where in the program or the driver it happened
        System.out.println("LargeValueTest (" + kind + ") -Xmx" + heap + " " + String.join(" ", args)
                + ": " + output.lines().filter(l -> l.contains("Exception") || l.contains("Error")
                        || l.contains("app.dispofold") || l.contains("org.postgresql") || l.contains("org.h2"))
                        .limit(4).map(String::strip).reduce((x, y) -> x + " | " + y).orElse(output.strip()));
        return "";
    }
}
