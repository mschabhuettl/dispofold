package app.dispofold.solver;

import java.util.IdentityHashMap;
import java.util.Map;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.impl.heuristic.selector.move.generic.SelectorBasedChangeMove;
import ai.timefold.solver.core.impl.heuristic.selector.move.generic.SelectorBasedSwapMove;
import ai.timefold.solver.core.impl.localsearch.scope.LocalSearchStepScope;
import ai.timefold.solver.core.impl.phase.event.PhaseLifecycleListenerAdapter;
import ai.timefold.solver.core.impl.phase.scope.AbstractStepScope;
import ai.timefold.solver.core.preview.api.move.Move;

/**
 * Per kind of move of the local search: how many were selected, how many were taken as a step and how many of those
 * improved the medium score (less overstaffing or fewer gaps), over the whole search and from the first step that
 * starts without a gap on.
 * Counts only, for the solver log. The merges and the area-days planned anew report the moves they make
 * ({@link #made}), the same-day swap the swaps its filter lets through ({@link #swap}, one per step more than were
 * tried); the change gets the rest of the moves selected in a step.
 */
final class MoveCounts extends PhaseLifecycleListenerAdapter<Roster> {

    enum Kind {
        CHANGE, SWAP, MERGE, RESTAFF
    }

    /** Selected, steps, steps that improved medium; per kind, over the whole search and from the first without gaps. */
    private final long[][] all = new long[Kind.values().length][3];
    private final long[][] noGaps = new long[Kind.values().length][3];
    private final Map<Move<Roster>, Kind> madeInStep = new IdentityHashMap<>();
    private final long[] selectedInStep = new long[Kind.values().length];
    private long mediumBefore;
    private long firstStepWithoutGaps = -1;
    private long mediumWithoutGaps;

    /** A move the merge or restaff selector made in this step (a plain change the restaff selector gives as a change). */
    void made(Kind kind, Move<Roster> move) {
        madeInStep.put(move, kind);
        selectedInStep[kind.ordinal()]++;
    }

    /** A swap the same-day filter let through. */
    void swap() {
        selectedInStep[Kind.SWAP.ordinal()]++;
    }

    @Override
    public void stepStarted(AbstractStepScope<Roster> stepScope) {
        madeInStep.clear();
        java.util.Arrays.fill(selectedInStep, 0);
        mediumBefore = medium(stepScope.getPhaseScope().getLastCompletedStepScope());
    }

    @Override
    public void stepEnded(AbstractStepScope<Roster> stepScope) {
        if (!(stepScope instanceof LocalSearchStepScope<Roster> step)) {
            return;
        }
        // the union asks each selector for a next move when it starts a step and after each of its moves: the swap's
        // filter has then let through one swap more than the step tried
        if (selectedInStep[Kind.SWAP.ordinal()] > 0) {
            selectedInStep[Kind.SWAP.ordinal()]--;
        }
        long others = 0;
        for (Kind k : Kind.values()) {
            if (k != Kind.CHANGE) {
                others += selectedInStep[k.ordinal()];
            }
        }
        long selected = step.getSelectedMoveCount() == null ? others : step.getSelectedMoveCount();
        selectedInStep[Kind.CHANGE.ordinal()] = Math.max(0, selected - others);
        Move<Roster> move = step.getStep();
        Kind kind = move instanceof SelectorBasedChangeMove ? Kind.CHANGE
                : move instanceof SelectorBasedSwapMove ? Kind.SWAP : madeInStep.get(move);
        long medium = medium(step);
        if (firstStepWithoutGaps < 0 && mediumBefore > -ConstraintCatalog.DEMAND_WEIGHT) {
            firstStepWithoutGaps = step.getStepIndex();
            mediumWithoutGaps = mediumBefore;
        }
        boolean counting = firstStepWithoutGaps >= 0;
        for (Kind k : Kind.values()) {
            all[k.ordinal()][0] += selectedInStep[k.ordinal()];
            if (counting) {
                noGaps[k.ordinal()][0] += selectedInStep[k.ordinal()];
            }
        }
        if (kind != null) {
            all[kind.ordinal()][1]++;
            if (medium > mediumBefore) {
                all[kind.ordinal()][2]++;
            }
            if (counting) {
                noGaps[kind.ordinal()][1]++;
                if (medium > mediumBefore) {
                    noGaps[kind.ordinal()][2]++;
                }
            }
        }
    }

    private static long medium(AbstractStepScope<Roster> stepScope) {
        if (stepScope == null || stepScope.getScore() == null) {
            return Long.MIN_VALUE;
        }
        return ((HardMediumSoftScore) stepScope.getScore().raw()).mediumScore();
    }

    /** Selected, steps and steps that improved medium of this kind over the whole search. */
    long[] all(Kind kind) {
        return all[kind.ordinal()].clone();
    }

    /** Selected/steps/medium better per kind, for the whole search and from the first step without gaps on. */
    @Override
    public String toString() {
        StringBuilder s = new StringBuilder("all ").append(line(all));
        if (firstStepWithoutGaps >= 0) {
            s.append("; from the first step without gaps (").append(firstStepWithoutGaps).append(", medium ")
                    .append(mediumWithoutGaps).append(") ").append(line(noGaps));
        }
        return s.toString();
    }

    private static String line(long[][] counts) {
        StringBuilder s = new StringBuilder();
        for (Kind k : Kind.values()) {
            long[] c = counts[k.ordinal()];
            s.append(s.isEmpty() ? "" : ", ").append(k.name().toLowerCase()).append(' ').append(c[0]).append('/')
                    .append(c[1]).append('/').append(c[2]);
        }
        return s.toString();
    }
}
