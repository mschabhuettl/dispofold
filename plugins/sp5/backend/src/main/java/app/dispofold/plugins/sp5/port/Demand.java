package app.dispofold.plugins.sp5.port;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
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
                    int[] core = core(result, counts, i, j, k);
                    for (int m = i; m <= j; m++) {
                        if (m < core[0] || m > core[1]) {
                            result.get(m)[2] = k - 1;
                        }
                    }
                }
                i = j + 1;
            }
        }
        return result;
    }

    /**
     * Dispofold only: the minima of a profile per post of duties; see {@link #wholeMinima}.
     *
     * @param days for each day of the day type its duties, each with its spans
     */
    static List<int[]> postMinima(List<int[]> profile, List<List<List<int[]>>> days) {
        return wholeMinima(profile, counts(profile, days));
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

    /** The segments (first, last) of the run i to j that keep the minimum k; see {@link #wholeMinima}. */
    private static int[] core(List<int[]> profile, List<int[]> counts, int i, int j, int k) {
        List<int[]> valid = new ArrayList<>();
        for (int x = i; x <= j; x++) {
            for (int y = x; y <= j; y++) {
                if (whole(counts, x, y, k)) {
                    valid.add(new int[] { x, y });
                }
            }
        }
        List<int[]> longest = valid.stream().filter(v -> valid.stream()
                .noneMatch(w -> w[0] <= v[0] && v[1] <= w[1] && (w[0] != v[0] || w[1] != v[1]))).toList();
        int from = longest.stream().mapToInt(v -> v[0]).max().orElseThrow();
        int to = longest.stream().mapToInt(v -> v[1]).min().orElseThrow();
        if (from <= to) {
            return new int[] { from, to };
        }
        Comparator<int[]> order = Comparator.<int[]>comparingInt(v -> profile.get(v[1])[1] - profile.get(v[0])[0])
                .thenComparingLong(v -> smallest(counts, v[0], v[1]).stream().filter(c -> c >= k).count())
                .reversed().thenComparingInt(v -> v[0]);
        return longest.stream().min(order).orElseThrow();
    }
}
