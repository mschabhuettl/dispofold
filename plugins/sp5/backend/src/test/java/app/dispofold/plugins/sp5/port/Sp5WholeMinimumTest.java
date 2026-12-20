package app.dispofold.plugins.sp5.port;

import static app.dispofold.plugins.sp5.port.TestTables.c;
import static app.dispofold.plugins.sp5.port.TestTables.d;
import static app.dispofold.plugins.sp5.port.TestTables.n;
import static app.dispofold.plugins.sp5.port.TestTables.row;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The minimum of the demand from the history only where duties covered it as a whole (Dispofold only). */
class Sp5WholeMinimumTest {

    /** The folder of Sp5ExportTest with A1 06:00-16:00 on odd and A2 08:00-18:00 on even days of December 2026. */
    static void staggered(Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        List<TestTables.Field> shift = new ArrayList<>(List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24),
                n("HIDE", 1), n("COLORBK", 11)));
        for (int i = 0; i < 8; i++) {
            shift.add(c("STARTEND" + i, 36));
        }
        String[][] shifts = { { "A1", "06:00-16:00" }, { "A2", "08:00-18:00" } };
        List<Object[]> rows = new ArrayList<>();
        for (int s = 0; s < shifts.length; s++) {
            List<Object> r = new ArrayList<>(List.of((long) s + 1, "Dienst " + shifts[s][0], shifts[s][0], 0L, 0L));
            for (int i = 0; i < 8; i++) {
                r.add(Sp5ExportTest.ascii(shifts[s][1]));
            }
            rows.add(r.toArray());
        }
        TestTables.write(dir, "5SHIFT", shift, rows.toArray(new Object[0][]));
        List<Object[]> duties = new ArrayList<>();
        for (int day = 1; day <= 31; day++) {
            duties.add(row((long) day, 1L, day % 2 == 1 ? 1L : 2L, String.format("2026-12-%02d", day), 0L));
        }
        TestTables.write(dir, "5MASHI", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("SHIFTID", 11), d("DATE"),
                n("TYPE", 11)), duties.toArray(new Object[0][]));
    }

    /**
     * The folder of Sp5ExportTest with a day duty of Anna every day of December 2026, A1 06:00-18:00 to the 14th and
     * A2 06:30-18:30 from the 15th, and the night duty N1 18:00-06:00 of Ben on every day but the 7th.
     */
    static void chain(Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        List<TestTables.Field> shift = new ArrayList<>(List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24),
                n("HIDE", 1), n("COLORBK", 11)));
        for (int i = 0; i < 8; i++) {
            shift.add(c("STARTEND" + i, 36));
        }
        String[][] shifts = { { "A1", "06:00-18:00" }, { "A2", "06:30-18:30" }, { "N1", "18:00-06:00" } };
        List<Object[]> rows = new ArrayList<>();
        for (int s = 0; s < shifts.length; s++) {
            List<Object> r = new ArrayList<>(List.of((long) s + 1, "Dienst " + shifts[s][0], shifts[s][0], 0L, 0L));
            for (int i = 0; i < 8; i++) {
                r.add(Sp5ExportTest.ascii(shifts[s][1]));
            }
            rows.add(r.toArray());
        }
        TestTables.write(dir, "5SHIFT", shift, rows.toArray(new Object[0][]));
        List<Object[]> duties = new ArrayList<>();
        long id = 1;
        for (int day = 1; day <= 31; day++) {
            String date = String.format("2026-12-%02d", day);
            duties.add(row(id++, 1L, day <= 14 ? 1L : 2L, date, 0L));
            if (day != 7) {
                duties.add(row(id++, 2L, 3L, date, 0L));
            }
        }
        TestTables.write(dir, "5MASHI", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("SHIFTID", 11), d("DATE"),
                n("TYPE", 11)), duties.toArray(new Object[0][]));
    }

    static Sp5Export.Request request(Path dir, boolean wholeMinimum) throws Exception {
        return new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3, 3, Sp5ExportTest.mapping(),
                null, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0, false, false, wholeMinimum);
    }

    /** The windows of the rules of a day type: from-to min/max. */
    @SuppressWarnings("unchecked")
    static List<String> windows(Sp5Export.Result r, String day) {
        return ((List<Map<String, Object>>) r.dataset().get("demand")).stream()
                .filter(x -> x.get("date") == null && ((List<Object>) x.get("days")).contains(day))
                .map(x -> x.get("from") + "-" + x.get("to") + " " + x.get("min") + "/" + x.get("max")).toList();
    }

    @Test
    void staggeredDutiesGiveAMinimumOnlyWhereTheyOverlap(@TempDir Path dir) throws Exception {
        staggered(dir);
        // on the Mondays A1 twice and A2 twice: each segment's median is 1, together a window only 12 hours cover
        Sp5Export.Result segments = Sp5Export.run(request(dir, false));
        assertThat(windows(segments, "MON")).containsExactly("06:00-18:00 1/1");
        Sp5Export.Result whole = Sp5Export.run(request(dir, true));
        assertThat(windows(whole, "MON")).containsExactly("06:00-08:00 0/1", "08:00-16:00 1/1", "16:00-18:00 0/1");
        // on the Tuesdays A1 three times of five: its span stays
        assertThat(windows(whole, "TUE")).isEqualTo(windows(segments, "TUE"))
                .containsExactly("06:00-16:00 1/1", "16:00-18:00 0/1");
        // the command line (as sp5_export.py) takes each segment on its own
        Sp5Export.Request plain = new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3, 3,
                Sp5ExportTest.mapping(), null, true);
        assertThat(Sp5Export.run(plain).dataset().get("demand")).isEqualTo(segments.dataset().get("demand"));
    }

    @Test
    void theNightAfterDayDutiesOfTwoStartsKeepsItsMinimum(@TempDir Path dir) throws Exception {
        chain(dir);
        // on the Mondays A1 twice and A2 twice, the night on three of them
        Sp5Export.Result segments = Sp5Export.run(request(dir, false));
        assertThat(windows(segments, "MON")).containsExactly("06:00-18:00 1/1", "18:00-18:30 2/2",
                "18:30-06:00 1/1");
        Sp5Export.Result whole = Sp5Export.run(request(dir, true));
        assertThat(windows(whole, "MON")).containsExactly("06:00-06:30 0/1", "06:30-18:00 1/1", "18:00-18:30 1/2",
                "18:30-06:00 1/1");
        // the import names the minimum hours both ways and where a minimum falls to 0
        assertThat(whole.warnings()).anySatisfy(w -> assertThat(w).startsWith("Mindestbedarf aus der Historie")
                .contains("MON 06:00-06:30").contains("zu prüfen"));
        assertThat(segments.warnings()).noneMatch(w -> w.startsWith("Mindestbedarf aus der Historie"));
        // the same in the result, either way, for a preview before the choice
        for (Sp5Export.Result r : List.of(segments, whole)) {
            assertThat(r.demandMinimum()).hasSize(1);
            Sp5Export.DemandMinimum m = r.demandMinimum().get(0);
            assertThat(m.areaId()).isEqualTo("AN");
            assertThat(m.fellToZero()).contains(new Sp5Export.Fallen("MON", "06:00", "06:30"));
            assertThat(m.minutesPost()).isLessThan(m.minutesSegment());
            // on the Mondays 30 person minutes at 06:00 and 30 at 18:00 less
            assertThat(m.dayTypes()).filteredOn(d -> d.dayType().equals("MON")).singleElement()
                    .satisfies(d -> assertThat(d.minutesSegment() - d.minutesPost()).isEqualTo(60));
        }
    }

    @Test
    void aFailureOfTheDerivationPerPostNeverStopsAnImportOfTheMinimumOfEachSegment(@TempDir Path dir) throws Exception {
        chain(dir);
        Sp5Export.Result plain = Sp5Export.run(request(dir, false));
        var derivation = Sp5Import.postMinima;
        Sp5Import.postMinima = (profile, days) -> {
            throw new IllegalStateException("forced");
        };
        try {
            // with the minimum of each segment the import goes on, the same demand, and says so
            Sp5Export.Result segments = Sp5Export.run(request(dir, false));
            assertThat(segments.dataset().get("demand")).isEqualTo(plain.dataset().get("demand"));
            assertThat(segments.warnings()).anySatisfy(w -> assertThat(w)
                    .startsWith("Mindestbedarf je Dienstplatz im Bereich AN nicht berechnet"));
            assertThat(segments.demandMinimum()).isEmpty();
            // with the minimum per post it fails, with the program's message
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> Sp5Export.run(request(dir, true)))
                    .isInstanceOf(Sp5Export.Sp5Error.class)
                    .hasMessage("Mindestbedarf je Dienstplatz im Bereich AN nicht berechnet (unerwarteter Fehler "
                            + "IllegalStateException); der Bedarf aus der Historie wurde nicht übernommen");
        } finally {
            Sp5Import.postMinima = derivation;
        }
    }

    @Test
    void withTheMaximumAtTheMinimumAWindowWithMinimumZeroHasNoMaximum(@TempDir Path dir) throws Exception {
        chain(dir);
        // at most nobody at the edges would make every duty there overstaffing on every day: no maximum there
        Sp5Export.Result whole = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1,
                3, 3, Sp5ExportTest.mapping(), null, true, "groups", 3, Sp5Export.DEMAND_MAX_MIN, false, false, 0,
                false, false, true));
        assertThat(windows(whole, "MON")).containsExactly("06:00-06:30 0/null", "06:30-18:00 1/1",
                "18:00-18:30 1/1", "18:30-06:00 1/1");
        staggered(dir);
        // the same with the minimum of each segment, where a segment had nobody on half of the days
        Sp5Export.Result segments = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 1, null, null,
                "history", 1, 3, 3, Sp5ExportTest.mapping(), null, true, "groups", 3, Sp5Export.DEMAND_MAX_MIN, false,
                false, 0, false, false, false));
        assertThat(windows(segments, "TUE")).containsExactly("06:00-16:00 1/1", "16:00-18:00 0/null");
    }
}

