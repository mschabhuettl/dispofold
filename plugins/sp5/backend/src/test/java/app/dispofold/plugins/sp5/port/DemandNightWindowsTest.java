package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The windows after midnight of the duties that start on one day, as sp5_export.py and without losing a minimum. */
class DemandNightWindowsTest {

    /** The staffing min/max that the windows give at a minute (windows add up). */
    static String at(List<int[]> windows, int minute) {
        int min = 0;
        int max = 0;
        for (int[] w : windows) {
            if (w[0] <= minute && minute < w[1]) {
                min += w[2];
                max += w[3];
            }
        }
        return min + "/" + max;
    }

    /** An evening 18:00-22:00 1/1, then 22:00-01:00 and 01:00-07:00 as given. */
    static List<int[]> night(int earlyMin, int earlyMax, int lateMin, int lateMax) {
        return List.of(new int[] { 1080, 1320, 1, 1 }, new int[] { 1320, 1500, earlyMin, earlyMax },
                new int[] { 1500, 1860, lateMin, lateMax });
    }

    @Test
    void aHigherMinimumEarlyInTheNightStays() {
        List<int[]> profile = night(2, 2, 1, 2);
        // as sp5_export.py: the layer for the second person until 01:00 would need a maximum of 0, so it is lost
        List<int[]> old = Demand.startDayWindows(profile, false);
        assertThat(List.of(at(old, 1400), at(old, 1600))).containsExactly("1/2", "1/2");
        // kept: the maximum until 01:00 is raised instead (lowering the one after it would make staffing that the
        // history had overstaffing)
        List<int[]> kept = Demand.startDayWindows(profile, true);
        assertThat(List.of(at(kept, 1200), at(kept, 1400), at(kept, 1600))).containsExactly("1/1", "2/3", "1/2");
    }

    @Test
    void aMinimumUntilTheEarlyMorningStaysAndTheRestOfTheNightKeepsItsMaximum() {
        // 23:00-05:00 1/1, 05:00-07:00 0/1: as sp5_export.py one window 0/1 over the whole night
        List<int[]> profile = List.of(new int[] { 1380, 1740, 1, 1 }, new int[] { 1740, 1860, 0, 1 });
        List<int[]> old = Demand.startDayWindows(profile, false);
        assertThat(List.of(at(old, 1500), at(old, 1800))).containsExactly("0/1", "0/1");
        // kept: the minimum until 05:00 and not on the whole night, after 05:00 still at most one; a window that
        // covers 05:00-07:00 starts before midnight, so until 05:00 at most two
        List<int[]> kept = Demand.startDayWindows(profile, true);
        assertThat(List.of(at(kept, 1500), at(kept, 1800))).containsExactly("1/2", "0/1");
        assertThat(kept).allSatisfy(w -> assertThat(w[2]).isBetween(0, w[3]));
    }

    @Test
    void aHigherMaximumLateInTheNightHoldsFromTheLastStartBeforeMidnight() {
        List<int[]> profile = night(1, 1, 1, 2);
        List<int[]> old = Demand.startDayWindows(profile, false);
        assertThat(List.of(at(old, 1400), at(old, 1600))).containsExactly("1/2", "1/2");
        assertThat(Demand.startDayWindows(profile, true)).usingRecursiveComparison().isEqualTo(old);
    }

    @Test
    void aHigherMinimumLateInTheNightGivesNoWindowBelowZero() {
        List<int[]> profile = night(0, 2, 1, 1);
        // as sp5_export.py: right in the sum, but with a window of minimum -1
        List<int[]> old = Demand.startDayWindows(profile, false);
        assertThat(old).anySatisfy(w -> assertThat(w[2]).isNegative());
        // kept: whoever is there after 01:00 started before midnight, so the minimum holds from 22:00
        List<int[]> kept = Demand.startDayWindows(profile, true);
        assertThat(kept).allSatisfy(w -> assertThat(w[2]).isBetween(0, w[3]));
        assertThat(List.of(at(kept, 1400), at(kept, 1600))).containsExactly("1/2", "1/1");
    }

    @Test
    void windowsWithinTheDayStayAsTheyWere() {
        List<int[]> day = List.of(new int[] { 360, 840, 2, 2 }, new int[] { 840, 1080, 1, 2 });
        assertThat(Demand.startDayWindows(day, true)).usingRecursiveComparison()
                .isEqualTo(Demand.startDayWindows(day, false));
        List<int[]> monotone = night(2, 3, 1, 1);
        assertThat(Demand.startDayWindows(monotone, true)).usingRecursiveComparison()
                .isEqualTo(Demand.startDayWindows(monotone, false));
    }
}
