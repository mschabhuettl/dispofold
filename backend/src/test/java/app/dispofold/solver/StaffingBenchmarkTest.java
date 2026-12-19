package app.dispofold.solver;

import java.util.Locale;

import app.dispofold.model.ConstraintSummary;
import app.dispofold.model.DemandRule;
import app.dispofold.model.DutyHistory;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.builtin.Moves;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Staffing and lengths of solved synthetic months, one line per month: duty hours over the minimum demand, person
 * hours above the minimum inside the demand, duties of 12 hours and more, duties in a length class new to the person
 * (by the duty history, people with a telling one), the hits of personLengths and overMinimum, the uncovered
 * hours, the block figures and the staffing figures of {@link PlanMetrics} (people far below target, hours above the
 * maximum). Slow, so it only runs with {@code -Dsolver.staffing=true}; {@code -Dsolver.staffing.fixtures} the fixtures
 * (comma separated, a name with {@code +N} gets the maximum minimum + N on every demand rule with a minimum),
 * a name ending in {@code ~thin} gives every third person with a duty history one of only five duties, one ending
 * in {@code ~old} puts each duty history in the month before the planning month and gives every person without
 * duties of 12 hours ten of them eight months before (see {@link #withOldTwelve}), one with {@code ~dips} (also as
 * {@code ~dips~old}) sets the maximum of the windows without one to the minimum in the dips between busier windows
 * and to minimum + 1 elsewhere (see {@link #withFixedDips}), one with {@code ~chain} the maximum equal to the minimum
 * in all windows but the busiest of their area and days (see {@link #withFixedChains}), one with {@code ~busy}
 * more demand (see {@link #withBusierDemand}, before the other two), one with {@code ~long} the maximum equal to the
 * minimum in the windows of 3 hours and more and minimum + 1 in the shorter ones (see {@link #withLongFixed}), one
 * with {@code ~nofix} no duties fixed by hand, one with {@code ~cold} the search from a start plan with gaps (see
 * {@link #coldSolve}), one with {@code ~bound} one more area with people bound to it whose scaled targets lie above
 * its minimum (see {@link BoundArea}, with its own line), each month a line TARGET with the people against the target
 * tolerance and the duties partly outside the demand (see {@link #target}),
 * {@code -Dsolver.staffing.habitMonths} the months of the habits,
 * {@code -Dsolver.staffing.usualLengthPercent} the share of the recent duties that makes a length usual,
 * {@code -Dsolver.staffing.dump} a folder for the assignments of each solved month, {@code -Dsolver.staffing.load}
 * a folder with them to analyse instead of solving, {@code -Dsolver.staffing.drivers=true} what holds the duties
 * above the demand, {@code -Dsolver.staffing.overstaffed=true} whether one change lowers the hours above the
 * maximum, {@code -Dsolver.staffing.twelve=true} what holds the duties of 12 hours and more,
 * {@code -Dsolver.staffing.shorter=true} what keeps each duty from a shorter shift (as the analysis gives it),
 * {@code -Dsolver.staffing.weights=overMinimum:8000,...} weights,
 * {@code -Dsolver.staffing.targetTolerance} the tolerance around the target in hours,
 * {@code -Dsolver.staffing.moves} the move limit (default 1000000, the thoroughness NORMAL),
 * {@code -Dsolver.staffing.seconds} the time limit (default 3600; more for the 10000000 moves of VERY_THOROUGH on a
 * busy machine, so that the move limit ends the search) and {@code -Dsolver.staffing.seed} the seed (default 1).
 */
@EnabledIfSystemProperty(named = "solver.staffing", matches = "true")
class StaffingBenchmarkTest {

    private static final Logger LOG = Logger.getLogger(StaffingBenchmarkTest.class);

    @Test
    void staffing() throws Exception {
        String fixtures = System.getProperty("solver.staffing.fixtures", String.join(",", Fixtures.SMALL,
                Fixtures.SMALL_MARCH, Fixtures.SMALL_OCTOBER, Fixtures.DEMO, Fixtures.USAGE));
        long moves = Long.getLong("solver.staffing.moves", 1_000_000L);
        long seed = Long.getLong("solver.staffing.seed", 1L);
        int seconds = Integer.getInteger("solver.staffing.seconds", 3600);
        for (String name : fixtures.split(",")) {
            String[] parts = name.trim().split("~")[0].split("\\+");
            PlanningInput input = Fixtures.input(parts[0]);
            if (parts.length > 1) {
                input = withMaxPlus(input, Integer.parseInt(parts[1]));
            }
            if (name.trim().endsWith("~thin")) {
                input = withThinHistories(input);
            }
            if (name.trim().endsWith("~old")) {
                input = withOldTwelve(input);
            }
            if (name.contains("~busy")) {
                input = withBusierDemand(input);
            }
            if (name.contains("~dips")) {
                input = withFixedDips(input);
            }
            if (name.contains("~chain")) {
                input = withFixedChains(input);
            }
            if (name.contains("~long")) {
                input = withLongFixed(input);
            }
            if (name.contains("~nofix")) {
                input = withoutFixedDuties(input);
            }
            if (name.contains("~bound")) {
                input = BoundArea.add(input);
            }
            java.util.Map<String, Long> weights = new java.util.HashMap<>();
            for (String pair : System.getProperty("solver.staffing.weights", "").split(",")) {
                if (!pair.isBlank()) {
                    weights.put(pair.split(":")[0].trim(), Long.parseLong(pair.split(":")[1].trim()));
                }
            }
            Integer tolerance = Integer.getInteger("solver.staffing.targetTolerance");
            app.dispofold.model.Rules rules = input.rules().withWeights(weights);
            if (tolerance != null) {
                rules = rules.withTargetToleranceHours(tolerance);
            }
            Integer habitMonths = Integer.getInteger("solver.staffing.habitMonths");
            if (habitMonths != null) {
                rules = rules.withHabitMonths(habitMonths);
            }
            Integer usualLength = Integer.getInteger("solver.staffing.usualLengthPercent");
            if (usualLength != null) {
                rules = rules.withUsualLengthPercent(usualLength);
            }
            input = new PlanningInput(input.dataset(), input.period(), rules, input.assignments());
            // a group with usual lengths set: the people with the largest contracts, the most 12 hours first
            java.util.List<String> group = usualGroup(input, Integer.getInteger("solver.staffing.usualGroup", 20));
            String usualSet = System.getProperty("solver.staffing.usualSet", "");
            if (!usualSet.isBlank()) {
                java.util.List<Integer> set = java.util.Arrays.stream(usualSet.split("_")).map(Integer::valueOf).toList();
                app.dispofold.model.Dataset d = input.dataset();
                input = new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                        d.shifts(), d.demand(), d.holidays(), d.absenceTypes(), d.people().stream()
                                .map(p -> group.contains(p.id()) ? p.withUsualLengths(set) : p).toList(),
                        d.restrictions(), d.history(), d.periods()), input.period(), input.rules(), input.assignments());
            }
            TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                    .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
            String load = System.getProperty("solver.staffing.load");
            SolveProgress result;
            if (load != null) {
                // a month solved before: its assignments only, no solve
                java.util.List<app.dispofold.model.PlanAssignment> assignments = java.util.List.of(mapper.readValue(
                        java.nio.file.Path.of(load, name.trim() + ".json").toFile(),
                        app.dispofold.model.PlanAssignment[].class));
                result = new SolveProgress(null, 0, 0, true, assignments);
            } else if (name.contains("~cold")) {
                result = coldSolve(input, new SolveOptions(seed, seconds, 0, moves));
            } else {
                java.util.concurrent.CompletableFuture<SolveProgress> done = new java.util.concurrent.CompletableFuture<>();
                facade.solve(input, new SolveOptions(seed, seconds, 0, moves), p -> {
                    if (p.finished()) {
                        done.complete(p);
                    }
                }, done::completeExceptionally);
                result = done.get(seconds + 400L, java.util.concurrent.TimeUnit.SECONDS);
            }
            PlanningInput solved = TimefoldPlanningFacadeTest.withAssignments(input, result.assignments());
            String dump = System.getProperty("solver.staffing.dump");
            if (dump != null) {
                mapper.writeValue(java.nio.file.Path.of(dump, name.trim() + ".json").toFile(), result.assignments());
            }
            if (Boolean.getBoolean("solver.staffing.twelve")) {
                LOG.infof("TWELVE %s: %s", name.trim(), twelve(solved));
            }
            if (Boolean.getBoolean("solver.staffing.shorter")) {
                LOG.infof("SHORTER %s: %s", name.trim(), mapper.writeValueAsString(facade.shorter(solved)));
            }
            if (Boolean.getBoolean("solver.staffing.drivers")) {
                LOG.infof("DRIVERS %s: %s", name.trim(), drivers(solved));
            }
            if (Boolean.getBoolean("solver.staffing.overstaffed")) {
                LOG.infof("OVERSTAFFED %s: %s", name.trim(), overstaffed(solved));
            }
            if (name.contains("~bound")) {
                LOG.infof("BOUND %s moves %d seed %d: %s", name.trim(), moves, seed, BoundArea.report(solved));
            }
            LOG.infof("TARGET %s moves %d seed %d: %s", name.trim(), moves, seed, target(solved));
            LOG.infof("GROUP %s seed %d set %s: %s", name.trim(), seed, usualSet.isBlank() ? "none" : usualSet,
                    groupLine(solved, facade.analyze(solved), group));
            LOG.infof("STAFFING %s moves %d seed %d weights %s tolerance %s habit months %s usual length %s:"
                    + " %s; %s; %s, wall %d s", name.trim(), moves, seed, weights, tolerance, habitMonths, usualLength,
                    line(solved, facade.analyze(solved)),
                    PlanMetrics.of(input, result.assignments()), PlanMetrics.staffing(solved),
                    result.elapsedMillis() / 1000);
        }
    }

    /** The people with a duty history, by weekly hours and then by their share of 12-hour duties, the first n. */
    static java.util.List<String> usualGroup(PlanningInput input, int n) {
        return input.dataset().people().stream().filter(p -> p.dutyHistory() != null && p.dutyHistory().duties() > 0)
                .sorted(java.util.Comparator.comparingDouble((app.dispofold.model.Person p) -> -p.weeklyHours())
                        .thenComparingDouble(p -> -twelveShare(p.dutyHistory()))
                        .thenComparing(app.dispofold.model.Person::id))
                .limit(n).map(app.dispofold.model.Person::id).toList();
    }

    static double twelveShare(DutyHistory h) {
        int twelve = 0;
        for (java.util.Map.Entry<String, Integer> e : h.hoursOrEmpty().entrySet()) {
            if (Double.parseDouble(e.getKey()) >= 12) {
                twelve += e.getValue();
            }
        }
        return (double) twelve / Math.max(1, h.duties());
    }

    /**
     * The group's duties by length class (under 8, 8-10, 10-12, 12+), its hours against the target and the scaled
     * target (mean, smallest), its nights per person against the others', and the duties of 12 hours and more of the
     * others.
     */
    static String groupLine(PlanningInput solved, app.dispofold.model.PlanAnalysis analysis,
            java.util.List<String> group) {
        java.util.Map<String, Integer> minutes = new java.util.HashMap<>();
        for (app.dispofold.model.ShiftType t : solved.dataset().shifts()) {
            int m = (int) java.time.Duration.between(t.start(), t.end()).toMinutes();
            minutes.put(t.id(), m <= 0 ? m + 1440 : m);
        }
        int[] classes = new int[4];
        int othersTwelve = 0;
        for (app.dispofold.model.PlanAssignment a : solved.assignments()) {
            Integer m = minutes.get(a.shiftId());
            if (m == null || !a.date().getMonth().equals(solved.period().month().getMonth())) {
                continue;
            }
            int c = DutyHistory.lengthClass(m);
            if (group.contains(a.personId())) {
                classes[c]++;
            } else if (c == 3) {
                othersTwelve++;
            }
        }
        double sumT = 0, minT = Double.MAX_VALUE, sumS = 0, minS = Double.MAX_VALUE, nightsG = 0, nightsO = 0;
        int g = 0, o = 0;
        for (app.dispofold.model.PersonStats p : analysis.people()) {
            double have = p.plannedHours() + p.creditedHours();
            if (group.contains(p.personId())) {
                g++;
                sumT += have - p.targetHours();
                minT = Math.min(minT, have - p.targetHours());
                sumS += have - p.scaledGoalHours();
                minS = Math.min(minS, have - p.scaledGoalHours());
                nightsG += p.nights();
            } else {
                o++;
                nightsO += p.nights();
            }
        }
        return String.format(java.util.Locale.ROOT, "people %d, duties <8 %d, 8-10 %d, 10-12 %d, 12+ %d, "
                + "hours against target mean %.1f smallest %.1f, against scaled target mean %.1f smallest %.1f, "
                + "nights per person %.2f (others %.2f), 12+ of the others %d", g, classes[0], classes[1], classes[2],
                classes[3], sumT / Math.max(1, g), minT, sumS / Math.max(1, g), minS, nightsG / Math.max(1, g),
                nightsO / Math.max(1, o), othersTwelve);
    }

    /**
     * The people against the target tolerance under the scaled target (more than it under, the smallest deviation of
     * those inside it, those inside it less than 1 hour from its edge) and the duties of the month that lie partly
     * outside every demand section of their area, with those hours.
     */
    static String target(PlanningInput solved) {
        Roster roster = new RosterBuilder(solved, true).build();
        java.util.Map<Staff, Long> counted = new java.util.HashMap<>();
        long partly = 0;
        long outside = 0;
        for (DutyCell c : roster.getCells()) {
            if (!c.isInMonth()) {
                continue;
            }
            counted.merge(c.getStaff(), (long) c.getCountedMinutes(), Long::sum);
            if (c.isWork() && !c.getShift().isCompRest()) {
                long covered = 0;
                for (DemandSegment g : roster.getSegments()) {
                    if (g.areaId().equals(c.getAreaId()) && g.start() < c.getEnd() && g.end() > c.getStart()) {
                        covered += Math.min(c.getEnd(), g.end()) - Math.max(c.getStart(), g.start());
                    }
                }
                if (covered < c.getDurationMinutes()) {
                    partly++;
                    outside += c.getDurationMinutes() - covered;
                }
            }
        }
        long beyond = 0;
        long near = 0;
        Long smallest = null;
        for (Staff s : roster.getStaff()) {
            long deviation = counted.getOrDefault(s, 0L) - s.getScaledTargetMinutes();
            if (deviation < -s.getTargetToleranceMinutes()) {
                beyond++;
                continue;
            }
            if (deviation < 60 - s.getTargetToleranceMinutes()) {
                near++;
            }
            smallest = smallest == null ? deviation : Math.min(smallest, deviation);
        }
        return String.format(Locale.ROOT, "more than the tolerance under the scaled target %d, smallest deviation"
                + " inside the tolerance %+.2f h, inside it less than 1 h from its edge %d, duties partly outside the"
                + " demand %d (%.1f h outside)", beyond, smallest == null ? 0 : smallest / 60.0, near, partly,
                outside / 60.0);
    }

    /**
     * What keeps the duties above the minimum in the plan: every duty of the month (not pinned) whose removal opens no
     * gap, removed alone, and per soft rule the sum of what removing them costs (positive: the rule holds such duties
     * in the plan) and how many of them it holds.
     */
    static String drivers(PlanningInput solved) {
        Roster roster = new RosterBuilder(solved, true).build();
        ScoreExplainer explainer = new ScoreExplainer();
        ScoreExplainer.Explanation base = explainer.explain(roster);
        java.util.Map<String, Long> cost = new java.util.TreeMap<>();
        java.util.Map<String, Integer> holding = new java.util.TreeMap<>();
        int removable = 0;
        long minutes = 0;
        long net = 0;
        long uncovered = -base.score().mediumScore() / ConstraintCatalog.DEMAND_WEIGHT;
        for (DutyCell c : roster.getCells()) {
            if (!c.isInMonth() || !c.isWork() || c.isPinned()) {
                continue;
            }
            ShiftOption shift = c.getShift();
            int length = c.getDurationMinutes();
            c.setShift(null);
            // the score alone first: only a duty whose removal opens no gap and breaks no rule is explained
            ai.timefold.solver.core.api.score.HardMediumSoftScore score = explainer.score(roster);
            ScoreExplainer.Explanation without = score.hardScore() < base.score().hardScore()
                    || -score.mediumScore() / ConstraintCatalog.DEMAND_WEIGHT > uncovered ? null
                    : explainer.explain(roster);
            c.setShift(shift);
            if (without == null) {
                continue;
            }
            removable++;
            minutes += length;
            net += base.score().softScore() - without.score().softScore();
            for (app.dispofold.model.ConstraintInfo info : ConstraintCatalog.ALL) {
                long delta = base.total(info.id()).score().softScore() - without.total(info.id()).score().softScore();
                if (delta != 0) {
                    cost.merge(info.id(), delta, Long::sum);
                    if (delta > 0) {
                        holding.merge(info.id(), 1, Integer::sum);
                    }
                }
            }
        }
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT,
                "%d duties (%.0f h) removable without a gap, what removing each alone costs summed %d (soft); by rule:",
                removable, minutes / 60.0, net));
        cost.entrySet().stream().sorted(java.util.Map.Entry.comparingByValue(java.util.Comparator.reverseOrder()))
                .forEach(e -> b.append(String.format(Locale.ROOT, " %s %+d (holds %d)", e.getKey(), e.getValue(),
                        holding.getOrDefault(e.getKey(), 0))));
        return b.toString();
    }

    /**
     * Every third person with a duty history keeps only five duties of it, on the shift with the most duties and its
     * length: a history below the minimum of 10, as after an entry.
     */
    static PlanningInput withThinHistories(PlanningInput input) {
        app.dispofold.model.Dataset d = input.dataset();
        java.util.Map<String, Integer> minutes = new java.util.HashMap<>();
        for (app.dispofold.model.ShiftType t : d.shifts()) {
            int from = t.start().toSecondOfDay() / 60;
            int to = t.end().toSecondOfDay() / 60;
            minutes.put(t.id(), to > from ? to - from : to + 24 * 60 - from);
        }
        java.util.concurrent.atomic.AtomicInteger index = new java.util.concurrent.atomic.AtomicInteger();
        java.util.List<app.dispofold.model.Person> people = d.people().stream().map(p -> {
            DutyHistory h = p.dutyHistory();
            if (h == null || index.getAndIncrement() % 3 != 0) {
                return p;
            }
            String top = h.shiftsOrEmpty().entrySet().stream().filter(e -> minutes.containsKey(e.getKey()))
                    .max(java.util.Map.Entry.<String, Integer>comparingByValue()
                            .thenComparing(java.util.Map.Entry.comparingByKey()))
                    .map(java.util.Map.Entry::getKey).orElse(null);
            if (top == null) {
                return p;
            }
            String hours = new java.math.BigDecimal(minutes.get(top)).divide(new java.math.BigDecimal(60), 2,
                    java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            return p.withDutyHistory(new DutyHistory(java.util.Map.of(top, 5), java.util.Map.of(hours, 5)));
        }).toList();
        return new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                d.shifts(), d.demand(), d.holidays(), d.absenceTypes(), people, d.restrictions(), d.history(),
                d.periods()), input.period(), input.rules(), input.assignments());
    }

    /**
     * The duty histories by month, with old duties of 12 hours: each history (counted over the months before the
     * planning month) in the month before it, and every person whose history has no duty of 12 hours or more gets ten
     * on the most used such shift of their areas (by its share in the history) eight months before the planning
     * month, as somebody who did 12-hour duties a while ago. The rules see them with the months of the habits 9 to 12
     * and not with the default 4.
     */
    static PlanningInput withOldTwelve(PlanningInput input) {
        app.dispofold.model.Dataset d = input.dataset();
        java.time.YearMonth month = input.period().month();
        String before = month.minusMonths(1).toString();
        String old = month.minusMonths(8).toString();
        java.util.List<app.dispofold.model.Person> people = d.people().stream().map(p -> {
            DutyHistory h = p.dutyHistory();
            if (h == null) {
                return p;
            }
            java.util.Map<String, DutyHistory> months = new java.util.TreeMap<>();
            months.put(before, new DutyHistory(h.shifts(), h.hours()));
            boolean twelve = h.lengthClasses().contains(3);
            app.dispofold.model.ShiftType longest = d.shifts().stream()
                    .filter(t -> p.areaIds().contains(t.areaId()) && t.usage() != null && t.usage() > 0
                            && minutes(t) >= 720)
                    .max(java.util.Comparator.comparing(app.dispofold.model.ShiftType::usage)
                            .thenComparing(app.dispofold.model.ShiftType::id, java.util.Comparator.reverseOrder()))
                    .orElse(null);
            if (twelve || longest == null) {
                return p.withDutyHistory(new DutyHistory(h.shifts(), h.hours(), months));
            }
            String hours = new java.math.BigDecimal(minutes(longest)).divide(new java.math.BigDecimal(60), 2,
                    java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
            months.put(old, new DutyHistory(java.util.Map.of(longest.id(), 10), java.util.Map.of(hours, 10)));
            java.util.Map<String, Integer> shifts = new java.util.TreeMap<>(h.shifts());
            shifts.merge(longest.id(), 10, Integer::sum);
            java.util.Map<String, Integer> lengths = new java.util.TreeMap<>(h.hours());
            lengths.merge(hours, 10, Integer::sum);
            return p.withDutyHistory(new DutyHistory(shifts, lengths, months));
        }).toList();
        return new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                d.shifts(), d.demand(), d.holidays(), d.absenceTypes(), people, d.restrictions(), d.history(),
                d.periods()), input.period(), input.rules(), input.assignments());
    }

    private static int minutes(app.dispofold.model.ShiftType t) {
        int from = t.start().toSecondOfDay() / 60;
        int to = t.end().toSecondOfDay() / 60;
        return to > from ? to - from : to + 24 * 60 - from;
    }

    /**
     * What holds the person hours above the maximum (overstaffing): the duties of the month (not pinned) in a
     * segment above its maximum, and of them the ones where one change of the cell (another shift or free) lowers
     * the medium score without breaking a rule (the search missed it), with the overstaffed person hours that best
     * change saves summed.
     */
    static String overstaffed(PlanningInput solved) {
        Roster roster = new RosterBuilder(solved, true).build();
        ai.timefold.solver.core.impl.score.director.ScoreDirectorFactory<Roster, HardMediumSoftScore> factory =
                ((ai.timefold.solver.core.impl.solver.DefaultSolverFactory<Roster>) ai.timefold.solver.core.api.solver
                        .SolverFactory.<Roster>create(SolverSetup.config(new SolveOptions(0, 1, 0, 0),
                                ai.timefold.solver.core.config.solver.EnvironmentMode.PHASE_ASSERT)))
                        .getScoreDirectorFactory();
        java.util.Map<DemandSegment, Long> planned = new java.util.HashMap<>();
        for (DemandSegment s : roster.getSegments()) {
            planned.put(s, roster.getCells().stream().filter(c -> c.isWork() && c.getAreaId().equals(s.areaId())
                    && c.getStart() < s.end() && c.getEnd() > s.start()).count());
        }
        long overMinutes = planned.entrySet().stream()
                .mapToLong(e -> Math.max(0, e.getValue() - e.getKey().upper()) * e.getKey().minutes()).sum();
        int duties = 0;
        int better = 0;
        long saved = 0;
        try (ai.timefold.solver.core.impl.score.director.AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director
                = factory.createScoreDirectorBuilder().build()) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore base = director.calculateScore().raw();
            for (DutyCell c : roster.getCells()) {
                if (!c.isInMonth() || c.isPinned() || !c.isWork() || planned.entrySet().stream().noneMatch(e ->
                        e.getValue() > e.getKey().upper() && e.getKey().areaId().equals(c.getAreaId())
                                && e.getKey().start() < c.getEnd() && e.getKey().end() > c.getStart())) {
                    continue;
                }
                duties++;
                long best = 0;
                java.util.List<ShiftOption> options = new java.util.ArrayList<>(c.getOptions());
                options.add(null);
                for (ShiftOption o : options) {
                    if (o == c.getShift()) {
                        continue;
                    }
                    HardMediumSoftScore score = director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, c, o),
                            false).raw();
                    if (score.hardScore() >= base.hardScore() && score.mediumScore() > base.mediumScore()) {
                        best = Math.max(best, score.mediumScore() - base.mediumScore());
                    }
                }
                better += best > 0 ? 1 : 0;
                saved += best;
            }
        }
        return String.format(Locale.ROOT, "%.0f person hours above the maximum, %d duties (not pinned) in them, %d of"
                + " them with one change that lowers the medium score without breaking a rule (saving %.0f person"
                + " hours of medium summed)", overMinutes / 60.0, duties, better, saved / 60.0);
    }

    /**
     * What holds the duties of 12 hours and more (in the month, not pinned): for each, the best way without it at
     * the same hard and medium score (no new gap, no more overstaffing): a shorter shift of the area on the same cell
     * (replace), or a shorter one there from the duty's start and a second shorter one to its end for one of the five
     * people free that day who take it best (split). Per soft rule the sum of what the best ways cost (positive: the rule holds the 12-hour
     * duties) and at how many duties it costs; how many have no such way at all, and how many a better one than the
     * plan (the search missed it).
     */
    static String twelve(PlanningInput solved) {
        Roster roster = new RosterBuilder(solved, true).build();
        ai.timefold.solver.core.impl.score.director.ScoreDirectorFactory<Roster, HardMediumSoftScore> factory =
                ((ai.timefold.solver.core.impl.solver.DefaultSolverFactory<Roster>) ai.timefold.solver.core.api.solver
                        .SolverFactory.<Roster>create(SolverSetup.config(new SolveOptions(0, 1, 0, 0),
                                ai.timefold.solver.core.config.solver.EnvironmentMode.PHASE_ASSERT)))
                        .getScoreDirectorFactory();
        java.util.Map<String, Long> cost = new java.util.TreeMap<>();
        java.util.Map<String, Integer> holding = new java.util.TreeMap<>();
        int duties = 0;
        int none = 0;
        int better = 0;
        int replaced = 0;
        long net = 0;
        try (ai.timefold.solver.core.impl.score.director.AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director
                = factory.createScoreDirectorBuilder()
                .withConstraintMatchPolicy(ai.timefold.solver.core.impl.score.constraint.ConstraintMatchPolicy
                        .ENABLED_WITHOUT_INDICTMENTS).build()) {
            director.setWorkingSolution(roster);
            HardMediumSoftScore base = director.calculateScore().raw();
            java.util.Map<String, Long> baseTotals = totals(director);
            java.util.Map<java.time.LocalDate, java.util.List<DutyCell>> free = new java.util.HashMap<>();
            for (DutyCell f : roster.getCells()) {
                if (f.isInMonth() && !f.isPinned() && f.getShift() == null) {
                    free.computeIfAbsent(f.getDate(), k -> new java.util.ArrayList<>()).add(f);
                }
            }
            for (DutyCell c : roster.getCells()) {
                if (!c.isInMonth() || c.isPinned() || !c.isWork() || c.getShift().getDurationMinutes() < 720) {
                    continue;
                }
                duties++;
                ShiftOption now = c.getShift();
                long from = c.startOf(now);
                long until = c.endOf(now);
                java.util.List<ShiftOption> shorter = c.getOptions().stream().filter(o -> !o.isCompRest()
                        && o.getAreaId().equals(now.getAreaId()) && o.getDurationMinutes() < 720
                        && c.endOf(o) > from && c.startOf(o) < until).toList();
                Move<Roster> best = null;
                HardMediumSoftScore bestScore = null;
                boolean bestReplace = false;
                java.util.Map<ShiftOption, java.util.List<DutyCell>> takers = new java.util.HashMap<>();
                for (ShiftOption a : shorter) {
                    Move<Roster> change = Moves.change(MergeMoves.SHIFT, c, a);
                    HardMediumSoftScore score = director.executeTemporaryMove(change, false).raw();
                    if (keeps(score, base) && (bestScore == null || score.compareTo(bestScore) > 0)) {
                        best = change;
                        bestScore = score;
                        bestReplace = true;
                    }
                    // the first part starts with the duty, the second ends with it, without a hole between them
                    if (c.startOf(a) != from) {
                        continue;
                    }
                    for (ShiftOption b : shorter) {
                        if (b == a || c.endOf(b) != until || c.startOf(b) > c.endOf(a)) {
                            continue;
                        }
                        for (DutyCell f : takers.computeIfAbsent(b, x -> takers(director, free.getOrDefault(
                                c.getDate(), java.util.List.of()), x))) {
                            Move<Roster> split = Moves.compose(change, Moves.change(MergeMoves.SHIFT, f, b));
                            HardMediumSoftScore both = director.executeTemporaryMove(split, false).raw();
                            if (keeps(both, base) && (bestScore == null || both.compareTo(bestScore) > 0)) {
                                best = split;
                                bestScore = both;
                                bestReplace = false;
                            }
                        }
                    }
                }
                if (best == null) {
                    none++;
                    continue;
                }
                replaced += bestReplace ? 1 : 0;
                long delta = base.softScore() - bestScore.softScore();
                net += delta;
                better += delta < 0 ? 1 : 0;
                java.util.Map<String, Long> after = new java.util.HashMap<>();
                director.executeTemporaryMove(best, view -> after.putAll(totals(director)), false);
                java.util.Set<String> ids = new java.util.HashSet<>(baseTotals.keySet());
                ids.addAll(after.keySet());
                for (String id : ids) {
                    long d = baseTotals.getOrDefault(id, 0L) - after.getOrDefault(id, 0L);
                    if (d != 0) {
                        cost.merge(id, d, Long::sum);
                        if (d > 0) {
                            holding.merge(id, 1, Integer::sum);
                        }
                    }
                }
            }
        }
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "%d duties of 12 h and more, %d without a way"
                + " at the same hard and medium score, %d at best replaced by a shorter one and %d split, %d of them"
                + " better than the plan; what the best ways cost summed %d (soft); by rule:", duties, none, replaced,
                duties - none - replaced, better, net));
        cost.entrySet().stream().sorted(java.util.Map.Entry.comparingByValue(java.util.Comparator.reverseOrder()))
                .forEach(e -> b.append(String.format(Locale.ROOT, " %s %+d (holds %d)", e.getKey(), e.getValue(),
                        holding.getOrDefault(e.getKey(), 0))));
        return b.toString();
    }

    /** The five free cells of the day that take this shift best on their own (by the score), for the split. */
    private static java.util.List<DutyCell> takers(
            ai.timefold.solver.core.impl.score.director.AbstractScoreDirector<Roster, HardMediumSoftScore, ?> director,
            java.util.List<DutyCell> free, ShiftOption shift) {
        java.util.Map<DutyCell, HardMediumSoftScore> scores = new java.util.HashMap<>();
        for (DutyCell f : free) {
            if (f.getOptions().contains(shift)) {
                scores.put(f, director.executeTemporaryMove(Moves.change(MergeMoves.SHIFT, f, shift), false).raw());
            }
        }
        return free.stream().filter(scores::containsKey).sorted(java.util.Comparator.comparing(scores::get,
                java.util.Comparator.reverseOrder())).limit(5).toList();
    }

    /** Neither a broken rule nor a gap nor more overstaffing than before. */
    private static boolean keeps(HardMediumSoftScore score, HardMediumSoftScore base) {
        return score.hardScore() >= base.hardScore() && score.mediumScore() >= base.mediumScore();
    }

    /** The soft score of each rule. */
    private static java.util.Map<String, Long> totals(
            ai.timefold.solver.core.impl.score.director.InnerScoreDirector<Roster, HardMediumSoftScore> director) {
        java.util.Map<String, Long> totals = new java.util.HashMap<>();
        director.getConstraintMatchTotalMap().forEach((ref, total) -> totals.put(ref.id(),
                total.getScore().softScore()));
        return totals;
    }

    /**
     * Fixed dips between busier windows: a demand rule with a minimum and without a maximum gets the maximum equal to
     * its minimum when a window of its area on the same days that ends where it starts or starts where it ends needs
     * more and none needs less (the dips, such as the evening between two busier windows or the night); every other
     * such rule gets the maximum minimum + 1. Long shifts that cover a busier window then reach into a dip, where a person too
     * many is overstaffing.
     */
    static PlanningInput withFixedDips(PlanningInput input) {
        app.dispofold.model.Dataset d = input.dataset();
        java.util.List<DemandRule> demand = d.demand().stream().map(x -> {
            if (x.min() <= 0 || x.max() != null) {
                return x;
            }
            java.util.List<DemandRule> next = d.demand().stream().filter(y -> y != x
                    && y.areaId().equals(x.areaId()) && java.util.Objects.equals(y.days(), x.days())
                    && java.util.Objects.equals(y.date(), x.date())
                    && (y.to().equals(x.from()) || y.from().equals(x.to()))).toList();
            boolean dip = next.stream().anyMatch(y -> y.min() > x.min())
                    && next.stream().noneMatch(y -> y.min() < x.min());
            return new DemandRule(x.areaId(), x.days(), x.date(), x.from(), x.to(), x.min(),
                    dip ? x.min() : x.min() + 1);
        }).toList();
        return new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                d.shifts(), demand, d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(),
                d.periods()), input.period(), input.rules(), input.assignments());
    }

    /**
     * The search from the start plan ({@link InitialRoster#fill}) with every fourth of its duties taken out again, so
     * the local search first closes gaps itself, as on data where the start plan leaves many.
     */
    static SolveProgress coldSolve(PlanningInput input, SolveOptions options) {
        Roster roster = new RosterBuilder(input, false, false).build();
        InitialRoster.fill(roster);
        int n = 0;
        for (DutyCell c : roster.getCells()) {
            if (!c.isPinned() && c.isInMonth() && c.isWork() && n++ % 4 == 3) {
                c.setShift(null);
            }
        }
        ai.timefold.solver.core.api.solver.Solver<Roster> solver = ai.timefold.solver.core.api.solver.SolverFactory
                .<Roster>create(SolverSetup.config(options,
                        ai.timefold.solver.core.config.solver.EnvironmentMode.PHASE_ASSERT,
                        SolverSetup.swapsFindPartners(roster), RestaffMoves.applies(roster)))
                .buildSolver();
        MoveCounts counts = new MoveCounts();
        roster.setMoveCounts(counts);
        ((ai.timefold.solver.core.impl.solver.DefaultSolver<Roster>) solver).addPhaseLifecycleListener(counts);
        long started = System.currentTimeMillis();
        Roster best = solver.solve(roster);
        int filled = TargetFill.fill(best, new ScoreExplainer());
        LOG.infof("Solved from a start plan with gaps: %s; moves %s; duties given for the target %d", best.getScore(),
                counts, filled);
        return new SolveProgress(best.getScore().toString(), 0, System.currentTimeMillis() - started, true,
                RosterAnalyzer.assignments(best));
    }

    /**
     * More demand: every minimum of a demand rule times {@code -Dsolver.staffing.busy} percent (default 110),
     * rounded, so that few people of an area are free on a day.
     */
    static PlanningInput withBusierDemand(PlanningInput input) {
        app.dispofold.model.Dataset d = input.dataset();
        int percent = Integer.getInteger("solver.staffing.busy", 110);
        java.util.List<DemandRule> demand = d.demand().stream().map(x -> {
            if (x.min() <= 0) {
                return x;
            }
            int min = (x.min() * percent + 50) / 100;
            return new DemandRule(x.areaId(), x.days(), x.date(), x.from(), x.to(), min,
                    x.max() == null ? null : Math.max(x.max(), min));
        }).toList();
        return new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                d.shifts(), demand, d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(),
                d.periods()), input.period(), input.rules(), input.assignments());
    }

    /**
     * Fixed windows in a row: of the demand rules with a minimum and without a maximum, the ones with the highest
     * minimum of their area on the same days get the maximum minimum + 1, all others the maximum equal to the minimum.
     * A long duty that covers the busiest window then runs through several fixed ones, and every area with more than
     * one window has both kinds.
     */
    static PlanningInput withFixedChains(PlanningInput input) {
        app.dispofold.model.Dataset d = input.dataset();
        java.util.List<DemandRule> demand = d.demand().stream().map(x -> {
            if (x.min() <= 0 || x.max() != null) {
                return x;
            }
            int peak = d.demand().stream().filter(y -> y.areaId().equals(x.areaId())
                    && java.util.Objects.equals(y.days(), x.days()) && java.util.Objects.equals(y.date(), x.date()))
                    .mapToInt(DemandRule::min).max().orElse(x.min());
            return new DemandRule(x.areaId(), x.days(), x.date(), x.from(), x.to(), x.min(),
                    x.min() == peak ? x.min() + 1 : x.min());
        }).toList();
        return new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                d.shifts(), demand, d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(),
                d.periods()), input.period(), input.rules(), input.assignments());
    }

    /**
     * Long fixed windows: a demand rule with a minimum and without a maximum gets the maximum equal to its minimum when
     * it lasts 3 hours or more, else the maximum minimum + 1, so that the overstaffing a long duty leaves sits in long
     * windows.
     */
    static PlanningInput withLongFixed(PlanningInput input) {
        app.dispofold.model.Dataset d = input.dataset();
        java.util.List<DemandRule> demand = d.demand().stream().map(x -> {
            if (x.min() <= 0 || x.max() != null) {
                return x;
            }
            long minutes = java.time.Duration.between(x.from(), x.to()).toMinutes();
            if (minutes <= 0) {
                minutes += 24 * 60;
            }
            return new DemandRule(x.areaId(), x.days(), x.date(), x.from(), x.to(), x.min(),
                    minutes >= 180 ? x.min() : x.min() + 1);
        }).toList();
        return new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                d.shifts(), demand, d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(),
                d.periods()), input.period(), input.rules(), input.assignments());
    }

    /** The month without duties fixed by hand. */
    static PlanningInput withoutFixedDuties(PlanningInput input) {
        app.dispofold.model.Period p = input.period();
        return new PlanningInput(input.dataset(), new app.dispofold.model.Period(p.month(), p.absences(), p.wishes(),
                java.util.List.of(), p.previousDuties()), input.rules(), input.assignments());
    }

    /** Every demand rule with a minimum gets the maximum minimum + n. */
    static PlanningInput withMaxPlus(PlanningInput input, int n) {
        app.dispofold.model.Dataset d = input.dataset();
        return new PlanningInput(new app.dispofold.model.Dataset(d.format(), d.version(), d.source(), d.areas(),
                d.shifts(), d.demand().stream().map(x -> new DemandRule(x.areaId(), x.days(), x.date(), x.from(),
                        x.to(), x.min(), x.min() > 0 ? x.min() + n : x.max())).toList(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods()),
                input.period(), input.rules(), input.assignments());
    }

    /** The figures of a solved input with its analysis. */
    static String line(PlanningInput solved, PlanAnalysis analysis) {
        Roster roster = new RosterBuilder(solved, true).build();
        long required = 0;
        long between = 0;
        long overUpper = 0;
        for (DemandSegment s : roster.getSegments()) {
            required += s.required() * s.minutes();
            long n = roster.getCells().stream().filter(c -> c.isWork() && c.getAreaId().equals(s.areaId())
                    && c.getStart() < s.end() && c.getEnd() > s.start()).count();
            between += Math.max(0, Math.min(n, s.upper()) - s.required()) * s.minutes();
            overUpper += Math.max(0, n - s.upper()) * s.minutes();
        }
        long planned = 0;
        long outside = 0;
        int duties = 0;
        int twelve = 0;
        int newLength = 0;
        int newLengthReal = 0;
        int withHistory = 0;
        int newLengthThin = 0;
        int longerThin = 0;
        int twelveTelling = 0;
        double twelveByHistory = 0;
        int twelveRare = 0;
        // against the habits of the default months, whatever months the rules of the run had
        int twelveNotRecent = 0;
        int newShiftRecent = 0;
        int withRecent = 0;
        // in a length class with under the default share of the duties of those months, whatever share the run had
        int rareLengthRecent = 0;
        java.util.Map<String, DutyHistory> histories = new java.util.HashMap<>();
        solved.dataset().people().forEach(p -> {
            if (p.dutyHistory() != null) {
                histories.put(p.id(), p.dutyHistory());
            }
        });
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth() && c.isWork()) {
                planned += c.getDurationMinutes();
                duties++;
                twelve += c.getShift().getDurationMinutes() >= 720 ? 1 : 0;
                // the minutes of the duty in no demand window of its area
                long inside = 0;
                for (DemandSegment s : roster.getSegments()) {
                    if (s.areaId().equals(c.getAreaId())) {
                        inside += Math.max(0, Math.min(s.end(), c.getEnd()) - Math.max(s.start(), c.getStart()));
                    }
                }
                outside += c.getDurationMinutes() - inside;
                DutyHistory h = histories.get(c.getStaff().getId());
                DutyHistory recent = h == null ? null
                        : h.recent(solved.period().month(), app.dispofold.model.Rules.DEFAULT_HABIT_MONTHS);
                if (recent != null && recent.telling()) {
                    withRecent++;
                    twelveNotRecent += c.getShift().getDurationMinutes() >= 720 && !recent.lengthClasses().contains(3)
                            ? 1 : 0;
                    newShiftRecent += recent.shiftsOrEmpty().getOrDefault(c.getShift().getId(), 0) == 0 ? 1 : 0;
                    rareLengthRecent += recent.lengthClasses(app.dispofold.model.Rules.DEFAULT_USUAL_LENGTH_PERCENT)
                            .contains(DutyHistory.lengthClass(c.getShift().getDurationMinutes())) ? 0 : 1;
                }
                if (h != null && h.telling()) {
                    withHistory++;
                    double share = twelveShare(h);
                    boolean long12 = c.getShift().getDurationMinutes() >= 720;
                    twelveTelling += long12 ? 1 : 0;
                    twelveByHistory += share;
                    twelveRare += long12 && share < 0.25 ? 1 : 0;
                    // as the rule (the shift's length) and as PlanMetrics (the real minutes of the day)
                    newLength += h.lengthClasses().contains(DutyHistory.lengthClass(c.getShift().getDurationMinutes()))
                            ? 0 : 1;
                    newLengthReal += h.lengthClasses().contains(DutyHistory.lengthClass(c.getDurationMinutes()))
                            ? 0 : 1;
                } else if (h != null && h.duties() > 0) {
                    int length = DutyHistory.lengthClass(c.getShift().getDurationMinutes());
                    newLengthThin += h.lengthClasses().contains(length) ? 0 : 1;
                    longerThin += length > h.lengthClasses().stream().mapToInt(Integer::intValue).max().orElse(-1)
                            ? 1 : 0;
                }
            }
        }
        return String.format(Locale.ROOT, "duty hours over minimum %+.1f %% (between minimum and maximum %+.1f %%,"
                + " above maximum %+.1f %%, outside demand %+.1f %%; minimum %.0f h), duties %d, 12 h and more %d,"
                + " new length class %d of %d (by real minutes %d), with a history below the minimum %d (longer than ever %d),"
                + " 12 h of people with a telling history %d (by their history shares %.0f, of people with under a"
                + " quarter of 12 h in it %d), against the last %d months of the histories: 12 h to people without"
                + " 12 h in them %d, on a shift new to the person %d of %d, in a length under %d %% of them %d,"
                + " personLengths hits %d, overMinimum %d h,"
                + " uncovered %.1f h, gaps %d, hard %d, score %s",
                100.0 * (planned - required) / required, 100.0 * between / required, 100.0 * overUpper / required,
                100.0 * outside / required, required / 60.0, duties, twelve, newLength, withHistory, newLengthReal,
                newLengthThin, longerThin, twelveTelling, twelveByHistory, twelveRare,
                app.dispofold.model.Rules.DEFAULT_HABIT_MONTHS, twelveNotRecent, newShiftRecent, withRecent,
                app.dispofold.model.Rules.DEFAULT_USUAL_LENGTH_PERCENT, rareLengthRecent,
                matches(analysis, ConstraintCatalog.PERSON_LENGTHS),
                -score(analysis, ConstraintCatalog.OVER_MINIMUM) / Math.max(1, ConstraintCatalog.weight(
                        ConstraintCatalog.get(ConstraintCatalog.OVER_MINIMUM), solved.rules().weights())),
                analysis.uncoveredHours(), analysis.gaps().size(), analysis.hardViolations(), analysis.score());
    }

    /** The share of the duties of 12 hours and more in a duty history. */
    static double twelveShare(DutyHistory h) {
        int twelve = 0;
        for (java.util.Map.Entry<String, Integer> e : h.hoursOrEmpty().entrySet()) {
            twelve += Double.parseDouble(e.getKey()) >= 12 ? e.getValue() : 0;
        }
        return h.duties() == 0 ? 0 : (double) twelve / h.duties();
    }

    private static int matches(PlanAnalysis analysis, String id) {
        return analysis.constraints().stream().filter(c -> c.id().equals(id)).mapToInt(ConstraintSummary::matches)
                .sum();
    }

    private static long score(PlanAnalysis analysis, String id) {
        return analysis.constraints().stream().filter(c -> c.id().equals(id)).mapToLong(ConstraintSummary::score)
                .sum();
    }
}
