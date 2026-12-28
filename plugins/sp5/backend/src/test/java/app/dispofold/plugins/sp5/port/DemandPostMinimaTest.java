package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/** The minima of a demand profile per post of duties (Dispofold only). */
class DemandPostMinimaTest {

    static final List<int[]> EARLY = duty(360, 1080);
    static final List<int[]> LATER = duty(390, 1110);
    static final List<int[]> NIGHT = duty(1080, 1800);

    /** A duty of one span. */
    static List<int[]> duty(int from, int to) {
        List<int[]> spans = new ArrayList<>();
        spans.add(new int[] { from, to });
        return spans;
    }

    @SafeVarargs
    static List<List<int[]>> day(List<int[]>... duties) {
        return List.of(duties);
    }

    static List<List<List<int[]>>> repeat(int times, List<List<int[]>> day) {
        return Collections.nCopies(times, day);
    }

    @SafeVarargs
    static List<List<List<int[]>>> days(List<List<List<int[]>>>... parts) {
        List<List<List<int[]>>> all = new ArrayList<>();
        for (List<List<List<int[]>>> p : parts) {
            all.addAll(p);
        }
        return all;
    }

    /** The windows (from-to min/max) of the profile of the days, per segment or per post. */
    static List<String> windows(List<List<List<int[]>>> days, boolean posts) {
        TreeSet<Integer> points = new TreeSet<>();
        days.forEach(d -> d.forEach(duty -> duty.forEach(s -> {
            points.add(s[0]);
            points.add(s[1]);
        })));
        List<Integer> p = new ArrayList<>(points);
        List<int[]> profile = new ArrayList<>();
        for (int i = 0; i + 1 < p.size(); i++) {
            int[] x = { p.get(i), p.get(i + 1), 0, 0 };
            List<Integer> counts = new ArrayList<>();
            for (int c : Demand.counts(List.of(x), days).get(0)) {
                counts.add(c);
            }
            int hi = Demand.percentileUp(counts, Sp5Import.MAX_PERCENT);
            if (hi != 0) {
                profile.add(new int[] { x[0], x[1], Demand.medianUp(counts), hi });
            }
        }
        List<String> result = new ArrayList<>();
        int[] last = null;
        for (int[] x : posts ? Demand.postMinima(profile, days) : profile) {
            if (last != null && last[1] == x[0] && last[2] == x[2] && last[3] == x[3]) {
                last[1] = x[1];
            } else {
                last = x.clone();
                result.add(null);
            }
            result.set(result.size() - 1,
                    TimeUtil.hhmm(last[0]) + "-" + TimeUtil.hhmm(last[1]) + " " + last[2] + "/" + last[3]);
        }
        return result;
    }

    @Test
    void theNightAfterDayDutiesOfTwoStartsKeepsItsMinimum() {
        // a day duty every day, from 06:00 on half of the days and from 06:30 on the other half; right after it the
        // same night duty on all days but one: the night is a post of its own and stays
        List<List<List<int[]>>> days = days(repeat(1, day(EARLY)), repeat(3, day(EARLY, NIGHT)),
                repeat(4, day(LATER, NIGHT)));
        assertThat(windows(days, false)).containsExactly("06:00-18:00 1/1", "18:00-18:30 2/2", "18:30-06:00 1/1");
        // the day post keeps the part both starts covered; its first half hour is the border of the later start
        assertThat(windows(days, true)).containsExactly("06:00-06:30 0/1", "06:30-18:00 1/1", "18:00-18:30 1/2",
                "18:30-06:00 1/1");
    }

