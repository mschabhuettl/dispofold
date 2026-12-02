package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.dispofold.model.ConstraintInfo;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.ShorterShifts;
import app.dispofold.planning.PlanningInput;

import org.junit.jupiter.api.Test;

/**
 * The shorter shifts of a hand-made plan, where each answer is known: DR has one window 07:00 to 19:00, at least one
 * person, at most two, every day; its shifts are DR-T (07:00 to 19:00), DR-M (09:00 to 17:00), DR-A (13:00 to 21:00)
 * and DR-N (19:00 to 07:00, not shorter). All soft rules weigh nothing but the one a case names.
 */
class ShorterShiftProbeTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 5);
    private static final LocalDate ALONE = LocalDate.of(2027, 1, 12);
    private static final LocalDate RESTRICTED = LocalDate.of(2027, 1, 19);

    /**
     * P0009 on DR-T on {@link #DAY}, P0004 next to it (fixed), and P0009 again on DR-T the day after (fixed): DR-M
     * keeps the window staffed, DR-A ends at 21:00 and leaves 10 hours of rest to 07:00. P0020 alone on DR-T on
     * {@link #ALONE}: any shorter shift opens a gap. P0015 on DR-T on {@link #RESTRICTED} next to P0002 (fixed): DR-M
     * is never allowed for P0015, DR-A only on request, so the solver can choose neither. Everyone is far under the
     * target with these few duties; {@code noTarget} sets each scaled target to zero, so no cut takes anyone under it.
     */
    private static ShorterShifts probe(Map<String, Long> soft, boolean noTarget) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<String> all = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "HOL");
        Dataset dataset = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(),
                List.of(new DemandRule("DR", all, null, LocalTime.of(7, 0), LocalTime.of(19, 0), 1, 2)),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
        Period p = base.period();
        Map<String, Long> weights = new HashMap<>();
        for (ConstraintInfo c : ConstraintCatalog.ALL) {
            if (c.level().equals(ConstraintCatalog.SOFT) && c.tunable()) {
                weights.put(c.id(), 0L);
            }
        }
        weights.putAll(soft);
        PlanningInput input = new PlanningInput(dataset, new Period(p.month(), List.of(), List.of(), List.of(),
                p.previousDuties()), base.rules().withWeights(weights), List.of(
                        new PlanAssignment("P0009", DAY, "DR-T", false, false),
                        new PlanAssignment("P0004", DAY, "DR-T", false, true),
                        new PlanAssignment("P0009", DAY.plusDays(1), "DR-T", false, true),
                        new PlanAssignment("P0020", ALONE, "DR-T", false, false),
                        new PlanAssignment("P0015", RESTRICTED, "DR-T", false, false),
                        new PlanAssignment("P0002", RESTRICTED, "DR-T", false, true)));
        Roster roster = new RosterBuilder(input, true).build();
        if (noTarget) {
            roster.getStaff().forEach(s -> s.setScaledTargetMinutes(0));
        }
        ScoreExplainer explainer = new ScoreExplainer();
        List<ShiftOption> shifts = roster.getCells().stream().map(DutyCell::getShift).toList();
        var score = explainer.score(roster);
        ShorterShifts result = ShorterShiftProbe.analyse(roster, explainer);
        // the plan stays as it was
        assertThat(roster.getCells().stream().map(DutyCell::getShift).toList()).isEqualTo(shifts);
        assertThat(explainer.score(roster)).isEqualTo(score);
        return result;
    }

    private static ShorterShifts.Length twelve(ShorterShifts s) {
        assertThat(s.lengths()).extracting(ShorterShifts.Length::length).containsExactly("<8", "8-10", "10-12", "12+");
        for (ShorterShifts.Length l : s.lengths().subList(0, 3)) {
            assertThat(l.duties() + l.pinned()).isZero();
        }
        ShorterShifts.Length l = s.lengths().get(3);
        assertThat(l.duties()).isEqualTo(3);
        assertThat(l.pinned()).isEqualTo(3);
        return l;
    }

    @Test
    void aShorterShiftThatLowersTheStaffingAboveTheMinimumIsBetterAndTheOtherSortsAreKnown() {
        ShorterShifts.Length l = twelve(probe(Map.of(ConstraintCatalog.OVER_MINIMUM, 8000L), true));
        // P0009: DR-M better, DR-A breaks the daily rest; P0020: both a gap; P0015: neither selectable
        assertThat(l.shorter()).containsExactlyInAnyOrderEntriesOf(Map.of(ShorterShiftProbe.BETTER, 1,
                ShorterShiftProbe.HARD, 1, ShorterShiftProbe.GAP, 2, ShorterShiftProbe.NOT_SELECTABLE, 2));
        assertThat(l.best()).containsExactlyInAnyOrderEntriesOf(Map.of(ShorterShiftProbe.BETTER, 1,
                ShorterShiftProbe.GAP, 1, ShorterShiftProbe.NOT_SELECTABLE, 1));
        assertThat(l.hardBy()).containsExactlyEntriesOf(Map.of(ConstraintCatalog.DAILY_REST, 1));
        assertThat(l.worseBy()).isEmpty();
        // DR-M leaves 4 of the 12 person hours above the minimum
        assertThat(l.softDelta()).containsExactlyEntriesOf(Map.of(ConstraintCatalog.OVER_MINIMUM, 4 * 8000L));
        // no duty: P0009 and P0015 better (the other person stays), P0020 a gap
        assertThat(l.drop()).containsExactlyInAnyOrderEntriesOf(Map.of(ShorterShiftProbe.BETTER, 2,
                ShorterShiftProbe.GAP, 1));
    }

    @Test
    void aBetterCutThatTakesAPersonFurtherUnderTheTargetIsHeldForTheTarget() {
        // the same tries, but the people stay under the scaled target: the final pass would not take these cuts
        ShorterShifts.Length l = twelve(probe(Map.of(ConstraintCatalog.OVER_MINIMUM, 8000L), false));
        assertThat(l.shorter()).containsExactlyInAnyOrderEntriesOf(Map.of(ShorterShiftProbe.TARGET, 1,
                ShorterShiftProbe.HARD, 1, ShorterShiftProbe.GAP, 2, ShorterShiftProbe.NOT_SELECTABLE, 2));
        assertThat(l.best()).containsExactlyInAnyOrderEntriesOf(Map.of(ShorterShiftProbe.TARGET, 1,
                ShorterShiftProbe.GAP, 1, ShorterShiftProbe.NOT_SELECTABLE, 1));
        assertThat(l.softDelta()).containsExactlyEntriesOf(Map.of(ConstraintCatalog.OVER_MINIMUM, 4 * 8000L));
        assertThat(l.drop()).containsExactlyInAnyOrderEntriesOf(Map.of(ShorterShiftProbe.TARGET, 2,
                ShorterShiftProbe.GAP, 1));
    }

    @Test
    void aShorterShiftFurtherFromTheTargetIsWorseByTheTargetHours() {
        ShorterShifts.Length l = twelve(probe(Map.of(ConstraintCatalog.TARGET_HOURS, 20L), false));
        assertThat(l.shorter()).containsEntry(ShorterShiftProbe.SOFT_WORSE, 1)
                .containsEntry(ShorterShiftProbe.HARD, 1).doesNotContainKey(ShorterShiftProbe.BETTER);
        assertThat(l.best()).containsEntry(ShorterShiftProbe.SOFT_WORSE, 1);
        // DR-M (worse) and no duty for P0009 and P0015 (worse); no duty for P0020 is a gap
        assertThat(l.worseBy()).containsExactlyEntriesOf(Map.of(ConstraintCatalog.TARGET_HOURS, 3));
        assertThat(l.softDelta()).containsOnlyKeys(ConstraintCatalog.TARGET_HOURS);
        assertThat(l.softDelta().get(ConstraintCatalog.TARGET_HOURS)).isNegative();
    }

    @Test
    void withoutSoftWeightsAShorterShiftIsEqual() {
        ShorterShifts.Length l = twelve(probe(Map.of(), false));
        assertThat(l.shorter()).containsEntry(ShorterShiftProbe.EQUAL, 1).containsEntry(ShorterShiftProbe.HARD, 1);
        assertThat(l.best()).containsEntry(ShorterShiftProbe.EQUAL, 1);
        assertThat(l.softDelta()).isEmpty();
    }
}
