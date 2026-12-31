package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Dataset;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * A dataset without a resting shift is stored and exported byte for byte as version 0.79.0 did, and its months keep
 * their fingerprint, so that no plan becomes stale. The file with the expected sums was written by this test on
 * v0.79.0 (system property golden.write = the file); they are not computed by the code under test.
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class UnchangedFilesTest {

    static final Path EXPECTED = Path.of("src", "test", "resources", "dataset-sums-0.79.0.txt");
    static final Path FIXTURES = Path.of("..", "tests", "fixtures");

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @Inject
    Store store;

    @Inject
    PlanService plans;

    @Test
    void aDatasetWithoutARestingShiftIsWrittenAsIn0790() throws Exception {
        List<Path> files = new ArrayList<>();
        for (Path dir : List.of(FIXTURES.resolve("synthetic"), FIXTURES.resolve("contract").resolve("accept"))) {
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(f -> f.toString().endsWith(".synthetic.json")).sorted().forEach(files::add);
            }
        }
        List<String> sums = new ArrayList<>();
        for (Path file : files) {
            // the files of version 0.79.0; a later file with a resting shift is none of them
            if (mapper.readTree(file.toFile()).path("version").asInt() != Dataset.VERSION) {
                continue;
            }
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                for (String table : List.of("period", "plan", "history", "dataset", "rules")) {
                    s.executeUpdate("delete from " + table);
                }
            }
            given().contentType(ContentType.JSON).body(Files.readString(file)).post("/api/import/dataset").then()
                    .statusCode(200);
            byte[] export = given().get("/api/dataset/export").then().statusCode(200).extract().asByteArray();
            sums.add(file.getFileName() + " export " + sum(export));
            sums.add(file.getFileName() + " stored " + sum(stored()));
            for (var month : store.periodMonths()) {
                sums.add(file.getFileName() + " " + month + " " + plans.inputHash(month));
            }
        }
        assertThat(sums).hasSizeGreaterThan(24);
        String write = System.getProperty("golden.write");
        if (write != null) {
            Files.write(Path.of(write), sums);
        }
        assertThat(sums).isEqualTo(Files.readAllLines(EXPECTED));
    }

    private byte[] stored() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("select doc, baseline from dataset where id = 1")) {
            rs.next();
            return (rs.getString(1) + rs.getString(2)).getBytes(StandardCharsets.UTF_8);
        }
    }

    private static String sum(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
