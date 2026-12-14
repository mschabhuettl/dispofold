package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import app.dispofold.model.AbsenceType;
import app.dispofold.model.AccountBalancing;
import app.dispofold.model.Dataset;
import app.dispofold.model.Person;
import app.dispofold.model.PersonStats;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.Rules;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftMix;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.junit.jupiter.api.Test;

/** A person's usual mix of categories and areas shapes the plan; people without one are planned as before. */
class ShiftMixTest {

    /** A fixed number of moves: the same plan on every machine (since 0.30 more, the plan of 150 000 had no nights). */
    private static final long MOVES = 1_000_000;
    /** Area AN and DR, no restrictions in the small fixture. */
    private static final String PERSON = "P0010";

    private static PlanningInput withMix(ShiftMix mix) {
        return withMix(mix, Map.of(ConstraintCatalog.DAY_NIGHT_SWITCHES, 3000L, ConstraintCatalog.SHIFT_MIX, 100L));
    }

    /**
     * The tests of the mix were tuned with the weight of the day/night switches of 0.28 (3000): with the default since
     * 0.29 (30 000) a single night costs two switches and a small night share is left out (see
     * {@link #withTheDefaultsASmallNightShareIsLeftOut}). Likewise the weight of the mix and the tolerance around the
     * target of 0.29 (100 and 0 hours; since 0.30: 25 and 8 hours, with which the mix shapes the plan less).
     */
    private static PlanningInput withMix(ShiftMix mix, Map<String, Long> weights) {
        return withMix(mix, weights, 0);
    }

