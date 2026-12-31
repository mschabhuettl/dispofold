package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.dispofold.api.TestData;
import app.dispofold.model.ConstraintHit;
import app.dispofold.model.Dataset;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PreviousDuty;
import app.dispofold.model.Restriction;
import app.dispofold.model.RestrictionKind;
import app.dispofold.model.Rules;
import app.dispofold.model.ShiftCategory;
import app.dispofold.planning.PlanningInput;

import org.junit.jupiter.api.Test;

/** How the planning input becomes the solver model. */
class RosterBuilderTest {

    /** August 2027 starts on a Sunday. */
    static final YearMonth MONTH = YearMonth.of(2027, 8);

    static Roster build(Dataset d, Period p, List<PlanAssignment> assignments) {
        return new RosterBuilder(new PlanningInput(d, p, Rules.defaults(), assignments), true).build();
    }

    static Dataset withPeople(Dataset d, List<Person> people) {
        return new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(),
                d.absenceTypes(), people, d.restrictions(), d.history(), d.periods());
    }

    static Staff staff(Roster r, String id) {
        return r.getStaff().stream().filter(s -> s.getId().equals(id)).findFirst().orElseThrow();
    }

    static DutyCell cell(Roster r, String id, LocalDate date) {
        return r.getCells().stream().filter(c -> c.getStaff().getId().equals(id) && c.getDate().equals(date))
                .findFirst().orElseThrow();
    }

    @Test
    void hourLimitsDoNotOverflowInMinutes() {
        // rules stored before the API bounded the values could hold any number
        Dataset d = TestData.dataset(MONTH);
        Rules huge = TestData.with(Rules.defaults(), "minDailyRestHours", 1e308);
        Roster r = new RosterBuilder(new PlanningInput(d, d.periods().get(0), huge, List.of()), true).build();

        assertThat(staff(r, "P0005").getLimits().dailyRest()).isEqualTo((int) (Rules.MAX_HOURS * 60));
        Rules nan = TestData.with(Rules.defaults(), "minDailyRestHours", Double.NaN);
        Roster n = new RosterBuilder(new PlanningInput(d, d.periods().get(0), nan, List.of()), true).build();
        assertThat(staff(n, "P0005").getLimits().dailyRest()).isEqualTo((int) (Rules.MIN_DAILY_REST_HOURS * 60));
    }

    @Test
    void moreFreeSundaysThanTheMonthHasKeepAllFree() {
        // February 2027 has four Sundays
        Dataset d = TestData.dataset(YearMonth.of(2027, 2));
        Rules five = TestData.with(Rules.defaults(), "minFreeSundays", 5);
        Roster r = new RosterBuilder(new PlanningInput(d, d.periods().get(0), five, List.of()), true).build();

        assertThat(staff(r, "P0005").getLimits().maxSundaysWorked()).isZero();
    }

    @Test
    void targetIsProRataOverTheEmployment() {
        Dataset d = TestData.dataset(MONTH);
        List<Person> people = new ArrayList<>(d.people());
        Person p = people.get(5);
        people.set(5, new Person(p.id(), p.firstName(), p.lastName(), p.shortName(), p.weeklyHours(), p.areaIds(),
                0, 0, p.familyRules(), p.externalId(), MONTH.atDay(16), null, null));
        Roster r = build(withPeople(d, people), d.periods().get(0), List.of());

        // 40 h: 8 h per workday; August 2027 has 22 workdays, 12 of them from the 16th.
        assertThat(staff(r, p.id()).getTargetMinutes()).isEqualTo(12 * 480);
        assertThat(staff(r, "P0005").getTargetMinutes()).isEqualTo(22 * 480);
        DutyCell before = cell(r, p.id(), MONTH.atDay(10));
        assertThat(before.isOutsideEmployment()).isTrue();
        assertThat(before.isPinned()).isTrue();
        assertThat(before.getShift()).isNull();
        assertThat(cell(r, p.id(), MONTH.atDay(16)).isPinned()).isFalse();
        // Fairness compares per available day: fewer days, more weight per duty.
        assertThat(staff(r, p.id()).getFairness().weight()).isGreaterThan(staff(r, "P0005").getFairness().weight());
    }

    @Test
    void aPersonExcludedFromTheSourceIsNotPlannedFromTheDayOn() {
        Dataset d = TestData.dataset(MONTH);
        List<Person> people = new ArrayList<>(d.people());
        people.set(5, people.get(5).withExcludedFrom(MONTH.atDay(1)));
        // excluded only from the next month on: this month stays as it was
        people.set(3, people.get(3).withExcludedFrom(MONTH.plusMonths(1).atDay(1)));
        Roster r = build(withPeople(d, people), d.periods().get(0), List.of());

        assertThat(staff(r, "P0006").getTargetMinutes()).isZero();
        assertThat(r.getCells().stream().filter(c -> c.getStaff().getId().equals("P0006") && c.isInMonth()))
                .hasSize(MONTH.lengthOfMonth())
                .allSatisfy(c -> assertThat(c.isOutsideEmployment() && c.isPinned() && c.getShift() == null).isTrue());
        assertThat(staff(r, "P0004").getTargetMinutes()).isEqualTo(22 * 480);
        assertThat(cell(r, "P0004", MONTH.atEndOfMonth()).isOutsideEmployment()).isFalse();
    }

    @Test
    void balancesComeFromThePreviousMonthsHistory() {
        Dataset d = TestData.dataset(MONTH);
        List<HistoryEntry> history = new ArrayList<>(d.history());
        history.add(new HistoryEntry("P0004", MONTH.minusMonths(1).toString(), HistoryEntry.PLAN, 0, 0, 0, 0, 0, 0,
                160, 20.0, 3, 0, 0));
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), history, d.periods());
        Roster r = build(changed, d.periods().get(0), List.of());

        // 20 h on the account, evened out by the end of the half-year: February is one of five months left.
        assertThat(staff(r, "P0004").getTargetMinutes()).isEqualTo(22 * 480 - 4 * 60);
        assertThat(staff(r, "P0004").getCompRestBalance()).isEqualTo(3);
    }

    @Test
    void weekendAcrossTheMonthStartUsesThePreviousDuties() {
        Dataset d = TestData.dataset(MONTH);
        Period p = d.periods().get(0);
        LocalDate saturday = MONTH.atDay(1).minusDays(1);
        Period withPrevious = new Period(p.month(), p.absences(), p.wishes(), p.fixed(),
                List.of(new PreviousDuty("P0004", saturday, "DR-T")));
        Roster r = build(d, withPrevious, List.of());

        DutyCell sunday = cell(r, "P0004", MONTH.atDay(1));
        DutyCell previous = cell(r, "P0004", saturday);
        assertThat(sunday.getWeekend()).isEqualTo(saturday.toEpochDay());
        assertThat(previous.getWeekend()).isEqualTo(saturday.toEpochDay());
        // A Saturday at the end of a month whose Sunday is in the next month is not known as a weekend yet.
        YearMonth july = YearMonth.of(2027, 7);
        Dataset dj = TestData.dataset(july);
        Roster rj = build(dj, dj.periods().get(0), List.of());
        assertThat(cell(rj, "P0004", july.atEndOfMonth()).getWeekend()).isEqualTo(-1);
    }

    @Test
    void restrictionsByCategoryAndValidity() {
        Dataset d = TestData.dataset(MONTH);
        List<Restriction> restrictions = List.of(
                new Restriction("P0004", null, ShiftCategory.NIGHT, 0, RestrictionKind.NEVER, null, null),
                new Restriction("P0006", "DR-T", null, 0, RestrictionKind.ON_REQUEST, MONTH.atDay(10),
                        MONTH.atDay(12)));
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), restrictions, d.history(), d.periods());
        Roster r = build(changed, d.periods().get(0), List.of());

        assertThat(cell(r, "P0004", MONTH.atDay(5)).getOptions()).extracting(ShiftOption::getId)
                .contains("DR-T").doesNotContain("DR-N");
        assertThat(cell(r, "P0006", MONTH.atDay(11)).getOnRequest()).containsExactly("DR-T");
        assertThat(cell(r, "P0006", MONTH.atDay(13)).getOnRequest()).isEmpty();
    }

    @Test
    void aPinnedShiftThatNoLongerExistsIsReported() {
        Dataset d = TestData.dataset(MONTH);
        Roster r = build(d, d.periods().get(0),
                List.of(new PlanAssignment("P0005", MONTH.atDay(4), "GONE", false, true)));
        DutyCell c = cell(r, "P0005", MONTH.atDay(4));
        assertThat(c.getMissingShiftId()).isEqualTo("GONE");
        assertThat(c.isPinned()).isTrue();
    }

    @Test
    void previousDutiesAreKeptFromTheMondayOfTheFirstWeekOrAWeek() {
        Dataset d = TestData.dataset(MONTH);
        Period p = d.periods().get(0);
        List<PreviousDuty> month = new ArrayList<>();
        for (LocalDate day = MONTH.minusMonths(1).atDay(1); day.isBefore(MONTH.atDay(1)); day = day.plusDays(1)) {
            month.add(new PreviousDuty("P0004", day, "DR-T"));
        }
        Roster r = build(d, new Period(p.month(), p.absences(), p.wishes(), p.fixed(), month), List.of());
        List<LocalDate> kept = r.getCells().stream().filter(c -> !c.isInMonth()).map(DutyCell::getDate).toList();
        // August 1st is a Sunday; its week starts on 26 July, a week back is the 25th.
        assertThat(kept).containsExactlyInAnyOrderElementsOf(
                MONTH.atDay(1).minusDays(7).datesUntil(MONTH.atDay(1)).toList());
        // The whole previous month counts for variety.
        assertThat(staff(r, "P0004").previous("DR")).isEqualTo(31);
        assertThat(staff(r, "P0004").previous("DR/DAY")).isEqualTo(31);
    }

    /**
     * The minutes of each shift and day outside every demand window of its area: the windows of the days around the
     * month count, so a night on the last day is not outside where the next day's demand goes on; inside the month
     * the same as the duty's minutes without the demand segments it overlaps.
     */
    @Test
    void minutesOutsideTheDemandComeFromTheWindowsOfTheArea() {
        Roster r = new RosterBuilder(Fixtures.input(Fixtures.SMALL), true).build();
        Map<String, ShiftOption> options = new java.util.HashMap<>();
        r.getShiftOptions().forEach(o -> options.put(o.getId(), o));
        // the AN windows on workdays run 06:30-19:00: the day shift lies inside
        assertThat(options.get("AN-T").getOutsideMinutes(LocalDate.of(2027, 1, 4))).isZero();
        // on a Saturday from 07:00: half an hour of the early shift outside, on the holiday as well
        assertThat(options.get("AN-F").getOutsideMinutes(LocalDate.of(2027, 1, 2))).isEqualTo(30);
        assertThat(options.get("AN-F").getOutsideMinutes(LocalDate.of(2027, 1, 6))).isEqualTo(30);
        // AN has no demand at night: the whole night shift
        assertThat(options.get("AN-N").getOutsideMinutes(LocalDate.of(2027, 1, 4))).isEqualTo(540);
        // TV has no demand at the weekend
        assertThat(options.get("TV-F").getOutsideMinutes(LocalDate.of(2027, 1, 9))).isEqualTo(480);
        // the night of Sunday 31 January ends in the demand of Monday 1 February
        assertThat(options.get("DR-N").getOutsideMinutes(LocalDate.of(2027, 1, 31))).isZero();
        // inside the month: the minutes of the duty without those of the demand segments it overlaps
        for (int day = 2; day <= 30; day++) {
            LocalDate date = LocalDate.of(2027, 1, day);
            for (ShiftOption o : r.getShiftOptions()) {
                if (o.isCompRest()) {
                    continue;
                }
                long start = r.getTimeLine().at(date, o.getStartMinute());
                long end = Math.max(start, r.getTimeLine().at(date, o.getStartMinute() + o.getDurationMinutes()));
                long covered = 0;
                for (DemandSegment g : r.getSegments()) {
                    if (g.areaId().equals(o.getAreaId())) {
                        covered += Math.max(0, Math.min(end, g.end()) - Math.max(start, g.start()));
                    }
                }
                assertThat(o.getOutsideMinutes(date)).as(o.getId() + " " + date).isEqualTo(end - start - covered);
            }
        }
    }

    /**
     * A shift with less than one hundredth of its area's duties in the history is only planned by hand: the solver
     * never chooses it (as a shift on request), a planner may set it. A shift without a share, or with more, as before.
     */
    @Test
    void aShiftAlmostNeverWorkedIsOnlyPlannedByHandWhereAUsualOneCoversItsDemand() {
        // DR: DR-T 07-19, DR-M 09-17, DR-A 13-21, DR-N 19-07, a minimum of 1 all day
        LocalDate day = LocalDate.of(2027, 1, 12);
        // DR-M (none in the history) lies inside DR-T; DR-A at the share itself stays
        Roster r = rare(java.util.Map.of("DR-M", 0.0, "DR-A", 0.01), "DR-M", day.plusDays(1));
        DutyCell free = cell(r, "P0009", day);
        assertThat(free.getOptions()).extracting(ShiftOption::getId).doesNotContain("DR-M")
                .contains("DR-T", "DR-A", "DR-N");
        assertThat(free.getOnRequest()).contains("DR-M");
        // a planner may set it: the pinned duty stays
        assertThat(cell(r, "P0009", day.plusDays(1)).getShift().getId()).isEqualTo("DR-M");
    }

    @Test
    void aShiftAlmostNeverWorkedStaysWhereNoUsualOneCoversItsDemand() {
        // DR-T 0.4 % and DR-M none: only they cover 07:00-13:00, so planning without them would leave a gap
        LocalDate day = LocalDate.of(2027, 1, 12);
        Roster r = rare(java.util.Map.of("DR-T", 0.004, "DR-M", 0.0), null, null);
        DutyCell free = cell(r, "P0009", day);
        assertThat(free.getOptions()).extracting(ShiftOption::getId).contains("DR-T", "DR-M", "DR-A", "DR-N");
        assertThat(free.getOnRequest()).doesNotContain("DR-T", "DR-M");
    }

    @Test
    void aRestingShiftIsNotChosenAndCoversNothingForARareOne() {
        // DR-M (none in the history) lies inside DR-T: left to planners, unless DR-T rests
        LocalDate day = LocalDate.of(2027, 1, 12);
        PlanningInput base = rareInput(java.util.Map.of("DR-M", 0.0), List.of(
                new PlanAssignment("P0009", day.plusDays(1), "DR-T", false, false)));
        Dataset resting = base.dataset().withShifts(base.dataset().shifts().stream()
                .map(s -> s.withResting(s.id().equals("DR-T"))).toList());
        Roster r = new RosterBuilder(new PlanningInput(resting, base.period(), base.rules(), base.assignments()))
                .build();
        DutyCell free = cell(r, "P0009", day);
        assertThat(free.getOptions()).extracting(ShiftOption::getId).contains("DR-M", "DR-A", "DR-N")
                .doesNotContain("DR-T");
        assertThat(free.getOnRequest()).doesNotContain("DR-M");
        // the duty that is there stays, without being one the planners fixed
        DutyCell kept = cell(r, "P0009", day.plusDays(1));
        assertThat(kept.getShift().getId()).isEqualTo("DR-T");
        assertThat(kept.isPinned()).isTrue();
        assertThat(kept.isPlannerPinned()).isFalse();
    }

    @Test
    void aShiftAlmostNeverWorkedStaysOnTheLastDayWhereOnlyAShiftOfTheNextMonthCoversIt() {
        // DR on Sundays also 23:00-08:00 (a window over midnight, as an import writes them) and DR-X 22:00-08:00
        // (none in the history): its hour from 07:00 on Monday only DR-T of that Monday covers
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<app.dispofold.model.ShiftType> shifts = new ArrayList<>(d.shifts());
        shifts.add(new app.dispofold.model.ShiftType("DR-X", "DR", "RX", "Disposition Nacht 22:00",
                java.time.LocalTime.of(22, 0), java.time.LocalTime.of(8, 0), ShiftCategory.NIGHT, "#B4D6C1", false,
                0.0));
        List<app.dispofold.model.DemandRule> demand = new ArrayList<>(d.demand());
        demand.add(new app.dispofold.model.DemandRule("DR", List.of("SUN"), null, java.time.LocalTime.of(23, 0),
                java.time.LocalTime.of(8, 0), 1, null));
        Dataset rare = new Dataset(d.format(), d.version(), d.source(), d.areas(), shifts, demand, d.holidays(),
                d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
        Roster r = new RosterBuilder(new PlanningInput(rare, base.period(), base.rules(), List.of()), true).build();
        // on Sunday the 24th DR-T of the 25th covers that hour: only by hand
        assertThat(cell(r, "P0009", LocalDate.of(2027, 1, 24)).getOnRequest()).contains("DR-X");
        // on Sunday the 31st only DR-T of 1 February would, which this plan cannot set: plannable
        assertThat(cell(r, "P0009", LocalDate.of(2027, 1, 31)).getOnRequest()).doesNotContain("DR-X");
    }

    @Test
    void onlyADutyOnAShiftLeftToPlannersCountsAsSetByHand() {
        LocalDate day = LocalDate.of(2027, 1, 12);
        // DR-T (0.4 %) where only it and DR-M cover the demand: the program may plan it itself, no hit
        PlanningInput allowed = rareInput(java.util.Map.of("DR-T", 0.004, "DR-M", 0.0),
                List.of(new PlanAssignment("P0009", day, "DR-T", false, false)));
        assertThat(cell(new RosterBuilder(allowed, true).build(), "P0009", day).getShift().getId()).isEqualTo("DR-T");
        assertThat(onRequestHits(allowed)).isEmpty();
        // DR-M (none) inside DR-T: left to planners, a duty set there is by hand: no hit, and no cost
        PlanningInput byHand = rareInput(java.util.Map.of("DR-M", 0.0),
                List.of(new PlanAssignment("P0009", day.plusDays(1), "DR-M", false, true)));
        assertThat(onRequestHits(byHand)).isEmpty();
    }

    @Test
    void aDutyFixedInThePeriodOnAShiftLeftToPlannersIsByHandWithoutAHitAndLeavesTheShiftToPlannersForOthers() {
        LocalDate day = LocalDate.of(2027, 1, 13);
        PlanningInput base = rareInput(java.util.Map.of("DR-M", 0.0), List.of());
        Period p = base.period();
        PlanningInput fixed = new PlanningInput(base.dataset(), new Period(p.month(), p.absences(), p.wishes(),
                List.of(new app.dispofold.model.FixedAssignment("P0009", day, "DR-M")), p.previousDuties()),
                base.rules(), List.of());
        Roster r = new RosterBuilder(fixed, true).build();
        assertThat(cell(r, "P0009", day).getShift().getId()).isEqualTo("DR-M");
        assertThat(onRequestHits(fixed)).isEmpty();
        // another person on the same day, and the same person on another day: still left to planners
        assertThat(cell(r, "P0008", day).getOnRequest()).contains("DR-M");
        assertThat(cell(r, "P0009", day.plusDays(1)).getOnRequest()).contains("DR-M");
    }

    private static List<ConstraintHit> onRequestHits(PlanningInput input) {
        return new TimefoldPlanningFacade().hits(input).get("P0009").stream()
                .filter(h -> h.constraintId().equals(ConstraintCatalog.ON_REQUEST)).toList();
    }

    /** SMALL with the given shares of the shifts; P0009 (DR only) pinned to a shift on a day, if given. */
    private static Roster rare(java.util.Map<String, Double> shares, String pinnedShift, LocalDate pinnedDay) {
        List<PlanAssignment> pinned = pinnedShift == null ? List.of()
                : List.of(new PlanAssignment("P0009", pinnedDay, pinnedShift, false, true));
        return new RosterBuilder(rareInput(shares, pinned), true).build();
    }

    /** SMALL with the given shares of the shifts and the given duties. */
    private static PlanningInput rareInput(java.util.Map<String, Double> shares, List<PlanAssignment> duties) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<app.dispofold.model.ShiftType> shifts = d.shifts().stream().map(t -> !shares.containsKey(t.id()) ? t
                : new app.dispofold.model.ShiftType(t.id(), t.areaId(), t.code(), t.name(), t.start(), t.end(),
                        t.category(), t.color(), t.unpopular(), shares.get(t.id()))).toList();
        Dataset rare = new Dataset(d.format(), d.version(), d.source(), d.areas(), shifts, d.demand(), d.holidays(),
                d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
        return new PlanningInput(rare, base.period(), base.rules(), duties);
    }

    @Test
    void aWindowWithoutMinimumAndMaximumIsNoDemandForTheMinutesOutside() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<String> workdays = List.of("MON", "TUE", "WED", "THU", "FRI");
        List<app.dispofold.model.DemandRule> demand = new ArrayList<>(d.demand());
        // AN from 22:00 to 02:00 at least nobody without a maximum (no segment), from 02:00 to 04:00 at most nobody
        demand.add(new app.dispofold.model.DemandRule("AN", workdays, null, java.time.LocalTime.of(22, 0),
                java.time.LocalTime.of(2, 0), 0, null));
        demand.add(new app.dispofold.model.DemandRule("AN", workdays, null, java.time.LocalTime.of(2, 0),
                java.time.LocalTime.of(4, 0), 0, 0));
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), demand,
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
        Roster r = new RosterBuilder(new PlanningInput(changed, base.period(), base.rules(), List.of()), true).build();
        ShiftOption night = r.getShiftOptions().stream().filter(o -> o.getId().equals("AN-N")).findFirst()
                .orElseThrow();
        // the night 21:30-06:30 of Monday 4 January: outside but for the two hours with a maximum (a segment)
        assertThat(night.getOutsideMinutes(LocalDate.of(2027, 1, 4))).isEqualTo(540 - 120);
    }
}

