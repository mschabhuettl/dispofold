package app.dispofold.model;

import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A roster for one month. This is also the JSON export format (see docs/datenformat.md).
 *
 * @param score Timefold score string, e.g. "0hard/-120medium/-53210soft"
 * @param stopReason why the plan is STOPPED; only with that status, null for other plans and for plans stored before
 *        the reason was kept (left out of the JSON then)
 */
public record Plan(String format, int version, YearMonth month, PlanStatus status, String score, long seed,
        Instant updated, List<PlanAssignment> assignments, @JsonInclude(JsonInclude.Include.NON_NULL) StopReason stopReason) {

    public static final String FORMAT = "dispofold/plan";

    public Plan {
        if (status != PlanStatus.STOPPED) {
            stopReason = null;
        }
    }

    /** A plan without a reason (any status but a STOPPED one with a known reason). */
    public Plan(String format, int version, YearMonth month, PlanStatus status, String score, long seed,
            Instant updated, List<PlanAssignment> assignments) {
        this(format, version, month, status, score, seed, updated, assignments, null);
    }
}
