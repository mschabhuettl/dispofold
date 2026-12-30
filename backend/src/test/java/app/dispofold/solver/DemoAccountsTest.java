package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;

import app.dispofold.model.PersonStats;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;

/**
 * The built-in demo month, planned as "Planen" plans the demo data (docs/rundgang.md): its demand and the working time
 * of its people fit together. No rule is broken, nothing is open, and the hours accounts, which begin January at 0, end
 * it near 0. With clearly less demand than working time every demonstration would show 150 people far below target.
 */
class DemoAccountsTest {

    private static final Logger LOG = Logger.getLogger(DemoAccountsTest.class);
    /** The moves of the thoroughness "schnell", which the page sends for the demo data (frontend/src/lib/demo.js). */
    private static final long MOVES = 250_000;

    @Test
    void theDemoMonthIsCoveredAndEndsWithAccountsNearZero() throws Exception {
        PlanningInput input = Fixtures.input(Fixtures.DEMO);
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 600, 0, MOVES));
        PlanAnalysis analysis = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(input, result.assignments()));

        List<Double> accounts = analysis.people().stream().map(PersonStats::accountAfter).toList();
        double mean = accounts.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        LOG.infof("Demo month: %s after %d ms, %d gaps; accounts: mean %.1f h, %d below 0, %d beyond 20 h, %d beyond"
                + " 30 h", result.score(), result.elapsedMillis(), analysis.gaps().size(), mean,
                accounts.stream().filter(a -> a < 0).count(), beyond(accounts, 20), beyond(accounts, 30));

        assertThat(analysis.hardViolations()).isZero();
        assertThat(analysis.gaps()).isEmpty();
        assertThat(accounts).hasSize(150);
        assertThat(analysis.people()).allSatisfy(p -> assertThat(p.accountBefore()).isZero());
        assertThat(mean).as("average account").isCloseTo(0, within(10.0));
        assertThat(beyond(accounts, 20)).as("accounts more than 20 h from 0").isLessThanOrEqualTo(15);
        assertThat(beyond(accounts, 30)).as("accounts more than 30 h from 0").isLessThanOrEqualTo(5);
    }

    private static long beyond(List<Double> accounts, double hours) {
        return accounts.stream().filter(a -> Math.abs(a) > hours).count();
    }
}
