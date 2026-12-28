package app.dispofold.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactory;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * A duty handed on to another person in one step: a cell's duty goes, and a free cell of another person on the same
 * day or the day before or after gets a shift of the same area that overlaps the time the first one covered (an early
 * variant on the morning after a night). A single change cannot do that: dropping the duty first opens a gap, giving
 * the other person the shift first overstaffs, and a gap of a few minutes often keeps a whole second duty. Random
 * selection only, with the solver's random generator.
 */
public class HandOverMoves implements MoveIteratorFactory<Roster, Move<Roster>> {

    /** Tries per move before the iterator gives a plain change of a random cell. */
    private static final int TRIES = 20;

    @Override
    public long getSize(ScoreDirector<Roster> scoreDirector) {
        return scoreDirector.getWorkingSolution().getCells().size();
    }

    @Override
    public Iterator<Move<Roster>> createOriginalMoveIterator(ScoreDirector<Roster> scoreDirector) {
        throw new UnsupportedOperationException("random selection only");
    }

    /** The cells that are not pinned, all and per day, in the order of the roster; set when a phase starts. */
    private List<DutyCell> movable = List.of();
    private Map<LocalDate, List<DutyCell>> byDay = Map.of();

    @Override
    public void phaseStarted(ScoreDirector<Roster> scoreDirector) {
        index(scoreDirector);
    }

    private void index(ScoreDirector<Roster> scoreDirector) {
        movable = new ArrayList<>();
        byDay = new HashMap<>();
        for (DutyCell c : scoreDirector.getWorkingSolution().getCells()) {
            if (!c.isPinned()) {
                movable.add(c);
                byDay.computeIfAbsent(c.getDate(), d -> new ArrayList<>()).add(c);
            }
        }
    }

    @Override
    public Iterator<Move<Roster>> createRandomMoveIterator(ScoreDirector<Roster> scoreDirector,
            RandomGenerator random) {
        if (movable.isEmpty()) {
            index(scoreDirector);
        }
        MoveCounts counts = scoreDirector.getWorkingSolution().getMoveCounts();
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return !movable.isEmpty();
            }

            @Override
            public Move<Roster> next() {
                Move<Roster> move = null;
                for (int i = 0; i < TRIES && move == null; i++) {
                    move = handOver(movable.get(random.nextInt(movable.size())), byDay, random);
                }
                if (move == null) {
                    // nothing to hand on found: a plain change of a cell (a move without a change would be accepted
                    // as a step at an equal score and crowd out real steps)
                    DutyCell c = movable.get(random.nextInt(movable.size()));
                    List<ShiftOption> options = c.getOptions();
                    int pick = random.nextInt(options.size() + 1);
                    move = Moves.change(MergeMoves.SHIFT, c, pick == options.size() ? null : options.get(pick));
                }
                if (counts != null) {
                    counts.made(MoveCounts.Kind.HAND_OVER, move);
                }
                return move;
            }
        };
    }

    /** The move for this cell, or null when no other person is free to take a shift that overlaps its duty. */
    static Move<Roster> handOver(DutyCell cell, Map<LocalDate, List<DutyCell>> byDay, RandomGenerator random) {
        ShiftOption now = cell.getShift();
        if (now == null || now.isCompRest() || !cell.isInMonth()) {
            return null;
        }
        long start = cell.startOf(now);
        long end = cell.endOf(now);
        // the other person's cell, on the day before, the same day or the day after, with a shift that overlaps
        List<DutyCell> takers = new ArrayList<>();
        List<ShiftOption> shifts = new ArrayList<>();
        for (int shift = -1; shift <= 1; shift++) {
            List<DutyCell> day = byDay.get(cell.getDate().plusDays(shift));
            if (day == null) {
                continue;
            }
            for (DutyCell other : day) {
                if (other.getStaff() == cell.getStaff() || other.getShift() != null || !other.isInMonth()) {
                    continue;
                }
                for (ShiftOption o : other.getOptions()) {
                    if (!o.isCompRest() && o.getAreaId().equals(now.getAreaId()) && other.startOf(o) < end
                            && other.endOf(o) > start && !(other.startOf(o) == start && other.endOf(o) == end)) {
                        takers.add(other);
                        shifts.add(o);
                    }
                }
            }
        }
        if (takers.isEmpty()) {
            return null;
        }
        int pick = random.nextInt(takers.size());
        return Moves.compose(Moves.change(MergeMoves.SHIFT, cell, null),
                Moves.change(MergeMoves.SHIFT, takers.get(pick), shifts.get(pick)));
    }
}
