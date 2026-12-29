package app.dispofold.desktop.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/**
 * The rotation of the desktop app's log for real: the options the launcher passes ({@link ProcessRunner#logProperties})
 * with a limit of 50 KB, a running application that writes until the file has rotated many times.
 */
@QuarkusTest
@TestProfile(LogRotationTest.SmallLog.class)
class LogRotationTest {

    /** The same path in the class loader of the profile and in that of the test (a static field is made twice). */
    static final Path FOLDER = Path.of("target/log-rotation-test").toAbsolutePath();

    /** The launcher's options as the configuration of this application, with 50 KB as the limit. */
    public static class SmallLog implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            // before the application opens its log: files of an earlier run must not stand for those of this one
            clear();
            Map<String, String> config = new LinkedHashMap<>();
            for (String option : ProcessRunner.logProperties(FOLDER.resolve("app-test.log"), "50K")) {
                String[] kv = option.substring("-D".length()).split("=", 2);
                config.put(kv[0], kv[1]);
            }
            return config;
        }

        private static void clear() {
            if (!Files.isDirectory(FOLDER)) {
                return;
            }
            try (Stream<Path> files = Files.list(FOLDER)) {
                for (Path f : files.toList()) {
                    Files.delete(f);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    @Test
    void theLogRotatesAtTheLimitAndKeepsAtMostFourOlderFiles() throws Exception {
        Logger log = Logger.getLogger("app.dispofold.test.rotation");
        String line = "x".repeat(200);
        // 3000 lines of about 250 bytes are 15 times the limit
        for (int i = 0; i < 3000; i++) {
            log.infof("line %d %s", i, line);
        }
        try (Stream<Path> files = Files.list(FOLDER)) {
            Map<String, Long> sizes = new java.util.TreeMap<>();
            for (Path f : files.toList()) {
                sizes.put(f.getFileName().toString(), Files.size(f));
            }
            assertThat(sizes.keySet()).as("files %s", sizes)
                    .containsExactlyInAnyOrder("app-test.log", "app-test.log.1", "app-test.log.2", "app-test.log.3",
                            "app-test.log.4");
            // none grows far beyond the limit (a line may end the file past it)
            assertThat(sizes.values()).allSatisfy(size -> assertThat(size).isLessThan(51_200 + 1024));
        }
    }
}
