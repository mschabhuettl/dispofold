package app.dispofold.api;

import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response.Status;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.Rules;
import app.dispofold.store.Store;
import app.dispofold.store.Writes;

@Writes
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

    @Inject
    ObjectMapper mapper;

    /** The rules with their {@code revision}. */
    @GET
    @Path("rules")
    public ObjectNode get() {
        Store.StoredRules stored = store.storedRules();
        return withRevision(shown(stored.rules()), stored.revision());
    }

    private ObjectNode withRevision(Rules rules, long revision) {
        ObjectNode node = mapper.valueToTree(rules);
        node.put("revision", revision);
        return node;
    }

    /** The rules as the API shows them: the months of the habits always with their effective value. */
    private static Rules shown(Rules rules) {
        return rules.withHabitMonths(rules.habitWindow());
    }

    /**
     * Stores the rules if they are based on the stored revision (header {@code If-Match} or body field
     * {@code revision}), as the planning month; the answer has the new revision.
     */
    @PUT
    @Path("rules")
    @RolesAllowed("planner")
    public ObjectNode put(@HeaderParam("If-Match") String ifMatch, ObjectNode body) {
        Long revision = body == null ? null : revision(ifMatch, body.remove("revision"));
        Rules rules;
        try {
            rules = body == null ? null : mapper.treeToValue(body, Rules.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw ApiErrors.error(Status.BAD_REQUEST, "request.rulesFormat", "Regeln im falschen Format");
        }
        String problem = problem(rules);
        if (problem != null) {
            throw ApiErrors.error(Status.BAD_REQUEST, problem,
                    "rules.minDailyRest".equals(problem) ? Map.of("minHours", Rules.MIN_DAILY_REST_HOURS) : Map.of(),
                    "Ungültige Regeln");
        }
        // The default is stored as no value: the input fingerprint of the plans contains the rules, so the default
        // shown by GET and sent back, or set again after another value, keeps the plans of before current.
        Rules saved = rules.habitMonths() != null && rules.habitMonths() == Rules.DEFAULT_HABIT_MONTHS
                ? rules.withHabitMonths(null) : rules;
        saved = saved.usualLengthPercent() != null
                && saved.usualLengthPercent() == Rules.DEFAULT_USUAL_LENGTH_PERCENT
                ? saved.withUsualLengthPercent(null) : saved;
        try {
            return withRevision(shown(saved), store.saveRules(saved, revision));
        } catch (Store.ConflictException e) {
            throw ApiErrors.error(Status.CONFLICT, "rules.conflict", "Die Regeln wurden inzwischen geändert");
        }
    }

    private static Long revision(String ifMatch, JsonNode inBody) {
        String value = ifMatch != null ? ifMatch.replace("\"", "").trim()
                : inBody != null && !inBody.isNull() ? inBody.asText() : null;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiErrors.error(Status.PRECONDITION_REQUIRED, "rules.revisionMissing", "Revision der Regeln fehlt");
        }
    }

    /** The error code of the first reason why the rules cannot be used, or null. */
    static String problem(Rules r) {
        if (r == null) {
            return "rules.missing";
        }
        if (r.nightStart() == null || r.nightEnd() == null) {
            return "rules.nightWindow";
        }
        if (!(r.minDailyRestHours() >= Rules.MIN_DAILY_REST_HOURS)) {
            return "rules.minDailyRest";
        }
        // every comparison is false for NaN, so each one says what is allowed
        if (!within(r.minDailyRestHours(), 0, Rules.MAX_HOURS) || !within(r.minWeeklyRestHours(), 0, Rules.MAX_HOURS)
                || !positive(r.maxDutyHours()) || !positive(r.maxWeekHours()) || !positive(r.maxAverageWeekHours())
                || !within(r.nightMinHours(), 0, Rules.MAX_HOURS) || r.historyMonths() < 0
                || r.maxWishesPerPerson() < 0 || r.averagingWeeks() < 1
                || (r.maxOverTargetPercent() != null && !within(r.maxOverTargetPercent(), 0, Rules.MAX_PERCENT))
                || (r.minFreeSundays() != null
                        && (r.minFreeSundays() < 0 || r.minFreeSundays() > Rules.MAX_FREE_SUNDAYS))
                || (r.averageTolerancePercent() != null
                        && !within(r.averageTolerancePercent(), 0, Rules.MAX_PERCENT))) {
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
                || r.habitWindow() < 1 || r.habitWindow() > Rules.MAX_HABIT_MONTHS
                || r.usualLengthShare() < 0 || r.usualLengthShare() > Rules.MAX_USUAL_LENGTH_PERCENT) {
            return "rules.values";
        }
        if (r.nightMin() < 0 || r.nightMax() < 1 || r.nightMax() < r.nightMin()) {
            return "rules.nightBlock";
        }
        if (!within(r.accountCarryShare(), 0, 1)) {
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

    private static boolean within(double value, double min, double max) {
        return value >= min && value <= max;
    }

    /** More than 0 hours, at most {@link Rules#MAX_HOURS}. */
    private static boolean positive(double hours) {
        return hours > 0 && hours <= Rules.MAX_HOURS;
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
