package app.dispofold.backup;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.HistoryEntry;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;

/**
 * The prepared full backup for a demonstration (docs/rundgang.md): the demo data with October, November and December
 * 2026 planned and closed in this order and January 2027 open, so that the hours account runs over closed months of
 * one half-year. Made here with the real solver, restored over an empty database and checked;
 * {@code -Ddemo.backup.out=<file>} also writes it (scripts/demo/make-demo-backup.sh).
 */
@QuarkusTest
@TestSecurity(user = "planer", roles = "planner")
class DemoBackupTest {

    /** The password of the prepared backup: invented data only, so docs/rundgang.md names it. */
    static final String PASSWORD = "Demodaten zum Zeigen";
    /** In the order they are closed; the account before the first one is the imported one of September. */
    static final List<String> CLOSED = List.of("2026-10", "2026-11", "2026-12");
    static final String LAST = CLOSED.getLast();
    static final String OPEN = "2027-01";
    /** The same seed, data and number of moves give the same plan on any machine; about half a minute a month. */
    static final long MOVES = 100_000;
    /**
     * Duties a day on top of the demand of the demo data, by shift, about 130 hours. The demo data leave a third of the
     * working time of October to December unplanned (21 working days a month, January has 19), so the accounts would
     * lose about 40 hours a month; with enough demand for all of it January would have gaps. The rest is
     * {@link #addLeave}. No nights: those of 30 September reach into the first morning and are given.
     */
    static final Map<String, Integer> MORE_DUTIES = Map.of("AN-F", 2, "AN-T", 3, "AN-S", 1, "DR-T", 2, "DR-M", 1,
            "DR-A", 1, "TV-F", 2, "TV-S", 2);
    /** The weeks from the first Monday of the closed months over which their additional leave is spread. */
    static final int LEAVE_WEEKS = 12;

    @Inject
    DataSource dataSource;

    @Inject
    ObjectMapper mapper;

    @Inject
    Store store;

    @Inject
    RestoreSchema schema;

    @ConfigProperty(name = "dispofold.backup.auto-dir")
    Optional<Path> autoDir;

    byte[] initial;

    @BeforeEach
    void startWithoutData() throws Exception {
        initial = backup("the data of other tests");
        RestoreTest.restore(emptyBackup(), PASSWORD).then().statusCode(200);
    }

    @AfterEach
    void leaveAsFound() throws Exception {
        await().atMost(Duration.ofMinutes(1)).until(() -> CLOSED.stream().noneMatch(DemoBackupTest::solving));
        RestoreTest.restore(initial, "the data of other tests").then().statusCode(200);
        // every restore keeps the data it replaces; these are the test's own
        try (Stream<Path> s = Files.list(autoDir.orElseThrow())) {
            for (Path f : s.toList()) {
                Files.delete(f);
            }
        }
    }

