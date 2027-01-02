package app.dispofold.plugins.sp5.port;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.jboss.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.Rules;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;
import app.dispofold.solver.TimefoldPlanningFacade;

/**
 * Solved synthetic months with the night demand written two ways: "layers", the windows the import wrote before 0.81.0,
 * which all start before midnight (minima and maxima raised where they have to, see {@link #nightSteps}), and "exact",
 * each section after midnight as a window on the day after its start day, as {@link Demand#startDayWindows(List,
 * boolean)} gives them. Each plan is scored against both demands: one line {@code NIGHTS} with the figures, one line
 * {@code NIGHTPART} per rule of the score that counts anything, and before the solves one line {@code NIGHTSEGMENT} per
 * segment the two forms make differently. Slow, so it only runs with {@code -Dsolver.nights=true};
 * {@code -Dsolver.nights.cases} the cases (comma separated: {@code demo-dip}, {@code usage-dip}: the night areas of the
 * dataset need one person less in the last two hours of the night, the maximum stays; {@code demo-rise},
 * {@code usage-rise}: they need one person less until 2:00, the maximum stays; {@code demo-history},
 * {@code usage-history}: the demand of all areas from the duties of a solved month, as an import derives it; with
 * {@code +min} the maximum at the minimum, with {@code +max} the rules of the dataset without a maximum with one at
 * their minimum (the score and, since 0.83.0, the search take both alike, so the plans are those without it), with
 * {@code +140} every minimum of the dataset at 140 percent, so that the people do not suffice),
 * {@code -Dsolver.nights.seeds} and
 * {@code -Dsolver.nights.moves}; {@code -Dsolver.nights.threads} solves at the same time (default 1; the move limit
 * ends them, so the plans are the same); with {@code -Dsolver.nights.plans=<folder>} the solved plans are kept there and read
 * again by the next run, and the datasets of the two forms are written there.
 */
@EnabledIfSystemProperty(named = "solver.nights", matches = "true")
class NightDemandBenchmarkTest {

    private static final Logger LOG = Logger.getLogger(NightDemandBenchmarkTest.class);
    private static final int DAY = TimeUtil.DAY;
    private static final int SECONDS = 3600;
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** The rules of one window list (from, to, min, max from midnight of the start day). */
    interface Form {
        List<int[]> windows(List<int[]> profile);
    }

    @Test
    void nights() throws Exception {
        long moves = Long.getLong("solver.nights.moves", 1_000_000L);
        for (String name : System.getProperty("solver.nights.cases", "demo-dip,usage-dip,usage-history").split(",")) {
            boolean atMinimum = name.endsWith("+min");
            boolean everyMaximum = name.endsWith("+max");
            String[] options = name.replace("+min", "").replace("+max", "").split("\\+");
            String[] parts = options[0].split("-");
            Dataset d = MAPPER.readValue(Files.readString(Path.of("..", "tests", "fixtures", "synthetic",
                    parts[0] + "-dataset-2027-01.synthetic.json")), Dataset.class);
            if (options.length > 1) {
                int percent = Integer.parseInt(options[1]);
                d = withDemand(d, d.demand().stream().map(r -> {
                    int min = (r.min() * percent + 50) / 100;
                    return new DemandRule(r.areaId(), r.days(), r.date(), r.from(), r.to(), min,
                            r.max() == null ? null : Math.max(r.max(), min));
                }).toList());
            }
            if (everyMaximum) {
                d = withDemand(d, d.demand().stream().map(r -> new DemandRule(r.areaId(), r.days(), r.date(), r.from(),
                        r.to(), r.min(), r.max() == null ? Integer.valueOf(r.min()) : r.max())).toList());
            }
            Map<String, Dataset> variants = new LinkedHashMap<>();
            Form layers = p -> Demand.startDayWindows(nightSteps(p));
            Form exact = p -> Demand.startDayWindows(p, true);
            for (Map.Entry<String, Form> f : Map.of("layers", layers, "exact", exact).entrySet()) {
                List<DemandRule> demand = !parts[1].equals("history") ? night(d, parts[1].equals("rise"), f.getValue())
                        : fromHistory(d, history(d, moves), f.getValue());
                variants.put(f.getKey(), withDemand(d, atMinimum ? atMinimum(demand) : demand));
            }
            differ(name, variants);
            if (System.getProperty("solver.nights.plans") != null) {
                for (Map.Entry<String, Dataset> v : variants.entrySet()) {
                    MAPPER.writeValue(Path.of(System.getProperty("solver.nights.plans"), name + "-" + v.getKey()
                            + "-dataset.json").toFile(), v.getValue());
                }
            }
            String[] seeds = System.getProperty("solver.nights.seeds", "1,2,3").split(",");
            Map<String, Future<List<PlanAssignment>>> plans = new LinkedHashMap<>();
            try (ExecutorService pool = Executors.newFixedThreadPool(Integer.getInteger("solver.nights.threads", 1))) {
                for (String seed : seeds) {
                    for (String plan : List.of("layers", "exact")) {
                        plans.put(seed + plan, pool.submit(() -> plan(name + "-" + seed + "-" + plan + "-" + moves,
                                variants.get(plan), Long.parseLong(seed), moves)));
                    }
                }
            }
            for (String seed : seeds) {
                for (String plan : List.of("layers", "exact")) {
                    List<PlanAssignment> duties = plans.get(seed + plan).get();
                    for (String demand : List.of("layers", "exact")) {
                        score(name + " " + seed + " plan " + plan + " demand " + demand, variants.get(demand), duties);
                    }
                }
            }
        }
    }

