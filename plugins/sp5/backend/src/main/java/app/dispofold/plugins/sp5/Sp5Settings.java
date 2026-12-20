package app.dispofold.plugins.sp5;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.ws.rs.core.Response.Status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.plugin.api.PluginErrors;

/**
 * The plugin's settings (version 1):
 * {@code {"root", "path", "mapping", "options": {historyMonths, areasFromHistory, shiftsFromHistory, demand,
 * mixMinDuties, shiftMix, hiddenShiftsMonths, recentMonths, nightsFair, areaSource, historyAreaDuties}}}. The options
 * are those of sp5_export.py with its defaults (but recentMonths: 6, there 3) ({@code --no-shift-mix} is {@code shiftMix: false}); {@code nightsFair}
 * (default off) marks night shifts whose mapping rule leaves {@code unpopular} empty, as sp5_export.py always does.
 * {@code areaSource} (Dispofold only) is where a person's areas come from: "groups" (as sp5_export.py, with
 * areasFromHistory adding areas), "history" or "reserve" (the areas with at least historyAreaDuties duties, the group
 * areas below that left out or kept on request; areasFromHistory then has no effect). New settings start with
 * "reserve"; stored settings from before the option keep "groups", so that they compute as before. {@code demandMax}
 * (Dispofold only) is the maximum of the demand from the history: "p90" (as sp5_export.py) or "min" (the minimum);
 * stored settings from before the option keep "p90". {@code demandMin} (Dispofold only) is the minimum of the demand
 * from the history: "segment" (as sp5_export.py, the median of each segment on its own) or "whole" (per post only
 * where its duties covered it as a whole on at least half of the days); new settings start with "whole",
 * stored settings from before the option keep "segment". {@code newAreaMonths} (Dispofold only, 0 to the history's
 * maximum, 0 off) are the last months of the history that find areas started within it, {@code newAreaDemand}
 * (default on since 0.43.0; settings stored before keep their value, off without one) gives such an area the demand of those months. {@code "proposals":
 * {share, minDuties, months, restWords, discarded, familyShare, familyMinDuties, familyRatio, ignoreUntimed}} are the settings of the mapping proposals ({@link Sp5Proposals});
 * the discarded keys change only through their own routes, a save keeps the stored ones.
 */
final class Sp5Settings {

    static final int MAX_HISTORY_MONTHS = 24;
    static final List<String> AREA_SOURCES = List.of("groups", "history", "reserve");
    static final List<String> DEMAND_MAXIMA = List.of("p90", "min");
    /** The maximum of the demand from the history in new settings. */
    static final String NEW_DEMAND_MAX = "p90";
    static final List<String> DEMAND_MINIMA = List.of("segment", "whole");

    private Sp5Settings() {
    }

    static ObjectNode defaults(ObjectMapper mapper) {
        ObjectNode s = mapper.createObjectNode();
        s.put("root", "");
        s.put("path", "");
        s.putNull("mapping");
        ObjectNode o = s.putObject("options");
        o.put("historyMonths", 12);
        o.putNull("areasFromHistory");
        o.putNull("shiftsFromHistory");
        o.put("demand", "history");
        o.put("mixMinDuties", 10);
        o.put("shiftMix", true);
        o.put("hiddenShiftsMonths", 3);
        // the export program: 3; here 6, since 0.58.1 (saved settings keep their value: a save stores every option)
        o.put("recentMonths", 6);
        o.put("nightsFair", false);
        o.put("areaSource", "reserve");
        o.put("historyAreaDuties", 3);
        o.put("demandMax", NEW_DEMAND_MAX);
        o.put("demandMin", "whole");
        o.put("newAreaMonths", 3);
        o.put("newAreaDemand", true);
        ObjectNode p = s.putObject("proposals");
        p.put("share", 80);
        p.put("minDuties", 3);
        p.put("months", 0);
        p.putArray("restWords").add("Ersatzruhe");
        p.putArray("discarded");
        p.put("familyShare", 70);
        p.put("familyMinDuties", 2);
        p.put("familyRatio", 50);
        p.put("ignoreUntimed", true);
        return s;
    }

