package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.Test;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.phase.custom.CustomPhaseConfig;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.impl.score.director.InnerScoreDirector;
import ai.timefold.solver.core.impl.solver.DefaultSolverFactory;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * People bound to one area whose scaled targets lie above the area's minimum ({@link BoundArea}): the score alone
 * takes the duties between minimum and maximum that hold them inside the target tolerance, and after a planning they
 * get such duties ({@link TargetFill}), which the final pass leaves in the plan.
 */
class BoundAreaTest {

    private static final LocalDate DAY = LocalDate.of(2027, 1, 15);

    private static PlanningInput input() {
        return BoundArea.add(Fixtures.input(Fixtures.SMALL));
    }

    @Test
    void theScaledTargetsOfTheBoundPeopleLieAFifthAboveTheMinimumOfTheirAreaAndTheMaximumHasRoomForThem() {
        PlanningInput input = input();
        Roster roster = new RosterBuilder(input).build();
        List<Staff> bound = roster.getStaff().stream().filter(BoundArea::bound).toList();
        assertThat(bound).hasSize(BoundArea.PEOPLE);
        assertThat(input.dataset().people().stream().filter(p -> p.areaIds().equals(List.of(BoundArea.AREA))))
                .hasSize(BoundArea.PEOPLE).allSatisfy(p -> assertThat(p.weeklyHours()).isLessThan(30));
        assertThat(BoundArea.ratio(roster)).isBetween(1.17, 1.23);
        long maximum = roster.getSegments().stream().filter(s -> s.areaId().equals(BoundArea.AREA))
                .mapToLong(s -> s.upper() * s.minutes()).sum();
        assertThat(bound.stream().mapToLong(Staff::getScaledTargetMinutes).sum()).isLessThan(maximum);
    }

    /**
     * The score probe: a person 3 hours under the scaled target holds a duty of 10 hours between minimum and maximum.
     * Without it the plan is better, 80000 on overMinimum (10 person hours) against 8000 on targetHours (5 hours
     * beyond the tolerance of 8, 20 quarter hours squared times 20), so a search by the score alone takes it. The
     * final pass refuses the change, and where the search took the duty the person gets one again after the
     * planning; a person who stays inside the tolerance without the duty gets none.
     */
    @Test
    void takingADutyAboveTheMinimumFromAPersonUnderTheTargetBettersTheScoreAndThePersonGetsADutyAgain() {
        Roster roster = new RosterBuilder(input()).build();
        InitialRoster.fill(roster);
        List<Staff> bound = roster.getStaff().stream().filter(BoundArea::bound).toList();
        Staff person = bound.get(0);
        // the area on the day: an early and a late duty cover the minimum, the person's duty lies above it
        bound.forEach(s -> cell(roster, s, DAY).setShift(null));
        set(roster, bound.get(1), DAY, "BA-F");
        set(roster, bound.get(2), DAY, "BA-S");
        // the last duty of a block of three, so that the block rules do not count the day
        for (int d = -3; d <= 2; d++) {
            set(roster, person, DAY.plusDays(d), d == -2 || d == -1 ? "BA-F" : d == 0 ? "BA-M" : null);
        }
        DutyCell duty = cell(roster, person, DAY);
        assertThat(duty.getCountedMinutes()).isEqualTo(600);
        int with = counted(roster, person);
        person.setScaledTargetMinutes(with + 180);

        ScoreExplainer explainer = new ScoreExplainer();
        ScoreExplainer.Explanation held = explainer.explain(roster);
        assertThat(FinalPass.belowTolerance(duty, null, Map.of(person, with))).as("the final pass refuses").isTrue();
        duty.setShift(null);
        ScoreExplainer.Explanation taken = explainer.explain(roster);
        assertThat(soft(taken, ConstraintCatalog.OVER_MINIMUM) - soft(held, ConstraintCatalog.OVER_MINIMUM))
                .isEqualTo(80_000);
        assertThat(soft(taken, ConstraintCatalog.TARGET_HOURS) - soft(held, ConstraintCatalog.TARGET_HOURS))
                .isEqualTo(-8_000);
        assertThat(FinalPass.softOnly(held.score(), taken.score())).isTrue();
        assertThat(taken.score().softScore() - held.score().softScore()).isEqualTo(72_000);

        // inside the tolerance without the duty: nothing for the person
        person.setScaledTargetMinutes(with - 600 + 420);
        TargetFill.fill(roster, explainer);
        assertThat(counted(roster, person)).isEqualTo(with - 600);

        // 13 hours under the scaled target without it: a duty again, and the final pass refuses to take that one
        person.setScaledTargetMinutes(with + 180);
        HardMediumSoftScore before = explainer.score(roster);
        List<DutyCell> free = roster.getCells().stream().filter(c -> c.getStaff() == person && c.isInMonth()
                && !c.isWork()).toList();
        assertThat(TargetFill.fill(roster, explainer)).isPositive();
        assertThat(counted(roster, person)).isGreaterThanOrEqualTo(person.getScaledTargetMinutes()
                - person.getTargetToleranceMinutes());
        assertThat(roster.getScore()).isEqualTo(explainer.score(roster));
        assertThat(roster.getScore().hardScore()).isEqualTo(before.hardScore());
        assertThat(roster.getScore().mediumScore()).isEqualTo(before.mediumScore());
        Map<Staff, Integer> minutes = Map.of(person, counted(roster, person));
        assertThat(free.stream().filter(DutyCell::isWork)).isNotEmpty()
                .allSatisfy(c -> assertThat(FinalPass.belowTolerance(c, null, minutes)).isTrue());
    }

