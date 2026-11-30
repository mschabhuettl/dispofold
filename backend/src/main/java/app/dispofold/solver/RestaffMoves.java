package app.dispofold.solver;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactory;
import ai.timefold.solver.core.impl.score.director.InnerScoreDirector;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * The duties of one area on one day planned anew together (ruin and recreate): the movable cells with a duty of the
 * area that day and up to {@link #FREE} movable people of the area free that day lose their duty, then each takes the
 * shift of the area or no duty that staffs the demand best, the people at work first and the free ones after them,
 * each group in a random order, and each again the best one given all others until none changes. After that every
 * duty, alone or with one other, that can stay as it was without staffing worse stays so. Where every duty of a
 * segment above its maximum is needed elsewhere, so that no single change gets through without a gap, this cuts one
 * duty back and gives the part still needed to a free person in one move. The duties are chosen on the staffing of
 * the area alone ({@link Staffing}): scoring each choice with the full score made a move cost as much as a hundred
 * others. Between plans that staff alike, the full score decides ({@link #VARIANTS} of them, ties broken at random),
 * so that the quality rules choose who takes which shift. Only a new plan of the area-day that lowers the medium
 * score there becomes a move, of just the duties that change. Half the tries start from an area and day with a
 * segment above its maximum. Random selection only, with the solver's random generator; only in areas with fixed
 * segments next to segments with room ({@link #mixedAreas}).
 */
public class RestaffMoves implements MoveIteratorFactory<Roster, Move<Roster>> {

    /** People of the area free that day that a move may give a duty, at most. */
    static final int FREE = 3;

    /** Area-days tried per move before the iterator gives a plain change of a random cell. */
    private static final int TRIES = 5;

    /** Plans of an area-day made per move, the best of them by the full score. */
    static final int VARIANTS = 4;

    /** A segment whose maximum equals its minimum, with a minimum to cover. */
    static boolean fixed(DemandSegment s) {
        return s.required() > 0 && s.max() != null && s.max() == s.required();
    }

    /**
     * The areas with fixed segments and segments with room above the minimum: only there does overMinimum hold the
     * windows next to a fixed one at their minimum, so that a long duty spills one person into the fixed one.
     */
    static Set<String> mixedAreas(Roster roster) {
        Set<String> fixed = new HashSet<>();
        Set<String> room = new HashSet<>();
        for (DemandSegment s : roster.getSegments()) {
            if (fixed(s)) {
                fixed.add(s.areaId());
            } else if (s.max() != null && s.max() > s.required()) {
                room.add(s.areaId());
            }
        }
        fixed.retainAll(room);
        return fixed;
    }

    /** Whether an area has both kinds of segments ({@link #mixedAreas}); without one the solver searches as before. */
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

    /** The movable cells of the month per area and day that have a shift of the area; all cells per day. */
    private List<AreaDay> areaDays = List.of();
    private Map<String, AreaDay> byKey = Map.of();
    /** All cells per area and day that can have or have a duty of the area, pinned ones too, for the staffing. */
    private Map<String, List<DutyCell>> staffByKey = Map.of();
    private List<DutyCell> movable = List.of();
    /** The segments of the area-days, for the ones above their maximum. */
    private List<DemandSegment> watched = List.of();

    /** The movable cells of one area on one day, with their shifts of that area. */
    record AreaDay(String areaId, LocalDate day, List<DutyCell> cells, Map<DutyCell, List<ShiftOption>> options,
            List<DemandSegment> segments) {
    }

    @Override
    public void phaseStarted(ScoreDirector<Roster> scoreDirector) {
        index(scoreDirector);
    }

    /** The area-days of the month, after the phase started. */
    List<AreaDay> areaDays() {
        return areaDays;
    }

    private void index(ScoreDirector<Roster> scoreDirector) {
        Map<String, AreaDay> keys = new LinkedHashMap<>();
        Set<String> mixed = mixedAreas(scoreDirector.getWorkingSolution());
        staffByKey = new HashMap<>();
        movable = new ArrayList<>();
        for (DutyCell c : scoreDirector.getWorkingSolution().getCells()) {
            Set<String> areas = new HashSet<>();
            c.getOptions().forEach(o -> areas.add(o.getAreaId()));
            areas.add(c.getAreaId());
            areas.remove(null);
            for (String area : areas) {
                staffByKey.computeIfAbsent(area + "|" + c.getDate(), k -> new ArrayList<>()).add(c);
            }
            if (c.isPinned() || !c.isInMonth()) {
                continue;
            }
            movable.add(c);
            for (ShiftOption o : c.getOptions()) {
                if (o.isCompRest() || !mixed.contains(o.getAreaId())) {
                    continue;
                }
                AreaDay ad = keys.computeIfAbsent(o.getAreaId() + "|" + c.getDate(),
                        k -> new AreaDay(o.getAreaId(), c.getDate(), new ArrayList<>(), new IdentityHashMap<>(),
                                new ArrayList<>()));
                if (!ad.options().containsKey(c)) {
                    ad.cells().add(c);
                    ad.options().put(c, new ArrayList<>());
                }
                ad.options().get(c).add(o);
            }
        }
        // the segments of the area that a duty of the day could touch
        Map<String, List<DemandSegment>> byArea = new HashMap<>();
        for (DemandSegment seg : scoreDirector.getWorkingSolution().getSegments()) {
            byArea.computeIfAbsent(seg.areaId(), k -> new ArrayList<>()).add(seg);
        }
        for (AreaDay ad : keys.values()) {
            long from = Long.MAX_VALUE;
            long to = Long.MIN_VALUE;
            for (DutyCell c : ad.cells()) {
                for (ShiftOption o : ad.options().get(c)) {
                    from = Math.min(from, c.startOf(o));
                    to = Math.max(to, c.endOf(o));
                }
            }
            for (DemandSegment seg : byArea.getOrDefault(ad.areaId(), List.of())) {
                if (seg.start() < to && from < seg.end()) {
                    ad.segments().add(seg);
                }
            }
        }
        byKey = keys;
        watched = new ArrayList<>();
        for (DemandSegment seg : scoreDirector.getWorkingSolution().getSegments()) {
            if (byKey.containsKey(seg.areaId() + "|" + seg.day())) {
                watched.add(seg);
            }
        }
        areaDays = new ArrayList<>(keys.values());
    }

    @Override
    public Iterator<Move<Roster>> createRandomMoveIterator(ScoreDirector<Roster> scoreDirector,
            RandomGenerator random) {
        if (areaDays.isEmpty()) {
            index(scoreDirector);
        }
        Roster roster = scoreDirector.getWorkingSolution();
        InnerScoreDirector<Roster, ?> director = (InnerScoreDirector<Roster, ?>) scoreDirector;
        MoveCounts counts = roster.getMoveCounts();
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return !movable.isEmpty();
            }

            @Override
            public Move<Roster> next() {
                Move<Roster> move = null;
                for (int i = 0; i < TRIES && move == null; i++) {
                    AreaDay ad = random.nextBoolean() ? overstaffed(random) : null;
                    if (ad == null && !areaDays.isEmpty()) {
                        ad = areaDays.get(random.nextInt(areaDays.size()));
                    }
                    if (ad != null) {
                        move = restaff(ad, random, director);
                    }
                }
                MoveCounts.Kind kind = MoveCounts.Kind.RESTAFF;
                if (move == null) {
                    // no area-day to plan better found: a plain change of a cell, counted as one (a move without a
                    // change would be accepted as a step at an equal score and crowd out real steps)
                    DutyCell c = movable.get(random.nextInt(movable.size()));
                    List<ShiftOption> options = c.getOptions();
                    int pick = random.nextInt(options.size() + 1);
                    move = Moves.change(MergeMoves.SHIFT, c, pick == options.size() ? null : options.get(pick));
                    kind = MoveCounts.Kind.CHANGE;
                }
                if (counts != null) {
                    counts.made(kind, move);
                }
                return move;
            }
        };
    }

    /** A random area and day with a segment above its maximum, or null when there is none. */
    private AreaDay overstaffed(RandomGenerator random) {
        List<AreaDay> over = new ArrayList<>();
        for (DemandSegment s : watched) {
            if (staffing(s) > s.upper()) {
                AreaDay ad = byKey.get(s.areaId() + "|" + s.day());
                if (ad != null && (over.isEmpty() || over.get(over.size() - 1) != ad)) {
                    over.add(ad);
                }
            }
        }
        return over.isEmpty() ? null : over.get(random.nextInt(over.size()));
    }

    /** People of the segment's area on duty during it (duties of its day and of the days before and after). */
    private int staffing(DemandSegment s) {
        int n = 0;
        for (LocalDate d : new LocalDate[] { s.day().minusDays(1), s.day(), s.day().plusDays(1) }) {
            for (DutyCell c : staffByKey.getOrDefault(s.areaId() + "|" + d, List.of())) {
                if (c.isWork() && s.areaId().equals(c.getAreaId()) && c.overlap(s.start(), s.end()) > 0) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * The duties of the area-day planned anew on its staffing ({@link Staffing}), as the change moves of the cells
     * whose duty changes; null when that does not lower the medium score of the area's segments around the day. Of
     * {@link #VARIANTS} such plans, each breaking ties between equally staffing shifts at random, the one the full
     * score rates best (with a score director; else the first).
     */
    Move<Roster> restaff(AreaDay ad, RandomGenerator random, InnerScoreDirector<Roster, ?> director) {
        List<DutyCell> working = new ArrayList<>();
        List<DutyCell> free = new ArrayList<>();
        for (DutyCell c : ad.cells()) {
            if (c.getShift() == null) {
                free.add(c);
            } else if (!c.isCompRest() && ad.areaId().equals(c.getAreaId())) {
                working.add(c);
            }
        }
        if (working.isEmpty()) {
            return null;
        }
        // the people at work choose first, so that the free ones take only what is still needed
        shuffle(free, random);
        shuffle(working, random);
        List<DutyCell> cells = new ArrayList<>(working);
        cells.addAll(free.subList(0, Math.min(FREE, free.size())));
        Staffing staffing = new Staffing(ad, cells, around(ad));
        int n = cells.size();
        int[] before = new int[n];
        for (int i = 0; i < n; i++) {
            before[i] = staffing.choices(i).indexOf(cells.get(i).getShift());
        }
        long was = staffing.medium(before);
        List<int[]> plans = new ArrayList<>();
        long lowest = was;
        for (int v = 0; v < VARIANTS; v++) {
            int[] now = plan(staffing, before, random);
            long medium = staffing.medium(now);
            if (medium < lowest) {
                plans.clear();
                lowest = medium;
            }
            if (medium == lowest && medium < was && plans.stream().noneMatch(p -> Arrays.equals(p, now))) {
                plans.add(now);
            }
            if (plans.isEmpty()) {
                // the first plan does not staff better, as on most area-days: no more plans
                return null;
            }
        }
        Move<Roster> best = null;
        Comparable<Object> bestScore = null;
        for (int[] now : plans) {
            List<Move<Roster>> changes = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (now[i] != before[i]) {
                    changes.add(Moves.change(MergeMoves.SHIFT, cells.get(i), staffing.choices(i).get(now[i])));
                }
            }
            Move<Roster> move = changes.size() == 1 ? changes.get(0) : Moves.compose(changes);
            if (director == null || plans.size() == 1) {
                return move;
            }
            @SuppressWarnings("unchecked")
            Comparable<Object> score = (Comparable<Object>) director.executeTemporaryMove(move, false).raw();
            if (best == null || score.compareTo(bestScore) > 0) {
                best = move;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * One plan of the cells: each in turn the best choice given those before it, then each the best given all others
     * until none changes, on equal staffing the duty it had or else one at random; then back to the duty they had
     * wherever that costs nothing, one cell or two at a time, so that only the duties the gain needs change.
     */
    private static int[] plan(Staffing staffing, int[] before, RandomGenerator random) {
        int n = before.length;
        int[] now = new int[n];
        Arrays.fill(now, -1);
        for (int pass = 0; pass < 6; pass++) {
            boolean changed = false;
            for (int i = 0; i < n; i++) {
                int was = now[i];
                int best = Math.max(0, now[i]);
                long bestMedium = Long.MAX_VALUE;
                int ties = 0;
                for (int k = 0; k < staffing.choices(i).size(); k++) {
                    now[i] = k;
                    long m = staffing.medium(now);
                    if (m < bestMedium) {
                        bestMedium = m;
                        best = k;
                        ties = 1;
                    } else if (m == bestMedium && best != before[i]
                            && (k == before[i] || random.nextInt(++ties) == 0)) {
                        best = k;
                    }
                }
                changed |= best != was;
                now[i] = best;
            }
            if (pass > 0 && !changed) {
                break;
            }
        }
        long medium = staffing.medium(now);
        // one cell or two together back where that costs nothing: two people that only swapped who works stay as
        // they were
        for (boolean reverted = true; reverted; ) {
            reverted = false;
            for (int i = 0; i < n; i++) {
                for (int j = i; j < n && now[i] != before[i]; j++) {
                    if (now[j] == before[j]) {
                        continue;
                    }
                    int ki = now[i];
                    int kj = now[j];
                    now[i] = before[i];
                    now[j] = before[j];
                    long m = staffing.medium(now);
                    if (m <= medium) {
                        medium = m;
                        reverted = true;
                    } else {
                        now[i] = ki;
                        now[j] = kj;
                    }
                }
            }
        }
        return now;
    }

    /** The cells of the area on the day before, the day and the day after. */
    private List<DutyCell> around(AreaDay ad) {
        List<DutyCell> all = new ArrayList<>();
        for (int d = -1; d <= 1; d++) {
            all.addAll(staffByKey.getOrDefault(ad.areaId() + "|" + ad.day().plusDays(d), List.of()));
        }
        return all;
    }

    /**
     * The medium score of the demand of one area around one day as the cells being planned anew choose their duty:
     * missing people weighted like the demand rule, people above the maximum and duties outside any demand per minute,
     * with the default weights. The other duties of the area stay as they are.
     */
    static final class Staffing {
        private final List<DemandSegment> segments;
        private final int[] others;
        private final List<List<ShiftOption>> choices = new ArrayList<>();
        /** Per cell and choice the indices of the segments the duty overlaps; null where it overlaps none. */
        private final List<List<int[]>> covers = new ArrayList<>();
        private final List<List<Integer>> outside = new ArrayList<>();
        private final int[] count;

        Staffing(AreaDay ad, List<DutyCell> cells, List<DutyCell> around) {
            segments = ad.segments();
            others = new int[segments.size()];
            count = new int[segments.size()];
            java.util.Set<DutyCell> planned = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            planned.addAll(cells);
            for (DutyCell c : around) {
                if (planned.contains(c) || !c.isWork() || !ad.areaId().equals(c.getAreaId())) {
                    continue;
                }
                for (int j = 0; j < segments.size(); j++) {
                    if (c.overlap(segments.get(j).start(), segments.get(j).end()) > 0) {
                        others[j]++;
                    }
                }
            }
            for (DutyCell c : cells) {
                List<ShiftOption> options = new ArrayList<>();
                options.add(null);
                options.addAll(ad.options().get(c));
                choices.add(options);
                List<int[]> cover = new ArrayList<>();
                List<Integer> out = new ArrayList<>();
                for (ShiftOption o : options) {
                    List<Integer> hit = new ArrayList<>();
                    if (o != null) {
                        long from = c.startOf(o);
                        long to = c.endOf(o);
                        for (int j = 0; j < segments.size(); j++) {
                            if (segments.get(j).start() < to && from < segments.get(j).end()) {
                                hit.add(j);
                            }
                        }
                    }
                    cover.add(hit.stream().mapToInt(Integer::intValue).toArray());
                    out.add(o != null && hit.isEmpty() ? (int) (c.endOf(o) - c.startOf(o)) : 0);
                }
                covers.add(cover);
                outside.add(out);
            }
        }

        List<ShiftOption> choices(int cell) {
            return choices.get(cell);
        }

        /** The medium penalty (positive) with each cell on the given choice; -1: no duty yet, as no duty. */
        long medium(int[] choice) {
            System.arraycopy(others, 0, count, 0, others.length);
            long penalty = 0;
            for (int i = 0; i < choice.length; i++) {
                int k = Math.max(0, choice[i]);
                for (int j : covers.get(i).get(k)) {
                    count[j]++;
                }
                penalty += outside.get(i).get(k);
            }
            for (int j = 0; j < count.length; j++) {
                DemandSegment s = segments.get(j);
                if (count[j] < s.required()) {
                    penalty += ConstraintCatalog.DEMAND_WEIGHT * (s.required() - count[j]) * s.minutes();
                } else if (count[j] > s.upper()) {
                    penalty += (count[j] - s.upper()) * s.minutes();
                }
            }
            return penalty;
        }
    }

    private static <T> void shuffle(List<T> list, RandomGenerator random) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            T t = list.get(i);
            list.set(i, list.get(j));
            list.set(j, t);
        }
    }
}
