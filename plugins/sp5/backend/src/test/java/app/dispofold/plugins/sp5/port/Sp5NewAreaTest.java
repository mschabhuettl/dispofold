package app.dispofold.plugins.sp5.port;

import static app.dispofold.plugins.sp5.port.TestTables.c;
import static app.dispofold.plugins.sp5.port.TestTables.d;
import static app.dispofold.plugins.sp5.port.TestTables.f;
import static app.dispofold.plugins.sp5.port.TestTables.n;
import static app.dispofold.plugins.sp5.port.TestTables.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An area started within the history: on a synthetic folder with 12 months of history, Annahme is staffed in all of
 * them, Disposition only from the 9th month on (September), on workdays. The whole history gives Disposition no
 * minimum (its median is 0), the last 3 months do.
 */
public class Sp5NewAreaTest {

    public static final String MAPPING = """
            {"areas": [{"id": "AN", "name": "Annahme", "color": "#B45309"},
                       {"id": "DR", "name": "Disposition", "color": "#1D4ED8"}],
             "shifts": [{"match": "A1", "areaId": "AN"}, {"match": "N1", "areaId": "AN"},
                        {"match": "D1", "areaId": "DR"}],
             "groups": [{"match": "Team Annahme", "areaIds": ["AN"]}, {"match": "Team Dispo", "areaIds": ["DR"]}]}""";