    /**
     * A plan from which the score alone took every duty of the bound people that it betters only the soft score to
     * take, as a long search does, after the final pass as a planning runs it: people end beyond the tolerance. After
     * the planning nobody of them is, the hard and the medium score are as before, a second time gives nothing. A
     * person who got a duty can lie so far inside the tolerance with it that a shorter shift on another of their
     * duties betters the plan without taking them beyond the tolerance again; the fill takes such a shift itself, so
     * the analysis of the shorter shifts finds no better one afterwards and a final pass changes nothing.
     */
    @Test
    void whereTheScoreAloneTookTheDutiesAboveTheMinimumNobodyStaysBeyondTheTolerance() {
        Roster eroded = eroded();
        assertThat(BoundArea.belowTolerance(eroded)).isGreaterThanOrEqualTo(BoundArea.PEOPLE / 2);
        Roster roster = SolverFactory.<Roster>create(finalPass()).buildSolver().solve(eroded);
        assertThat(BoundArea.belowTolerance(roster)).isPositive();

        ScoreExplainer explainer = new ScoreExplainer();
        HardMediumSoftScore before = explainer.score(roster);
        int given = TargetFill.fill(roster, explainer);
        assertThat(given).isPositive();
        assertThat(BoundArea.belowTolerance(roster)).isZero();
        assertThat(roster.getScore()).isEqualTo(explainer.score(roster));
        assertThat(roster.getScore().hardScore()).isEqualTo(before.hardScore());
        assertThat(roster.getScore().mediumScore()).isEqualTo(before.mediumScore());
        assertThat(roster.getScore().softScore()).isLessThan(before.softScore());
        assertThat(ShorterShiftProbe.analyse(roster, explainer).lengths()).allSatisfy(l -> {
            assertThat(l.shorter()).doesNotContainKey(ShorterShiftProbe.BETTER);
            assertThat(l.drop()).doesNotContainKey(ShorterShiftProbe.BETTER);
        });
        assertThat(TargetFill.fill(roster, explainer)).isZero();

        List<ShiftOption> shifts = roster.getCells().stream().map(DutyCell::getShift).toList();
        Roster passed = SolverFactory.<Roster>create(finalPass()).buildSolver().solve(roster);
        assertThat(passed.getCells().stream().map(DutyCell::getShift).toList()).isEqualTo(shifts);
        assertThat(BoundArea.belowTolerance(passed)).isZero();
    }

    /** The same through a planning: its plan has nobody of the bound people beyond the tolerance. */
    @Test
    void aPlanningLeavesNobodyOfTheBoundPeopleBeyondTheTolerance() throws Exception {
        PlanningInput input = input();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(1, 600, 0, 100_000));
        Roster solved = new RosterBuilder(TimefoldPlanningFacadeTest.withAssignments(input, result.assignments()),
                true).build();
        assertThat(BoundArea.belowTolerance(solved)).isZero();
        assertThat(result.hardViolations()).isZero();
    }

    /** The start plan without the duties of the bound people whose taking betters the soft score only. */
    private static Roster eroded() {
        Roster roster = new RosterBuilder(input()).build();
        InitialRoster.fill(roster);
        InnerScoreDirector<Roster, HardMediumSoftScore> director = director(roster);
        HardMediumSoftScore score = director.calculateScore().raw();
        for (DutyCell c : roster.getCells()) {
            if (!BoundArea.bound(c.getStaff()) || !c.isInMonth() || c.isPinned() || !c.isWork()) {
                continue;
            }
            var take = Moves.change(MergeMoves.SHIFT, c, null);
            HardMediumSoftScore after = director.executeTemporaryMove(take, false).raw();
            if (FinalPass.softOnly(score, after) && after.compareTo(score) > 0) {
                director.executeMove(take);
                score = director.calculateScore().raw();
            }
        }
        return roster;
    }

    /** A solver that runs the final pass only. */
    private static SolverConfig finalPass() {
        SolverConfig config = SolverSetup.config(new SolveOptions(1, 600, 0, 1), EnvironmentMode.NO_ASSERT);
        config.setPhaseConfigList(List.of(new CustomPhaseConfig().withCustomPhaseCommandClassList(
                List.of(FinalPass.class))));
        return config;
    }

    private static long soft(ScoreExplainer.Explanation explanation, String constraintId) {
        return explanation.total(constraintId).score().softScore();
    }

    private static DutyCell cell(Roster roster, Staff s, LocalDate day) {
        return roster.getCells().stream().filter(c -> c.getStaff() == s && c.getDate().equals(day)).findFirst()
                .orElseThrow();
    }

    private static void set(Roster roster, Staff s, LocalDate day, String shiftId) {
        DutyCell c = cell(roster, s, day);
        c.setShift(shiftId == null ? null : c.getOptions().stream().filter(o -> o.getId().equals(shiftId)).findFirst()
                .orElseThrow());
    }

    private static int counted(Roster roster, Staff s) {
        return roster.getCells().stream().filter(c -> c.isInMonth() && c.getStaff() == s)
                .mapToInt(DutyCell::getCountedMinutes).sum();
    }

    private static InnerScoreDirector<Roster, HardMediumSoftScore> director(Roster roster) {
        var factory = ((DefaultSolverFactory<Roster>) SolverFactory.<Roster>create(SolverSetup.config(
                new SolveOptions(0, 1, 0, 0), EnvironmentMode.NO_ASSERT))).getScoreDirectorFactory();
        @SuppressWarnings("unchecked")
        InnerScoreDirector<Roster, HardMediumSoftScore> director =
                (InnerScoreDirector<Roster, HardMediumSoftScore>) factory.createScoreDirectorBuilder().build();
        director.setWorkingSolution(roster);
        return director;
    }
}
