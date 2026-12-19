package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.dispofold.model.Dataset;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.planning.PlanningInput;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.Test;

/**
 * The absence hours to expect in a month: from the hours credited by absences in the history months, less those
 * already credited in the month; only shown, the planning does not use them.
 */
class ExpectedAbsenceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** A history entry of the person with these credited absence hours, as an import or a month closing writes it. */
    static HistoryEntry entry(String personId, String month, double absenceHours) {
        return MAPPER.convertValue(Map.of("personId", personId, "month", month, "source", "import", "hours", 120.0,
                "absenceHours", absenceHours), HistoryEntry.class);
    }

    /** The key figures of the person in the small month without duties, with these history entries added. */
    static JsonNode stats(String personId, List<HistoryEntry> added) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<HistoryEntry> history = new ArrayList<>(d.history());
        history.addAll(added);
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), history, d.periods());
        PlanAnalysis analysis = new TimefoldPlanningFacade().analyze(new PlanningInput(changed, base.period(),
                base.rules(), List.of()));
        return MAPPER.valueToTree(analysis.people().stream().filter(p -> p.personId().equals(personId))
                .findFirst().orElseThrow());
    }

    @Test
    void theMeanOfTheHistoryMonthsLessWhatTheMonthAlreadyCredits() {
        // the small month is January 2027; P0004 has no absence in it (checked below), so nothing is credited yet
        JsonNode none = stats("P0004", List.of());
        assertThat(none.get("creditedHours").asDouble()).isZero();
        // no history month with credited absence hours: nothing to expect, the field is left out
        assertThat(none.has("expectedAbsenceHours")).isFalse();
        // 20 and 40 hours in two months before: 30 to expect
        JsonNode two = stats("P0004", List.of(entry("P0004", "2026-11", 20), entry("P0004", "2026-12", 40)));
        assertThat(two.get("expectedAbsenceHours").asDouble()).isEqualTo(30);
        // months older than twelve months before and months from the planning month on do not count
        JsonNode window = stats("P0004", List.of(entry("P0004", "2025-12", 100), entry("P0004", "2026-01", 10),
                entry("P0004", "2027-01", 100), entry("P0004", "2027-02", 100)));
        assertThat(window.get("expectedAbsenceHours").asDouble()).isEqualTo(10);
        // another person's months do not count
        assertThat(stats("P0004", List.of(entry("P0005", "2026-12", 50))).has("expectedAbsenceHours")).isFalse();
    }

    @Test
    void absencesAlreadyInTheMonthCountAgainstWhatToExpect() {
        // a person with credited absences in the month: the mean less those hours, never below 0
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        String absent = base.period().absences().get(0).personId();
        double credited = stats(absent, List.of()).get("creditedHours").asDouble();
        assertThat(credited).isPositive();
        JsonNode more = stats(absent, List.of(entry(absent, "2026-12", credited + 12)));
        assertThat(more.get("expectedAbsenceHours").asDouble()).isEqualTo(12);
        JsonNode less = stats(absent, List.of(entry(absent, "2026-12", credited / 2)));
        assertThat(less.get("expectedAbsenceHours").asDouble()).isZero();
    }
}
