package app.dispofold;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** The logs of the containers have a limit in size and number (docs/betrieb.md, Protokolle). */
class ComposeLogRotationTest {

    @Test
    void everyServiceOfTheComposeFileKeepsAtMostFiveLogFilesOfTenMegabytes() throws Exception {
        String text = Files.readString(Path.of("../docker-compose.yml"));
        assertThat(text).contains("max-size: \"10m\"").contains("max-file: \"5\"").contains("driver: json-file");
        String services = text.substring(text.indexOf("\nservices:\n"), text.indexOf("\nvolumes:\n"));
        Matcher service = Pattern.compile("(?m)^  ([a-z][a-z0-9_-]*):$").matcher(services);
        int count = 0;
        while (service.find()) {
            count++;
            // the block of this service up to the next one
            Matcher next = Pattern.compile("(?m)^  [a-z][a-z0-9_-]*:$").matcher(services);
            String block = next.find(service.end()) ? services.substring(service.end(), next.start())
                    : services.substring(service.end());
            assertThat(block).as(service.group(1)).contains("logging: *logging");
        }
        assertThat(count).isEqualTo(3);
    }
}
