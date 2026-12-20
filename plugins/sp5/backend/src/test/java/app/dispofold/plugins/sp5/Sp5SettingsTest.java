package app.dispofold.plugins.sp5;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The option "Bereiche einer Person aus": new settings start with "reserve", stored ones keep their meaning. */
class Sp5SettingsTest {

    final ObjectMapper m = new ObjectMapper();

    @Test
    void newSettingsTakeTheReserveStoredOnesKeepTheGroups() throws Exception {
        assertThat(Sp5Settings.withDefaults(m, null).get("options").get("areaSource").asText()).isEqualTo("reserve");
        // switching the plugin on stores an empty object: new settings too
        assertThat(Sp5Settings.withDefaults(m, m.readTree("{}")).get("options").get("areaSource").asText())
                .isEqualTo("reserve");
        // stored before the option, with areas from history at 3 and shifts from history at 1: as before
        JsonNode stored = m.readTree("""
                {"root": "", "path": "", "mapping": null,
                 "options": {"historyMonths": 12, "areasFromHistory": 3, "shiftsFromHistory": 1}}""");
        JsonNode o = Sp5Settings.withDefaults(m, stored).get("options");
        assertThat(o.get("areaSource").asText()).isEqualTo("groups");
        assertThat(o.get("areasFromHistory").asInt()).isEqualTo(3);
        assertThat(o.get("shiftsFromHistory").asInt()).isEqualTo(1);
        // stored without options at all: the groups too
        assertThat(Sp5Settings.withDefaults(m, m.readTree("{\"root\": \"\"}")).get("options").get("areaSource").asText())
                .isEqualTo("groups");
        // a saved choice stays
        JsonNode chosen = m.readTree("{\"options\": {\"areaSource\": \"history\", \"historyAreaDuties\": 5}}");
        assertThat(Sp5Settings.checked(m, chosen).get("options").get("historyAreaDuties").asInt()).isEqualTo(5);
        for (String bad : List.of("{\"areaSource\": \"alle\"}", "{\"areaSource\": 1}", "{\"historyAreaDuties\": 0}")) {
            JsonNode body = m.readTree("{\"options\": " + bad + "}");
            assertThatThrownBy(() -> Sp5Settings.checked(m, body)).as(bad).isNotNull();
        }
    }

    @Test
    void areasWithoutRecentDutiesAreByHandAfterSixMonthsAndSavedSettingsKeepTheirValue() throws Exception {
        // new settings, and the empty object switching the plugin on stores, take 6 (the export program: 3)
        assertThat(Sp5Settings.withDefaults(m, null).get("options").get("recentMonths").asInt()).isEqualTo(6);
        assertThat(Sp5Settings.withDefaults(m, m.readTree("{}")).get("options").get("recentMonths").asInt())
                .isEqualTo(6);
        // a save stores every option with its value: settings saved with the 3 of before keep it
        JsonNode saved = Sp5Settings.checked(m, m.readTree("""
                {"root": "", "path": "", "options": {"recentMonths": 3}}"""));
        assertThat(saved.get("options").get("recentMonths").asInt()).isEqualTo(3);
        assertThat(Sp5Settings.withDefaults(m, saved).get("options").get("recentMonths").asInt()).isEqualTo(3);
        // a save without the option stores the default
        assertThat(Sp5Settings.checked(m, m.readTree("{\"root\": \"\", \"path\": \"\"}")).get("options")
                .get("recentMonths").asInt()).isEqualTo(6);
    }

    @Test
    void theMaximumOfTheDemandIsTheUsualPeakUnlessChosen() throws Exception {
        assertThat(Sp5Settings.withDefaults(m, null).get("options").get("demandMax").asText()).isEqualTo("p90");
        // stored before the option: the usual peak, as computed before
        JsonNode stored = m.readTree("{\"options\": {\"historyMonths\": 12}}");
        assertThat(Sp5Settings.withDefaults(m, stored).get("options").get("demandMax").asText()).isEqualTo("p90");
        JsonNode chosen = m.readTree("{\"options\": {\"demandMax\": \"min\"}}");
        assertThat(Sp5Settings.checked(m, chosen).get("options").get("demandMax").asText()).isEqualTo("min");
        for (String bad : List.of("{\"demandMax\": \"max\"}", "{\"demandMax\": 90}")) {
            JsonNode body = m.readTree("{\"options\": " + bad + "}");
            assertThatThrownBy(() -> Sp5Settings.checked(m, body)).as(bad).isNotNull();
        }
    }

