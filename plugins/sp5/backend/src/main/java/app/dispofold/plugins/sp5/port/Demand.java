package app.dispofold.plugins.sp5.port;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Port of sp5export/demand.py: per-shift staffing into per-area demand windows. Segments and windows are int arrays
 * ({from, to, count} and {from, to, min, max}); a max of null (Python None) is held as {@link #NONE}.
 */
final class Demand {

    /** Python None in a window's max. */
    static final int NONE = Integer.MIN_VALUE;

    /** Tuple order of (from, to, min, max) windows; None (only in max) never meets an int in the same place. */
    static final Comparator<int[]> TUPLE = (a, b) -> Arrays.compare(a, b);

    private Demand() {
    }

    /** Staffing over one calendar day as (from, to, count) segments between shift boundaries. */
    static List<int[]> coverageSegments(List<int[]> today, List<int[]> yesterday) {
        List<int[]> spans = new ArrayList<>(today);
        for (int[] y : yesterday) {
            if (y[1] > TimeUtil.DAY) {
                spans.add(new int[] { y[0] - TimeUtil.DAY, y[1] - TimeUtil.DAY, y[2] });
            }
        }
        TreeSet<Integer> set = new TreeSet<>(List.of(0, TimeUtil.DAY));
        for (int[] s : spans) {
            set.add(Math.min(Math.max(s[0], 0), TimeUtil.DAY));
            set.add(Math.min(Math.max(s[1], 0), TimeUtil.DAY));
        }
        Integer[] points = set.toArray(new Integer[0]);
        List<int[]> segments = new ArrayList<>();
        for (int i = 0; i + 1 < points.length; i++) {
            int a = points[i];
            int b = points[i + 1];
            int c = 0;
            for (int[] s : spans) {
                if (s[0] <= a && b <= s[1]) {
                    c += s[2];
                }
            }
            if (c != 0) {
                segments.add(new int[] { a, b, c });
            }
        }
        return segments;
    }

    /** Median of the counts; halfway between two counts (x.5) is rounded up. */
    static int medianUp(List<Integer> counts) {
        int[] v = counts.stream().mapToInt(Integer::intValue).sorted().toArray();
        int n = v.length;
        return n % 2 == 1 ? v[n / 2] : Math.floorDiv(v[n / 2 - 1] + v[n / 2] + 1, 2);
    }

    /** Nearest-rank percentile of the counts. */
    static int percentileUp(List<Integer> counts, int percent) {
        int[] v = counts.stream().mapToInt(Integer::intValue).sorted().toArray();
        return v[Math.max(1, Math.floorDiv(percent * v.length + 99, 100)) - 1];
    }

    /**
     * The windows of {@link #startDayWindows(List)}; with {@code keepMinima} (Dispofold only) those of the
     * {@link #nightSteps} of the profile, so that no minimum after midnight is lost.
     */
    static List<int[]> startDayWindows(List<int[]> profile, boolean keepMinima) {
        return startDayWindows(keepMinima ? nightSteps(profile) : profile);
    }

    /**
     * The steps of a profile as its windows after midnight can give them (Dispofold only). Those windows all start at
     * the last segment start before midnight, so the staffing they give can only fall from there: each minimum there
     * is raised to the highest one after it (whoever is there later started before midnight), and each maximum to
     * what the minima need, never below the history (a lower maximum would make staffing that the history had
     * overstaffing). demand.py takes the steps as they are, and loses a higher minimum early in the night or writes a
     * window below 0. A profile without steps after midnight stays as it is.
     */
    static List<int[]> nightSteps(List<int[]> profile) {
        if (profile.stream().noneMatch(x -> x[0] >= TimeUtil.DAY)) {
            return profile;
        }
        int p = profile.stream().filter(x -> x[0] < TimeUtil.DAY).mapToInt(x -> x[0]).max()
                .orElseThrow(() -> new Py.Raised("ValueError"));
        List<int[]> steps = new ArrayList<>();
        for (int[] x : profile) {
            steps.add(x.clone());
        }
        int first = 0;
        while (steps.get(first)[0] < p) {
            first++;
        }
        for (int k = steps.size() - 2; k >= first; k--) {
            steps.get(k)[2] = Math.max(steps.get(k)[2], steps.get(k + 1)[2]);
        }
        int[] last = steps.get(steps.size() - 1);
        last[3] = Math.max(last[3], last[2]);
        for (int k = steps.size() - 2; k >= first; k--) {
            int[] x = steps.get(k);
            int[] after = steps.get(k + 1);
            x[3] = Math.max(Math.max(x[3], x[2]), after[3] + x[2] - after[2]);
        }
        return steps;
    }

    /** Demand windows (from, to, min, max) for the staffing of duties that start on one day (see demand.py). */
    static List<int[]> startDayWindows(List<int[]> profile) {
        List<int[]> head = new ArrayList<>(profile);
        List<int[]> layers = new ArrayList<>();
        if (profile.stream().anyMatch(x -> x[0] >= TimeUtil.DAY)) {
            int p = profile.stream().filter(x -> x[0] < TimeUtil.DAY).mapToInt(x -> x[0]).max()
                    .orElseThrow(() -> new Py.Raised("ValueError"));
            head = new ArrayList<>(profile.stream().filter(x -> x[0] < p).toList());
            List<int[]> steps = profile.stream().filter(x -> x[0] >= p).toList();
            int belowMin = 0;
            int belowMax = 0;
            for (int k = steps.size() - 1; k >= 0; k--) {
                int[] x = steps.get(k);
                int layerMax = x[3] - belowMax;
                int layerMin = Math.min(x[2] - belowMin, layerMax);
                if (layerMax > 0) {
                    layers.add(new int[] { p, x[1], layerMin, layerMax });
                }
                belowMin += layerMin;
                belowMax += layerMax;
            }
            java.util.Collections.reverse(layers);
        }
        List<int[]> windows = new ArrayList<>();
        for (int[] x : head) {
            int[] last = windows.isEmpty() ? null : windows.get(windows.size() - 1);
            if (last != null && last[1] == x[0] && last[2] == x[2] && last[3] == x[3] && x[1] - last[0] <= TimeUtil.DAY) {
                windows.set(windows.size() - 1, new int[] { last[0], x[1], x[2], x[3] });
            } else {
                windows.add(new int[] { x[0], x[1], x[2], x[3] });
            }
        }
        for (int i = layers.size() - 1; i >= 0; i--) {
            int[] x = layers.get(i);
            int[] last = windows.isEmpty() ? null : windows.get(windows.size() - 1);
            if (last != null && last[1] == x[0] && last[2] == x[2] && last[3] == x[3] && x[1] - last[0] <= TimeUtil.DAY) {
                windows.set(windows.size() - 1, new int[] { last[0], x[1], x[2], x[3] });
                layers.remove(i);
                break;
            }
        }
        List<int[]> all = new ArrayList<>(windows);
        all.addAll(layers);
        all.sort(TUPLE);
        return all;
    }

    /**
     * Dispofold only (demand.py has no such step): the minima of a profile (from, to, min, max) lowered to what the
     * duties covered as a whole. A run of adjacent segments with a minimum of at least k keeps k only if on at least
     * half of the days (the median over the days of the run's smallest count) every segment of it had k duties;
     * else only on the common part of the longest spans that had (or, without a common part, on the longest of them,
     * then the one of more days, then the earliest), and the rest of the run gets k - 1. So the median of each segment
     * on its own no longer joins staggered duties of different days into a minimum that only a longer duty covers.
     * The maxima stay.
     *
     * @param counts for each segment of the profile the duties covering it on each day
     */
    static List<int[]> wholeMinima(List<int[]> profile, List<int[]> counts) {
        return wholeMinima(profile, counts, false);
    }

    /**
     * {@link #wholeMinima(List, List)}; with {@code mostDays} (for the duties of one post) of the longest spans only
     * those covered on the most days: a span that only an edge on exactly half of the days makes one of them no
     * longer cuts the core of one covered on more.
     */
    static List<int[]> wholeMinima(List<int[]> profile, List<int[]> counts, boolean mostDays) {
        List<int[]> result = new ArrayList<>();
        for (int[] x : profile) {
            result.add(x.clone());
        }
        int top = result.stream().mapToInt(x -> x[2]).max().orElse(0);
        for (int k = 1; k <= top; k++) {
            int i = 0;
            while (i < result.size()) {
                if (result.get(i)[2] < k) {
                    i++;
                    continue;
                }
                int j = i;
                while (j + 1 < result.size() && result.get(j + 1)[2] >= k
                        && result.get(j + 1)[0] == result.get(j)[1]) {
                    j++;
                }
                if (!whole(counts, i, j, k)) {
                    int[] core = core(result, counts, i, j, k, mostDays);
                    for (int m = i; m <= j; m++) {
                        if (core == null || m < core[0] || m > core[1]) {
                            result.get(m)[2] = k - 1;
                        }
                    }
                }
                i = j + 1;
            }
        }
        return result;
    }

    /** Days of a day type below which {@link #postMinima} keeps the minimum of each segment. */
    static final int POST_DAYS = 4;

    /**
     * Dispofold only: the minima of a profile lowered per post of duties. The duties of a post are alternatives, so
     * {@link #wholeMinima} of each post on its own, of the duties that carry it ({@link #mainKinds}), added up; at
     * least {@link #wholeMinima} of all duties together and at most the minimum of the segment. A day duty and the
     * night duty right after it are two posts, so the night keeps its minimum although no duty covers the day and the
     * night as a whole. With fewer than {@link #POST_DAYS}
     * days the minimum of each segment stays.
     *
     * @param days for each day of the day type its duties, each with its spans
     */
    static List<int[]> postMinima(List<int[]> profile, List<List<List<int[]>>> days) {
        List<int[]> result = new ArrayList<>();
        for (int[] x : profile) {
            result.add(x.clone());
        }
        if (days.size() < POST_DAYS) {
            return result;
        }
        List<int[]> floor = wholeMinima(profile, counts(profile, days));
        List<int[]> kept = new ArrayList<>();
        List<Set<List<Integer>>> carried = new ArrayList<>();
        for (Set<List<Integer>> all : posts(days)) {
            Set<List<Integer>> post = mainKinds(all, days);
            List<List<List<int[]>>> own = new ArrayList<>();
            for (List<List<int[]>> day : days) {
                own.add(day.stream().filter(duty -> post.contains(extent(duty))).toList());
            }
            List<int[]> counts = counts(profile, own);
            List<int[]> rows = new ArrayList<>();
            for (int i = 0; i < profile.size(); i++) {
                List<Integer> c = Arrays.stream(counts.get(i)).boxed().toList();
                rows.add(new int[] { profile.get(i)[0], profile.get(i)[1], medianUp(c), profile.get(i)[3] });
            }
            int[] minima = wholeMinima(rows, counts, true).stream().mapToInt(x -> x[2]).toArray();
            kept.add(minima.length == 0 ? new int[0] : minima);
            carried.add(post);
        }
        int[] total = new int[profile.size()];
        for (List<Integer> group : alternatives(carried, kept, days)) {
            for (int i = 0; i < total.length; i++) {
                final int at = i;
                // the posts of a group take turns, so only what all of them keep is there on every day
                total[i] += group.stream().mapToInt(p -> kept.get(p)[at]).min().orElse(0);
            }
        }
        for (int i = 0; i < result.size(); i++) {
            result.get(i)[2] = Math.min(result.get(i)[2], Math.max(total[i], floor.get(i)[2]));
        }
        return result;
    }

    /**
     * The posts (as indexes into {@code carried}) grouped into those that take turns: posts that are never there on
     * the same day and overlap in time are alternatives; a group holds posts that are alternatives of each other
     * pairwise (not a chain: A and C that are both alternatives of B may be there on the same days). A group of one
     * is a post that nobody takes turns with, as is one that keeps no minimum itself. Two duties in turn on half of the days each, overlapping for half
     * of the shorter, are two posts, but their minima must not be added up to what neither of them covers.
     */
    static List<List<Integer>> alternatives(List<Set<List<Integer>>> carried, List<int[]> kept,
            List<List<List<int[]>>> days) {
        int n = carried.size();
        List<Set<Integer>> on = new ArrayList<>();
        for (Set<List<Integer>> post : carried) {
            Set<Integer> postDays = new HashSet<>();
            for (int d = 0; d < days.size(); d++) {
                if (days.get(d).stream().anyMatch(duty -> post.contains(extent(duty)))) {
                    postDays.add(d);
                }
            }
            on.add(postDays);
        }
        // a group is a set of posts that take turns pairwise (a chain of alternatives is not one); only posts that
        // keep a minimum themselves are grouped, one that is hardly ever there must not take the others' minimum
        List<List<Integer>> groups = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final int a = i;
            List<Integer> into = null;
            for (List<Integer> g : groups) {
                if (keeps(kept, a) && g.stream().noneMatch(b -> !keeps(kept, b) || !inTurn(carried, on, a, b))) {
                    into = g;
                    break;
                }
            }
            if (into == null) {
                into = new ArrayList<>();
                groups.add(into);
            }
            into.add(a);
        }
        return groups;
    }

    private static boolean keeps(List<int[]> kept, int post) {
        return Arrays.stream(kept.get(post)).anyMatch(x -> x > 0);
    }

    /** Two posts that are never there on the same day and overlap in time. */
    private static boolean inTurn(List<Set<List<Integer>>> carried, List<Set<Integer>> on, int a, int b) {
        boolean together = on.get(a).stream().anyMatch(on.get(b)::contains);
        Set<List<Integer>> other = carried.get(b);
        boolean overlap = carried.get(a).stream().anyMatch(x -> other.stream()
                .anyMatch(y -> Math.min(x.get(1), y.get(1)) > Math.max(x.get(0), y.get(0))));
        return !together && overlap;
    }

    /**
     * The duties of the days grouped into posts by their extent (from, to), the most frequent first: a duty joins the
     * post it is an alternative to (both on the same day on fewer than half of the days of the rarer one) and overlaps
     * for more than half of the shorter, the one it overlaps most; else it starts a post.
     */
    static List<Set<List<Integer>>> posts(List<List<List<int[]>>> days) {
        Map<List<Integer>, Set<Integer>> on = new LinkedHashMap<>();
        for (int d = 0; d < days.size(); d++) {
            for (List<int[]> duty : days.get(d)) {
                on.computeIfAbsent(extent(duty), x -> new HashSet<>()).add(d);
            }
        }
        List<List<Integer>> order = new ArrayList<>(on.keySet());
        order.sort(Comparator.<List<Integer>>comparingInt(x -> -on.get(x).size()).thenComparingInt(x -> x.get(0))
                .thenComparingInt(x -> x.get(1)));
        List<Set<List<Integer>>> posts = new ArrayList<>();
        List<Set<Integer>> postDays = new ArrayList<>();
        for (List<Integer> x : order) {
            int best = -1;
            int bestOverlap = 0;
            for (int p = 0; p < posts.size(); p++) {
                Set<Integer> both = new HashSet<>(postDays.get(p));
                both.retainAll(on.get(x));
                int overlap = posts.get(p).stream().mapToInt(y -> 2 * (Math.min(x.get(1), y.get(1))
                        - Math.max(x.get(0), y.get(0))) - Math.min(x.get(1) - x.get(0), y.get(1) - y.get(0)))
                        .max().orElseThrow();
                if (both.size() * 2 < Math.min(postDays.get(p).size(), on.get(x).size()) && overlap > bestOverlap) {
                    best = p;
                    bestOverlap = overlap;
                }
            }
            if (best < 0) {
                posts.add(new HashSet<>(List.of(x)));
                postDays.add(new HashSet<>(on.get(x)));
            } else {
                posts.get(best).add(x);
                postDays.get(best).addAll(on.get(x));
            }
        }
        return posts;
    }

    /**
     * The duties of a post that carry it: the most frequent first until they are there on more than half of the days,
     * and those as frequent as the last of them. A rare duty of the post neither adds to its minimum nor cuts its core.
     */
    static Set<List<Integer>> mainKinds(Set<List<Integer>> post, List<List<List<int[]>>> days) {
        Map<List<Integer>, Set<Integer>> on = new HashMap<>();
        for (int d = 0; d < days.size(); d++) {
            for (List<int[]> duty : days.get(d)) {
                if (post.contains(extent(duty))) {
                    on.computeIfAbsent(extent(duty), x -> new HashSet<>()).add(d);
                }
            }
        }
        List<List<Integer>> order = new ArrayList<>(on.keySet());
        order.sort(Comparator.<List<Integer>>comparingInt(x -> -on.get(x).size()).thenComparingInt(x -> x.get(0))
                .thenComparingInt(x -> x.get(1)));
        Set<List<Integer>> result = new HashSet<>();
        Set<Integer> covered = new HashSet<>();
        int last = -1;
        for (List<Integer> x : order) {
            if (covered.size() * 2 > days.size() && on.get(x).size() != last) {
                break;
            }
            result.add(x);
            covered.addAll(on.get(x));
            last = on.get(x).size();
        }
        return result;
    }

    /** The first start and the last end of the spans of a duty. */
    static List<Integer> extent(List<int[]> duty) {
        return List.of(duty.stream().mapToInt(s -> s[0]).min().orElseThrow(),
                duty.stream().mapToInt(s -> s[1]).max().orElseThrow());
    }

    /** For each segment of the profile the duties covering it on each day. */
    static List<int[]> counts(List<int[]> profile, List<List<List<int[]>>> days) {
        List<int[]> result = new ArrayList<>();
        for (int[] x : profile) {
            int[] c = new int[days.size()];
            for (int d = 0; d < days.size(); d++) {
                for (List<int[]> duty : days.get(d)) {
                    c[d] += duty.stream().anyMatch(s -> s[0] <= x[0] && x[1] <= s[1]) ? 1 : 0;
                }
            }
            result.add(c);
        }
        return result;
    }

    /** Whether the segments i to j had k duties each on at least half of the days. */
    private static boolean whole(List<int[]> counts, int i, int j, int k) {
        return medianUp(smallest(counts, i, j)) >= k;
    }

    /** For each day the smallest count of the segments i to j. */
    /** The days on which every segment of the span v had k duties. */
    private static long coveredDays(List<int[]> counts, int[] v, int k) {
        return smallest(counts, v[0], v[1]).stream().filter(c -> c >= k).count();
    }

    private static List<Integer> smallest(List<int[]> counts, int i, int j) {
        List<Integer> result = new ArrayList<>();
        for (int d = 0; d < counts.get(i).length; d++) {
            int c = Integer.MAX_VALUE;
            for (int m = i; m <= j; m++) {
                c = Math.min(c, counts.get(m)[d]);
            }
            result.add(c);
        }
        return result;
    }

    /**
     * The segments (first, last) of the run i to j that keep the minimum k, see {@link #wholeMinima}; null where no
     * segment had k duties on half of the days (counts of duties below a minimum of their sections).
     */
    private static int[] core(List<int[]> profile, List<int[]> counts, int i, int j, int k, boolean mostDays) {
        List<int[]> valid = new ArrayList<>();
        for (int x = i; x <= j; x++) {
            for (int y = x; y <= j; y++) {
                if (whole(counts, x, y, k)) {
                    valid.add(new int[] { x, y });
                }
            }
        }
        if (valid.isEmpty()) {
            return null;
        }
        List<int[]> maximal = valid.stream().filter(v -> valid.stream()
                .noneMatch(w -> w[0] <= v[0] && v[1] <= w[1] && (w[0] != v[0] || w[1] != v[1]))).toList();
        long most = maximal.stream().mapToLong(v -> coveredDays(counts, v, k)).max().orElseThrow();
        List<int[]> longest = mostDays ? maximal.stream().filter(v -> coveredDays(counts, v, k) == most).toList()
                : maximal;
        int from = longest.stream().mapToInt(v -> v[0]).max().orElseThrow();
        int to = longest.stream().mapToInt(v -> v[1]).min().orElseThrow();
        if (from <= to) {
            return new int[] { from, to };
        }
        Comparator<int[]> order = Comparator.<int[]>comparingInt(v -> profile.get(v[1])[1] - profile.get(v[0])[0])
                .thenComparingLong(v -> coveredDays(counts, v, k))
                .reversed().thenComparingInt(v -> v[0]);
        return longest.stream().min(order).orElseThrow();
    }
}