    @Test
    void aDutyOverTheDayAndTheNightOnSomeDaysJoinsNeitherOfThem() {
        List<List<List<int[]>>> days = days(repeat(2, day(duty(360, 1800))), repeat(3, day(EARLY, NIGHT)));
        assertThat(windows(days, true)).containsExactly("06:00-06:00 1/1");
        // a day and a night duty from 06:00 on half of the days, from 10:00 on the other half: the day duties are one
        // post, the night duties another, and both keep what both starts covered
        List<List<List<int[]>>> ladder = days(repeat(3, day(duty(360, 1080), duty(1080, 1800))),
                repeat(3, day(duty(600, 1320), duty(1320, 2040))));
        assertThat(windows(ladder, true)).containsExactly("06:00-10:00 0/1", "10:00-06:00 1/1", "06:00-10:00 0/1");
    }

    @Test
    void staggeredDutiesOfDifferentDaysStillKeepTheMinimumOnlyWhereTheyOverlap() {
        List<List<List<int[]>>> days = days(repeat(2, day(duty(420, 1020))), repeat(2, day(duty(540, 1140))));
        assertThat(windows(days, false)).containsExactly("07:00-19:00 1/1");
        assertThat(windows(days, true)).containsExactly("07:00-09:00 0/1", "09:00-17:00 1/1", "17:00-19:00 0/1");
    }

    @Test
    void aRareDutyOfAPostDoesNotCutItsCore() {
        // a day duty from 07:10 or from 07:20 (ten hours) on eight days of ten, once a short one from 06:10 to 09:10:
        // the post's core comes from the two that carry it, the rare one does not cut it to 07:20-09:10
        List<List<List<int[]>>> days = days(repeat(4, day(duty(430, 1030))), repeat(4, day(duty(440, 1040))),
                repeat(1, day(duty(370, 550))), repeat(1, day()));
        assertThat(windows(days, false)).containsExactly("07:10-17:10 1/1", "17:10-17:20 0/1");
        assertThat(windows(days, true)).containsExactly("07:10-07:20 0/1", "07:20-17:10 1/1", "17:10-17:20 0/1");
    }

    @Test
    void aDutyOnHalfOfTheDaysAndItsTwinCarryTheMiddleTogether() {
        // A 09:00-19:00 on 6 of 12 days, twice cut 12:00-14:00 by another entry; its twin B 09:15-19:15 on 3
        List<int[]> cut = new ArrayList<>(List.of(new int[] { 540, 720 }, new int[] { 840, 1140 }));
        List<List<List<int[]>>> days = days(repeat(2, day(cut)), repeat(4, day(duty(540, 1140))),
                repeat(3, day(duty(555, 1155))), repeat(3, day()));
        assertThat(windows(days, false)).containsExactly("09:00-19:00 1/1", "19:00-19:15 0/1");
        // A alone carried the start and the end on exactly half of the days, the middle not: A and B carry the post
        assertThat(windows(days, true)).containsExactly("09:00-09:15 0/1", "09:15-19:00 1/1", "19:00-19:15 0/1");
    }

    @Test
    void noDayTypeLosesAWholePost() {
        // one six-hour duty a day, at three times in turn: no post on half of the days, the minimum stays where the
        // duties covered it longest
        List<List<int[]>> turn = day(duty(420, 780));
        List<List<List<int[]>>> days = days(List.of(turn, day(duty(600, 960)), day(duty(780, 1140))),
                List.of(turn, day(duty(600, 960)), day(duty(780, 1140))));
        assertThat(windows(days, false)).containsExactly("07:00-10:00 0/1", "10:00-16:00 1/1", "16:00-19:00 0/1");
        assertThat(windows(days, true)).containsExactly("07:00-10:00 0/1", "10:00-13:00 1/1", "13:00-19:00 0/1");
    }

