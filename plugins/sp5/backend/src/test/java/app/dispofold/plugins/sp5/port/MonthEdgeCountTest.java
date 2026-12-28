package app.dispofold.plugins.sp5.port;

import static app.dispofold.plugins.sp5.port.TestTables.c;
import static app.dispofold.plugins.sp5.port.TestTables.d;
import static app.dispofold.plugins.sp5.port.TestTables.f;
import static app.dispofold.plugins.sp5.port.TestTables.n;
import static app.dispofold.plugins.sp5.port.TestTables.row;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A night duty that starts on the last day of a month and reaches into the first of the next counts once, on the day
 * it starts: in the duties of the history, in the nights and hours of the month it starts in, and not at all when it
 * starts before the history (invented folder with one person and one night shift).
 */
class MonthEdgeCountTest {

    @Test
    @SuppressWarnings("unchecked")
    void aDutyAcrossTheTurnOfTheMonthCountsOnceOnTheDayItStarts(@TempDir Path dir) throws Exception {
        for (String day : List.of("2026-09-30", "2026-10-01", "2026-10-31", "2026-11-01", "2026-12-31")) {
            Path sub = java.nio.file.Files.createDirectories(dir.resolve(day));
            List<TestTables.Field> shift = new ArrayList<>(List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24),
                    n("HIDE", 1), n("COLORBK", 11)));
            for (int i = 0; i < 8; i++) {
                shift.add(c("STARTEND" + i, 36));
            }
            Object[][] rows = new Object[1][];
            List<Object> r = new ArrayList<>(List.of(1L, "Dienst N1", "N1", 0L, 0L));
            for (int i = 0; i < 8; i++) {
                r.add(Sp5ExportTest.ascii("19:00-07:00"));
            }
            rows[0] = r.toArray();
            TestTables.write(sub, "5SHIFT", shift, rows);
            TestTables.write(sub, "5GROUP", List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24), n("SUPERID", 11)),
                    row(1L, "Team Annahme", "TA", 0L));
            TestTables.write(sub, "5GRASG", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("GROUPID", 11)), row(1L, 1L, 1L));
            TestTables.write(sub, "5EMPL", List.of(n("ID", 11), c("NAME", 40), c("FIRSTNAME", 40), c("SHORTNAME", 24),
                    n("HIDE", 1), c("WORKDAYS", 16), n("CALCBASE", 11), f("HRSDAY", 10, 2), f("HRSWEEK", 10, 2),
                    f("HRSMONTH", 10, 2), f("HRSTOTAL", 10, 2), d("EMPSTART"), d("EMPEND")),
                    row(1L, "Muster", "Anna", "AN", 0L, Sp5ExportTest.ascii("1 1 1 1 1 0 0 0"), 1L, "8.00", "40.00",
                            "0.00", "0.00", "2015-01-01", null));
            TestTables.write(sub, "5MASHI", List.of(n("ID", 11), n("EMPLOYEEID", 11), n("SHIFTID", 11), d("DATE"),
                    n("TYPE", 11)), row(1L, 1L, 1L, day, 0L));
            TestTables.write(sub, "5LEAVT", List.of(n("ID", 11), c("NAME", 40), c("SHORTNAME", 24), n("CHARGETYP", 11),
                    n("DEDUCTACT", 1), n("DEDUCTOVT", 1), n("COLORBK", 11)), row(1L, "Urlaub", "U", 1L, 0L, 0L, 0L));
            TestTables.write(sub, "5ABSEN", List.of(n("ID", 11), n("EMPLOYEEID", 11), d("DATE"), n("LEAVETYPID", 11),
                    n("INTERVAL", 11)));
            TestTables.write(sub, "5HOLID", List.of(n("ID", 11), d("DATE"), c("NAME", 40), n("INTERVAL", 11)));
            Map<String, Object> mapping = (Map<String, Object>) PyJson.load("""
                    {"areas": [{"id": "AN", "name": "Annahme", "color": "#B45309"}],
                     "shifts": [{"match": "N1", "areaId": "AN"}],
                     "groups": [{"match": "Team Annahme", "areaIds": ["AN"]}]}""");
            Sp5Export.Result res = Sp5Export.run(new Sp5Export.Request(sub, "2027-01", null, 3, null, null, "history", 10, 3,
                    3, mapping, null, false, "groups", 3, Sp5Export.DEMAND_MAX_P90, false, true, 0, false));
            // the month it starts in: the history (October to December) has it there, once, with its 12 hours
            String month = day.substring(0, 7);
            List<Map<String, Object>> history = (List<Map<String, Object>>) res.dataset().get("history");
            long nights = history.stream().mapToLong(h -> (Long) h.get("nights")).sum();
            double hours = history.stream().mapToDouble(h -> (Double) h.get("hours")).sum();
            boolean inside = !day.equals("2026-09-30");
            assertThat(nights).as(day).isEqualTo(inside ? 1 : 0);
            assertThat(hours).as(day).isEqualTo(inside ? 12.0 : 0.0);
            if (inside) {
                assertThat(history.stream().filter(h -> month.equals(h.get("month"))).mapToLong(h -> (Long) h.get("nights")).sum())
                        .as(day).isEqualTo(1);
            }
            Matcher counted = Pattern.compile("(\\d+) Dienste in den 3 Monaten davor gezählt").matcher(res.warnings().stream()
                    .filter(w -> w.contains("Spitze je Tagestyp")).findFirst().orElseThrow());
            assertThat(counted.find()).isTrue();
            assertThat(counted.group(1)).as(day).isEqualTo(inside ? "1" : "0");
        }
    }
}
