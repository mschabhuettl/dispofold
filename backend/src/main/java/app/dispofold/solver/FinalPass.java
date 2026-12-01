package app.dispofold.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.phase.PhaseCommand;
import ai.timefold.solver.core.api.solver.phase.PhaseCommandContext;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * The last phase of a planning, after the local search, on its best plan: the movable cells with a duty in order,
 * each against every shift of its range and no duty, and of these the change that makes the score best is taken
 * when it makes it strictly better. The local search picks its changes at random and reaches each pair of cell and
 * shift about once in a normal search; the first round reaches all of them. After it only the cells of the people
 * whose duty changed and of the days around a change are tried again, round after round until one takes none (a
 * change can also help a cell elsewhere through the rules over all people; those are not tried again). With
 * {@link #setFreeCells free cells} the days without a duty are tried as well (each against every shift), which costs
 * about three times as much for about a fifth more gain (measured on the synthetic months). Deterministic: the same
 * plan gives the same changes; a plan where no such change helps stays as it is. Stops early when the planning is
 * stopped or its time is up.
 */
public class FinalPass implements PhaseCommand<Roster> {

    /** Move limit from which the pass also tries the days without a duty: the budget of the thoroughness THOROUGH. */
    static final long FREE_CELLS_FROM_MOVES = 3_000_000;

    private boolean freeCells;

    /** Also try the days without a duty (a custom property of the phase). */
    public void setFreeCells(boolean freeCells) {
        this.freeCells = freeCells;
    }

    @Override
    public void changeWorkingSolution(PhaseCommandContext<Roster> context) {
        Roster roster = context.getWorkingSolution();
        List<DutyCell> cells = roster.getCells().stream().filter(c -> !c.isPinned()).toList();
        int n = cells.size();
        Map<Staff, List<Integer>> byPerson = new HashMap<>();
        Map<LocalDate, List<Integer>> byDate = new HashMap<>();
        for (int i = 0; i < n; i++) {
            byPerson.computeIfAbsent(cells.get(i).getStaff(), k -> new ArrayList<>()).add(i);
            byDate.computeIfAbsent(cells.get(i).getDate(), k -> new ArrayList<>()).add(i);
        }
        HardMediumSoftScore score = roster.getScore();
        boolean[] due = new boolean[n];
        java.util.Arrays.fill(due, true);
        long rounds = 0;
        long tries = 0;
        long improvements = 0;
        boolean cut = false;
        for (boolean taken = true; taken && !cut; ) {
            taken = false;
            rounds++;
            boolean[] next = new boolean[n];
            for (int i = 0; i < n; i++) {
                DutyCell c = cells.get(i);
                if (!due[i] || !freeCells && c.getShift() == null) {
                    continue;
                }
                if (context.isPhaseTerminated()) {
                    cut = true;
                    break;
                }
                List<ShiftOption> options = c.getOptions();
                Move<Roster> best = null;
                HardMediumSoftScore bestScore = score;
                for (int k = -1; k < options.size(); k++) {
                    ShiftOption o = k < 0 ? null : options.get(k);
                    if (o == c.getShift()) {
                        continue;
                    }
                    tries++;
                    Move<Roster> change = Moves.change(MergeMoves.SHIFT, c, o);
                    HardMediumSoftScore after = context.executeTemporarily(change);
                    if (after.compareTo(bestScore) > 0) {
                        best = change;
                        bestScore = after;
                    }
                }
                if (best != null) {
                    score = context.executeAndCalculateScore(best);
                    improvements++;
                    taken = true;
                    for (int j : byPerson.get(c.getStaff())) {
                        next[j] = true;
                    }
                    for (int d = -1; d <= 1; d++) {
                        for (int j : byDate.getOrDefault(c.getDate().plusDays(d), List.of())) {
                            next[j] = true;
                        }
                    }
                }
            }
            due = next;
        }
        if (roster.getMoveCounts() != null) {
            roster.getMoveCounts().pass(rounds, tries, improvements, cut);
        }
    }
}
