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
 * A short gap in the morning of a day must not be covered by a whole second night duty when an early variant of one
 * person on that day does it: two duties of two people on two days change together (invented data).
 */
class TwoDayHandOverTest {

    private static final List<String> ALL = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "HOL");
    private static final List<String> NOT_SATURDAY = List.of("MON", "TUE", "WED", "THU", "FRI", "SUN", "HOL");

    /**
     * One area with the night 20:00-06:30, the early 06:00-14:00 and the rare early variant 05:30-13:30. The night
     * window runs 20:00-06:00 every day; on Saturdays the early window starts at 05:30 (06:00 on other days), so that
     * Saturday from 05:30 to 06:00 asks for two people, the night of Friday and an early duty.
     */
    static PlanningInput scenario() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<Area> areas = List.of(new Area("ZZ", "Zug", "#D7E8F5", null));
        List<ShiftType> shifts = List.of(
                new ShiftType("ZZ-N", "ZZ", "N", "Nacht", LocalTime.of(20, 0), LocalTime.of(6, 30), ShiftCategory.NIGHT, "#999999", true),
                new ShiftType("ZZ-F", "ZZ", "F", "Frueh", LocalTime.of(6, 0), LocalTime.of(14, 0), ShiftCategory.EARLY, "#cccccc", false, 0.9),
                new ShiftType("ZZ-F2", "ZZ", "F2", "Frueh frueh", LocalTime.of(5, 30), LocalTime.of(13, 30), ShiftCategory.EARLY, "#cccccc", false, 0.1));
        List<DemandRule> demand = List.of(
                new DemandRule("ZZ", ALL, null, LocalTime.of(20, 0), LocalTime.of(6, 0), 1, null),
                new DemandRule("ZZ", NOT_SATURDAY, null, LocalTime.of(6, 0), LocalTime.of(14, 0), 1, null),
                new DemandRule("ZZ", List.of("SAT"), null, LocalTime.of(5, 30), LocalTime.of(13, 30), 1, null));
        List<Person> people = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            people.add(new Person("Z" + i, "Vorname" + i, "Nachname" + i, "N" + i, 40, List.of("ZZ"), 0, 0, null, null,
                    null, null, null));
        }
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), areas, shifts, demand, d.holidays(),
                d.absenceTypes(), people, List.of(), List.of(), d.periods());
        return new PlanningInput(changed, base.period(), base.rules(), List.of());
    }

    @Test
    void theShortGapOfSaturdayMorningIsNotCoveredByASecondWholeNight() throws Exception {
        PlanningInput input = scenario();
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        // the usual thoroughness: a million moves
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 600, 0, 1_000_000));
        PlanAnalysis a = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(input, result.assignments()));
        assertThat(a.hardViolations()).isZero();
        assertThat(a.gaps()).isEmpty();
        // what stays is the half hour every night reaches over the early duty (15.5 hours in the 31 nights); a
        // second night on each of the five Saturdays would add 47.5 hours (65 before the move was there)
        assertThat(a.overstaffedHours()).isLessThan(20.0);
    }
}
