package app.dispofold.api;

import static app.dispofold.api.RestingShiftTest.cell;
import static app.dispofold.api.RestingShiftTest.close;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.response.Response;

/**
 * The files of a month with duties on a resting shift: those of a closed month are the same as if the shift did not
 * rest, those of an open month show the duties that stay. With the real solver.
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class RestingShiftExportTest {

    static final YearMonth MONTH = YearMonth.of(2073, 5);

    @Inject
    ObjectMapper mapper;

    @Inject
    DataSource dataSource;

    @BeforeEach
    void start() throws Exception {
        clean();
        String file = mapper.writeValueAsString(TestData.withVacationProtectingTheWholeDay(TestData.dataset(MONTH)));
        given().contentType(ContentType.JSON).body(file).post("/api/import/dataset").then().statusCode(200);
        cell(MONTH, "P0002", 5, "DR-N", true).statusCode(200);
        cell(MONTH, "P0002", 6, "DR-N", false).statusCode(200);
        cell(MONTH, "P0004", MONTH.lengthOfMonth(), "DR-N", true).statusCode(200);
        cell(MONTH, "P0006", 9, "DR-T", true).statusCode(200);
    }

    @AfterEach
    void clean() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String table : List.of("period", "plan", "history", "dataset")) {
                s.executeUpdate("delete from " + table);
            }
        }
    }

    // Helpers

    void rest(String id, boolean resting) throws Exception {
        JsonNode d = mapper.readTree(given().get("/api/dataset").asString());
        for (JsonNode s : d.path("shifts")) {
            if (s.path("id").asText().equals(id)) {
                given().contentType(ContentType.JSON).header("If-Match", d.path("revision").asText())
                        .body(((ObjectNode) s).put("resting", resting).toString()).put("/api/dataset/shifts/" + id)
                        .then().statusCode(200);
            }
        }
    }

    static void reopen() {
        given().post("/api/plans/" + MONTH + "/reopen").then().statusCode(200);
    }

    static Response export(String format) {
        return given().get("/api/plans/" + MONTH + "/export?format=" + format).then().statusCode(200).extract()
                .response();
    }

    static String text(String format) {
        return new String(export(format).asByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Every file of the month with its name. The workbook by its entries but the document properties, which carry the
     * time of writing; the plan JSON without the time of the plan's last write.
     */
    static Map<String, String> files() throws IOException {
        Map<String, String> all = new LinkedHashMap<>();
        for (String format : List.of("xlsx", "csv", "json")) {
            Response r = export(format);
            all.put(format + " name", r.header("Content-Disposition"));
            if (!format.equals("xlsx")) {
                all.put(format, new String(r.asByteArray(), StandardCharsets.UTF_8)
                        .replaceFirst("\"updated\" : \"[^\"]*\"", ""));
                continue;
            }
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(r.asByteArray()))) {
                for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                    if (!e.getName().startsWith("docProps/")) {
                        all.put("xlsx " + e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                    }
                }
            }
        }
        assertThat(all).containsKeys("xlsx xl/worksheets/sheet1.xml", "xlsx xl/worksheets/sheet2.xml",
                "xlsx xl/sharedStrings.xml", "xlsx xl/styles.xml");
        return all;
    }

    /** The people's rows of the sheet with the roster, each cell with its fill colour, by person. */
    static Map<String, List<String>> roster() throws IOException {
        Map<String, List<String>> rows = new LinkedHashMap<>();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(export("xlsx").asByteArray()))) {
            XSSFSheet sheet = wb.getSheetAt(0);
            for (int r = 2; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                List<String> cells = new ArrayList<>();
                for (Cell c : row) {
                    var fill = ((XSSFCellStyle) c.getCellStyle()).getFillForegroundXSSFColor();
                    cells.add((c.getCellType() == CellType.NUMERIC ? String.valueOf(c.getNumericCellValue())
                            : c.getStringCellValue()) + (fill == null ? "" : " " + fill.getARGBHex()));
                }
                rows.put(row.getCell(0).getStringCellValue(), cells);
            }
        }
        return rows;
    }

    /** The lines of the CSV file without the line that counts violations. */
    static List<String> csvLines() {
        return text("csv").lines().dropWhile(l -> !l.contains("personId;")).map(l -> l.replace("\uFEFF", "")).toList();
    }

    JsonNode assignments() throws IOException {
        return mapper.readTree(text("json")).path("assignments");
    }

    /** The duties on DR-N are in the workbook with code, colour and hours, in the CSV with times and hours, in the JSON. */
    void showsTheDuties() throws IOException {
        List<String> row = roster().get("P0002");
        assertThat(row.subList(6, 8)).containsExactly("R4 FF9BC2E6", "R4 FF9BC2E6");
        assertThat(row.getLast()).isEqualTo("24.0");
        assertThat(roster().get("P0004").get(1 + MONTH.lengthOfMonth())).isEqualTo("R4 FF9BC2E6");
        assertThat(csvLines()).contains(
                "P0002;Testperson2 Vorname2;" + MONTH.atDay(5) + ";R4;DR-N;19:00;07:00;12,00;false;true;",
                "P0002;Testperson2 Vorname2;" + MONTH.atDay(6) + ";R4;DR-N;19:00;07:00;12,00;false;false;");
        assertThat(assignments().findValuesAsText("shiftId")).filteredOn("DR-N"::equals).hasSize(3);
    }

    // Closed months

    @Test
    void theFilesOfAClosedMonthAreTheSameWhenItsShiftsRest() throws Exception {
        close(MONTH);
        showsTheDuties();
        Map<String, String> before = files();
        rest("DR-N", true);
        assertThat(files()).isEqualTo(before);
        rest("DR-T", true);
        assertThat(files()).isEqualTo(before);
        showsTheDuties();
        rest("DR-N", false);
        rest("DR-T", false);
        assertThat(files()).isEqualTo(before);
    }

    @Test
    void theFilesOfAMonthClosedWithARestingShiftAreThoseOfOneClosedWithout() throws Exception {
        close(MONTH);
        Map<String, String> before = files();
        start();
        rest("DR-N", true);
        close(MONTH);
        assertThat(files()).isEqualTo(before);
    }

    @Test
    void theDatasetFileOfAClosedMonthDiffersOnlyInTheMark() throws Exception {
        close(MONTH);
        for (String path : List.of("/api/dataset/export", "/api/data/anonymized?month=" + MONTH)) {
            JsonNode before = mapper.readTree(given().get(path).then().statusCode(200).extract().asString());
            rest("DR-N", true);
            JsonNode after = mapper.readTree(given().get(path).then().statusCode(200).extract().asString());
            assertThat(after).as(path).isNotEqualTo(before);
            ObjectNode dataset = (ObjectNode) (after.has("dataset") ? after.path("dataset") : after);
            assertThat(dataset.path("version").asInt()).isEqualTo(3);
            dataset.put("version", 2);
            assertThat(((ObjectNode) dataset.path("shifts").get(2)).remove("resting").asBoolean()).isTrue();
            assertThat(after).as(path).isEqualTo(before);
            rest("DR-N", false);
        }
    }

    // Open months

    @Test
    void theFilesOfAnOpenMonthShowTheDutiesThatStayOnARestingShift() throws Exception {
        Map<String, List<String>> roster = roster();
        List<String> csv = csvLines();
        JsonNode assignments = assignments();
        rest("DR-N", true);
        showsTheDuties();
        assertThat(roster()).isEqualTo(roster);
        assertThat(csvLines()).isEqualTo(csv);
        assertThat(assignments()).isEqualTo(assignments);
    }

    @Test
    void theFilesOfAReopenedMonthShowTheDutiesOfItsRestingShift() throws Exception {
        close(MONTH);
        reopen();
        Map<String, String> reopened = files();
        Map<String, List<String>> roster = roster();
        List<String> csv = csvLines();
        JsonNode assignments = assignments();
        close(MONTH);
        rest("DR-N", true);
        reopen();
        showsTheDuties();
        assertThat(roster()).isEqualTo(roster);
        assertThat(csvLines()).isEqualTo(csv);
        assertThat(assignments()).isEqualTo(assignments);
        rest("DR-N", false);
        assertThat(files()).isEqualTo(reopened);
    }
}
