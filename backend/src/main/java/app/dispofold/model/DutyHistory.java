package app.dispofold.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * A person's duties in the history months before the planning month, as an import counts them: per shift and per
 * duty length. A shift that is no longer in the master data still counts by its length. Both maps count the same
 * duties.
 *
 * @param shifts duties per shift id
 * @param hours duties per duty length in hours (for example "10" or "8.5")
 * @param months the same duties per month ("2026-09"), each month with its shifts and hours and without months of its
 *        own; together they add up to {@code shifts} and {@code hours}. Null in data written before it existed: then
 *        all duties count as recent (see {@link #recent})
 */
public record DutyHistory(@JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Integer> shifts,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Integer> hours,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, DutyHistory> months) {

    /** A history without months. */
    public DutyHistory(Map<String, Integer> shifts, Map<String, Integer> hours) {
        this(shifts, hours, null);
    }

    /**
     * Fewer duties than this in the history give no usual shifts and lengths (everything would be unusual), only the
     * lengths above the longest worked count as unusual.
     */
    public static final int MIN_DUTIES = 10;

    public Map<String, Integer> shiftsOrEmpty() {
        return shifts == null ? Map.of() : shifts;
    }

    public Map<String, Integer> hoursOrEmpty() {
        return hours == null ? Map.of() : hours;
    }

    /** The duties counted per length. */
    public int duties() {
        return hoursOrEmpty().values().stream().mapToInt(Integer::intValue).sum();
    }

    /** The lower bound in hours of each length class, by its index (see {@link #lengthClass}; Person#usualLengths). */
    public static final List<Integer> LENGTH_BOUNDS = List.of(0, 8, 10, 12);

    /** The length class of a duty: 0 under 8 hours, 1 from 8 to under 10, 2 from 10 to under 12, 3 from 12. */
    public static int lengthClass(int minutes) {
        return minutes < 480 ? 0 : minutes < 600 ? 1 : minutes < 720 ? 2 : 3;
    }

    /** The length classes with at least one duty. */
    public Set<Integer> lengthClasses() {
        return lengthClasses(0);
    }

    /**
     * The length classes with at least one duty and at least this share of all duties, in percent (0: one duty is
     * enough): a single duty of another length (a substitution) does not make a habit.
     */
    public Set<Integer> lengthClasses(int percent) {
        Map<Integer, Integer> byClass = new HashMap<>();
        hoursOrEmpty().forEach((hours, n) -> {
            if (n != null && n > 0) {
                byClass.merge(lengthClass((int) Math.round(Double.parseDouble(hours) * 60)), n, Integer::sum);
            }
        });
        int all = duties();
        Set<Integer> classes = new HashSet<>();
        byClass.forEach((length, n) -> {
            if (100L * n >= (long) percent * all) {
                classes.add(length);
            }
        });
        return classes;
    }

    /**
     * The duties of the {@code count} months before {@code month}, which the rules personShifts and personLengths
     * use: the months from {@code month} minus {@code count} to the month before {@code month}. Without months (data
     * written before them) all duties; without any duty in those months all duties too, so that somebody back from a
     * long absence keeps the habits of before.
     */
    public DutyHistory recent(YearMonth month, int count) {
        if (months == null) {
            return this;
        }
        Map<String, Integer> recentShifts = new TreeMap<>();
        Map<String, Integer> recentHours = new TreeMap<>();
        months.forEach((key, m) -> {
            YearMonth at = YearMonth.parse(key);
            if (at.isBefore(month) && !at.isBefore(month.minusMonths(count)) && m != null) {
                m.shiftsOrEmpty().forEach((id, n) -> recentShifts.merge(id, n, Integer::sum));
                m.hoursOrEmpty().forEach((h, n) -> recentHours.merge(h, n, Integer::sum));
            }
        });
        DutyHistory recent = new DutyHistory(recentShifts, recentHours);
        return recent.duties() == 0 ? this : recent;
    }

    /** Enough duties to say what is usual for the person. */
    public boolean telling() {
        return duties() >= MIN_DUTIES;
    }
}
