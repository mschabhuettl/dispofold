package app.dispofold.security;

import java.util.Iterator;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Viewers (role {@code viewer} without {@code planner}) see the roster but no personal wishes, restrictions, family
 * rules or absence reasons (health data). Their answers of {@code GET /api/dataset}, {@code /api/periods/{month}},
 * {@code /api/plans/{month}/analysis}, {@code /api/plans/{month}/people/{id}} and {@code /api/plans/{month}/hits}
 * are redacted here: wishes, restrictions and family rules are empty, every absence has the type {@code ABW}
 * ("abwesend"), wish counts (also in the history) are 0, personal balances (hours account, compensatory rest,
 * credited and charged absence hours), the usual mix, the id in the source system (personnel number), the night
 * comparison (who is in it, why not), the fairness loads, the duty history and the states of the areas ("nur von
 * Hand", "nie") are null or left out, and constraint
 * results about wishes, family rules, restrictions, absences, the fairness loads and the compensatory rest balance
 * are left out. Exports and the problem list are planner only (PlanResource,
 * DataResource: corrections file and pseudonymised export).
 */
@Provider
public class ViewerFilter implements ContainerResponseFilter {

    public static final String NEUTRAL_ABSENCE = "ABW";
    /**
     * Constraints whose results would tell wishes, family rules, restrictions, absences or the usual mix, the
     * order of an area's people, or the
     * goals (corrected by the hours account), the fairness loads or the compensatory rest balance (planned days
     * minus the penalty) in their parameters and scores.
     */
    static final Set<String> HIDDEN_CONSTRAINTS = Set.of("wishes", "family", "neverRestriction", "onRequest",
            "absence", "freeInsideAbsence", "targetHours", "maxMonthHours", "shiftMix", "fairNights", "fairWeekends",
            "fairHolidays", "fairUnpopular", "compRestBalance", "areaPriority", "areaPriorityFirst");
    static final Set<String> WISH_STATS = Set.of("wishes", "wishesMet", "historyWishes", "historyWishesMet");
    /** Personal balances: hours account and compensatory rest (and the absence hours and goals behind them). */
    static final Set<String> PERSON_BALANCES = Set.of("hoursAccount", "compRestBalance");
    static final Set<String> HISTORY_BALANCES = Set.of("hoursAccountAfter", "compRestBalanceAfter", "compRestUsed",
            "compRestEarned", "freeDaysOpenAfter");
    static final Set<String> STATS_BALANCES = Set.of("accountBefore", "accountAfter", "compRestBalanceAfter",
            "compRestEarned", "chargedHours", "creditedHours", "goalHours", "scaledGoalHours", "nightPool",
            "nightReason", "nightLoad", "nightMean", "weekendLoad", "holidayLoad", "unpopularLoad", "periodBalance",
            "accountRest", "accountCap", "creditFallbackDays", "freeDayHoursEarned", "freeDaysOpenAfter",
            "freeDaysWithoutHours", "freeDaysEarnedInMonth");

    private static final Pattern PERIOD = Pattern.compile("api/periods/[^/]+");
    private static final Pattern ANALYSIS = Pattern.compile("api/plans/[^/]+/analysis");
    private static final Pattern PERSON = Pattern.compile("api/plans/[^/]+/people/[^/]+");
    private static final Pattern HITS = Pattern.compile("api/plans/[^/]+/hits");

    @Inject
    ObjectMapper mapper;

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) {
        SecurityContext sc = request.getSecurityContext();
        if (!response.hasEntity() || response.getStatus() != 200 || !"GET".equals(request.getMethod()) || sc == null
                || sc.isUserInRole("planner") || !sc.isUserInRole("viewer")) {
            return;
        }
        // Segments without empty ones: "/api/dataset/" and "//api/dataset" reach the same method.
        String path = String.join("/", request.getUriInfo().getPathSegments().stream().map(s -> s.getPath())
                .filter(s -> !s.isEmpty()).toList());
        JsonNode node;
        if (path.equals("api/dataset")) {
            node = dataset(tree(response));
        } else if (PERIOD.matcher(path).matches()) {
            node = period(tree(response));
        } else if (ANALYSIS.matcher(path).matches()) {
            node = analysis(tree(response));
        } else if (PERSON.matcher(path).matches()) {
            node = explanation(tree(response));
        } else if (HITS.matcher(path).matches()) {
            node = hits(tree(response));
        } else {
            return;
        }
        response.setEntity(node);
    }

    private JsonNode tree(ContainerResponseContext response) {
        return mapper.valueToTree(response.getEntity());
    }

    static JsonNode dataset(JsonNode d) {
        for (JsonNode p : d.path("people")) {
            ((ObjectNode) p).putArray("familyRules");
            ((ObjectNode) p).putNull("shiftMix");
            ((ObjectNode) p).putNull("externalId");
            ((ObjectNode) p).remove("areaSources"); // group names and duty counts of the history
            ((ObjectNode) p).remove("dutyHistory"); // the usual distribution behind the usual mix
            ((ObjectNode) p).remove("usualLengths"); // like the usual mix
            ((ObjectNode) p).remove("areaPriority"); // the order of the people of an area: a ranking of colleagues
            ((ObjectNode) p).remove("areaStates"); // "nur von Hand" or "nie" in an area: restrictions
            blank(p, PERSON_BALANCES);
        }
        for (JsonNode a : d.path("areas")) {
            ((ObjectNode) a).remove("priorityMode"); // with the order itself
        }
        empty(d, "restrictions");
        for (JsonNode h : d.path("history")) {
            zero(h, Set.of("wishes", "wishesMet"));
            blank(h, HISTORY_BALANCES);
        }
        for (JsonNode period : d.path("periods")) {
            period(period);
        }
        return d;
    }

    static JsonNode period(JsonNode p) {
        empty(p, "wishes");
        for (JsonNode a : p.path("absences")) {
            ((ObjectNode) a).put("typeCode", NEUTRAL_ABSENCE);
        }
        return p;
    }

    static JsonNode analysis(JsonNode a) {
        removeHidden(a.path("constraints"), "id");
        for (JsonNode stats : a.path("people")) {
            stats(stats);
        }
        return a;
    }

    static JsonNode explanation(JsonNode e) {
        stats(e.path("stats"));
        removeHidden(e.path("hits"), "constraintId");
        removeTypeCodes(e.path("hits"));
        return e;
    }

    /** The hits of a plan by constraint id. */
    static JsonNode hits(JsonNode h) {
        if (h instanceof ObjectNode groups) {
            groups.remove(HIDDEN_CONSTRAINTS);
            groups.forEach(ViewerFilter::removeTypeCodes);
        }
        return h;
    }

    private static void removeTypeCodes(JsonNode hits) {
        for (JsonNode hit : hits) {
            if (hit.path("params") instanceof ObjectNode params) {
                params.remove("typeCode");
            }
        }
    }

    private static void stats(JsonNode stats) {
        zero(stats, WISH_STATS);
        blank(stats, STATS_BALANCES);
    }

    private static void blank(JsonNode node, Set<String> fields) {
        if (node instanceof ObjectNode o) {
            fields.forEach(k -> {
                if (o.has(k)) {
                    o.putNull(k);
                }
            });
        }
    }

    private static void zero(JsonNode node, Set<String> fields) {
        if (node instanceof ObjectNode o) {
            fields.forEach(k -> {
                if (o.has(k)) {
                    o.put(k, 0);
                }
            });
        }
    }

    private static void removeHidden(JsonNode list, String idField) {
        if (list instanceof ArrayNode array) {
            for (Iterator<JsonNode> it = array.iterator(); it.hasNext();) {
                if (HIDDEN_CONSTRAINTS.contains(it.next().path(idField).asText())) {
                    it.remove();
                }
            }
        }
    }

    private static void empty(JsonNode node, String field) {
        if (node instanceof ObjectNode o && o.has(field)) {
            o.putArray(field);
        }
    }
}
