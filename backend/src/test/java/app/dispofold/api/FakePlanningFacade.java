package app.dispofold.api;

import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

import app.dispofold.model.Candidate;
import app.dispofold.model.ConstraintHit;
import app.dispofold.model.ConstraintInfo;
import app.dispofold.model.CoverageSegment;
import app.dispofold.model.Person;
import app.dispofold.model.PersonExplanation;
import app.dispofold.model.PersonHit;
import app.dispofold.model.PersonStats;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.ShorterShifts;
import app.dispofold.planning.PlanningFacade;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

/**
 * Test double, enabled only by {@link FakeFacadeProfile}. Solving assigns everybody the first shift of their first
 * area on every day, after {@link #solveMillis}; pinned cells stay.
 */
@Alternative
@ApplicationScoped
public class FakePlanningFacade implements PlanningFacade {

    public static volatile long solveMillis = 100;
    /**
     * How long a test waits for what a run stores. A run ends with commits, and each waits until the disk has flushed
     * it: milliseconds, but seconds while other programs write to the same disk. Only a run that hangs takes this long.
     */
    static final Duration STORED = Duration.ofSeconds(60);
    /** {@link #solveMillis} of a run that only "Stopp" ends: far longer than a test waits, so that a lost stop fails. */
    static final long UNTIL_STOPPED = 600_000;
    /** Hard violations of the final solution. */
    public static volatile int finalHardViolations = 0;
    /** The default weight of "wishes" and the version of the rules (a new version of the program changes them). */
    public static volatile long wishesDefault = 10;
    public static volatile int rulesVersion = 1;
    /** The final solution says that the time limit ended the search before its move limit. */
    public static volatile boolean timeLimitReached = false;
    public static volatile boolean fail;
    /** The analysis throws, as when scoring fails. */
    public static volatile boolean failAnalysis;

    /** How long an analysis takes, in milliseconds. */
    public static volatile long analyzeMillis;
    /** Counted down when an analysis starts, so that a test knows a request is in it. */
    public static volatile java.util.concurrent.CountDownLatch analyzing = new java.util.concurrent.CountDownLatch(0);
    /** Hard violations the analysis reports. */
    public static volatile int analysisHardViolations = 0;

    private final Map<YearMonth, Boolean> stopFlags = new ConcurrentHashMap<>();
    private volatile SolveOptions lastOptions;
    private volatile PlanningInput lastInput;

    /**
     * Ends the runs of all months, also one that a failed test did not stop, and waits until their plans are stored:
     * the import before the next test is refused while any month is planned.
     */
    static void endRuns(PlanService plans) {
        solveMillis = 0;
        try {
            await("the end of every planning run").atMost(STORED).until(() -> !plans.solvingAny());
        } finally {
            solveMillis = 100;
        }
    }

    SolveOptions lastOptions() {
        return lastOptions;
    }

    PlanningInput lastInput() {
        return lastInput;
    }

    @Override
    public List<ConstraintInfo> constraintCatalog() {
        return List.of(new ConstraintInfo("rest", "HARD", 1, false),
                new ConstraintInfo("wishes", "SOFT", wishesDefault, true));
    }

    @Override
    public int rulesVersion() {
        return rulesVersion;
    }

    @Override
    public void solve(PlanningInput input, SolveOptions options, Consumer<SolveProgress> onProgress,
            Consumer<Throwable> onError) {
        YearMonth month = input.period().month();
        lastOptions = options;
        lastInput = input;
        stopFlags.put(month, false);
        Thread.ofVirtual().start(() -> {
            // as the real facade: whatever the run throws, also from a save of its progress, is its failure
            try {
                run(month, input, onProgress, onError);
            } catch (Throwable e) {
                stopFlags.remove(month);
                onError.accept(e);
            }
        });
    }

    private void run(YearMonth month, PlanningInput input, Consumer<SolveProgress> onProgress,
            Consumer<Throwable> onError) {
        long start = System.currentTimeMillis();
        List<PlanAssignment> cells = solution(input);
        while (System.currentTimeMillis() - start < solveMillis && !stopFlags.get(month)) {
            onProgress.accept(new SolveProgress("0hard/-10medium/-5soft", 1,
                    System.currentTimeMillis() - start, false, cells));
            sleep(20);
        }
        if (fail) {
            stopFlags.remove(month);
            onError.accept(new IllegalStateException("synthetic failure"));
            return;
        }
        stopFlags.remove(month);
        onProgress.accept(new SolveProgress(finalHardViolations == 0 ? "0hard/0medium/-5soft"
                : -finalHardViolations + "hard/0medium/-5soft", finalHardViolations,
                System.currentTimeMillis() - start, true, cells, timeLimitReached));
    }

