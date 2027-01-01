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

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactory;
import ai.timefold.solver.core.impl.score.director.InnerScoreDirector;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

/**
 * The duties of one area on one day planned anew together (ruin and recreate): the movable cells with a duty of the
 * area that day and up to {@link #FREE} movable people of the area free that day lose their duty, then each takes the
 * shift of the area or no duty that staffs the demand best, the people at work first and the free ones after them, each
 * group in a random order, and each again the best one given all others until none changes. Between choices that staff
 * alike, the person's habits decide ({@link Staffing#habit}: a shift or length new to the person, a rare shift, a shift
 * given only on request). After that every duty, alone or with one other, that can stay as it was without staffing
 * worse, or alike and fitting the habits worse, stays so; a change that only fits the habits better can so come with
 * the move. Where every duty of a segment above its maximum is needed elsewhere, so that no single change gets through
 * without a gap, this cuts one duty back and gives the part still needed to a free person in one move. The duties are
 * chosen on the staffing of the area alone ({@link Staffing}): scoring each choice with the full score made a move cost
 * as much as a hundred others. Each changed duty of a plan is checked alone against the hard rules (they hold per
 * person, and each cell is another person); a duty that breaks one is not chosen again for that try, and the plan is
 * made anew, in {@link #HARD_ROUNDS} rounds at most. Between plans that staff alike, the full score decides ({@link
 * #VARIANTS} of them, ties broken at random). Only a new plan of the area-day that lowers the medium score there
 * becomes a move, of just the duties that change. Half the tries start from an area and day with a segment above its
 * maximum, found once per step. What each try ends in is counted ({@link MoveCounts.Try}), and the plain change after
 * {@link #TRIES} failed tries counts as a fallback, not as this move. Random selection only, with the solver's random
 * generator; only in areas with fixed segments next to segments with room ({@link #mixedAreas}).
 */
public class RestaffMoves implements MoveIteratorFactory<Roster, Move<Roster>> {

    /** People of the area free that day that a move may give a duty, at most. */
    static final int FREE = 3;

    /** Area-days tried per move before the iterator gives a plain change of a random cell. */
    private static final int TRIES = 5;

    /** Plans of an area-day made per move, the best of them by the full score. */
    static final int VARIANTS = 4;

    /** Rounds of plans per try while each breaks a hard rule. */
    private static final int HARD_ROUNDS = 3;

    /** A segment with a minimum to cover and no room above it: the maximum is the minimum, or there is none. */
    static boolean fixed(DemandSegment s) {
        return s.required() > 0 && s.upper() == s.required();
    }

