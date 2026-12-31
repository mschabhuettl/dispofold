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

/** The demand after midnight from the history lies on the day after its start day, as the history has it (Dispofold only). */
public class Sp5NightWindowsTest {

    /**
     * The folder of Sp5ExportTest with N1 22:00-07:00 of Anna every day of December 2026 and N2 22:00-01:00 of Ben,
     * but N1 on Tuesday the 1st: on the Tuesdays two until 01:00, then one, on one of five days two.
     */
    public static void nights(Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        List<TestTables.Field> shift = new ArrayList<>(List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24),
                n("HIDE", 1), n("COLORBK", 11)));
        for (int i = 0; i < 8; i++) {
            shift.add(c("STARTEND" + i, 36));
        }
        String[][] shifts = { { "N1", "22:00-07:00" }, { "N2", "22:00-01:00" } };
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
            duties.add(row(id++, 1L, 1L, date, 0L));
            duties.add(row(id++, 2L, day == 1 ? 1L : 2L, date, 0L));
        }
        TestTables.write(dir, "5MASHI", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("SHIFTID", 11), d("DATE"),
                n("TYPE", 11)), duties.toArray(new Object[0][]));
    }

    /** A special duty of Ben on Tuesday the 8th with two spans that overlap, read as one until the day after next. */
    public static Path overlappingSpans(Path dir) throws Exception {
        TestTables.write(dir, "5SPSHI", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("SHIFTID", 11), d("DATE"),
                c("STARTEND", 36), n("TYPE", 11)), row(1L, 2L, 2L, "2026-12-08",
                        Sp5ExportTest.ascii("20:00-06:00;22:00-06:00"), 0L));
        return dir.resolve("5SPSHI.DBF");
    }

    static Sp5Export.Request request(Path dir, boolean nightMinima) throws Exception {
        return new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3, 3, Sp5ExportTest.mapping(),
                null, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0, false, false, false, nightMinima);
    }

    /** The windows of the rules of a day type: from-to min/max, those on the day after with "after" in front. */
    @SuppressWarnings("unchecked")
    static List<String> windows(Sp5Export.Result r, String day) {
        return ((List<Map<String, Object>>) r.dataset().get("demand")).stream()
                .filter(x -> x.get("date") == null && ((List<Object>) x.get("days")).contains(day))
                .map(x -> (x.containsKey("nextDay") ? "after " : "") + x.get("from") + "-" + x.get("to") + " " + x.get("min") + "/" + x.get("max")).toList();
    }

    @Test
    void eachPartOfTheNightHasItsOwnWindow(@TempDir Path dir) throws Exception {
        nights(dir);
        // as sp5_export.py (and the command line): one window, the second person until 01:00 lost
        Sp5Export.Result old = Sp5Export.run(request(dir, false));
        assertThat(windows(old, "TUE")).containsExactly("22:00-07:00 1/2");
        Sp5Export.Request plain = new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3, 3,
                Sp5ExportTest.mapping(), null, true);
        assertThat(Sp5Export.run(plain).dataset().get("demand")).isEqualTo(old.dataset().get("demand"));
        assertThat(old.dataset().get("version")).isEqualTo(2L);
        // exact: two until 01:00, then one, at most two; only the part after 01:00 is a rule for the day after, and
        // only where the field is set does the dataset need version 4
        Sp5Export.Result exact = Sp5Export.run(request(dir, true));
        assertThat(windows(exact, "TUE")).containsExactly("22:00-01:00 2/2", "after 01:00-07:00 1/2");
        assertThat(windows(exact, "WED")).containsExactly("22:00-01:00 2/2", "after 01:00-07:00 1/1");
        assertThat(exact.dataset().get("version")).isEqualTo(4L);
        assertThat(new String(Sp5Export.datasetBytes(exact), java.nio.charset.StandardCharsets.UTF_8))
                .contains("\n \"version\": 4,\n").contains("\"nextDay\": true").doesNotContain("\"nextDay\": false");
    }

    @Test
    void theMaximumAtTheMinimumHoldsForTheWindowsOnTheDayAfterToo(@TempDir Path dir) throws Exception {
        nights(dir);
        Sp5Export.Result r = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3,
                3, Sp5ExportTest.mapping(), null, true, "groups", 3, Sp5Export.DEMAND_MAX_MIN, false, false, 0, false,
                false, false, true));
        assertThat(windows(r, "TUE")).containsExactly("22:00-01:00 2/2", "after 01:00-07:00 1/1");
    }

    @Test
    void aCorrectionThatReplacesTheDemandOfAllNightsLeavesNoVersionForTheDayAfter(@TempDir Path dir) throws Exception {
        nights(dir);
        Map<String, Object> corrections = Corrections.load(("{\"format\": \"dispofold/corrections\", \"version\": 2, "
                + "\"people\": {}, \"demand\": {\"AN\": [{\"days\": [\"MON\"], \"date\": null, \"from\": \"22:00\", "
                + "\"to\": \"07:00\", \"min\": 1, \"max\": null}]}}").getBytes(java.nio.charset.StandardCharsets.UTF_8),
                "k.json");
        Sp5Export.Result r = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3,
                3, Sp5ExportTest.mapping(), corrections, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0,
                false, false, false, true));
        assertThat(windows(r, "MON")).containsExactly("22:00-07:00 1/null");
        assertThat(r.dataset().get("version")).isEqualTo(2L);
    }

    @Test
    void theMinimumInTheResultIsThatOfTheDatasetAfterMidnight(@TempDir Path dir) throws Exception {
        nights(dir);
        var derivation = Sp5Import.postMinima;
        // a derivation per post with nobody before midnight but someone after it (as the core of a post can start
        // late): the dataset asks for someone only after midnight, and the result names the evening as fallen to 0
        Sp5Import.postMinima = (profile, days) -> profile.stream()
                .map(x -> x[0] < 24 * 60 ? new int[] { x[0], x[1], 0, x[3] } : x).toList();
        try {
            Sp5Export.Result r = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1,
                    3, 3, Sp5ExportTest.mapping(), null, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0,
                    false, false, true, true));
            Sp5Export.DemandMinimum m = r.demandMinimum().get(0);
            assertThat(m.dayTypes()).isNotEmpty().allSatisfy(d -> assertThat(d.minutesPost()).as(d.dayType())
                    .isEqualTo(personMinutes(windows(r, d.dayType()))));
            assertThat(m.dayTypes()).anySatisfy(d -> assertThat(d.minutesPost()).isPositive());
            assertThat(m.fellToZero()).isNotEmpty().allSatisfy(f -> assertThat(f.from() + "-" + f.to())
                    .isEqualTo("22:00-01:00"));
        } finally {
            Sp5Import.postMinima = derivation;
        }
    }

    /** The person minutes of the minima of windows from-to min/max. */
    static long personMinutes(List<String> windows) {
        long sum = 0;
        for (String w : windows) {
            String[] p = w.replace("after ", "").split("[- /]");
            int length = Math.floorMod(minute(p[1]) - minute(p[0]), 24 * 60);
            sum += (long) (length == 0 ? 24 * 60 : length) * Long.parseLong(p[2]);
        }
        return sum;
    }

    static int minute(String hhmm) {
        return Integer.parseInt(hhmm.substring(0, 2)) * 60 + Integer.parseInt(hhmm.substring(3));
    }
}