    private static List<PlanAssignment> solution(PlanningInput input) {
        YearMonth month = input.period().month();
        List<PlanAssignment> cells = new ArrayList<>();
        for (Person p : input.dataset().people()) {
            String shift = input.dataset().shifts().stream().filter(s -> s.areaId().equals(p.areaIds().get(0)))
                    .findFirst().orElseThrow().id();
            for (int d = 1; d <= month.lengthOfMonth(); d++) {
                LocalDate date = month.atDay(d);
                PlanAssignment pinned = input.assignments().stream()
                        .filter(a -> a.pinned() && a.personId().equals(p.id()) && a.date().equals(date))
                        .findFirst().orElse(null);
                cells.add(pinned != null ? pinned : new PlanAssignment(p.id(), date, shift, false, false));
            }
        }
        return cells;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void stop(YearMonth month) {
        stopFlags.computeIfPresent(month, (m, f) -> true);
    }

    @Override
    public boolean isSolving(YearMonth month) {
        return stopFlags.containsKey(month);
    }

    @Override
    public PlanAnalysis analyze(PlanningInput input) {
        if (failAnalysis) {
            throw new IllegalStateException("synthetic analysis failure");
        }
        analyzing.countDown();
        if (analyzeMillis > 0) {
            try {
                Thread.sleep(analyzeMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        List<PersonStats> people = input.dataset().people().stream().map(p -> stats(input, p.id())).toList();
        return new PlanAnalysis("0hard/0medium/-" + input.assignments().size() + "soft", analysisHardViolations,
                List.of(), List.of(), people, 0, 0, 0, 0);
    }

    private static PersonStats stats(PlanningInput input, String personId) {
        int duties = (int) input.assignments().stream()
                .filter(a -> a.personId().equals(personId) && a.shiftId() != null).count();
        int nights = (int) input.assignments().stream()
                .filter(a -> a.personId().equals(personId) && "DR-N".equals(a.shiftId())).count();
        int historyNights = input.dataset().history().stream().filter(h -> h.personId().equals(personId))
                .mapToInt(h -> h.nights()).sum();
        return new PersonStats(personId, 170, 0, duties * 12.0, 0, 0, duties, nights, 2, 2, 1, nights, 1, 1, 0, 0,
                0, 0, historyNights, 0, 0, 0, 0, 0, 31, 0, 40, false, 44, 170, 170, null, true, null, 2.0, 1.5, 1.0, 0.5,
                2.0, null, null, null, null, null, null, null, null);
    }

    @Override
    public PersonExplanation explain(PlanningInput input, String personId) {
        return new PersonExplanation(stats(input, personId),
                List.of(new ConstraintHit("wishes", "SOFT", null, -10, "hit.wishes", Map.of("unmet", 1))));
    }

    @Override
    public Map<String, List<ConstraintHit>> hits(PlanningInput input) {
        Map<String, List<ConstraintHit>> hits = new java.util.LinkedHashMap<>();
        for (Person p : input.dataset().people()) {
            hits.put(p.id(), explain(input, p.id()).hits());
        }
        return hits;
    }

    @Override
    public List<PersonHit> problems(PlanningInput input) {
        List<PersonHit> problems = new ArrayList<>();
        hits(input).forEach((personId, hits) -> hits.forEach(h -> problems.add(new PersonHit(personId, h))));
        return problems;
    }

    @Override
    public List<Candidate> candidates(PlanningInput input, String areaId, LocalDateTime from, LocalDateTime to) {
        return List.of();
    }

    @Override
    public ShorterShifts shorter(PlanningInput input) {
        return new ShorterShifts(List.of());
    }

    @Override
    public List<CoverageSegment> coverage(PlanningInput input, String areaId) {
        YearMonth m = input.period().month();
        return List.of(new CoverageSegment(areaId, m.atDay(1).atTime(7, 0), m.atDay(1).atTime(19, 0), 1, null, 1));
    }
}
