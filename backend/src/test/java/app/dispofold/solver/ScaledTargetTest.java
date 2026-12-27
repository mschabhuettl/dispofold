package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.PersonStats;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.Test;

/** The soft target follows the work the demand needs, so it does not drown the block and rest rules. */
class ScaledTargetTest {

    private static final LocalDate MON = LocalDate.of(2027, 1, 4);
    /** A fixed number of moves: the same plan on every machine, unlike a time limit. */
    private static final long MOVES = 150_000;

    private static Staff staff(String id, int target) {
        return new Staff(id, 40, Set.of("AN"), 480, target, 0,
                new Staff.Limits(660, 2160, 720, 3600, 2, 4, Integer.MAX_VALUE, Integer.MAX_VALUE), Staff.History.NONE, 0,
                Staff.Fairness.of(40, 30, true, true), Staff.Average.NONE, Map.of());
    }

    private static DemandSegment segment(long minutes, int required) {
        long start = Times.minute(MON) + 7 * 60;
        return new DemandSegment("s" + minutes, "AN", MON, start, start + minutes, required, null,
                TimeLine.UTC.local(start), TimeLine.UTC.local(start + minutes));
    }

    @Test
    void targetsShrinkByTheShareOfTheDemandKeepingCreditedDays() {
        Staff full = staff("A", 9600);
        Staff part = staff("B", 4800);
        DutyCell absent = new DutyCell(full, MON, true, List.of());
        absent.setAbsence("U", true);
        absent.setWorkday(true);
        absent.setPinned(true);
        // Work parts 9600 - 480 and 4800 add up to 13 920 minutes; the demand needs 6960 (half of it).
        RosterBuilder.scaleTargets(List.of(full, part), List.of(absent), List.of(segment(6960, 1)));
        assertThat(full.getScaledTargetMinutes()).isEqualTo(480 + 4560);
        assertThat(part.getScaledTargetMinutes()).isEqualTo(2400);
        // The hard cap stays on the real target.
        assertThat(full.getTargetMinutes()).isEqualTo(9600);
    }

    @Test
    void aDutyOfAVolunteerCoversSeatsSoTheRegularPeopleNeedLess() {
        Staff full = staff("A", 9600);
        Staff part = staff("B", 4800);
        Staff volunteer = staff("V", 0);
        volunteer.setVolunteer(true);
        ShiftOption day = new ShiftOption("D", "AN", 7 * 60, 720, app.dispofold.model.ShiftCategory.DAY, false, false,
                false);
        DutyCell duty = new DutyCell(volunteer, MON, true, List.of(day));
        duty.setTimes(TimeLine.UTC);
        duty.setShift(day);
        duty.setPinned(true);
        // the demand is 6960 + 720 minutes: the volunteer's duty covers 720 of it, 6960 are left for A and B
        RosterBuilder.scaleTargets(List.of(full, part, volunteer), List.of(duty), List.of(segment(7680, 1)));
        assertThat(full.getScaledTargetMinutes()).isEqualTo(Math.round(9600 * 6960 / 14400.0));
        assertThat(part.getScaledTargetMinutes()).isEqualTo(Math.round(4800 * 6960 / 14400.0));
    }

    @Test
    void aDutyOfAVolunteerThatCoversNoRequiredSeatChangesNothing() {
        Staff full = staff("A", 9600);
        Staff part = staff("B", 4800);
        Staff volunteer = staff("V", 0);
        volunteer.setVolunteer(true);
        Staff second = staff("W", 0);
        second.setVolunteer(true);
        ShiftOption other = new ShiftOption("X", "ZZ", 7 * 60, 720, app.dispofold.model.ShiftCategory.DAY, false, false,
                false);
        ShiftOption day = new ShiftOption("D", "AN", 7 * 60, 720, app.dispofold.model.ShiftCategory.DAY, false, false,
                false);
        // one duty in an area without demand, and two at the same time in an area that needs one person: only the
        // first of the two fills a seat
        List<DutyCell> duties = new java.util.ArrayList<>();
        for (Object[] d : new Object[][] { { volunteer, other }, { volunteer, day }, { second, day } }) {
            DutyCell c = new DutyCell((Staff) d[0], MON, true, List.of((ShiftOption) d[1]));
            c.setTimes(TimeLine.UTC);
            c.setShift((ShiftOption) d[1]);
            c.setPinned(true);
            duties.add(c);
        }
        RosterBuilder.scaleTargets(List.of(full, part, volunteer, second), duties, List.of(segment(7680, 1)));
        // 7680 - 720 = 6960 left, the same as with the one duty that fills a seat
        assertThat(full.getScaledTargetMinutes()).isEqualTo(Math.round(9600 * 6960 / 14400.0));
    }

