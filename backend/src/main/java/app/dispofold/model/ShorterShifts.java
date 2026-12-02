package app.dispofold.model;

import java.util.List;
import java.util.Map;

/**
 * What keeps the duties of a finished plan from a shorter shift: for every duty each shorter shift of its area on
 * the same day and no duty, the rest of the plan as it is, scored with the full score. Counts only, by the length of
 * the duty ({@code <8}, {@code 8-10}, {@code 10-12}, {@code 12+} hours), with constraint ids; no people, shifts,
 * areas or days.
 *
 * <p>Outcome of a try, the first that applies: {@code notSelectable} (the shift is not in the person's choices for the
 * solver: a restriction, on request only, not that weekday, an area no longer the person's; not scored), {@code gap}
 * (less demand covered in all), {@code hard} (a hard rule worse), {@code target} (better on the soft score only, but
 * lowers the person's counted hours and leaves them further beyond the target tolerance under the scaled target: the
 * final pass does not take it), {@code better} or {@code equal} (full score),
 * {@code mediumWorse} (more staffing above the maximum or outside any demand), {@code softWorse}.
 */
public record ShorterShifts(List<Length> lengths) {

    /**
     * One class of duty lengths.
     *
     * @param duties the duties of the class planned by the solver (not fixed by planners)
     * @param pinned duties of the class fixed by planners, left out
     * @param shorter tries of a shorter shift by outcome
     * @param best the duties by the best outcome of their shorter tries; {@code none} without a shorter shift in the
     *        area
     * @param drop tries of no duty by outcome
     * @param hardBy hard tries (shorter shift or no duty) by the hard rule with the largest loss
     * @param worseBy tries with a worse medium or soft score by the constraint with the largest loss on that level
     * @param softDelta the soft score change per constraint (negative: a loss), summed over each duty's shorter shift
     *        with the best full score among those that leave no gap and keep the hard rules
     */
    public record Length(String length, int duties, int pinned, Map<String, Integer> shorter,
            Map<String, Integer> best, Map<String, Integer> drop, Map<String, Integer> hardBy,
            Map<String, Integer> worseBy, Map<String, Long> softDelta) {
    }
}
