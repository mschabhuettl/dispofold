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
 * tried); the change gets the rest of the moves selected in a step. The plain change the restaff selector gives when
 * it finds nothing is its own kind (fallback), and its tries are counted by outcome ({@link #tried}). The final pass
 * after the search reports its rounds, tries, improvements and the changes it refused for the target ({@link #pass}).
 */
final class MoveCounts extends PhaseLifecycleListenerAdapter<Roster> {

    enum Kind {
        CHANGE, SWAP, MERGE, HAND_OVER, RESTAFF, FALLBACK
    }

    /**
     * What became of a try of the restaff selector: an area-day taken (of them from a segment above its maximum), and
     * why no move came of it: nobody at work in the area that day, no plan that staffs it better, or no plan that
     * staffs it better and keeps the hard rules within the rounds of plans.
     */
    enum Try {
        AREA_DAY, ABOVE_MAXIMUM, NOBODY_AT_WORK, NO_BETTER_PLAN, BREAKS_HARD
    }

    /** Selected, steps, steps that improved medium; per kind, over the whole search and from the first without gaps. */
    private final long[][] all = new long[Kind.values().length][3];
    private final long[][] noGaps = new long[Kind.values().length][3];
    private final Map<Move<Roster>, Kind> madeInStep = new IdentityHashMap<>();
    private final long[] selectedInStep = new long[Kind.values().length];
    private long mediumBefore;
    private long firstStepWithoutGaps = -1;
    private long mediumWithoutGaps;
    private final long[] triesAll = new long[Try.values().length];
    private final long[] triesNoGaps = new long[Try.values().length];
    /** Whether this step starts without a gap, or one before it did. */
    private boolean countingNoGaps;
    private long steps;
    private long passRounds;
    private long passTries;
    private long passImprovements;
    private long passGuarded;
    private long passTransferTries;
    private long passTransfers;
    private boolean passCut;

    /** A move the merge or restaff selector made in this step (the plain change the restaff selector gives as fallback). */
    void made(Kind kind, Move<Roster> move) {
        madeInStep.put(move, kind);
        selectedInStep[kind.ordinal()]++;
    }

    /** A try of the restaff selector and what became of it. */
    void tried(Try outcome) {
        triesAll[outcome.ordinal()]++;
        if (countingNoGaps) {
            triesNoGaps[outcome.ordinal()]++;
        }
    }

    /** Steps started so far: the plan the selectors see changes only from one to the next. */
    long steps() {
        return steps;
    }

    /** A swap the same-day filter let through. */
    void swap() {
        selectedInStep[Kind.SWAP.ordinal()]++;
    }

    /** The final pass ({@link FinalPass}): rounds over the cells, changes tried and taken, cut by stop or time. */
    void pass(long rounds, long tries, long improvements, long guarded, long transferTries, long transfers,
            boolean cut) {
        passRounds = rounds;
        passTries = tries;
        passImprovements = improvements;
        passGuarded = guarded;
        passTransferTries = transferTries;
        passTransfers = transfers;
        passCut = cut;
    }

    /** Whether the final pass ran to its end: not skipped (time limit or stop before it) and not cut short. */
    boolean passDone() {
        return passRounds > 0 && !passCut;
    }

    @Override
    public void stepStarted(AbstractStepScope<Roster> stepScope) {
        if (!(stepScope instanceof LocalSearchStepScope<Roster>)) {
            return;
        }
        madeInStep.clear();
        java.util.Arrays.fill(selectedInStep, 0);
        mediumBefore = medium(stepScope.getPhaseScope().getLastCompletedStepScope());
        countingNoGaps = firstStepWithoutGaps >= 0 || mediumBefore > -ConstraintCatalog.DEMAND_WEIGHT;
        steps++;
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

    /** Tries of the restaff selector with this outcome over the whole search. */
    long tries(Try outcome) {
        return triesAll[outcome.ordinal()];
    }

    /** Selected, steps and steps that improved medium of this kind over the whole search. */
    long[] all(Kind kind) {
        return all[kind.ordinal()].clone();
    }

    /** Selected/steps/medium better per kind, for the whole search and from the first step without gaps on. */
    @Override
    public String toString() {
        StringBuilder s = new StringBuilder("all ").append(line(all)).append(tries(triesAll));
        if (firstStepWithoutGaps >= 0) {
            s.append("; from the first step without gaps (").append(firstStepWithoutGaps).append(", medium ")
                    .append(mediumWithoutGaps).append(") ").append(line(noGaps)).append(tries(triesNoGaps));
        }
        s.append(String.format(java.util.Locale.ROOT, "; final pass rounds %d, tries %d, improvements %d,"
                + " refused for the target %d, transfers %d of %d%s", passRounds, passTries, passImprovements,
                passGuarded, passTransfers, passTransferTries, passCut ? ", cut" : ""));
        return s.toString();
    }

    private static String tries(long[] t) {
        return String.format(java.util.Locale.ROOT, " (restaff tries %d, above maximum %d, nobody at work %d, no better"
                + " plan %d, breaks a hard rule %d)", t[Try.AREA_DAY.ordinal()], t[Try.ABOVE_MAXIMUM.ordinal()],
                t[Try.NOBODY_AT_WORK.ordinal()], t[Try.NO_BETTER_PLAN.ordinal()], t[Try.BREAKS_HARD.ordinal()]);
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
