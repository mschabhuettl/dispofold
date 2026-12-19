package app.dispofold.plugins.sp5.port;

import static app.dispofold.plugins.sp5.port.TestTables.c;
import static app.dispofold.plugins.sp5.port.TestTables.d;
import static app.dispofold.plugins.sp5.port.TestTables.n;
import static app.dispofold.plugins.sp5.port.TestTables.row;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import app.dispofold.model.Absence;
import app.dispofold.model.Dataset;
import app.dispofold.model.Period;
import app.dispofold.model.PersonStats;
import app.dispofold.model.Rules;
import app.dispofold.planning.PlanningInput;
import app.dispofold.solver.TimefoldPlanningFacade;

/**
 * The hours credited by the absences of each history month (Dispofold only): as a month closing credits the same
 * absences, so that the absences to expect show right after the import.
 */
public class Sp5HistoryAbsenceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /**
     * The folder of {@link Sp5ExportTest#folder} with a type that does not lower the target (K) and these absences in
     * December 2026: Anna U on Monday the 7th (credited), on Saturday the 12th and on the public holiday of the 25th
     * (workdays only), K on the 9th, a time span of U on the 10th, K before U on the 14th (the first of a day wins);
     * Ben U on the 15th and 16th.
     */
    static void folder(Path dir) throws Exception {
        Sp5ExportTest.folder(dir);
        TestTables.write(dir, "5LEAVT", List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24), n("CHARGETYP", 11),
                n("DEDUCTACT", 1), n("DEDUCTOVT", 1), n("COLORBK", 11)), row(1L, "Urlaub", "U", 1L, 0L, 0L, 0L),
                row(2L, "Kurs", "K", 0L, 0L, 0L, 0L));
        TestTables.write(dir, "5ABSEN", List.of(n("ID", 11), n("EMPLOYEEID", 11), d("DATE"), n("LEAVETYPID", 11),
                n("INTERVAL", 11)), row(1L, 1L, "2026-12-07", 1L, 0L), row(2L, 1L, "2026-12-12", 1L, 0L),
                row(3L, 1L, "2026-12-25", 1L, 0L), row(4L, 1L, "2026-12-09", 2L, 0L), row(5L, 1L, "2026-12-10", 1L, 1L),
                row(6L, 1L, "2026-12-14", 2L, 0L), row(7L, 1L, "2026-12-14", 1L, 0L), row(8L, 2L, "2026-12-15", 1L, 0L),
                row(9L, 2L, "2026-12-16", 1L, 0L), row(10L, 1L, "2027-01-10", 1L, 0L));
    }

    static Sp5Export.Request request(Path dir, String month, boolean dispofold) throws Exception {
        return new Sp5Export.Request(dir, month, null, 1, null, null, "history", 1, 3, 3, Sp5ExportTest.mapping(),
                null, true, "groups", 3, Sp5Export.DEMAND_MAX_P90, dispofold, dispofold, 0, false, dispofold);
    }

    /** The absence hours of the history entries of the month, per person; null where an entry has none. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> fromHistory(Sp5Export.Result r, String month) {
        Map<String, Object> result = new TreeMap<>();
        for (Map<String, Object> h : (List<Map<String, Object>>) r.dataset().get("history")) {
            if (h.get("month").equals(month)) {
                result.put((String) h.get("personId"), h.get("absenceHours"));
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    static double weeklyHours(Sp5Export.Result r, String personId) {
        for (Map<String, Object> p : (List<Map<String, Object>>) r.dataset().get("people")) {
            if (p.get("id").equals(personId)) {
                return ((Number) p.get("weeklyHours")).doubleValue();
            }
        }
        throw new AssertionError(personId);
    }

    @Test
    void workdaysOfTypesThatLowerTheTargetAreCreditedWithAFifthOfTheWeeklyHours(@TempDir Path dir) throws Exception {
        folder(dir);
        Sp5Export.Result r = Sp5Export.run(request(dir, "2027-01", true));
        Map<String, Object> december = fromHistory(r, "2026-12");
        double day = Math.round(weeklyHours(r, "E1") / 5 * 60) / 60.0;
        assertThat(december.get("E1")).isEqualTo(Math.round(day * 100) / 100.0);
        double ben = Math.round(weeklyHours(r, "E2") / 5 * 60) * 2 / 60.0;
        assertThat(december.get("E2")).isEqualTo(Math.round(ben * 100) / 100.0);
        // a person without absences in the month: 0, not missing
        december.forEach((person, hours) -> assertThat(hours).as(person).isNotNull());
    }

    @Test
    void theCommandLineWritesNoAbsenceHoursAsSp5ExportDoes(@TempDir Path dir) throws Exception {
        folder(dir);
        Sp5Export.Result r = Sp5Export.run(request(dir, "2027-01", false));
        assertThat(fromHistory(r, "2026-12")).isNotEmpty().allSatisfy((person, hours) -> assertThat(hours).isNull());
    }

    /**
     * The absence hours per person of December 2026 as a month closing counts them: the same folder read with December
     * as the month to plan and analysed without duties. Without EXT: the absences for duties on ignored shifts left out.
     */
    static Map<String, Object> closed(Path dir, boolean withExt) throws Exception {
        Dataset dataset = MAPPER.convertValue(Sp5Export.run(request(dir, "2026-12", true)).dataset(), Dataset.class);
        Period december = dataset.periods().stream().filter(p -> p.month().toString().equals("2026-12")).findFirst()
                .orElseThrow();
        assertThat(december.absences()).anySatisfy(a -> assertThat(a.typeCode()).isEqualTo("EXT"));
        List<Absence> absences = december.absences().stream().filter(a -> withExt || !a.typeCode().equals("EXT"))
                .toList();
        Period period = new Period(december.month(), absences, december.wishes(), december.fixed(),
                december.previousDuties());
        Map<String, Object> closed = new TreeMap<>();
        for (PersonStats s : new TimefoldPlanningFacade().analyze(new PlanningInput(dataset, period, Rules.defaults(),
                List.of())).people()) {
            closed.put(s.personId(), s.absenceHours());
        }
        return closed;
    }

    @Test
    void theImportCreditsTheAbsencesOfAHistoryMonthAsClosingThatMonthDoes(@TempDir Path dir) throws Exception {
        folder(dir);
        Map<String, Object> imported = fromHistory(Sp5Export.run(request(dir, "2027-01", true)), "2026-12");
        // the absences of the folder alike; duties on ignored shifts (EXT) differ, see the next test
        assertThat(imported).isEqualTo(closed(dir, false));
        assertThat(imported.values()).anySatisfy(hours -> assertThat((Double) hours).isPositive());
    }

    /**
     * Known difference, issue #106 (to decide for 0.60.0): a duty on an ignored shift becomes the absence EXT in the
     * month to plan, and a month closing counts it as absence hours; the imported history month does not. Ben (E2)
     * works the ignored shift X2 on every third day of December: closed, his month has these workdays more.
     */
    @Test
    void aDutyOnAnIgnoredShiftCountsAtAClosingButNotInTheImportedHistoryMonth(@TempDir Path dir) throws Exception {
        folder(dir);
        Map<String, Object> imported = fromHistory(Sp5Export.run(request(dir, "2027-01", true)), "2026-12");
        Map<String, Object> closed = closed(dir, true);
        Map<String, Object> withoutExt = closed(dir, false);
        assertThat((Double) closed.get("E2")).isGreaterThan((Double) imported.get("E2"));
        closed.forEach((person, hours) -> {
            if (hours.equals(withoutExt.get(person))) {
                assertThat(imported.get(person)).as(person).isEqualTo(hours);
            } else {
                assertThat((Double) hours).as(person).isGreaterThan((Double) imported.get(person));
            }
        });
    }
}
