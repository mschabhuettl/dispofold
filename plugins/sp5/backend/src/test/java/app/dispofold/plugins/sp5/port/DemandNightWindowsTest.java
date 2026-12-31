package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The windows after midnight of the duties that start on one day, as sp5_export.py and as the history has them. */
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

    /** The windows with the segments after midnight on the day after: from-to min/max. */
    static List<String> exact(List<int[]> profile) {
        return Demand.startDayWindows(profile, true).stream().map(w -> w[0] + "-" + w[1] + " " + w[2] + "/" + w[3])
                .toList();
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
        assertThat(exact(profile)).containsExactly("1080-1320 1/1", "1320-1500 2/2", "1500-1860 1/2");
    }

    @Test
    void aMinimumUntilTheEarlyMorningStaysAndTheRestOfTheNightKeepsItsMaximum() {
        // 23:00-05:00 1/1, 05:00-07:00 0/1: as sp5_export.py one window 0/1 over the whole night
        List<int[]> profile = List.of(new int[] { 1380, 1740, 1, 1 }, new int[] { 1740, 1860, 0, 1 });
        List<int[]> old = Demand.startDayWindows(profile, false);
        assertThat(List.of(at(old, 1500), at(old, 1800))).containsExactly("0/1", "0/1");
        assertThat(exact(profile)).containsExactly("1380-1740 1/1", "1740-1860 0/1");
    }

    @Test
    void aHigherMaximumLateInTheNightHoldsOnlyThere() {
        List<int[]> profile = night(1, 1, 1, 2);
        List<int[]> old = Demand.startDayWindows(profile, false);
        assertThat(List.of(at(old, 1400), at(old, 1600))).containsExactly("1/2", "1/2");
        assertThat(exact(profile)).containsExactly("1080-1500 1/1", "1500-1860 1/2");
    }

    @Test
    void aHigherMinimumLateInTheNightGivesNoWindowBelowZero() {
        List<int[]> profile = night(0, 2, 1, 1);
        // as sp5_export.py: right in the sum, but with a window of minimum -1
        List<int[]> old = Demand.startDayWindows(profile, false);
        assertThat(old).anySatisfy(w -> assertThat(w[2]).isNegative());
        assertThat(exact(profile)).containsExactly("1080-1320 1/1", "1320-1500 0/2", "1500-1860 1/1");
    }

    @Test
    void segmentsWithTheSameStaffingAreOneWindowAlsoOverMidnight() {
        assertThat(exact(List.of(new int[] { 1320, 1440, 2, 2 }, new int[] { 1440, 1500, 2, 2 },
                new int[] { 1500, 1560, 1, 1 }, new int[] { 1560, 1860, 1, 1 })))
                .containsExactly("1320-1500 2/2", "1500-1860 1/1");
        // the staffing changes at midnight: the window of the start day ends there
        assertThat(exact(List.of(new int[] { 1320, 1440, 2, 2 }, new int[] { 1440, 1860, 1, 1 })))
                .containsExactly("1320-1440 2/2", "1440-1860 1/1");
    }

    /** Spans of a special duty that overlap (20:00-06:00;22:00-06:00) are read as a duty until the day after next. */
    @Test
    void noWindowReachesBeyondTheDayAfter() {
        assertThat(exact(List.of(new int[] { 1200, 1800, 1, 1 }, new int[] { 2760, 3240, 1, 1 })))
                .containsExactly("1200-1800 1/1", "2760-2879 1/1");
        assertThat(exact(List.of(new int[] { 1200, 1500, 1, 1 }, new int[] { 2580, 2880, 1, 1 },
                new int[] { 2880, 3000, 0, 1 }))).containsExactly("1200-1500 1/1", "2580-2879 1/1");
    }

    @Test
    void windowsWithinTheDayStayAsTheyWere() {
        List<int[]> day = List.of(new int[] { 360, 840, 2, 2 }, new int[] { 840, 1080, 1, 2 });
        assertThat(Demand.startDayWindows(day, true)).usingRecursiveComparison()
                .isEqualTo(Demand.startDayWindows(day, false));
    }
}
