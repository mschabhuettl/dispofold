package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.dispofold.model.PlanAssignment;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** "Nur Lücken füllen": only free cells get duties, only those that close gaps, deterministically. */
class GapFillTest {

    private static PlanningInput withGaps;

    /** A solved plan of the small dataset with three duties taken out (as after sick notes). */
    @BeforeAll
    static void plan() throws Exception {
        PlanningInput input = Fixtures.input(Fixtures.SMALL);
        SolveProgress solved = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(42, 600, 0, 20_000));
        List<PlanAssignment> cells = new ArrayList<>(solved.assignments());
        int removed = 0;
        for (int i = 0; i < cells.size() && removed < 3; i++) {
            PlanAssignment a = cells.get(i);
            if (a.shiftId() != null && !a.pinned() && a.date().getDayOfMonth() == 10 + 3 * removed) {
                cells.set(i, new PlanAssignment(a.personId(), a.date(), null, false, false));
                removed++;
            }
        }
        assertThat(removed).isEqualTo(3);
        withGaps = TimefoldPlanningFacadeTest.withAssignments(input, cells);
    }

    @Test
    void onlyFreeCellsGetDutiesAndEachClosesAGap() throws Exception {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        double before = facade.analyze(withGaps).uncoveredHours();
        assertThat(before).isPositive();

        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, withGaps,
                new SolveOptions(7, 600, 0, 5_000, true));

        Map<String, PlanAssignment> given = new HashMap<>();
        withGaps.assignments().forEach(a -> given.put(a.personId() + "/" + a.date(), a));
        assertThat(result.assignments()).hasSameSizeAs(withGaps.assignments());
        List<PlanAssignment> added = new ArrayList<>();
        for (PlanAssignment a : result.assignments()) {
            PlanAssignment g = given.get(a.personId() + "/" + a.date());
            assertThat(g).isNotNull();
            // the pins are the plan's, none from this solve
            assertThat(a.pinned()).isEqualTo(g.pinned());
            if (g.shiftId() != null || g.compRest()) {
                assertThat(a).isEqualTo(g);
            } else {
                // a free day stays free or gets a duty, never compensatory rest
                assertThat(a.compRest()).isFalse();
                if (a.shiftId() != null) {
                    added.add(a);
                }
            }
        }
        PlanningInput filled = TimefoldPlanningFacadeTest.withAssignments(withGaps, result.assignments());
        double after = facade.analyze(filled).uncoveredHours();
        assertThat(after).isLessThan(before);
        assertThat(added).isNotEmpty();
        // nothing beyond the gaps: without any of the new duties a gap opens again
        for (PlanAssignment a : added) {
            List<PlanAssignment> without = new ArrayList<>(result.assignments());
            without.set(without.indexOf(a), new PlanAssignment(a.personId(), a.date(), null, false, false));
            assertThat(facade.analyze(TimefoldPlanningFacadeTest.withAssignments(withGaps, without)).uncoveredHours())
                    .as("without %s", a).isGreaterThan(after);
        }
    }

    @Test
    void sameSeedAndMoveLimitGiveTheSameFilledPlan() throws Exception {
        SolveOptions options = new SolveOptions(11, 600, 0, 3_000, true);
        SolveProgress first = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), withGaps, options);
        SolveProgress second = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), withGaps, options);
        assertThat(second.score()).isEqualTo(first.score());
        assertThat(second.assignments()).isEqualTo(first.assignments());
    }
}
