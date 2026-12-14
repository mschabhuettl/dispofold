package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Dataset;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.Period;
import app.dispofold.model.PreviousDuty;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.Test;

/**
 * A duty must not reach into a day that is protected as a whole calendar day: an absence of a type that protects the
 * whole day, or a day after the person's exit. January 2027 of the small fixture: AN-N runs 21:30 to 06:30.
 */
class DutyIntoProtectedDayTest {

    private static final YearMonth JANUARY = YearMonth.of(2027, 1);
    private static final String PERSON = "P0002";

    private static LocalDate jan(int day) {
        return JANUARY.atDay(day);
    }

    /**
     * The small fixture with these absences of P0002 (also in the neighbouring months), these cells pinned by
     * planners, these previous duties, P0002 leaving on this day (or null), and the types changed by this function.
     */
    private static PlanningInput input(List<Absence> own, List<PlanAssignment> cells, List<PreviousDuty> previous,
            LocalDate exit, java.util.function.UnaryOperator<AbsenceType> types) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<Absence> inMonth = new ArrayList<>(base.period().absences().stream()
                .filter(a -> !a.personId().equals(PERSON)).toList());
        inMonth.addAll(own.stream().filter(a -> YearMonth.from(a.date()).equals(JANUARY)).toList());
        List<PreviousDuty> before = new ArrayList<>(base.period().previousDuties().stream()
                .filter(p -> !p.personId().equals(PERSON)).toList());
        before.addAll(previous);
        Period p = base.period();
        Period period = new Period(p.month(), inMonth, p.wishes(), p.fixed(), before);
        List<Period> periods = List.of(
                new Period(JANUARY.minusMonths(1), own.stream().filter(a -> a.date().isBefore(jan(1))).toList(),
                        List.of(), List.of(), List.of()),
                new Period(JANUARY.plusMonths(1), own.stream()
                        .filter(a -> a.date().isAfter(JANUARY.atEndOfMonth())).toList(), List.of(), List.of(),
                        List.of()));
        List<Person> people = d.people().stream().map(x -> !x.id().equals(PERSON) || exit == null ? x
                : new Person(x.id(), x.firstName(), x.lastName(), x.shortName(), x.weeklyHours(), x.areaIds(),
                        x.hoursAccount(), x.compRestBalance(), x.familyRules(), x.externalId(), x.entryDate(), exit,
                        x.shiftMix())).toList();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes().stream().map(types).toList(), people, d.restrictions(), d.history(),
                periods);
        List<PlanAssignment> assignments = new ArrayList<>(base.assignments().stream()
                .filter(a -> !a.personId().equals(PERSON)).toList());
        assignments.addAll(cells);
        return new PlanningInput(changed, period, base.rules(), assignments);
    }

    private static PlanningInput input(List<Absence> own, List<PlanAssignment> cells) {
        return input(own, cells, List.of(), null, t -> t);
    }

    private static PlanAssignment night(LocalDate day) {
        return new PlanAssignment(PERSON, day, "AN-N", false, true);
    }

    private static Absence absence(LocalDate day, String type) {
        return new Absence(PERSON, day, type);
    }

    private static AbsenceType wholeDay(AbsenceType t, boolean on) {
        return new AbsenceType(t.code(), t.name(), t.reducesTarget(), t.chargesAccount(), t.compensatoryRest(),
                t.color(), t.credit(), t.sick(), on);
    }

    /** The matches of the rule for the person's duties into a protected day. */
    private static int matches(PlanningInput input) {
        PlanAnalysis a = new TimefoldPlanningFacade().analyze(input);
        return a.constraints().stream().filter(c -> c.id().equals(ConstraintCatalog.DUTY_INTO_PROTECTED_DAY))
                .mapToInt(c -> c.matches()).sum();
    }

    @Test
    void aNightBeforeAVacationDayIsAHardViolation() {
        assertThat(matches(input(List.of(absence(jan(12), "U")), List.of(night(jan(11)))))).isEqualTo(1);
        // a duty that ends before midnight does not reach into the day
        assertThat(matches(input(List.of(absence(jan(12), "U")),
                List.of(new PlanAssignment(PERSON, jan(11), "AN-S", false, true))))).isZero();
    }

    @Test
    void aSickDayDoesNotProtectTheWholeDayUnlessItsTypeSaysSo() {
        assertThat(matches(input(List.of(absence(jan(12), "K")), List.of(night(jan(11)))))).isZero();
        assertThat(matches(input(List.of(absence(jan(12), "K")), List.of(night(jan(11))), List.of(), null,
                t -> t.code().equals("K") ? wholeDay(t, true) : t))).isEqualTo(1);
        assertThat(matches(input(List.of(absence(jan(12), "U")), List.of(night(jan(11))), List.of(), null,
                t -> t.code().equals("U") ? wholeDay(t, false) : t))).isZero();
    }

    @Test
    void byDefaultTypesThatLowerTheTargetProtectTheWholeDayCompensatoryRestToo() {
        // a night before a compensatory rest day does not occur in the practice of the operation: protected, unless
        // the type says otherwise
        assertThat(matches(input(List.of(absence(jan(12), "ER")), List.of(night(jan(11)))))).isEqualTo(1);
        assertThat(matches(input(List.of(absence(jan(12), "ER")), List.of(night(jan(11))), List.of(), null,
                t -> t.code().equals("ER") ? wholeDay(t, false) : t))).isZero();
        // a type that keeps the target (a duty elsewhere, as the import's type for ignored shifts) does not either
        assertThat(matches(input(List.of(absence(jan(12), "U")), List.of(night(jan(11))), List.of(), null,
                t -> t.code().equals("U") ? new AbsenceType(t.code(), t.name(), false, t.chargesAccount(),
                        t.compensatoryRest(), t.color(), t.credit(), t.sick(), null) : t))).isZero();
    }

    @Test
    void aNightBeforeAPlannedCompensatoryRestDayIsAHardViolation() {
        PlanAssignment rest = new PlanAssignment(PERSON, jan(12), null, true, true);
        assertThat(matches(input(List.of(), List.of(night(jan(11)), rest)))).isEqualTo(1);
        assertThat(matches(input(List.of(), List.of(night(jan(10)), rest)))).isZero();
        // unless the type of compensatory rest says that it does not protect the whole day
        assertThat(matches(input(List.of(), List.of(night(jan(11)), rest), List.of(), null,
                t -> t.compensatoryRest() ? wholeDay(t, false) : t))).isZero();
        // a night of the previous month into compensatory rest planned on the first: hit here, where the rest is planned
        assertThat(matches(input(List.of(), List.of(new PlanAssignment(PERSON, jan(1), null, true, true)),
                List.of(new PreviousDuty(PERSON, jan(1).minusDays(1), "AN-N")), null, t -> t))).isEqualTo(1);
    }

    @Test
    void aNightIntoTheDayAfterTheExitIsAHardViolation() {
        assertThat(matches(input(List.of(), List.of(night(jan(11))), List.of(), jan(11), t -> t))).isEqualTo(1);
        assertThat(matches(input(List.of(), List.of(night(jan(11))), List.of(), jan(12), t -> t))).isZero();
    }

    @Test
    void theMonthBoundaryCountsInBothDirections() {
        // a night on the last day of January into a vacation day on the first of February
        assertThat(matches(input(List.of(absence(jan(31).plusDays(1), "U")), List.of(night(jan(31)))))).isEqualTo(1);
        // a night of the previous month into a vacation day on the first of January: hit in the month it is planned
        // in (where it can be changed), not here, where it cannot; the plan state names it
        assertThat(matches(input(List.of(absence(jan(1), "U")), List.of(),
                List.of(new PreviousDuty(PERSON, jan(1).minusDays(1), "AN-N")), null, t -> t))).isZero();
    }

    @Test
    void theSolverDoesNotPlanANightIntoAProtectedDay() throws Exception {
        PlanningInput in = input(List.of(absence(jan(12), "U"), absence(jan(31).plusDays(1), "U")), List.of(),
                List.of(), jan(20), t -> t);
        for (DutyCell c : new RosterBuilder(in).build().getCells()) {
            if (c.isInMonth() && c.getStaff().getId().equals(PERSON)
                    && List.of(jan(11), jan(20), jan(31)).contains(c.getDate())) {
                assertThat(c.getOptions()).as(c.getDate().toString())
                        .noneMatch(o -> o.getId().equals("AN-N") || o.getId().equals("DR-N"));
            }
        }
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, in, new SolveOptions(1, 600, 0, 150_000));
        assertThat(matches(TimefoldPlanningFacadeTest.withAssignments(in, result.assignments()))).isZero();
    }
}
