package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Where the derivation of the minimum per post may stop an import and where it runs at all: only a demand from the
 * history per post stops on its failure (with the program's message); with the demand from SP5 it is a comparison
 * only, and the command line does not derive it. The folder of {@link Sp5WholeMinimumTest#chain}.
 */
class Sp5DemandMinimumGuardTest {

    /** As the plugin asks: demand from the history or from SP5, per post or per segment. */
    static Sp5Export.Request request(Path dir, String demand, boolean wholeMinimum) throws Exception {
        return new Sp5Export.Request(dir, "2027-01", null, 1, null, null, demand, 1, 3, 3, Sp5ExportTest.mapping(),
                null, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0, false, false, wholeMinimum, true);
    }

    @Test
    void aFailureOfTheDemandPerPostFromTheHistoryStopsWithTheProgramsMessage(@TempDir Path dir) throws Exception {
        Sp5WholeMinimumTest.chain(dir);
        try (PostMinimaFailure f = new PostMinimaFailure()) {
            assertThatThrownBy(() -> Sp5Export.run(request(dir, "history", true)))
                    .isInstanceOf(Sp5Export.Sp5Error.class)
                    .hasMessageStartingWith("Mindestbedarf je Dienstplatz im Bereich AN nicht berechnet");
        }
    }

    @Test
    void withTheDemandFromSp5TheDerivationNeverStopsAndNamesNoMinimumHours(@TempDir Path dir) throws Exception {
        Sp5WholeMinimumTest.chain(dir);
        Sp5Export.Result plain = Sp5Export.run(request(dir, "sp5", true));
        assertThat(plain.warnings()).noneMatch(w -> w.startsWith("Mindestbedarf aus der Historie"));
        try (PostMinimaFailure f = new PostMinimaFailure()) {
            Sp5Export.Result failed = Sp5Export.run(request(dir, "sp5", true));
            assertThat(failed.dataset().get("demand")).isEqualTo(plain.dataset().get("demand"));
            assertThat(failed.warnings()).anySatisfy(w -> assertThat(w)
                    .startsWith("Mindestbedarf je Dienstplatz im Bereich AN nicht berechnet")
                    .endsWith("der Bedarf aus SP5 ist davon nicht betroffen"));
        }
    }

    @Test
    void theCommandLineDoesNotDeriveTheMinimumPerPost(@TempDir Path dir) throws Exception {
        Path data = dir.resolve("ordner");
        Files.createDirectory(data);
        Sp5WholeMinimumTest.chain(data);
        Path mapping = dir.resolve("mapping.json");
        Files.writeString(mapping, Sp5ExportTest.MAPPING);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        String[] args = { "--data", data.toString(), "--month", "2027-01", "--history-months", "1", "--mapping",
            mapping.toString(), "--out", dir.resolve("d.json").toString(), "--report", dir.resolve("r.csv").toString() };
        try (PostMinimaFailure f = new PostMinimaFailure()) {
            assertThat(Sp5Main.run(args, new PrintStream(err, true, StandardCharsets.UTF_8))).isZero();
        }
        assertThat(err.toString(StandardCharsets.UTF_8)).doesNotContain("Mindestbedarf je Dienstplatz");
    }
}
