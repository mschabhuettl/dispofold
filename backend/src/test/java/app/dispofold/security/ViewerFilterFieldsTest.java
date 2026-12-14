package app.dispofold.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** The redaction of single answers, without a server. */
class ViewerFilterFieldsTest {

    static final ObjectMapper MAPPER = new ObjectMapper();

    static JsonNode json(String text) throws Exception {
        return MAPPER.readTree(text.replace('\'', '"'));
    }

    static final String FAIR = "{'constraintId':'%s','code':'hit.%s','params':{'count':5,'history':9,'load':1200,'mean':800}}";
    static final String BALANCE = "{'constraintId':'compRestBalance','code':'hit.compRestBalance','params':{'planned':3,'balance':2}}";

    @Test
    void hitsWithoutFairnessLoadsAndBalance() throws Exception {
        StringBuilder list = new StringBuilder("[");
        for (String id : new String[] { "fairNights", "fairWeekends", "fairHolidays", "fairUnpopular" }) {
            list.append(FAIR.formatted(id, id)).append(',');
        }
        list.append(BALANCE).append(']');

        JsonNode explanation = ViewerFilter.explanation(json("{'stats':{},'hits':" + list + "}"));
        assertThat(explanation.path("hits")).hasSize(1);
        assertThat(explanation.path("hits").get(0).path("params").has("balance")).isFalse();
        assertThat(explanation.path("hits").get(0).path("params").path("planned").asInt()).isEqualTo(3);

        // the groups hold person hits: the fields of the hit with the person id
        JsonNode groups = ViewerFilter.hits(json("{'fairNights':[" + FAIR.formatted("fairNights", "fairNights")
                + "],'compRestBalance':[" + BALANCE + "]}"));
        assertThat(groups.has("fairNights")).isFalse();
        assertThat(groups.path("compRestBalance").get(0).path("params").has("balance")).isFalse();
    }

    @Test
    void datasetWithoutDutyHistory() throws Exception {
        JsonNode d = ViewerFilter.dataset(json(
                "{'people':[{'id':'P1','dutyHistory':{'shifts':{'AN-T':4},'hours':{'12':4}}}],'history':[],'periods':[]}"));
        assertThat(d.path("people").get(0).path("dutyHistory").isMissingNode()
                || d.path("people").get(0).path("dutyHistory").isNull()).isTrue();
    }
}
