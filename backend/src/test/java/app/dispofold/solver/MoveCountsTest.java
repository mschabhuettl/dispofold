package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import app.dispofold.model.PlanAssignment;
import app.dispofold.planning.SolveOptions;

import org.junit.jupiter.api.Test;

import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.impl.localsearch.scope.LocalSearchStepScope;
import ai.timefold.solver.core.impl.phase.event.PhaseLifecycleListenerAdapter;
import ai.timefold.solver.core.impl.phase.scope.AbstractStepScope;
import ai.timefold.solver.core.impl.solver.DefaultSolver;

/** The counts of the moves per kind for the solver log. */
class MoveCountsTest {

    private static final long MOVES = 20_000;

    @Test
    void everyEvaluatedMoveIsCountedOnceAndTheSwapsMatchTheirWeight() {
        MoveCounts counts = new MoveCounts();
        DefaultSolver<Roster> solver = solver();
        Roster roster = roster();
        roster.setMoveCounts(counts);
        solver.addPhaseLifecycleListener(counts);
        long[] steps = {0};
        solver.addPhaseLifecycleListener(new PhaseLifecycleListenerAdapter<>() {
            @Override
            public void stepEnded(AbstractStepScope<Roster> stepScope) {
                // the steps of the local search; the final pass after it is one more step of its own
                if (stepScope instanceof LocalSearchStepScope) {
                    steps[0]++;
                }
            }
        });
        solver.solve(roster);

        long selected = 0;
        long taken = 0;
        for (MoveCounts.Kind kind : MoveCounts.Kind.values()) {
            long[] c = counts.all(kind);
            assertThat(c[1]).isLessThanOrEqualTo(c[0]);
            assertThat(c[2]).isLessThanOrEqualTo(c[1]);
            selected += c[0];
            taken += c[1];
        }
        assertThat(selected).isEqualTo(solver.getMoveEvaluationCount());
        // every step goes to one kind
        assertThat(taken).isEqualTo(steps[0]);
        // the swap has weight 1, the merges 0.2: about five swaps per merge, not one more per step
        double perMerge = (double) counts.all(MoveCounts.Kind.SWAP)[0] / counts.all(MoveCounts.Kind.MERGE)[0];
        assertThat(perMerge).isBetween(4.5, 5.5);
        // the start plan of the small month has no gap: counted from the first step on
        assertThat(counts.toString()).startsWith("all change ").contains(", swap ", ", merge ",
                "; from the first step without gaps (0, medium ", "; final pass rounds ");
    }

    @Test
    void countingLeavesThePlanAsItIs() {
        Roster counted = roster();
        counted.setMoveCounts(new MoveCounts());
        DefaultSolver<Roster> solver = solver();
        solver.addPhaseLifecycleListener(counted.getMoveCounts());
        List<PlanAssignment> withCounts = RosterAnalyzer.assignments(solver.solve(counted));
        List<PlanAssignment> without = RosterAnalyzer.assignments(solver().solve(roster()));
        assertThat(withCounts).isEqualTo(without);
    }

    private static Roster roster() {
        Roster roster = new RosterBuilder(Fixtures.input(Fixtures.SMALL)).build();
        InitialRoster.fill(roster);
        return roster;
    }

    private static DefaultSolver<Roster> solver() {
        return (DefaultSolver<Roster>) SolverFactory.<Roster>create(SolverSetup.config(
                new SolveOptions(1, 600, 0, MOVES), EnvironmentMode.NO_ASSERT, true)).buildSolver();
    }
}
