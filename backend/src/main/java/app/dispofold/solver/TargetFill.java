package app.dispofold.solver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.impl.score.director.AbstractScoreDirector;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * After a planning, on its plan: a person more than the target tolerance under the scaled target gets a duty on a
 * free day, the one that leaves the score best among those that make neither the hard nor the medium score worse
 * (inside the demand up to the maximum, within the hard rules), the person furthest beyond the tolerance first,
 * until nobody is beyond it or no such duty is left. The score alone takes these duties out: a duty between minimum
 * and maximum costs overMinimum for each of its hours, while the hours inside the tolerance cost nothing on
 * targetHours and those just beyond it little, so a longer search ends with more people far under their target than
 * a shorter one where the minimum of their areas cannot give them their target. The final pass does not take such a
 * duty out again ({@link FinalPass#belowTolerance}). Outside the solver, which keeps only a plan that scores better.
 * Deterministic: the same plan gets the same duties.
 */
final class TargetFill {

    private TargetFill() {
    }

    /** Gives the duties, sets the score of the roster and returns how many it gave. */
    static int fill(Roster roster, ScoreExplainer explainer) {
        Map<Staff, Integer> minutes = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth()) {
                minutes.merge(c.getStaff(), c.getCountedMinutes(), Integer::sum);
            }
        }
        List<Staff> open = new ArrayList<>(roster.getStaff().stream().filter(s -> beyond(s, minutes) > 0).toList());
        if (open.isEmpty()) {
            return 0;
        }
        int given = 0;
        try (AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director = explainer.matchDirector()) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore score = director.calculateScore().raw();
            while (!open.isEmpty()) {
                Staff s = open.stream().max(Comparator.<Staff>comparingInt(p -> beyond(p, minutes))
                        .thenComparing(Staff::getId, Comparator.reverseOrder())).orElseThrow();
                DutyCell cell = null;
                Move<Roster> best = null;
                HardMediumSoftScore bestScore = null;
                for (DutyCell c : roster.getCells()) {
                    if (c.getStaff() != s || !c.isInMonth() || c.isPinned() || c.getShift() != null
                            || c.getAbsenceCode() != null) {
                        continue;
                    }
                    for (ShiftOption o : c.getOptions()) {
                        if (o.isCompRest()) {
                            continue;
                        }
                        Move<Roster> duty = Moves.change(MergeMoves.SHIFT, c, o);
                        HardMediumSoftScore after = director.executeTemporaryMove(duty, false).raw();
                        if (after.hardScore() >= score.hardScore() && after.mediumScore() >= score.mediumScore()
                                && (bestScore == null || after.compareTo(bestScore) > 0)) {
                            cell = c;
                            best = duty;
                            bestScore = after;
                        }
                    }
                }
                if (best == null) {
                    open.remove(s);
                    continue;
                }
                int before = cell.getCountedMinutes();
                director.executeMove(best);
                score = director.calculateScore().raw();
                minutes.merge(s, cell.getCountedMinutes() - before, Integer::sum);
                given++;
                if (beyond(s, minutes) == 0) {
                    open.remove(s);
                }
            }
            roster.setScore(score);
        }
        return given;
    }

    /** Minutes the person lies under the scaled target beyond the tolerance. */
    private static int beyond(Staff s, Map<Staff, Integer> minutes) {
        return Math.max(0, s.getScaledTargetMinutes() - s.getTargetToleranceMinutes() - minutes.getOrDefault(s, 0));
    }
}
