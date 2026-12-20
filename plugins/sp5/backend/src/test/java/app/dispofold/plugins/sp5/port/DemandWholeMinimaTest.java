package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** The minima of a demand profile as duties covered them whole (Dispofold only). */
class DemandWholeMinimaTest {

    static List<Integer> minima(List<int[]> profile, List<int[]> counts) {
        return Demand.wholeMinima(profile, counts).stream().map(x -> x[2]).toList();
    }

    @Test
    void staggeredDutiesOfDifferentDaysKeepTheMinimumOnlyWhereTheyOverlap() {
        // 07:00-17:00 on two days, 09:00-19:00 on two: each segment's median is 1, together only a 12-hour duty
        List<int[]> profile = List.of(new int[] { 420, 540, 1, 1 }, new int[] { 540, 1020, 1, 1 },
                new int[] { 1020, 1140, 1, 1 });
        List<int[]> counts = List.of(new int[] { 1, 0, 1, 0 }, new int[] { 1, 1, 1, 1 }, new int[] { 0, 1, 0, 1 });
        assertThat(minima(profile, counts)).containsExactly(0, 1, 0);
        // the maxima stay
        assertThat(Demand.wholeMinima(profile, counts).stream().map(x -> x[3]).toList()).containsExactly(1, 1, 1);
    }

    @Test
    void aSpanCoveredWholeOnHalfOfTheDaysStays() {
        // a hand-over: 11:00-21:00 and 21:00-07:00 every day, a window that no single duty covers
        List<int[]> chain = List.of(new int[] { 660, 1260, 1, 1 }, new int[] { 1260, 1860, 1, 1 });
        assertThat(minima(chain, List.of(new int[] { 1, 1, 1 }, new int[] { 1, 1, 1 }))).containsExactly(1, 1);
        // two duties at the same time on most days
        List<int[]> two = List.of(new int[] { 480, 960, 2, 2 });
        assertThat(minima(two, List.of(new int[] { 2, 2, 1 }))).containsExactly(2);
        // 07:00-17:00 on three days of five, 09:00-19:00 on two: the early duty covers 07:00-17:00 whole
        List<int[]> early = List.of(new int[] { 420, 540, 1, 1 }, new int[] { 540, 1020, 1, 1 },
                new int[] { 1020, 1140, 0, 1 });
        assertThat(minima(early, List.of(new int[] { 1, 1, 1, 0, 0 }, new int[] { 1, 1, 1, 1, 1 },
                new int[] { 0, 0, 0, 1, 1 }))).containsExactly(1, 1, 0);
    }

    @Test
    void spansWithoutACommonPartKeepTheLongestThenTheEarliest() {
        // 07:00-13:00 or 13:00-19:00, never both
        List<int[]> profile = List.of(new int[] { 420, 780, 1, 1 }, new int[] { 780, 1140, 1, 1 });
        assertThat(minima(profile, List.of(new int[] { 1, 0, 1, 0 }, new int[] { 0, 1, 0, 1 })))
                .containsExactly(1, 0);
        // the longer of the two
        List<int[]> longer = List.of(new int[] { 420, 720, 1, 1 }, new int[] { 720, 1140, 1, 1 });
        assertThat(minima(longer, List.of(new int[] { 1, 0, 1, 0 }, new int[] { 0, 1, 0, 1 })))
                .containsExactly(0, 1);
    }

    @Test
    void eachLevelOfTheMinimumOnItsOwn() {
        // two people at 08:00-12:00 on days 1 and 3, at 12:00-16:00 on days 2 and 3: a minimum of 2 on both segments
        // was there as a whole only on day 3; one person over the whole span every day
        List<int[]> profile = List.of(new int[] { 480, 720, 2, 2 }, new int[] { 720, 960, 2, 2 });
        assertThat(minima(profile, List.of(new int[] { 2, 1, 2 }, new int[] { 1, 2, 2 }))).containsExactly(2, 1);
    }
}
