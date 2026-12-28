package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;

import org.junit.jupiter.api.Test;

import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.heuristic.selector.move.MoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.composite.UnionMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.factory.MoveIteratorFactoryConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.ChangeMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.SwapMoveSelectorConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;

/**
 * The swap that can give up during a run ({@link SolverSetup.MoveWeights}, {@link SolverSetup.SwapGoesOn}) plans like
 * the fixed weights before it (change 1, same-day swap 1, merges {@link SolverSetup#MERGE_WEIGHT}) as long as it does
 * not give up, also with the area-days planned anew ({@link SolverSetup#RESTAFF_WEIGHT}): if Timefold wrapped or named
 * a selector differently, the weights would fall back to 1 or to the merge weight and every plan change.
 */
class MoveWeightsTest {

    @Test
    void movesWithSwapPairsGiveThePlanOfTheFixedWeights() {
        SolveOptions options = new SolveOptions(3, 600, 0, 20_000);
        assertThat(solve(SolverSetup.config(options, EnvironmentMode.NO_ASSERT)))
                .isEqualTo(solve(withMoves(SolverSetup.config(options, EnvironmentMode.NO_ASSERT),
                        new UnionMoveSelectorConfig().withMoveSelectors(
                                new ChangeMoveSelectorConfig().withFixedProbabilityWeight(1.0),
                                new SwapMoveSelectorConfig().withFilterClass(SolverSetup.SameDaySwap.class)
                                        .withFixedProbabilityWeight(1.0),
                                new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(MergeMoves.class)
                                        .withFixedProbabilityWeight(SolverSetup.MERGE_WEIGHT),
                                new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(HandOverMoves.class)
                                        .withFixedProbabilityWeight(SolverSetup.HAND_OVER_WEIGHT)))));
    }

    @Test
    void movesWithTheAreaDaysPlannedAnewGiveThePlanOfTheFixedWeights() {
        SolveOptions options = new SolveOptions(3, 600, 0, 20_000);
        PlanningInput dips = StaffingBenchmarkTest.withFixedDips(Fixtures.input(Fixtures.SMALL));
        assertThat(solve(dips, SolverSetup.config(options, EnvironmentMode.NO_ASSERT, true, true)))
                .isEqualTo(solve(dips, withMoves(SolverSetup.config(options, EnvironmentMode.NO_ASSERT),
                        new UnionMoveSelectorConfig().withMoveSelectors(
                                new ChangeMoveSelectorConfig().withFixedProbabilityWeight(1.0),
                                new SwapMoveSelectorConfig().withFilterClass(SolverSetup.SameDaySwap.class)
                                        .withFixedProbabilityWeight(1.0),
                                new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(MergeMoves.class)
                                        .withFixedProbabilityWeight(SolverSetup.MERGE_WEIGHT),
                                new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(HandOverMoves.class)
                                        .withFixedProbabilityWeight(SolverSetup.HAND_OVER_WEIGHT),
                                new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(RestaffMoves.class)
                                        .withFixedProbabilityWeight(SolverSetup.RESTAFF_WEIGHT)))));
    }

    private static SolverConfig withMoves(SolverConfig config, MoveSelectorConfig<?> moves) {
        ((LocalSearchPhaseConfig) config.getPhaseConfigList().get(0)).setMoveSelectorConfig(moves);
        return config;
    }

    private static List<String> solve(SolverConfig config) {
        return solve(Fixtures.input(Fixtures.SMALL), config);
    }

    private static List<String> solve(PlanningInput input, SolverConfig config) {
        Roster roster = new RosterBuilder(input, false, false).build();
        InitialRoster.fill(roster);
        Roster best = SolverFactory.<Roster>create(config).buildSolver().solve(roster);
        return best.getCells().stream().map(c -> c.getStaff().getId() + "/" + c.getDate() + "/"
                + (c.getShift() == null ? "-" : c.getShift().getId())).toList();
    }
}
