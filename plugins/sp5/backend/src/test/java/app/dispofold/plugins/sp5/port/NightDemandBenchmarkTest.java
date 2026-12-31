package app.dispofold.plugins.sp5.port;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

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
 * Solved synthetic months with the night demand written two ways: "layers", the windows of
 * {@link Demand#startDayWindows(List, boolean)} that all start before midnight, and "exact", each section after midnight
 * as a window on the day after its start day. One line per solve: the figures against the demand of the variant and
 * against the exact one. Slow, so it only runs with {@code -Dsolver.nights=true}; {@code -Dsolver.nights.cases} the
 * cases (comma separated: {@code demo-dip}, {@code usage-dip}: the night areas of the dataset need one person less in
 * the last two hours of the night, the maximum stays; {@code demo-history}, {@code usage-history}: the demand of all
 * areas from the duties of a solved month, as an import derives it; with {@code +min} the maximum at the minimum, with
 * {@code +140} every minimum of the dataset at 140 percent, so that the people do not suffice),
 * {@code -Dsolver.nights.seeds} and {@code -Dsolver.nights.moves}.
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
            String[] options = name.replace("+min", "").split("\\+");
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
            Map<String, Dataset> variants = new LinkedHashMap<>();
            Form layers = p -> Demand.startDayWindows(p, true);
            Form exact = p -> p;
            for (Map.Entry<String, Form> f : Map.of("layers", layers, "exact", exact).entrySet()) {
                List<DemandRule> demand = parts[1].equals("dip") ? dip(d, f.getValue())
                        : fromHistory(d, history(d, moves), f.getValue());
                variants.put(f.getKey(), withDemand(d, atMinimum ? atMinimum(demand) : demand));
            }
            differ(name, variants);
            for (String seed : System.getProperty("solver.nights.seeds", "1,2,3").split(",")) {
                for (String variant : List.of("layers", "exact")) {
                    SolveProgress result = solve(variants.get(variant), Long.parseLong(seed), moves);
                    LOG.infof("NIGHTS %s seed %s %s: own demand %s; exact demand %s; %.0f s%s", name, seed, variant,
                            figures(variants.get(variant), result.assignments()),
                            figures(variants.get("exact"), result.assignments()), result.elapsedMillis() / 1000.0,
                            result.timeLimitReached() ? " (time limit)" : "");
                }
            }
        }
    }

    private static final Map<String, List<PlanAssignment>> HISTORIES = new LinkedHashMap<>();

    /** The duties of the month solved with the demand of the dataset itself. */
    private static List<PlanAssignment> history(Dataset d, long moves) throws Exception {
        String key = d.shifts().size() + "/" + d.demand().hashCode();
        if (!HISTORIES.containsKey(key)) {
            HISTORIES.put(key, solve(d, 99, moves).assignments());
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

    private static String figures(Dataset d, List<PlanAssignment> assignments) {
        PlanningInput solved = input(d, assignments);
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        PlanAnalysis a = facade.analyze(solved);
        double required = 0;
        for (var area : d.areas()) {
            required += facade.coverage(solved, area.id()).stream().mapToDouble(s -> s.required()
                    * java.time.Duration.between(s.from(), s.to()).toMinutes() / 60.0).sum();
        }
        long soft = Long.parseLong(a.score().replaceAll(".*medium/(-?\\d+)soft", "$1"));
        return String.format(Locale.ROOT, "required %.0f h, gaps %d, uncovered %.2f h, overstaffed %.2f h, hard %d,"
                + " soft %d", required, a.gaps().size(), a.uncoveredHours(), a.overstaffedHours(), a.hardViolations(),
                soft);
    }

    /** How the segments of the variants differ, or an error where they do not (nothing to measure). */
    private static void differ(String name, Map<String, Dataset> variants) {
        TimefoldPlanningFacade facade = new TimefoldPlanningFacade();
        StringBuilder b = new StringBuilder();
        boolean any = false;
        for (var area : variants.get("exact").areas()) {
            Map<String, double[]> sums = new LinkedHashMap<>();
            for (String v : List.of("layers", "exact")) {
                double[] sum = sums.computeIfAbsent(v, x -> new double[2]);
                facade.coverage(input(variants.get(v), List.of()), area.id()).forEach(s -> {
                    double hours = java.time.Duration.between(s.from(), s.to()).toMinutes() / 60.0;
                    sum[0] += s.required() * hours;
                    sum[1] += (s.max() == null ? s.required() : s.max()) * hours;
                });
            }
            any |= !java.util.Arrays.equals(sums.get("layers"), sums.get("exact"));
            b.append(String.format(Locale.ROOT, " %s min %.0f/%.0f h, max %.0f/%.0f h;", area.id(),
                    sums.get("layers")[0], sums.get("exact")[0], sums.get("layers")[1], sums.get("exact")[1]));
        }
        LOG.infof("NIGHTS %s layers/exact, rules %d/%d:%s%s", name, variants.get("layers").demand().size(),
                variants.get("exact").demand().size(), b, any ? "" : " THE SAME");
    }

    /**
     * The night of each area with a rule up to midnight: from its start to two hours before the end of the next
     * day's first rule the minimum of the rule (also the maximum), then one less; the other rules stay.
     */
    private static List<DemandRule> dip(Dataset d, Form form) {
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
                    result.addAll(rules(area, r.days(), form.windows(List.of(
                            new int[] { from, DAY + end - 120, r.min(), r.min() },
                            new int[] { DAY + end - 120, DAY + end, r.min() - 1, r.min() }))));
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
                        List<Integer> counts = java.util.Arrays.stream(Demand.counts(List.of(new int[] { last, p }),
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
