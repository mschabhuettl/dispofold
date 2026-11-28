package app.dispofold.solver;

import java.util.Locale;

import app.dispofold.model.ConstraintSummary;
import app.dispofold.model.DemandRule;
import app.dispofold.model.DutyHistory;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Staffing and lengths of solved synthetic months, one line per month: duty hours over the minimum demand, person
 * hours above the minimum inside the demand, duties of 12 hours and more, duties in a length class new to the person
 * (by the duty history, people with a telling one), the hits of personLengths and overMinimum and the uncovered
 * hours. Slow, so it only runs with {@code -Dsolver.staffing=true}; {@code -Dsolver.staffing.fixtures} the fixtures
 * (comma separated, a name with {@code +N} gets the maximum minimum + N on every demand rule with a minimum),
 * a name ending in {@code ~thin} gives every third person with a duty history one of only five duties,
 * {@code -Dsolver.staffing.dump} a folder for the assignments of each solved month, {@code -Dsolver.staffing.load}
 * a folder with them to analyse instead of solving, {@code -Dsolver.staffing.drivers=true} what holds the duties
 * above the demand, {@code -Dsolver.staffing.weights=overMinimum:8000,...} weights,
 * {@code -Dsolver.staffing.targetTolerance} the tolerance around the target in hours,
 * {@code -Dsolver.staffing.moves} the move limit (default 1000000, the thoroughness NORMAL) and
 * {@code -Dsolver.staffing.seed} the seed (default 1).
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
        for (String name : fixtures.split(",")) {
            String[] parts = name.trim().split("~")[0].split("\\+");
            PlanningInput input = Fixtures.input(parts[0]);
            if (parts.length > 1) {
                input = withMaxPlus(input, Integer.parseInt(parts[1]));
            }
            if (name.trim().endsWith("~thin")) {
                input = withThinHistories(input);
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
            input = new PlanningInput(input.dataset(), input.period(), rules, input.assignments());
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
            } else {
                java.util.concurrent.CompletableFuture<SolveProgress> done = new java.util.concurrent.CompletableFuture<>();
                facade.solve(input, new SolveOptions(seed, 3600, 0, moves), p -> {
                    if (p.finished()) {
                        done.complete(p);
                    }
                }, done::completeExceptionally);
                result = done.get(4000, java.util.concurrent.TimeUnit.SECONDS);
            }
            PlanningInput solved = TimefoldPlanningFacadeTest.withAssignments(input, result.assignments());
            String dump = System.getProperty("solver.staffing.dump");
            if (dump != null) {
                mapper.writeValue(java.nio.file.Path.of(dump, name.trim() + ".json").toFile(), result.assignments());
            }
            if (Boolean.getBoolean("solver.staffing.drivers")) {
                LOG.infof("DRIVERS %s: %s", name.trim(), drivers(solved));
            }
            LOG.infof("STAFFING %s moves %d seed %d weights %s tolerance %s: %s; %s, wall %d s", name.trim(), moves,
                    seed, weights, tolerance, line(solved, facade.analyze(solved)),
                    PlanMetrics.of(input, result.assignments()), result.elapsedMillis() / 1000);
        }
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
                if (h != null && h.telling()) {
                    withHistory++;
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
                + " personLengths hits %d, overMinimum %d h, uncovered %.1f h, gaps %d, hard %d, score %s",
                100.0 * (planned - required) / required, 100.0 * between / required, 100.0 * overUpper / required,
                100.0 * outside / required, required / 60.0, duties, twelve, newLength, withHistory, newLengthReal,
                newLengthThin, longerThin, matches(analysis, ConstraintCatalog.PERSON_LENGTHS),
                -score(analysis, ConstraintCatalog.OVER_MINIMUM) / Math.max(1, ConstraintCatalog.weight(
                        ConstraintCatalog.get(ConstraintCatalog.OVER_MINIMUM), solved.rules().weights())),
                analysis.uncoveredHours(), analysis.gaps().size(), analysis.hardViolations(), analysis.score());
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
