package app.dispofold.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Evaluation of a plan.
 *
 * @param hardViolations number of hard constraint matches (must be 0)
 * @param gaps uncovered demand; empty when the demand is fully covered
 * @param uncoveredHours person hours of demand not covered
 * @param overstaffedHours person hours above the demand (above the maximum, or the minimum without one, and duties
 *        without any demand); together with {@code uncoveredHours} they make the medium score
 * @param singleDaysOff single days off between two duties of a person
 * @param blockDays days by which blocks of duties are shorter or longer than the preferred block length
 * @param demandHours person hours of the minimum demand of the month's days, to set against the hours of the people;
 *        null when not computed
 */
public record PlanAnalysis(String score, int hardViolations, List<ConstraintSummary> constraints,
        List<CoverageGap> gaps, List<PersonStats> people, double uncoveredHours, double overstaffedHours,
        int singleDaysOff, int blockDays, @JsonInclude(JsonInclude.Include.NON_NULL) Double demandHours) {

    /** An evaluation without the hours of the minimum demand. */
    public PlanAnalysis(String score, int hardViolations, List<ConstraintSummary> constraints,
            List<CoverageGap> gaps, List<PersonStats> people, double uncoveredHours, double overstaffedHours,
            int singleDaysOff, int blockDays) {
        this(score, hardViolations, constraints, gaps, people, uncoveredHours, overstaffedHours, singleDaysOff,
                blockDays, null);
    }
}
