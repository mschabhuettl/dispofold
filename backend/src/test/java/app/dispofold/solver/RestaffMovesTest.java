package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Random;

import app.dispofold.planning.SolveOptions;

import org.junit.jupiter.api.Test;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.impl.score.director.InnerScoreDirector;
import ai.timefold.solver.core.impl.solver.DefaultSolver;
import ai.timefold.solver.core.impl.solver.DefaultSolverFactory;
import ai.timefold.solver.core.preview.api.move.Move;

/** The duties of one area on one day planned anew in one move. */
class RestaffMovesTest {

    @Test
    void onlyMonthsWithAnAreaOfFixedWindowsNextToWindowsWithRoomGetTheMove() {
        for (String fixture : List.of(Fixtures.SMALL, Fixtures.SMALL_MARCH, Fixtures.SMALL_OCTOBER, Fixtures.DEMO,
                Fixtures.USAGE)) {
            assertThat(RestaffMoves.applies(new RosterBuilder(Fixtures.input(fixture)).build())).as(fixture).isFalse();
        }
        // only fixed windows in the area of the call takers, none with room: as before
        assertThat(RestaffMoves.applies(new RosterBuilder(PersonShiftsTest.input(true)).build())).isFalse();
        // with fixed dips between windows with room
        assertThat(RestaffMoves.applies(roster())).isTrue();
    }