    @Test
    void theMinimumOfTheDemandIsThatOfEachPostInNewSettingsAndOfEachSegmentInThoseStoredBefore() throws Exception {
        // new settings (none stored, or the empty object that switching the plugin on stores): per post of duties
        for (JsonNode none : new JsonNode[] { null, m.readTree("{}") }) {
            assertThat(Sp5Settings.withDefaults(m, none).get("options").get("demandMin").asText()).isEqualTo("whole");
        }
        // stored before the option: per segment, as computed before
        JsonNode stored = m.readTree("{\"options\": {\"historyMonths\": 12}}");
        assertThat(Sp5Settings.withDefaults(m, stored).get("options").get("demandMin").asText()).isEqualTo("segment");
        JsonNode chosen = m.readTree("{\"options\": {\"demandMin\": \"segment\"}}");
        assertThat(Sp5Settings.checked(m, chosen).get("options").get("demandMin").asText()).isEqualTo("segment");
        for (String bad : List.of("{\"demandMin\": \"p90\"}", "{\"demandMin\": true}")) {
            JsonNode body = m.readTree("{\"options\": " + bad + "}");
            assertThatThrownBy(() -> Sp5Settings.checked(m, body)).as(bad).isNotNull();
        }
    }

    @Test
    void newAreasAreFoundOverThreeMonthsAndTakeTheirDemandUnlessTurnedOff() throws Exception {
        for (JsonNode stored : new JsonNode[] { null, m.readTree("{}") }) {
            JsonNode o = Sp5Settings.withDefaults(m, stored).get("options");
            assertThat(o.get("newAreaMonths").asInt()).isEqualTo(3);
            assertThat(o.get("newAreaDemand").asBoolean()).isTrue();
        }
        // settings stored before the option keep it off, as they computed then
        JsonNode before = m.readTree("{\"options\": {\"historyMonths\": 12}}");
        assertThat(Sp5Settings.withDefaults(m, before).get("options").get("newAreaDemand").asBoolean()).isFalse();
        JsonNode off = m.readTree("{\"options\": {\"newAreaDemand\": false}}");
        assertThat(Sp5Settings.withDefaults(m, off).get("options").get("newAreaDemand").asBoolean()).isFalse();
        JsonNode chosen = m.readTree("{\"options\": {\"newAreaMonths\": 4, \"newAreaDemand\": true}}");
        assertThat(Sp5Settings.checked(m, chosen).get("options").get("newAreaMonths").asInt()).isEqualTo(4);
        assertThat(Sp5Settings.checked(m, chosen).get("options").get("newAreaDemand").asBoolean()).isTrue();
        assertThat(Sp5Settings.checked(m, m.readTree("{\"options\": {\"newAreaMonths\": 0}}")).get("options")
                .get("newAreaMonths").asInt()).isZero();
        for (String bad : List.of("{\"newAreaMonths\": -1}", "{\"newAreaMonths\": 25}", "{\"newAreaMonths\": 1.5}",
                "{\"newAreaDemand\": \"ja\"}", "{\"newAreaDemand\": null}")) {
            JsonNode body = m.readTree("{\"options\": " + bad + "}");
            assertThatThrownBy(() -> Sp5Settings.checked(m, body)).as(bad).isInstanceOfSatisfying(
                    jakarta.ws.rs.WebApplicationException.class, e -> assertThat(m.valueToTree(e.getResponse()
                            .getEntity()).path("params").path("field").asText()).isEqualTo(bad.substring(2,
                                    bad.indexOf('"', 2))));
        }
    }
}
