package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.Person;
import app.dispofold.model.PersonStats;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

/**
 * A volunteer is never planned automatically and has no target; duties set by hand count to the staffing, rest times
 * and the longest duty are still checked.
 */
class VolunteerPlanTest {

    static final String VOLUNTEER = "P0017";

    private static PlanningInput volunteer(PlanningInput base, List<PlanAssignment> given, boolean flag,
            boolean tripled) {
        Dataset d = base.dataset();
        List<Person> people = d.people().stream()
                .map(p -> p.id().equals(VOLUNTEER) ? p.withVolunteer(flag) : p).collect(Collectors.toList());
        List<DemandRule> demand = d.demand();
        if (tripled) {
            demand = new ArrayList<>();
            for (DemandRule r : d.demand()) {
                demand.add(new DemandRule(r.areaId(), r.days(), r.date(), r.from(), r.to(), r.min() * 3, null));
            }
        }
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), demand,
                d.holidays(), d.absenceTypes(), people, d.restrictions(), d.history(), d.periods());
        return new PlanningInput(changed, base.period(), base.rules(), given);
    }

    private static PlanAssignment hand(String shift, int day) {
        return new PlanAssignment(VOLUNTEER, LocalDate.of(2027, 1, day), shift, false, true);
    }

    private static long matches(PlanAnalysis a, String id) {
        return a.constraints().stream().filter(c -> c.id().equals(id)).mapToLong(c -> c.matches()).sum();
    }

    @Test
    void neverChosenEvenWithALargeGapButKeptWhenSetByHand() throws Exception {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        PlanningInput input = volunteer(base, List.of(hand("AN-T", 11)), true, true);
        SolveProgress result = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(1, 15, 0, 0));
        assertThat(result.assignments().stream().filter(a -> a.personId().equals(VOLUNTEER) && a.shiftId() != null)
                .map(PlanAssignment::date).toList()).containsExactly(LocalDate.of(2027, 1, 11));
    }

    @Test
    void aDutySetByHandStaysInARunEvenAfterThePinsWereReleased() throws Exception {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        // not pinned: "Fixierungen lösen" leaves the duty in the plan, the next run must not drop it
        PlanAssignment loose = new PlanAssignment(VOLUNTEER, LocalDate.of(2027, 1, 11), "AN-T", false, false);
        PlanningInput input = volunteer(base, List.of(loose), true, true);
        SolveProgress result = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(1, 15, 0, 0));
        assertThat(result.assignments().stream().filter(a -> a.personId().equals(VOLUNTEER) && a.shiftId() != null)
                .map(PlanAssignment::date).toList()).containsExactly(LocalDate.of(2027, 1, 11));
    }

    @Test
    void theTargetsOfARunAndOfTheAnalysisAgreeWhenTheDutiesAreNotPinned() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        // after "Fixierungen lösen": a volunteer's duty and a regular person's duty, none of them pinned
        List<PlanAssignment> given = List.of(
                new PlanAssignment(VOLUNTEER, LocalDate.of(2027, 1, 11), "AN-T", false, false),
                new PlanAssignment("P0002", LocalDate.of(2027, 1, 11), "AN-T", false, false));
        PlanningInput input = volunteer(base, given, true, false);
        java.util.Map<String, Integer> run = new java.util.TreeMap<>();
        java.util.Map<String, Integer> analysis = new java.util.TreeMap<>();
        new RosterBuilder(input, false).build().getStaff().forEach(x -> run.put(x.getId(), x.getScaledTargetMinutes()));
        new RosterBuilder(input, true).build().getStaff().forEach(x -> analysis.put(x.getId(), x.getScaledTargetMinutes()));
        assertThat(run).isNotEmpty().isEqualTo(analysis);
        // the comparison means something: the volunteer's duty did scale a target
        assertThat(new RosterBuilder(input, true).build().getStaff())
                .anyMatch(x -> x.getScaledTargetMinutes() != x.getTargetMinutes());
    }

    @Test
    void withoutTheFlagThePersonIsPlannedAsBefore() throws Exception {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        PlanningInput input = volunteer(base, List.of(), false, true);
        SolveProgress result = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(1, 15, 0, 0));
        assertThat(result.assignments().stream().filter(a -> a.personId().equals(VOLUNTEER) && a.shiftId() != null))
                .hasSizeGreaterThan(1);
    }

    @Test
    void manyDutiesByHandBreakNeitherAMonthLimitNorHitTheTargetAndLeaveTheAccount() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        // a duty every second day, far above any target of the month
        List<PlanAssignment> given = new ArrayList<>();
        for (int day = 4; day <= 28; day += 2) {
            given.add(hand("AN-T", day));
        }
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        PlanAnalysis flagged = facade.analyze(volunteer(base, given, true, false));
        PlanAnalysis normal = facade.analyze(volunteer(base, given, false, false));
        assertThat(matches(normal, ConstraintCatalog.MAX_MONTH)).isPositive();
        assertThat(matches(flagged, ConstraintCatalog.MAX_MONTH)).isZero();
        PersonStats stats = flagged.people().stream().filter(s -> s.personId().equals(VOLUNTEER)).findFirst()
                .orElseThrow();
        assertThat(stats.targetHours()).isZero();
        assertThat(stats.goalHours()).isZero();
        assertThat(stats.plannedHours()).isPositive();
        // no carry-over of the hours account at a closing
        assertThat(stats.accountAfter()).isEqualTo(stats.accountBefore());
        assertThat(flagged.constraints().stream().filter(c -> c.id().equals(ConstraintCatalog.TARGET_HOURS))
                .mapToLong(c -> c.matches()).sum()).isLessThan(matches(normal, ConstraintCatalog.TARGET_HOURS));
    }

    @Test
    void restTimesAndTheLongestDutyAreStillChecked() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        // a night duty followed by an early one the next day: no daily rest
        PlanAnalysis flagged = new TimefoldPlanningFacade()
                .analyze(volunteer(base, List.of(hand("AN-N", 11), hand("AN-F", 12)), true, false));
        assertThat(matches(flagged, ConstraintCatalog.DAILY_REST)).isPositive();
        assertThat(flagged.hardViolations()).isPositive();
    }

    @Test
    void aVolunteerIsStillOfferedForAGapAndOthersAreNotAffected() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        LocalDate day = LocalDate.of(2027, 1, 20);
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        for (boolean flag : new boolean[] {false, true}) {
            List<String> people = facade.candidates(volunteer(base, List.of(), flag, false), "AN", day.atTime(7, 0),
                    day.atTime(19, 0)).stream().map(app.dispofold.model.Candidate::personId).distinct().toList();
            assertThat(people).as("flag " + flag).contains(VOLUNTEER);
            // one entry for a person, shift and day, also for a shift on request
            List<String> entries = facade.candidates(volunteer(base, List.of(), flag, false), "AN", day.atTime(7, 0),
                    day.atTime(19, 0)).stream().map(k -> k.personId() + k.shiftId() + k.date()).toList();
            assertThat(entries).as("flag " + flag).doesNotHaveDuplicates();
        }
    }

    @Test
    void aShiftOnRequestIsOfferedOnceForAVolunteer() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        PlanningInput input = volunteer(base, List.of(), true, false);
        Dataset d = input.dataset();
        List<app.dispofold.model.Restriction> restrictions = new ArrayList<>(d.restrictions());
        restrictions.add(new app.dispofold.model.Restriction(VOLUNTEER, "AN-T", null, 0,
                app.dispofold.model.RestrictionKind.ON_REQUEST, null, null));
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), restrictions, d.history(), d.periods());
        LocalDate day = LocalDate.of(2027, 1, 20);
        List<String> entries = new TimefoldPlanningFacade()
                .candidates(new PlanningInput(changed, input.period(), input.rules(), input.assignments()), "AN",
                        day.atTime(7, 0), day.atTime(19, 0))
                .stream().map(k -> k.personId() + k.shiftId() + k.date()).toList();
        assertThat(entries).contains(VOLUNTEER + "AN-T" + day).doesNotHaveDuplicates();
    }

    @Test
    void aRestDaySetByHandIsCheckedAgainstTheRealBalanceOfAVolunteer() throws Exception {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Dataset d = volunteer(base, List.of(), true, false).dataset();
        List<Person> people = d.people().stream().map(p -> {
            if (!p.id().equals(VOLUNTEER)) {
                return p;
            }
            ObjectNode node = mapper.valueToTree(p);
            node.put("compRestBalance", 2);
            return mapper.convertValue(node, Person.class);
        }).collect(Collectors.toList());
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), people, d.restrictions(), d.history(), d.periods());
        PlanAnalysis a = new TimefoldPlanningFacade().analyze(new PlanningInput(changed, base.period(), base.rules(),
                List.of(new PlanAssignment(VOLUNTEER, LocalDate.of(2027, 1, 12), null, true, true))));
        assertThat(matches(a, ConstraintCatalog.COMP_REST_BALANCE)).isZero();
    }
}
