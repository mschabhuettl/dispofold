package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import app.dispofold.model.Absence;
import app.dispofold.model.Dataset;
import app.dispofold.model.FixedAssignment;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.Period;
import app.dispofold.planning.PlanningInput;

import org.junit.jupiter.api.Test;

/** Counts of a month's plan against rules and rule candidates, without names. January 2027, small fixture. */
class RuleCountsTest {

    private static final YearMonth JANUARY = YearMonth.of(2027, 1);
    private static final String PERSON = "P0002";

    private static LocalDate jan(int day) {
        return JANUARY.atDay(day);
    }

    /** Only these cells of P0002 in the plan, these absences and fixed duties of P0002, leaving on this day. */
    private static PlanningInput input(List<PlanAssignment> cells, List<Absence> absences, List<FixedAssignment> fixed,
            LocalDate exit) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<Absence> all = new ArrayList<>(base.period().absences().stream()
                .filter(a -> !a.personId().equals(PERSON)).toList());
        all.addAll(absences);
        Period p = base.period();
        List<Person> people = d.people().stream().map(x -> !x.id().equals(PERSON) || exit == null ? x
                : new Person(x.id(), x.firstName(), x.lastName(), x.shortName(), x.weeklyHours(), x.areaIds(),
                        x.hoursAccount(), x.compRestBalance(), x.familyRules(), x.externalId(), x.entryDate(), exit,
                        x.shiftMix())).toList();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), people, d.restrictions(), d.history(), List.of());
        return new PlanningInput(changed, new Period(p.month(), all, p.wishes(), fixed, List.of()), base.rules(),
                cells);
    }

    private static PlanAssignment cell(int day, String shift) {
        return new PlanAssignment(PERSON, jan(day), shift, false, false);
    }

    @Test
    void anEmptyPlanCountsNothing() {
        RuleCounts.MonthCounts c = RuleCounts.count(input(List.of(), List.of(), List.of(), null));
        assertThat(c.month()).isEqualTo(JANUARY);
        assertThat(List.of(c.intoProtectedAbsence(), c.intoOtherAbsence(), c.intoExit(), c.againstFixedDuty(),
                c.weeksWithoutFreeDay(), c.over24Hours())).containsOnly(0);
    }

    @Test
    void dutiesIntoAbsencesAndAfterTheExitCount() {
        RuleCounts.MonthCounts c = RuleCounts.count(input(List.of(cell(11, "AN-N"), cell(13, "AN-N"), cell(20, "AN-N")),
                List.of(new Absence(PERSON, jan(12), "U"), new Absence(PERSON, jan(14), "K")), List.of(), jan(20)));
        assertThat(c.intoProtectedAbsence()).isEqualTo(1);
        assertThat(c.intoOtherAbsence()).isEqualTo(1);
        assertThat(c.intoExit()).isEqualTo(1);
    }

    @Test
    void aStoredCellUnderAnotherFixedDutyCounts() {
        RuleCounts.MonthCounts c = RuleCounts.count(input(List.of(cell(5, "AN-T"), cell(6, "AN-T")), List.of(),
                List.of(new FixedAssignment(PERSON, jan(5), "AN-F"), new FixedAssignment(PERSON, jan(6), "AN-T")),
                null));
        assertThat(c.againstFixedDuty()).isEqualTo(1);
        // a free cell, not pinned, on a day with a fixed duty contradicts it too
        assertThat(RuleCounts.count(input(List.of(cell(7, null)), List.of(),
                List.of(new FixedAssignment(PERSON, jan(7), "AN-T")), null)).againstFixedDuty()).isEqualTo(1);
    }

    /** The input with the weekly rest of 36 h (the default before 0.57), which the nights of the fixture leave. */
    private static PlanningInput restOf36(PlanningInput in) {
        return new PlanningInput(in.dataset(), in.period(), in.rules().withMinWeeklyRestHours(36), in.assignments());
    }

    @Test
    void aWeekWithEnoughRestButNoFreeCalendarDayCounts() {
        // Monday 4 to Sunday 10: nights on Monday, Wednesday, Friday, Sunday touch every day; Tuesday 06:30 to
        // Wednesday 21:30 is 39 hours of rest
        RuleCounts.MonthCounts c = RuleCounts.count(restOf36(input(List.of(cell(4, "AN-N"), cell(6, "AN-N"),
                cell(8, "AN-N"), cell(10, "AN-N")), List.of(), List.of(), null)));
        assertThat(c.weeksWithoutFreeDay()).isEqualTo(1);
        // with Thursday free of duty the week has a free calendar day
        assertThat(RuleCounts.count(restOf36(input(List.of(cell(4, "AN-N"), cell(6, "AN-T"), cell(8, "AN-N"),
                cell(10, "AN-N")), List.of(), List.of(), null))).weeksWithoutFreeDay()).isZero();
        // with the weekly rest of 42 h the 39 hours are not enough: the week counts as a weekly rest violation instead
        assertThat(RuleCounts.count(input(List.of(cell(4, "AN-N"), cell(6, "AN-N"), cell(8, "AN-N"),
                cell(10, "AN-N")), List.of(), List.of(), null)).weeksWithoutFreeDay()).isZero();
    }

    @Test
    void aNightOfThePreviousMonthCountsForTheFirstWeek() {
        // February 2027 begins on a Monday: the night of Sunday 31 January reaches into Monday 1, the nights on
        // Tuesday, Thursday and Saturday touch the other days; Monday 06:30 to Tuesday 21:30 is 39 hours of rest
        YearMonth february = YearMonth.of(2027, 2);
        PlanningInput january = input(List.of(), List.of(), List.of(), null);
        PlanningInput in = new PlanningInput(january.dataset(), new Period(february, List.of(), List.of(), List.of(),
                List.of(new app.dispofold.model.PreviousDuty(PERSON, jan(31), "AN-N"))), january.rules(),
                List.of(2, 4, 6).stream().map(d -> new PlanAssignment(PERSON, february.atDay(d), "AN-N", false, false))
                        .toList());
        assertThat(RuleCounts.count(restOf36(in)).weeksWithoutFreeDay()).isEqualTo(1);
    }

    @Test
    void aNightOfThePreviousMonthIntoAProtectedFirstDayCountsOnItsOwn() {
        PlanningInput january = input(List.of(), List.of(new Absence(PERSON, jan(1), "U")), List.of(), null);
        Period p = january.period();
        PlanningInput in = new PlanningInput(january.dataset(), new Period(p.month(), p.absences(), p.wishes(),
                p.fixed(), List.of(new app.dispofold.model.PreviousDuty(PERSON, jan(1).minusDays(1), "AN-N"))),
                january.rules(), List.of());
        RuleCounts.MonthCounts c = RuleCounts.count(in);
        assertThat(c.previousIntoProtectedDay()).isEqualTo(1);
        assertThat(c.intoProtectedAbsence()).isZero();
        assertThat(RuleCounts.previousIntoProtectedDay(in))
                .containsExactly(new app.dispofold.model.PreviousDuty(PERSON, jan(1).minusDays(1), "AN-N"));
    }

    @Test
    void moreThanTheLongestDutyInside24HoursCounts() {
        // 07:00 to 19:00 on Monday and 06:30 on Tuesday: 12.5 hours from Monday 07:00 to Tuesday 07:00
        assertThat(RuleCounts.count(input(List.of(cell(18, "AN-T"), cell(19, "AN-F")), List.of(), List.of(), null))
                .over24Hours()).isEqualTo(1);
        assertThat(RuleCounts.count(input(List.of(cell(18, "AN-T"), cell(19, "AN-T")), List.of(), List.of(), null))
                .over24Hours()).isZero();
    }
}