    @Test
    void everyMoveLowersTheMediumScoreAndMakingItLeavesThePlanAsItWas() {
        Roster roster = withGaps(roster());
        DefaultSolverFactory<Roster> factory = (DefaultSolverFactory<Roster>) SolverFactory.<Roster>create(
                SolverSetup.config(new SolveOptions(0, 1, 0, 0), EnvironmentMode.NO_ASSERT));
        @SuppressWarnings("unchecked")
        InnerScoreDirector<Roster, HardMediumSoftScore> director =
                (InnerScoreDirector<Roster, HardMediumSoftScore>) factory.getScoreDirectorFactory()
                        .createScoreDirectorBuilder().build();
        try (director) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore score = director.calculateScore().raw();
            RestaffMoves moves = new RestaffMoves();
            moves.phaseStarted(director);
            Random random = new Random(1);
            int made = 0;
            for (RestaffMoves.AreaDay ad : moves.areaDays()) {
                List<ShiftOption> shifts = roster.getCells().stream().map(DutyCell::getShift).toList();
                Move<Roster> move = moves.restaff(ad, random, director);
                assertThat(roster.getCells().stream().map(DutyCell::getShift).toList()).isEqualTo(shifts);
                if (move == null) {
                    continue;
                }
                made++;
                // the staffing of the area alone said the move lowers the medium score: the full score agrees
                HardMediumSoftScore after = director.executeTemporaryMove(move, true).raw();
                assertThat(after.mediumScore()).as(ad.areaId() + " " + ad.day()).isGreaterThan(score.mediumScore());
                assertThat(after.hardScore()).as(ad.areaId() + " " + ad.day())
                        .isGreaterThanOrEqualTo(score.hardScore());
                assertThat(director.calculateScore().raw()).isEqualTo(score);
            }
            assertThat(made).isPositive();
        }
    }

    @Test
    void theStaffingChangedOneCellAtATimeIsTheStaffingFromScratch() {
        Roster roster = withGaps(roster());
        DefaultSolverFactory<Roster> factory = (DefaultSolverFactory<Roster>) SolverFactory.<Roster>create(
                SolverSetup.config(new SolveOptions(0, 1, 0, 0), EnvironmentMode.NO_ASSERT));
        @SuppressWarnings("unchecked")
        InnerScoreDirector<Roster, HardMediumSoftScore> director =
                (InnerScoreDirector<Roster, HardMediumSoftScore>) factory.getScoreDirectorFactory()
                        .createScoreDirectorBuilder().build();
        try (director) {
            director.setWorkingSolution(roster);
            RestaffMoves moves = new RestaffMoves();
            moves.phaseStarted(director);
            Random random = new Random(3);
            long[] weights = RestaffMoves.habitWeights(roster);
            int checked = 0;
            for (RestaffMoves.AreaDay ad : moves.areaDays()) {
                List<DutyCell> cells = ad.cells();
                RestaffMoves.Staffing staffing = new RestaffMoves.Staffing(ad, cells, roster.getCells(), weights);
                int[] choice = new int[cells.size()];
                staffing.reset(choice);
                for (int step = 0; step < 50; step++) {
                    int i = random.nextInt(cells.size());
                    int k = random.nextInt(staffing.choices(i).size());
                    long delta = staffing.delta(i, k);
                    long before = staffing.medium();
                    staffing.set(i, k);
                    choice[i] = k;
                    assertThat(staffing.medium()).isEqualTo(before + delta).isEqualTo(staffing.medium(choice));
                    long habit = 0;
                    for (int c = 0; c < cells.size(); c++) {
                        ShiftOption o = staffing.choices(c).get(choice[c]);
                        habit += o == null ? 0 : RestaffMoves.Staffing.habit(cells.get(c), o, weights);
                    }
                    assertThat(staffing.habit()).isEqualTo(habit);
                    checked++;
                }
            }
            assertThat(checked).isPositive();
        }
    }

    @Test
    void theSearchKeepsTheScoreRightWithTheMove() {
        MoveCounts counts = solve(3000, EnvironmentMode.FULL_ASSERT);
        assertThat(counts.all(MoveCounts.Kind.RESTAFF)[0]).isPositive();
        assertThat(counts.toString()).contains(", restaff ");
    }

    @Test
    void theSearchTakesTheMoveAndItLowersTheMediumScore() {
        MoveCounts counts = solve(50_000, EnvironmentMode.NO_ASSERT);
        assertThat(counts.all(MoveCounts.Kind.RESTAFF)[2]).isPositive();
    }

    @Test
    void theSameSeedGivesTheSamePlanWithTheMove() {
        Roster first = roster();
        solve(first, 20_000, EnvironmentMode.NO_ASSERT);
        Roster second = roster();
        solve(second, 20_000, EnvironmentMode.NO_ASSERT);
        assertThat(ids(second)).isEqualTo(ids(first)).isNotEqualTo(ids(roster()));
    }

    private static MoveCounts solve(long moves, EnvironmentMode mode) {
        return solve(roster(), moves, mode);
    }

    private static MoveCounts solve(Roster roster, long moves, EnvironmentMode mode) {
        DefaultSolver<Roster> solver = (DefaultSolver<Roster>) SolverFactory.<Roster>create(SolverSetup.config(
                new SolveOptions(1, 600, 0, moves), mode, true, true)).buildSolver();
        withGaps(roster);
        MoveCounts counts = new MoveCounts();
        roster.setMoveCounts(counts);
        solver.addPhaseLifecycleListener(counts);
        Roster best = solver.solve(roster);
        for (int i = 0; i < roster.getCells().size(); i++) {
            roster.getCells().get(i).setShift(best.getCells().get(i).getShift());
        }
        return counts;
    }

    private static List<String> ids(Roster roster) {
        return roster.getCells().stream().map(c -> c.getShift() == null ? "-" : c.getShift().getId()).toList();
    }

    /** The plan with every fourth duty taken out again, as StaffingBenchmarkTest#coldSolve. */
    private static Roster withGaps(Roster roster) {
        int n = 0;
        for (DutyCell c : roster.getCells()) {
            if (!c.isPinned() && c.isInMonth() && c.isWork() && n++ % 4 == 3) {
                c.setShift(null);
            }
        }
        return roster;
    }

    /** The small month with fixed dips (see StaffingBenchmarkTest#withFixedDips), from the start plan. */
    private static Roster roster() {
        Roster roster = new RosterBuilder(StaffingBenchmarkTest.withFixedDips(Fixtures.input(Fixtures.SMALL))).build();
        InitialRoster.fill(roster);
        return roster;
    }
}