    /** The duties solved for the dataset, or those a run before kept under this name. */
    private static List<PlanAssignment> plan(String name, Dataset d, long seed, long moves) throws Exception {
        String folder = System.getProperty("solver.nights.plans");
        Path file = folder == null ? null : Path.of(folder, name + ".json");
        if (file != null && Files.exists(file)) {
            return List.of(MAPPER.readValue(file.toFile(), PlanAssignment[].class));
        }
        SolveProgress result = solve(d, seed, moves);
        LOG.infof("NIGHTSOLVED %s %.0f s%s", name, result.elapsedMillis() / 1000.0,
                result.timeLimitReached() ? " (time limit)" : "");
        if (file != null) {
            MAPPER.writeValue(file.toFile(), result.assignments());
        }
        return result.assignments();
    }

    /** The figures of a plan against the demand of the dataset, and what each rule adds to its score. */
    private static void score(String name, Dataset d, List<PlanAssignment> duties) {
        PlanAnalysis a = new TimefoldPlanningFacade().analyze(input(d, duties));
        LOG.infof("NIGHTS %s: gaps %d, uncovered %.2f h, overstaffed %.2f h, hard %d, score %s", name, a.gaps().size(),
                a.uncoveredHours(), a.overstaffedHours(), a.hardViolations(), a.score());
        a.constraints().stream().filter(c -> c.matches() > 0).forEach(c -> LOG.infof("NIGHTPART %s: %s %s %d %d %d",
                name, c.level(), c.id(), c.weight(), c.score(), c.matches()));
    }

    private static final Map<String, List<PlanAssignment>> HISTORIES = new LinkedHashMap<>();

    /** The duties of the month solved with the demand of the dataset itself. */
    private static List<PlanAssignment> history(Dataset d, long moves) throws Exception {
        String key = d.shifts().size() + "/" + d.demand().hashCode();
        if (!HISTORIES.containsKey(key)) {
            HISTORIES.put(key, plan("history-" + key.replace('/', '-') + "-" + moves, d, 99, moves));
        }
        return HISTORIES.get(key);
    }

    private static PlanningInput input(Dataset d, List<PlanAssignment> assignments) {
        return new PlanningInput(d, d.periods().get(0), Rules.defaults(), assignments);
    }

