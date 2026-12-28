package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import app.dispofold.model.Area;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.Test;

/**
 * A shift almost never worked is only by hand where a usual shift covers each demand segment it touches (invented
 * data: a window 06:00-18:00 with the usual shifts 06:00-14:00 and 10:00-18:00 and a rare one 06:00-18:00). Each
 * segment is looked at on its own: no usual shift covers all three, but each of them is covered by one, so the plan
 * does not use the rare shift, has no gap and takes the overlap of the two usual ones as overstaffing. (Read as "one
 * usual shift for all touched segments together" the plan would use the rare shift every day and have none.)
 */
class RareShiftScopeTest {
    static PlanningInput scenario() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<Area> areas = List.of(new Area("ZZ", "Zug", "#D7E8F5", null));
        List<ShiftType> shifts = List.of(
                new ShiftType("ZZ-F", "ZZ", "F", "Frueh", LocalTime.of(6, 0), LocalTime.of(14, 0), ShiftCategory.EARLY, "#cccccc", false, 0.5),
                new ShiftType("ZZ-S", "ZZ", "S", "Spaet", LocalTime.of(10, 0), LocalTime.of(18, 0), ShiftCategory.DAY, "#cccccc", false, 0.495),
                new ShiftType("ZZ-R", "ZZ", "R", "Lang", LocalTime.of(6, 0), LocalTime.of(18, 0), ShiftCategory.DAY, "#cccccc", false, 0.005));
        List<DemandRule> demand = List.of(new DemandRule("ZZ", List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "HOL"), null,
                LocalTime.of(6, 0), LocalTime.of(18, 0), 1, null));
        List<Person> people = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            people.add(new Person("Z" + i, "V" + i, "N" + i, "N" + i, 40, List.of("ZZ"), 0, 0, null, null, null, null, null));
        }
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), areas, shifts, demand, d.holidays(),
                d.absenceTypes(), people, List.of(), List.of(), d.periods());
        return new PlanningInput(changed, base.period(), base.rules(), List.of());
    }

    @Test
    void eachSegmentIsLookedAtOnItsOwn() throws Exception {
        PlanningInput input = scenario();
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 120, 0, 100_000));
        PlanAnalysis a = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(input, result.assignments()));
        assertThat(a.hardViolations()).isZero();
        assertThat(a.gaps()).isEmpty();
        assertThat(result.assignments().stream().filter(x -> "ZZ-R".equals(x.shiftId()))).isEmpty();
        // 31 days of the four hours both usual shifts cover
        assertThat(a.overstaffedHours()).isEqualTo(124.0);
        // the rare shift stays possible by hand
        PlanningInput byHand = TimefoldPlanningFacadeTest.withAssignments(input, List.of(
                new app.dispofold.model.PlanAssignment("Z1", java.time.LocalDate.of(2027, 1, 5), "ZZ-R", false, true)));
        assertThat(facade.analyze(byHand).hardViolations()).isZero();
    }
}
