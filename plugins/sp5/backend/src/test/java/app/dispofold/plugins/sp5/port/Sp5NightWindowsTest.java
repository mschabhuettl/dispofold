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

/** The demand after midnight from the history keeps a higher minimum early in the night (Dispofold only). */
class Sp5NightWindowsTest {

    /**
     * The folder of Sp5ExportTest with N1 22:00-07:00 of Anna every day of December 2026 and N2 22:00-01:00 of Ben,
     * but N1 on Tuesday the 1st: on the Tuesdays two until 01:00, then one, on one of five days two.
     */
    static void nights(Path dir) throws Exception {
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

    static Sp5Export.Request request(Path dir, boolean nightMinima) throws Exception {
        return new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3, 3, Sp5ExportTest.mapping(),
                null, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0, false, false, false, nightMinima);
    }

    /** The windows of the rules of a day type: from-to min/max. */
    @SuppressWarnings("unchecked")
    static List<String> windows(Sp5Export.Result r, String day) {
        return ((List<Map<String, Object>>) r.dataset().get("demand")).stream()
                .filter(x -> x.get("date") == null && ((List<Object>) x.get("days")).contains(day))
                .map(x -> x.get("from") + "-" + x.get("to") + " " + x.get("min") + "/" + x.get("max")).toList();
    }

    @Test
    void aHigherMinimumEarlyInTheNightStaysInTheDataset(@TempDir Path dir) throws Exception {
        nights(dir);
        // as sp5_export.py (and the command line): one window, the second person until 01:00 lost
        Sp5Export.Result old = Sp5Export.run(request(dir, false));
        assertThat(windows(old, "TUE")).containsExactly("22:00-07:00 1/2");
        Sp5Export.Request plain = new Sp5Export.Request(dir, "2027-01", null, 1, null, null, "history", 1, 3, 3,
                Sp5ExportTest.mapping(), null, true);
        assertThat(Sp5Export.run(plain).dataset().get("demand")).isEqualTo(old.dataset().get("demand"));
        // kept: two until 01:00 (at most three, as the window for two after it starts at 22:00), one after it
        Sp5Export.Result kept = Sp5Export.run(request(dir, true));
        assertThat(windows(kept, "TUE")).containsExactlyInAnyOrder("22:00-07:00 1/2", "22:00-01:00 1/1");
        // the other days had two until 01:00 and one after it on every day: as before
        assertThat(windows(kept, "WED")).isEqualTo(windows(old, "WED"));
    }

    @Test
    void theMinimumInTheResultIsThatOfTheDatasetAfterMidnight(@TempDir Path dir) throws Exception {
        nights(dir);
        var derivation = Sp5Import.postMinima;
        // a derivation per post with nobody before midnight but someone after it (as the core of a post can start
        // late): the dataset raises the minimum from 22:00, and the result counts it so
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
            assertThat(m.fellToZero()).isEmpty();
        } finally {
            Sp5Import.postMinima = derivation;
        }
    }

    /** The person minutes of the minima of windows from-to min/max. */
    static long personMinutes(List<String> windows) {
        long sum = 0;
        for (String w : windows) {
            String[] p = w.split("[- /]");
            int length = Math.floorMod(minute(p[1]) - minute(p[0]), 24 * 60);
            sum += (long) (length == 0 ? 24 * 60 : length) * Long.parseLong(p[2]);
        }
        return sum;
    }

    static int minute(String hhmm) {
        return Integer.parseInt(hhmm.substring(0, 2)) * 60 + Integer.parseInt(hhmm.substring(3));
    }
}

