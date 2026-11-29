package app.dispofold.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactory;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * A duty that spills one person too many into a segment above its maximum, mostly a fixed one (a maximum equal to the
 * minimum, see {@link #fixed}), leaves it: the duty of a random movable cell in such a segment moves to a shift of
 * its area that does not touch the segment, or goes, and where that would leave a segment below its minimum a free
 * person of the area on that day takes a shift that covers it, without touching the segment (a handover). Next to
 * windows with room above their minimum, overMinimum keeps those at the minimum, so the duty in the fixed segment is
 * needed there too: leaving alone opens a gap, and the way through a taker first costs overMinimum (soft) before the
 * medium score gains, which change, swap and merge rarely find. Random selection only, with the solver's random
 * generator; only in areas with both kinds of segments ({@link #mixedAreas}).
 */
public class HandoverMoves implements MoveIteratorFactory<Roster, Move<Roster>> {

    /** Tries per move before the iterator gives a plain change of a random cell. */
    private static final int TRIES = 20;

    /** A segment where every person above the minimum is overstaffing, with a minimum to cover. */
    static boolean fixed(DemandSegment s) {
        return s.required() > 0 && s.upper() == s.required();
    }

    /**
     * The areas with fixed segments and segments with room above the minimum: only there does overMinimum hold the
     * windows next to a fixed one at their minimum.
     */
    static Set<String> mixedAreas(Roster roster) {
        Set<String> fixed = new HashSet<>();
        Set<String> room = new HashSet<>();
        for (DemandSegment s : roster.getSegments()) {
            if (fixed(s)) {
                fixed.add(s.areaId());
            } else if (s.upper() > s.required()) {
                room.add(s.areaId());
            }
        }
        fixed.retainAll(room);
        return fixed;
    }

    /**
     * Whether an area has both kinds of segments ({@link #mixedAreas}). Without a maximum anywhere, or with room
     * everywhere, or each kind in other areas, the solver searches as before.
     */
    static boolean applies(Roster roster) {
        return !mixedAreas(roster).isEmpty();
    }

    @Override
    public long getSize(ScoreDirector<Roster> scoreDirector) {
        return scoreDirector.getWorkingSolution().getCells().size();
    }

    @Override
    public Iterator<Move<Roster>> createOriginalMoveIterator(ScoreDirector<Roster> scoreDirector) {
        throw new UnsupportedOperationException("random selection only");
    }

    /** The movable cells, all and per day; the segments per area in time order; the areas of {@link #mixedAreas}. */
    private List<DutyCell> movable = List.of();
    private Map<LocalDate, List<DutyCell>> movableByDay = Map.of();
    private Map<String, List<DemandSegment>> segmentsByArea = Map.of();
    private Set<String> mixed = Set.of();
    /** The position of each segment in {@link Roster#getSegments}, by identity: the index of the counts per step. */
    private Map<DemandSegment, Integer> position = Map.of();

    @Override
    public void phaseStarted(ScoreDirector<Roster> scoreDirector) {
        index(scoreDirector.getWorkingSolution());
    }

    private void index(Roster roster) {
        movable = new ArrayList<>();
        movableByDay = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (!c.isPinned()) {
                movable.add(c);
                movableByDay.computeIfAbsent(c.getDate(), d -> new ArrayList<>()).add(c);
            }
        }
        mixed = mixedAreas(roster);
        segmentsByArea = new HashMap<>();
        for (DemandSegment s : roster.getSegments()) {
            segmentsByArea.computeIfAbsent(s.areaId(), a -> new ArrayList<>()).add(s);
        }
        segmentsByArea.values().forEach(l -> l.sort(Comparator.comparingLong(DemandSegment::start)));
        position = new IdentityHashMap<>();
        for (DemandSegment s : roster.getSegments()) {
            position.put(s, position.size());
        }
    }

    /** The duties counted in the segment at the start of the step. */
    private int count(int[] planned, DemandSegment s) {
        return planned[position.get(s)];
    }

    @Override
    public Iterator<Move<Roster>> createRandomMoveIterator(ScoreDirector<Roster> scoreDirector,
            RandomGenerator random) {
        if (movable.isEmpty()) {
            index(scoreDirector.getWorkingSolution());
        }
        Roster roster = scoreDirector.getWorkingSolution();
        return new Iterator<>() {
            /** The duties per segment at the start of this step, found at the first move, and the ones over. */
            private int[] planned;
            private List<DemandSegment> over;

            @Override
            public boolean hasNext() {
                return !movable.isEmpty();
            }

            @Override
            public Move<Roster> next() {
                if (planned == null) {
                    planned = planned(roster);
                    over = new ArrayList<>();
                    for (DemandSegment s : roster.getSegments()) {
                        if (mixed.contains(s.areaId()) && count(planned, s) > s.upper()) {
                            over.add(s);
                        }
                    }
                }
                Move<Roster> move = null;
                for (int i = 0; i < TRIES && move == null && !over.isEmpty(); i++) {
                    move = leave(over.get(random.nextInt(over.size())), planned, random);
                }
                if (move == null) {
                    // nothing spills (or no way out was found): a plain change of a cell, as MergeMoves does
                    DutyCell c = movable.get(random.nextInt(movable.size()));
                    List<ShiftOption> options = c.getOptions();
                    int pick = random.nextInt(options.size() + 1);
                    move = Moves.change(MergeMoves.SHIFT, c, pick == options.size() ? null : options.get(pick));
                }
                return move;
            }
        };
    }

    /**
     * The duties (work, pinned and of the previous month too) in each segment of the areas of {@link #mixedAreas}, by
     * {@link #position}; the other areas count 0, the moves only work in these.
     */
    private int[] planned(Roster roster) {
        int[] planned = new int[position.size()];
        for (DutyCell c : roster.getCells()) {
            if (c.isWork() && mixed.contains(c.getAreaId())) {
                List<DemandSegment> segments = segmentsByArea.getOrDefault(c.getAreaId(), List.of());
                for (int i = first(segments, c.getStart()); i < segments.size()
                        && segments.get(i).start() < c.getEnd(); i++) {
                    planned[position.get(segments.get(i))]++;
                }
            }
        }
        return planned;
    }

    /** Index of the first segment (in time order) that ends after {@code start}. */
    private static int first(List<DemandSegment> segments, long start) {
        int low = 0;
        int high = segments.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (segments.get(mid).end() <= start) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    /**
     * A random movable duty of the segment moves to a random shift of its area outside the segment, or goes. Where
     * that leaves a segment of the area below its minimum, a free person of the area that day takes a random shift
     * that covers all of those and not the segment; null when there is none.
     */
    private Move<Roster> leave(DemandSegment s, int[] planned, RandomGenerator random) {
        List<DutyCell> in = new ArrayList<>();
        // the days the duties in it can start on: the day before the segment's calendar day up to the one it ends on
        // (a segment of a window over midnight belongs to the window's day, its duties may start a day later)
        for (LocalDate day = s.from().toLocalDate().minusDays(1); !day.isAfter(s.to().toLocalDate());
                day = day.plusDays(1)) {
            for (DutyCell c : movableByDay.getOrDefault(day, List.of())) {
                if (c.isInMonth() && c.isWork() && s.areaId().equals(c.getAreaId()) && c.getStart() < s.end()
                        && c.getEnd() > s.start()) {
                    in.add(c);
                }
            }
        }
        if (in.isEmpty()) {
            return null;
        }
        DutyCell spill = in.get(random.nextInt(in.size()));
        List<ShiftOption> away = new ArrayList<>();
        away.add(null);
        for (ShiftOption o : spill.getOptions()) {
            if (!o.isCompRest() && s.areaId().equals(o.getAreaId()) && outside(spill, o, s)) {
                away.add(o);
            }
        }
        ShiftOption to = away.get(random.nextInt(away.size()));
        Move<Roster> leave = Moves.change(MergeMoves.SHIFT, spill, to);
        // the segments the duty leaves that would fall below their minimum
        long from = Long.MAX_VALUE;
        long until = Long.MIN_VALUE;
        List<DemandSegment> segments = segmentsByArea.get(s.areaId());
        for (int i = first(segments, spill.getStart()); i < segments.size()
                && segments.get(i).start() < spill.getEnd(); i++) {
            DemandSegment g = segments.get(i);
            boolean kept = to != null && spill.startOf(to) < g.end() && spill.endOf(to) > g.start();
            if (!kept && count(planned, g) <= g.required()) {
                from = Math.min(from, g.start());
                until = Math.max(until, g.end());
            }
        }
        if (from == Long.MAX_VALUE) {
            return leave;
        }
        if (from < s.end() && until > s.start()) {
            return null;
        }
        List<DutyCell> takers = new ArrayList<>();
        List<ShiftOption> takes = new ArrayList<>();
        for (DutyCell taker : movableByDay.getOrDefault(spill.getDate(), List.of())) {
            if (taker == spill || taker.getShift() != null || !taker.isInMonth()
                    || !taker.getStaff().getAreaIds().contains(s.areaId())) {
                continue;
            }
            for (ShiftOption o : taker.getOptions()) {
                if (!o.isCompRest() && s.areaId().equals(o.getAreaId()) && taker.startOf(o) <= from
                        && taker.endOf(o) >= until && outside(taker, o, s)) {
                    takers.add(taker);
                    takes.add(o);
                }
            }
        }
        if (takers.isEmpty()) {
            return null;
        }
        int pick = random.nextInt(takers.size());
        return Moves.compose(leave, Moves.change(MergeMoves.SHIFT, takers.get(pick), takes.get(pick)));
    }

    /** Whether the cell on this shift does not touch the segment. */
    private static boolean outside(DutyCell cell, ShiftOption o, DemandSegment s) {
        return cell.endOf(o) <= s.start() || cell.startOf(o) >= s.end();
    }
}
