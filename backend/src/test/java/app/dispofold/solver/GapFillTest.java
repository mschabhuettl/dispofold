package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.dispofold.model.Absence;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** "Nur Lücken füllen": only free cells get duties, only those that close gaps, deterministically. */
class GapFillTest {

    private static PlanningInput withGaps;
    private static PlanningInput solvedInput;

    /** A solved plan of the small dataset with three duties taken out (as after sick notes). */
    @BeforeAll
    static void plan() throws Exception {
        PlanningInput input = Fixtures.input(Fixtures.SMALL);
        SolveProgress solved = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                new SolveOptions(42, 600, 0, 20_000));
        List<PlanAssignment> cells = new ArrayList<>(solved.assignments());
        int removed = 0;
        for (int i = 0; i < cells.size() && removed < 3; i++) {
            PlanAssignment a = cells.get(i);
            if (a.shiftId() != null && !a.pinned() && a.date().getDayOfMonth() == 10 + 3 * removed) {
                cells.set(i, new PlanAssignment(a.personId(), a.date(), null, false, false));
                removed++;
            }
        }
        assertThat(removed).isEqualTo(3);
        withGaps = TimefoldPlanningFacadeTest.withAssignments(input, cells);
        solvedInput = TimefoldPlanningFacadeTest.withAssignments(input, solved.assignments());
    }

    @Test
    void onlyFreeCellsGetDutiesAndEachClosesAGap() throws Exception {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        double before = facade.analyze(withGaps).uncoveredHours();
        assertThat(before).isPositive();

        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, withGaps,
                new SolveOptions(7, 600, 0, 5_000, true));

        Map<String, PlanAssignment> given = new HashMap<>();
        withGaps.assignments().forEach(a -> given.put(a.personId() + "/" + a.date(), a));
        assertThat(result.assignments()).hasSameSizeAs(withGaps.assignments());
        List<PlanAssignment> added = new ArrayList<>();
        for (PlanAssignment a : result.assignments()) {
            PlanAssignment g = given.get(a.personId() + "/" + a.date());
            assertThat(g).isNotNull();
            // the pins are the plan's, none from this solve
            assertThat(a.pinned()).isEqualTo(g.pinned());
            if (g.shiftId() != null || g.compRest()) {
                assertThat(a).isEqualTo(g);
            } else {
                // a free day stays free or gets a duty, never compensatory rest
                assertThat(a.compRest()).isFalse();
                if (a.shiftId() != null) {
                    added.add(a);
                }
            }
        }
        PlanningInput filled = TimefoldPlanningFacadeTest.withAssignments(withGaps, result.assignments());
        double after = facade.analyze(filled).uncoveredHours();
        assertThat(after).isLessThan(before);
        assertThat(added).isNotEmpty();
        // nothing beyond the gaps: without any of the new duties a gap opens again
        for (PlanAssignment a : added) {
            List<PlanAssignment> without = new ArrayList<>(result.assignments());
            without.set(without.indexOf(a), new PlanAssignment(a.personId(), a.date(), null, false, false));
            assertThat(facade.analyze(TimefoldPlanningFacadeTest.withAssignments(withGaps, without)).uncoveredHours())
                    .as("without %s", a).isGreaterThan(after);
        }
    }

    /**
     * An absence entered under Eingaben on a day with a duty (the plan still has the duty): filling gaps frees that
     * cell, and somebody else takes the duty's gap; every other duty and compensatory rest stays.
     */
    @Test
    void aDutyOnADayThatGotAnAbsenceLeavesAndItsGapIsFilled() throws Exception {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        Period p = solvedInput.period();
        PlanAssignment found = null;
        PlanningInput sick = null;
        for (PlanAssignment a : solvedInput.assignments()) {
            if (a.shiftId() == null || a.pinned() || a.date().getDayOfMonth() < 12) {
                continue;
            }
            List<Absence> absences = new ArrayList<>(p.absences());
            absences.add(new Absence(a.personId(), a.date(), "K", 12.0));
            Period withAbsence = new Period(p.month(), absences, p.wishes(), p.fixed(), p.previousDuties());
            PlanningInput candidate = new PlanningInput(solvedInput.dataset(), withAbsence, solvedInput.rules(),
                    solvedInput.assignments());
            // somebody can take the duty once the cell is free
            List<PlanAssignment> freed = solvedInput.assignments().stream()
                    .map(x -> x == a ? new PlanAssignment(a.personId(), a.date(), null, false, false) : x).toList();
            ShiftType shift = solvedInput.dataset().shifts().stream().filter(s -> s.id().equals(a.shiftId()))
                    .findFirst().orElseThrow();
            LocalDateTime from = a.date().atTime(shift.start());
            LocalDateTime to = shift.end().isAfter(shift.start()) ? a.date().atTime(shift.end())
                    : a.date().plusDays(1).atTime(shift.end());
            if (!facade.candidates(TimefoldPlanningFacadeTest.withAssignments(candidate, freed), shift.areaId(), from,
                    to).isEmpty()) {
                found = a;
                sick = candidate;
                break;
            }
        }
        assertThat(found).isNotNull();
        PlanAssignment duty = found;

        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, sick, new SolveOptions(7, 600, 0, 5_000, true));

        String areaId = areaOf(duty.shiftId());
        List<PlanAssignment> added = new ArrayList<>();
        Map<String, PlanAssignment> given = new HashMap<>();
        sick.assignments().forEach(a -> given.put(a.personId() + "/" + a.date(), a));
        for (PlanAssignment a : result.assignments()) {
            PlanAssignment g = given.get(a.personId() + "/" + a.date());
            if (a.personId().equals(duty.personId()) && a.date().equals(duty.date())) {
                assertThat(a).isEqualTo(new PlanAssignment(duty.personId(), duty.date(), null, false, false));
            } else if (g.shiftId() != null || g.compRest()) {
                assertThat(a).isEqualTo(g);
            } else if (a.shiftId() != null) {
                added.add(a);
            }
        }
        assertThat(added).anySatisfy(a -> {
            assertThat(a.date()).isEqualTo(duty.date());
            assertThat(areaOf(a.shiftId())).isEqualTo(areaId);
        });
    }

    private static String areaOf(String shiftId) {
        return solvedInput.dataset().shifts().stream().filter(s -> s.id().equals(shiftId)).findFirst().orElseThrow()
                .areaId();
    }

    @Test
    void sameSeedAndMoveLimitGiveTheSameFilledPlan() throws Exception {
        SolveOptions options = new SolveOptions(11, 600, 0, 3_000, true);
        SolveProgress first = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), withGaps, options);
        SolveProgress second = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), withGaps, options);
        assertThat(second.score()).isEqualTo(first.score());
        assertThat(second.assignments()).isEqualTo(first.assignments());
    }

    /**
     * On the demo month almost every cell is pinned while gaps are filled; a same-day swap then finds no partner and
     * Timefold's swap selector searched for one without end, so the solve never reached its limit.
     */
    @Test
    void fillingGapsOfALargePlanEndsWithinItsLimit() {
        PlanningInput input = Fixtures.input(Fixtures.DEMO);
        assertTimeoutPreemptively(Duration.ofSeconds(240), () -> {
            SolveProgress planned = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), input,
                    new SolveOptions(1, 600, 0, 20_000));
            SolveProgress filled = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(),
                    TimefoldPlanningFacadeTest.withAssignments(input, planned.assignments()),
                    new SolveOptions(1, 600, 0, 5_000, true));
            assertThat(filled.finished()).isTrue();
        });
    }
}
