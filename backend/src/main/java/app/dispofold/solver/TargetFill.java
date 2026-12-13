package app.dispofold.solver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.impl.score.director.AbstractScoreDirector;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * After a planning, on its plan: a person more than the target tolerance under the scaled target gets a duty on a
 * free day, the one that leaves the score best among those that make neither the hard nor the medium score worse
 * (no demand section above the maximum, within the hard rules; part of the duty may lie outside every section), the
 * person furthest beyond the tolerance first, until nobody is beyond it or no such duty is left. The score alone
 * takes these duties out: a duty between minimum and maximum costs overMinimum for each of its hours, while the
 * hours inside the tolerance cost nothing on targetHours and those just beyond it little, so a longer search ends
 * with more people far under their target than a shorter one where the minimum of their areas cannot give them
 * their target. The final pass does not take such a duty out again ({@link FinalPass#belowTolerance}). A person who
 * got a duty may then lie so far inside the tolerance that a shorter shift on another of their duties, or a free day
 * there, betters the plan, and such a shorter shift can let others work shorter too or leave room for a duty: after
 * the duties every shorter shift of the area or free day on any duty that betters the plan is taken as the final
 * pass would take it, and then the people beyond the tolerance get duties again, until neither changes the plan.
 * Outside the solver, which keeps only a plan that scores better. Deterministic: the same plan gets the same
 * duties. With a budget the first duties are always given, and the shorter shifts and the duties after them (the
 * first sweep over all duties first) only for that long after them, each change whole: a plan cut there is the one
 * after the last change taken.
 */
final class TargetFill {

    private TargetFill() {
    }

    /**
     * What a fill did: the duties it gave, and whether the budget ended it before the shorter shifts and the duties
     * after them were done.
     */
    record Result(int given, boolean cut) {
    }

    /** Gives the duties, sets the score of the roster and returns how many it gave. */
    static int fill(Roster roster, ScoreExplainer explainer) {
        return fill(roster, explainer, Long.MAX_VALUE, System::currentTimeMillis).given();
    }

    /**
     * As {@link #fill(Roster, ScoreExplainer)}, but the shorter shifts and the duties after the first ones only for
     * {@code budget} milliseconds of {@code clock} from the end of the first ones ({@link Long#MAX_VALUE}: no limit).
     */
    static Result fill(Roster roster, ScoreExplainer explainer, long budget, LongSupplier clock) {
        Map<Staff, Integer> minutes = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth()) {
                minutes.merge(c.getStaff(), c.getCountedMinutes(), Integer::sum);
            }
        }
        if (roster.getStaff().stream().noneMatch(s -> beyond(s, minutes) > 0)) {
            return new Result(0, false);
        }
        int given = 0;
        boolean[] cut = {false};
        long[] deadline = {Long.MAX_VALUE};
        BooleanSupplier late = () -> budget != Long.MAX_VALUE && clock.getAsLong() >= deadline[0];
        try (AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director = explainer.matchDirector()) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore score = director.calculateScore().raw();
            for (boolean later = false; ; later = true) {
                List<Staff> open = new ArrayList<>(roster.getStaff().stream().filter(s -> beyond(s, minutes) > 0)
                        .toList());
                int round = given;
                while (!open.isEmpty()) {
                    if (later && late.getAsBoolean()) {
                        cut[0] = true;
                        break;
                    }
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
                if (given == round || cut[0]) {
                    break;
                }
                if (!later && budget != Long.MAX_VALUE) {
                    deadline[0] = clock.getAsLong() + budget;
                }
                if (late.getAsBoolean()) {
                    cut[0] = true;
                    break;
                }
                // sweeps over everyone until no shorter shift or free day betters the plan; then fill again
                HardMediumSoftScore filled = score;
                HardMediumSoftScore swept;
                do {
                    swept = score;
                    for (Staff s : roster.getStaff()) {
                        score = trim(roster, director, score, s, minutes, late, cut);
                        if (cut[0]) {
                            break;
                        }
                    }
                } while (!cut[0] && score.compareTo(swept) > 0);
                if (cut[0] || score.equals(filled)) {
                    break;
                }
                if (late.getAsBoolean()) {
                    cut[0] = true;
                    break;
                }
            }
            roster.setScore(score);
        }
        return new Result(given, cut[0]);
    }

    /**
     * Takes, best first, each shorter shift of the area or free day on the person's duties that betters the score and
     * that the final pass would take ({@link FinalPass#belowTolerance}), until none is left or {@code late} says the
     * time is up (then {@code cut} is set); returns the score.
     */
    private static HardMediumSoftScore trim(Roster roster,
            AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director, HardMediumSoftScore score, Staff s,
            Map<Staff, Integer> minutes, BooleanSupplier late, boolean[] cut) {
        while (true) {
            if (late.getAsBoolean()) {
                cut[0] = true;
                return score;
            }
            DutyCell cell = null;
            Move<Roster> best = null;
            HardMediumSoftScore bestScore = score;
            for (DutyCell c : roster.getCells()) {
                if (c.getStaff() != s || !c.isInMonth() || c.isPinned() || !c.isWork()) {
                    continue;
                }
                List<ShiftOption> tries = new ArrayList<>();
                tries.add(null);
                for (ShiftOption o : c.getOptions()) {
                    if (!o.isCompRest() && o.getAreaId().equals(c.getShift().getAreaId())
                            && o.getDurationMinutes() < c.getShift().getDurationMinutes()) {
                        tries.add(o);
                    }
                }
                for (ShiftOption o : tries) {
                    Move<Roster> change = Moves.change(MergeMoves.SHIFT, c, o);
                    HardMediumSoftScore after = director.executeTemporaryMove(change, false).raw();
                    if (after.compareTo(bestScore) > 0
                            && !(FinalPass.softOnly(score, after) && FinalPass.belowTolerance(c, o, minutes))) {
                        cell = c;
                        best = change;
                        bestScore = after;
                    }
                }
            }
            if (best == null) {
                return score;
            }
            int before = cell.getCountedMinutes();
            director.executeMove(best);
            score = director.calculateScore().raw();
            minutes.merge(s, cell.getCountedMinutes() - before, Integer::sum);
        }
    }

    /** Minutes the person lies under the scaled target beyond the tolerance. */
    private static int beyond(Staff s, Map<Staff, Integer> minutes) {
        return Math.max(0, s.getScaledTargetMinutes() - s.getTargetToleranceMinutes() - minutes.getOrDefault(s, 0));
    }
}
