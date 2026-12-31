package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import app.dispofold.api.TestData;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.Holiday;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.Rules;
import app.dispofold.planning.PlanningInput;

/**
 * Demand rules whose window lies on the day after their start day ({@link DemandRule#nextDay}): the day type or date is
 * the one of the start day, holidays, the ends of a month and the changes of the clocks included. Area DR of
 * {@link TestData} with DR-T 07:00-19:00 and DR-N 19:00-07:00.
 */
class NextDayWindowsTest {

    /** August 2027 starts on a Sunday and ends on a Tuesday. */
    static final YearMonth MONTH = YearMonth.of(2027, 8);
    static final LocalDate MONDAY = LocalDate.of(2027, 8, 9);
    static final List<String> ALL = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "HOL");

    static DemandRule rule(List<String> days, LocalDate date, String from, String to, int min, Integer max,
            boolean nextDay) {
        return new DemandRule("DR", days, date, LocalTime.parse(from), LocalTime.parse(to), min, max, nextDay);
    }

    static DemandRule nextDay(String day, String from, String to, int min) {
        return rule(List.of(day), null, from, to, min, null, true);
    }

    static DemandRule sameDay(String day, String from, String to, int min) {
        return rule(List.of(day), null, from, to, min, null, false);
    }

    static Roster roster(YearMonth month, List<LocalDate> holidays, Rules rules, List<PlanAssignment> duties,
            DemandRule... demand) {
        Dataset d = TestData.dataset(month);
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(),
                Arrays.asList(demand), holidays.stream().map(h -> new Holiday(h, "Testfeiertag")).toList(),
                d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
        return new RosterBuilder(new PlanningInput(changed, d.periods().get(0), rules, duties), true).build();
    }

    /** The segments from the day's midnight to the end of the day after it: start day, local times, staffing. */
    static List<String> segments(Roster r, LocalDate day) {
        List<String> result = new ArrayList<>();
        for (DemandSegment s : r.getSegments()) {
            if (!s.from().isBefore(day.atStartOfDay()) && s.from().isBefore(day.plusDays(2).atStartOfDay())) {
                result.add(s.day() + " " + s.from() + "/" + s.to() + " " + s.required() + "-" + s.max());
            }
        }
        return result;
    }

    static List<String> segments(LocalDate day, List<LocalDate> holidays, DemandRule... demand) {
        return segments(roster(YearMonth.from(day), holidays, Rules.defaults(), List.of(), demand), day);
    }

    @Test
    void theWindowLiesOnTheDayAfterAndBelongsToItsStartDay() {
        assertThat(segments(MONDAY, List.of(), nextDay("MON", "05:00", "07:00", 1)))
                .containsExactly("2027-08-09 2027-08-10T05:00/2027-08-10T07:00 1-null");
        assertThat(segments(MONDAY, List.of(), sameDay("MON", "05:00", "07:00", 1)))
                .containsExactly("2027-08-09 2027-08-09T05:00/2027-08-09T07:00 1-null");
    }

    @Test
    void aNightIsWrittenExactlyAsItsHistory() {
        // at least and at most one from 23:00 to 05:00, then none needed and at most one
        assertThat(segments(MONDAY, List.of(), rule(List.of("MON"), null, "23:00", "05:00", 1, 1, false),
                rule(List.of("MON"), null, "05:00", "07:00", 0, 1, true)))
                .containsExactly("2027-08-09 2027-08-09T23:00/2027-08-10T05:00 1-1",
                        "2027-08-09 2027-08-10T05:00/2027-08-10T07:00 0-1");
    }

    @Test
    void windowsOfTwoDaysOverTheSameHoursAddUp() {
        assertThat(segments(MONDAY, List.of(), nextDay("MON", "05:00", "07:00", 1), sameDay("TUE", "05:00", "07:00", 2)))
                .containsExactly("2027-08-09 2027-08-10T05:00/2027-08-10T07:00 3-null");
    }

    @Test
    void onAHolidayAsStartDayTheRulesOfTheHolidayCountAlsoForTheDayAfter() {
        DemandRule monday = nextDay("MON", "05:00", "07:00", 1);
        DemandRule holiday = sameDay("HOL", "19:00", "23:00", 1);
        // the area has rules for holidays: the weekday's rule for the day after drops out with the others
        assertThat(segments(MONDAY, List.of(MONDAY), monday, holiday))
                .containsExactly("2027-08-09 2027-08-09T19:00/2027-08-09T23:00 1-null");
        // so the holiday needs a rule for the day after of its own
        assertThat(segments(MONDAY, List.of(MONDAY), monday, holiday, nextDay("HOL", "04:00", "07:00", 2)))
                .containsExactly("2027-08-09 2027-08-09T19:00/2027-08-09T23:00 1-null",
                        "2027-08-09 2027-08-10T04:00/2027-08-10T07:00 2-null");
        // without rules for holidays the weekday's count
        assertThat(segments(MONDAY, List.of(MONDAY), monday))
                .containsExactly("2027-08-09 2027-08-10T05:00/2027-08-10T07:00 1-null");
    }

    @Test
    void aHolidayAsTheDayAfterKeepsTheWindowBesideItsOwnRules() {
        LocalDate tuesday = MONDAY.plusDays(1);
        assertThat(segments(MONDAY, List.of(tuesday), nextDay("MON", "05:00", "07:00", 1),
                sameDay("TUE", "05:00", "07:00", 5), sameDay("HOL", "05:00", "07:00", 2)))
                .containsExactly("2027-08-09 2027-08-10T05:00/2027-08-10T07:00 3-null");
    }

    @Test
    void aRuleOfADateReplacesTheDemandOfItsStartDayAndNotOfTheDayAfter() {
        DemandRule dated = rule(null, MONDAY, "05:00", "07:00", 1, null, true);
        assertThat(segments(MONDAY, List.of(), dated, sameDay("MON", "07:00", "19:00", 1),
                sameDay("TUE", "07:00", "19:00", 1)))
                .containsExactly("2027-08-09 2027-08-10T05:00/2027-08-10T07:00 1-null",
                        "2027-08-10 2027-08-10T07:00/2027-08-10T19:00 1-null");
    }

    @Test
    void theWindowOfTheLastDayCountsToItsMonthAndItsNightCoversIt() {
        LocalDate last = MONTH.atEndOfMonth();
        DemandRule evening = rule(ALL, null, "19:00", "00:00", 1, null, false);
        DemandRule morning = rule(ALL, null, "00:00", "07:00", 1, null, true);
        List<PlanAssignment> night = List.of(new PlanAssignment("P0002", last, "DR-N", false, true));
        Roster r = roster(MONTH, List.of(), Rules.defaults(), night, evening, morning);
        assertThat(segments(r, last)).containsExactly("2027-08-30 2027-08-31T00:00/2027-08-31T07:00 1-null",
                "2027-08-31 2027-08-31T19:00/2027-09-01T00:00 1-null",
                "2027-08-31 2027-09-01T00:00/2027-09-01T07:00 1-null");
        // no gap at the end of the month
        assertThat(RosterAnalyzer.gaps(r)).noneMatch(g -> g.to().isAfter(last.atTime(19, 0)));
        assertThat(option(r, "DR-N").getOutsideMinutes(last)).isZero();
        // the first day has no window of the month before, as with a night over midnight
        assertThat(r.getSegments().get(0).from()).isEqualTo(MONTH.atDay(1).atTime(19, 0));
        Roster over = roster(MONTH, List.of(), Rules.defaults(), night, rule(ALL, null, "19:00", "07:00", 1, null, false));
        assertThat(over.getSegments().get(0).from()).isEqualTo(MONTH.atDay(1).atTime(19, 0));
    }

    @Test
    void theWindowOfNewYearsEveLiesOnNewYearsDayWithAndWithoutTheSetting() {
        // 31 December 2027 is a Friday, 1 January a holiday
        YearMonth december = YearMonth.of(2027, 12);
        LocalDate eve = december.atEndOfMonth();
        for (YearMonth from : new YearMonth[] { null, december }) {
            Roster r = roster(december, List.of(eve.plusDays(1)), Rules.defaults().withChristmasEveNewYearsEveFrom(from),
                    List.of(new PlanAssignment("P0002", eve, "DR-N", false, true)), nextDay("FRI", "05:00", "07:00", 1),
                    sameDay("HOL", "05:00", "07:00", 2));
            assertThat(segments(r, eve)).containsExactly("2027-12-31 2028-01-01T05:00/2028-01-01T07:00 1-null");
            assertThat(RosterAnalyzer.gaps(r)).noneMatch(g -> g.from().isAfter(LocalDateTime.of(2027, 12, 31, 0, 0)));
        }
    }

    @Test
    void onAChangeOfTheClocksTheWindowIsTheOneOfThatDay() {
        for (LocalDate change : List.of(LocalDate.of(2027, 3, 28), LocalDate.of(2027, 10, 31))) {
            LocalDate saturday = change.minusDays(1);
            for (String[] w : new String[][] { { "01:00", "05:00" }, { "02:30", "04:00" }, { "05:00", "07:00" } }) {
                DemandSegment before = segment(change, nextDay("SAT", w[0], w[1], 1));
                DemandSegment own = segment(change, sameDay("SUN", w[0], w[1], 1));
                assertThat(before.start()).as(change + " " + w[0]).isEqualTo(own.start());
                assertThat(before.end()).as(change + " " + w[1]).isEqualTo(own.end());
                assertThat(before.day()).isEqualTo(saturday);
            }
        }
        // 01:00 to 05:00 has three real hours in spring and five in autumn
        assertThat(segment(LocalDate.of(2027, 3, 28), nextDay("SAT", "01:00", "05:00", 1)).minutes()).isEqualTo(180);
        assertThat(segment(LocalDate.of(2027, 10, 31), nextDay("SAT", "01:00", "05:00", 1)).minutes()).isEqualTo(300);
    }

    /** The only segment that starts on the day. */
    static DemandSegment segment(LocalDate day, DemandRule rule) {
        List<DemandSegment> found = roster(YearMonth.from(day), List.of(), Rules.defaults(), List.of(), rule)
                .getSegments().stream().filter(s -> s.from().toLocalDate().equals(day)).toList();
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    static ShiftOption option(Roster r, String id) {
        return r.getShiftOptions().stream().filter(o -> o.getId().equals(id)).findFirst().orElseThrow();
    }
}
