package app.dispofold.solver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Area;
import app.dispofold.model.ConstraintSummary;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.FixedAssignment;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PriorityMode;
import app.dispofold.model.Rules;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import org.junit.jupiter.api.Test;

/**
 * The order of the people of an area in the plans: as a preference (rule areaPriority) and before every other quality
 * rule (rule areaPriorityFirst), never against the rules on working time. Invented data: the areas AN and DR with one
 * 12-hour day duty each on every day of January 2027, exactly the minimum, and for one test a night duty in NA.
 */
class AreaPriorityPlanTest {

    private static final YearMonth MONTH = YearMonth.of(2027, 1);
    private static final SolveOptions OPTIONS = new SolveOptions(1, 600, 0, 60_000);

    private static Person person(int i, double weeklyHours, String... areas) {
        return new Person("P" + i, "Person", "Nummer " + i, "N" + i, weeklyHours, List.of(areas), 0, 0, List.of(),
                String.valueOf(i), null, null, null);
    }

    private static List<Person> people(int count, String... areas) {
        List<Person> people = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            people.add(person(i, 40, areas));
        }
        return people;
    }

    /** The areas the people have, each with its duty of the day; NA has the night duty on the 10th only. */
    private static PlanningInput input(List<Person> people, List<Absence> absences, List<FixedAssignment> fixed) {
        List<String> used = people.stream().flatMap(p -> p.areaIds().stream()).distinct().sorted().toList();
        List<String> all = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "HOL");
        List<ShiftType> shifts = new ArrayList<>();
        List<DemandRule> demand = new ArrayList<>();
        for (String area : used) {
            LocalTime from = LocalTime.of(area.equals("NA") ? 19 : 7, 0);
            LocalTime to = LocalTime.of(area.equals("NA") ? 7 : 19, 0);
            shifts.add(new ShiftType(area + "-1", area, area, "Dienst " + area, from, to,
                    area.equals("NA") ? ShiftCategory.NIGHT : ShiftCategory.DAY, null, false));
            demand.add(area.equals("NA") ? new DemandRule(area, null, MONTH.atDay(10), from, to, 1, 1)
                    : new DemandRule(area, all, null, from, to, 1, 1));
        }
        Period period = new Period(MONTH, absences, List.of(), fixed, List.of());
        Dataset d = new Dataset(Dataset.FORMAT, Dataset.VERSION, "synthetic",
                used.stream().map(a -> new Area(a, "Bereich " + a, null)).toList(), shifts, demand, List.of(),
                List.of(new AbsenceType("U", "Urlaub", true, false, false, null)), people, List.of(), List.of(),
                List.of(period));
        return new PlanningInput(d, period, Rules.defaults(), List.of());
    }

    /** The input with this order in the area; the other areas keep theirs. */
    private static PlanningInput order(PlanningInput input, String area, PriorityMode mode,
            Map<String, Integer> places) {
        Dataset d = input.dataset();
        List<Person> people = d.people().stream().map(p -> {
            Map<String, Integer> own = new HashMap<>(p.areaPriority() == null ? Map.of() : p.areaPriority());
            own.remove(area);
            if (places.containsKey(p.id())) {
                own.put(area, places.get(p.id()));
            }
            return p.withAreaPriority(own);
        }).toList();
        return new PlanningInput(new Dataset(d.format(), d.version(), d.source(), d.areas().stream()
                .map(a -> a.id().equals(area) ? a.withPriorityMode(mode) : a).toList(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), people, d.restrictions(), d.history(), d.periods()), input.period(),
                input.rules(), input.assignments());
    }

    /** The input with the solved plan, which has no violation and no gap. */
    private static PlanningInput solved(PlanningInput input) throws Exception {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        SolveProgress result = TimefoldPlanningFacadeTest.solve(facade, input, OPTIONS);
        PlanningInput solved = TimefoldPlanningFacadeTest.withAssignments(input, result.assignments());
        PlanAnalysis analysis = facade.analyze(solved);
        assertThat(analysis.hardViolations()).as("violations").isZero();
        assertThat(analysis.gaps()).as("gaps").isEmpty();
        return solved;
    }

    /** The person's duties in the area. */
    private static int duties(PlanningInput solved, String person, String area) {
        return (int) solved.assignments().stream()
                .filter(a -> a.personId().equals(person) && (area + "-1").equals(a.shiftId())).count();
    }

    private static Map<String, Integer> all(PlanningInput solved, String area) {
        Map<String, Integer> all = new java.util.TreeMap<>();
        solved.dataset().people().forEach(p -> all.put(p.id(), duties(solved, p.id(), area)));
        return all;
    }

    private static List<String> on(PlanningInput solved, String area, int day) {
        return solved.assignments().stream().filter(a -> a.date().equals(MONTH.atDay(day))
                && (area + "-1").equals(a.shiftId())).map(PlanAssignment::personId).toList();
    }

    /** Duties of the area that somebody of a group further up, free that day, could take within the hard rules. */
    private static List<String> missed(PlanningInput solved, String area, Map<String, Integer> places) {
        return handed(solved, area, places, (before, after) -> after.hardScore() >= before.hardScore());
    }

    /** Duties of the area that somebody of a group further up, free that day, could take with such a score. */
    private static List<String> handed(PlanningInput solved, String area, Map<String, Integer> places,
            BiPredicate<HardMediumSoftScore, HardMediumSoftScore> wanted) {
        Roster roster = new RosterBuilder(solved, true).build();
        ScoreExplainer scorer = new ScoreExplainer();
        HardMediumSoftScore before = scorer.score(roster);
        List<String> missed = new ArrayList<>();
        for (DutyCell c : roster.getCells()) {
            if (!c.isWork() || !area.equals(c.getAreaId())) {
                continue;
            }
            for (DutyCell r : roster.getCells()) {
                if (!r.getDate().equals(c.getDate()) || r.getShift() != null || r.getAbsenceCode() != null
                        || place(places, r) >= place(places, c) || !r.getOptions().contains(c.getShift())) {
                    continue;
                }
                ShiftOption shift = c.getShift();
                c.setShift(null);
                r.setShift(shift);
                HardMediumSoftScore after = scorer.score(roster);
                if (wanted.test(before, after)) {
                    missed.add(c.getId() + " for " + r.getId() + ": " + before + " to " + after);
                }
                r.setShift(null);
                c.setShift(shift);
            }
        }
        return missed;
    }

    private static int place(Map<String, Integer> places, DutyCell c) {
        return places.getOrDefault(c.getStaff().getId(), Integer.MAX_VALUE);
    }

    private static ConstraintSummary constraint(PlanningInput solved, String id) {
        return new TimefoldPlanningFacade().analyze(solved).constraints().stream().filter(c -> c.id().equals(id))
                .findFirst().orElseThrow(() -> new AssertionError("no rule " + id));
    }

    @Test
    void asAPreferenceTheFirstOfAnAreaGetItsDutiesAndEachAreaHasItsOwnOrder() throws Exception {
        // six people for two areas; P1 and P2 are first in AN and last in DR, P5 and P6 the other way round
        PlanningInput input = input(people(6, "AN", "DR"), List.of(), List.of());
        input = order(input, "AN", PriorityMode.SOFT, Map.of("P1", 1, "P2", 1, "P3", 2, "P4", 2, "P5", 3, "P6", 3));
        input = order(input, "DR", PriorityMode.SOFT, Map.of("P5", 1, "P6", 1, "P3", 2, "P4", 2, "P1", 3, "P2", 3));
        PlanningInput solved = solved(input);
        Map<String, Integer> an = all(solved, "AN");
        Map<String, Integer> dr = all(solved, "DR");
        assertThat(an.get("P1") + an.get("P2")).as("AN %s, DR %s", an, dr).isGreaterThanOrEqualTo(15);
        assertThat(an.get("P5") + an.get("P6")).as("AN %s, DR %s", an, dr).isLessThanOrEqualTo(4);
        assertThat(dr.get("P5") + dr.get("P6")).as("AN %s, DR %s", an, dr).isGreaterThanOrEqualTo(15);
        assertThat(dr.get("P1") + dr.get("P2")).as("AN %s, DR %s", an, dr).isLessThanOrEqualTo(4);
        // the same months without an order: nobody is preferred in either area
        PlanningInput none = solved(input(people(6, "AN", "DR"), List.of(), List.of()));
        assertThat(duties(none, "P1", "AN") + duties(none, "P2", "AN")).as("%s", all(none, "AN")).isLessThan(15);
        assertThat(duties(none, "P5", "DR") + duties(none, "P6", "DR")).as("%s", all(none, "DR")).isLessThan(15);
        assertThat(constraint(solved, "areaPriority").matches()).isPositive();
        assertThat(constraint(solved, "areaPriorityFirst").matches()).isZero();
    }

    @Test
    void asAPreferenceTheOneDutyGoesToWhoeverIsFirstAndWithoutAnOrderBothAreEqual() throws Exception {
        // two people alike and one duty: only the order tells them apart
        PlanningInput none = input(people(2, "NA"), List.of(), List.of());
        assertThat(scoreOf(none, "P1")).isEqualTo(scoreOf(none, "P2"));
        PlanningInput first = order(none, "NA", PriorityMode.SOFT, Map.of("P1", 1, "P2", 2));
        PlanningInput second = order(none, "NA", PriorityMode.SOFT, Map.of("P1", 2, "P2", 1));
        assertThat(scoreOf(first, "P1")).isGreaterThan(scoreOf(first, "P2"));
        assertThat(scoreOf(second, "P2")).isGreaterThan(scoreOf(second, "P1"));
        assertThat(all(solved(first), "NA")).isEqualTo(Map.of("P1", 1, "P2", 0));
        assertThat(all(solved(second), "NA")).isEqualTo(Map.of("P1", 0, "P2", 1));
    }

    /** The score with the one night duty at this person. */
    private static HardMediumSoftScore scoreOf(PlanningInput input, String person) {
        return new ScoreExplainer().score(new RosterBuilder(TimefoldPlanningFacadeTest.withAssignments(input,
                List.of(new PlanAssignment(person, MONTH.atDay(10), "NA-1", false, false))), true).build());
    }

    /**
     * The limit of the preference: people alike but for their place could exchange their whole months, which only the
     * order tells apart. The search moves single duties and does not look for that.
     */
    @Test
    void asAPreferenceTwoWholeMonthsExchangedDifferOnlyInTheOrder() throws Exception {
        PlanningInput solved = solved(order(input(people(4, "AN"), List.of(), List.of()), "AN", PriorityMode.SOFT,
                Map.of("P1", 4, "P2", 3, "P3", 2, "P4", 1)));
        PlanningInput exchanged = TimefoldPlanningFacadeTest.withAssignments(solved, solved.assignments().stream()
                .map(a -> new PlanAssignment(switch (a.personId()) {
                    case "P1" -> "P4";
                    case "P4" -> "P1";
                    default -> a.personId();
                }, a.date(), a.shiftId(), a.compRest(), a.pinned())).toList());
        ScoreExplainer scorer = new ScoreExplainer();
        PlanningInput none = order(solved, "AN", PriorityMode.SOFT, Map.of());
        PlanningInput noneExchanged = order(exchanged, "AN", PriorityMode.SOFT, Map.of());
        assertThat(scorer.score(new RosterBuilder(noneExchanged, true).build()))
                .isEqualTo(scorer.score(new RosterBuilder(none, true).build()));
        // a duty of 12 hours of the last group: 100 percent, weight 100
        long better = (duties(solved, "P1", "AN") - duties(solved, "P4", "AN")) * 12L * 100 * 100;
        assertThat(scorer.score(new RosterBuilder(exchanged, true).build()).softScore()
                - scorer.score(new RosterBuilder(solved, true).build()).softScore()).isEqualTo(better);
    }

    @Test
    void asAPreferenceTheOrderDoesNotWinAgainstTheTargetHours() throws Exception {
        // 31 duties for four people with the same hours: seven or eight each, whoever is first
        for (Map<String, Integer> places : List.of(Map.of("P1", 1, "P2", 2, "P3", 3, "P4", 4),
                Map.of("P1", 4, "P2", 3, "P3", 2, "P4", 1))) {
            PlanningInput solved = solved(order(input(people(4, "AN"), List.of(), List.of()), "AN",
                    PriorityMode.SOFT, places));
            assertThat(all(solved, "AN").values()).as("%s with %s", all(solved, "AN"), places)
                    .allSatisfy(n -> assertThat(n).isBetween(7, 8));
            // who has the one duty less may depend on the other quality rules (blocks weigh more), but where nothing
            // else speaks against it the duty is with the one further up: no handing over makes the plan better
            assertThat(handed(solved, "AN", places, (before, after) -> after.compareTo(before) > 0))
                    .as("%s with %s", all(solved, "AN"), places).isEmpty();
        }
    }

    @Test
    void strictlyTheFirstPersonGetsEveryDutyTheHardRulesAllow() throws Exception {
        Map<String, Integer> places = Map.of("P1", 1, "P2", 2, "P3", 3);
        PlanningInput solved = solved(order(input(people(4, "AN"), List.of(), List.of()), "AN", PriorityMode.HARD,
                places));
        Map<String, Integer> an = all(solved, "AN");
        // far more than the 7 or 8 duties of a quarter; P4 has no place and is last
        assertThat(an.get("P1")).as("%s", an).isGreaterThanOrEqualTo(12);
        assertThat(an.get("P2")).as("%s", an).isGreaterThan(an.get("P3"));
        assertThat(an.get("P4")).as("%s", an).isLessThanOrEqualTo(an.get("P3"));
        assertThat(missed(solved, "AN", places)).isEmpty();
        assertThat(constraint(solved, "areaPriorityFirst").matches()).isEqualTo(31 - an.get("P1"));
        assertThat(constraint(solved, "areaPriority").matches()).isZero();
    }

    @Test
    void strictlyAGroupSharesTheDutiesAndTheOthersFillTheRest() throws Exception {
        // P1 and P2 are one group: their hours decide between them
        Map<String, Integer> places = Map.of("P1", 1, "P2", 1, "P3", 2, "P4", 2);
        PlanningInput solved = solved(order(input(people(4, "AN"), List.of(), List.of()), "AN", PriorityMode.HARD,
                places));
        Map<String, Integer> an = all(solved, "AN");
        assertThat(an.get("P1") + an.get("P2")).as("%s", an).isGreaterThanOrEqualTo(24);
        assertThat(Math.abs(an.get("P1") - an.get("P2"))).as("%s", an).isLessThanOrEqualTo(2);
        assertThat(missed(solved, "AN", places)).isEmpty();
    }

    @Test
    void strictlyTheFirstPersonNeverGoesOverTheLimitOfTheMonth() throws Exception {
        // P1 works 10 hours a week: more than three duties would be over the limit of the month
        List<Person> people = new ArrayList<>(people(4, "AN"));
        people.set(0, person(1, 10, "AN"));
        Map<String, Integer> places = Map.of("P1", 1, "P2", 2, "P3", 3, "P4", 4);
        PlanningInput solved = solved(order(input(people, List.of(), List.of()), "AN", PriorityMode.HARD, places));
        Map<String, Integer> an = all(solved, "AN");
        assertThat(an.get("P1")).as("%s", an).isBetween(1, 3);
        // the next in the order gets what P1 cannot take
        assertThat(an.get("P2")).as("%s", an).isGreaterThanOrEqualTo(12);
        assertThat(missed(solved, "AN", places)).isEmpty();
    }

    @Test
    void strictlyTheFirstPersonGetsNoDutyWithinTheDailyRestNorInAnAbsence() throws Exception {
        // P1 has the night of the 10th (until 07:00 on the 11th) and is on vacation on the 20th and 21st
        List<Person> people = new ArrayList<>(people(4, "AN"));
        people.set(0, person(1, 40, "AN", "NA"));
        List<Absence> absences = List.of(new Absence("P1", MONTH.atDay(20), "U"),
                new Absence("P1", MONTH.atDay(21), "U"));
        List<FixedAssignment> night = List.of(new FixedAssignment("P1", LocalDate.of(2027, 1, 10), "NA-1"));
        Map<String, Integer> places = Map.of("P1", 1, "P2", 2, "P3", 3, "P4", 4);
        PlanningInput solved = solved(order(input(people, absences, night), "AN", PriorityMode.HARD, places));
        for (int day : List.of(10, 11, 20, 21)) {
            assertThat(on(solved, "AN", day)).as("day %d", day).hasSize(1).doesNotContain("P1");
        }
        assertThat(duties(solved, "P1", "AN")).as("%s", all(solved, "AN")).isGreaterThanOrEqualTo(9);
        assertThat(missed(solved, "AN", places)).isEmpty();
    }

    @Test
    void strictlyFixedDutiesAndTheDutiesBeforeFillingGapsStay() throws Exception {
        Map<String, Integer> places = Map.of("P1", 1, "P2", 2, "P3", 3, "P4", 4);
        PlanningInput fixed = order(input(people(4, "AN"), List.of(), List.of(new FixedAssignment("P4",
                MONTH.atDay(5), "AN-1"))), "AN", PriorityMode.HARD, places);
        assertThat(on(solved(fixed), "AN", 5)).containsExactly("P4");

        PlanningInput open = order(input(people(4, "AN"), List.of(), List.of()), "AN", PriorityMode.HARD, places);
        PlanningInput before = TimefoldPlanningFacadeTest.withAssignments(open,
                List.of(new PlanAssignment("P4", MONTH.atDay(5), "AN-1", false, false)));
        SolveProgress gaps = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), before,
                new SolveOptions(1, 600, 0, 60_000, true));
        PlanningInput filled = TimefoldPlanningFacadeTest.withAssignments(open, gaps.assignments());
        assertThat(gaps.hardViolations()).isZero();
        assertThat(on(filled, "AN", 5)).containsExactly("P4");
        assertThat(duties(filled, "P1", "AN")).as("%s", all(filled, "AN")).isGreaterThanOrEqualTo(12);
    }

    @Test
    void onePlaceForEverybodyIsNoOrder() throws Exception {
        PlanningInput input = input(people(4, "AN"), List.of(), List.of());
        PlanningInput same = order(input, "AN", PriorityMode.HARD, Map.of("P1", 1, "P2", 1, "P3", 1, "P4", 1));
        assertThat(solved(same).assignments()).isEqualTo(solved(input).assignments());
        assertThat(constraint(solved(same), "areaPriorityFirst").matches()).isZero();
    }

    /**
     * The plan of the demo month recorded with the solver of 0.60.0, before the order existed. A change of the solver
     * that is meant to change plans removes this test: it has shown what it is for.
     */
    @Test
    void withoutAnOrderTheDemoMonthIsPlannedAsBefore() throws Exception {
        PlanningInput demo = Fixtures.input(Fixtures.DEMO);
        SolveProgress result = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), demo,
                new SolveOptions(1, 900, 0, 60_000));
        String plan = result.score() + " " + java.util.HexFormat.of().formatHex(java.security.MessageDigest
                .getInstance("SHA-256").digest(result.assignments().toString().getBytes("UTF-8")));
        assertThat(plan).isEqualTo("0hard/-4560medium/-12263382soft "
                + "dc8e90b1a2daa16752e01ffab1e1f9070c180001414cda402b0b5ef621c6301b");
    }

    /** Measures, asserts nothing: who gets how many duties by the weight, for the choice of the default. */
    @Test
    void measureTheDutiesByWeight() throws Exception {
        for (int count : List.of(4, 3, 5)) {
            int low = 31 / count;
            for (long weight : List.of(0, 6, 10, 15, 20, 25, 30, 40, 45, 50, 60, 70, 80, 100)) {
                StringBuilder line = new StringBuilder();
                boolean even = true;
                for (boolean forward : List.of(true, false)) {
                    for (long seed : List.of(1L, 2L)) {
                        Map<String, Integer> places = new HashMap<>();
                        for (int i = 1; i <= count; i++) {
                            places.put("P" + i, forward ? i : count + 1 - i);
                        }
                        PlanningInput in = order(input(people(count, "AN"), List.of(), List.of()), "AN",
                                PriorityMode.SOFT, places);
                        in = new PlanningInput(in.dataset(), in.period(),
                                in.rules().withWeights(Map.of("areaPriority", weight)), in.assignments());
                        SolveProgress result = TimefoldPlanningFacadeTest.solve(new TimefoldPlanningFacade(), in,
                                new SolveOptions(seed, 600, 0, 60_000));
                        PlanningInput solved = TimefoldPlanningFacadeTest.withAssignments(in, result.assignments());
                        // from the first of the order to the last
                        List<Integer> duties = new ArrayList<>(all(solved, "AN").values());
                        if (!forward) {
                            java.util.Collections.reverse(duties);
                        }
                        even &= duties.stream().noneMatch(n -> n < low || n > low + 1);
                        line.append(forward ? " to" : " back").append(seed).append('=').append(duties)
                                .append(" hard ").append(result.hardViolations()).append(" better ")
                                .append(handed(solved, "AN", places, (b, a) -> a.compareTo(b) > 0).size());
                    }
                }
                System.out.println("WEIGHT people " + count + " w " + weight + (even ? " even" : " UNEVEN") + line);
            }
        }
    }
}