    /**
     * The stored settings with every missing key at its default; settings stored before the option areaSource (any
     * saved settings: an empty object is what switching the plugin on stores) keep the areas from the groups; so
     * do the options demandMax ("p90"), demandMin ("segment") and newAreaDemand (off) of settings stored before them.
     */
    static ObjectNode withDefaults(ObjectMapper mapper, JsonNode stored) {
        ObjectNode s = defaults(mapper);
        if (stored != null && stored.isObject()) {
            if (stored.size() > 0 && !stored.path("options").has("areaSource")) {
                ((ObjectNode) s.get("options")).put("areaSource", "groups");
            }
            if (stored.size() > 0 && !stored.path("options").has("demandMax")) {
                ((ObjectNode) s.get("options")).put("demandMax", "p90");
            }
            if (stored.size() > 0 && !stored.path("options").has("demandMin")) {
                ((ObjectNode) s.get("options")).put("demandMin", "segment");
            }
            if (stored.size() > 0 && !stored.path("options").has("newAreaDemand")) {
                ((ObjectNode) s.get("options")).put("newAreaDemand", false);
            }
            stored.fields().forEachRemaining(e -> {
                if (e.getKey().equals("options") || e.getKey().equals("proposals")) {
                    if (e.getValue().isObject()) {
                        e.getValue().fields().forEachRemaining(o -> ((ObjectNode) s.get(e.getKey()))
                                .set(o.getKey(), o.getValue()));
                    }
                } else if (s.has(e.getKey())) {
                    s.set(e.getKey(), e.getValue());
                }
            });
        }
        return s;
    }

    /** Checks settings a planner saves; the mapping is checked by the port as sp5_export.py checks it. */
    static ObjectNode checked(ObjectMapper mapper, JsonNode body) {
        if (body == null || !body.isObject()) {
            throw invalid("options");
        }
        for (String k : new String[] { "options", "proposals" }) {
            if (body.has(k) && !body.get(k).isObject()) {
                throw invalid(k);
            }
        }
        ObjectNode s = withDefaults(mapper, body);
        if (!s.get("root").isTextual() || !s.get("path").isTextual()) {
            throw invalid("folder");
        }
        JsonNode o = s.get("options");
        if (!intIn(o.get("historyMonths"), 0, MAX_HISTORY_MONTHS)) {
            throw invalid("historyMonths");
        }
        for (String k : new String[] { "areasFromHistory", "shiftsFromHistory" }) {
            if (!o.get(k).isNull() && !intIn(o.get(k), 1, Integer.MAX_VALUE)) {
                throw invalid(k);
            }
        }
        if (!o.get("demand").isTextual() || !(o.get("demand").asText().equals("history")
                || o.get("demand").asText().equals("sp5"))) {
            throw invalid("demand");
        }
        for (String k : new String[] { "mixMinDuties" }) {
            if (!intIn(o.get(k), 1, Integer.MAX_VALUE)) {
                throw invalid(k);
            }
        }
        for (String k : new String[] { "hiddenShiftsMonths", "recentMonths" }) {
            if (!intIn(o.get(k), 0, Integer.MAX_VALUE)) {
                throw invalid(k);
            }
        }
        if (!o.get("shiftMix").isBoolean()) {
            throw invalid("shiftMix");
        }
        if (!o.get("nightsFair").isBoolean()) {
            throw invalid("nightsFair");
        }
        if (!o.get("areaSource").isTextual() || !AREA_SOURCES.contains(o.get("areaSource").asText())) {
            throw invalid("areaSource");
        }
        if (!intIn(o.get("historyAreaDuties"), 1, Integer.MAX_VALUE)) {
            throw invalid("historyAreaDuties");
        }
        if (!o.get("demandMax").isTextual() || !DEMAND_MAXIMA.contains(o.get("demandMax").asText())) {
            throw invalid("demandMax");
        }
        if (!o.get("demandMin").isTextual() || !DEMAND_MINIMA.contains(o.get("demandMin").asText())) {
            throw invalid("demandMin");
        }
        if (!intIn(o.get("newAreaMonths"), 0, MAX_HISTORY_MONTHS)) {
            throw invalid("newAreaMonths");
        }
        if (!o.get("newAreaDemand").isBoolean()) {
            throw invalid("newAreaDemand");
        }
        JsonNode p = s.get("proposals");
        if (!intIn(p.get("share"), 1, 100)) {
            throw invalid("proposals.share");
        }
        if (!intIn(p.get("minDuties"), 0, Integer.MAX_VALUE)) {
            throw invalid("proposals.minDuties");
        }
        if (!intIn(p.get("months"), 0, 1200)) {
            throw invalid("proposals.months");
        }
        for (String k : new String[] { "familyShare", "familyRatio" }) {
            if (!intIn(p.get(k), 1, 100)) {
                throw invalid("proposals." + k);
            }
        }
        if (!intIn(p.get("familyMinDuties"), 1, Integer.MAX_VALUE)) {
            throw invalid("proposals.familyMinDuties");
        }
        if (!p.get("ignoreUntimed").isBoolean()) {
            throw invalid("proposals.ignoreUntimed");
        }
        for (String k : new String[] { "restWords", "discarded" }) {
            if (!p.get(k).isArray()) {
                throw invalid("proposals." + k);
            }
            for (JsonNode w : p.get(k)) {
                if (!w.isTextual() || w.asText().isBlank()) {
                    throw invalid("proposals." + k);
                }
            }
        }
        if (!s.get("mapping").isNull() && !s.get("mapping").isObject()) {
            throw invalid("mapping");
        }
        return s;
    }

