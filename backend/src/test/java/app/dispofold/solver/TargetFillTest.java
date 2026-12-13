package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import app.dispofold.model.ShiftCategory;

import org.junit.jupiter.api.Test;

/**
 * Hand-made plans of two people in one area X with a tolerance of 8 hours, where a shorter shift taken after the
 * duties for the target changes what the fill and the other people can do.
 */
class TargetFillTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 4);

    /**
     * A works long 08:00 to 18:00, 1 hour beyond the tolerance under the scaled target of 19 hours; B has no duty, 1
     * hour beyond it under 9 hours. The late window takes one person and A is in it, so B's only shift, late 14:00 to
     * 18:00, does not fit. A gets the extra duty on the next day and can then take short 08:00 to 14:00 instead of
     * long, which leaves the late window to B.
     */
    @Test
    void roomThatAShorterShiftLeavesGoesToAPersonStillBeyondTheTolerance() {
        Roster roster = room();
        ScoreExplainer explainer = new ScoreExplainer();
        assertThat(TargetFill.fill(roster, explainer)).isEqualTo(2);
        assertThat(roster.getCells()).extracting(DutyCell::getShift).extracting(ShiftOption::getId)
                .containsExactly("short", "extra", "late");
        assertThat(TargetFill.fill(roster, explainer)).isZero();
    }

    /** The plan of {@link #roomThatAShorterShiftLeavesGoesToAPersonStillBeyondTheTolerance}. */
    private static Roster room() {
        Staff a = staff("A", 19);
        Staff b = staff("B", 9);
        ShiftOption longShift = option("long", 8, 10);
        ShiftOption shortShift = option("short", 8, 6);
        ShiftOption late = option("late", 14, 4);
        ShiftOption extra = option("extra", 8, 8);
        DutyCell a1 = new DutyCell(a, DAY, true, List.of(longShift, shortShift));
        a1.setShift(longShift);
        DutyCell a2 = new DutyCell(a, DAY.plusDays(1), true, List.of(extra));
        DutyCell b1 = new DutyCell(b, DAY, true, List.of(late));
        return new Roster(YearMonth.of(2027, 1), TimeLine.UTC, List.of(a, b),
                List.of(longShift, shortShift, late, extra), List.of(segment("early", DAY, 8, 14, 1, 1),
                        segment("late", DAY, 14, 18, 0, 1), segment("extra", DAY.plusDays(1), 8, 16, 0, 1)),
                List.of(), List.of(a1, a2, b1), ConstraintCatalog.overrides(Map.of()));
    }

    /**
     * A works A-long 14:00 to 24:00, B works B-long 08:00 to 18:00. A gets the extra duty two days later and can then
     * take A-short 08:00 to 14:00; with that, B's B-short 14:00 to 18:00 keeps both windows staffed although B got no
     * duty. After the fill no shorter shift or free day betters the plan.
     */
    @Test
    void aShorterShiftOfOnePersonThatLetsAnotherWorkShorterIsTakenToo() {
        Roster roster = chain();
        ScoreExplainer explainer = new ScoreExplainer();
        assertThat(TargetFill.fill(roster, explainer)).isEqualTo(1);
        assertThat(roster.getCells()).extracting(DutyCell::getShift).extracting(ShiftOption::getId)
                .containsExactly("A-short", "extra", "B-short");
        assertThat(roster.getScore()).isEqualTo(explainer.score(roster));
        assertThat(ShorterShiftProbe.analyse(roster, explainer).lengths()).allSatisfy(l -> {
            assertThat(l.shorter()).doesNotContainKey(ShorterShiftProbe.BETTER);
            assertThat(l.drop()).doesNotContainKey(ShorterShiftProbe.BETTER);
        });
    }

    /** The plan of {@link #aShorterShiftOfOnePersonThatLetsAnotherWorkShorterIsTakenToo}. */
    private static Roster chain() {
        Staff a = staff("A", 19);
        Staff b = staff("B", 12);
        ShiftOption aLong = option("A-long", 14, 10);
        ShiftOption aShort = option("A-short", 8, 6);
        ShiftOption bLong = option("B-long", 8, 10);
        ShiftOption bShort = option("B-short", 14, 4);
        ShiftOption extra = option("extra", 8, 8);
        DutyCell a1 = new DutyCell(a, DAY, true, List.of(aLong, aShort));
        a1.setShift(aLong);
        DutyCell a2 = new DutyCell(a, DAY.plusDays(2), true, List.of(extra));
        DutyCell b1 = new DutyCell(b, DAY, true, List.of(bLong, bShort));
        b1.setShift(bLong);
        return new Roster(YearMonth.of(2027, 1), TimeLine.UTC, List.of(a, b),
                List.of(aLong, aShort, bLong, bShort, extra), List.of(segment("early", DAY, 8, 14, 1, 2),
                        segment("late", DAY, 14, 18, 1, 2), segment("night", DAY, 18, 24, 0, 1),
                        segment("extra", DAY.plusDays(2), 8, 16, 0, 1)),
                List.of(), List.of(a1, a2, b1), ConstraintCatalog.overrides(Map.of()));
    }

    /**
     * With no budget after the first duties, they are given and nothing after them: in the first plan A gets the extra
     * duty and keeps long, so B, still beyond the tolerance, gets no late duty; the fill says it was cut.
     */
    @Test
    void withoutBudgetOnlyTheFirstDutiesAreGiven() {
        Roster roster = room();
        ScoreExplainer explainer = new ScoreExplainer();
        assertThat(TargetFill.fill(roster, explainer, 0, () -> 0)).isEqualTo(new TargetFill.Result(1, true));
        assertThat(roster.getCells()).extracting(c -> c.getShift() == null ? null : c.getShift().getId())
                .containsExactly("long", "extra", null);
        assertThat(roster.getScore()).isEqualTo(explainer.score(roster));
    }

    /**
     * Wherever the budget runs out after the first duties, also in the middle of a sweep over the people, the plan is
     * the one after the last change taken: its score is right, and nobody is beyond the tolerance who was not after
     * the first duties, nor further beyond. With enough budget the fill is the one without one. The clock moves one
     * millisecond each time the fill looks at it.
     */
    @Test
    void whereverTheBudgetRunsOutNobodyEndsFurtherBeyondTheTolerance() {
        ScoreExplainer explainer = new ScoreExplainer();
        for (Supplier<Roster> plan : List.<Supplier<Roster>>of(TargetFillTest::room, TargetFillTest::chain)) {
            Roster first = plan.get();
            TargetFill.fill(first, explainer, 0, () -> 0);
            Map<String, Integer> afterFirst = beyond(first);
            Roster full = plan.get();
            int given = TargetFill.fill(full, explainer);
            boolean cutSeen = false;
            for (int budget = 1; ; budget++) {
                Roster roster = plan.get();
                long[] clock = {0};
                TargetFill.Result result = TargetFill.fill(roster, explainer, budget, () -> clock[0]++);
                assertThat(roster.getScore()).isEqualTo(explainer.score(roster));
                beyond(roster).forEach((person, minutes) ->
                        assertThat(minutes).isLessThanOrEqualTo(afterFirst.getOrDefault(person, 0)));
                if (!result.cut()) {
                    assertThat(result.given()).isEqualTo(given);
                    assertThat(ids(roster)).isEqualTo(ids(full));
                    break;
                }
                cutSeen = true;
            }
            assertThat(cutSeen).isTrue();
        }
    }

    private static List<String> ids(Roster roster) {
        return roster.getCells().stream().map(c -> c.getShift() == null ? "-" : c.getShift().getId()).toList();
    }

    /** Minutes each person beyond the tolerance lies under the scaled target beyond it. */
    private static Map<String, Integer> beyond(Roster roster) {
        Map<Staff, Integer> minutes = new java.util.HashMap<>();
        roster.getCells().stream().filter(DutyCell::isInMonth)
                .forEach(c -> minutes.merge(c.getStaff(), c.getCountedMinutes(), Integer::sum));
        Map<String, Integer> beyond = new java.util.HashMap<>();
        for (Staff s : roster.getStaff()) {
            int b = s.getScaledTargetMinutes() - s.getTargetToleranceMinutes() - minutes.getOrDefault(s, 0);
            if (b > 0) {
                beyond.put(s.getId(), b);
            }
        }
        return beyond;
    }

    private static ShiftOption option(String id, int startHour, int hours) {
        return new ShiftOption(id, "X", startHour * 60, hours * 60, ShiftCategory.DAY, false, false, false);
    }

    private static Staff staff(String id, int targetHours) {
        Staff s = new Staff(id, 40, Set.of("X"), 480, targetHours * 60, 0,
                new Staff.Limits(660, 2160, 720, 3600, 2, 4, 100000, 10), Staff.History.NONE, 0, Staff.Fairness.NONE,
                Staff.Average.NONE, Map.of());
        s.setTargetToleranceMinutes(480);
        return s;
    }

    private static DemandSegment segment(String id, LocalDate day, int startHour, int endHour, int minimum,
            int maximum) {
        long start = Times.minute(day) + startHour * 60;
        long end = Times.minute(day) + endHour * 60;
        return new DemandSegment(id, "X", day, start, end, minimum, maximum, TimeLine.UTC.local(start),
                TimeLine.UTC.local(end));
    }
}
