package app.dispofold.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.Area;
import app.dispofold.model.Dataset;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.PersonStats;

/**
 * Every field of the answers viewers get is either shown to them or redacted by {@link ViewerFilter}: a new field
 * fails here until it is put in one of the two lists (and, when hidden, into the filter). Hidden fields are checked
 * against the filter.
 */
class ViewerFieldsTest {

    static final ObjectMapper MAPPER = new ObjectMapper();

    static final Set<String> PERSON_SHOWN = Set.of("id", "firstName", "lastName", "shortName", "weeklyHours",
            "areaIds", "entryDate", "exitDate", "excludedFrom", "volunteer");
    static final Set<String> PERSON_HIDDEN = Set.of("hoursAccount", "compRestBalance", "familyRules", "externalId",
            "shiftMix", "areaSources", "areaStates", "dutyHistory", "usualLengths", "areaPriority");

    static final Set<String> AREA_SHOWN = Set.of("id", "name", "color");
    /** How the order of the people counts: with the order itself, a ranking of colleagues, not for viewers. */
    static final Set<String> AREA_HIDDEN = Set.of("priorityMode");

    static final Set<String> HISTORY_SHOWN = Set.of("personId", "month", "source", "nights", "weekendsWorked",
            "holidays", "unpopular", "hours", "weeklyHours");
    static final Set<String> HISTORY_HIDDEN = Set.of("wishes", "wishesMet", "hoursAccountAfter",
            "compRestBalanceAfter", "compRestUsed", "compRestEarned", "freeDaysOpenAfter");

    static final Set<String> STATS_SHOWN = Set.of("personId", "targetHours", "plannedHours", "duties", "nights",
            "weekendsWorked", "weekendsOff", "holidays", "unpopular", "compRestPlanned", "singleDays", "historyNights",
            "historyWeekends", "historyHolidays", "historyUnpopular", "availableDays", "averageWeekHours",
            "averageComplete", "averageLimitHours", "plannedMix");
    static final Set<String> STATS_HIDDEN = union(ViewerFilter.WISH_STATS, ViewerFilter.STATS_BALANCES);

    /** Whole lists: restrictions are emptied, the wishes of the periods too, absences keep only "ABW". */
    static final Set<String> DATASET_SHOWN = Set.of("format", "version", "source", "areas", "shifts", "demand",
            "holidays", "absenceTypes", "people", "history", "periods");
    static final Set<String> DATASET_HIDDEN = Set.of("restrictions");
    static final Set<String> PERIOD_SHOWN = Set.of("month", "absences", "fixed", "previousDuties");
    static final Set<String> PERIOD_HIDDEN = Set.of("wishes");

    static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> u = new HashSet<>(a);
        u.addAll(b);
        return u;
    }

    static Set<String> fields(Class<? extends Record> type) {
        return Set.copyOf(Arrays.stream(type.getRecordComponents()).map(c -> c.getName()).toList());
    }

    static void classified(Class<? extends Record> type, Set<String> shown, Set<String> hidden) {
        assertThat(shown).as(type.getSimpleName() + ": shown and hidden at once").doesNotContainAnyElementsOf(hidden);
        assertThat(union(shown, hidden)).as(type.getSimpleName()
                + ": every field is shown to viewers or redacted (ViewerFilter); put a new one in a list of this test")
                .isEqualTo(fields(type));
    }

    @Test
    void everyFieldIsClassified() {
        classified(Person.class, PERSON_SHOWN, PERSON_HIDDEN);
        classified(Area.class, AREA_SHOWN, AREA_HIDDEN);
        classified(HistoryEntry.class, HISTORY_SHOWN, HISTORY_HIDDEN);
        classified(PersonStats.class, STATS_SHOWN, STATS_HIDDEN);
        classified(Dataset.class, DATASET_SHOWN, DATASET_HIDDEN);
        classified(Period.class, PERIOD_SHOWN, PERIOD_HIDDEN);
    }

    /** Absent, null, 0 or an empty list. */
    static boolean redacted(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() || (v.isNumber() && v.asDouble() == 0) || (v.isArray() && v.isEmpty());
    }

    static ObjectNode filled(Set<String> fields) {
        ObjectNode o = MAPPER.createObjectNode();
        fields.forEach(f -> o.put(f, 7));
        return o;
    }

    @Test
    void hiddenFieldsAreRedacted() {
        ObjectNode d = MAPPER.createObjectNode();
        d.putArray("people").add(filled(PERSON_HIDDEN));
        d.putArray("areas").add(filled(AREA_HIDDEN));
        d.putArray("history").add(filled(HISTORY_HIDDEN));
        d.put("restrictions", 7);
        d.putArray("periods").add(filled(PERIOD_HIDDEN));
        JsonNode seen = ViewerFilter.dataset(d);
        PERSON_HIDDEN.forEach(f -> assertThat(redacted(seen.path("people").get(0), f)).as("person." + f).isTrue());
        AREA_HIDDEN.forEach(f -> assertThat(redacted(seen.path("areas").get(0), f)).as("area." + f).isTrue());
        HISTORY_HIDDEN.forEach(f -> assertThat(redacted(seen.path("history").get(0), f)).as("history." + f).isTrue());
        assertThat(redacted(seen, "restrictions")).isTrue();
        assertThat(redacted(seen.path("periods").get(0), "wishes")).isTrue();

        ObjectNode e = MAPPER.createObjectNode();
        e.set("stats", filled(STATS_HIDDEN));
        e.putArray("hits");
        JsonNode stats = ViewerFilter.explanation(e).path("stats");
        STATS_HIDDEN.forEach(f -> assertThat(redacted(stats, f)).as("stats." + f).isTrue());
    }
}
