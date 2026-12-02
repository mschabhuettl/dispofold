package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import app.dispofold.model.PlanAssignment;
import app.dispofold.planning.SolveOptions;

import org.junit.jupiter.api.Test;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.phase.custom.CustomPhaseConfig;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.impl.score.director.InnerScoreDirector;
import ai.timefold.solver.core.impl.solver.DefaultSolverFactory;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/** The pass after the local search takes every single change of a duty that makes the plan better. */
class FinalPassTest {

    private static final long MOVES = 20_000;

    private static Roster roster() {
        Roster roster = new RosterBuilder(Fixtures.input(Fixtures.SMALL)).build();
        InitialRoster.fill(roster);
        return roster;
    }

    private static Roster solve(Roster roster, long moves) {
        MoveCounts counts = new MoveCounts();
        roster.setMoveCounts(counts);
        var solver = (ai.timefold.solver.core.impl.solver.DefaultSolver<Roster>) SolverFactory.<Roster>create(
                SolverSetup.config(new SolveOptions(1, 600, 0, moves), EnvironmentMode.NO_ASSERT, true))
                .buildSolver();
        solver.addPhaseLifecycleListener(counts);
        Roster best = solver.solve(roster);
        best.setMoveCounts(counts);
        return best;
    }

    /**
     * Whether a single change of a cell with a duty (or, with free cells, of any movable cell) makes the plan better,
     * of the changes the pass may take: none that only betters the soft score and pushes a person more than the
     * tolerance under the scaled target.
     */
    private static boolean anyBetterChange(Roster roster, boolean freeCells) {
        Map<Staff, Integer> minutes = new java.util.HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth()) {
                minutes.merge(c.getStaff(), c.getCountedMinutes(), Integer::sum);
            }
        }
        InnerScoreDirector<Roster, HardMediumSoftScore> director = director(roster);
        HardMediumSoftScore base = director.calculateScore().raw();
        for (DutyCell c : roster.getCells()) {
            if (c.isPinned() || !freeCells && c.getShift() == null) {
                continue;
            }
            for (int k = -1; k < c.getOptions().size(); k++) {
                ShiftOption o = k < 0 ? null : c.getOptions().get(k);
                if (o == c.getShift()) {
                    continue;
                }
                HardMediumSoftScore after = director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, c, o), false)
                        .raw();
                if (after.compareTo(base) > 0
                        && !(FinalPass.softOnly(base, after) && FinalPass.belowTolerance(c, o, minutes))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static InnerScoreDirector<Roster, HardMediumSoftScore> director(Roster roster) {
        var factory = ((DefaultSolverFactory<Roster>) SolverFactory.<Roster>create(SolverSetup.config(
                new SolveOptions(0, 1, 0, 0), EnvironmentMode.NO_ASSERT))).getScoreDirectorFactory();
        @SuppressWarnings("unchecked")
        InnerScoreDirector<Roster, HardMediumSoftScore> director =
                (InnerScoreDirector<Roster, HardMediumSoftScore>) factory.createScoreDirectorBuilder().build();
        director.setWorkingSolution(roster);
        return director;
    }

    @Test
    void afterThePassNoSingleChangeOfADutyMakesThePlanBetter() {
        Roster before = solveWithoutPass(roster());
        assertThat(anyBetterChange(before, false)).as("the local search alone leaves better changes").isTrue();
        Roster after = solve(roster(), MOVES);
        assertThat(after.getScore()).isGreaterThan(before.getScore());
        assertThat(anyBetterChange(after, false)).isFalse();
        assertThat(after.getMoveCounts().toString()).contains("; final pass rounds ").doesNotContain(", cut");
    }

    @Test
    void aPlanWhereNoSingleChangeHelpsStaysAsItIs() {
        Roster solved = solve(roster(), MOVES);
        List<PlanAssignment> plan = RosterAnalyzer.assignments(solved);
        Roster again = passOnly(new RosterBuilder(TimefoldPlanningFacadeTest.withAssignments(
                Fixtures.input(Fixtures.SMALL), plan)).build(), false);
        assertThat(RosterAnalyzer.assignments(again)).isEqualTo(plan);
        assertThat(again.getMoveCounts().toString()).contains("; final pass rounds 1, ").contains("improvements 0");
    }

    @Test
    void withFreeDaysNoSingleChangeOfAnyDayMakesThePlanBetterAndTheSameSeedGivesTheSamePlan() {
        Roster first = passOnly(solveWithoutPass(roster()), true);
        assertThat(anyBetterChange(first, true)).isFalse();
        Roster second = passOnly(solveWithoutPass(roster()), true);
        assertThat(RosterAnalyzer.assignments(second)).isEqualTo(RosterAnalyzer.assignments(first));
    }

    @Test
    void theFreeCellsComeFromTheBudgetOfThorough() {
        SolverConfig normal = SolverSetup.config(new SolveOptions(1, 0, 0, 1_000_000), EnvironmentMode.NO_ASSERT);
        SolverConfig thorough = SolverSetup.config(new SolveOptions(1, 0, 0, 3_000_000), EnvironmentMode.NO_ASSERT);
        assertThat(((CustomPhaseConfig) normal.getPhaseConfigList().get(1)).getCustomProperties())
                .isEqualTo(Map.of("freeCells", "false"));
        assertThat(((CustomPhaseConfig) thorough.getPhaseConfigList().get(1)).getCustomProperties())
                .isEqualTo(Map.of("freeCells", "true"));
        SolverConfig gaps = SolverSetup.config(new SolveOptions(1, 0, 0, 1_000_000, true), EnvironmentMode.NO_ASSERT);
        assertThat(gaps.getPhaseConfigList()).hasSize(1);
    }

    /**
     * Two duties above the minimum, each the only thing between its person and the scaled target: removing either
     * makes the plan better (overMinimum). The one whose person ends a quarter hour beyond the tolerance under the
     * scaled target without it stays; the one whose person ends at the target may go.
     */
    @Test
    void theDutyThatHoldsAPersonInsideTheToleranceStaysAndOneAboveTheTargetMayGo() {
        // a maximum one above each minimum: duties above the minimum cost overMinimum
        Roster start = new RosterBuilder(StaffingBenchmarkTest.withMaxPlus(Fixtures.input(Fixtures.SMALL), 1)).build();
        InitialRoster.fill(start);
        Roster roster = solve(start, MOVES);
        // two people get a duty above the minimum on a day they were free
        DutyCell kept = null;
        DutyCell cut = null;
        for (DutyCell c : roster.getCells()) {
            if (c.isPinned() || !c.isInMonth() || c.getShift() != null || c.getAbsenceCode() != null
                    || kept != null && c.getStaff() == kept.getStaff()) {
                continue;
            }
            InnerScoreDirector<Roster, HardMediumSoftScore> director = director(roster);
            HardMediumSoftScore base = director.calculateScore().raw();
            ShiftOption added = c.getOptions().stream().filter(o -> !o.isCompRest() && FinalPass.softOnly(base,
                    director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, c, o), false).raw()))
                    .findFirst().orElse(null);
            if (added == null) {
                continue;
            }
            c.setShift(added);
            if (kept == null) {
                kept = c;
                continue;
            }
            cut = c;
            break;
        }
        assertThat(cut).as("two duties above the minimum").isNotNull();
        Staff ks = kept.getStaff();
        ks.setScaledTargetMinutes(justInside(roster, kept));
        Staff cs = cut.getStaff();
        cs.setScaledTargetMinutes(counted(roster, cs) - cut.getCountedMinutes());
        InnerScoreDirector<Roster, HardMediumSoftScore> director = director(roster);
        HardMediumSoftScore base = director.calculateScore().raw();
        for (DutyCell c : List.of(kept, cut)) {
            HardMediumSoftScore without = director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, c, null),
                    false).raw();
            assertThat(FinalPass.softOnly(base, without) && without.compareTo(base) > 0)
                    .as("removing the duty makes the plan better on the soft score only").isTrue();
        }
        Staff s = kept.getStaff();
        Staff t = cut.getStaff();
        assertThat(FinalPass.belowTolerance(kept, null, Map.of(s, counted(roster, s)))).isTrue();
        assertThat(FinalPass.belowTolerance(cut, null, Map.of(t, counted(roster, t)))).isFalse();
        String inside = s.getId();
        String above = t.getId();
        LocalDate keptDay = kept.getDate();
        LocalDate cutDay = cut.getDate();
        int length = cut.getCountedMinutes();

        Roster after = passOnly(roster, false);
        assertThat(cell(after, inside, keptDay).isWork()).isTrue();
        assertThat(counted(after, cell(after, inside, keptDay).getStaff()))
                .isGreaterThanOrEqualTo(s.getScaledTargetMinutes() - s.getTargetToleranceMinutes());
        assertThat(cell(after, above, cutDay).getCountedMinutes()).isLessThan(length);
        assertThat(after.getMoveCounts().toString()).containsPattern("refused for the target [1-9]");
    }

    /**
     * The guard holds a cut that pushes a person beyond the tolerance under the scaled target, or further beyond it,
     * and lets one through that brings a person from far above the target to a little beyond it below: closer to it.
     */
    @Test
    void theGuardHoldsOnlyACutThatTakesAPersonFurtherBeyondTheTolerance() {
        Roster roster = roster();
        DutyCell c = roster.getCells().stream().filter(x -> x.isInMonth() && x.isWork()
                && x.getCountedMinutes() - x.countedMinutes(null) > 240).findFirst().orElseThrow();
        Staff s = c.getStaff();
        int now = counted(roster, s);
        int without = now - c.getCountedMinutes() + c.countedMinutes(null);
        Map<Staff, Integer> minutes = Map.of(s, now);
        s.setTargetToleranceMinutes(60);
        // at the target: without the duty more than the tolerance under it
        s.setScaledTargetMinutes(now);
        assertThat(FinalPass.belowTolerance(c, null, minutes)).isTrue();
        // already beyond the tolerance under it: further
        s.setScaledTargetMinutes(now + 200);
        assertThat(FinalPass.belowTolerance(c, null, minutes)).isTrue();
        // far above: without the duty 120 minutes under, 60 beyond the tolerance, less than above it before
        s.setScaledTargetMinutes(without + 120);
        assertThat(now - s.getScaledTargetMinutes() - 60).isGreaterThan(60);
        assertThat(FinalPass.belowTolerance(c, null, minutes)).isFalse();
        // inside the tolerance without the duty
        s.setScaledTargetMinutes(without + 60);
        assertThat(FinalPass.belowTolerance(c, null, minutes)).isFalse();
    }

    /**
     * Each minimum also the maximum: removing a duty opens a gap, giving one more overstaffs. A person above the scaled
     * target with a duty and one under it free that day: only moving the duty from one to the other makes the plan
     * better, and the pass does it.
     */
    @Test
    void theSameDutyMovesFromAPersonAboveTheTargetToOneUnderIt() {
        Roster start = new RosterBuilder(StaffingBenchmarkTest.withMaxPlus(Fixtures.input(Fixtures.SMALL), 0)).build();
        InitialRoster.fill(start);
        Roster roster = solve(start, MOVES);
        DutyCell giver = null;
        DutyCell taker = null;
        search:
        for (DutyCell c : roster.getCells()) {
            if (c.isPinned() || !c.isInMonth() || !c.isWork()) {
                continue;
            }
            for (DutyCell r : roster.getCells()) {
                ShiftOption same = r.getStaff() == c.getStaff() || !r.getDate().equals(c.getDate()) || r.isPinned()
                        || r.getShift() != null || r.getAbsenceCode() != null ? null : r.getOptions().stream()
                        .filter(o -> o.getId().equals(c.getShift().getId())).findFirst().orElse(null);
                if (same == null) {
                    continue;
                }
                Staff g = c.getStaff();
                Staff t = r.getStaff();
                int oldG = g.getScaledTargetMinutes();
                int oldT = t.getScaledTargetMinutes();
                int length = c.getCountedMinutes();
                g.setScaledTargetMinutes(counted(roster, g) - length);
                t.setScaledTargetMinutes(counted(roster, t) + length);
                InnerScoreDirector<Roster, HardMediumSoftScore> director = director(roster);
                HardMediumSoftScore base = director.calculateScore().raw();
                boolean alone = director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, c, null), false).raw()
                        .compareTo(base) > 0
                        || director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, r, same), false).raw()
                        .compareTo(base) > 0;
                HardMediumSoftScore moved = director.executeTemporaryMove(Moves.compose(
                        Moves.change(MergeMoves.SHIFT, c, null), Moves.change(MergeMoves.SHIFT, r, same)), false).raw();
                if (!alone && moved.compareTo(base) > 0) {
                    giver = c;
                    taker = r;
                    break search;
                }
                g.setScaledTargetMinutes(oldG);
                t.setScaledTargetMinutes(oldT);
            }
        }
        assertThat(giver).as("a duty only a transfer moves").isNotNull();
        String from = giver.getStaff().getId();
        String to = taker.getStaff().getId();
        LocalDate day = giver.getDate();
        String shift = giver.getShift().getId();

        Roster after = passOnly(roster, false);
        assertThat(cell(after, from, day).getShift()).isNull();
        assertThat(cell(after, to, day).getShift().getId()).isEqualTo(shift);
        assertThat(after.getMoveCounts().toString()).containsPattern("transfers [1-9]");
    }

    /**
     * The scaled target that leaves the person inside the tolerance with the duty and a quarter hour beyond without
     * it, with no duty or with compensatory rest (credited) instead.
     */
    private static int justInside(Roster roster, DutyCell c) {
        Staff s = c.getStaff();
        int instead = c.countedMinutes(null);
        for (ShiftOption o : c.getOptions()) {
            if (o.isCompRest()) {
                instead = Math.max(instead, c.countedMinutes(o));
            }
        }
        return counted(roster, s) - c.getCountedMinutes() + instead + s.getTargetToleranceMinutes() + 15;
    }

    private static DutyCell cell(Roster roster, String person, LocalDate day) {
        return roster.getCells().stream().filter(c -> c.getStaff().getId().equals(person) && c.getDate().equals(day))
                .findFirst().orElseThrow();
    }

    private static int counted(Roster roster, Staff s) {
        return roster.getCells().stream().filter(c -> c.isInMonth() && c.getStaff().getId().equals(s.getId()))
                .mapToInt(DutyCell::getCountedMinutes).sum();
    }

    /** The local search alone, as before the pass. */
    private static Roster solveWithoutPass(Roster roster) {
        SolverConfig config = SolverSetup.config(new SolveOptions(1, 600, 0, MOVES), EnvironmentMode.NO_ASSERT, true);
        config.setPhaseConfigList(List.of(config.getPhaseConfigList().get(0)));
        return SolverFactory.<Roster>create(config).buildSolver().solve(roster);
    }

    /** The pass alone on the roster. */
    private static Roster passOnly(Roster roster, boolean freeCells) {
        MoveCounts counts = new MoveCounts();
        roster.setMoveCounts(counts);
        SolverConfig config = SolverSetup.config(new SolveOptions(1, 600, 0, MOVES), EnvironmentMode.NO_ASSERT, true);
        config.setPhaseConfigList(List.of(new CustomPhaseConfig().withCustomPhaseCommandClassList(
                List.of(FinalPass.class)).withCustomProperties(Map.of("freeCells", String.valueOf(freeCells)))));
        Roster best = SolverFactory.<Roster>create(config).buildSolver().solve(roster);
        best.setMoveCounts(counts);
        return best;
    }
}
