package app.dispofold.api;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response.Status;

import app.dispofold.model.Rules;
import app.dispofold.store.Store;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed({ "planner", "viewer" })
public class RulesResource {

    /** A catalogue entry with the weight currently in effect; only tunable weights can be set. */
    public record ConstraintWeight(String id, String level, long defaultWeight, long weight, boolean tunable) {
    }

    @Inject
    Store store;

    @Inject
    PlanService plans;

    @GET
    @Path("rules")
    public Rules get() {
        return shown(store.rules());
    }

    /** The rules as the API shows them: the months of the habits always with their effective value. */
    private static Rules shown(Rules rules) {
        return rules.withHabitMonths(rules.habitWindow());
    }

    @PUT
    @Path("rules")
    @RolesAllowed("planner")
    public Rules put(Rules rules) {
        String problem = problem(rules);
        if (problem != null) {
            throw ApiErrors.error(Status.BAD_REQUEST, problem,
                    "rules.minDailyRest".equals(problem) ? Map.of("minHours", Rules.MIN_DAILY_REST_HOURS) : Map.of(),
                    "Ungültige Regeln");
        }
        // The default shown by GET must not change what is stored: the input fingerprint of the plans contains the
        // rules, so rules saved without the months of the habits keep them out when they come back with the default.
        Rules saved = rules.habitMonths() != null && rules.habitMonths() == Rules.DEFAULT_HABIT_MONTHS
                && store.rules().habitMonths() == null ? rules.withHabitMonths(null) : rules;
        store.saveRules(saved);
        return shown(saved);
    }

    /** The error code of the first reason why the rules cannot be used, or null. */
    static String problem(Rules r) {
        if (r == null) {
            return "rules.missing";
        }
        if (r.nightStart() == null || r.nightEnd() == null) {
            return "rules.nightWindow";
        }
        if (r.minDailyRestHours() < Rules.MIN_DAILY_REST_HOURS) {
            return "rules.minDailyRest";
        }
        if (r.minWeeklyRestHours() < 0 || r.maxDutyHours() <= 0 || r.maxWeekHours() <= 0
                || r.maxAverageWeekHours() <= 0 || r.nightMinHours() < 0 || r.historyMonths() < 0
                || r.maxWishesPerPerson() < 0 || r.averagingWeeks() < 1
                || (r.maxOverTargetPercent() != null && r.maxOverTargetPercent() < 0)
                || (r.minFreeSundays() != null && r.minFreeSundays() < 0)
                || (r.averageTolerancePercent() != null && !(r.averageTolerancePercent() >= 0))) {
            return "rules.values";
        }
        if (r.minBlock() < 1 || r.maxBlock() < r.minBlock()) {
            return "rules.block";
        }
        if (r.nightRest() < 0 || r.nightRest() > Rules.MAX_SWITCH_DAYS || r.dayToNight() < 0
                || r.dayToNight() > Rules.MAX_SWITCH_DAYS || r.nightMixWindow() < 1 || r.nightMixWindow() > 12
                || r.nightMixSlack() < 0 || r.nightMixSlack() > Rules.MAX_NIGHT_MIX_TOLERANCE
                || r.targetTolerance() < 0 || r.targetTolerance() > Rules.MAX_TARGET_TOLERANCE_HOURS
                || r.usualShiftShare() < 0 || r.usualShiftShare() > Rules.MAX_USUAL_SHIFT_PERCENT
                || r.habitWindow() < 1 || r.habitWindow() > Rules.MAX_HABIT_MONTHS) {
            return "rules.values";
        }
        if (r.nightMin() < 0 || r.nightMax() < 1 || r.nightMax() < r.nightMin()) {
            return "rules.nightBlock";
        }
        if (r.accountCarryShare() < 0 || r.accountCarryShare() > 1) {
            return "rules.accountShare";
        }
        if (r.weights() != null && r.weights().values().stream().anyMatch(w -> w == null || w < 0)) {
            return "rules.weights";
        }
        if (r.timeZone() == null || !ZoneId.getAvailableZoneIds().contains(r.timeZone())) {
            return "rules.timeZone";
        }
        return null;
    }

    @GET
    @Path("constraints")
    public List<ConstraintWeight> constraints() {
        Map<String, Long> weights = store.rules().weights() == null ? Map.of() : store.rules().weights();
        return plans.facade().constraintCatalog().stream()
                .map(c -> new ConstraintWeight(c.id(), c.level(), c.defaultWeight(),
                        c.tunable() ? weights.getOrDefault(c.id(), c.defaultWeight()) : c.defaultWeight(),
                        c.tunable()))
                .toList();
    }
}
