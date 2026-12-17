package app.dispofold.api;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Area;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.FixedAssignment;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Holiday;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftType;
import app.dispofold.model.Wish;
import app.dispofold.model.WishKind;

/** Small synthetic dataset: two areas, three shifts, six people. */
public final class TestData {

    private TestData() {
    }

    /**
     * The dataset with the vacation {@code U} saying in the file that it protects the whole day. Test classes share
     * one database, and an import keeps a whole day setting made in Dispofold for a type whose file says nothing about
     * it (ImportResource.withCredits; ImportTest changes {@code U}): a test whose result depends on the vacation
     * protecting the whole day starts from its own state with this.
     */
    public static Dataset withVacationProtectingTheWholeDay(Dataset d) {
        return new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(),
                d.absenceTypes().stream().map(t -> "U".equals(t.code()) ? new AbsenceType(t.code(), t.name(),
                        t.reducesTarget(), t.chargesAccount(), t.compensatoryRest(), t.color(), t.credit(), t.sick(),
                        true) : t).toList(),
                d.people(), d.restrictions(), d.history(), d.periods());
    }

    public static Dataset dataset(YearMonth month) {
        List<Area> areas = List.of(new Area("AN", "Notrufannahme", "#0F766E"),
                new Area("DR", "Disposition Rettung", "#1F4E79"));
        List<ShiftType> shifts = List.of(
                new ShiftType("AN-T", "AN", "A2", "Annahme Tag 07:00", LocalTime.of(7, 0), LocalTime.of(19, 0),
                        ShiftCategory.DAY, "#F6E3D3", false),
                new ShiftType("DR-T", "DR", "R1", "Disposition Tag 07:00", LocalTime.of(7, 0), LocalTime.of(19, 0),
                        ShiftCategory.DAY, "#DDEBF7", false),
                new ShiftType("DR-N", "DR", "R4", "Disposition Nacht 19:00", LocalTime.of(19, 0), LocalTime.of(7, 0),
                        ShiftCategory.NIGHT, "#9BC2E6", true));
        List<String> all = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "HOL");
        List<DemandRule> demand = List.of(
                new DemandRule("AN", all, null, LocalTime.of(7, 0), LocalTime.of(19, 0), 1, null),
                new DemandRule("DR", all, null, LocalTime.of(7, 0), LocalTime.of(19, 0), 1, null),
                new DemandRule("DR", all, null, LocalTime.of(19, 0), LocalTime.of(7, 0), 1, null));
        List<Person> people = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            people.add(new Person(String.format("P%04d", i), "Vorname" + i, "Testperson" + i, "T" + i, 40.0,
                    i % 2 == 0 ? List.of("AN", "DR") : List.of("AN"), 0, 0, List.of(), String.valueOf(i), null, null, null));
        }
        List<AbsenceType> types = List.of(new AbsenceType("U", "Urlaub", true, false, false, "#A3C585"),
                new AbsenceType("ER", "Ersatzruhe", true, false, true, "#8FD3C7"));
        LocalDate first = month.atDay(1);
        Period period = new Period(month, List.of(new Absence("P0001", first.plusDays(2), "U")),
                List.of(new Wish("P0002", first.plusDays(3), WishKind.OFF, null)),
                List.of(new FixedAssignment("P0003", first, "AN-T")), List.of());
        List<HistoryEntry> history = List.of(
                new HistoryEntry("P0001", month.minusMonths(1).toString(), HistoryEntry.IMPORT, 3, 2, 0, 1, 2, 1, 160,
                        null, null, 0, 0));
        return new Dataset(Dataset.FORMAT, Dataset.VERSION, "synthetic", areas, shifts, demand,
                List.of(new Holiday(month.atDay(8), "Testfeiertag")), types, people, List.of(), history,
                List.of(period));
    }

    /** The record with one value replaced, by the name of its component. */
    @SuppressWarnings("unchecked")
    public static <T extends Record> T with(T r, String name, Object value) {
        try {
            var components = r.getClass().getRecordComponents();
            Object[] args = new Object[components.length];
            Class<?>[] types = new Class<?>[components.length];
            for (int i = 0; i < components.length; i++) {
                types[i] = components[i].getType();
                args[i] = components[i].getName().equals(name) ? value : components[i].getAccessor().invoke(r);
            }
            return (T) r.getClass().getDeclaredConstructor(types).newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