    /**
     * The folder: A1 07:00-19:00 and N1 19:00-07:00 every day of 2026, D1 08:00-16:00 twice on workdays from
     * September (not on the holiday).
     */
    public static void folder(Path dir) throws Exception {
        List<TestTables.Field> shift = new ArrayList<>(List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24),
                n("HIDE", 1), n("COLORBK", 11)));
        for (int i = 0; i < 8; i++) {
            shift.add(c("STARTEND" + i, 36));
        }
        String[][] shifts = { { "A1", "07:00-19:00" }, { "N1", "19:00-07:00" }, { "D1", "08:00-16:00" } };
        Object[][] rows = new Object[shifts.length][];
        for (int s = 0; s < shifts.length; s++) {
            List<Object> r = new ArrayList<>(List.of((long) s + 1, "Dienst " + shifts[s][0], shifts[s][0], 0L, 0L));
            for (int i = 0; i < 8; i++) {
                r.add(Sp5ExportTest.ascii(shifts[s][1]));
            }
            rows[s] = r.toArray();
        }
        TestTables.write(dir, "5SHIFT", shift, rows);
        TestTables.write(dir, "5GROUP", List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24), n("SUPERID", 11)),
                row(1L, "Team Annahme", "TA", 0L), row(2L, "Team Dispo", "TD", 0L));
        TestTables.write(dir, "5GRASG", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("GROUPID", 11)),
                row(1L, 1L, 1L), row(2L, 2L, 1L), row(3L, 3L, 2L), row(4L, 4L, 2L));
        Object[][] people = new Object[4][];
        String[] names = { "Anna", "Ben", "Cora", "Dora" };
        for (int p = 0; p < 4; p++) {
            people[p] = row((long) p + 1, "Muster", names[p], names[p].substring(0, 2).toUpperCase(), 0L,
                    Sp5ExportTest.ascii("1 1 1 1 1 0 0 0"), 1L, "8.00", "40.00", "0.00", "0.00", "2015-01-01", null);
        }
        TestTables.write(dir, "5EMPL", List.of(n("ID", 11), c("NAME", 40), c("FIRSTNAME", 40), c("SHORTNAME", 24),
                n("HIDE", 1), c("WORKDAYS", 16), n("CALCBASE", 11), f("HRSDAY", 10, 2), f("HRSWEEK", 10, 2),
                f("HRSMONTH", 10, 2), f("HRSTOTAL", 10, 2), d("EMPSTART"), d("EMPEND")), people);
        List<Object[]> duties = new ArrayList<>();
        long id = 1;
        for (LocalDate day = LocalDate.of(2026, 1, 1); day.getYear() == 2026; day = day.plusDays(1)) {
            duties.add(row(id++, 1L, 1L, day.toString(), 0L));
            duties.add(row(id++, 2L, 2L, day.toString(), 0L));
            if (day.getMonthValue() >= 9 && day.getDayOfWeek().compareTo(DayOfWeek.FRIDAY) <= 0
                    && !day.toString().equals("2026-12-25")) {
                duties.add(row(id++, 3L, 3L, day.toString(), 0L));
                duties.add(row(id++, 4L, 3L, day.toString(), 0L));
            }
        }
        TestTables.write(dir, "5MASHI", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("SHIFTID", 11), d("DATE"),
                n("TYPE", 11)), duties.toArray(new Object[0][]));
        TestTables.write(dir, "5LEAVT", List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24), n("CHARGETYP", 11),
                n("DEDUCTACT", 1), n("DEDUCTOVT", 1), n("COLORBK", 11)), row(1L, "Urlaub", "U", 1L, 0L, 0L, 0L));
        TestTables.write(dir, "5ABSEN", List.of(n("ID", 11), n("EMPLOYEEID", 11), d("DATE"), n("LEAVETYPID", 11),
                n("INTERVAL", 11)), row(1L, 1L, "2027-01-10", 1L, 0L));
        TestTables.write(dir, "5HOLID", List.of(n("ID", 11), d("DATE"), c("NAME", 40), n("INTERVAL", 11)),
                row(1L, "2026-12-25", "Christtag", 0L), row(2L, "2027-01-01", "Neujahr", 0L));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> mapping() throws Exception {
        return (Map<String, Object>) PyJson.load(MAPPING);
    }

    static Sp5Export.Request request(Path dir, int historyMonths, Map<String, Object> corrections, String demandMax,
            int newAreaMonths, boolean newAreaDemand) throws Exception {
        return request(dir, "2027-01", historyMonths, corrections, demandMax, newAreaMonths, newAreaDemand);
    }

    static Sp5Export.Request request(Path dir, String month, int historyMonths, Map<String, Object> corrections,
            String demandMax, int newAreaMonths, boolean newAreaDemand) throws Exception {
        return new Sp5Export.Request(dir, month, null, historyMonths, null, null, "history", 10, 3, 3, mapping(),
                corrections, false, "groups", 3, demandMax, false, false, newAreaMonths, newAreaDemand);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> demand(Sp5Export.Result r, String area) {
        return ((List<Map<String, Object>>) r.dataset().get("demand")).stream()
                .filter(x -> area.equals(x.get("areaId"))).toList();
    }

    static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Test
    void theReportNamesTheNewAreaAndTheFilesStayAsWithoutTheCheck(@TempDir Path dir) throws Exception {
        folder(dir);
        Sp5Export.Result plain = Sp5Export.run(request(dir, 12, null, Sp5Export.DEMAND_MAX_P90, 0, false));
        Sp5Export.Result checked = Sp5Export.run(request(dir, 12, null, Sp5Export.DEMAND_MAX_P90, 3, false));
        // the whole history gives Disposition a rule for workdays, but no minimum: nobody would be planned there
        assertThat(demand(plain, "DR")).filteredOn(x -> ((List<?>) x.get("days")).contains("MON")).singleElement()
                .satisfies(x -> assertThat(x).containsEntry("min", 0L).containsEntry("max", 2L));
        assertThat(demand(plain, "DR")).allSatisfy(x -> assertThat(x.get("min")).isEqualTo(0L));
        assertThat(plain.newAreas()).isEmpty();
        assertThat(checked.newAreas()).containsExactly(new Sp5Export.NewArea("DR",
                List.of("MON", "TUE", "WED", "THU", "FRI"), 3, false));
        // named only: dataset, report and warnings as without the check (as sp5_export.py writes them)
        assertThat(text(Sp5Export.datasetBytes(checked))).isEqualTo(text(Sp5Export.datasetBytes(plain)));
        assertThat(text(Sp5Export.reportBytes(checked))).isEqualTo(text(Sp5Export.reportBytes(plain)));
        assertThat(checked.warnings()).isEqualTo(plain.warnings());
        // no new area when the last months are the whole history, or none are asked for
        assertThat(Sp5Export.run(request(dir, 3, null, Sp5Export.DEMAND_MAX_P90, 3, false)).newAreas()).isEmpty();
        assertThat(Sp5Export.run(request(dir, 2, null, Sp5Export.DEMAND_MAX_P90, 3, true)).newAreas()).isEmpty();
        assertThatThrownBy(() -> Sp5Export.run(request(dir, 12, null, Sp5Export.DEMAND_MAX_P90, -1, false)))
                .hasMessage("Neue Bereiche: Monate müssen 0 oder mehr sein");
    }

    @Test
    @SuppressWarnings("unchecked")
    void withTheOptionTheNewAreaTakesTheDemandOfTheLastMonths(@TempDir Path dir) throws Exception {
        folder(dir);
        Sp5Export.Result plain = Sp5Export.run(request(dir, 12, null, Sp5Export.DEMAND_MAX_P90, 0, false));
        Sp5Export.Result taken = Sp5Export.run(request(dir, 12, null, Sp5Export.DEMAND_MAX_P90, 3, true));
        Sp5Export.Result recent = Sp5Export.run(request(dir, 3, null, Sp5Export.DEMAND_MAX_P90, 0, false));
        assertThat(taken.newAreas()).extracting(Sp5Export.NewArea::areaId, Sp5Export.NewArea::taken)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("DR", true));
        // Disposition: the demand of a run over the last 3 months (two on workdays); Annahme: that of the whole history
        assertThat(demand(taken, "DR")).isEqualTo(demand(recent, "DR")).isNotEqualTo(demand(plain, "DR"))
                .anySatisfy(x -> assertThat(x.get("min")).isEqualTo(2L));
        assertThat(demand(taken, "AN")).isEqualTo(demand(plain, "AN"));
        assertThat((List<Object>) taken.dataset().get("demand")).hasSize(demand(plain, "AN").size()
                + demand(recent, "DR").size());
        // the rest of the dataset, the report and the warnings stay those of the whole history
        Map<String, Object> rest = new LinkedHashMap<>(taken.dataset());
        rest.put("demand", plain.dataset().get("demand"));
        assertThat(rest).isEqualTo(plain.dataset());
        assertThat(text(Sp5Export.reportBytes(taken))).isEqualTo(text(Sp5Export.reportBytes(plain)));
        // the warnings too, but the line of the peaks of Disposition, which says the months that are written
        String line = "Bedarf im Bereich DR, Spitze je Tagestyp";
        java.util.function.Function<Sp5Export.Result, String> peaks = r -> r.warnings().stream()
                .filter(w -> w.startsWith(line)).findFirst().orElseThrow();
        assertThat(peaks.apply(plain)).contains("in den 12 Monaten davor gezählt");
        assertThat(peaks.apply(taken)).isEqualTo(peaks.apply(recent)).contains("in den 3 Monaten davor gezählt");
        assertThat(taken.warnings().stream().map(w -> w.startsWith(line) ? "peaks" : w).toList())
                .isEqualTo(plain.warnings().stream().map(w -> w.startsWith(line) ? "peaks" : w).toList());
        // with the maximum at the minimum: the taken demand too (a window with minimum 0 without a maximum)
        Sp5Export.Result min = Sp5Export.run(request(dir, 12, null, Sp5Export.DEMAND_MAX_MIN, 3, true));
        assertThat(demand(min, "DR")).hasSameSizeAs(demand(recent, "DR")).allSatisfy(x -> assertThat(x.get("max"))
                .isEqualTo(((Number) x.get("min")).longValue() == 0 ? null : x.get("min")));
    }

    @Test
    void aHistoryThatEndsWithEmptyMonthsDoesNotTakeTheNewAreaItsDemand(@TempDir Path dir) throws Exception {
        folder(dir);
        // duties until December 2026; January and February 2027 have none, so the last three months with duties
        // are October to December, as for a run on January
        Sp5Export.Result late = Sp5Export.run(request(dir, "2027-03", 14, null, Sp5Export.DEMAND_MAX_P90, 3, true));
        Sp5Export.Result onTime = Sp5Export.run(request(dir, "2027-01", 12, null, Sp5Export.DEMAND_MAX_P90, 3, true));
        assertThat(late.newAreas()).extracting(Sp5Export.NewArea::areaId, Sp5Export.NewArea::taken)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("DR", true));
        assertThat(demand(late, "DR")).isEqualTo(demand(onTime, "DR")).anySatisfy(x -> assertThat(x.get("min"))
                .isEqualTo(2L));
        // the line of the peaks names the months that were counted: three months, but those up to December
        String line = "Bedarf im Bereich DR, Spitze je Tagestyp";
        assertThat(late.warnings().stream().filter(w -> w.startsWith(line)).findFirst().orElseThrow())
                .contains("in den 3 Monaten bis 2026-12 gezählt").doesNotContain("Monaten davor");
        assertThat(onTime.warnings().stream().filter(w -> w.startsWith(line)).findFirst().orElseThrow())
                .contains("in den 3 Monaten davor gezählt");
    }

    @Test
    void theMinimumOfANewAreaInTheResultIsThatOfTheDemandItTakes(@TempDir Path dir) throws Exception {
        folder(dir);
        Sp5Export.Result taken = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 12, null, null, "history",
                10, 3, 3, mapping(), null, false, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 3, true, false,
                true));
        Sp5Export.Result whole = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 12, null, null, "history",
                10, 3, 3, mapping(), null, false, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0, false, false,
                true));
        Sp5Export.Result recent = Sp5Export.run(new Sp5Export.Request(dir, "2027-01", null, 3, null, null, "history",
                10, 3, 3, mapping(), null, false, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, false, 0, false, false,
                true));
        // Disposition takes the demand of the last 3 months: its minimum and its line are those of a run over them
        Sp5Export.DemandMinimum dr = minimum(recent, "DR");
        assertThat(dr.minutesSegment()).isPositive();
        assertThat(minimum(taken, "DR")).isEqualTo(dr).isNotEqualTo(minimum(whole, "DR"));
        assertThat(taken.warnings()).contains(Sp5Import.minimumHours(dr))
                .doesNotContain(Sp5Import.minimumHours(minimum(whole, "DR")));
        // Annahme keeps the demand of the whole history, and its minimum
        assertThat(minimum(taken, "AN")).isEqualTo(minimum(whole, "AN"));
        assertThat(taken.demandMinimum()).extracting(Sp5Export.DemandMinimum::areaId).containsExactly("AN", "DR");
    }

    static Sp5Export.DemandMinimum minimum(Sp5Export.Result r, String area) {
        return r.demandMinimum().stream().filter(m -> m.areaId().equals(area)).findFirst().orElseThrow();
    }

    @Test
    void theLastMonthsSeeTheHolidaysAsARunOverThemDoes(@TempDir Path dir) throws Exception {
        folder(dir);
        // holidays only in the year before the duties: 24 months find them, the last 3 months take the Austrian ones
        TestTables.write(dir, "5HOLID", List.of(n("ID", 11), d("DATE"), c("NAME", 40), n("INTERVAL", 11)),
                row(1L, "2025-12-25", "Christtag", 0L));
        Sp5Export.Result taken = Sp5Export.run(request(dir, 24, null, Sp5Export.DEMAND_MAX_P90, 3, true));
        Sp5Export.Result recent = Sp5Export.run(request(dir, 3, null, Sp5Export.DEMAND_MAX_P90, 0, false));
        assertThat(recent.warnings()).contains("Keine Feiertage in SP5 (5HOLID); verwendet werden die "
                + "österreichischen Feiertage");
        assertThat(taken.warnings()).doesNotContain("Keine Feiertage in SP5 (5HOLID); verwendet werden die "
                + "österreichischen Feiertage");
        // no duty in the first 12 months: both areas are new, and each has the demand of the run over 3 months
        assertThat(taken.newAreas()).extracting(Sp5Export.NewArea::areaId).containsExactly("AN", "DR");
        assertThat(demand(recent, "DR")).anySatisfy(x -> assertThat(x.get("days")).isEqualTo(List.of("HOL")));
        assertThat(taken.dataset().get("demand")).isEqualTo(recent.dataset().get("demand"));
    }

    @Test
    void demandThatACorrectionReplacedStays(@TempDir Path dir) throws Exception {
        folder(dir);
        Map<String, Object> corrections = Corrections.load(("{\"format\": \"dispofold/corrections\", \"version\": 2, "
                + "\"people\": {}, \"demand\": {\"DR\": [{\"days\": [\"MON\", \"TUE\", \"WED\", \"THU\", \"FRI\"], "
                + "\"date\": null, \"from\": \"08:00\", \"to\": \"16:00\", \"min\": 1, \"max\": 1}]}}")
                .getBytes(StandardCharsets.UTF_8), "k.json");
        Sp5Export.Result corrected = Sp5Export.run(request(dir, 12, corrections, Sp5Export.DEMAND_MAX_P90, 0, false));
        Sp5Export.Result taken = Sp5Export.run(request(dir, 12, corrections, Sp5Export.DEMAND_MAX_P90, 3, true));
        assertThat(taken.newAreas()).isEmpty();
        assertThat(demand(taken, "DR")).singleElement().satisfies(x -> assertThat(x.get("min")).isEqualTo(1L));
        assertThat(text(Sp5Export.datasetBytes(taken))).isEqualTo(text(Sp5Export.datasetBytes(corrected)));
    }

    @Test
    void anAreaWithACorrectedDemandNoLongerTakesTheDemandOfTheSource(@TempDir Path dir) throws Exception {
        folder(dir);
        // the source gives Disposition another demand with 4 months of history than with 12
        assertThat(demand(Sp5Export.run(request(dir, 4, null, Sp5Export.DEMAND_MAX_P90, 0, false)), "DR"))
                .isNotEqualTo(demand(Sp5Export.run(request(dir, 12, null, Sp5Export.DEMAND_MAX_P90, 0, false)), "DR"));
        // with its demand in the corrections, all its rules are those of the corrections either way
        Map<String, Object> corrections = Corrections.load(("{\"format\": \"dispofold/corrections\", \"version\": 2, "
                + "\"people\": {}, \"demand\": {\"DR\": [{\"days\": [\"MON\"], \"date\": null, \"from\": \"08:00\", "
                + "\"to\": \"16:00\", \"min\": 1, \"max\": 3}]}}").getBytes(StandardCharsets.UTF_8), "k.json");
        for (int months : new int[] { 4, 12 }) {
            assertThat(demand(Sp5Export.run(request(dir, months, corrections, Sp5Export.DEMAND_MAX_P90, 0, false)),
                    "DR")).singleElement().satisfies(x -> {
                        assertThat(x.get("days")).isEqualTo(List.of("MON"));
                        assertThat(x.get("max")).isEqualTo(3L);
                    });
        }
        // only the maximum "like the minimum" (with demand from the history) applies to it too: its maximum is 1
        assertThat(demand(Sp5Export.run(request(dir, 12, corrections, Sp5Export.DEMAND_MAX_MIN, 0, false)), "DR"))
                .singleElement().satisfies(x -> assertThat(x.get("max")).isEqualTo(1L));
    }
}
