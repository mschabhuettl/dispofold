package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.test.junit.QuarkusTest;

/**
 * A value at the limit of a backup goes through loading (as a restore) and writing (as a backup) in a JVM with
 * {@value #HEAP} of heap, on the database of the test run (PostgreSQL, or H2 in a file as in the desktop program).
 * The desktop program starts its JVM without a limit, so with a quarter of the memory: 1 GiB on a computer with
 * 4 GiB, of which this leaves the rest to the program (docs/betrieb.md).
 */
@QuarkusTest
class LargeValueTest {

    static final String HEAP = "640m";

    @TempDir
    Path folder;

    @Test
    void aValueAtTheLimitFitsIntoTheHeapOfASmallComputer() throws Exception {
        var config = ConfigProvider.getConfig();
        String kind = config.getValue("quarkus.datasource.db-kind", String.class);
        String url = "jdbc:h2:file:" + folder.resolve("probe");
        String user = "sa";
        String password = "";
        if (kind.startsWith("postgres")) {
            url = config.getValue("quarkus.datasource.jdbc.url", String.class);
            user = config.getValue("quarkus.datasource.username", String.class);
            password = config.getOptionalValue("quarkus.datasource.password", String.class).orElse("");
        }
        int chars = BackupTables.MAX_VALUE - 100;
        // the smaller heaps only measure (their result is in the log); the bound is the last one
        String result = null;
        for (String heap : List.of("384m", "448m", "512m", "576m", HEAP)) {
            Process p = new ProcessBuilder(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Xmx" + heap, "-cp", System.getProperty("java.class.path"), ValueProbe.class.getName(), url,
                    user, password, String.valueOf(chars))).redirectErrorStream(true).start();
            byte[] out = p.getInputStream().readAllBytes();
            assertThat(p.waitFor(10, TimeUnit.MINUTES)).isTrue();
            String output = new String(out, StandardCharsets.UTF_8);
            boolean ok = p.exitValue() == 0 && output.contains("loaded and written");
            String reason = output.lines().filter(l -> l.contains("Exception") || l.contains("Error")).findFirst()
                    .orElse(output.strip());
            System.out.println("LargeValueTest (" + kind + ") -Xmx" + heap + ": "
                    + (ok ? "fits" : "does not fit: " + reason));
            result = ok ? null : output;
        }
        assertThat(result).as("with -Xmx" + HEAP).isNull();
    }
}