    private static SolveProgress solve(Dataset d, long seed, long moves) throws Exception {
        CompletableFuture<SolveProgress> done = new CompletableFuture<>();
        new TimefoldPlanningFacade().solve(input(d, List.of()), new SolveOptions(seed, SECONDS, 0, moves), p -> {
            if (p.finished()) {
                done.complete(p);
            }
        }, done::completeExceptionally);
        return done.get(SECONDS + 400L, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** How the segments of the variants differ; an error where they do not (nothing to measure). */
    private static void differ(String name, Map<String, Dataset> variants) {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        StringBuilder b = new StringBuilder();
        boolean any = false;
        for (var area : variants.get("exact").areas()) {
            Map<String, double[]> sums = new LinkedHashMap<>();
            Map<String, Map<String, String>> segments = new LinkedHashMap<>();
            for (String v : List.of("layers", "exact")) {
                double[] sum = sums.computeIfAbsent(v, x -> new double[2]);
                facade.coverage(input(variants.get(v), List.of()), area.id()).forEach(s -> {
                    double hours = java.time.Duration.between(s.from(), s.to()).toMinutes() / 60.0;
                    sum[0] += s.required() * hours;
                    sum[1] += (s.max() == null ? s.required() : s.max()) * hours;
                    segments.computeIfAbsent(s.from() + " to " + s.to(), x -> new LinkedHashMap<>()).put(v,
                            s.required() + ".." + s.max());
                });
            }
            segments.forEach((span, forms) -> {
                if (!Objects.equals(forms.get("layers"), forms.get("exact"))) {
                    LOG.infof("NIGHTSEGMENT %s %s %s: layers %s, exact %s", name, area.id(), span, forms.get("layers"),
                            forms.get("exact"));
                }
            });
            any |= !Arrays.equals(sums.get("layers"), sums.get("exact"));
            b.append(String.format(Locale.ROOT, " %s min %.0f/%.0f h, max %.0f/%.0f h;", area.id(),
                    sums.get("layers")[0], sums.get("exact")[0], sums.get("layers")[1], sums.get("exact")[1]));
        }
        LOG.infof("NIGHTS %s layers/exact, rules %d/%d:%s", name, variants.get("layers").demand().size(),
                variants.get("exact").demand().size(), b);
        assertThat(any).as("the two forms of " + name + " differ").isTrue();
    }

    /**
     * The steps of a profile as windows that all start before midnight can give them, as the import took them before
     * 0.81.0: after the last segment start before midnight the staffing can only fall, so each minimum there is raised
     * to the highest one after it, and each maximum to what the minima need, never below the history.
     */
    private static List<int[]> nightSteps(List<int[]> profile) {
        if (profile.stream().noneMatch(x -> x[0] >= DAY)) {
            return profile;
        }
        int p = profile.stream().filter(x -> x[0] < DAY).mapToInt(x -> x[0]).max()
                .orElseThrow(() -> new IllegalArgumentException("no segment starts before midnight"));
        List<int[]> steps = new ArrayList<>();
        for (int[] x : profile) {
            steps.add(x.clone());
        }
        int first = 0;
        while (steps.get(first)[0] < p) {
            first++;
        }
        for (int k = steps.size() - 2; k >= first; k--) {
            steps.get(k)[2] = Math.max(steps.get(k)[2], steps.get(k + 1)[2]);
        }
        int[] last = steps.get(steps.size() - 1);
        last[3] = Math.max(last[3], last[2]);
        for (int k = steps.size() - 2; k >= first; k--) {
            int[] x = steps.get(k);
            int[] after = steps.get(k + 1);
            x[3] = Math.max(Math.max(x[3], x[2]), after[3] + x[2] - after[2]);
        }
        return steps;
    }

    /**
     * The night of each area with a rule up to midnight: from its start to two hours before the end of the next
     * day's first rule the minimum of the rule (also the maximum), then one less; with {@code rise} one less until
     * 2:00, then the minimum of the rule. The other rules stay.
     */
    private static List<DemandRule> night(Dataset d, boolean rise, Form form) {
        List<DemandRule> result = new ArrayList<>();
        Set<String> nights = new HashSet<>();
        d.demand().stream().filter(r -> r.to().equals(LocalTime.MIDNIGHT)).forEach(r -> nights.add(r.areaId()));
        for (String area : nights) {
            List<DemandRule> early = d.demand().stream().filter(r -> r.areaId().equals(area)
                    && r.from().equals(LocalTime.MIDNIGHT)).toList();
            // the same end of the night on every day, so that no day type gets another morning than before
            int end = early.stream().mapToInt(r -> r.to().toSecondOfDay() / 60).min().orElseThrow();
            for (DemandRule r : early) {
                if (r.to().toSecondOfDay() / 60 > end) {
                    result.add(new DemandRule(area, r.days(), null, time(end), r.to(), r.min(), r.max()));
                }
            }
            for (DemandRule r : d.demand()) {
                if (r.areaId().equals(area) && r.to().equals(LocalTime.MIDNIGHT)) {
                    int from = r.from().toSecondOfDay() / 60;
                    int change = rise ? DAY + 120 : DAY + end - 120;
                    result.addAll(rules(area, r.days(), form.windows(List.of(
                            new int[] { from, change, rise ? r.min() - 1 : r.min(), r.min() },
                            new int[] { change, DAY + end, rise ? r.min() : r.min() - 1, r.min() }))));
                }
            }
        }
        d.demand().stream().filter(r -> !nights.contains(r.areaId()) || !r.from().equals(LocalTime.MIDNIGHT)
                && !r.to().equals(LocalTime.MIDNIGHT)).forEach(result::add);
        return result;
    }

    /** The demand of every area from the duties of a month: median and 90 % per day type, the minimum per post. */
    private static List<DemandRule> fromHistory(Dataset d, List<PlanAssignment> duties, Form form) {
        Map<String, ShiftType> shifts = new LinkedHashMap<>();
        d.shifts().forEach(s -> shifts.put(s.id(), s));
        Set<LocalDate> holidays = new HashSet<>();
        d.holidays().forEach(h -> holidays.add(h.date()));
        Map<LocalDate, String> dayTypes = new LinkedHashMap<>();
        for (LocalDate day = LocalDate.of(2027, 1, 1); day.getMonthValue() == 1; day = day.plusDays(1)) {
            dayTypes.put(day, holidays.contains(day) ? "HOL" : TimeUtil.WEEKDAY_CODES.get(TimeUtil.weekday(day)));
        }
        List<DemandRule> result = new ArrayList<>();
        for (var area : d.areas()) {
            Map<LocalDate, List<List<int[]>>> byDay = new LinkedHashMap<>();
            dayTypes.keySet().forEach(day -> byDay.put(day, new ArrayList<>()));
            TreeSet<Integer> points = new TreeSet<>();
            for (PlanAssignment a : duties) {
                ShiftType s = a.shiftId() == null ? null : shifts.get(a.shiftId());
                if (s != null && s.areaId().equals(area.id())) {
                    int from = s.start().toSecondOfDay() / 60;
                    int to = s.end().toSecondOfDay() / 60;
                    int[] span = { from, to > from ? to : to + DAY };
                    byDay.get(a.date()).add(List.of(span));
                    points.add(span[0]);
                    points.add(span[1]);
                }
            }
            for (String code : new TreeSet<>(dayTypes.values())) {
                List<List<List<int[]>>> samples = byDay.entrySet().stream()
                        .filter(e -> dayTypes.get(e.getKey()).equals(code)).map(Map.Entry::getValue).toList();
                List<int[]> profile = new ArrayList<>();
                Integer last = null;
                for (int p : points) {
                    if (last != null) {
                        List<Integer> counts = Arrays.stream(Demand.counts(List.of(new int[] { last, p }),
                                samples).get(0)).boxed().toList();
                        int high = Demand.percentileUp(counts, Sp5Import.MAX_PERCENT);
                        if (high > 0) {
                            profile.add(new int[] { last, p, Demand.medianUp(counts), high });
                        }
                    }
                    last = p;
                }
                result.addAll(rules(area.id(), List.of(code), form.windows(Demand.postMinima(profile, samples))));
            }
        }
        return result;
    }

    private static List<DemandRule> rules(String area, List<String> days, List<int[]> windows) {
        return windows.stream().map(w -> new DemandRule(area, days, null, time(w[0]), time(w[1]), w[2], w[3],
                w[0] >= DAY)).toList();
    }

    /** Every maximum at the minimum, none where the minimum is 0, as the import does it with that option. */
    private static List<DemandRule> atMinimum(List<DemandRule> rules) {
        return rules.stream().map(r -> new DemandRule(r.areaId(), r.days(), r.date(), r.from(), r.to(), r.min(),
                r.min() > 0 ? r.min() : null, r.nextDay())).toList();
    }

    private static LocalTime time(int minute) {
        return LocalTime.ofSecondOfDay(minute % DAY * 60L);
    }

    private static Dataset withDemand(Dataset d, List<DemandRule> demand) {
        return new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), demand, d.holidays(),
                d.absenceTypes(), d.people(), d.restrictions(), d.history(), d.periods());
    }
}