    /** The settings of the proposals. */
    static Sp5Proposals.Settings proposals(JsonNode settings) {
        JsonNode p = settings.get("proposals");
        List<String> words = new ArrayList<>();
        p.get("restWords").forEach(w -> words.add(w.asText()));
        Set<String> discarded = new LinkedHashSet<>();
        p.get("discarded").forEach(w -> discarded.add(w.asText()));
        return new Sp5Proposals.Settings(p.get("share").asInt(), p.get("minDuties").asInt(), p.get("months").asInt(),
                words, discarded, p.get("familyShare").asInt(), p.get("familyMinDuties").asInt(),
                p.get("familyRatio").asInt(), p.get("ignoreUntimed").asBoolean());
    }

    private static boolean intIn(JsonNode n, int min, int max) {
        return n.isIntegralNumber() && n.canConvertToInt() && n.asInt() >= min && n.asInt() <= max;
    }

    /** The settings as the pages name them, for the error text (param "label"; "field" stays the key). */
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("options", "Optionen"),
            Map.entry("proposals", "Einstellungen der Vorschläge"),
            Map.entry("folder", "Ordner"),
            Map.entry("historyMonths", "Monate Historie (0 bis " + MAX_HISTORY_MONTHS + ")"),
            Map.entry("areasFromHistory", "Bereiche aus der Historie ab … Diensten (leer oder ab 1)"),
            Map.entry("shiftsFromHistory", "Schichten seltener als … Dienste nur von Hand (leer oder ab 1)"),
            Map.entry("demand", "Bedarf"),
            Map.entry("mixMinDuties", "Gewohnte Verteilung ab … Diensten (ab 1)"),
            Map.entry("hiddenShiftsMonths", "Ausgeblendete Schichten mit Diensten in den … Monaten davor (ab 0)"),
            Map.entry("recentMonths", "Bereiche ohne Dienst in den letzten … Monaten nur von Hand (ab 0)"),
            Map.entry("areaSource", "Bereiche einer Person aus"),
            Map.entry("historyAreaDuties", "Bereich aus der Historie ab … Diensten (ab 1)"),
            Map.entry("demandMax", "Höchstbesetzung aus der Historie"),
            Map.entry("demandMin", "Mindestbesetzung aus der Historie"),
            Map.entry("newAreaMonths", "Neue Bereiche: Vergleich mit den letzten … Monaten (0 bis "
                    + MAX_HISTORY_MONTHS + ")"),
            Map.entry("newAreaDemand", "Bedarf neuer Bereiche aus den letzten Monaten"),
            Map.entry("shiftMix", "Gewohnte Verteilung übernehmen"),
            Map.entry("nightsFair", "Nachtschichten automatisch fair verteilen"),
            Map.entry("proposals.share", "Anteil für eine Schicht (1 bis 100 %)"),
            Map.entry("proposals.minDuties", "Seltene Schicht: weniger Dienste als (ab 0)"),
            Map.entry("proposals.months", "Zeitraum in Monaten (0 bis 1200)"),
            Map.entry("proposals.restWords", "Wörter für die Ersatzruhe (keines leer)"),
            Map.entry("proposals.discarded", "Verworfene Vorschläge"),
            Map.entry("proposals.familyShare", "Schichtfamilien zusammenlegen ab (1 bis 100 %)"),
            Map.entry("proposals.familyMinDuties", "Arbeitet eine Familie ab … Diensten (ab 1)"),
            Map.entry("proposals.familyRatio", "Schichtnamen empfehlen unter (1 bis 100 %)"),
            Map.entry("proposals.ignoreUntimed", "Schichten ohne Zeitraum und Bedarf ignorieren"),
            Map.entry("mapping", "Zuordnung"),
            Map.entry("key", "Vorschlag"));

    static jakarta.ws.rs.WebApplicationException invalid(String field) {
        return PluginErrors.error(Status.BAD_REQUEST, "plugin.sp5.setting",
                Map.of("field", field, "label", LABELS.getOrDefault(field, field)), "Einstellung ungültig: " + field);
    }
}