    /**
     * The areas with fixed segments and segments with room above the minimum: only there does overMinimum hold the
     * windows next to a fixed one at their minimum, so that a long duty spills one person into the fixed one. Told by
     * {@link DemandSegment#upper}, as the score does, so that demand it counts alike is planned alike.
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
    /** The area-days with a segment above its maximum, as of the step {@link #overStep}. */
    private List<AreaDay> over = List.of();
    private long overStep = -1;
    /** Soft weights of personShifts, personLengths, usualShifts and onRequest, for {@link Staffing#habit}. */
    private long[] habitWeights = new long[4];
    private MoveCounts counts;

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
        habitWeights = habitWeights(scoreDirector.getWorkingSolution());
        overStep = -1;
        watched = new ArrayList<>();
        for (DemandSegment seg : scoreDirector.getWorkingSolution().getSegments()) {
            if (byKey.containsKey(seg.areaId() + "|" + seg.day())) {
                watched.add(seg);
            }
        }
        areaDays = new ArrayList<>(keys.values());
    }

    /** The soft weights of the rules on a person's habits, in the order {@link Staffing#habit} takes them. */
    static long[] habitWeights(Roster roster) {
        String[] ids = { ConstraintCatalog.PERSON_SHIFTS, ConstraintCatalog.PERSON_LENGTHS,
                ConstraintCatalog.USUAL_SHIFTS, ConstraintCatalog.ON_REQUEST };
        long[] w = new long[ids.length];
        for (int i = 0; i < ids.length; i++) {
            HardMediumSoftScore weight = roster.getConstraintWeightOverrides() == null ? null
                    : roster.getConstraintWeightOverrides().getConstraintWeight(ids[i]);
            w[i] = weight != null ? weight.softScore()
                    : ConstraintCatalog.weight(ConstraintCatalog.get(ids[i]), Map.of());
        }
        return w;
    }

    @Override
    public Iterator<Move<Roster>> createRandomMoveIterator(ScoreDirector<Roster> scoreDirector,
            RandomGenerator random) {
        if (areaDays.isEmpty()) {
            index(scoreDirector);
        }
        Roster roster = scoreDirector.getWorkingSolution();
        InnerScoreDirector<Roster, ?> director = (InnerScoreDirector<Roster, ?>) scoreDirector;
        counts = roster.getMoveCounts();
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
                    boolean above = ad != null;
                    if (ad == null && !areaDays.isEmpty()) {
                        ad = areaDays.get(random.nextInt(areaDays.size()));
                    }
                    if (ad != null) {
                        tried(MoveCounts.Try.AREA_DAY);
                        if (above) {
                            tried(MoveCounts.Try.ABOVE_MAXIMUM);
                        }
                        move = restaff(ad, random, director);
                    }
                }
                MoveCounts.Kind kind = MoveCounts.Kind.RESTAFF;
                if (move == null) {
                    // no area-day to plan better found: a plain change of a cell, counted as a fallback (a move
                    // without a change would be accepted as a step at an equal score and crowd out real steps)
                    DutyCell c = movable.get(random.nextInt(movable.size()));
                    List<ShiftOption> options = c.getOptions();
                    int pick = random.nextInt(options.size() + 1);
                    move = Moves.change(MergeMoves.SHIFT, c, pick == options.size() ? null : options.get(pick));
                    kind = MoveCounts.Kind.FALLBACK;
                }
                if (counts != null) {
                    counts.made(kind, move);
                }
                return move;
            }
        };
    }

    private void tried(MoveCounts.Try outcome) {
        if (counts != null) {
            counts.tried(outcome);
        }
    }

    /**
     * A random area and day with a segment above its maximum, or null when there is none. The plan the selector sees
     * changes only from one step to the next, so the area-days are found once per step (with the counts that tell
     * the steps; else on every call).
     */
    private AreaDay overstaffed(RandomGenerator random) {
        long step = counts == null ? -1 : counts.steps();
        if (step < 0 || step != overStep) {
            List<AreaDay> found = new ArrayList<>();
            for (DemandSegment s : watched) {
                if (staffing(s) > s.upper()) {
                    AreaDay ad = byKey.get(s.areaId() + "|" + s.day());
                    if (ad != null && (found.isEmpty() || found.get(found.size() - 1) != ad)) {
                        found.add(ad);
                    }
                }
            }
            over = found;
            overStep = step;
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
     * {@link #VARIANTS} such plans, each breaking ties between equally staffing shifts by the habits and then at
     * random, whose changes each keep the hard rules, the one the full score rates best (with a score director; else
     * the first).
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
            tried(MoveCounts.Try.NOBODY_AT_WORK);
            return null;
        }
        // the people at work choose first, so that the free ones take only what is still needed
        shuffle(free, random);
        shuffle(working, random);
        List<DutyCell> cells = new ArrayList<>(working);
        cells.addAll(free.subList(0, Math.min(FREE, free.size())));
        Staffing staffing = new Staffing(ad, cells, around(ad), habitWeights);
        int n = cells.size();
        int[] before = new int[n];
        for (int i = 0; i < n; i++) {
            before[i] = staffing.choices(i).indexOf(cells.get(i).getShift());
        }
        long was = staffing.reset(before);
        List<int[]> plans;
        java.util.Map<Long, Boolean> keepsHard = new java.util.HashMap<>();
        long hard = Long.MIN_VALUE;
        for (int round = 0; ; round++) {
            plans = plans(staffing, before, was, random);
            if (plans.isEmpty()) {
                tried(round == 0 ? MoveCounts.Try.NO_BETTER_PLAN : MoveCounts.Try.BREAKS_HARD);
                return null;
            }
            if (director == null) {
                break;
            }
            // the hard rules hold per person and each cell is another person: a plan keeps them when each of its
            // changes alone does; a change that breaks one is not chosen again
            if (hard == Long.MIN_VALUE) {
                hard = ((HardMediumSoftScore) director.calculateScore().raw()).hardScore();
            }
            List<int[]> keeping = new ArrayList<>();
            for (int[] now : plans) {
                boolean keeps = true;
                for (int i = 0; i < n; i++) {
                    if (now[i] == before[i]) {
                        continue;
                    }
                    long key = (long) i << 32 | now[i];
                    Boolean ok = keepsHard.get(key);
                    if (ok == null) {
                        long h = ((HardMediumSoftScore) director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT,
                                cells.get(i), staffing.choices(i).get(now[i])), false).raw()).hardScore();
                        ok = h >= hard;
                        keepsHard.put(key, ok);
                    }
                    if (!ok) {
                        staffing.ban(i, now[i]);
                        keeps = false;
                    }
                }
                if (keeps) {
                    keeping.add(now);
                }
            }
            if (!keeping.isEmpty()) {
                plans = keeping;
                break;
            }
            if (round + 1 == HARD_ROUNDS) {
                tried(MoveCounts.Try.BREAKS_HARD);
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
     * Up to {@link #VARIANTS} plans of the cells that staff better than before, all with the lowest medium penalty
     * among them; none when the first does not staff better.
     */
    private static List<int[]> plans(Staffing staffing, int[] before, long was, RandomGenerator random) {
        List<int[]> plans = new ArrayList<>();
        long lowest = was;
        for (int v = 0; v < VARIANTS; v++) {
            int[] now = plan(staffing, before, random);
            long medium = staffing.medium();
            if (medium < lowest) {
                plans.clear();
                lowest = medium;
            }
            if (medium == lowest && medium < was && plans.stream().noneMatch(p -> Arrays.equals(p, now))) {
                plans.add(now);
            }
            if (plans.isEmpty()) {
                // the first plan does not staff better, as on most area-days: no more plans
                return plans;
            }
        }
        return plans;
    }

    /**
     * One plan of the cells: each in turn the best choice given those before it, then each the best given all others
     * until none changes, by staffing and then by the person's habits ({@link Staffing#habit}); on equal ones the duty
     * it had or else one at random. Then back to the duty they had, one cell or two at a time, wherever that staffs
     * better, or alike without fitting the habits worse, so that only the duties the gain in staffing or habits needs
     * change. Leaves the staffing on the plan.
     */
    private static int[] plan(Staffing staffing, int[] before, RandomGenerator random) {
        int n = before.length;
        int[] now = new int[n];
        Arrays.fill(now, -1);
        staffing.reset(now);
        for (int pass = 0; pass < 6; pass++) {
            boolean changed = false;
            for (int i = 0; i < n; i++) {
                int was = now[i];
                int best = -1;
                long bestMedium = Long.MAX_VALUE;
                long bestHabit = Long.MAX_VALUE;
                int ties = 0;
                for (int k = 0; k < staffing.choices(i).size(); k++) {
                    if (k != before[i] && staffing.banned(i, k)) {
                        continue;
                    }
                    long m = staffing.delta(i, k);
                    long h = staffing.habitDelta(i, k);
                    if (m < bestMedium || m == bestMedium && h < bestHabit) {
                        bestMedium = m;
                        bestHabit = h;
                        best = k;
                        ties = 1;
                    } else if (m == bestMedium && h == bestHabit && best != before[i]
                            && (k == before[i] || random.nextInt(++ties) == 0)) {
                        best = k;
                    }
                }
                changed |= best != was;
                staffing.set(i, best);
                now[i] = best;
            }
            if (pass > 0 && !changed) {
                break;
            }
        }
        long medium = staffing.medium();
        long habit = staffing.habit();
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
                    staffing.set(i, before[i]);
                    staffing.set(j, before[j]);
                    long m = staffing.medium();
                    long h = staffing.habit();
                    if (m < medium || m == medium && h <= habit) {
                        now[i] = before[i];
                        now[j] = before[j];
                        medium = m;
                        habit = h;
                        reverted = true;
                    } else {
                        staffing.set(j, kj);
                        staffing.set(i, ki);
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
     * with the default weights. The other duties of the area stay as they are. Keeps the staffing of one plan of the
     * cells ({@link #reset}) and changes it one cell at a time ({@link #set}), so that a choice costs only the
     * segments it touches.
     */
    static final class Staffing {
        private final List<DemandSegment> segments;
        private final int[] others;
        private final List<List<ShiftOption>> choices = new ArrayList<>();
        /** Per cell and choice the indices of the segments the duty overlaps; empty where it overlaps none. */
        private final List<int[][]> covers = new ArrayList<>();
        private final List<int[]> outside = new ArrayList<>();
        private final List<long[]> habits = new ArrayList<>();
        private final List<boolean[]> banned = new ArrayList<>();
        private final int[] count;
        private int[] current = new int[0];
        private long penalty;
        private long habit;

        Staffing(AreaDay ad, List<DutyCell> cells, List<DutyCell> around, long[] habitWeights) {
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
                int[][] cover = new int[options.size()][];
                int[] out = new int[options.size()];
                long[] h = new long[options.size()];
                for (int k = 0; k < options.size(); k++) {
                    ShiftOption o = options.get(k);
                    List<Integer> hit = new ArrayList<>();
                    if (o != null) {
                        long from = c.startOf(o);
                        long to = c.endOf(o);
                        for (int j = 0; j < segments.size(); j++) {
                            if (segments.get(j).start() < to && from < segments.get(j).end()) {
                                hit.add(j);
                            }
                        }
                        h[k] = habit(c, o, habitWeights);
                    }
                    cover[k] = hit.stream().mapToInt(Integer::intValue).toArray();
                    out[k] = o != null && hit.isEmpty() ? (int) (c.endOf(o) - c.startOf(o)) : 0;
                }
                covers.add(cover);
                outside.add(out);
                habits.add(h);
                banned.add(new boolean[options.size()]);
            }
        }

        /**
         * The soft cost of the shift for the person of the cell under the rules on habits: personShifts,
         * personLengths, usualShifts (by the shift's rarity) and onRequest, with their weights.
         */
        static long habit(DutyCell c, ShiftOption o, long[] w) {
            long h = w[2] * o.getRarity();
            if (c.getStaff().getUnusualShifts().contains(o.getId())) {
                h += w[0];
            }
            h += w[1] * c.getStaff().lengthCost(o.getId());
            if (c.getOnRequest().contains(o.getId())) {
                h += w[3];
            }
            return h;
        }

        List<ShiftOption> choices(int cell) {
            return choices.get(cell);
        }

        /** The cell never takes choice k again in a plan (it breaks a hard rule). */
        void ban(int cell, int k) {
            banned.get(cell)[k] = true;
        }

        boolean banned(int cell, int k) {
            return banned.get(cell)[k];
        }

        /** Each cell on the given choice (-1: no duty yet, as no duty); the medium penalty (positive) of it. */
        long reset(int[] choice) {
            current = new int[choice.length];
            System.arraycopy(others, 0, count, 0, others.length);
            penalty = 0;
            habit = 0;
            for (int i = 0; i < choice.length; i++) {
                int k = Math.max(0, choice[i]);
                current[i] = k;
                for (int j : covers.get(i)[k]) {
                    count[j]++;
                }
                penalty += outside.get(i)[k];
                habit += habits.get(i)[k];
            }
            for (int j = 0; j < count.length; j++) {
                penalty += cost(j, count[j]);
            }
            return penalty;
        }

        /** The medium penalty of the plan as it stands. */
        long medium() {
            return penalty;
        }

        /** The habit cost of the plan as it stands. */
        long habit() {
            return habit;
        }

        /** How the medium penalty would change with the cell on choice k (-1: no duty). */
        long delta(int i, int k) {
            int from = current[i];
            int to = Math.max(0, k);
            if (from == to) {
                return 0;
            }
            int[] a = covers.get(i)[from];
            int[] b = covers.get(i)[to];
            long d = outside.get(i)[to] - outside.get(i)[from];
            for (int j : a) {
                if (!contains(b, j)) {
                    d += cost(j, count[j] - 1) - cost(j, count[j]);
                }
            }
            for (int j : b) {
                if (!contains(a, j)) {
                    d += cost(j, count[j] + 1) - cost(j, count[j]);
                }
            }
            return d;
        }

        /** How the habit cost would change with the cell on choice k (-1: no duty). */
        long habitDelta(int i, int k) {
            return habits.get(i)[Math.max(0, k)] - habits.get(i)[current[i]];
        }

        /** The cell on choice k (-1: no duty). */
        void set(int i, int k) {
            int to = Math.max(0, k);
            penalty += delta(i, to);
            habit += habitDelta(i, to);
            int[] a = covers.get(i)[current[i]];
            int[] b = covers.get(i)[to];
            for (int j : a) {
                if (!contains(b, j)) {
                    count[j]--;
                }
            }
            for (int j : b) {
                if (!contains(a, j)) {
                    count[j]++;
                }
            }
            current[i] = to;
        }

        /** The medium penalty with each cell on the given choice, from scratch (leaves the plan as it stands). */
        long medium(int[] choice) {
            int[] saved = current;
            long savedPenalty = penalty;
            long savedHabit = habit;
            int[] savedCount = count.clone();
            long m = reset(choice);
            current = saved;
            penalty = savedPenalty;
            habit = savedHabit;
            System.arraycopy(savedCount, 0, count, 0, count.length);
            return m;
        }

        private long cost(int j, int n) {
            DemandSegment s = segments.get(j);
            if (n < s.required()) {
                return ConstraintCatalog.DEMAND_WEIGHT * (s.required() - n) * s.minutes();
            }
            return n > s.upper() ? (long) (n - s.upper()) * s.minutes() : 0;
        }

        private static boolean contains(int[] a, int j) {
            for (int x : a) {
                if (x == j) {
                    return true;
                }
            }
            return false;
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