    /** With these weights and this tolerance around the target (null: the default). */
    private static PlanningInput withMix(ShiftMix mix, Map<String, Long> weights, Integer tolerance) {
        PlanningInput base = Fixtures.input(Fixtures.SMALL);
        Dataset d = base.dataset();
        List<Person> people = new ArrayList<>();
        for (Person p : d.people()) {
            people.add(!p.id().equals(PERSON) ? p : new Person(p.id(), p.firstName(), p.lastName(), p.shortName(),
                    p.weeklyHours(), p.areaIds(), p.hoursAccount(), p.compRestBalance(), p.familyRules(),
                    p.externalId(), p.entryDate(), p.exitDate(), mix));
        }
        // compensatory rest protects the whole day, as in the input this test was tuned on (before its default changed)
        List<AbsenceType> types = d.absenceTypes().stream().map(t -> !t.code().equals("ER") ? t
                : new AbsenceType(t.code(), t.name(), t.reducesTarget(), t.chargesAccount(), t.compensatoryRest(),
                        t.color(), t.credit(), t.sick(), true)).toList();
        Dataset changed = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), types, people, d.restrictions(), d.history(), d.periods());
        // the fixed share of the hours account, as the plans this test was tuned on (the fixture month is a January)
        Rules r = base.rules();
        Rules share = new Rules(r.minDailyRestHours(), r.minWeeklyRestHours(), r.maxDutyHours(), r.maxWeekHours(),
                r.maxAverageWeekHours(), r.minBlock(), r.maxBlock(), r.maxWishesPerPerson(),
                r.holidayWorkEarnsCompRest(), r.nightStart(), r.nightEnd(), r.nightMinHours(), r.accountCarryShare(),
                r.historyMonths(), weights, r.timeZone(), r.averagingWeeks(), r.maxOverTargetPercent(),
                r.minFreeSundays(), r.nightDistribution(), r.averageTolerancePercent(), r.freeInsideAbsence(),
                r.averagingPeriod(), AccountBalancing.MONTHLY_SHARE, null).withTargetToleranceHours(tolerance);
        return new PlanningInput(changed, base.period(), share, List.of());
    }

    private static PersonStats solve(ShiftMix mix) throws Exception {
        return solve(withMix(mix));
    }

    private static PersonStats solve(PlanningInput input) throws Exception {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, new SolveOptions(1, 600, 0, MOVES));
        PlanAnalysis analysis = facade.analyze(TimefoldPlanningFacadeTest.withAssignments(input,
                result.assignments()));
        assertThat(analysis.hardViolations()).isZero();
        assertThat(analysis.gaps()).isEmpty();
        return analysis.people().stream().filter(p -> p.personId().equals(PERSON)).findFirst().orElseThrow();
    }

    private static double share(PersonStats p, ShiftCategory category) {
        return p.plannedMix() == null ? 0 : p.plannedMix().categoriesOrEmpty().getOrDefault(category, 0.0);
    }

    @Test
    void theMixShapesThePlanAndEditingItChangesIt() throws Exception {
        PersonStats days = solve(new ShiftMix(Map.of(ShiftCategory.DAY, 0.9, ShiftCategory.NIGHT, 0.1),
                Map.of("AN", 0.8, "DR", 0.2)));
        // the person (30 h, a week of leave) has 6 duties: 4 of them on days (since 0.30 the merges change the search;
        // the remaining duty off the mix is an early one), and nights stay few
        assertThat(share(days, ShiftCategory.DAY)).isGreaterThanOrEqualTo(0.65);
        assertThat(share(days, ShiftCategory.NIGHT)).isLessThanOrEqualTo(0.25);
        assertThat(days.plannedMix().areasOrEmpty().getOrDefault("AN", 0.0)).isGreaterThanOrEqualTo(0.6);

        // The planner edits the mix: mostly nights now.
        PersonStats nights = solve(new ShiftMix(Map.of(ShiftCategory.NIGHT, 0.7, ShiftCategory.DAY, 0.3),
                Map.of()));
        assertThat(share(nights, ShiftCategory.NIGHT)).isGreaterThanOrEqualTo(0.5);
        assertThat(share(nights, ShiftCategory.NIGHT)).isGreaterThan(share(days, ShiftCategory.NIGHT) + 0.3);
    }

    @Test
    void withTheDefaultsOf030TheMixStillShapesThePlan() throws Exception {
        PersonStats days = solve(withMix(new ShiftMix(Map.of(ShiftCategory.DAY, 0.9, ShiftCategory.NIGHT, 0.1),
                Map.of("AN", 0.8, "DR", 0.2)), Map.of(), null));
        // weight 25 and 8 hours around the target: the mix weighs less against blocks, days still the most
        assertThat(share(days, ShiftCategory.NIGHT)).isLessThanOrEqualTo(0.25);
        assertThat(share(days, ShiftCategory.DAY)).isGreaterThanOrEqualTo(0.5);
        assertThat(days.plannedMix().areasOrEmpty().getOrDefault("AN", 0.0)).isGreaterThanOrEqualTo(0.5);
    }

    @Test
    void withTheDefaultsASmallNightShareIsLeftOut() throws Exception {
        PersonStats days = solve(withMix(new ShiftMix(Map.of(ShiftCategory.DAY, 0.9, ShiftCategory.NIGHT, 0.1),
                Map.of("AN", 0.8, "DR", 0.2)), Map.of(ConstraintCatalog.SHIFT_MIX, 100L)));
        // one night would cost two switches: none, and the areas still follow the mix
        assertThat(share(days, ShiftCategory.NIGHT)).isZero();
        assertThat(share(days, ShiftCategory.DAY)).isGreaterThanOrEqualTo(0.6);
        assertThat(days.plannedMix().areasOrEmpty().getOrDefault("AN", 0.0)).isGreaterThanOrEqualTo(0.6);
    }

    @Test
    void deviationIsSquaredInTenthsOfADuty() {
        Staff s = new Staff("A", 40, java.util.Set.of("AN"), 480, 0, 0,
                new Staff.Limits(660, 2160, 720, 3600, 2, 4, Integer.MAX_VALUE, Integer.MAX_VALUE), Staff.History.NONE, 0,
                Staff.Fairness.of(40, 30, true, true), Staff.Average.NONE, Map.of());
        s.setMix(new ShiftMix(Map.of(ShiftCategory.DAY, 0.9, ShiftCategory.NIGHT, 0.1), Map.of()));
        ShiftOption day = new ShiftOption("D", "AN", 7 * 60, 720, ShiftCategory.DAY, false, false, false);
        ShiftOption night = new ShiftOption("N", "AN", 19 * 60, 720, ShiftCategory.NIGHT, true, false, false);
        List<DutyCell> tenDays = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            DutyCell c = new DutyCell(s, java.time.LocalDate.of(2027, 1, 1 + i), true, List.of(day, night));
            c.setShift(i < 9 ? day : night);
            tenDays.add(c);
        }
        assertThat(RosterConstraints.mixDeviation(s, tenDays)).isZero();
        // 5 day and 5 night duties instead of 9 and 1: 4 duties off in both categories.
        for (int i = 5; i < 10; i++) {
            tenDays.get(i).setShift(night);
        }
        assertThat(RosterConstraints.mixDeviation(s, tenDays)).isEqualTo(2 * 40 * 40);
    }

    @Test
    void removingAnAreaRescalesTheRestOrClearsTheAreaMix() {
        ShiftMix mix = new ShiftMix(Map.of(ShiftCategory.DAY, 1.0), Map.of("AN", 0.6, "DR", 0.2, "TV", 0.2));
        assertThat(mix.withoutArea("AN").areasOrEmpty()).containsOnlyKeys("DR", "TV")
                .allSatisfy((k, v) -> assertThat(v).isEqualTo(0.5, org.assertj.core.data.Offset.offset(1e-9)));
        assertThat(new ShiftMix(Map.of(), Map.of("AN", 1.0, "DR", 0.0)).withoutArea("AN").areasOrEmpty()).isEmpty();
        assertThat(mix.withoutArea("XX")).isSameAs(mix);
    }
}
