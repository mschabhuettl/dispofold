package app.dispofold.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.impl.score.director.AbstractScoreDirector;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * After a planning, on its plan, in the areas whose order of the people is strict (rule areaPriorityFirst): a duty of
 * somebody goes whole (same day, same shift) to a person of a group further up who is free that day, the best such
 * change per duty when it makes the score better, round after round until none does. The search ends at its limit and
 * may leave such a duty; the rule weighs more than the other quality rules, so what stays with the later group would
 * break a hard rule for everybody before it, or open a gap. Never makes the hard or the medium score worse.
 * Deterministic without a time limit; without a strict order the plan stays untouched.
 */
final class StrictOrder {

    private StrictOrder() {
    }

    /**
     * Hands the duties on, sets the score of the roster and returns how many it handed on.
     *
     * @param neededOnly only duties the minimum needs, so that one given to somebody under their target (TargetFill)
     *        stays there
     * @param late asked before each duty: the time is up, the plan stays as it is then
     */
    static int apply(Roster roster, ScoreExplainer explainer, boolean neededOnly, BooleanSupplier late) {
        if (roster.getCells().stream().noneMatch(StrictOrder::behind)) {
            return 0;
        }
        Map<LocalDate, List<DutyCell>> byDate = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth() && !c.isPinned()) {
                byDate.computeIfAbsent(c.getDate(), d -> new ArrayList<>()).add(c);
            }
        }
        int handed = 0;
        try (AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director = explainer.matchDirector()) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore score = director.calculateScore().raw();
            for (boolean taken = true; taken; ) {
                taken = false;
                for (DutyCell c : roster.getCells()) {
                    if (late.getAsBoolean()) {
                        taken = false;
                        break;
                    }
                    if (!behind(c) || neededOnly && director.executeTemporaryMove(
                            Moves.change(MergeMoves.SHIFT, c, null), false).raw().mediumScore() >= score.mediumScore()) {
                        continue;
                    }
                    Move<Roster> best = null;
                    HardMediumSoftScore bestScore = score;
                    for (DutyCell r : byDate.get(c.getDate())) {
                        if (r.getShift() != null || r.getAbsenceCode() != null
                                || !r.getOptions().contains(c.getShift())
                                || r.getStaff().strictPlace(c.getAreaId()) >= c.getStaff().strictPlace(c.getAreaId())) {
                            continue;
                        }
                        Move<Roster> hand = Moves.compose(Moves.change(MergeMoves.SHIFT, c, null),
                                Moves.change(MergeMoves.SHIFT, r, c.getShift()));
                        HardMediumSoftScore after = director.executeTemporaryMove(hand, false).raw();
                        if (after.compareTo(bestScore) > 0) {
                            best = hand;
                            bestScore = after;
                        }
                    }
                    if (best != null) {
                        director.executeMove(best);
                        score = director.calculateScore().raw();
                        handed++;
                        taken = true;
                    }
                }
            }
            roster.setScore(score);
        }
        return handed;
    }

    /** A duty the planning may change, of somebody with a group before theirs in the area's strict order. */
    private static boolean behind(DutyCell c) {
        return c.isInMonth() && !c.isPinned() && c.isWork() && c.getStaff().strictPlace(c.getAreaId()) > 0;
    }
}