    @Test
    void theDemoBackupCarriesTheHoursAccountOverTheClosedMonths() throws Exception {
        JsonNode demo = withClosedMonths();
        given().contentType(ContentType.JSON).body(demo.toString()).post("/api/import/dataset").then().statusCode(200);
        for (String month : CLOSED) {
            given().contentType(ContentType.JSON).body(Map.of("seed", 1, "moveLimit", MOVES))
                    .post("/api/plans/" + month + "/solve").then().statusCode(202);
            await().atMost(Duration.ofMinutes(10)).pollInterval(Duration.ofSeconds(1)).until(() -> !solving(month));
            given().get("/api/plans/" + month + "/analysis").then().statusCode(200).body("hardViolations", is(0))
                    .body("gaps", empty());
            given().post("/api/plans/" + month + "/finalize").then().statusCode(200);
        }
        byte[] file = backup(PASSWORD);

        RestoreTest.restore(emptyBackup(), PASSWORD).then().statusCode(200);
        given().get("/api/months").then().statusCode(200).body("", empty());
        RestoreTest.restore(file, PASSWORD).then().statusCode(200);

        for (String month : CLOSED) {
            given().get("/api/plans/" + month).then().statusCode(200).body("plan.status", equalTo("CLOSED"))
                    .body("plan.assignments", not(empty())).body("stale", is(false));
        }
        given().get("/api/plans/" + OPEN).then().statusCode(200).body("plan.status", equalTo("EMPTY"));

        // each closed month starts with the account the one before ended with, the first one with the imported one
        Map<String, Double> before = new HashMap<>();
        demo.path("people").forEach(p -> before.put(p.path("id").asText(), p.path("hoursAccount").asDouble()));
        String imported = YearMonth.parse(CLOSED.getFirst()).minusMonths(1).toString();
        demo.path("history").forEach(h -> {
            if (imported.equals(h.path("month").asText())) {
                before.put(h.path("personId").asText(), h.path("hoursAccountAfter").asDouble());
            }
        });
        for (String month : CLOSED) {
            Map<String, Double> after = accountsAfter(month);
            assertThat(after).hasSize(150);
            assertThat(after).as("%s changes the accounts", month).isNotEqualTo(before);
            for (JsonNode p : people(month)) {
                String id = p.path("personId").asText();
                assertThat(p.path("accountBefore").asDouble()).as("%s before %s", id, month).isEqualTo(before.get(id));
                // docs/regeln.md: before + planned + credited - target - charged, each rounded to a tenth here
                assertThat(after.get(id)).as("%s after %s", id, month)
                        .isCloseTo(before.get(id) + p.path("plannedHours").asDouble() + p.path("creditedHours").asDouble()
                                - p.path("targetHours").asDouble() - p.path("chargedHours").asDouble(), within(0.3));
            }
            // the working time and the demand fit together, or the accounts run away month by month
            assertThat(after.values().stream().mapToDouble(Double::doubleValue).average().orElseThrow())
                    .as("average account after %s", month).isCloseTo(0, within(10.0));
            assertThat(after.values().stream().filter(a -> Math.abs(a) > 30)).as("accounts far from 0 after %s", month)
                    .hasSizeLessThanOrEqualTo(15);
            before.clear();
            before.putAll(after);
        }
        // January begins the next half-year: the account of December is settled and the month starts at 0
        for (JsonNode p : people(OPEN)) {
            String id = p.path("personId").asText();
            assertThat(p.path("periodBalance").asDouble()).as("%s settled", id).isEqualTo(before.get(id));
            assertThat(p.path("accountBefore").asDouble()).as("%s before January", id).isZero();
        }

        String out = System.getProperty("demo.backup.out");
        if (out != null) {
            Files.write(Path.of(out), file);
        }
        // the months open again from the last one, as the demonstration shows it
        given().post("/api/plans/" + CLOSED.get(CLOSED.size() - 2) + "/reopen").then().statusCode(409)
                .body("code", equalTo("plan.nextClosed"));
        given().post("/api/plans/" + LAST + "/reopen").then().statusCode(200).body("plan.status", not("CLOSED"));
        assertThat(accountsAfter(LAST)).isEmpty();
        assertThat(accountsAfter(CLOSED.get(CLOSED.size() - 2))).hasSize(150);
    }

    /** The accounts a closed month wrote into the history. */
    private Map<String, Double> accountsAfter(String month) {
        Map<String, Double> accounts = new HashMap<>();
        store.history().stream().filter(e -> month.equals(e.month())).forEach(e -> {
            assertThat(e.source()).isEqualTo(HistoryEntry.PLAN);
            accounts.put(e.personId(), e.hoursAccountAfter());
        });
        return accounts;
    }

    private JsonNode people(String month) throws Exception {
        JsonNode people = mapper.readTree(given().get("/api/plans/" + month + "/analysis").then().statusCode(200)
                .extract().asString()).path("people");
        assertThat(people).hasSize(150);
        return people;
    }

