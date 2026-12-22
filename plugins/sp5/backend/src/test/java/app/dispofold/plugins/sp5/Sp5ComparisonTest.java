package app.dispofold.plugins.sp5;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import app.dispofold.model.Dataset;
import app.dispofold.model.Person;

class Sp5ComparisonTest {

    @Test
    void theUsualLengthsSetInDispofoldAreNoDifferenceSinceEveryImportKeepsThem() {
        Person run = new Person("P1", "A", "B", "AB", 40, List.of("AN"), 0, 0, List.of(), null, null, null, null);
        Dataset old = dataset(run.withUsualLengths(List.of(12)));
        Map<?, ?> people = (Map<?, ?>) Sp5Comparison.compare(new ObjectMapper().registerModule(new JavaTimeModule()),
                "import", false, old, dataset(run), List.of()).get("people");
        assertThat((List<?>) people.get("changed")).isEmpty();
        // another field still counts
        people = (Map<?, ?>) Sp5Comparison.compare(new ObjectMapper().registerModule(new JavaTimeModule()), "import",
                false, old, dataset(new Person("P1", "A", "B", "AB", 30, List.of("AN"), 0, 0, List.of(), null, null,
                        null, null)), List.of()).get("people");
        assertThat((List<?>) people.get("changed")).hasSize(1);
    }

    @Test
    void theOrderOfAnAreaSetInDispofoldIsNoDifferenceSinceEveryImportKeepsIt() {
        Person run = new Person("P1", "A", "B", "AB", 40, List.of("AN"), 0, 0, List.of(), null, null, null, null);
        Map<?, ?> people = (Map<?, ?>) Sp5Comparison.compare(new ObjectMapper().registerModule(new JavaTimeModule()),
                "import", false, dataset(run.withAreaPriority(Map.of("AN", 2))), dataset(run), List.of()).get("people");
        assertThat((List<?>) people.get("changed")).isEmpty();
    }

    private static Dataset dataset(Person p) {
        return new Dataset("dispofold-dataset", 2, "test", List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(p), List.of(), List.of(), List.of());
    }
}
