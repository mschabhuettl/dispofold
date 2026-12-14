package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import app.dispofold.api.TestData;
import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceCredit;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Dataset;
import app.dispofold.model.FreeDayHours;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Holiday;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.PersonStats;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.Rules;
import app.dispofold.planning.PlanningInput;

/** 24 and 31 December as free days of the collective agreement: no target on workdays, hours of duties owed. */
class ChristmasEveNewYearsEveTest {

    /** 24 and 31 December 2064 are Wednesdays, in 2061 Saturdays. */
    static final YearMonth WEEKDAYS = YearMonth.of(2064, 12);
    static final YearMonth SATURDAYS = YearMonth.of(2061, 12);

    /** The test dataset of the month: P0005 has leave on the 24th, P0001 works 20 h a week. */
    private static PlanningInput input(YearMonth month, YearMonth from, List<PlanAssignment> duties) {
        Dataset d = TestData.dataset(month);
        Period p = d.periods().get(0);
        List<Absence> absences = new ArrayList<>(p.absences());
        absences.add(new Absence("P0005", month.atDay(24), "U"));
        List<Person> people = d.people().stream()
                .map(x -> x.id().equals("P0001") ? TestData.with(x, "weeklyHours", 20.0) : x).toList();
        Dataset dataset = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                List.of(new Holiday(month.atDay(8), "Mariä Empfängnis"), new Holiday(month.atDay(25), "Christtag"),
                        new Holiday(month.atDay(26), "Stefanitag")),
                d.absenceTypes(), people, d.restrictions(), d.history(),
                List.of(new Period(month, absences, p.wishes(), p.fixed(), p.previousDuties())));
        return new PlanningInput(dataset, dataset.periods().get(0),
                Rules.defaults().withChristmasEveNewYearsEveFrom(from), duties);
    }

    private static PersonStats person(PlanAnalysis a, String id) {
        return a.people().stream().filter(p -> p.personId().equals(id)).findFirst().orElseThrow();
    }

    private static PlanAnalysis analyze(YearMonth month, YearMonth from, List<PlanAssignment> duties) {
        return new TimefoldPlanningFacade().analyze(input(month, from, duties));
    }

    private static PlanAssignment duty(String person, YearMonth month, int day, String shift) {
        return new PlanAssignment(person, month.atDay(day), shift, false, true);
    }

    @Test
    void onAWorkdayBothDaysHaveNoTargetFromTheMonthOfTheSettingOn() {
        // 20 workdays without the holidays: 160 h; without the 24th and the 31st 144 h
        assertThat(person(analyze(WEEKDAYS, null, List.of()), "P0004").targetHours()).isEqualTo(160);
        assertThat(person(analyze(WEEKDAYS, YearMonth.of(2065, 1), List.of()), "P0004").targetHours())
                .as("the setting starts after the month").isEqualTo(160);
        assertThat(person(analyze(WEEKDAYS, WEEKDAYS, List.of()), "P0004").targetHours()).isEqualTo(144);
        assertThat(person(analyze(WEEKDAYS, YearMonth.of(2060, 1), List.of()), "P0004").targetHours()).isEqualTo(144);
        assertThat(person(analyze(WEEKDAYS, WEEKDAYS, List.of()), "P0001").targetHours()).as("20 h a week")
                .isEqualTo(72);
    }

    @Test
    void leaveOnAFreeDayIsCreditedWithNothingAsOnAHoliday() {
        PersonStats off = person(analyze(WEEKDAYS, null, List.of()), "P0005");
        PersonStats on = person(analyze(WEEKDAYS, WEEKDAYS, List.of()), "P0005");
        assertThat(off.creditedHours()).isEqualTo(8);
        assertThat(on.creditedHours()).isZero();
        // the 24th counts for neither, the free 31st lowers the target
        assertThat(on.accountAfter()).isEqualTo(off.accountAfter() + 8);
    }

    @Test
    void onASaturdayTheTargetStays() {
        assertThat(person(analyze(SATURDAYS, SATURDAYS, List.of()), "P0004").targetHours())
                .isEqualTo(person(analyze(SATURDAYS, null, List.of()), "P0004").targetHours());
    }

    @Test
    void theHoursOfDutiesWithinBothCalendarDaysAreOwed() {
        for (YearMonth month : List.of(WEEKDAYS, SATURDAYS)) {
            List<PlanAssignment> duties = List.of(
                    duty("P0002", month, 23, "DR-N"), // 7 h into the 24th
                    duty("P0004", month, 24, "DR-T"), // 12 h
                    duty("P0006", month, 24, "DR-N"), // 5 h to midnight, the rest into the 25th (a holiday)
                    duty("P0004", month, 30, "DR-N"), // 7 h into the 31st
                    duty("P0002", month, 31, "AN-T"), // 12 h
                    duty("P0006", month, 31, "DR-N"), // 5 h to midnight, the rest into the next year
                    duty("P0001", month, 24, "AN-T"), // 12 h at 20 h a week: no cap
                    duty("P0003", month, 10, "AN-T"));
            PlanAnalysis on = analyze(month, month, duties);
            assertThat(person(on, "P0002").freeDayHoursEarned()).as("%s", month).isEqualTo(19);
            assertThat(person(on, "P0004").freeDayHoursEarned()).as("%s", month).isEqualTo(19);
            assertThat(person(on, "P0006").freeDayHoursEarned()).as("%s", month).isEqualTo(10);
            assertThat(person(on, "P0001").freeDayHoursEarned()).as("%s", month).isEqualTo(12);
            assertThat(person(on, "P0003").freeDayHoursEarned()).as("%s", month).isZero();
            // no holiday: neither a holiday duty nor a compensatory rest day
            assertThat(person(on, "P0004").holidays()).isZero();
            assertThat(person(on, "P0004").compRestEarned()).isZero();
            PlanAnalysis off = analyze(month, null, duties);
            assertThat(off.people()).allSatisfy(p -> assertThat(p.freeDayHoursEarned()).isNull());
            assertThat(analyze(month, month.plusMonths(1), duties).people())
                    .allSatisfy(p -> assertThat(p.freeDayHoursEarned()).isNull());
        }
    }

    @Test
    void afterTheDecemberEachDayIsOpenWithItsHours() {
        List<PlanAssignment> duties = List.of(duty("P0004", WEEKDAYS, 24, "DR-T"), duty("P0004", WEEKDAYS, 30, "DR-N"),
                duty("P0006", WEEKDAYS, 31, "DR-N"));
        PlanAnalysis on = analyze(WEEKDAYS, WEEKDAYS, duties);
        assertThat(person(on, "P0004").freeDaysOpenAfter()).containsExactly(
                new FreeDayHours(WEEKDAYS.atDay(24), 12), new FreeDayHours(WEEKDAYS.atDay(31), 7));
        assertThat(person(on, "P0006").freeDaysOpenAfter()).containsExactly(new FreeDayHours(WEEKDAYS.atDay(31), 5));
        assertThat(person(on, "P0003").freeDaysOpenAfter()).isEmpty();
        assertThat(analyze(WEEKDAYS, null, duties).people())
                .allSatisfy(p -> assertThat(p.freeDaysOpenAfter()).isNull());
    }

    /** January 2065 with a type that takes an open day off ("EZ") and the open days after December as history. */
    private static PlanAnalysis january(List<Absence> taken, List<HistoryEntry> history) {
        YearMonth month = WEEKDAYS.plusMonths(1);
        Dataset d = TestData.dataset(month);
        Period p = d.periods().get(0);
        List<AbsenceType> types = new ArrayList<>(d.absenceTypes());
        types.add(new AbsenceType("EZ", "Ersatztag 24./31.12.", true, false, false, "#C9B3E6",
                AbsenceCredit.FREE_DAY_HOURS));
        Dataset dataset = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), types, d.people(), d.restrictions(), history,
                List.of(new Period(month, taken, p.wishes(), p.fixed(), p.previousDuties())));
        return new TimefoldPlanningFacade().analyze(
                new PlanningInput(dataset, dataset.periods().get(0), Rules.defaults(), List.of()));
    }

    private static HistoryEntry december(String person, List<FreeDayHours> open) {
        return new HistoryEntry(person, WEEKDAYS.toString(), HistoryEntry.PLAN, 0, 0, 0, 0, 0, 0, 0, 0.0, 0, 0, 0,
                40.0, open);
    }

    @Test
    void aDayOffTakesTheOldestOpenDayInItsHoursAndWithoutOneCreditsNothing() {
        YearMonth month = WEEKDAYS.plusMonths(1);
        LocalDate oldest = LocalDate.of(2063, 12, 31);
        PlanAnalysis a = january(
                List.of(new Absence("P0004", month.atDay(7), "EZ"), new Absence("P0004", month.atDay(9), "EZ"),
                        new Absence("P0002", month.atDay(8), "EZ")),
                List.of(december("P0004", List.of(new FreeDayHours(WEEKDAYS.atDay(24), 12),
                        new FreeDayHours(oldest, 3), new FreeDayHours(WEEKDAYS.atDay(31), 7))),
                        december("P0006", List.of(new FreeDayHours(WEEKDAYS.atDay(24), 5)))));
        assertThat(person(a, "P0004").creditedHours()).as("3 h from 2063, then 12 h").isEqualTo(15);
        assertThat(person(a, "P0004").freeDaysOpenAfter()).containsExactly(new FreeDayHours(WEEKDAYS.atDay(31), 7));
        assertThat(person(a, "P0004").freeDaysWithoutHours()).isNull();
        assertThat(person(a, "P0006").freeDaysOpenAfter()).as("nothing taken: still open")
                .containsExactly(new FreeDayHours(WEEKDAYS.atDay(24), 5));
        assertThat(person(a, "P0002").creditedHours()).isZero();
        assertThat(person(a, "P0002").freeDaysWithoutHours()).isEqualTo(1);
        assertThat(person(a, "P0002").freeDaysOpenAfter()).isEmpty();
        assertThat(person(a, "P0003").freeDaysOpenAfter()).as("none open, none taken").isNull();
        assertThat(a.hardViolations()).isZero();
    }

    @Test
    void aDayOffInTheDecemberItselfTakesOnlyWhatWasOpenBefore() {
        // the hours of this December depend on its plan, as compensatory rest earned in a month: open from January
        PlanningInput base = input(WEEKDAYS, WEEKDAYS, List.of(duty("P0004", WEEKDAYS, 24, "DR-T")));
        Dataset d = base.dataset();
        List<AbsenceType> types = new ArrayList<>(d.absenceTypes());
        types.add(new AbsenceType("EZ", "Ersatztag 24./31.12.", true, false, false, "#C9B3E6",
                AbsenceCredit.FREE_DAY_HOURS));
        Period p = d.periods().get(0);
        List<Absence> absences = new ArrayList<>(p.absences());
        absences.add(new Absence("P0004", WEEKDAYS.atDay(29), "EZ"));
        Period period = new Period(WEEKDAYS, absences, p.wishes(), p.fixed(), p.previousDuties());
        Dataset dataset = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), types, d.people(), d.restrictions(), d.history(), List.of(period));
        PersonStats s = person(new TimefoldPlanningFacade().analyze(
                new PlanningInput(dataset, period, base.rules(), base.assignments())), "P0004");
        assertThat(s.creditedHours()).isZero();
        // told apart from a day off with nothing open: earned in the same month, to be entered from the next
        assertThat(s.freeDaysWithoutHours()).isNull();
        assertThat(s.freeDaysEarnedInMonth()).isEqualTo(1);
        assertThat(s.freeDaysOpenAfter()).containsExactly(new FreeDayHours(WEEKDAYS.atDay(24), 12));
    }

    @Test
    void withTheSettingOnAFreeDayBetweenTwoDaysOfLeaveIsKeptFreeAsAHoliday() {
        // leave on Tuesday the 23rd and Monday the 29th (25 and 26 are holidays, then the weekend)
        for (YearMonth from : java.util.Arrays.asList(null, WEEKDAYS)) {
            PlanningInput base = input(WEEKDAYS, from, List.of());
            Dataset d = base.dataset();
            Period p = d.periods().get(0);
            List<Absence> absences = new ArrayList<>(p.absences());
            absences.add(new Absence("P0003", WEEKDAYS.atDay(23), "U"));
            absences.add(new Absence("P0003", WEEKDAYS.atDay(29), "U"));
            Period period = new Period(WEEKDAYS, absences, p.wishes(), p.fixed(), p.previousDuties());
            Dataset dataset = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                    d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(), List.of(period));
            Roster roster = new RosterBuilder(new PlanningInput(dataset, period, base.rules(), List.of())).build();
            DutyCell christmasEve = roster.getCells().stream().filter(c -> c.getStaff().getId().equals("P0003")
                    && c.getDate().equals(WEEKDAYS.atDay(24))).findFirst().orElseThrow();
            assertThat(christmasEve.isInsideAbsence()).as("setting %s", from).isEqualTo(from != null);
        }
    }
}
