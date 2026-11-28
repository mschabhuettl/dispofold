package app.dispofold.planning;

import java.util.List;

import app.dispofold.model.PlanAssignment;

/**
 * A new best solution during solving, or the final one.
 *
 * @param timeLimitReached the final one: the time limit ended the search before its move limit, so the plan depends
 *        on the speed of the machine
 */
public record SolveProgress(String score, int hardViolations, long elapsedMillis, boolean finished,
        List<PlanAssignment> assignments, boolean timeLimitReached) {

    /** Progress of a search that its time limit did not end. */
    public SolveProgress(String score, int hardViolations, long elapsedMillis, boolean finished,
            List<PlanAssignment> assignments) {
        this(score, hardViolations, elapsedMillis, finished, assignments, false);
    }
}
