package app.dispofold.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

class PersonVolunteerTest {

    final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    static Person person() {
        return new Person("P1", "A", "B", "AB", 40, List.of("AN"), 0, 0, null, null, null, null, null);
    }

    @Test
    void aPersonIsNoVolunteerUnlessSetAndOnlyThenTheFlagIsWritten() throws Exception {
        assertThat(person().volunteer()).isFalse();
        assertThat(mapper.valueToTree(person()).has("volunteer")).isFalse();
        JsonNode written = mapper.valueToTree(person().withVolunteer(true));
        assertThat(written.path("volunteer").asBoolean()).isTrue();
        // a file from before the flag, and one with it
        assertThat(mapper.treeToValue(mapper.valueToTree(person()), Person.class).volunteer()).isFalse();
        assertThat(mapper.treeToValue(written, Person.class).volunteer()).isTrue();
    }

    @Test
    void everyOtherChangeOfAPersonKeepsTheFlag() {
        Person v = person().withVolunteer(true);
        assertThat(v.withExcludedFrom(null).volunteer()).isTrue();
        assertThat(v.withAreaSources(Map.of()).volunteer()).isTrue();
        assertThat(v.withAreaStates(Map.of()).volunteer()).isTrue();
        assertThat(v.withDutyHistory(null).volunteer()).isTrue();
        assertThat(v.withUsualLengths(List.of(8)).volunteer()).isTrue();
        assertThat(v.withAreaPriority(Map.of("AN", 1)).volunteer()).isTrue();
        assertThat(v.withVolunteer(false).volunteer()).isFalse();
    }
}
