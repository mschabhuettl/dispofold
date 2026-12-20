package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Where the derivation of the minimum per post may stop an import: a demand from the history per post stops on its
 * failure with the program's message. The folder of {@link Sp5WholeMinimumTest#chain}.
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
}
