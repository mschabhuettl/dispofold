package app.dispofold.importclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import app.dispofold.model.Dataset;

/** Every dataset of the repository that an import takes, and the sample of the docs, fit docs/dataset.schema.json. */
class DatasetSchemaTest {

    private static final Path DOCS = Path.of("..", "docs");
    private static final Path FIXTURES = Path.of("..", "tests", "fixtures");
    private static final Path ACCEPT = FIXTURES.resolve("contract").resolve("accept");
    private static final Path REJECT = FIXTURES.resolve("contract").resolve("reject");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static Schema schema() throws IOException {
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
                .getSchema(MAPPER.readTree(DOCS.resolve("dataset.schema.json").toFile()));
    }

    private static List<Error> violations(JsonNode dataset) throws IOException {
        return schema().validate(dataset);
    }

    @TestFactory
    Stream<DynamicTest> everyAcceptedFileFits() throws IOException {
        List<Path> files;
        try (Stream<Path> s = Files.list(ACCEPT)) {
            files = s.filter(f -> f.toString().endsWith(".json")).sorted().toList();
        }
        assertThat(files).isNotEmpty();
        return files.stream().map(DatasetSchemaTest::fits);
    }

    /** The demo data of the program and the other output of tools/demodata, and whatever dataset is added later. */
    @TestFactory
    Stream<DynamicTest> everyOtherExampleDatasetFits() throws IOException {
        List<Path> files;
        try (Stream<Path> fixtures = Files.walk(FIXTURES); Stream<Path> docs = Files.walk(DOCS)) {
            files = Stream.concat(fixtures, docs).filter(f -> f.toString().endsWith(".json"))
                    .filter(f -> !f.startsWith(ACCEPT) && !f.startsWith(REJECT)).filter(DatasetSchemaTest::isDataset)
                    .sorted().toList();
        }
        assertThat(files).extracting(f -> f.getFileName().toString()).contains("demo-dataset-2027-01.synthetic.json");
        return files.stream().map(DatasetSchemaTest::fits);
    }

    @Test
    void theSampleOfTheDocsFits() throws IOException {
        Matcher m = Pattern.compile("```json\\n(.*?)```", Pattern.DOTALL)
                .matcher(Files.readString(DOCS.resolve("datenformat.md")));
        assertThat(m.find()).isTrue();
        assertThat(violations(MAPPER.readTree(m.group(1)))).isEmpty();
    }

    /** The conditions of the schema (if, contains, const) are evaluated, not only its types and required keys. */
    @Test
    void aVersionTooLowForTheContentDoesNotFit() throws IOException {
        ObjectNode resting = (ObjectNode) MAPPER.readTree(ACCEPT.resolve("minimal.synthetic.json").toFile());
        ((ObjectNode) resting.path("shifts").get(0)).put("resting", true);
        assertThat(violations(resting)).isNotEmpty();
        assertThat(violations(resting.put("version", 3))).isEmpty();

        ObjectNode nextDay = (ObjectNode) MAPPER.readTree(ACCEPT.resolve("next-day-demand.synthetic.json").toFile());
        assertThat(violations(nextDay.put("version", 3))).isNotEmpty();
    }

    private static DynamicTest fits(Path file) {
        return DynamicTest.dynamicTest(file.getFileName().toString(),
                () -> assertThat(violations(MAPPER.readTree(file.toFile()))).isEmpty());
    }

    private static boolean isDataset(Path file) {
        try {
            return Dataset.FORMAT.equals(MAPPER.readTree(file.toFile()).path("format").asText());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
