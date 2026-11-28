package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;

import org.junit.jupiter.api.Test;

import ai.timefold.solver.core.config.solver.EnvironmentMode;

/** The final progress says when the time limit, not the move limit, ended the search. */
class TimeLimitReachedTest {

    private final TimefoldPlanningFacade facade = new TimefoldPlanningFacade(EnvironmentMode.NO_ASSERT);
    private final PlanningInput input = Fixtures.input(Fixtures.SMALL);

    @Test
    void aTinyTimeLimitBeforeALargeMoveLimitIsReported() throws Exception {
        assertThat(TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 1, 0, 1_000_000_000L))
                .timeLimitReached()).isTrue();
    }

    @Test
    void theMoveLimitEndingTheSearchIsNot() throws Exception {
        assertThat(TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 60, 0, 2000))
                .timeLimitReached()).isFalse();
    }

    @Test
    void aTimeLimitWithoutAMoveLimitIsThePlannedEnd() throws Exception {
        assertThat(TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 1, 0, 0))
                .timeLimitReached()).isFalse();
    }
}