    private static DutyCell duty(Staff who, boolean pinned) {
        ShiftOption day = new ShiftOption("D", "AN", 7 * 60, 720, app.dispofold.model.ShiftCategory.DAY, false, false,
                false);
        DutyCell c = new DutyCell(who, MON, true, List.of(day));
        c.setTimes(TimeLine.UTC);
        c.setShift(day);
        c.setPinned(pinned);
        return c;
    }

    @Test
    void aVolunteerBesideTheRegularPeopleSetInTheSameSeatCoversNothingMore() {
        Staff full = staff("A", 9600);
        Staff part = staff("B", 4800);
        Staff regular = staff("R", 9600);
        Staff volunteer = staff("V", 0);
        volunteer.setVolunteer(true);
        // one seat, a regular person set there for the 720 minutes and a volunteer as an extra: demand stays 7680
        RosterBuilder.scaleTargets(List.of(full, part, regular, volunteer),
                List.of(duty(regular, true), duty(volunteer, true)), List.of(segment(7680, 1)));
        // the three regular people share the whole 7680 minutes, the volunteer's extra duty takes none of it
        assertThat(full.getScaledTargetMinutes()).isEqualTo(Math.round(9600 * 7680 / 24000.0));
    }

    @Test
    void aDutyOfAVolunteerCountsWhetherOrNotItIsPinned() {
        Staff full = staff("A", 9600);
        Staff part = staff("B", 4800);
        Staff volunteer = staff("V", 0);
        volunteer.setVolunteer(true);
        // set by hand and released again: the volunteer's range is empty, so the duty stays in every run
        RosterBuilder.scaleTargets(List.of(full, part, volunteer), List.of(duty(volunteer, false)),
                List.of(segment(7680, 1)));
        assertThat(full.getScaledTargetMinutes()).isEqualTo(Math.round(9600 * 6960 / 14400.0));
    }

    @Test
    void demandAtCapacityChangesNothing() {
        Staff full = staff("A", 9600);
        Staff part = staff("B", 4800);
        RosterBuilder.scaleTargets(List.of(full, part), List.of(), List.of(segment(7200, 2)));
        assertThat(full.getScaledTargetMinutes()).isEqualTo(9600);
        assertThat(part.getScaledTargetMinutes()).isEqualTo(4800);
    }

