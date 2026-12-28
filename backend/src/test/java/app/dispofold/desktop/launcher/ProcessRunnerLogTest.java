package app.dispofold.desktop.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/** The log of the desktop app has a limit in size and number. */
class ProcessRunnerLogTest {

    @Test
    void theAppWritesItsLogToItsFileWithARotationBySizeAndNumber() {
        List<String> p = ProcessRunner.logProperties(Path.of("/data/logs/app-1.2.3.log"));
        assertThat(p).contains("-Dquarkus.log.file.enable=true", "-Dquarkus.log.file.path=/data/logs/app-1.2.3.log",
                "-Dquarkus.log.file.rotation.max-file-size=10M", "-Dquarkus.log.file.rotation.max-backup-index=4",
                "-Dquarkus.log.console.enable=false", "-Dquarkus.log.file.rotation.rotate-on-boot=false");
    }
}
