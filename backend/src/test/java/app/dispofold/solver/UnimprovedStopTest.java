package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import app.dispofold.planning.SolveOptions;

import org.junit.jupiter.api.Test;

import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.impl.phase.event.PhaseLifecycleListenerAdapter;
import ai.timefold.solver.core.impl.phase.scope.AbstractPhaseScope;
import ai.timefold.solver.core.impl.phase.scope.AbstractStepScope;
import ai.timefold.solver.core.impl.solver.DefaultSolver;

/**
 * The stop on missing improvement (SOLVER_UNIMPROVED_SECONDS, only without a move limit) counts from the first move:
 * time the search needs before it (here a pause longer than the limit) does not end it. As a solver termination
 * Timefold counted that time, and the search ended with 0 moves.
 */
class UnimprovedStopTest {

    @Test
    void timeBeforeTheFirstMoveDoesNotCount() {
        DefaultSolver<Roster> solver = solveWithPause(true);
        // counted from the start of the solve, the pause alone would have ended it at the first move
        assertThat(solver.getMoveEvaluationCount()).isGreaterThan(100);
        // ended by the unimproved stop, long before the time limit
        assertThat(solver.getTimeMillisSpent()).isLessThan(30_000);
    }

    @Test
    void aPauseAfterTheFirstMoveCounts() {
        // the same pause after the first step ends the search right after it
        assertThat(solveWithPause(false).getMoveEvaluationCount()).isLessThan(1000);
    }

    @Test
    void theUnimprovedStopAloneGetsNoHourLimit() {
        // the hour is the safety net without any limit; with only the unimproved stop a search that still improves
        // goes on (as before it moved to the phase)
        assertThat(SolverSetup.config(new SolveOptions(1, 0, 7200, 0), EnvironmentMode.NO_ASSERT)
                .getTerminationConfig().getHoursSpentLimit()).isNull();
        assertThat(SolverSetup.config(new SolveOptions(1, 0, 0, 0), EnvironmentMode.NO_ASSERT)
                .getTerminationConfig().getHoursSpentLimit()).isEqualTo(1L);
    }

    /** A solve with a 1 s unimproved stop, no move limit, and a pause of 2.5 s before or after the first step. */
    private static DefaultSolver<Roster> solveWithPause(boolean beforeFirstStep) {
        Roster roster = new RosterBuilder(Fixtures.input(Fixtures.SMALL), false, false).build();
        InitialRoster.fill(roster);
        DefaultSolver<Roster> solver = (DefaultSolver<Roster>) SolverFactory.<Roster>create(
                SolverSetup.config(new SolveOptions(1, 60, 1, 0), EnvironmentMode.NO_ASSERT)).buildSolver();
        solver.addPhaseLifecycleListener(new PhaseLifecycleListenerAdapter<>() {
            private boolean paused;

            @Override
            public void phaseStarted(AbstractPhaseScope<Roster> phaseScope) {
                if (beforeFirstStep) {
                    pause();
                }
            }

            @Override
            public void stepEnded(AbstractStepScope<Roster> stepScope) {
                if (!beforeFirstStep && !paused) {
                    paused = true;
                    pause();
                }
            }
        });
        solver.solve(roster);
        return solver;
    }

    private static void pause() {
        try {
            Thread.sleep(2500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
