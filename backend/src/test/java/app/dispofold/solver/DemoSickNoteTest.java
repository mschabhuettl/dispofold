package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import app.dispofold.model.Absence;
import app.dispofold.model.Candidate;
import app.dispofold.model.CoverageGap;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;

/** On the demo month: a sick note on a working day opens a gap, and the list of who can take it is not empty. */
class DemoSickNoteTest {

    private static final Logger LOG = Logger.getLogger(DemoSickNoteTest.class);

    @Test
    void aSickNoteOnAWorkingDayOpensAGapSomebodyCanTake() {
        PlanningInput base = Fixtures.input(Fixtures.DEMO);
        Roster start = new RosterBuilder(base).build();
        InitialRoster.fill(start);
        List<PlanAssignment> plan = RosterAnalyzer.assignments(start);
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        // Wednesday 13 January 2027, a working day
        LocalDate day = LocalDate.of(2027, 1, 13);
        PlanAssignment duty = plan.stream().filter(a -> a.date().equals(day) && a.shiftId() != null && !a.pinned())
                .findFirst().orElseThrow();
        ShiftType shift = base.dataset().shifts().stream().filter(s -> s.id().equals(duty.shiftId())).findFirst()
                .orElseThrow();
        LocalDateTime from = day.atTime(shift.start());
        LocalDateTime to = shift.end().isAfter(shift.start()) ? day.atTime(shift.end())
                : day.plusDays(1).atTime(shift.end());

        // as the sick note leaves it: the absence in the period, the cell free
        Period p = base.period();
        List<Absence> absences = new ArrayList<>(p.absences());
        absences.add(new Absence(duty.personId(), day, "K"));
        Period sick = new Period(p.month(), absences, p.wishes(), p.fixed(), p.previousDuties());
        List<PlanAssignment> freed = plan.stream()
                .map(a -> a == duty ? new PlanAssignment(a.personId(), day, null, false, false) : a).toList();
        PlanningInput after = new PlanningInput(base.dataset(), sick, base.rules(), freed);
        double before = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(base, plan)).uncoveredHours();
        PlanAnalysis analysis = facade.analyze(after);

        assertThat(analysis.uncoveredHours()).isGreaterThan(before);
        assertThat(analysis.constraints()).noneSatisfy(c -> {
            assertThat(c.id()).isEqualTo(ConstraintCatalog.ABSENCE);
            assertThat(c.matches()).isPositive();
        });
        CoverageGap gap = analysis.gaps().stream().filter(g -> g.areaId().equals(shift.areaId())
                && g.from().isBefore(to) && g.to().isAfter(from)).findFirst().orElseThrow();
        List<Candidate> candidates = facade.candidates(after, shift.areaId(), gap.from(), gap.to());
        assertThat(candidates).isNotEmpty().noneMatch(c -> c.personId().equals(duty.personId()));
        LOG.infof("Demo sick note on %s (%s): gap %s-%s, %d candidates (%d only by hand)", day, shift.id(), gap.from(),
                gap.to(), candidates.size(), candidates.stream().filter(Candidate::onRequest).count());
    }
}
