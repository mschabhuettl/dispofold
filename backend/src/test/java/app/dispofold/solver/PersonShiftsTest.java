package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.dispofold.model.AbsenceType;
import app.dispofold.model.ConstraintHit;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.DutyHistory;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.Person;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.Test;

/** The rules personShifts and personLengths: duties of a length and on shifts the person worked in the history. */
class PersonShiftsTest {

    /** The call takers who worked only the 10-hour shift AN-Z in the history (the others only AN-T). */
    private static final Set<String> TEN = Set.of("P0001", "P0003", "P0005", "P0007", "P0010", "P0014", "P0017",
            "P0019");

    /**
     * The small dataset with the call takers' day covered by one 12-hour duty 07:00-19:00 (AN-T) and one 10-hour duty
     * 07:00-17:00 (AN-Z) on every day, exactly the minimum, and nothing else in the area; each call taker worked one of
     * the two in the history (or, without histories, nobody has one).
     */
    static PlanningInput input(boolean histories) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<ShiftType> shifts = new ArrayList<>(d.shifts().stream()
                .filter(s -> !s.areaId().equals("AN")).toList());
        // both with a share in the history, as an import writes it (a shift without one is new to everybody)
        shifts.add(d.shifts().stream().filter(s -> s.id().equals("AN-T")).findFirst().orElseThrow().withUsage(0.5));
        shifts.add(new ShiftType("AN-Z", "AN", "A8", "Annahme 10 h", LocalTime.of(7, 0), LocalTime.of(17, 0),
                ShiftCategory.DAY, null, false, 0.5));
        List<String> all = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "HOL");
        List<DemandRule> demand = new ArrayList<>(d.demand().stream().filter(r -> !r.areaId().equals("AN")).toList());
        demand.add(new DemandRule("AN", all, null, LocalTime.of(7, 0), LocalTime.of(17, 0), 2, 2));
        demand.add(new DemandRule("AN", all, null, LocalTime.of(17, 0), LocalTime.of(19, 0), 1, 1));
        List<Person> people = d.people().stream().map(p -> !histories || !p.areaIds().contains("AN") ? p
                : p.withDutyHistory(TEN.contains(p.id())
                        ? new DutyHistory(Map.of("AN-Z", 30), Map.of("10", 30))
                        : new DutyHistory(Map.of("AN-T", 30), Map.of("12", 30)))).toList();
        Set<String> ids = new java.util.HashSet<>(shifts.stream().map(ShiftType::id).toList());
        // compensatory rest does not protect the whole day, as in the input this test was tuned on (before 0.57.0)
        List<AbsenceType> types = d.absenceTypes().stream().map(t -> !t.compensatoryRest() ? t
                : new AbsenceType(t.code(), t.name(), t.reducesTarget(), t.chargesAccount(), true, t.color(),
                        t.credit(), t.sick(), false)).toList();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), shifts, demand, d.holidays(),
                types, people, d.restrictions().stream()
                        .filter(x -> x.shiftId() == null || ids.contains(x.shiftId())).toList(),
                d.history(), d.periods());
        return new PlanningInput(changed, new app.dispofold.model.Period(base.period().month(),
                base.period().absences(), List.of(), List.of(), base.period().previousDuties().stream()
                        .filter(p -> ids.contains(p.shiftId())).toList()),
                // the weekly rest of 36 h, as the input this test was tuned on (before 0.57.0)
                base.rules().withWeights(Map.of()).withMinWeeklyRestHours(36), List.of());
    }

    /** Duties of the people with 10-hour histories on AN-T and on AN-Z in a solved month. */
    static Map<String, Long> duties(PlanningInput input) throws Exception {
        return duties(input, TEN);
    }

    /** The people with 10-hour histories who have an absence in the month, or who have none. */
    static Set<String> ten(PlanningInput input, boolean absent) {
        Set<String> withAbsence = new java.util.HashSet<>();
        input.period().absences().forEach(a -> withAbsence.add(a.personId()));
        return TEN.stream().filter(id -> withAbsence.contains(id) == absent)
                .collect(java.util.stream.Collectors.toSet());
    }

    /** Duties of the given people with 10-hour histories on AN-T and on AN-Z in a solved month. */
    static Map<String, Long> duties(PlanningInput input, Set<String> who) throws Exception {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 600, 0, 100_000));
        PlanAnalysis analysis = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(input,
                result.assignments()));
        assertThat(analysis.hardViolations()).isZero();
        assertThat(analysis.gaps()).isEmpty();
        Map<String, Long> count = new HashMap<>();
        result.assignments().stream().filter(a -> who.contains(a.personId()) && a.shiftId() != null
                && a.shiftId().startsWith("AN-")).forEach(a -> count.merge(a.shiftId(), 1L, Long::sum));
        return count;
    }

    @Test
    void aPersonWithTenHourDutiesGetsTheTenHourShift() throws Exception {
        Map<String, Long> without = duties(input(false));
        Map<String, Long> with = duties(input(true));
        long longWithout = without.getOrDefault("AN-T", 0L);
        long longWith = with.getOrDefault("AN-T", 0L);
        // without histories the 12-hour duties go to anyone (about half); with them the people who worked 10 hours keep
        // to 10 hours, but for days when too few of the others are there (absences, rest, hours)
        assertThat(longWithout).isPositive();
        assertThat(longWith).as("12 h duties of 10 h people with histories %s, without %s", with, without)
                .isLessThanOrEqualTo(6);
        assertThat(2 * longWith).isLessThan(longWithout);
        assertThat(with.getOrDefault("AN-Z", 0L)).isPositive();
    }

    @Test
    void aPersonWithAFewTenHourDutiesGetsTheTenHourShiftToo() throws Exception {
        // three duties of 10 hours in the history, fewer than the minimum: the 12-hour shift is still longer than
        // every duty the person had; counted for the people without absences (before them see the next test)
        Set<String> present = ten(input(false), false);
        Map<String, Long> without = duties(input(false), present);
        Map<String, Long> thin = duties(thin(input(true), 10), present);
        long longWithout = without.getOrDefault("AN-T", 0L);
        long longThin = thin.getOrDefault("AN-T", 0L);
        assertThat(longThin).as("12 h duties of 10 h people with short histories %s, without %s", thin, without)
                .isLessThanOrEqualTo(6);
        assertThat(2 * longThin).isLessThan(longWithout);
    }

    @Test
    void aPersonWithAFewTenHourDutiesAndAbsencesGetsFewTwelveHourDuties() throws Exception {
        // no duty runs into a vacation day: the nights before the absences of the people of both areas go to others,
        // which leaves fewer people for the 12-hour day; 2 is the value measured with that rule (0 without it)
        Set<String> absent = ten(input(false), true);
        assertThat(absent).isNotEmpty();
        Map<String, Long> thin = duties(thin(input(true), 10), absent);
        assertThat(thin.getOrDefault("AN-T", 0L)).as("12 h duties of absent 10 h people with short histories %s", thin)
                .isLessThanOrEqualTo(2);
    }

    @Test
    void withHistoriesTheSameSeedGivesTheSamePlanWithoutScoreCorruption() throws Exception {
        PlanningInput input = input(true);
        SolveOptions options = new SolveOptions(7, 600, 0, 3_000);
        SolveProgress first = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input, options);
        SolveProgress second = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input, options);
        assertThat(second.score()).isEqualTo(first.score());
        assertThat(second.assignments()).isEqualTo(first.assignments());
        SolveProgress asserted = TimefoldPlanningFacadeTest.solve(
                new TimefoldPlanningFacade(ai.timefold.solver.core.config.solver.EnvironmentMode.FULL_ASSERT), input,
                new SolveOptions(7, 600, 0, 1_000));
        assertThat(asserted.finished()).isTrue();
    }

    @Test
    void theUnusualShiftsComeFromATellingHistoryAndAWeight() {
        PlanningInput input = input(true);
        Roster roster = new RosterBuilder(input, true).build();
        Staff ten = roster.getStaff().stream().filter(s -> s.getId().equals("P0001")).findFirst().orElseThrow();
        assertThat(ten.getUnusualLengths()).contains("AN-T").doesNotContain("AN-Z");
        assertThat(ten.getUnusualShifts()).contains("AN-T").doesNotContain("AN-Z");
        // a person outside the call takers has no history: nothing unusual
        Staff none = roster.getStaff().stream().filter(s -> s.getId().equals("P0008")).findFirst().orElseThrow();
        assertThat(none.getUnusualShifts()).isEmpty();
        assertThat(none.getUnusualLengths()).isEmpty();
        // weight 0: the rule is off and nothing is unusual
        PlanningInput off = new PlanningInput(input.dataset(), input.period(), input.rules().withWeights(
                Map.of(ConstraintCatalog.PERSON_SHIFTS, 0L, ConstraintCatalog.PERSON_LENGTHS, 0L)), List.of());
        Staff offTen = new RosterBuilder(off, true).build().getStaff().stream()
                .filter(s -> s.getId().equals("P0001")).findFirst().orElseThrow();
        assertThat(offTen.getUnusualShifts()).isEmpty();
        assertThat(offTen.getUnusualLengths()).isEmpty();
        // a shift without a share in the history (made by hand after the import) is not unusual for the person
        Dataset d0 = input.dataset();
        Dataset noShare = new Dataset(d0.format(), d0.version(), d0.source(), d0.areas(), d0.shifts().stream()
                .map(s -> s.withUsage(null)).toList(), d0.demand(), d0.holidays(), d0.absenceTypes(), d0.people(),
                d0.restrictions(), d0.history(), d0.periods());
        Staff handTen = new RosterBuilder(new PlanningInput(noShare, input.period(), input.rules(), List.of()), true)
                .build().getStaff().stream().filter(s -> s.getId().equals("P0001")).findFirst().orElseThrow();
        assertThat(handTen.getUnusualShifts()).isEmpty();
        assertThat(handTen.getUnusualLengths()).contains("AN-T");
        // fewer than the minimum of duties: no unusual shifts, only the lengths above the longest worked
        Staff thinTen = new RosterBuilder(thin(input, 10), true).build().getStaff().stream()
                .filter(s -> s.getId().equals("P0001")).findFirst().orElseThrow();
        assertThat(thinTen.getUnusualShifts()).isEmpty();
        assertThat(thinTen.getUnusualLengths()).containsExactly("AN-T");
        Staff thinTwelve = new RosterBuilder(thin(input, 12), true).build().getStaff().stream()
                .filter(s -> s.getId().equals("P0001")).findFirst().orElseThrow();
        assertThat(thinTwelve.getUnusualShifts()).isEmpty();
        assertThat(thinTwelve.getUnusualLengths()).isEmpty();
    }

    @Test
    void onlyTheRecentMonthsMakeAHabit() {
        // P0001 worked 30 duties of 10 hours on AN-Z in the last three months and ten of 12 hours on AN-T eight
        // months before the planning month (2027-01)
        DutyHistory months = new DutyHistory(Map.of("AN-Z", 30, "AN-T", 10), Map.of("10", 30, "12", 10), Map.of(
                "2026-05", new DutyHistory(Map.of("AN-T", 10), Map.of("12", 10)),
                "2026-10", new DutyHistory(Map.of("AN-Z", 10), Map.of("10", 10)),
                "2026-11", new DutyHistory(Map.of("AN-Z", 10), Map.of("10", 10)),
                "2026-12", new DutyHistory(Map.of("AN-Z", 10), Map.of("10", 10))));
        PlanningInput input = withHistory(input(true), "P0001", months);
        // the default of four months: the 12-hour duties are too long ago, AN-T is unusual by shift and by length
        assertThat(input.rules().habitMonths()).isNull();
        Staff recent = staff(input, "P0001");
        assertThat(recent.getUnusualShifts()).contains("AN-T").doesNotContain("AN-Z");
        assertThat(recent.getUnusualLengths()).contains("AN-T").doesNotContain("AN-Z");
        // twelve months: they count, AN-T is usual
        PlanningInput year = new PlanningInput(input.dataset(), input.period(), input.rules().withHabitMonths(12),
                List.of());
        Staff all = staff(year, "P0001");
        assertThat(all.getUnusualShifts()).doesNotContain("AN-T", "AN-Z");
        assertThat(all.getUnusualLengths()).doesNotContain("AN-T", "AN-Z");
        // the same counts without months (data written before them): all months count, with any window
        PlanningInput old = withHistory(input, "P0001", new DutyHistory(months.shifts(), months.hours()));
        Staff oldRecent = staff(old, "P0001");
        assertThat(oldRecent.getUnusualShifts()).isEqualTo(all.getUnusualShifts());
        assertThat(oldRecent.getUnusualLengths()).isEqualTo(all.getUnusualLengths());
        // one month only: the ten duties of December, still enough to tell
        Staff december = staff(new PlanningInput(input.dataset(), input.period(), input.rules().withHabitMonths(1),
                List.of()), "P0001");
        assertThat(december.getUnusualLengths()).contains("AN-T");
        // a whole history of ten duties or more with fewer than ten in the recent months (part time, back from an
        // absence): the usual rules with the shifts and lengths of the recent months
        PlanningInput few = withHistory(input, "P0001", new DutyHistory(Map.of("AN-Z", 3, "AN-T", 30),
                Map.of("10", 3, "12", 30), Map.of("2026-04", new DutyHistory(Map.of("AN-T", 30), Map.of("12", 30)),
                        "2026-12", new DutyHistory(Map.of("AN-Z", 3), Map.of("10", 3)))));
        Staff partTime = staff(few, "P0001");
        assertThat(partTime.getUnusualShifts()).contains("AN-T").doesNotContain("AN-Z");
        assertThat(partTime.getUnusualLengths()).contains("AN-T").doesNotContain("AN-Z");
        // fewer than ten duties in the whole history: only lengths above the longest of it, even if all are recent
        PlanningInput entry = withHistory(input, "P0001", new DutyHistory(Map.of("AN-Z", 3), Map.of("10", 3),
                Map.of("2026-12", new DutyHistory(Map.of("AN-Z", 3), Map.of("10", 3)))));
        Staff thin = staff(entry, "P0001");
        assertThat(thin.getUnusualShifts()).isEmpty();
        assertThat(thin.getUnusualLengths()).containsExactly("AN-T");
        // the same short history with its duties long ago: the same, its longest still counts
        PlanningInput entryOld = withHistory(input, "P0001", new DutyHistory(Map.of("AN-T", 3), Map.of("12", 3),
                Map.of("2026-03", new DutyHistory(Map.of("AN-T", 3), Map.of("12", 3)))));
        Staff thinOld = staff(entryOld, "P0001");
        assertThat(thinOld.getUnusualShifts()).isEmpty();
        assertThat(thinOld.getUnusualLengths()).isEmpty();
        // no duty in the recent months (back from a long absence): the whole history counts
        PlanningInput back = withHistory(input, "P0001", new DutyHistory(Map.of("AN-Z", 30), Map.of("10", 30),
                Map.of("2026-03", new DutyHistory(Map.of("AN-Z", 30), Map.of("10", 30)))));
        Staff returned = staff(back, "P0001");
        assertThat(returned.getUnusualShifts()).contains("AN-T").doesNotContain("AN-Z");
        assertThat(returned.getUnusualLengths()).contains("AN-T").doesNotContain("AN-Z");
    }

    @Test
    void aSingleDutyOfAnotherLengthDoesNotMakeAHabit() {
        // P0001 worked 30 duties of 10 hours on AN-Z and two of 12 hours on AN-T (substitutions) in the recent
        // months: 6 % of the duties, below the default share of 25 %, so the 12-hour length stays unusual (the shift
        // AN-T itself was worked and is not unusual by shift)
        DutyHistory tenWithTwelves = new DutyHistory(Map.of("AN-Z", 30, "AN-T", 2), Map.of("10", 30, "12", 2),
                Map.of("2026-12", new DutyHistory(Map.of("AN-Z", 30, "AN-T", 2), Map.of("10", 30, "12", 2))));
        Staff ten = staff(withHistory(input(true), "P0001", tenWithTwelves), "P0001");
        assertThat(ten.getUnusualLengths()).contains("AN-T").doesNotContain("AN-Z");
        assertThat(ten.getUnusualShifts()).doesNotContain("AN-T", "AN-Z");
        // the other way round: 30 duties of 12 hours and two of 10 hours, the 10-hour length stays unusual
        DutyHistory twelveWithTens = new DutyHistory(Map.of("AN-T", 30, "AN-Z", 2), Map.of("12", 30, "10", 2),
                Map.of("2026-12", new DutyHistory(Map.of("AN-T", 30, "AN-Z", 2), Map.of("12", 30, "10", 2))));
        Staff twelve = staff(withHistory(input(true), "P0001", twelveWithTens), "P0001");
        assertThat(twelve.getUnusualLengths()).contains("AN-Z").doesNotContain("AN-T");
        // a quarter of the duties is enough: 30 of 10 hours and 10 of 12 hours make both lengths usual
        DutyHistory mixed = new DutyHistory(Map.of("AN-Z", 30, "AN-T", 10), Map.of("10", 30, "12", 10),
                Map.of("2026-12", new DutyHistory(Map.of("AN-Z", 30, "AN-T", 10), Map.of("10", 30, "12", 10))));
        assertThat(staff(withHistory(input(true), "P0001", mixed), "P0001").getUnusualLengths()).isEmpty();
        // a whole history below the minimum of duties is too short for a share: one 12-hour duty among eight of
        // 10 hours (11 %) still makes 12 hours the longest worked, nothing is unusual
        DutyHistory entry = new DutyHistory(Map.of("AN-Z", 8, "AN-T", 1), Map.of("10", 8, "12", 1),
                Map.of("2026-12", new DutyHistory(Map.of("AN-Z", 8, "AN-T", 1), Map.of("10", 8, "12", 1))));
        assertThat(staff(withHistory(input(true), "P0001", entry), "P0001").getUnusualLengths()).isEmpty();
        // the share counts the recent months only: 30 duties of 12 hours long ago do not make 12 hours usual
        DutyHistory oldTwelves = new DutyHistory(Map.of("AN-Z", 30, "AN-T", 32), Map.of("10", 30, "12", 32),
                Map.of("2026-03", new DutyHistory(Map.of("AN-T", 30), Map.of("12", 30)),
                        "2026-12", new DutyHistory(Map.of("AN-Z", 30, "AN-T", 2), Map.of("10", 30, "12", 2))));
        assertThat(staff(withHistory(input(true), "P0001", oldTwelves), "P0001").getUnusualLengths()).contains("AN-T")
                .doesNotContain("AN-Z");
        // a share of 0: one duty makes a length usual, as before 0.59.0
        PlanningInput anyDuty = withHistory(input(true), "P0001", tenWithTwelves);
        anyDuty = new PlanningInput(anyDuty.dataset(), anyDuty.period(), anyDuty.rules().withUsualLengthPercent(0),
                List.of());
        assertThat(staff(anyDuty, "P0001").getUnusualLengths()).doesNotContain("AN-T", "AN-Z");
    }

    @Test
    void aLengthTheRecentMonthsHadRarelyCostsHalfALengthTheyDidNotHave() {
        // P0001 on the 12-hour AN-T: with only 10-hour duties in the recent months the length is new (twice the
        // weight); with two 12-hour duties among 30 of 10 hours, under the share, it is rare (once the weight)
        assertThat(lengthCost(input(true))).isEqualTo(2);
        DutyHistory tenWithTwelves = new DutyHistory(Map.of("AN-Z", 30, "AN-T", 2), Map.of("10", 30, "12", 2),
                Map.of("2026-12", new DutyHistory(Map.of("AN-Z", 30, "AN-T", 2), Map.of("10", 30, "12", 2))));
        PlanningInput rare = withHistory(input(true), "P0001", tenWithTwelves);
        assertThat(lengthCost(rare)).isEqualTo(1);
        // the hit says which of the two it is
        List<ConstraintHit> hits = new TimefoldPlanningFacade().explain(TimefoldPlanningFacadeTest.withAssignments(
                rare, List.of(onTwelve())), "P0001").hits().stream()
                .filter(h -> h.constraintId().equals(ConstraintCatalog.PERSON_LENGTHS)).toList();
        assertThat(hits).singleElement().satisfies(h -> assertThat(h.params()).containsEntry("rare", true));
        // 12 hours worked long ago but not in the recent months: new
        DutyHistory oldTwelves = new DutyHistory(Map.of("AN-Z", 30, "AN-T", 30), Map.of("10", 30, "12", 30),
                Map.of("2026-03", new DutyHistory(Map.of("AN-T", 30), Map.of("12", 30)),
                        "2026-12", new DutyHistory(Map.of("AN-Z", 30), Map.of("10", 30))));
        assertThat(lengthCost(withHistory(input(true), "P0001", oldTwelves))).isEqualTo(2);
        // a history too short for a share: a length above the longest worked is new
        assertThat(lengthCost(thin(input(true), 10))).isEqualTo(2);
        // a share of 0: nothing is rare, the length the recent months had is usual
        PlanningInput anyDuty = new PlanningInput(rare.dataset(), rare.period(), rare.rules().withUsualLengthPercent(0),
                List.of());
        assertThat(lengthCost(anyDuty)).isZero();
    }

    @Test
    void usualLengthsSetForThePersonReplaceTheHistoryAndEveryOtherLengthIsNew() {
        // P0001 has only 10-hour duties in the history; set to 12 hours, the 12-hour AN-T is usual and the 10-hour
        // AN-Z costs as a length new to the person
        PlanningInput twelve = withUsualLengths(input(true), "P0001", List.of(12));
        assertThat(lengthCost(twelve, onTwelve())).isZero();
        assertThat(lengthCost(twelve, onTen())).isEqualTo(2);
        // both set: both usual
        PlanningInput both = withUsualLengths(input(true), "P0001", List.of(10, 12));
        assertThat(lengthCost(both, onTwelve())).isZero();
        assertThat(lengthCost(both, onTen())).isZero();
        // a length the history had rarely is not rare once the lengths are set: it is new
        DutyHistory tenWithTwelves = new DutyHistory(Map.of("AN-Z", 30, "AN-T", 2), Map.of("10", 30, "12", 2),
                Map.of("2026-12", new DutyHistory(Map.of("AN-Z", 30, "AN-T", 2), Map.of("10", 30, "12", 2))));
        PlanningInput ten = withUsualLengths(withHistory(input(true), "P0001", tenWithTwelves), "P0001", List.of(10));
        assertThat(lengthCost(ten, onTwelve())).isEqualTo(2);
        // without any history too
        assertThat(lengthCost(withUsualLengths(input(false), "P0001", List.of(10)), onTwelve())).isEqualTo(2);
        // the hit says the lengths are set
        List<ConstraintHit> hits = new TimefoldPlanningFacade().explain(TimefoldPlanningFacadeTest.withAssignments(
                ten, List.of(onTwelve())), "P0001").hits().stream()
                .filter(h -> h.constraintId().equals(ConstraintCatalog.PERSON_LENGTHS)).toList();
        assertThat(hits).singleElement().satisfies(h -> assertThat(h.params()).containsEntry("fixed", true)
                .doesNotContainKey("rare"));
        // the shifts the person did not work stay from the history
        assertThat(staff(twelve, "P0001").getUnusualShifts()).isEqualTo(staff(input(true), "P0001")
                .getUnusualShifts());
    }

    /** The input with these usual lengths for the person. */
    static PlanningInput withUsualLengths(PlanningInput input, String id, List<Integer> lengths) {
        Dataset d = input.dataset();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people().stream()
                        .map(p -> p.id().equals(id) ? p.withUsualLengths(lengths) : p).toList(),
                d.restrictions(), d.history(), d.periods());
        return new PlanningInput(changed, input.period(), input.rules(), input.assignments());
    }

    /** P0001 on the 10-hour AN-Z on the 5th. */
    private static app.dispofold.model.PlanAssignment onTen() {
        return new app.dispofold.model.PlanAssignment("P0001", input(false).period().month().atDay(5), "AN-Z", false,
                true);
    }

    /** What this duty costs under personLengths, in multiples of the rule's weight. */
    private static long lengthCost(PlanningInput input, app.dispofold.model.PlanAssignment duty) {
        PlanAnalysis analysis = new TimefoldPlanningFacade().analyze(TimefoldPlanningFacadeTest.withAssignments(input,
                List.of(duty)));
        var c = analysis.constraints().stream().filter(x -> x.id().equals(ConstraintCatalog.PERSON_LENGTHS))
                .findFirst().orElseThrow();
        assertThat(c.matches()).isLessThanOrEqualTo(1);
        return -c.score() / c.weight();
    }

    /** P0001 on the 12-hour AN-T on the 5th. */
    private static app.dispofold.model.PlanAssignment onTwelve() {
        return new app.dispofold.model.PlanAssignment("P0001", input(false).period().month().atDay(5), "AN-T", false,
                true);
    }

    /** What the duty of {@link #onTwelve} costs under personLengths, in multiples of the rule's weight. */
    private static long lengthCost(PlanningInput input) {
        PlanAnalysis analysis = new TimefoldPlanningFacade().analyze(TimefoldPlanningFacadeTest.withAssignments(input,
                List.of(onTwelve())));
        var c = analysis.constraints().stream().filter(x -> x.id().equals(ConstraintCatalog.PERSON_LENGTHS))
                .findFirst().orElseThrow();
        assertThat(c.matches()).isLessThanOrEqualTo(1);
        return -c.score() / c.weight();
    }

    private static Staff staff(PlanningInput input, String id) {
        return new RosterBuilder(input, true).build().getStaff().stream().filter(s -> s.getId().equals(id))
                .findFirst().orElseThrow();
    }

    /** The input with this duty history for the person. */
    static PlanningInput withHistory(PlanningInput input, String id, DutyHistory history) {
        Dataset d = input.dataset();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people().stream()
                        .map(p -> p.id().equals(id) ? p.withDutyHistory(history) : p).toList(),
                d.restrictions(), d.history(), d.periods());
        return new PlanningInput(changed, input.period(), input.rules(), List.of());
    }

    /**
     * The input with three duties of this length on AN-Z in the histories of the people who worked 10 hours: fewer
     * than the minimum. The others keep their 30 duties of 12 hours.
     */
    static PlanningInput thin(PlanningInput input, int hours) {
        Dataset d = input.dataset();
        Dataset thinData = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people().stream().map(p -> p.dutyHistory() == null
                        || !TEN.contains(p.id()) ? p
                        : p.withDutyHistory(new DutyHistory(Map.of("AN-Z", 3), Map.of(String.valueOf(hours), 3))))
                        .toList(),
                d.restrictions(), d.history(), d.periods());
        return new PlanningInput(thinData, input.period(), input.rules(), List.of());
    }

    @Test
    void aTwelveHourDutyOfAPersonWithAShortHistoryOfTenHourDutiesIsAHit() {
        // a person with three 10-hour duties in the history (below the minimum of 10) on the 12-hour AN-T, the
        // shift that covers the day alone: one hit of personLengths, none of personShifts
        PlanningInput thin = thin(input(true), 10);
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        var day = thin.period().month().atDay(5);
        PlanAnalysis analysis = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(thin,
                List.of(new app.dispofold.model.PlanAssignment("P0001", day, "AN-T", false, true))));
        assertThat(analysis.constraints()).anySatisfy(c -> {
            assertThat(c.id()).isEqualTo(ConstraintCatalog.PERSON_LENGTHS);
            assertThat(c.matches()).isEqualTo(1);
        });
        assertThat(analysis.constraints()).anySatisfy(c -> {
            assertThat(c.id()).isEqualTo(ConstraintCatalog.PERSON_SHIFTS);
            assertThat(c.matches()).isZero();
        });
        // the 10-hour AN-Z is no hit
        PlanAnalysis usual = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(thin,
                List.of(new app.dispofold.model.PlanAssignment("P0001", day, "AN-Z", false, true))));
        assertThat(usual.constraints()).anySatisfy(c -> {
            assertThat(c.id()).isEqualTo(ConstraintCatalog.PERSON_LENGTHS);
            assertThat(c.matches()).isZero();
        });
    }
}
