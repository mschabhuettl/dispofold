package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import app.dispofold.model.FixedAssignment;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;

/** The analysis of a plan scores the cells the plan stores. */
class StoredCellsAnalysedTest {

    @Test
    void anUnpinnedCellOnADayWithADifferentFixedDutyIsScoredAsStored() throws Exception {
        assertScoredAsStored(1);
    }

    @Test
    void anUnpinnedFreeCellOnADayWithAFixedDutyIsScoredFree() throws Exception {
        assertScoredAsStored(-1);
    }

    /** Stored cell: the area's shift with this index, or free for -1; the fixed duty is the area's first shift. */
    private static void assertScoredAsStored(int storedShift) throws Exception {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        String person = base.dataset().people().get(0).id();
        String area = base.dataset().people().get(0).areaIds().get(0);
        List<ShiftType> shifts = base.dataset().shifts().stream().filter(s -> s.areaId().equals(area)).toList();
        LocalDate day = base.period().month().atDay(10);
        Period p = base.period();
        List<FixedAssignment> fixed = new ArrayList<>(p.fixed());
        fixed.removeIf(f -> f.personId().equals(person) && f.date().equals(day));
        fixed.add(new FixedAssignment(person, day, shifts.get(0).id()));
        Period period = new Period(p.month(), p.absences().stream()
                .filter(a -> !(a.personId().equals(person) && a.date().equals(day))).toList(), p.wishes(), fixed,
                p.previousDuties());
        // the stored plan has another shift there, not pinned (an imported plan, or pins released)
        PlanAssignment stored = new PlanAssignment(person, day,
                storedShift < 0 ? null : shifts.get(storedShift).id(), false, false);
        PlanningInput input = new PlanningInput(base.dataset(), period, base.rules(), List.of(stored));
        DutyCell cell = new RosterBuilder(input, true).build().getCells().stream()
                .filter(c -> c.getStaff().getId().equals(person) && c.getDate().equals(day)).findFirst().orElseThrow();
        String scored = cell.getShift() == null ? null : cell.getShift().getId();
        assertThat(scored).isEqualTo(stored.shiftId());
    }
}
