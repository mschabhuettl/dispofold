package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.Iterator;
import java.util.List;
import java.util.SplittableRandom;

import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.PlanAssignment;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.impl.score.director.AbstractScoreDirector;
import ai.timefold.solver.core.impl.score.director.ScoreDirectorFactory;
import ai.timefold.solver.core.impl.solver.DefaultSolverFactory;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.preview.api.move.Move;

import org.junit.jupiter.api.Test;

/** The moves out of fixed segments (maximum equal to the minimum) next to windows with room above the minimum. */
class HandoverMovesTest {

    private static final List<String> WEEKDAYS = List.of("MON", "TUE", "WED", "THU", "FRI");

    /** The small month with only this demand. */
    private static PlanningInput withDemand(List<DemandRule> demand) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        return new PlanningInput(new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), demand,
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods()),
                base.period(), base.rules(), List.of());
    }

    /** AN on weekdays: 07:00 to 14:30 one or two people, 14:30 to 19:00 exactly one. */
    private static PlanningInput mixed() {
        return withDemand(List.of(
                new DemandRule("AN", WEEKDAYS, null, LocalTime.of(7, 0), LocalTime.of(14, 30), 1, 2),
                new DemandRule("AN", WEEKDAYS, null, LocalTime.of(14, 30), LocalTime.of(19, 0), 1, 1)));
    }

    @Test
    void onlyAreasWithFixedSegmentsAndRoomGetTheMoves() {
        assertThat(HandoverMoves.applies(new RosterBuilder(mixed()).build())).isTrue();
        // no maximum anywhere: every segment is fixed, none has room
        assertThat(HandoverMoves.applies(new RosterBuilder(Fixtures.input(Fixtures.SMALL)).build())).isFalse();
        // room everywhere
        assertThat(HandoverMoves.applies(new RosterBuilder(StaffingBenchmarkTest.withMaxPlus(
                Fixtures.input(Fixtures.SMALL), 1)).build())).isFalse();
        // room in one area, fixed segments only in the others
        assertThat(HandoverMoves.applies(new RosterBuilder(UsualShiftsTest.input(java.util.Map.of())).build()))
                .isFalse();
    }

    /**
     * Two day shifts 07:00 to 19:00 on a Wednesday: one person too many from 14:30. Every move takes one of the two
     * out of that segment (to another shift, free, or handed over to a third person), and some move lowers the
     * overstaffing without a new gap or broken rule.
     */
    @Test
    void everyMoveTakesADutyOutOfTheOverstaffedSegment() {
        var day = mixed().period().month().atDay(6);
        PlanningInput input = TimefoldPlanningFacadeTest.withAssignments(mixed(), List.of(
                new PlanAssignment("P0016", day, "AN-T", false, false),
                new PlanAssignment("P0017", day, "AN-T", false, false)));
        assertEveryMoveLeaves(input, day.atTime(14, 30));
    }

    /**
     * A fixed night window 19:00 to 07:00 from Wednesday, the day from 07:00 with room: two early duties on Thursday
     * from 06:30, one of them fixed, are one too many from 06:30, in a segment of Wednesday's window on Thursday. The
     * other early duty leaves it.
     */
    @Test
    void theDutyOfTheNextDayLeavesASegmentOfANightWindow() {
        PlanningInput mixed = withDemand(List.of(
                new DemandRule("AN", WEEKDAYS, null, LocalTime.of(19, 0), LocalTime.of(7, 0), 1, 1),
                new DemandRule("AN", WEEKDAYS, null, LocalTime.of(7, 0), LocalTime.of(14, 30), 1, 2)));
        var day = mixed.period().month().atDay(6);
        PlanningInput input = TimefoldPlanningFacadeTest.withAssignments(mixed, List.of(
                new PlanAssignment("P0016", day.plusDays(1), "AN-F", false, true),
                new PlanAssignment("P0017", day.plusDays(1), "AN-F", false, false)));
        assertEveryMoveLeaves(input, day.plusDays(1).atTime(6, 30));
    }

    /** Every move from the roster leaves one person in the AN segment from this time, and some move is better. */
    private static void assertEveryMoveLeaves(PlanningInput input, java.time.LocalDateTime from) {
        Roster roster = new RosterBuilder(input, true).build();
        DemandSegment late = roster.getSegments().stream().filter(s -> s.areaId().equals("AN")
                && s.from().equals(from)).findFirst().orElseThrow();
        ScoreDirectorFactory<Roster, HardMediumSoftScore> factory = ((DefaultSolverFactory<Roster>) SolverFactory
                .<Roster>create(SolverSetup.config(new SolveOptions(0, 1, 0, 0), EnvironmentMode.NO_ASSERT)))
                .getScoreDirectorFactory();
        HandoverMoves handovers = new HandoverMoves();
        try (AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director = factory.createScoreDirectorBuilder()
                .build()) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore base = director.calculateScore().raw();
            handovers.phaseStarted(director);
            Iterator<Move<Roster>> moves = handovers.createRandomMoveIterator(director, new SplittableRandom(1));
            boolean better = false;
            for (int i = 0; i < 200; i++) {
                Move<Roster> move = moves.next();
                long[] staffed = new long[1];
                HardMediumSoftScore score = director.executeTemporaryMove(move, view -> staffed[0] = roster
                        .getCells().stream().filter(c -> c.isWork() && c.getAreaId().equals("AN")
                                && c.getStart() < late.end() && c.getEnd() > late.start()).count(), false).raw();
                assertThat(staffed[0]).isEqualTo(1);
                better |= score.hardScore() >= base.hardScore() && score.mediumScore() > base.mediumScore();
            }
            assertThat(better).isTrue();
        }
    }

    /** A month with fixed dips between windows with room: the same seed and move limit give the same plan. */
    @Test
    void sameSeedSamePlan() throws Exception {
        PlanningInput input = StaffingBenchmarkTest.withFixedDips(Fixtures.input(Fixtures.SMALL));
        assertThat(HandoverMoves.applies(new RosterBuilder(input).build())).isTrue();
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress first = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(3, 600, 0, 30_000));
        SolveProgress second = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(3, 600, 0, 30_000));
        assertThat(second.score()).isEqualTo(first.score());
        assertThat(second.assignments()).isEqualTo(first.assignments());
        // every move undone exactly, the handovers' composite moves included
        SolveProgress asserted = TimefoldPlanningFacadeTest.solve(
                new TimefoldPlanningFacade(EnvironmentMode.FULL_ASSERT), input, new SolveOptions(3, 600, 0, 1_000));
        assertThat(asserted.finished()).isTrue();
    }

    /**
     * The month with fixed dips planned, then three of four cells pinned: the swap stays, the handovers often find
     * only pinned duties or no free taker, and the solve still ends at its move limit.
     */
    @Test
    void aMostlyPinnedMonthEndsAtItsMoveLimit() throws Exception {
        PlanningInput input = StaffingBenchmarkTest.withFixedDips(Fixtures.input(Fixtures.SMALL));
        List<PlanAssignment> planned = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(1, 600, 0, 20_000)).assignments();
        int[] i = {0};
        PlanningInput pinned = TimefoldPlanningFacadeTest.withAssignments(input, planned.stream()
                .map(a -> new PlanAssignment(a.personId(), a.date(), a.shiftId(), a.compRest(), i[0]++ % 4 != 0))
                .toList());
        Roster roster = new RosterBuilder(pinned, false, false).build();
        InitialRoster.fill(roster);
        assertThat(SolverSetup.swapsFindPartners(roster)).isTrue();
        assertThat(HandoverMoves.applies(roster)).isTrue();
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(30), () -> {
            SolveProgress solved = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), pinned,
                    new SolveOptions(1, 60, 0, 5_000));
            assertThat(solved.finished()).isTrue();
            assertThat(solved.timeLimitReached()).isFalse();
        });
    }
}
