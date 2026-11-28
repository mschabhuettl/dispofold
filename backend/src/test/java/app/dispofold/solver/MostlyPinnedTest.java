package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.List;
import java.util.function.Predicate;

import app.dispofold.model.PlanAssignment;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * A normal solve of a plan whose cells planners pinned almost all by hand. Without two movable cells on the same day
 * that could swap their shifts, Timefold's swap selector searched for such a pair until the time limit: the rejected
 * swaps count as no move, so the move limit was never reached.
 */
class MostlyPinnedTest {

    private static PlanningInput input;
    private static List<PlanAssignment> planned;

    @BeforeAll
    static void plan() throws Exception {
        input = Fixtures.input(Fixtures.SMALL);
        planned = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(1, 600, 0, 20_000)).assignments();
    }

    /** 19 of 20 people pinned (95 % of the cells): every day has a single movable cell, the swap is left out. */
    @Test
    void allButOnePersonPinnedEndsWithinItsLimit() {
        String free = input.dataset().people().get(0).id();
        solvesWithinItsLimit(a -> !a.personId().equals(free), false);
    }

    /**
     * All but one person pinned and the free day of a colleague of the same area on a day the person has a duty: a
     * single pair of cells that can swap; the swap stays and the solve still ends at its move limit.
     */
    @Test
    void aSinglePairThatCanSwapEndsWithinItsLimit() {
        String free = input.dataset().people().get(0).id();
        String colleague = input.dataset().people().get(1).id();
        PlanAssignment other = planned.stream().filter(a -> a.personId().equals(colleague) && a.shiftId() == null
                && !a.compRest() && planned.stream().anyMatch(d -> d.personId().equals(free)
                        && d.date().equals(a.date()) && d.shiftId() != null))
                .findFirst().orElseThrow();
        solvesWithinItsLimit(a -> !a.personId().equals(free) && a != other, true);
    }

    /** Plans without pins, and the demo month with every twentieth cell movable, keep the swap (and their plans). */
    @Test
    void normalPlansKeepTheSwap() {
        for (String name : List.of(Fixtures.SMALL, Fixtures.SMALL_MARCH, Fixtures.SMALL_OCTOBER, Fixtures.DEMO,
                Fixtures.LARGE, Fixtures.USAGE)) {
            assertThat(swaps(Fixtures.input(name))).as(name).isTrue();
        }
        PlanningInput demo = Fixtures.input(Fixtures.DEMO);
        Roster roster = new RosterBuilder(demo, false, false).build();
        InitialRoster.fill(roster);
        int[] i = {0};
        List<PlanAssignment> cells = roster.getCells().stream().filter(DutyCell::isInMonth)
                .map(c -> new PlanAssignment(c.getStaff().getId(), c.getDate(),
                        c.isWork() ? c.getShift().getId() : null, c.isCompRest(), i[0]++ % 20 != 0))
                .toList();
        assertThat(swaps(TimefoldPlanningFacadeTest.withAssignments(demo, cells))).isTrue();
    }

    private static boolean swaps(PlanningInput in) {
        Roster roster = new RosterBuilder(in, false, false).build();
        InitialRoster.fill(roster);
        return SolverSetup.swapsFindPartners(roster);
    }

    private static void solvesWithinItsLimit(Predicate<PlanAssignment> pinned, boolean swaps) {
        List<PlanAssignment> cells = planned.stream().map(a -> new PlanAssignment(a.personId(), a.date(), a.shiftId(),
                a.compRest(), pinned.test(a))).toList();
        PlanningInput in = TimefoldPlanningFacadeTest.withAssignments(input, cells);
        assertThat(swaps(in)).isEqualTo(swaps);
        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            SolveProgress solved = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), in,
                    new SolveOptions(1, 60, 0, 5_000));
            assertThat(solved.finished()).isTrue();
        });
    }
}
