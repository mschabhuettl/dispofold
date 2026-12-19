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

/**
 * Absences with a time span (5ABSEN INTERVAL): the plugin takes none of them as an absence and counts them;
 * sp5_export.py, and so the command line, takes each as a whole-day absence.
 */
public class Sp5TimeSpanTest {

    public static final String SPANS = "3 Abwesenheiten mit Zeitspanne (5ABSEN INTERVAL) nicht als Abwesenheit "
            + "übernommen";

    /**
     * The folder of {@link Sp5ExportTest#folder} with a second type, ER, and these absences: Anna a whole day of U on
     * the 10th and a time span of ER on the 12th of January and on 12 December (history); Ben on the 15th a time span
     * of ER before a whole day of U, on the 20th the other way round.
     */
    public static void folder(Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        TestTables.write(dir, "5LEAVT", List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24), n("CHARGETYP", 11),
                n("DEDUCTACT", 1), n("DEDUCTOVT", 1), n("COLORBK", 11)), row(1L, "Urlaub", "U", 1L, 0L, 0L, 0L),
                row(2L, "Ersatzruhe", "ER", 1L, 0L, 0L, 0L));
        TestTables.write(dir, "5ABSEN", List.of(n("ID", 11), n("EMPLOYEEID", 11), d("DATE"), n("LEAVETYPID", 11),
                n("INTERVAL", 11)), row(1L, 1L, "2027-01-10", 1L, 0L), row(2L, 1L, "2027-01-12", 2L, 1L),
                row(3L, 1L, "2026-12-12", 2L, 1L), row(4L, 2L, "2027-01-15", 2L, 1L), row(5L, 2L, "2027-01-15", 1L, 0L),
                row(6L, 2L, "2027-01-20", 1L, 0L), row(7L, 2L, "2027-01-20", 2L, 1L));
    }

    static Sp5Export.Request request(Path dir, boolean skipTimeSpans) throws Exception {
        return new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3, 3,
                Sp5ExportTest.mapping(), null, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, true, true, 0, false,
                skipTimeSpans);
    }

    @SuppressWarnings("unchecked")
    static List<String> absences(Sp5Export.Result r) {
        List<String> result = new ArrayList<>();
        for (Map<String, Object> p : (List<Map<String, Object>>) r.dataset().get("periods")) {
            for (Map<String, Object> a : (List<Map<String, Object>>) p.get("absences")) {
                result.add(a.get("personId") + " " + a.get("date") + " " + a.get("typeCode"));
            }
        }
        return result;
    }

    @Test
    void aTimeSpanIsNoAbsenceAndTheWholeDayWinsInEitherOrder(@TempDir Path dir) throws Exception {
        folder(dir);
        Sp5Export.Result r = Sp5Export.run(request(dir, true));
        assertThat(absences(r)).containsExactly("E1 2027-01-10 U", "E2 2027-01-15 U", "E2 2027-01-20 U");
        // the three time spans of January, each row once; the one of December is history and not counted
        assertThat(r.warnings()).contains(SPANS).noneMatch(w -> w.contains("am selben Tag"));
        assertThat(r.timeSpanAbsences()).isEqualTo(3);
    }

    @Test
    void theCommandLineTakesATimeSpanAsAWholeDayAsSp5ExportDoes(@TempDir Path dir) throws Exception {
        folder(dir);
        Sp5Export.Result r = Sp5Export.run(request(dir, false));
        assertThat(absences(r)).containsExactly("E1 2027-01-10 U", "E1 2027-01-12 ER", "E2 2027-01-15 ER",
                "E2 2027-01-20 U");
        assertThat(r.warnings()).contains("2 weitere Abwesenheiten am selben Tag ignoriert")
                .noneMatch(w -> w.contains("Zeitspanne"));
        assertThat(r.timeSpanAbsences()).isZero();
        // the shortest request, the one of the command line, is the same
        Sp5Export.Result plain = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history",
                1, 3, 3, Sp5ExportTest.mapping(), null, true));
        assertThat(absences(plain)).isEqualTo(absences(r));
        assertThat(plain.warnings()).isEqualTo(r.warnings());
    }

    @Test
    void theHistoryIsTheSameWithOrWithoutTheSwitch(@TempDir Path dir) throws Exception {
        // a time span was never an absence in the history months: Anna's duty of 12 December stays
        folder(dir);
        Sp5Export.Result skip = Sp5Export.run(request(dir, true));
        Sp5Export.Result keep = Sp5Export.run(request(dir, false));
        for (String field : List.of("history", "demand", "people", "restrictions")) {
            assertThat(withoutAbsenceHours(skip.dataset().get(field))).as(field).isEqualTo(keep.dataset().get(field));
        }
        assertThat(skip.reportRows()).isEqualTo(keep.reportRows());
    }

    @Test
    void aDutyOnAnIgnoredShiftOnATimeSpanDayBecomesTheAbsenceForSuchDuties(@TempDir Path dir) throws Exception {
        // Anna on X2 (ignored, 06:00-14:00) on the 12th, the day of her time span: as on any day without absence
        folder(dir);
        List<Object[]> duties = new ArrayList<>();
        long id = 1;
        for (int day = 1; day <= 31; day++) {
            String date = String.format("2026-12-%02d", day);
            duties.add(row(id++, 1L, day % 2 == 0 ? 1L : 2L, date, 0L));
            duties.add(row(id++, 2L, day % 3 == 0 ? 3L : 1L, date, 0L));
        }
        duties.add(row(id++, 1L, 1L, "2027-01-05", 0L));
        duties.add(row(id++, 1L, 3L, "2027-01-12", 0L));
        TestTables.write(dir, "5MASHI", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("SHIFTID", 11), d("DATE"),
                n("TYPE", 11)), duties.toArray(new Object[0][]));
        String ext = "Dienste auf ignorierten Schichten im 2027-01: 1 Tage, 8.0 Stunden als Abwesenheit 'EXT' "
                + "übernommen";
        Sp5Export.Result skip = Sp5Export.run(request(dir, true));
        assertThat(absences(skip)).containsExactly("E1 2027-01-10 U", "E1 2027-01-12 EXT", "E2 2027-01-15 U",
                "E2 2027-01-20 U");
        assertThat(skip.warnings()).contains(ext, SPANS);
        Sp5Export.Result keep = Sp5Export.run(request(dir, false));
        assertThat(absences(keep)).contains("E1 2027-01-12 ER").doesNotContain("E1 2027-01-12 EXT");
        assertThat(keep.warnings()).doesNotContain(ext);
    }

    /**
     * The history entries without their absence hours: the switch is on in Dispofold only, which writes them as well
     * (see Sp5HistoryAbsenceTest); other values unchanged.
     */
    @SuppressWarnings("unchecked")
    static Object withoutAbsenceHours(Object value) {
        if (!(value instanceof List<?> list)) {
            return value;
        }
        return list.stream().map(e -> {
            if (!(e instanceof Map<?, ?> m) || !m.containsKey("absenceHours")) {
                return e;
            }
            Map<String, Object> copy = new java.util.LinkedHashMap<>((Map<String, Object>) m);
            copy.remove("absenceHours");
            return copy;
        }).toList();
    }
}
