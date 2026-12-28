package app.dispofold.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.dispofold.planning.SolveOptions;

import ai.timefold.solver.core.config.heuristic.selector.entity.EntitySelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.MoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.composite.UnionMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.factory.MoveIteratorFactoryConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.ChangeMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.SwapMoveSelectorConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.localsearch.decider.acceptor.LocalSearchAcceptorConfig;
import ai.timefold.solver.core.config.localsearch.decider.forager.LocalSearchForagerConfig;
import ai.timefold.solver.core.config.phase.PhaseConfig;
import ai.timefold.solver.core.config.phase.custom.CustomPhaseConfig;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import ai.timefold.solver.core.impl.heuristic.selector.common.decorator.SelectionFilter;
import ai.timefold.solver.core.impl.heuristic.selector.common.decorator.SelectionProbabilityWeightFactory;
import ai.timefold.solver.core.impl.heuristic.selector.move.MoveSelector;
import ai.timefold.solver.core.impl.heuristic.selector.move.decorator.FilteringMoveSelector;
import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactoryToMoveSelectorBridge;
import ai.timefold.solver.core.impl.heuristic.selector.move.generic.SwapMoveSelector;
import ai.timefold.solver.core.impl.heuristic.selector.move.generic.SelectorBasedSwapMove;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;

/** Builds the solver configuration in code, independent of application.properties. */
public final class SolverSetup {

    private SolverSetup() {
    }

    public static SolverConfig config(SolveOptions options, EnvironmentMode mode) {
        return config(options, mode, true);
    }

    /** @param swaps with the same-day swap; see {@link #swapsFindPartners} */
    public static SolverConfig config(SolveOptions options, EnvironmentMode mode, boolean swaps) {
        return config(options, mode, swaps, false);
    }

    /**
     * @param swaps with the same-day swap; see {@link #swapsFindPartners}
     * @param restaffs with the area-days planned anew ({@link RestaffMoves}, only with the swap); see
     *        {@link RestaffMoves#applies}
     */
    public static SolverConfig config(SolveOptions options, EnvironmentMode mode, boolean swaps, boolean restaffs) {
        // The move limit and the unimproved stop end the local search, not the solver, so that the final pass still
        // runs after them; the time limit ends both (a pass cut short keeps what it took). Without any limit local
        // search would run forever; one hour is the safety net.
        List<TerminationConfig> limits = new ArrayList<>();
        if (options.moveLimit() > 0) {
            limits.add(new TerminationConfig().withMoveCountLimit(options.moveLimit()));
        }
        // On the phase, not the solver: there it counts from the first move. On the solver it counts from the start
        // of the solve until the first move, so a slow start alone could end the search before its first move.
        if (options.unimprovedSeconds() > 0) {
            limits.add(new TerminationConfig().withUnimprovedSecondsSpentLimit((long) options.unimprovedSeconds()));
        }
        TerminationConfig termination = options.timeLimitSeconds() > 0
                ? new TerminationConfig().withSecondsSpentLimit((long) options.timeLimitSeconds())
                : limits.isEmpty() ? new TerminationConfig().withHoursSpentLimit(1L) : new TerminationConfig();

        LocalSearchPhaseConfig localSearch = new LocalSearchPhaseConfig()
                .withMoveSelectorConfig(options.gapsOnly() || !swaps ? gapMoves() : restaffs ? restaffMoves() : moves())
                .withAcceptorConfig(new LocalSearchAcceptorConfig().withLateAcceptanceSize(400))
                .withForagerConfig(new LocalSearchForagerConfig().withAcceptedCountLimit(1));
        if (!limits.isEmpty()) {
            localSearch.withTerminationConfig(limits.size() == 1 ? limits.get(0)
                    : new TerminationConfig().withTerminationConfigList(limits));
        }
        // Filling gaps only keeps every duty of the plan: no pass over all cells there (see GapFill). Without a move
        // limit or an unimproved stop the time limit ends the local search, and the pass could never run.
        List<PhaseConfig> phases = options.gapsOnly() || limits.isEmpty() ? List.of(localSearch)
                : List.of(localSearch, new CustomPhaseConfig().withCustomPhaseCommandClassList(List.of(FinalPass.class))
                        .withCustomProperties(Map.of("freeCells",
                                String.valueOf(options.moveLimit() >= FinalPass.FREE_CELLS_FROM_MOVES))));

        return new SolverConfig()
                .withSolutionClass(Roster.class)
                .withEntityClasses(DutyCell.class)
                .withConstraintProviderClass(RosterConstraints.class)
                .withEnvironmentMode(mode)
                .withRandomSeed(options.seed())
                .withTerminationConfig(termination)
                .withPhaseList(phases);
    }

