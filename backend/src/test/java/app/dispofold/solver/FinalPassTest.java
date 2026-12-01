package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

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

    /** The best score any single change of a cell with a duty (or, with free cells, of any movable cell) reaches. */
    private static boolean anyBetterChange(Roster roster, boolean freeCells) {
        var factory = ((DefaultSolverFactory<Roster>) SolverFactory.<Roster>create(SolverSetup.config(
                new SolveOptions(0, 1, 0, 0), EnvironmentMode.NO_ASSERT))).getScoreDirectorFactory();
        @SuppressWarnings("unchecked")
        InnerScoreDirector<Roster, HardMediumSoftScore> director =
                (InnerScoreDirector<Roster, HardMediumSoftScore>) factory.createScoreDirectorBuilder().build();
        director.setWorkingSolution(roster);
        HardMediumSoftScore base = director.calculateScore().raw();
        for (DutyCell c : roster.getCells()) {
            if (c.isPinned() || !freeCells && c.getShift() == null) {
                continue;
            }
            for (int k = -1; k < c.getOptions().size(); k++) {
                ShiftOption o = k < 0 ? null : c.getOptions().get(k);
                if (o != c.getShift() && director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, c, o), false)
                        .raw().compareTo(base) > 0) {
                    return true;
                }
            }
        }
        return false;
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
    void withFreeCellsNoSingleChangeOfAnyCellMakesThePlanBetterAndTheSameSeedGivesTheSamePlan() {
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