    @Test
    void aDutyWithOverlappingSectionsDoesNotBreakTheDerivation() {
        // a night 20:00-08:00 with a second section 07:00-09:00 on every day: the profile counts the sections (2 at
        // 07:00-08:00), the posts the duties (1); the minimum there is that of the duty
        List<int[]> night = new ArrayList<>(List.of(new int[] { 1200, 1920 }, new int[] { 1860, 1980 }));
        List<List<List<int[]>>> days = repeat(4, day(night));
        List<int[]> profile = List.of(new int[] { 1200, 1860, 1, 1 }, new int[] { 1860, 1920, 2, 2 },
                new int[] { 1920, 1980, 1, 1 });
        assertThat(Demand.postMinima(profile, days).stream().map(x -> x[2]).toList()).containsExactly(1, 1, 1);
    }

    @Test
    void fewDaysKeepTheMinimumOfEachSegment() {
        List<List<List<int[]>>> days = days(repeat(1, day(duty(420, 1020))), repeat(1, day(duty(540, 1140))),
                repeat(1, day(duty(420, 1020))));
        assertThat(windows(days, true)).isEqualTo(windows(days, false));
        List<List<List<int[]>>> two = days(repeat(1, day(duty(420, 1020))), repeat(1, day(duty(540, 1140))));
        assertThat(windows(two, true)).isEqualTo(windows(two, false)).containsExactly("07:00-19:00 1/1");
    }

    @Test
    void twoDutiesInTurnOnHalfOfTheDaysEachAskOnlyForTheTimeBothCover() {
        // 06:00-14:00 on five of ten days, 10:00-18:00 on the other five: two posts that take turns (they overlap for
        // exactly half of the shorter one), each on half of the days, so that the minimum of each segment is 1 all
        // through, but no single duty covers 06:00-18:00: only the common time stays
        List<List<List<int[]>>> days = days(repeat(5, day(duty(360, 840))), repeat(5, day(duty(600, 1080))));
        assertThat(windows(days, false)).containsExactly("06:00-18:00 1/1");
        assertThat(windows(days, true)).containsExactly("06:00-10:00 0/1", "10:00-14:00 1/1", "14:00-18:00 0/1");
    }

    @Test
    void aDayAndTheNightAfterItAreNotAlternatives() {
        // they are there on the same days and do not overlap: both keep their minimum
        List<List<List<int[]>>> days = repeat(6, day(EARLY, NIGHT));
        assertThat(windows(days, true)).containsExactly("06:00-06:00 1/1");
    }

    @Test
    void alternativesOfAlternativesShareTheCommonTime() {
        // three duties in turn on four days each, every one overlapping the next: only what all three cover stays
        List<List<List<int[]>>> days = days(repeat(4, day(duty(360, 840))), repeat(4, day(duty(480, 960))),
                repeat(4, day(duty(600, 1080))));
        assertThat(windows(days, true)).containsExactly("06:00-10:00 0/1", "10:00-14:00 1/1", "14:00-18:00 0/1");
    }

    @Test
    void aPostOnASingleDayDoesNotTakeTheMinimumOfPostsThatCoverTheHoursOnAlmostEveryDay() {
        // 10:00-18:00 on six days, 12:00-20:00 on six days, 06:00-14:00 on the 13th: 12:00-18:00 is staffed on 12 of
        // 13 days (by both of the frequent posts) and keeps its minimum
        List<List<List<int[]>>> days = days(repeat(6, day(duty(600, 1080))), repeat(6, day(duty(720, 1200))),
                repeat(1, day(duty(360, 840))));
        assertThat(windows(days, true)).contains("12:00-18:00 1/1");
    }

    @Test
    void postsOnlyAlternativesOfAThirdOneDoNotTakeTurnsAmongThemselves() {
        // 12:00-20:00 on five days; on the other five 06:00-14:00 and 18:00-06:00: the two of the second kind are on
        // the same days, so 12:00-14:00 is staffed on every day and keeps its minimum
        List<List<List<int[]>>> days = days(repeat(5, day(duty(720, 1200))),
                repeat(5, day(duty(360, 840), duty(1080, 1800))));
        assertThat(windows(days, true)).anyMatch(w -> w.startsWith("12:00-14:00 1/"));
    }
}