    /**
     * Share of the merges ({@link MergeMoves}) against change and same-day swap (1 each): measured with 0.2 and 0.5
     * alike on the synthetic month with shares of the shifts (docs/regeln.md).
     */
    static final double MERGE_WEIGHT = 0.2;

    /** Share of the duties handed on to another person ({@link HandOverMoves}) against change and same-day swap. */
    static final double HAND_OVER_WEIGHT = 0.02;

    /**
     * Change, same-day swap and the merges of two duties into a longer one, weighted by {@link MoveWeights}; the swap
     * starts only from cells {@link SwapGoesOn} accepts.
     */
    static UnionMoveSelectorConfig moves() {
        return new UnionMoveSelectorConfig().withSelectorProbabilityWeightFactoryClass(MoveWeights.class)
                .withMoveSelectors(new ChangeMoveSelectorConfig(),
                        new SwapMoveSelectorConfig().withFilterClass(SameDaySwap.class)
                                .withEntitySelectorConfig(new EntitySelectorConfig().withFilterClass(SwapGoesOn.class)),
                        new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(MergeMoves.class),
                        new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(HandOverMoves.class));
    }

    /**
     * Share of the area-days planned anew ({@link RestaffMoves}) against change and same-day swap (1 each): one such
     * move scores up to a few dozen shift choices while it is made.
     */
    static final double RESTAFF_WEIGHT = 0.02;

    /** {@link #moves()} and the area-days planned anew ({@link RestaffMoves}), weighted by {@link MoveWeights}. */
    static UnionMoveSelectorConfig restaffMoves() {
        UnionMoveSelectorConfig union = moves();
        List<MoveSelectorConfig> selectors = new ArrayList<>(union.getMoveSelectorList());
        selectors.add(new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(RestaffMoves.class));
        return union.withMoveSelectorList(selectors);
    }

    /**
     * Change and merges, no swap: while gaps are filled almost every cell is pinned, and Timefold's swap selector
     * then searched without end for a partner a cell can swap with (the solve never reached its limit); also when
     * the swap finds too few partners otherwise ({@link #swapsFindPartners}).
     */
    static UnionMoveSelectorConfig gapMoves() {
        return new UnionMoveSelectorConfig().withMoveSelectors(
                new ChangeMoveSelectorConfig().withFixedProbabilityWeight(1.0),
                new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(MergeMoves.class)
                        .withFixedProbabilityWeight(MERGE_WEIGHT));
    }

    /**
     * Expected cells the swap selector looks at per swap that {@link SameDaySwap} accepts, above which the swap is left
     * out (see {@link #swapsFindPartners}). Measured on the synthetic months: 250 to 350 without pins, about 8,000 for
     * the demo month with every twentieth cell movable; a single pair on the small month (22,000) solved its moves
     * twice as slowly, two pairs on the demo month (86,000) five times as slowly (almost half the time limit of a
     * {@link app.dispofold.planning.SolveBudget}, so a slower machine would stop at the time instead of the moves).
     */
    static final long MAX_SWAP_SEARCH = 20_000;