    /** The small dataset with half the demand (at least 1): clearly more people than work. */
    static PlanningInput halfDemand() {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<DemandRule> half = d.demand().stream().map(r -> new DemandRule(r.areaId(), r.days(), r.date(), r.from(),
                r.to(), Math.max(1, r.min() / 2), null)).toList();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), half, d.holidays(),
                d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
        return new PlanningInput(changed, base.period(), base.rules(), List.of());
    }

    @Test
    void belowCapacityTheScaledTargetsAreReachedEvenly() throws Exception {
        // with the block and night weights of 0.30: since 0.31 they weigh twice as much, and with half the demand
        // blocks then win over hours for more people (11 of 20 within 12 h, measured); the rest holds either way
        PlanningInput half = halfDemand();
        PlanningInput input = new PlanningInput(half.dataset(), half.period(), half.rules().withWeights(java.util.Map.of(
                ConstraintCatalog.BLOCK_LENGTH, 18000L, ConstraintCatalog.ISOLATED_DAY_OFF, 30000L,
                ConstraintCatalog.DAY_NIGHT_SWITCH, 10000L, ConstraintCatalog.DAY_NIGHT_SWITCHES, 30000L,
                ConstraintCatalog.NIGHT_BLOCK, 6000L)), half.assignments());
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 600, 0, MOVES));
        PlanAnalysis analysis = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(input,
                result.assignments()));
        assertThat(analysis.gaps()).isEmpty();
        assertThat(analysis.hardViolations()).isZero();
        List<PersonStats> people = analysis.people();
        assertThat(people).allSatisfy(p -> assertThat(p.scaledGoalHours()).isLessThan(p.goalHours()));
        // Most people end within one 12 h duty of their scaled goal, and nobody goes over the real goal's cap.
        long near = people.stream()
                .filter(p -> Math.abs(p.plannedHours() + p.creditedHours() - p.scaledGoalHours()) <= 12).count();
        assertThat(near).isGreaterThanOrEqualTo(people.size() * 3 / 4);
        assertThat(people).allSatisfy(p -> assertThat(p.plannedHours() + p.creditedHours())
                .isLessThanOrEqualTo(p.goalHours() * 1.1 + 0.1));
        // Blocks are clearly possible here: hardly any single day off between duties.
        assertThat(analysis.singleDaysOff()).isLessThanOrEqualTo(people.size() / 4);
        // Part-timers proportionally less: the scaled goal follows the goal.
        PersonStats full = people.stream().filter(p -> p.personId().equals("P0001")).findFirst().orElseThrow();
        PersonStats part = people.stream().filter(p -> p.personId().equals("P0007")).findFirst().orElseThrow();
        assertThat(part.scaledGoalHours() / part.goalHours())
                .isCloseTo(full.scaledGoalHours() / full.goalHours(), org.assertj.core.data.Offset.offset(0.15));
    }

    @Test
    void belowCapacityWithTheDefaultsNobodyGoesOverTheCapAndBlocksStay() throws Exception {
        PlanningInput input = halfDemand();
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 600, 0, MOVES));
        PlanAnalysis analysis = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(input,
                result.assignments()));
        assertThat(analysis.gaps()).isEmpty();
        assertThat(analysis.hardViolations()).isZero();
        List<PersonStats> people = analysis.people();
        assertThat(people).allSatisfy(p -> assertThat(p.plannedHours() + p.creditedHours())
                .isLessThanOrEqualTo(p.goalHours() * 1.1 + 0.1));
        assertThat(analysis.singleDaysOff()).isLessThanOrEqualTo(people.size() / 4);
    }

    @Test
    void blockFiguresAreCountedFromTheRosterWhateverTheWeights() {
        Staff a = staff("A", 9600);
        ShiftOption day = new ShiftOption("D", "AN", 7 * 60, 720, app.dispofold.model.ShiftCategory.DAY, false, false,
                false);
        // Duties on the 4th, 6th and 7th: one single day off, and a block of one day (one day too short).
        List<DutyCell> cells = new java.util.ArrayList<>();
        for (int d : new int[] { 4, 6, 7 }) {
            DutyCell c = new DutyCell(a, LocalDate.of(2027, 1, d), true, List.of(day));
            c.setShift(day);
            cells.add(c);
        }
        Roster roster = new Roster(java.time.YearMonth.of(2027, 1), TimeLine.UTC, List.of(a), List.of(day), List.of(),
                List.of(), cells, ConstraintCatalog.overrides(Map.of(ConstraintCatalog.ISOLATED_DAY_OFF, 0L,
                        ConstraintCatalog.BLOCK_LENGTH, 0L)));
        assertThat(RosterAnalyzer.blocks(roster)).containsExactly(1, 1);
        // An absence on the 5th makes it fixed input, not a single free day.
        DutyCell absent = new DutyCell(a, LocalDate.of(2027, 1, 5), true, List.of(day));
        absent.setAbsence("U", true);
        cells.add(absent);
        roster = new Roster(java.time.YearMonth.of(2027, 1), TimeLine.UTC, List.of(a), List.of(day), List.of(),
                List.of(), cells, ConstraintCatalog.overrides(Map.of()));
        assertThat(RosterAnalyzer.blocks(roster)).containsExactly(0, 1);
    }
}
