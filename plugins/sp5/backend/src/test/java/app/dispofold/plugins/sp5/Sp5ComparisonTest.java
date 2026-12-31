package app.dispofold.plugins.sp5;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import app.dispofold.model.Area;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.FixedAssignment;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.PreviousDuty;
import app.dispofold.model.Restriction;
import app.dispofold.model.RestrictionKind;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftType;
import app.dispofold.model.Wish;
import app.dispofold.model.WishKind;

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

    @Test
    @SuppressWarnings("unchecked")
    void aShiftKeptForAClosedMonthIsNoDifferenceSinceEveryImportKeepsIt() {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        Person p = new Person("P1", "A", "B", "AB", 40, List.of("AN"), 0, 0, List.of(), null, null, null, null);
        ShiftType day = shift("AN-T", "AN");
        Restriction never = new Restriction("P1", "AN-T", null, 1, RestrictionKind.NEVER, null, null);
        Dataset run = dataset(p, List.of(new Area("AN", "Annahme", null)), List.of(day), List.of(never), List.of());
        // the import kept AN-N and, with its area, DR-N
        List<Area> areas = List.of(new Area("AN", "Annahme", null), new Area("DR", "Disposition", null));
        List<Restriction> rows = List.of(never,
                new Restriction("P1", "AN-N", null, 0, RestrictionKind.NEVER, null, null));
        YearMonth month = YearMonth.of(2027, 1);
        List<Period> periods = List.of(new Period(month, List.of(),
                List.of(new Wish("P1", month.atDay(3), WishKind.SHIFT, "DR-N")),
                List.of(new FixedAssignment("P1", month.atDay(4), "AN-N")),
                List.of(new PreviousDuty("P1", month.atDay(1).minusDays(1), "AN-N"))));
        Dataset old = dataset(p, areas, List.of(day, shift("AN-N", "AN").withResting(true),
                shift("DR-N", "DR").withResting(true)), rows, periods);
        Map<String, Object> result = Sp5Comparison.compare(mapper, "import", false, old, run, List.of(month));
        assertThat((List<?>) ((Map<?, ?>) result.get("people")).get("changed")).isEmpty();
        assertThat((List<?>) result.get("duties")).isEmpty();
        assertThat((List<?>) result.get("counts")).allSatisfy(c -> assertThat(((Map<?, ?>) c).get("old"))
                .as(c.toString()).isEqualTo(((Map<?, ?>) c).get("new")));

        // a shift that did not rest and is gone still counts, and so does a resting one the run has
        old = dataset(p, areas, List.of(day, shift("AN-N", "AN"), shift("DR-N", "DR")), rows, periods);
        result = Sp5Comparison.compare(mapper, "import", false, old, run, List.of(month));
        assertThat((List<?>) ((Map<?, ?>) result.get("people")).get("changed")).hasSize(1);
        assertThat((List<Object>) result.get("counts")).contains(Map.of("section", "shifts", "old", 3, "new", 1),
                Map.of("section", "areas", "old", 2, "new", 1));
        old = dataset(p, areas, List.of(day.withResting(true)), rows, List.of());
        result = Sp5Comparison.compare(mapper, "import", false, old, run, List.of(month));
        assertThat((List<Object>) result.get("counts")).contains(Map.of("section", "shifts", "old", 1, "new", 1),
                Map.of("section", "restrictions", "old", 2, "new", 1));
    }

    @Test
    void aWindowOnTheDayAfterIsAnotherRuleThanTheSameWindowOnTheStartDay() {
        DemandRule sameDay = new DemandRule("AN", List.of("MON"), null, LocalTime.of(5, 0), LocalTime.of(7, 0), 1, 1);
        DemandRule dayAfter = sameDay.withNextDay(true);
        assertThat(demand(List.of(sameDay), List.of(sameDay))).isEmpty();
        assertThat(demand(List.of(dayAfter), List.of(dayAfter))).isEmpty();
        assertThat(demand(List.of(sameDay), List.of(dayAfter)).toString()).isEqualTo("[{areaId=\"AN\", days=[\"MON\"],"
                + " date=null, from=\"05:00:00\", to=\"07:00:00\", old=[{min=1, max=1}], new=[]},"
                + " {areaId=\"AN\", days=[\"MON\"], date=null, from=\"05:00:00\", to=\"07:00:00\", nextDay=true, old=[],"
                + " new=[{min=1, max=1}]}]");
    }

    private static List<?> demand(List<DemandRule> old, List<DemandRule> neu) {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return (List<?>) Sp5Comparison.compare(mapper, "import", false, withDemand(old), withDemand(neu), List.of())
                .get("demand");
    }

    private static Dataset withDemand(List<DemandRule> demand) {
        return new Dataset(Dataset.FORMAT, Dataset.VERSION, "test", List.of(), List.of(), demand, List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of());
    }

    private static ShiftType shift(String id, String area) {
        return new ShiftType(id, area, id, id, LocalTime.of(7, 0), LocalTime.of(19, 0), ShiftCategory.DAY, null, false);
    }

    private static Dataset dataset(Person p, List<Area> areas, List<ShiftType> shifts, List<Restriction> restrictions,
            List<Period> periods) {
        return new Dataset(Dataset.FORMAT, Dataset.VERSION, "test", areas, shifts, List.of(), List.of(), List.of(),
                List.of(p), restrictions, List.of(), periods);
    }

    private static Dataset dataset(Person p) {
        return new Dataset("dispofold-dataset", 2, "test", List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(p), List.of(), List.of(), List.of());
    }
}
