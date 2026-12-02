package app.dispofold.solver;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import app.dispofold.model.ShorterShifts;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.impl.score.director.AbstractScoreDirector;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * Tries on a finished plan, duty by duty with the rest as it is, each shorter shift of the duty's area and no duty,
 * and sorts each try by what keeps it out ({@link ShorterShifts}). Changes nothing.
 */
final class ShorterShiftProbe {

    static final String NOT_SELECTABLE = "notSelectable";
    static final String GAP = "gap";
    static final String HARD = "hard";
    static final String MEDIUM_WORSE = "mediumWorse";
    static final String SOFT_WORSE = "softWorse";
    static final String EQUAL = "equal";
    static final String TARGET = "target";
    static final String BETTER = "better";
    static final String NONE = "none";

    /** The outcomes from worst to best, for the best try of a duty. */
    private static final List<String> RANK = List.of(NOT_SELECTABLE, GAP, HARD, MEDIUM_WORSE, SOFT_WORSE, EQUAL,
            TARGET, BETTER);

    private static final String[] LENGTHS = { "<8", "8-10", "10-12", "12+" };

    private ShorterShiftProbe() {
    }

    static ShorterShifts analyse(Roster roster, ScoreExplainer explainer) {
        Map<String, Counts> byLength = new LinkedHashMap<>();
        for (String l : LENGTHS) {
            byLength.put(l, new Counts());
        }
        try (AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director = explainer.matchDirector()) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore base = director.calculateScore().raw();
            Map<String, HardMediumSoftScore> before = totals(director);
            Map<Staff, Integer> minutes = new HashMap<>();
            for (DutyCell c : roster.getCells()) {
                if (c.isInMonth()) {
                    minutes.merge(c.getStaff(), c.getCountedMinutes(), Integer::sum);
                }
            }
            for (DutyCell c : roster.getCells()) {
                if (!c.isInMonth() || !c.isWork()) {
                    continue;
                }
                ShiftOption now = c.getShift();
                Counts counts = byLength.get(length(now.getDurationMinutes()));
                if (c.isPinned()) {
                    counts.pinned++;
                    continue;
                }
                counts.duties++;
                String best = NONE;
                HardMediumSoftScore bestScore = null;
                Map<String, HardMediumSoftScore> bestTotals = null;
                for (ShiftOption o : roster.getShiftOptions()) {
                    if (o.isCompRest() || !now.getAreaId().equals(o.getAreaId())
                            || o.getDurationMinutes() >= now.getDurationMinutes()) {
                        continue;
                    }
                    String outcome = NOT_SELECTABLE;
                    Map<String, HardMediumSoftScore> after = new HashMap<>();
                    HardMediumSoftScore score = null;
                    if (c.getOptions().contains(o)) {
                        score = score(director, c, o, after);
                        outcome = outcome(base, score, before, after, counts, c, o, minutes);
                    }
                    counts.shorter.merge(outcome, 1, Integer::sum);
                    if (best.equals(NONE) || RANK.indexOf(outcome) > RANK.indexOf(best)) {
                        best = outcome;
                    }
                    if (score != null && !outcome.equals(GAP) && !outcome.equals(HARD)
                            && (bestScore == null || score.compareTo(bestScore) > 0)) {
                        bestScore = score;
                        bestTotals = after;
                    }
                }
                counts.best.merge(best, 1, Integer::sum);
                if (bestTotals != null) {
                    for (String id : ids(before, bestTotals)) {
                        long d = get(bestTotals, id).softScore() - get(before, id).softScore();
                        if (d != 0) {
                            counts.softDelta.merge(id, d, Long::sum);
                        }
                    }
                }
                Map<String, HardMediumSoftScore> after = new HashMap<>();
                counts.drop.merge(outcome(base, score(director, c, null, after), before, after, counts, c, null,
                        minutes), 1,
                        Integer::sum);
            }
        }
        List<ShorterShifts.Length> lengths = new ArrayList<>();
        byLength.forEach((l, c) -> lengths.add(new ShorterShifts.Length(l, c.duties, c.pinned, c.shorter, c.best,
                c.drop, c.hardBy, c.worseBy, c.softDelta)));
        return new ShorterShifts(lengths);
    }

    private static String length(int minutes) {
        return minutes < 480 ? LENGTHS[0] : minutes < 600 ? LENGTHS[1] : minutes < 720 ? LENGTHS[2] : LENGTHS[3];
    }

    /** The score with the cell on the shift (null: no duty), and the constraint totals then into {@code after}. */
    private static HardMediumSoftScore score(AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director,
            DutyCell c, ShiftOption o, Map<String, HardMediumSoftScore> after) {
        return director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, c, o), view -> after.putAll(
                totals(director)), false).raw();
    }

    /**
     * The outcome of a try of the shift {@code o} in the cell; a hard or worse one also counted by the constraint with
     * the largest loss. A better one the final pass holds for the target ({@link FinalPass#belowTolerance}) is
     * {@link #TARGET}.
     */
    private static String outcome(HardMediumSoftScore base, HardMediumSoftScore score,
            Map<String, HardMediumSoftScore> before, Map<String, HardMediumSoftScore> after, Counts counts,
            DutyCell c, ShiftOption o, Map<Staff, Integer> minutes) {
        if (get(after, ConstraintCatalog.DEMAND).mediumScore() < get(before, ConstraintCatalog.DEMAND).mediumScore()) {
            return GAP;
        }
        if (score.hardScore() < base.hardScore()) {
            counts.hardBy.merge(largestLoss(before, after, 0), 1, Integer::sum);
            return HARD;
        }
        int compared = score.compareTo(base);
        if (compared > 0) {
            return FinalPass.softOnly(base, score) && FinalPass.belowTolerance(c, o, minutes) ? TARGET : BETTER;
        }
        if (compared == 0) {
            return EQUAL;
        }
        boolean medium = score.mediumScore() < base.mediumScore();
        counts.worseBy.merge(largestLoss(before, after, medium ? 1 : 2), 1, Integer::sum);
        return medium ? MEDIUM_WORSE : SOFT_WORSE;
    }

    /** The constraint whose score on the level (0 hard, 1 medium, 2 soft) dropped most. */
    private static String largestLoss(Map<String, HardMediumSoftScore> before, Map<String, HardMediumSoftScore> after,
            int level) {
        String worst = null;
        long loss = 0;
        for (String id : ids(before, after)) {
            long d = level(get(after, id), level) - level(get(before, id), level);
            if (d < loss) {
                loss = d;
                worst = id;
            }
        }
        return worst;
    }

    private static long level(HardMediumSoftScore s, int level) {
        return level == 0 ? s.hardScore() : level == 1 ? s.mediumScore() : s.softScore();
    }

    private static List<String> ids(Map<String, HardMediumSoftScore> a, Map<String, HardMediumSoftScore> b) {
        TreeMap<String, Boolean> ids = new TreeMap<>();
        a.keySet().forEach(id -> ids.put(id, true));
        b.keySet().forEach(id -> ids.put(id, true));
        return new ArrayList<>(ids.keySet());
    }

    private static HardMediumSoftScore get(Map<String, HardMediumSoftScore> totals, String id) {
        return totals.getOrDefault(id, HardMediumSoftScore.ZERO);
    }

    private static Map<String, HardMediumSoftScore> totals(
            AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director) {
        Map<String, HardMediumSoftScore> totals = new HashMap<>();
        director.getConstraintMatchTotalMap().forEach((ref, total) -> totals.put(ref.id(), total.getScore()));
        return totals;
    }

    private static final class Counts {
        int duties;
        int pinned;
        final Map<String, Integer> shorter = new TreeMap<>();
        final Map<String, Integer> best = new TreeMap<>();
        final Map<String, Integer> drop = new TreeMap<>();
        final Map<String, Integer> hardBy = new TreeMap<>();
        final Map<String, Integer> worseBy = new TreeMap<>();
        final Map<String, Long> softDelta = new TreeMap<>();
    }
}
