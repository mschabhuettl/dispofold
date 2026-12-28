package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import app.dispofold.model.Period;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PreviousDuty;
import app.dispofold.planning.PlanningInput;

import org.junit.jupiter.api.Test;

/** A night duty of the last day of the previous month covers the first morning of the month, once (invented data). */
class MonthEdgeCoverTest {

    private static PlanAnalysis analyze(boolean withPrevious) {
        PlanningInput base = TwoDayHandOverTest.scenario();
        Period p = base.period();
        Period changed = new Period(p.month(), p.absences(), p.wishes(), p.fixed(),
                withPrevious ? List.of(new PreviousDuty("Z1", LocalDate.of(2026, 12, 31), "ZZ-N")) : List.of());
        return new TimefoldPlanningFacade()
                .analyze(new PlanningInput(base.dataset(), changed, base.rules(), List.of()));
    }

    @Test
    void theHoursAfterMidnightCoverTheMorningOfTheFirstExactlyOnce() {
        PlanAnalysis without = analyze(false);
        PlanAnalysis with = analyze(true);
        // the early window of the first starts at 06:00, the night ends at 06:30: half an hour less uncovered
        assertThat(without.uncoveredHours() - with.uncoveredHours()).isEqualTo(0.5);
        assertThat(with.gaps().get(0).from().toString()).isEqualTo("2027-01-01T06:30");
        assertThat(without.gaps().get(0).from().toString()).isEqualTo("2027-01-01T06:00");
        assertThat(with.overstaffedHours()).isEqualTo(without.overstaffedHours());
    }
}
