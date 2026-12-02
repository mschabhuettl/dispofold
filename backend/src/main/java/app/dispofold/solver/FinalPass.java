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
 * about three times as much for about a fifth more gain (measured on the synthetic months). A change that betters
 * only the soft score is not taken when it lowers a person's counted hours of the month and leaves them more than the
 * target tolerance under the scaled target, further beyond the tolerance than before: inside the tolerance a cut
 * costs nothing on targetHours, so overMinimum alone would push people out of it duty by duty (a gap, overstaffing
 * or a hard rule still go first). When no single
 * change helps any more, a duty moves whole (same day, same shift) from a person above the scaled target who stays
 * inside the tolerance without it to a person under the scaled target free that day, the best such move per duty
 * when it makes the score strictly better: where each minimum is the maximum, no single change gets there, as giving
 * the duty to one overstaffs and taking it from the other opens a gap; then the rounds go on. Deterministic:
 * the same plan gives the same changes; a plan where no such change helps stays as it is. Stops early when the
 * planning is stopped or its time is up.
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
        Map<Staff, Integer> minutes = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth()) {
                minutes.merge(c.getStaff(), c.getCountedMinutes(), Integer::sum);
            }
        }
        HardMediumSoftScore score = roster.getScore();
        boolean[] due = new boolean[n];
        java.util.Arrays.fill(due, true);
        long rounds = 0;
        long tries = 0;
        long improvements = 0;
        long guarded = 0;
        long transferTries = 0;
        long transfers = 0;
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
                    if (after.compareTo(bestScore) > 0 && softOnly(score, after) && belowTolerance(c, o, minutes)) {
                        guarded++;
                        continue;
                    }
                    if (after.compareTo(bestScore) > 0) {
                        best = change;
                        bestScore = after;
                    }
                }
                if (best != null) {
                    int before = c.getCountedMinutes();
                    score = context.executeAndCalculateScore(best);
                    if (c.isInMonth()) {
                        minutes.merge(c.getStaff(), c.getCountedMinutes() - before, Integer::sum);
                    }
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
            if (!taken && !cut) {
                // no single change helps any more: the same duty from a person above the scaled target to one under it
                for (int i = 0; i < n; i++) {
                    DutyCell c = cells.get(i);
                    Staff giver = c.getStaff();
                    if (!c.isInMonth() || !c.isWork() || minutes.get(giver) <= giver.getScaledTargetMinutes()
                            || minutes.get(giver) - c.getCountedMinutes() + c.countedMinutes(null)
                            < giver.getScaledTargetMinutes() - giver.getTargetToleranceMinutes()) {
                        continue;
                    }
                    if (context.isPhaseTerminated()) {
                        cut = true;
                        break;
                    }
                    Move<Roster> best = null;
                    HardMediumSoftScore bestScore = score;
                    DutyCell bestTaker = null;
                    for (int j : byDate.get(c.getDate())) {
                        DutyCell r = cells.get(j);
                        Staff taker = r.getStaff();
                        if (r.getShift() != null || r.getAbsenceCode() != null || !r.isInMonth()
                                || minutes.get(taker) >= taker.getScaledTargetMinutes()) {
                            continue;
                        }
                        ShiftOption same = r.getOptions().stream().filter(o -> o.getId().equals(c.getShift().getId()))
                                .findFirst().orElse(null);
                        if (same == null) {
                            continue;
                        }
                        transferTries++;
                        Move<Roster> transfer = Moves.compose(Moves.change(MergeMoves.SHIFT, c, null),
                                Moves.change(MergeMoves.SHIFT, r, same));
                        HardMediumSoftScore after = context.executeTemporarily(transfer);
                        if (after.compareTo(bestScore) > 0) {
                            best = transfer;
                            bestScore = after;
                            bestTaker = r;
                        }
                    }
                    if (best != null) {
                        int given = c.getCountedMinutes();
                        int had = bestTaker.getCountedMinutes();
                        score = context.executeAndCalculateScore(best);
                        minutes.merge(giver, c.getCountedMinutes() - given, Integer::sum);
                        minutes.merge(bestTaker.getStaff(), bestTaker.getCountedMinutes() - had, Integer::sum);
                        transfers++;
                        taken = true;
                        // the days of the two people only: the staffing of the day stays as it was
                        for (DutyCell changed : List.of(c, bestTaker)) {
                            for (int j : byPerson.get(changed.getStaff())) {
                                next[j] = true;
                            }
                        }
                    }
                }
            }
            due = next;
        }
        if (roster.getMoveCounts() != null) {
            roster.getMoveCounts().pass(rounds, tries, improvements, guarded, transferTries, transfers, cut);
        }
    }

    /** Whether a change from {@code before} to {@code after} leaves the hard and the medium score as they are. */
    static boolean softOnly(HardMediumSoftScore before, HardMediumSoftScore after) {
        return after.hardScore() == before.hardScore() && after.mediumScore() == before.mediumScore();
    }

    /**
     * Whether the shift {@code o} in the cell lowers the person's counted minutes of the month, leaves them more than
     * the tolerance under the scaled target and so further beyond the tolerance than before (someone far above the
     * target who ends a little beyond it below comes closer to it and is not held).
     */
    static boolean belowTolerance(DutyCell c, ShiftOption o, Map<Staff, Integer> minutes) {
        if (!c.isInMonth()) {
            return false;
        }
        int change = c.countedMinutes(o) - c.getCountedMinutes();
        Staff s = c.getStaff();
        int before = minutes.get(s);
        int after = before + change;
        return change < 0 && after < s.getScaledTargetMinutes() - s.getTargetToleranceMinutes()
                && beyond(s, after) > beyond(s, before);
    }

    /** Minutes of the deviation from the scaled target beyond the tolerance, above or under it. */
    private static int beyond(Staff s, int minutes) {
        return Math.max(0, Math.abs(minutes - s.getScaledTargetMinutes()) - s.getTargetToleranceMinutes());
    }
}