    /**
     * The built-in demo data with inputs for the closed months: each has those of the month after it mirrored at the
     * end of the month, so that neighbouring months do not look alike and leave goes on over the end of the month. The
     * imported figures of these months are left out: they would win over those of the closed plans. More staffing and
     * leave than in the demo data, so that the working time and the demand of the closed months fit together.
     */
    private JsonNode withClosedMonths() throws Exception {
        ObjectNode demo;
        try (InputStream in = getClass().getResourceAsStream("/demo/demo-dataset-2027-01.synthetic.json")) {
            demo = (ObjectNode) mapper.readTree(in);
        }
        ArrayNode history = mapper.createArrayNode();
        demo.path("history").forEach(h -> {
            if (!CLOSED.contains(h.path("month").asText())) {
                history.add(h);
            }
        });
        demo.set("history", history);
        Map<String, String> entry = new HashMap<>();
        demo.path("people").forEach(p -> entry.put(p.path("id").asText(), p.path("entryDate").asText("")));
        ArrayNode periods = (ArrayNode) demo.path("periods");
        assertThat(periods.path(0).path("month").asText()).isEqualTo(OPEN);
        for (String closed : CLOSED.reversed()) {
            YearMonth month = YearMonth.parse(closed);
            JsonNode next = periods.path(0);
            assertThat(next.path("month").asText()).isEqualTo(month.plusMonths(1).toString());
            // the 1st of the next month becomes the last day of this one; its 31st is before a month of 30 days
            UnaryOperator<LocalDate> mirrored = d -> month.atEndOfMonth().minusDays(d.getDayOfMonth() - 1);
            Predicate<LocalDate> inMonth = d -> YearMonth.from(d).equals(month);
            ObjectNode period = mapper.createObjectNode().put("month", closed);
            period.set("absences", moved(next.path("absences"), mirrored, inMonth, entry));
            period.set("wishes", moved(next.path("wishes"), mirrored, inMonth, entry));
            period.putArray("fixed");
            period.set("previousDuties",
                    moved(next.path("previousDuties"), d -> d.minusDays(month.lengthOfMonth()), d -> true, entry));
            periods.insert(0, period);
        }
        for (JsonNode shift : demo.path("shifts")) {
            for (JsonNode rule : demo.path("demand")) {
                // the windows that begin during the shift; none of these shifts goes past midnight. DR-M has no window
                // of its own times at the weekend: there it raises the one from 13:00 to 19:00
                if (rule.path("areaId").equals(shift.path("areaId"))
                        && rule.path("from").asText().compareTo(shift.path("start").asText()) >= 0
                        && rule.path("from").asText().compareTo(shift.path("end").asText()) < 0) {
                    ((ObjectNode) rule).put("min", rule.path("min").asInt()
                            + MORE_DUTIES.getOrDefault(shift.path("id").asText(), 0));
                }
            }
        }
        addLeave(periods, demo.path("people"), entry);
        return demo;
    }

    /**
     * One week of leave more for each person in the closed months, in turn from the first Monday on. Not for the five
     * people of the area TS: with one more of them away its post has gaps.
     */
    private static void addLeave(ArrayNode periods, JsonNode people, Map<String, String> entry) {
        LocalDate first = YearMonth.parse(CLOSED.getFirst()).atDay(1)
                .with(TemporalAdjusters.firstInMonth(DayOfWeek.MONDAY));
        int turn = 0;
        for (JsonNode person : people) {
            if (person.path("areaIds").valueStream().anyMatch(a -> "TS".equals(a.asText()))) {
                continue;
            }
            String id = person.path("id").asText();
            LocalDate monday = first.plusWeeks(turn++ % LEAVE_WEEKS);
            for (LocalDate day = monday; day.isBefore(monday.plusWeeks(1)); day = day.plusDays(1)) {
                String date = day.toString();
                JsonNode period = periods.path(CLOSED.indexOf(YearMonth.from(day).toString()));
                Predicate<JsonNode> same = e -> id.equals(e.path("personId").asText())
                        && date.equals(e.path("date").asText());
                ArrayNode absences = (ArrayNode) period.path("absences");
                if (date.compareTo(entry.get(id)) >= 0 && absences.valueStream().noneMatch(same)) {
                    absences.addObject().put("personId", id).put("date", date).put("typeCode", "U");
                    ((ArrayNode) period.path("wishes")).removeIf(same);
                }
            }
        }
    }

    /** The entries on their new days, without those on other days than wanted or before the person joined. */
    private ArrayNode moved(JsonNode entries, UnaryOperator<LocalDate> day, Predicate<LocalDate> wanted,
            Map<String, String> entry) {
        ArrayNode result = mapper.createArrayNode();
        for (JsonNode e : entries) {
            LocalDate date = day.apply(LocalDate.parse(e.path("date").asText()));
            if (wanted.test(date) && date.toString().compareTo(entry.get(e.path("personId").asText())) >= 0) {
                result.add(((ObjectNode) e.deepCopy()).put("date", date.toString()));
            }
        }
        return result;
    }

    private static boolean solving(String month) {
        return given().get("/api/plans/" + month).then().extract().<Boolean> path("solving");
    }

    private static byte[] backup(String password) {
        return given().contentType(ContentType.JSON).body(Map.of("password", password)).post("/api/backup").then()
                .statusCode(200).extract().asByteArray();
    }

    /** A backup of no data, see {@link RestoreTest#emptyBackup()}. */
    private byte[] emptyBackup() throws Exception {
        try (Connection c = dataSource.getConnection()) {
            var tables = TestContent.tables(c, c.getSchema());
            return TestContent.file(PASSWORD, schema.programVersion(), tables, TestContent.empty(tables));
        }
    }
}
