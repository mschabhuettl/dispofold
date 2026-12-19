package app.dispofold.plugins.sp5;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.plugins.sp5.port.Sp5ExportTest;

/**
 * Groups without a rule of their own take that of the group above them, as the import does; an absence type names
 * the sickAbsences pattern that meets it.
 */
class Sp5CodesTest {

    @Test
    @SuppressWarnings("unchecked")
    void aGroupWithoutARuleTakesThatOfTheGroupAbove(@TempDir Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        // 3 under 1 (a rule), 4 under 3 (two levels), 5 under 6 under 5 (a loop, no rule), 7 under an unknown group
        Sp5ExportTest.groups(dir, new Object[] { 1L, "Team Annahme", "TA", 0L },
                new Object[] { 2L, "Verwaltung", "VW", 0L }, new Object[] { 3L, "Annahme Nord", "AN", 1L },
                new Object[] { 4L, "Annahme Nord Nacht", "ANN", 3L }, new Object[] { 5L, "Ring A", "RA", 6L },
                new Object[] { 6L, "Ring B", "RB", 5L }, new Object[] { 7L, "Lose", "LO", 99L });
        Object mapping = new ObjectMapper().readValue(Sp5ExportTest.MAPPING, Map.class);
        Map<String, Object> codes = Sp5Codes.codes(dir, mapping, new ArrayList<>());
        Map<String, Object> results = new java.util.LinkedHashMap<>();
        for (Object g : (List<Object>) codes.get("groups")) {
            Map<String, Object> group = (Map<String, Object>) g;
            results.put((String) group.get("name"), group.get("result"));
        }
        Map<String, Object> rule = (Map<String, Object>) results.get("Team Annahme");
        assertThat(rule.get("kind")).isEqualTo("rule");
        for (String name : List.of("Annahme Nord", "Annahme Nord Nacht")) {
            assertThat(results.get(name)).as(name).isEqualTo(Map.of("kind", "inherited", "from", "1", "fromName",
                    "Team Annahme", "result", rule));
        }
        for (String name : List.of("Ring A", "Ring B", "Lose")) {
            assertThat(results.get(name)).as(name).isEqualTo(Map.of("kind", "none"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void anAbsenceTypeNamesTheSickPatternThatMeetsIt(@TempDir Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        Map<String, Object> mapping = new ObjectMapper().readValue(Sp5ExportTest.MAPPING, Map.class);
        mapping.put("sickAbsences", List.of("K", "U*"));
        Map<String, Object> type = ((List<Map<String, Object>>) Sp5Codes.codes(dir, mapping, new ArrayList<>())
                .get("absenceTypes")).get(0);
        assertThat(type.get("code")).isEqualTo("U");
        assertThat(type.get("sick")).isEqualTo(1);
        mapping.put("ignoreAbsences", List.of("U"));
        type = ((List<Map<String, Object>>) Sp5Codes.codes(dir, mapping, new ArrayList<>()).get("absenceTypes")).get(0);
        assertThat(type).doesNotContainKey("sick"); // an ignored type is not imported, so not marked
    }

    /** The month the counts are measured at: the months up to it give the median. */
    static final YearMonth TODAY = YearMonth.of(2026, 12);

    /** Duties per month from the month {@code from} on, one count per month. */
    static Map<String, Integer> months(String from, int... duties) {
        Map<String, Integer> m = new TreeMap<>();
        for (int i = 0; i < duties.length; i++) {
            m.put(YearMonth.parse(from).plusMonths(i).toString(), duties[i]);
        }
        return m;
    }

    static Object nextOpen(Map<String, Integer> months) {
        return Sp5Codes.monthsOf(months, TODAY).get("nextOpen");
    }

    @Test
    void theNextOpenMonthFollowsTheLastMonthWithAtLeastHalfTheMedianOfTheLastTwelveMonthsWithDuties() {
        // no duties; three months, the turn of the year
        assertThat(nextOpen(new TreeMap<>())).isNull();
        assertThat(nextOpen(months("2026-10", 790, 800, 812))).isEqualTo("2027-01");
        // planned through December, January begun with 100 or 400 of about 812: January is open, and partly planned
        Map<String, Integer> begun = months("2026-01", 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 100);
        assertThat(nextOpen(begun)).isEqualTo("2027-01");
        assertThat(Sp5Codes.monthsOf(begun, TODAY).get("planned")).asInstanceOf(InstanceOfAssertFactories.LIST).hasSize(12)
                .doesNotContain("2027-01");
        begun.put("2027-01", 400);
        assertThat(nextOpen(begun)).isEqualTo("2027-01");
        // a site that was larger once (3000 a month in 2021, 250 now): the last twelve months with duties count
        Map<String, Integer> larger = months("2021-01", 3000, 3000, 3000, 3000, 3000, 3000, 3000, 3000, 3000, 3000,
                3000, 3000);
        larger.putAll(months("2026-01", 250, 250, 250, 250, 250, 250, 250, 250, 250, 250, 250, 250));
        assertThat(nextOpen(larger)).isEqualTo("2027-01");
        // three duties under a mistyped year: no plan
        Map<String, Integer> typo = months("2026-01", 20, 20, 20, 20, 20, 20, 20, 20, 20, 20, 20, 20);
        typo.put("2206-01", 3);
        assertThat(nextOpen(typo)).isEqualTo("2027-01");
        // a small site: 9, 9 and 8 duties, one entered ahead
        Map<String, Integer> small = months("2026-10", 9, 9, 8);
        small.put("2027-02", 1);
        assertThat(nextOpen(small)).isEqualTo("2027-01");
        // a gap of a month: the month after the last planned one
        assertThat(nextOpen(months("2026-09", 800, 0, 800, 800))).isEqualTo("2027-01");
        assertThat(Sp5Codes.monthsOf(begun, TODAY).get("median")).isEqualTo(812L);
        // a few duties entered ahead in each of the next twelve months: measured by the months up to today, no plan
        Map<String, Integer> ahead = months("2026-01", 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 812);
        ahead.putAll(months("2027-01", 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30));
        assertThat(nextOpen(ahead)).isEqualTo("2027-01");
        assertThat(Sp5Codes.monthsOf(ahead, TODAY).get("median")).isEqualTo(812L);
        // only months after today: they are measured by themselves
        assertThat(nextOpen(months("2027-02", 50, 50, 50))).isEqualTo("2027-05");
    }

    @Test
    void withoutThreeMonthsWithDutiesNoMonthIsPlannedAndTheMedianFromLaterMonthsIsSaid() {
        // one or two months with duties give no median: no month is called planned, the list shows only the counts
        for (Map<String, Integer> few : List.of(months("2026-12", 3), months("2026-11", 800, 812),
                months("2027-02", 50, 50))) {
            Map<String, Object> folder = Sp5Codes.monthsOf(few, TODAY);
            assertThat(folder.get("median")).isEqualTo(0L);
            assertThat(folder.get("planned")).asInstanceOf(InstanceOfAssertFactories.LIST).isEmpty();
            assertThat(folder.get("nextOpen")).isNull();
            assertThat(Sp5Runs.previousMonth(folder, YearMonth.of(2027, 3))).isNull();
        }
        // three months up to today: measured by them; only later months: said so (no "up to today" in the list)
        assertThat(Sp5Codes.monthsOf(months("2026-10", 790, 800, 812), TODAY).get("ahead")).isEqualTo(false);
        Map<String, Object> later = Sp5Codes.monthsOf(months("2027-02", 50, 50, 50), TODAY);
        assertThat(later.get("ahead")).isEqualTo(true);
        assertThat(later.get("median")).isEqualTo(50L);
        // fewer than three up to today but more with the later ones: measured by all of them, the later ones too
        for (Map<String, Integer> some : List.of(months("2026-11", 800, 812, 800, 790), months("2026-12", 812, 800, 790, 805))) {
            Map<String, Object> folder = Sp5Codes.monthsOf(some, TODAY);
            assertThat(folder.get("ahead")).isEqualTo(true);
            assertThat((Long) folder.get("median")).isBetween(790L, 812L);
            assertThat(folder.get("planned")).asInstanceOf(InstanceOfAssertFactories.LIST).containsAll(some.keySet());
            // so the month before a first planning month after them is named again in the result
            assertThat(Sp5Runs.previousMonth(folder, YearMonth.parse((String) folder.get("nextOpen")).plusMonths(1)))
                    .containsEntry("month", folder.get("nextOpen")).containsEntry("duties", 0);
        }
    }

    @Test
    void aDamagedDutyTableGivesNoMonthsAndTheCodesDoNotReadIt(@TempDir Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        try (var files = Files.list(dir)) {
            Path duties = files.filter(f -> f.getFileName().toString().equalsIgnoreCase("5MASHI.dbf")).findFirst()
                    .orElseThrow();
            Files.write(duties, new byte[] { 3, 1, 2 });
        }
        Map<String, Object> months = Sp5Codes.monthsOf(dir);
        assertThat((Map<?, ?>) months.get("months")).isEmpty();
        assertThat(months.get("nextOpen")).isNull();
        Object mapping = new ObjectMapper().readValue(Sp5ExportTest.MAPPING, Map.class);
        assertThat(Sp5Codes.codes(dir, mapping, new ArrayList<>())).doesNotContainKeys("months", "nextOpen");
    }

    @Test
    void theMonthBeforeTheFirstPlanningMonthIsNamedWhenItIsNotPlannedInTheFolderButAnEarlierOneIs() {
        Map<String, Object> folder = Sp5Codes.monthsOf(
                months("2026-01", 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 812, 100), TODAY);
        // January 2027 begun with 100 of about 812: February names it, with December as the last planned month
        assertThat(Sp5Runs.previousMonth(folder, YearMonth.of(2027, 2))).isEqualTo(Map.of("month", "2027-01",
                "duties", 100, "median", 812L, "suggested", "2027-01"));
        // March: February has no duties at all
        assertThat(Sp5Runs.previousMonth(folder, YearMonth.of(2027, 3))).isEqualTo(Map.of("month", "2027-02",
                "duties", 0, "median", 812L, "suggested", "2027-01"));
        // January: December is planned; a month before all planned ones and an empty folder: nothing to say
        assertThat(Sp5Runs.previousMonth(folder, YearMonth.of(2027, 1))).isNull();
        assertThat(Sp5Runs.previousMonth(folder, YearMonth.of(2025, 6))).isNull();
        assertThat(Sp5Runs.previousMonth(Sp5Codes.monthsOf(new TreeMap<>(), TODAY), YearMonth.of(2027, 1))).isNull();
    }
}