    /**
     * Whether the same-day swap finds partners often enough in this roster (after {@link InitialRoster#fill}).
     * Timefold's swap selector takes a random movable cell and a random partner among all cells, skipping pinned ones
     * (about cells / movable cells tries each), and only then does {@link SameDaySwap} reject the pair; a rejected swap
     * counts as no move, so a move limit is not reached while it searches, and it gives up only after ten times cells
     * squared tries, every step anew. With accepted ordered pairs a among m movable cells of n cells, one accepted swap
     * takes about m * m / a pairs of 2 * n / m cells each: when that exceeds {@link #MAX_SWAP_SEARCH} (no pair at all
     * when, for example, every day has a single movable cell or the movable cells are all free days) only change and
     * merges remain.
     */
    static boolean swapsFindPartners(Roster roster) {
        Map<LocalDate, List<DutyCell>> movable = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (!c.isPinned()) {
                movable.computeIfAbsent(c.getDate(), d -> new ArrayList<>()).add(c);
            }
        }
        long m = movable.values().stream().mapToLong(List::size).sum();
        long needed = 2 * roster.getCells().size() * m / MAX_SWAP_SEARCH;
        long accepted = 0;
        for (List<DutyCell> day : movable.values()) {
            for (int i = 0; i < day.size(); i++) {
                for (int j = i + 1; j < day.size(); j++) {
                    if (SameDaySwap.swappable(day.get(i), day.get(j))) {
                        accepted += 2;
                        if (accepted > needed) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /**
     * Rejected same-day swaps in a row after which the swap gives up for the rest of the solve: as many as cost about
     * 100 times {@link #MAX_SWAP_SEARCH} cells (see {@link #swapsFindPartners}). A solve whose swaps are accepted at
     * least as often as a roster needs to keep the swap meets that many in a row with a chance below e^-100, but the
     * solve can lose its pairs on the way (the duties of the movable cells leave or become the same) and Timefold's
     * swap selector would then search for one until the time limit again, every step anew.
     */
    static long swapRejectionLimit(Roster roster) {
        long movable = roster.getCells().stream().filter(c -> !c.isPinned()).count();
        return Math.max(1, 100 * MAX_SWAP_SEARCH * movable / (2 * roster.getCells().size()));
    }

    static boolean swapsGaveUp(Roster roster) {
        return roster.getSwapRejectionLimit() > 0 && roster.getSwapRejections() >= roster.getSwapRejectionLimit();
    }

    /**
     * Swaps only make sense between two people on the same day. Counts the rejections in a row for {@link
     * #swapRejectionLimit}.
     */
    public static class SameDaySwap implements SelectionFilter<Roster, SelectorBasedSwapMove<Roster>> {
        @Override
        public boolean accept(ScoreDirector<Roster> scoreDirector, SelectorBasedSwapMove<Roster> move) {
            Roster roster = scoreDirector.getWorkingSolution();
            if (swappable((DutyCell) move.getLeftEntity(), (DutyCell) move.getRightEntity())) {
                roster.setSwapRejections(0);
                if (roster.getMoveCounts() != null) {
                    roster.getMoveCounts().swap();
                }
                return true;
            }
            if (roster.getSwapRejectionLimit() == 0) {
                roster.setSwapRejectionLimit(swapRejectionLimit(roster));
            }
            roster.setSwapRejections(roster.getSwapRejections() + 1);
            return false;
        }

        static boolean swappable(DutyCell a, DutyCell b) {
            return a.getDate().equals(b.getDate()) && a.getShift() != b.getShift()
                    && (a.getShift() == null || b.getOptions().contains(a.getShift()))
                    && (b.getShift() == null || a.getOptions().contains(b.getShift()));
        }
    }

    /**
     * No cell to start a swap from once the swap gave up: the swap selector then ends within the step it gave up in
     * (Timefold's filters bail out after ten times the cells).
     */
    public static class SwapGoesOn implements SelectionFilter<Roster, DutyCell> {
        @Override
        public boolean accept(ScoreDirector<Roster> scoreDirector, DutyCell cell) {
            return !swapsGaveUp(scoreDirector.getWorkingSolution());
        }
    }

    /**
     * Change and swap 1 each, the merges {@link #MERGE_WEIGHT}, the area-days planned anew {@link #RESTAFF_WEIGHT}; the
     * swap 0 once it gave up, so that the union of the following steps does not ask it for a move at all.
     */
    public static class MoveWeights implements SelectionProbabilityWeightFactory<Roster, MoveSelector<Roster>> {
        @Override
        public double createProbabilityWeight(ScoreDirector<Roster> scoreDirector, MoveSelector<Roster> selector) {
            MoveSelector<Roster> s = selector;
            while (s instanceof FilteringMoveSelector<Roster> filtering) {
                s = filtering.getChildMoveSelector();
            }
            if (s instanceof SwapMoveSelector) {
                return swapsGaveUp(scoreDirector.getWorkingSolution()) ? 0 : 1.0;
            }
            if (s instanceof MoveIteratorFactoryToMoveSelectorBridge) {
                // the bridge names its factory only in its text
                String text = s.toString();
                return text.contains(RestaffMoves.class.getName()) ? RESTAFF_WEIGHT
                        : text.contains(HandOverMoves.class.getName()) ? HAND_OVER_WEIGHT : MERGE_WEIGHT;
            }
            return 1.0;
        }
    }
}
