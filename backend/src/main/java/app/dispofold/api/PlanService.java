package app.dispofold.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response.Status;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.importclient.Issue;
import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Area;
import app.dispofold.model.ConstraintHit;
import app.dispofold.model.ConstraintInfo;
import app.dispofold.model.Dataset;
import app.dispofold.model.FixedAssignment;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;
import app.dispofold.model.PersonStats;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PlanStatus;
import app.dispofold.model.PreviousDuty;
import app.dispofold.model.Rules;
import app.dispofold.model.ShiftType;
import app.dispofold.model.StopReason;
import app.dispofold.model.Wish;
import app.dispofold.planning.PlanningFacade;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveBudget;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;
import app.dispofold.store.Store;
import app.dispofold.store.Store.StoredPlan;
import io.quarkus.runtime.StartupEvent;

/**
 * Plans per month: solve lifecycle, edits, month closing and the planning input built from the stored documents.
 * Changes to one month are serialised per month; months do not wait for each other, and slow work (building the
 * solver model, solving) runs on the solver thread, not on the request thread.
 */
@ApplicationScoped
public class PlanService {

    private static final Logger LOG = Logger.getLogger(PlanService.class);
    private static final long SAVE_INTERVAL_NANOS = 2_000_000_000L;
    /** The rules on the order of an area's people (Person#areaPriority). */
    private static final Set<String> ORDER_RULES = Set.of(app.dispofold.solver.ConstraintCatalog.AREA_PRIORITY,
            app.dispofold.solver.ConstraintCatalog.AREA_PRIORITY_FIRST);

    /**
     * @param stale the inputs (master data, planning month, rules, previous month) changed after the last solve
     * @param previousMonthChanged the previous month's plan changed after this month was planned
     * @param previousFromPlan the previous duties come from the stored plan of the previous month (else from the
     *        import)
     * @param improvedMillis while solving: the time into the solve of the last better plan (0: none yet)
     * @param issued when the plan was last printed or exported (null: never); "Planen" then offers to fill gaps only
     * @param timeLimitReached the last solve ended at its time limit before its move limit: the plan depends on the
     *        speed of the machine
     * @param previousUnknownShifts the previous month's duties in the week before the month with a shift the master
     *        data no longer have; the rules at the month start do not see them
     * @param previousIntoProtectedDay the previous month's duties into the first day of the month protected as a whole
     *        day: hard in the previous month, named here without counting them
     * @param restingDuties the duties of an open month on a shift that rests (ShiftType#resting): they stay as they
     *        are, but nothing sets one again, so the plan names them, without counting them
     */
    public record PlanState(Plan plan, boolean solving, long elapsedMillis, Integer hardViolations, boolean stale,
            boolean previousMonthChanged, boolean previousFromPlan, long improvedMillis, Instant issued,
            boolean timeLimitReached, int previousUnknownShifts, List<PreviousDuty> previousIntoProtectedDay,
            List<PlanAssignment> restingDuties) {
    }

    /**
     * @param moveLimit stop after this many evaluated moves; with the same seed and data the plan is then
     *        reproducible (the time limit stays as a safety net, the early stop on no improvement is off)
     * @param coldStart start from an empty plan (pinned cells stay) instead of the stored plan ("Ganz neu planen")
     * @param gapsOnly "Nur Lücken füllen": every duty, free day and compensatory rest day of the stored plan stays
     *        (except on days with an absence, outside the employment or free inside an absence: those become free),
     *        only free days get the duties that close gaps (see {@link SolveOptions#gapsOnly()}); not with coldStart
     */
    public record SolveRequest(Long seed, Integer timeLimitSeconds, Long moveLimit, Boolean coldStart,
            Boolean gapsOnly) {

        /** A warm or cold start. */
        public SolveRequest(Long seed, Integer timeLimitSeconds, Long moveLimit, Boolean coldStart) {
            this(seed, timeLimitSeconds, moveLimit, coldStart, null);
        }
    }

    /**
     * An absence entered from a plan cell ("Abwesenheit eintragen"), from {@code from} to {@code to} (both in the
     * month).
     *
     * @param revision the period revision the change is based on
     * @param confirm the planner confirmed that fixed duties and fixed entries in the range are removed
     */
    public record AbsenceRequest(String personId, LocalDate from, LocalDate to, String typeCode, Long revision,
            Boolean confirm) {
    }

    /**
     * What an absence from a plan cell left and what it replaced, enough to undo it.
     *
     * @param revision the new period revision
     * @param absences the absences of the person on those days before (now replaced)
     * @param fixed the fixed entries with a duty that were removed
     * @param cells the plan cells as they were before, with their pins, that are now free
     * @param planHash fingerprint of the plan's cells after the change; the undo sends it back
     */
    public record AbsenceChange(long revision, Period period, Plan plan, List<Absence> absences,
            List<FixedAssignment> fixed, List<PlanAssignment> cells, String planHash) {
    }

    /**
     * The undo of an {@link AbsenceRequest}: the absences of the person in the range go, {@code absences} and
     * {@code fixed} come back, the plan cells become {@code cells} again.
     *
     * @param planHash the {@link AbsenceChange#planHash()} of the change to undo
     */
    public record AbsenceUndo(String personId, LocalDate from, LocalDate to, Long revision, List<Absence> absences,
            List<FixedAssignment> fixed, List<PlanAssignment> cells, String planHash) {
    }

    /** A running solve. Callbacks of the solver thread synchronise on it. */
    private static final class Run {
        final long seed;
        /** Filling gaps: only the final plan is stored (unfinished ones still have the duties beyond the gaps). */
        final boolean gapsOnly;
        final long started = System.nanoTime();
        /** The data's generation at the start: after a restore the run's plans are not saved. */
        final long generation;
        volatile boolean stopRequested;
        /** Elapsed at the last progress, which comes with a better plan. */
        volatile long elapsedMillis;
        volatile int hardViolations;
        boolean finished;
        long lastSave = System.nanoTime();

        Run(long seed, boolean gapsOnly, long generation) {
            this.seed = seed;
            this.gapsOnly = gapsOnly;
            this.generation = generation;
        }
    }

    @Inject
    Store store;

    @Inject
    Instance<PlanningFacade> facades;

    @Inject
    ObjectMapper mapper;

    /** Empty: from the thoroughness of the rules. */
    @ConfigProperty(name = "app.solver.time-limit-seconds")
    Optional<Integer> defaultTimeLimit;

    @ConfigProperty(name = "app.solver.unimproved-seconds")
    int unimprovedSeconds;

    @ConfigProperty(name = "app.solver.seed")
    long defaultSeed;

    /** Empty: from the thoroughness of the rules; 0: the time limit only. */
    @ConfigProperty(name = "app.solver.move-limit")
    Optional<Long> defaultMoveLimit;

    private final Map<YearMonth, Run> runs = new ConcurrentHashMap<>();
    private final Map<YearMonth, Object> locks = new ConcurrentHashMap<>();
    /**
     * The duties (person, day, shift) that saving a period or an absence took out of a month since the program started:
     * an undo may bring them back although their shift rests by now, and no others.
     */
    private final Map<YearMonth, Set<String>> taken = new ConcurrentHashMap<>();

    private Object lock(YearMonth month) {
        return locks.computeIfAbsent(month, m -> new Object());
    }

    /** Nothing solves right after a start; plans left in SOLVING by a restart become STOPPED. */
    void resetInterrupted(@Observes StartupEvent event) {
        stopInterrupted();
    }

    /**
     * Plans stored as SOLVING without a run (after a restart, or restored from a backup made during a solve) become
     * STOPPED.
     */
    public void stopInterrupted() {
        // one plan at a time: all of a large restored data set may not fit into memory together
        for (YearMonth month : store.planMonths()) {
            StoredPlan p = store.plan(month).orElse(null);
            if (p != null && p.plan().status() == PlanStatus.SOLVING) {
                try {
                    store.savePlan(stopped(p.plan(), StopReason.RESTART), p.hardViolations(), p.elapsedMillis());
                } catch (Store.TooLargeException e) {
                    // longer than the store writes (from an older version): it stays as it is, the start goes on
                    LOG.errorf("The interrupted plan of %s is too long to be marked as stopped", p.plan().month());
                }
            }
        }
    }

    public PlanningFacade facade() {
        if (!facades.isResolvable()) {
            throw ApiErrors.error(Status.SERVICE_UNAVAILABLE, "plan.unavailable", "Die Planung ist nicht verfügbar");
        }
        return facades.get();
    }

    public Dataset dataset() {
        return store.dataset().orElseThrow(() -> ApiErrors.error(Status.CONFLICT, "dataset.missing",
                "Keine Stammdaten, bitte zuerst importieren"));
    }

    public Period period(YearMonth month) {
        return store.period(month).orElseGet(() -> new Period(month, List.of(), List.of(), List.of(), List.of()));
    }

    public Plan plan(YearMonth month) {
        return store.plan(month).map(StoredPlan::plan)
                .orElseGet(() -> new Plan(Plan.FORMAT, 1, month, PlanStatus.EMPTY, null, 0, null, List.of()));
    }

    /** Whether a solve runs for any month (a restore waits for none: it is refused). */
    public boolean solvingAny() {
        return !runs.isEmpty();
    }

    public boolean isSolving(YearMonth month) {
        return runs.containsKey(month) || facades.isResolvable() && facades.get().isSolving(month);
    }

    public boolean isClosed(YearMonth month) {
        return plan(month).status() == PlanStatus.CLOSED;
    }

    public PlanState state(YearMonth month) {
        Run run = runs.get(month);
        StoredPlan stored = store.plan(month).orElse(null);
        Plan plan = stored == null ? plan(month) : stored.plan();
        boolean planned = stored != null && stored.inputHash() != null;
        boolean sameInputs = planned && store.dataset().isPresent() && stored.inputHash().equals(inputHash(month));
        boolean stale = planned && plan.status() != PlanStatus.CLOSED && store.dataset().isPresent() && !sameInputs;
        boolean previousChanged = planned && stored.previousHash() != null
                && !stored.previousHash().equals(previousHash(month));
        // The stored count is the one of the plan as it was saved: given as the current count only while the inputs
        // it was counted on (with rules and the previous month's duties) are the current ones, also for a closed
        // month; else null (the analysis counts on the inputs as they are now). Never planned: no way to tell, null.
        Integer hardViolations = stored == null ? Integer.valueOf(0)
                : sameInputs ? Integer.valueOf(stored.hardViolations()) : null;
        boolean fromPlan = previousPlan(month) != null;
        Instant issued = stored == null ? null : stored.issued();
        int unknown = previousUnknownShifts(month);
        List<PreviousDuty> intoProtected = previousIntoProtectedDay(month);
        List<PlanAssignment> onResting = plan.status() == PlanStatus.CLOSED ? List.of()
                : store.dataset().map(PlanService::resting).map(resting -> plan.assignments().stream()
                        .filter(a -> resting.contains(a.shiftId())).toList()).orElse(List.of());
        if (run != null) {
            return new PlanState(plan, true, Math.max(run.elapsedMillis, (System.nanoTime() - run.started) / 1_000_000),
                    run.hardViolations, stale, previousChanged, fromPlan, run.elapsedMillis, issued, false, unknown,
                    intoProtected, onResting);
        }
        return new PlanState(plan, isSolving(month), stored == null ? 0 : stored.elapsedMillis(),
                hardViolations, stale, previousChanged, fromPlan, 0, issued,
                stored != null && stored.timeLimitReached(), unknown, intoProtected, onResting);
    }

    /**
     * The previous month's duties that reach into the first day of the month protected as a whole day: the rule hits
     * them in the previous month (where they can be changed), not here, so the plan names them.
     */
    private List<PreviousDuty> previousIntoProtectedDay(YearMonth month) {
        LocalDate last = month.atDay(1).minusDays(1);
        if (store.dataset().isEmpty()
                || previousDuties(month, period(month)).stream().noneMatch(d -> last.equals(d.date()))) {
            return List.of();
        }
        return app.dispofold.solver.RuleCounts.previousIntoProtectedDay(input(month));
    }

    /**
     * The previous month's duties in the week before the month whose shift the master data no longer have: the rules
     * at the month start (rest, weekly rest, blocks) cannot look at them, so the plan says how many there are.
     */
    private int previousUnknownShifts(YearMonth month) {
        Dataset master = store.dataset().orElse(null);
        if (master == null) {
            return 0;
        }
        Set<String> shifts = master.shifts().stream().map(ShiftType::id).collect(Collectors.toSet());
        LocalDate first = month.atDay(1);
        return (int) previousDuties(month, period(month)).stream().filter(d -> d.shiftId() != null
                && !shifts.contains(d.shiftId()) && d.date().isBefore(first) && !d.date().isBefore(first.minusDays(7)))
                .count();
    }

    /** Notes that the plan was printed or exported; neither the plan nor whether it is up to date changes. */
    public void markIssued(YearMonth month) {
        store.markIssued(month);
    }

    // Planning input

    /**
     * Planning input from the stored dataset (history merged), period, rules and the given cells. The previous
     * duties come from the stored plan of the previous month (all its days), and only when there is none from the
     * imported period. The dataset's periods hold only the absences of the previous and the next month.
     */
    public PlanningInput input(YearMonth month, List<PlanAssignment> assignments) {
        return input(period(month), assignments);
    }

    /** {@link #input(YearMonth, List)} with this period of the month instead of the stored one. */
    private PlanningInput input(Period p, List<PlanAssignment> assignments) {
        return input(p, assignments, isClosed(p.month()));
    }

    /** The same; a closed month is evaluated as if no shift rested, so that its numbers and fingerprint stay. */
    private PlanningInput input(Period p, List<PlanAssignment> assignments, boolean closed) {
        YearMonth month = p.month();
        Dataset d = closed ? dataset().withoutResting() : dataset();
        Dataset full = new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(),
                d.holidays(), d.absenceTypes(), d.people(), d.restrictions(), store.mergedHistory(d.history()),
                List.of(absencesOf(month.minusMonths(1)), absencesOf(month.plusMonths(1))));
        Period withPrevious = new Period(p.month(), p.absences(), p.wishes(), p.fixed(), previousDuties(month, p));
        return new PlanningInput(full, withPrevious, store.rules(), assignments);
    }

    /** Only the absences of a neighbouring month, for the free days inside an absence across the month boundary. */
    private Period absencesOf(YearMonth month) {
        return new Period(month, period(month).absences(), List.of(), List.of(), List.of());
    }

    public PlanningInput input(YearMonth month) {
        return input(month, plan(month).assignments());
    }

    /** Counts of every stored plan against a rule and rule candidates, per month and without names. */
    public List<app.dispofold.solver.RuleCounts.MonthCounts> counts() {
        return store.plans().stream().map(p -> p.plan().month()).sorted()
                .map(m -> app.dispofold.solver.RuleCounts.count(input(m))).toList();
    }

    private Plan previousPlan(YearMonth month) {
        return store.plan(month.minusMonths(1)).map(StoredPlan::plan)
                .filter(p -> p.assignments() != null && !p.assignments().isEmpty()).orElse(null);
    }

    private List<PreviousDuty> previousDuties(YearMonth month, Period period) {
        Plan previous = previousPlan(month);
        if (previous == null) {
            return period.previousDuties();
        }
        return previous.assignments().stream().filter(a -> a.shiftId() != null)
                .map(a -> new PreviousDuty(a.personId(), a.date(), a.shiftId())).toList();
    }

    /** Fingerprint of everything a solve of the month depends on except the month's own cells. */
    String inputHash(YearMonth month) {
        return inputHash(input(month, List.of()));
    }

    /** The fingerprint of this input of its month; its cells do not count. */
    private String inputHash(PlanningInput in) {
        YearMonth month = in.period().month();
        // Only the history before the month matters; closing later months must not make this one stale.
        Dataset d = in.dataset();
        List<HistoryEntry> before = d.history().stream()
                .filter(h -> h.month() != null && h.month().compareTo(month.toString()) < 0).toList();
        // Which type a sick note offers first changes no plan, whether a type protects the whole day does (written
        // only where it does not, so that the fingerprint of the other types stays as it was).
        List<AbsenceType> types = list(d.absenceTypes()).stream()
                .map(t -> new AbsenceType(t.code(), t.name(), t.reducesTarget(), t.chargesAccount(),
                        t.compensatoryRest(), t.color(), t.credit(), false, t.protectsWholeDay() ? null : false))
                .toList();
        // Without an order of the people of any area its mode and its weights count for nothing: left out, so that the
        // fingerprint of months planned before there were orders stays as it was.
        boolean ordered = list(d.people()).stream().anyMatch(q -> q.areaPriority() != null);
        List<Area> areas = ordered ? d.areas()
                : list(d.areas()).stream().map(a -> a.withPriorityMode(null)).toList();
        Dataset relevant = new Dataset(d.format(), d.version(), d.source(), areas, d.shifts(), d.demand(),
                d.holidays(), types, d.people(), d.restrictions(), before, List.of());
        // Of the neighbouring months only the absences near the month boundary matter (free days inside an
        // absence look at most two weeks across it); they are hashed only when there are any, so that other
        // absences of those months do not make this month stale.
        List<Absence> boundary = canonical(d.periods().stream().flatMap(q -> q.absences().stream())
                .filter(a -> a.date().isAfter(month.atDay(1).minusDays(15))
                        && a.date().isBefore(month.atEndOfMonth().plusDays(15)))
                .toList(), Absence::personId, Absence::date);
        // The order the entries were saved in does not count: an undo puts entries back at the end.
        Period p = in.period();
        Period period = new Period(p.month(), canonical(p.absences(), Absence::personId, Absence::date),
                canonical(p.wishes(), Wish::personId, Wish::date),
                canonical(p.fixed(), FixedAssignment::personId, FixedAssignment::date),
                canonical(p.previousDuties(), PreviousDuty::personId, PreviousDuty::date));
        // The thoroughness only says how long to search, not what a good plan is: a plan stays current when it changes.
        // The weights that apply, defaults included (a changed default changes plans too), in the order of their ids,
        // and the version of how the rules count.
        Rules rules = in.rules().withThoroughness(null).withWeights(effectiveWeights(in.rules().weights(), ordered));
        // The free days of 24 and 31 December count only in a December they reach, there whatever month they start in.
        rules = rules.withChristmasEveNewYearsEveFrom(
                month.getMonthValue() == 12 && rules.christmasEveNewYearsEveFree(month) ? month : null);
        int version = facades.isResolvable() ? facades.get().rulesVersion() : 0;
        return boundary.isEmpty() ? hash(List.of(relevant, period, rules, version))
                : hash(List.of(relevant, period, rules, boundary, version));
    }

    /**
     * Every weight of the catalogue as the solver takes it: the stored one where it is tunable, else the default; those
     * of the rules on the order of an area's people only when there is one.
     */
    private Map<String, Long> effectiveWeights(Map<String, Long> stored, boolean ordered) {
        if (!facades.isResolvable()) {
            return stored;
        }
        Map<String, Long> weights = new TreeMap<>();
        for (ConstraintInfo c : facades.get().constraintCatalog()) {
            Long own = stored == null ? null : stored.get(c.id());
            weights.put(c.id(), c.tunable() && own != null ? own : c.defaultWeight());
        }
        if (!ordered) {
            weights.keySet().removeAll(ORDER_RULES);
        }
        return weights;
    }

    /**
     * The entries by person and date, so that their order does not change a fingerprint; entries of one person and
     * day keep their order (the first one counts).
     */
    private static <T> List<T> canonical(List<T> entries, Function<T, String> person, Function<T, LocalDate> date) {
        return entries == null ? List.of()
                : entries.stream().sorted(Comparator.comparing(person).thenComparing(date)).toList();
    }

    String previousHash(YearMonth month) {
        Plan previous = previousPlan(month);
        return previous == null ? "" : hash(previousDuties(month, period(month)));
    }

    private String hash(Object value) {
        try {
            byte[] json = mapper.writeValueAsBytes(value);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("cannot fingerprint the planning input");
        }
    }

    // Solving

    public PlanState solve(YearMonth month, SolveRequest request, String expectedVersion) {
        // the previous month's lock too: its plan is part of the input and of the previous month's fingerprint
        // the shared lock from the first read to the run's registration: a restore comes before or after, not between
        return store.writing(() -> withMonths(List.of(month.minusMonths(1), month), () -> {
            requireOpen(month);
            requireNotSolving(month);
            requireVersion(month, expectedVersion);
            PlanningFacade facade = facade();
            Plan current = plan(month);
            boolean cold = request != null && Boolean.TRUE.equals(request.coldStart());
            boolean gapsOnly = request != null && Boolean.TRUE.equals(request.gapsOnly());
            if (cold && gapsOnly) {
                throw ApiErrors.error(Status.BAD_REQUEST, "request.solveOptions", "Ungültige Planungsoptionen");
            }
            List<PlanAssignment> start = cold
                    ? current.assignments().stream().filter(PlanAssignment::pinned).toList()
                    : current.assignments();
            PlanningInput input = input(month, start);
            long seed = request != null && request.seed() != null ? request.seed() : defaultSeed;
            SolveBudget budget = SolveBudget.of(input.rules().searchDepth());
            int limit = request != null && request.timeLimitSeconds() != null && request.timeLimitSeconds() > 0
                    ? request.timeLimitSeconds() : defaultTimeLimit.orElse(budget.seconds());
            long moveLimit = request != null && request.moveLimit() != null && request.moveLimit() > 0
                    ? request.moveLimit() : defaultMoveLimit.orElse(budget.moves());
            // the stored count goes with the fingerprint saved next: the one of the start plan on this input, so that
            // a restart or a failure before the run's first save leaves no count of earlier inputs
            int startCount = facade.analyze(cold ? input(month, current.assignments()) : input).hardViolations();
            store.savePlan(new Plan(Plan.FORMAT, 1, month, PlanStatus.SOLVING, current.score(), seed, Instant.now(),
                    current.assignments()), startCount, 0);
            // the fingerprint of the input the run plans with, not of a later read
            store.savePlanInputs(month, inputHash(input), previousHash(month));
            store.markTimeLimitReached(month, false);
            Run run = new Run(seed, gapsOnly, store.generation());
            runs.put(month, run);
            try {
                // No stop on missing improvement with a move limit: it is time-based, so the plan would depend on the
                // speed of the machine. It only applies with a move limit of 0 (the time limit only).
                facade.solve(input,
                        new SolveOptions(seed, limit, moveLimit > 0 ? 0 : unimprovedSeconds, moveLimit, gapsOnly),
                        progress -> onProgress(month, run, progress), error -> onError(month, run, error));
            } catch (RuntimeException e) {
                onError(month, run, e);
                throw ApiErrors.error(Status.INTERNAL_SERVER_ERROR, "plan.startFailed",
                        "Die Planung konnte nicht gestartet werden");
            }
            return state(month);
        }));
    }

    public PlanState stop(YearMonth month) {
        synchronized (lock(month)) {
            Run run = runs.get(month);
            if (run != null) {
                run.stopRequested = true;
                facade().stop(month);
            }
        }
        return state(month);
    }

    private void onProgress(YearMonth month, Run run, SolveProgress progress) {
        synchronized (run) {
            if (run.finished) {
                return;
            }
            run.elapsedMillis = progress.elapsedMillis();
            run.hardViolations = progress.hardViolations();
            long now = System.nanoTime();
            // While filling gaps the stored plan stays the start until the end, so that after a failure or a restart
            // it holds no duties beyond the gaps.
            if (!progress.finished() && (run.gapsOnly || now - run.lastSave < SAVE_INTERVAL_NANOS)) {
                return;
            }
            PlanStatus status = !progress.finished() ? PlanStatus.SOLVING
                    : run.stopRequested ? PlanStatus.STOPPED : PlanStatus.SOLVED;
            run.lastSave = now;
            // If the final save fails, the exception reaches the facade, which reports it through onError.
            boolean saved = store.writingIn(run.generation, () -> {
                store.savePlan(new Plan(Plan.FORMAT, 1, month, status, progress.score(), run.seed, Instant.now(),
                        sorted(progress.assignments()), status == PlanStatus.STOPPED ? StopReason.STOP : null),
                        progress.hardViolations(), progress.elapsedMillis());
                if (progress.finished()) {
                    store.markTimeLimitReached(month, progress.timeLimitReached());
                }
            });
            if (progress.finished() || !saved) {
                // a run on data a restore has replaced saves nothing more (a restore is refused while one runs, so
                // this only guards against a run nobody registered in time)
                run.finished = true;
                runs.remove(month, run);
            }
        }
    }

    private void onError(YearMonth month, Run run, Throwable error) {
        synchronized (run) {
            if (run.finished) {
                return;
            }
            run.finished = true;
            // Exception messages may contain data; log the month and the exception type only.
            LOG.errorf("Solving %s failed: %s", month, error.getClass().getName());
            try {
                store.writingIn(run.generation, () -> {
                    // the count of the plan as it was last saved: the run's may belong to a newer, unsaved one
                    StoredPlan saved = store.plan(month).orElse(null);
                    Plan p = saved == null ? plan(month) : saved.plan();
                    // with the time as stored: a new one may be longer and push a plan at the limit over it
                    Instant updated = saved == null ? Instant.now() : p.updated();
                    store.savePlan(new Plan(Plan.FORMAT, 1, p.month(), PlanStatus.FAILED, p.score(), p.seed(),
                            updated, sorted(p.assignments()), p.stopReason()),
                            saved == null ? 0 : saved.hardViolations(), run.elapsedMillis);
                });
            } finally {
                runs.remove(month, run);
            }
        }
    }

    // Edits

    /**
     * The body of a cell change: the new cell, and optionally what the sender saw in the cell before ({@code expected}).
     * Without it the cell is set as sent; with it the change is refused (409 plan.cellConflict) when someone else
     * changed the cell meanwhile.
     */
    public record CellEdit(String personId, LocalDate date, String shiftId, boolean compRest, boolean pinned, Expected expected) {
        /** The cell as the sender saw it. */
        public record Expected(String shiftId, boolean compRest, boolean pinned) {
        }

        public PlanAssignment cell() {
            return new PlanAssignment(personId, date, shiftId, compRest, pinned);
        }
    }

    /** Sets one cell; a planner's cell is normally pinned. */
    public Plan setCell(YearMonth month, PlanAssignment cell) {
        return setCell(month, cell, null);
    }

    /** {@link #setCell(YearMonth, PlanAssignment)}; with {@code expected} only while the cell still is as that. */
    public Plan setCell(YearMonth month, PlanAssignment cell, CellEdit.Expected expected) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            checkCell(dataset(), month, cell);
            Plan p = plan(month);
            if (expected != null) {
                requireCell(p, cell.personId(), cell.date(), expected);
            }
            requireAwake(dataset(), p, List.of(cell));
            return saveCells(month, p, List.of(cell));
        }
    }

    /** Refuses a cell of an unknown person or shift, outside the month, or with a duty on compensatory rest. */
    private static void checkCell(Dataset d, YearMonth month, PlanAssignment cell) {
        if (cell.personId() == null || d.people().stream().noneMatch(p -> p.id().equals(cell.personId()))) {
            throw ApiErrors.error(Status.BAD_REQUEST, "cell.unknownPerson",
                    params("personId", cell.personId()), "Unbekannte Person");
        }
        if (cell.date() == null || !YearMonth.from(cell.date()).equals(month)) {
            throw ApiErrors.error(Status.BAD_REQUEST, "cell.outsideMonth",
                    params("date", String.valueOf(cell.date()), "month", month.toString()),
                    "Datum liegt nicht im Monat");
        }
        if (cell.shiftId() != null && d.shifts().stream().noneMatch(s -> s.id().equals(cell.shiftId()))) {
            throw ApiErrors.error(Status.BAD_REQUEST, "cell.unknownShift", params("shiftId", cell.shiftId()),
                    "Unbekannte Schicht");
        }
        if (cell.shiftId() != null && cell.compRest()) {
            throw ApiErrors.error(Status.BAD_REQUEST, "cell.compRestWithShift",
                    "Ein Ersatzruhetag hat keinen Dienst");
        }
    }

    /** The ids of the shifts that rest. */
    private static Set<String> resting(Dataset d) {
        return d.shifts().stream().filter(ShiftType::resting).map(ShiftType::id).collect(Collectors.toSet());
    }

    /** 409 cell.restingShift when one of these cells sets a duty on a resting shift that the plan does not have there. */
    private static void requireAwake(Dataset d, Plan p, List<PlanAssignment> cells) {
        Set<String> resting = resting(d);
        for (PlanAssignment c : cells) {
            if (resting.contains(c.shiftId()) && !c.shiftId().equals(cellOf(p, c.personId(), c.date()).shiftId())) {
                throw restingShift(Status.CONFLICT, "cell.restingShift", c);
            }
        }
    }

    /**
     * The same for the cells and fixed duties an undo sends: the ones a change took out of the month may come back
     * ({@link #taken}).
     */
    private void requireAwakeOrTaken(Dataset d, YearMonth month, List<PlanAssignment> cells) {
        Set<String> was = taken.getOrDefault(month, Set.of());
        requireAwake(d, plan(month), cells.stream()
                .filter(c -> !was.contains(duty(c.personId(), c.date(), c.shiftId()))).toList());
    }

    private static String duty(String personId, LocalDate date, String shiftId) {
        return personId + "/" + date + "/" + shiftId;
    }

    private static WebApplicationException restingShift(Status status, String code, PlanAssignment c) {
        return ApiErrors.error(status, code,
                params("shiftId", c.shiftId(), "personId", c.personId(), "date", c.date().toString()),
                "Die Schicht ruht und lässt sich in offenen Monaten nicht mehr planen");
    }

    /**
     * This period without the wishes and fixed duties of an open month on a shift resting in {@code d} that the stored
     * period does not have; {@code left} gets one entry for each. The ones it has stay, and a duty of the previous
     * month is no planning.
     */
    Period withoutNewResting(Dataset d, Period period, List<Issue> left) {
        Set<String> resting = resting(d);
        if (resting.isEmpty() || isClosed(period.month())) {
            return period;
        }
        Period stored = period(period.month());
        List<Wish> wishes = new ArrayList<>();
        for (Wish w : list(period.wishes())) {
            if (resting.contains(w.shiftId()) && !list(stored.wishes()).contains(w)) {
                left.add(restingInput("wish", w.shiftId(), w.personId(), w.date()));
            } else {
                wishes.add(w);
            }
        }
        List<FixedAssignment> fixed = new ArrayList<>();
        for (FixedAssignment f : list(period.fixed())) {
            if (resting.contains(f.shiftId()) && !list(stored.fixed()).contains(f)) {
                left.add(restingInput("fixed", f.shiftId(), f.personId(), f.date()));
            } else {
                fixed.add(f);
            }
        }
        return new Period(period.month(), period.absences(), wishes, fixed, period.previousDuties());
    }

    private static Issue restingInput(String kind, String shiftId, String personId, LocalDate date) {
        return new Issue("period.restingShift",
                params("kind", kind, "shiftId", shiftId, "personId", personId, "date", date.toString()));
    }

    /** The cell of a person on a day as stored; a free, unpinned cell when the plan has none. */
    private static PlanAssignment cellOf(Plan p, String personId, LocalDate date) {
        return p.assignments().stream().filter(a -> a.personId().equals(personId) && a.date().equals(date))
                .findFirst().orElse(new PlanAssignment(personId, date, null, false, false));
    }

    /** 409 plan.cellConflict unless the cell is still as the sender saw it. */
    private static void requireCell(Plan p, String personId, LocalDate date, CellEdit.Expected expected) {
        PlanAssignment a = cellOf(p, personId, date);
        CellEdit.Expected now = new CellEdit.Expected(a.shiftId(), a.compRest(), a.pinned());
        if (!now.equals(expected)) {
            throw ApiErrors.error(Status.CONFLICT, "plan.cellConflict",
                    params("personId", personId, "date", date.toString(), "shiftId", String.valueOf(now.shiftId())),
                    "Die Zelle wurde inzwischen geändert");
        }
    }

    /** The plan with these cells in place of the ones of the same person and day. */
    private static List<PlanAssignment> replaced(Plan p, List<PlanAssignment> changed) {
        Set<String> keys = changed.stream().map(c -> c.personId() + "/" + c.date()).collect(Collectors.toSet());
        List<PlanAssignment> cells = new ArrayList<>(p.assignments().stream()
                .filter(a -> !keys.contains(a.personId() + "/" + a.date())).toList());
        cells.addAll(changed);
        return cells;
    }

    /** Stores the plan with these cells changed, rescored; an empty plan becomes STOPPED (begun by hand). */
    private Plan saveCells(YearMonth month, Plan p, List<PlanAssignment> changed) {
        Plan base = p.status() == PlanStatus.EMPTY ? stopped(p, StopReason.BY_HAND) : p;
        return saveRescored(month, with(base, base.status(), p.score(), replaced(p, changed)));
    }

    /**
     * One cell of a swap: the person and day, and optionally what the sender saw in it (as for {@link CellEdit}).
     * {@code expectedOther}: on two days, optionally what the sender saw in this person's cell on the other day.
     */
    public record SwapCell(String personId, LocalDate date, CellEdit.Expected expected, CellEdit.Expected expectedOther) {
    }

    /**
     * Two people swap duties ("Tauschen"). On the same day the two cells change places. On two days both cells need
     * a duty: each person takes the other's duty and is free on the own day, which needs each person free on the
     * other day.
     */
    public record SwapRequest(SwapCell a, SwapCell b) {
    }

    /** A stored swap: the plan and the changed cells as they were ({@code before}) and are now ({@code after}). */
    public record SwapResult(Plan plan, List<PlanAssignment> before, List<PlanAssignment> after) {
    }

    /** The undo of a swap: the cells become {@code before} again while they are still {@code after}. */
    public record SwapUndo(List<PlanAssignment> before, List<PlanAssignment> after) {
    }

    /**
     * What a swap would change for one person: the key figures before and after, the hits with a penalty that are
     * new or changed ({@code added}) and those of a rule, text and day that are gone ({@code removed}).
     */
    public record SwapPerson(String personId, PersonStats before, PersonStats after, List<ConstraintHit> added,
            List<ConstraintHit> removed) {
    }

    /** A swap not stored: the changed cells before and after, and what it means for both people. */
    public record SwapPreview(List<PlanAssignment> before, List<PlanAssignment> after, List<SwapPerson> people) {
    }

    /** Swaps duties in one step; see {@link SwapRequest}. Nothing is stored when anything is refused. */
    public SwapResult swap(YearMonth month, SwapRequest r) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            Plan p = plan(month);
            List<PlanAssignment> after = swapped(month, p, r);
            List<PlanAssignment> before = after.stream().map(a -> cellOf(p, a.personId(), a.date())).toList();
            return new SwapResult(saveCells(month, p, after), before, after);
        }
    }

    /** What {@link #swap} would do, without storing it: hours and the rule hits that come or go for both people. */
    public SwapPreview previewSwap(YearMonth month, SwapRequest r) {
        requireOpen(month);
        requireNotSolving(month);
        Plan p = plan(month);
        List<PlanAssignment> after = swapped(month, p, r);
        List<PlanAssignment> before = after.stream().map(a -> cellOf(p, a.personId(), a.date())).toList();
        PlanningInput now = input(month, p.assignments());
        PlanningInput then = input(month, replaced(p, after));
        PlanningFacade f = facade();
        List<SwapPerson> people = new ArrayList<>();
        for (String personId : List.of(r.a().personId(), r.b().personId())) {
            var was = f.explain(now, personId);
            var will = f.explain(then, personId);
            List<ConstraintHit> added = will.hits().stream().filter(h -> h.score() < 0 && !was.hits().contains(h))
                    .toList();
            Set<String> still = will.hits().stream().filter(h -> h.score() < 0).map(PlanService::hitKey)
                    .collect(Collectors.toSet());
            List<ConstraintHit> removed = was.hits().stream()
                    .filter(h -> h.score() < 0 && !still.contains(hitKey(h))).toList();
            people.add(new SwapPerson(personId, was.stats(), will.stats(), added, removed));
        }
        return new SwapPreview(before, after, people);
    }

    /** A hit without its values: the rule, the text and the day. */
    private static String hitKey(ConstraintHit h) {
        return h.constraintId() + "/" + h.code() + "/" + h.date();
    }

    /** Takes a swap back; 409 plan.cellConflict when one of its cells changed since. */
    public Plan undoSwap(YearMonth month, SwapUndo u) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            List<PlanAssignment> before = u == null ? null : u.before();
            List<PlanAssignment> after = u == null ? null : u.after();
            if (before == null || after == null || before.isEmpty() || before.size() > 4
                    || before.size() != after.size() || before.contains(null) || after.contains(null)) {
                throw ApiErrors.error(Status.BAD_REQUEST, "swap.undoInvalid", "Rückgängig nicht möglich");
            }
            Dataset d = dataset();
            Set<String> keys = new HashSet<>();
            for (int i = 0; i < before.size(); i++) {
                PlanAssignment b = before.get(i);
                PlanAssignment a = after.get(i);
                checkCell(d, month, b);
                if (!b.personId().equals(a.personId()) || !b.date().equals(a.date())
                        || !keys.add(b.personId() + "/" + b.date())) {
                    throw ApiErrors.error(Status.BAD_REQUEST, "swap.undoInvalid", "Rückgängig nicht möglich");
                }
            }
            Plan p = plan(month);
            for (PlanAssignment a : after) {
                requireCell(p, a.personId(), a.date(), new CellEdit.Expected(a.shiftId(), a.compRest(), a.pinned()));
            }
            // a duty on a resting shift may only move back
            List<String> now = after.stream().map(PlanAssignment::shiftId).toList();
            List<String> then = before.stream().map(PlanAssignment::shiftId).toList();
            Set<String> resting = resting(d);
            for (PlanAssignment b : before) {
                if (resting.contains(b.shiftId())
                        && Collections.frequency(then, b.shiftId()) > Collections.frequency(now, b.shiftId())) {
                    throw restingShift(Status.CONFLICT, "cell.restingShift", b);
                }
            }
            return saveCells(month, p, before);
        }
    }

    /**
     * The cells a swap sets, pinned like any cell set by hand. Refuses (nothing changes): unknown people or days
     * outside the month (400), the same person twice, nothing to swap or two days without a duty in both cells
     * (400 swap.*), a cell that changed since the sender saw it (409 plan.cellConflict), compensatory rest, a day
     * fixed under Eingaben, a duty on a day of absence or in an area that is not the person's, and on two days a
     * person not free on the other day (409 swap.*), and a duty on a resting shift (409 cell.restingShift).
     */
    private List<PlanAssignment> swapped(YearMonth month, Plan p, SwapRequest r) {
        if (r == null || r.a() == null || r.b() == null) {
            throw ApiErrors.error(Status.BAD_REQUEST, "request.noCell", "Zelle fehlt");
        }
        Dataset d = dataset();
        SwapCell a = r.a();
        SwapCell b = r.b();
        checkCell(d, month, new PlanAssignment(a.personId(), a.date(), null, false, false));
        checkCell(d, month, new PlanAssignment(b.personId(), b.date(), null, false, false));
        if (a.personId().equals(b.personId())) {
            throw ApiErrors.error(Status.BAD_REQUEST, "swap.samePerson", "Tauschen geht nur zwischen zwei Personen");
        }
        for (SwapCell c : List.of(a, b)) {
            if (c.expected() != null) {
                requireCell(p, c.personId(), c.date(), c.expected());
            }
        }
        PlanAssignment ca = cellOf(p, a.personId(), a.date());
        PlanAssignment cb = cellOf(p, b.personId(), b.date());
        for (PlanAssignment c : List.of(ca, cb)) {
            if (c.compRest()) {
                throw ApiErrors.error(Status.CONFLICT, "swap.compRest",
                        params("personId", c.personId(), "date", c.date().toString()),
                        "Ein Ersatzruhetag lässt sich nicht tauschen");
            }
        }
        List<PlanAssignment> after;
        if (a.date().equals(b.date())) {
            if (Objects.equals(ca.shiftId(), cb.shiftId())) {
                throw ApiErrors.error(Status.BAD_REQUEST, "swap.nothing", "Es gibt nichts zu tauschen");
            }
            after = List.of(new PlanAssignment(a.personId(), a.date(), cb.shiftId(), false, true),
                    new PlanAssignment(b.personId(), b.date(), ca.shiftId(), false, true));
        } else {
            if (ca.shiftId() == null || cb.shiftId() == null) {
                throw ApiErrors.error(Status.BAD_REQUEST, "swap.twoDays",
                        "An zwei Tagen lässt sich nur tauschen, wenn beide Zellen einen Dienst haben");
            }
            // the cells that get the other duty: as the sender saw them, if sent, and free
            for (SwapCell x : List.of(a, b)) {
                if (x.expectedOther() != null) {
                    requireCell(p, x.personId(), (x == a ? b : a).date(), x.expectedOther());
                }
            }
            for (PlanAssignment c : List.of(cellOf(p, a.personId(), b.date()), cellOf(p, b.personId(), a.date()))) {
                if (c.shiftId() != null || c.compRest()) {
                    throw ApiErrors.error(Status.CONFLICT, "swap.notFree",
                            params("personId", c.personId(), "date", c.date().toString()),
                            "Die Person ist an dem anderen Tag nicht frei");
                }
            }
            after = List.of(new PlanAssignment(a.personId(), a.date(), null, false, true),
                    new PlanAssignment(b.personId(), b.date(), null, false, true),
                    new PlanAssignment(a.personId(), b.date(), cb.shiftId(), false, true),
                    new PlanAssignment(b.personId(), a.date(), ca.shiftId(), false, true));
        }
        requireAwake(d, p, after);
        Period period = period(month);
        for (PlanAssignment c : after) {
            Map<String, Object> at = params("personId", c.personId(), "date", c.date().toString());
            if (period.fixed().stream().anyMatch(f -> f.personId().equals(c.personId()) && f.date().equals(c.date()))) {
                throw ApiErrors.error(Status.CONFLICT, "swap.fixed", at, "Der Tag ist unter Eingaben fest vorgegeben");
            }
            if (c.shiftId() == null) {
                continue;
            }
            if (period.absences().stream().anyMatch(x -> x.personId().equals(c.personId()) && x.date().equals(c.date()))) {
                throw ApiErrors.error(Status.CONFLICT, "swap.absent", at, "Die Person ist an dem Tag abwesend");
            }
            String area = d.shifts().stream().filter(s -> s.id().equals(c.shiftId())).map(ShiftType::areaId)
                    .findFirst().orElse(null);
            boolean own = d.people().stream()
                    .anyMatch(x -> x.id().equals(c.personId()) && x.areaIds() != null && x.areaIds().contains(area));
            if (!own) {
                throw ApiErrors.error(Status.CONFLICT, "swap.area",
                        params("personId", c.personId(), "shiftId", c.shiftId()),
                        "Die Schicht gehört nicht zu den Bereichen der Person");
            }
        }
        return after;
    }

    /**
     * What saving a period did.
     *
     * @param period the period as stored
     * @param replacedCells the plan cells, with their pins, that fixed duties added or changed by this save
     *        replaced; the undo of the save sends them back as {@code restore}
     * @param planHash fingerprint of the plan's cells after the save; the undo sends it back as {@code restoreHash}
     */
    public record PeriodSaved(long revision, Period period, List<PlanAssignment> replacedCells, String planHash) {
    }

    /**
     * Saves a changed period if it is based on the stored revision. Fixed duties that were added or changed are
     * written into the plan's cells (pinned), cells whose fixed duty was removed are unpinned, so that the plan
     * follows the input.
     *
     * @param expectedRevision the revision the change is based on; null only for imports
     * @return the new revision
     */
    public long savePeriod(Period period, Long expectedRevision) {
        synchronized (lock(period.month())) {
            return savePeriod(period, expectedRevision, List.of(), Map.of(), expectedRevision != null).revision();
        }
    }

    /**
     * {@link #savePeriod(Period, Long)}; a cell whose fixed duty this save removes and that still shows it, pinned,
     * becomes the cell of {@code restore} for that person and day instead of being unpinned (the undo of an added
     * fixed duty brings back the cell it replaced). That happens only while the plan's cells are as the save to undo
     * left them ({@code restoreHash}); after a solve or another change of a cell the cells are only unpinned. An undo
     * ({@code undo}) brings absences back as they were sent, as an import does: an absence known before the planning
     * keeps no replaced duty instead of getting 0.
     */
    public PeriodSaved savePeriod(Period period, Long expectedRevision, List<PlanAssignment> restore,
            String restoreHash, boolean undo) {
        synchronized (lock(period.month())) {
            if (!restore.isEmpty()) {
                Dataset d = dataset();
                requireCells(period.month(), d, restore, "request.periodFormat");
                Set<String> shifts = d.shifts().stream().map(ShiftType::id).collect(Collectors.toSet());
                for (PlanAssignment c : restore) {
                    if (c.shiftId() != null && !shifts.contains(c.shiftId())) {
                        throw ApiErrors.error(Status.BAD_REQUEST, "cell.unknownShift", params("shiftId", c.shiftId()),
                                "Unbekannte Schicht");
                    }
                }
            }
            boolean current = restoreHash != null && restoreHash.equals(planHash(period.month()));
            if (current) {
                requireAwakeOrTaken(dataset(), period.month(), restore);
            }
            return savePeriod(period, expectedRevision, current ? restore : List.of(), Map.of(),
                    expectedRevision != null && !undo);
        }
    }

    /**
     * Saves the period and the plan that follows it; {@code cells} (by person and day) replace plan cells last. The
     * plan is scored before anything is stored, so that a failing analysis stores neither. The caller holds the
     * month's lock.
     */
    private PeriodSaved savePeriod(Period period, Long expectedRevision, List<PlanAssignment> restore,
            Map<String, PlanAssignment> cells, boolean entered) {
        YearMonth month = period.month();
        requireOpen(month);
        Map<String, FixedAssignment> before = fixedByCell(period(month));
        Map<String, FixedAssignment> after = fixedByCell(period);
        if (!before.equals(after)) {
            requireNotSolving(month);
        }
        period = withReplacedDuties(period, entered);
        List<PlanAssignment> replaced = new ArrayList<>();
        Set<String> gone = new HashSet<>();
        before.forEach((key, f) -> {
            if (!f.equals(after.get(key))) {
                gone.add(duty(f.personId(), f.date(), f.shiftId()));
            }
        });
        Plan scored = null;
        int hardViolations = 0;
        if ((!before.equals(after) || !cells.isEmpty()) && store.plan(month).isPresent()) {
            Plan p = plan(month);
            Map<String, PlanAssignment> next = new LinkedHashMap<>();
            p.assignments().forEach(a -> next.put(a.personId() + "/" + a.date(), a));
            Map<String, PlanAssignment> back = new HashMap<>();
            restore.forEach(c -> back.put(c.personId() + "/" + c.date(), c));
            // Only cells that still show the old fixed duty (or none) follow; a cell a planner pinned to something
            // else keeps the planner's value.
            before.forEach((key, f) -> {
                PlanAssignment a = next.get(key);
                if (!after.containsKey(key) && a != null && showsFixed(a, f)) {
                    next.put(key, a.pinned() && back.containsKey(key) ? back.get(key)
                            : new PlanAssignment(a.personId(), a.date(), a.shiftId(), a.compRest(), false));
                }
            });
            after.forEach((key, f) -> {
                PlanAssignment a = next.get(key);
                FixedAssignment old = before.get(key);
                if (!f.equals(old) && (a == null || !a.pinned() || old != null && showsFixed(a, old))) {
                    replaced.add(a != null ? a : new PlanAssignment(f.personId(), f.date(), null, false, false));
                    next.put(key, new PlanAssignment(f.personId(), f.date(), f.shiftId(), false, true));
                }
            });
            next.putAll(cells);
            List<PlanAssignment> changed = followFixed(period, List.copyOf(next.values()));
            Set<String> now = changed.stream().map(a -> duty(a.personId(), a.date(), a.shiftId()))
                    .collect(Collectors.toSet());
            p.assignments().stream().filter(a -> a.shiftId() != null)
                    .map(a -> duty(a.personId(), a.date(), a.shiftId())).filter(x -> !now.contains(x))
                    .forEach(gone::add);
            PlanAnalysis analysis = facade().analyze(input(period, changed));
            scored = with(p, p.status(), analysis.score(), changed);
            hardViolations = analysis.hardViolations();
        }
        long revision;
        long elapsed = scored == null ? 0 : store.plan(month).map(StoredPlan::elapsedMillis).orElse(0L);
        try {
            // one transaction: a failing plan write leaves the period as it was
            revision = store.savePeriod(period, expectedRevision, scored, hardViolations, elapsed);
        } catch (Store.ConflictException e) {
            throw ApiErrors.error(Status.CONFLICT, "period.conflict",
                    params("month", month.toString(),
                            "revision", store.storedPeriod(month).map(Store.StoredPeriod::revision).orElse(0L)),
                    "Der Planungsmonat wurde inzwischen geändert, bitte neu laden");
        }
        taken.computeIfAbsent(month, m -> new HashSet<>()).addAll(gone);
        return new PeriodSaved(revision, period, replaced, planHash(month));
    }

    /**
     * The cells with the month's fixed duty on each day where a cell is not pinned and shows something else, or where
     * a person with cells has none: the analysis counts the fixed duty there, so the stored plan shows it too. A cell
     * pinned by planners keeps its value; a plan without cells stays without.
     */
    private static List<PlanAssignment> followFixed(Period period, List<PlanAssignment> cells) {
        if (cells.isEmpty()) {
            return cells;
        }
        Map<String, PlanAssignment> next = new LinkedHashMap<>();
        cells.forEach(a -> next.put(a.personId() + "/" + a.date(), a));
        Set<String> people = cells.stream().map(PlanAssignment::personId).collect(Collectors.toSet());
        for (FixedAssignment f : list(period.fixed())) {
            String key = f.personId() + "/" + f.date();
            PlanAssignment a = next.get(key);
            if (a == null ? people.contains(f.personId()) : !a.pinned() && !showsFixed(a, f)) {
                next.put(key, new PlanAssignment(f.personId(), f.date(), f.shiftId(), false, true));
            }
        }
        return List.copyOf(next.values());
    }

    private static boolean showsFixed(PlanAssignment a, FixedAssignment f) {
        return !a.compRest() && Objects.equals(a.shiftId(), f.shiftId());
    }

    private static Map<String, FixedAssignment> fixedByCell(Period period) {
        return period.fixed().stream().collect(Collectors.toMap(f -> f.personId() + "/" + f.date(), f -> f,
                (a, b) -> b));
    }

    /**
     * Enters an absence from the plan (a sick note) in one step: the absence goes into the period (the duties it
     * replaces credited as for an absence entered under Eingaben), the person's duties and compensatory rest days
     * on those days leave the plan (they become gaps), and fixed entries with a duty there leave the period. Fixed
     * duties and fixed entries in the range need {@code confirm}. Not in a closed month or while solving; the
     * period revision must be the stored one. Period and plan are stored together or not at all.
     */
    public AbsenceChange enterAbsence(YearMonth month, AbsenceRequest r) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            Dataset d = dataset();
            requireRange(month, d, r.personId(), r.from(), r.to());
            if (r.typeCode() == null || list(d.absenceTypes()).stream().noneMatch(t -> t.code().equals(r.typeCode()))) {
                throw ApiErrors.error(Status.BAD_REQUEST, "import.unknownAbsenceType",
                        params("personId", r.personId(), "typeCode", r.typeCode(), "date", r.from().toString()),
                        "Unbekannte Abwesenheitsart");
            }
            if (r.revision() == null) {
                throw ApiErrors.error(Status.BAD_REQUEST, "period.revisionMissing",
                        "Revision des Planungsmonats fehlt");
            }
            Period p = period(month);
            List<Absence> replaced = p.absences().stream().filter(a -> inRange(a.personId(), a.date(), r)).toList();
            List<FixedAssignment> fixed = p.fixed().stream()
                    .filter(f -> f.shiftId() != null && inRange(f.personId(), f.date(), r)).toList();
            List<PlanAssignment> cells = plan(month).assignments().stream()
                    .filter(a -> (a.shiftId() != null || a.compRest()) && inRange(a.personId(), a.date(), r))
                    .toList();
            Set<LocalDate> pinned = new HashSet<>();
            fixed.forEach(f -> pinned.add(f.date()));
            cells.stream().filter(PlanAssignment::pinned).forEach(a -> pinned.add(a.date()));
            if (!Boolean.TRUE.equals(r.confirm()) && !pinned.isEmpty()) {
                throw ApiErrors.error(Status.CONFLICT, "absence.confirm", params("count", pinned.size()),
                        "Fixierte Dienste werden entfernt, bitte bestätigen");
            }
            List<Absence> absences = new ArrayList<>(p.absences().stream().filter(a -> !replaced.contains(a)).toList());
            for (LocalDate day = r.from(); !day.isAfter(r.to()); day = day.plusDays(1)) {
                absences.add(new Absence(r.personId(), day, r.typeCode()));
            }
            Period changed = new Period(month, absences, p.wishes(),
                    p.fixed().stream().filter(f -> !fixed.contains(f)).toList(), p.previousDuties());
            Map<String, PlanAssignment> free = new HashMap<>();
            cells.forEach(a -> free.put(a.personId() + "/" + a.date(),
                    new PlanAssignment(a.personId(), a.date(), null, false, false)));
            // the duties are still in the stored plan while the period is prepared, so that the absence credits the
            // duty it replaces
            long revision = savePeriod(changed, r.revision(), List.of(), free, true).revision();
            return new AbsenceChange(revision, period(month), plan(month), replaced, fixed, cells, planHash(month));
        }
    }

    /**
     * Undoes {@link #enterAbsence}: refused (409 {@code absence.undoGone}) when the plan changed in any cell since
     * the absence was entered (its {@code planHash}: a cell set by hand, a solve, pinning or unpinning; someone may
     * have taken a freed duty) or an absence type or shift to restore no longer exists, and (409
     * {@code period.conflict}) when the period was changed. A duty on a resting shift comes back only if a change took
     * it (409 {@code cell.restingShift}). Malformed lists are refused with 400.
     */
    public AbsenceChange undoAbsence(YearMonth month, AbsenceUndo u) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            Dataset d = dataset();
            requireRange(month, d, u.personId(), u.from(), u.to());
            if (u.revision() == null) {
                throw ApiErrors.error(Status.BAD_REQUEST, "period.revisionMissing",
                        "Revision des Planungsmonats fehlt");
            }
            List<PlanAssignment> cells = list(u.cells());
            List<Absence> back = list(u.absences());
            List<FixedAssignment> fixedBack = list(u.fixed());
            requireCells(month, d, cells, "absence.undoInvalid");
            // two entries of a person on one day are accepted with a warning: they may come back as they were
            for (Absence a : back) {
                if (a == null || a.personId() == null || a.date() == null || a.typeCode() == null) {
                    throw invalidUndo();
                }
                if (a.replacedHours() != null && !(a.replacedHours() >= 0 && a.replacedHours() <= 24)) {
                    throw ApiErrors.error(Status.BAD_REQUEST, "import.badReplacedHours", params("personId",
                            a.personId(), "date", a.date().toString(), "replacedHours", a.replacedHours()),
                            "Ungültige Stunden des ersetzten Dienstes");
                }
            }
            for (FixedAssignment f : fixedBack) {
                if (f == null || f.personId() == null || f.date() == null) {
                    throw invalidUndo();
                }
            }
            if (u.planHash() == null) {
                throw invalidUndo();
            }
            // what comes back belongs to the range and must still exist: an absence type or shift removed since
            // makes the undo impossible, and so does any change of the plan since
            AbsenceRequest range = new AbsenceRequest(u.personId(), u.from(), u.to(), null, null, null);
            Set<String> types = list(d.absenceTypes()).stream().map(t -> t.code()).collect(Collectors.toSet());
            Set<String> shifts = d.shifts().stream().map(ShiftType::id).collect(Collectors.toSet());
            boolean gone = !u.planHash().equals(planHash(month))
                    || back.stream().anyMatch(a -> !types.contains(a.typeCode()) || !inRange(a.personId(), a.date(), range))
                    || fixedBack.stream()
                            .anyMatch(f -> !shifts.contains(f.shiftId()) || !inRange(f.personId(), f.date(), range))
                    || cells.stream().anyMatch(c -> c.shiftId() != null && !shifts.contains(c.shiftId())
                            || !inRange(c.personId(), c.date(), range));
            if (gone) {
                throw ApiErrors.error(Status.CONFLICT, "absence.undoGone", params("month", month.toString()),
                        "Inzwischen geändert, Rückgängig ist nicht mehr möglich");
            }
            requireAwakeOrTaken(d, month, Stream.concat(cells.stream(), fixedBack.stream()
                    .map(f -> new PlanAssignment(f.personId(), f.date(), f.shiftId(), false, true))).toList());
            Period p = period(month);
            List<Absence> absences = new ArrayList<>(p.absences().stream()
                    .filter(a -> !inRange(a.personId(), a.date(), range)).toList());
            absences.addAll(back);
            List<FixedAssignment> fixed = new ArrayList<>(p.fixed());
            fixed.addAll(fixedBack);
            Map<String, PlanAssignment> restored = new HashMap<>();
            cells.forEach(c -> restored.put(c.personId() + "/" + c.date(), c));
            long revision = savePeriod(new Period(month, absences, p.wishes(), fixed, p.previousDuties()),
                    u.revision(), List.of(), restored, false).revision();
            return new AbsenceChange(revision, period(month), plan(month), List.of(), List.of(), List.of(),
                    planHash(month));
        }
    }

    /** Fingerprint of the plan's cells, with their pins. */
    private String planHash(YearMonth month) {
        return hash(plan(month).assignments());
    }

    private static WebApplicationException invalidUndo() {
        return ApiErrors.error(Status.BAD_REQUEST, "absence.undoInvalid", "Ungültige Angaben zum Rückgängigmachen");
    }

    /** Cells a page sends back: each person and day once, a known person, in the month, no rest day with a duty. */
    private static void requireCells(YearMonth month, Dataset d, List<PlanAssignment> cells, String code) {
        Set<String> seen = new HashSet<>();
        for (PlanAssignment c : cells) {
            if (c == null || c.personId() == null || c.date() == null || !seen.add(c.personId() + "/" + c.date())) {
                throw ApiErrors.error(Status.BAD_REQUEST, code, "Leere oder doppelte Zelle");
            }
            if (d.people().stream().noneMatch(p -> p.id().equals(c.personId()))) {
                throw ApiErrors.error(Status.BAD_REQUEST, "cell.unknownPerson", params("personId", c.personId()),
                        "Unbekannte Person");
            }
            if (!YearMonth.from(c.date()).equals(month)) {
                throw ApiErrors.error(Status.BAD_REQUEST, "cell.outsideMonth",
                        params("date", c.date().toString(), "month", month.toString()), "Datum liegt nicht im Monat");
            }
            if (c.shiftId() != null && c.compRest()) {
                throw ApiErrors.error(Status.BAD_REQUEST, "cell.compRestWithShift",
                        "Ein Ersatzruhetag hat keinen Dienst");
            }
        }
    }

    private static <T> List<T> list(List<T> l) {
        return l == null ? List.of() : l;
    }

    private void requireRange(YearMonth month, Dataset d, String personId, LocalDate from, LocalDate to) {
        if (personId == null || d.people().stream().noneMatch(p -> p.id().equals(personId))) {
            throw ApiErrors.error(Status.BAD_REQUEST, "cell.unknownPerson", params("personId", personId),
                    "Unbekannte Person");
        }
        for (LocalDate date : new LocalDate[] { from, to }) {
            if (date == null || !YearMonth.from(date).equals(month)) {
                throw ApiErrors.error(Status.BAD_REQUEST, "cell.outsideMonth",
                        params("date", String.valueOf(date), "month", month.toString()), "Datum liegt nicht im Monat");
            }
        }
        if (to.isBefore(from)) {
            throw ApiErrors.error(Status.BAD_REQUEST, "absence.range", "Das Ende liegt vor dem Beginn");
        }
    }

    private static boolean inRange(String personId, LocalDate date, AbsenceRequest r) {
        return r.personId().equals(personId) && !date.isBefore(r.from()) && !date.isAfter(r.to());
    }

    /**
     * Pins every cell of the month that holds a duty or compensatory rest, so that the next solve keeps them; free
     * days stay open, so a gap can still be filled there (by the solver or a person asked on request).
     */
    public Plan pin(YearMonth month, String expectedVersion) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            requireVersion(month, expectedVersion);
            Plan p = plan(month);
            List<PlanAssignment> cells = p.assignments().stream()
                    .map(a -> !a.pinned() && (a.shiftId() != null || a.compRest())
                            ? new PlanAssignment(a.personId(), a.date(), a.shiftId(), a.compRest(), true)
                            : a)
                    .toList();
            Plan pinned = with(p, p.status(), p.score(), cells);
            StoredPlan stored = store.plan(month).orElse(null);
            store.savePlan(pinned, stored == null ? 0 : stored.hardViolations(),
                    stored == null ? 0 : stored.elapsedMillis());
            return pinned;
        }
    }

    /**
     * 409 {@code plan.changed} unless the stored plan is the one the sender saw: its version is the time of its last
     * write ({@link Plan#updated()}, "none" without a plan). Every change of the cells sets another one, and a restore
     * brings the plan of the backup with its own time, so a window that shows another plan than the stored one cannot
     * pin, release, plan or close what it does not show (a window that saw exactly the backed-up plan sees the same cells).
     */
    private void requireVersion(YearMonth month, String expected) {
        Instant stored = plan(month).updated();
        boolean same;
        try {
            same = stored == null ? "none".equals(expected) : stored.equals(Instant.parse(expected));
        } catch (java.time.format.DateTimeParseException e) {
            same = false;
        }
        if (!same) {
            throw ApiErrors.error(Status.CONFLICT, "plan.changed", params("month", month.toString()),
                    "Der Plan wurde inzwischen geändert, bitte neu laden");
        }
    }

    /** Releases all pins except those that come from {@link Period#fixed()}. */
    public Plan unpin(YearMonth month, String expectedVersion) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            requireVersion(month, expectedVersion);
            Set<String> fixed = period(month).fixed().stream().map(f -> f.personId() + "/" + f.date())
                    .collect(Collectors.toSet());
            Plan p = plan(month);
            List<PlanAssignment> cells = p.assignments().stream()
                    .map(a -> a.pinned() && !fixed.contains(a.personId() + "/" + a.date())
                            ? new PlanAssignment(a.personId(), a.date(), a.shiftId(), a.compRest(), false)
                            : a)
                    .toList();
            Plan unpinned = with(p, p.status(), p.score(), cells);
            StoredPlan stored = store.plan(month).orElse(null);
            store.savePlan(unpinned, stored == null ? 0 : stored.hardViolations(),
                    stored == null ? 0 : stored.elapsedMillis());
            return unpinned;
        }
    }

    /** Replaces the plan by an imported plan document. */
    public Plan importPlan(YearMonth month, Plan plan) {
        synchronized (lock(month)) {
            requireOpen(month);
            requireNotSolving(month);
            if (plan == null || !Plan.FORMAT.equals(plan.format()) || plan.version() != 1) {
                throw ApiErrors.error(Status.BAD_REQUEST, "planImport.format",
                        params("format", Plan.FORMAT, "version", 1), "Kein Plan im passenden Format");
            }
            if (!month.equals(plan.month())) {
                throw ApiErrors.error(Status.BAD_REQUEST, "planImport.month", params("month", month.toString()),
                        "Der Plan gehört nicht zu diesem Monat");
            }
            Dataset d = dataset();
            Set<String> people = d.people().stream().map(p -> p.id()).collect(Collectors.toSet());
            Set<String> shifts = d.shifts().stream().map(s -> s.id()).collect(Collectors.toSet());
            List<PlanAssignment> cells = plan.assignments() == null ? List.of() : plan.assignments();
            Set<String> seen = new HashSet<>();
            for (PlanAssignment a : cells) {
                if (a == null || !seen.add(a.personId() + "/" + a.date())) {
                    throw ApiErrors.error(Status.BAD_REQUEST, "planImport.duplicate",
                            "Leere oder doppelte Zeile im Plan");
                }
                if (a.shiftId() != null && a.compRest() || !people.contains(a.personId())
                        || a.shiftId() != null && !shifts.contains(a.shiftId()) || a.date() == null
                        || !YearMonth.from(a.date()).equals(month)) {
                    throw ApiErrors.error(Status.BAD_REQUEST, "planImport.row",
                            params("personId", a.personId(), "date", String.valueOf(a.date()),
                                    "shiftId", a.shiftId()),
                            "Ungültige Zeile im Plan");
                }
            }
            Set<String> resting = resting(d);
            Plan stored = plan(month);
            for (PlanAssignment a : cells) {
                if (resting.contains(a.shiftId())
                        && !a.shiftId().equals(cellOf(stored, a.personId(), a.date()).shiftId())) {
                    throw restingShift(Status.BAD_REQUEST, "planImport.restingShift", a);
                }
            }
            // a status the file cannot keep becomes STOPPED for that reason; a STOPPED plan keeps its reason (none in
            // files from before the reason was kept)
            boolean unusable = plan.status() == null || plan.status() == PlanStatus.SOLVING
                    || plan.status() == PlanStatus.CLOSED;
            return saveRescored(month, new Plan(Plan.FORMAT, 1, month, unusable ? PlanStatus.STOPPED : plan.status(),
                    plan.score(), plan.seed(), Instant.now(), cells, unusable ? StopReason.PLAN_IMPORT : plan.stopReason()));
        }
    }

    /**
     * Stores other cells for the plan of an open month, keeping status, score and solve figures; used when master
     * data are removed with their references. The caller holds the month's lock.
     */
    void saveCells(YearMonth month, List<PlanAssignment> cells) {
        StoredPlan stored = store.plan(month).orElseThrow();
        Plan p = stored.plan();
        Period period = period(month);
        // a removed cell on a fixed day leaves the fixed duty there
        Set<String> kept = cells.stream().map(a -> a.personId() + "/" + a.date()).collect(Collectors.toSet());
        List<PlanAssignment> next = new ArrayList<>(cells);
        for (FixedAssignment f : list(period.fixed())) {
            String key = f.personId() + "/" + f.date();
            if (!kept.contains(key) && p.assignments().stream()
                    .anyMatch(a -> a.personId().equals(f.personId()) && a.date().equals(f.date()))) {
                next.add(new PlanAssignment(f.personId(), f.date(), f.shiftId(), false, true));
            }
        }
        store.savePlan(with(p, p.status(), p.score(), followFixed(period, next)), stored.hardViolations(),
                stored.elapsedMillis());
    }

    /** Scores the stored plan again with the current master data (when the planning is available). */
    void rescore(YearMonth month) {
        if (facades.isResolvable()) {
            saveRescored(month, plan(month));
        }
    }

    /**
     * A new absence entered in a month that has a plan keeps the duty it replaced: the hours of the plan's duty that
     * day, or 0 without one (for types that credit the planned duty). Absences that were there before keep what they
     * had (an absence known before the planning replaced nothing); without a plan nothing is known yet. An import
     * ({@code entered} false) brings no new values, the stored ones stay.
     */
    Period withReplacedDuties(Period period, boolean entered) {
        if (period.absences() == null || period.absences().isEmpty()) {
            return period;
        }
        Map<String, Absence> before = new HashMap<>();
        Period stored = period(period.month());
        for (Absence a : stored.absences() == null ? List.<Absence>of() : stored.absences()) {
            before.put(a.personId() + "|" + a.date(), a);
        }
        Plan plan = plan(period.month());
        if (plan.assignments().isEmpty()) {
            return period;
        }
        Map<String, PlanAssignment> duties = new HashMap<>();
        plan.assignments().forEach(x -> duties.put(x.personId() + "|" + x.date(), x));
        Map<String, ShiftType> shifts = new HashMap<>();
        store.dataset().map(Dataset::shifts).orElse(List.of()).forEach(s -> shifts.put(s.id(), s));
        String zone = store.rules().timeZone();
        app.dispofold.solver.TimeLine timeLine = new app.dispofold.solver.TimeLine(
                java.time.ZoneId.of(zone != null ? zone : Rules.DEFAULT_TIME_ZONE));
        List<Absence> absences = new ArrayList<>();
        for (Absence a : period.absences()) {
            String key = a.personId() + "|" + a.date();
            if (a.replacedHours() != null || before.containsKey(key)) {
                Double kept = a.replacedHours() != null ? a.replacedHours() : before.get(key).replacedHours();
                absences.add(new Absence(a.personId(), a.date(), a.typeCode(), kept));
                continue;
            }
            if (!entered) {
                absences.add(a);
                continue;
            }
            PlanAssignment duty = duties.get(key);
            ShiftType shift = duty == null || duty.compRest() || duty.shiftId() == null ? null : shifts.get(duty.shiftId());
            absences.add(new Absence(a.personId(), a.date(), a.typeCode(),
                    shift == null ? 0.0 : hours(shift, a.date(), timeLine)));
        }
        return new Period(period.month(), absences, period.wishes(), period.fixed(), period.previousDuties());
    }

    /**
     * Real length of a shift on this day in hours (over midnight: to the next day; equal times: 24 h), one hour more
     * or less in the nights the clock changes, as duties count.
     */
    static double hours(ShiftType s, LocalDate date, app.dispofold.solver.TimeLine timeLine) {
        int start = s.start().toSecondOfDay() / 60;
        int minutes = Math.floorMod(s.end().toSecondOfDay() / 60 - start, 24 * 60);
        minutes = minutes == 0 ? 24 * 60 : minutes;
        long from = timeLine.at(date, start);
        return Math.max(0, timeLine.at(date, start + minutes) - from) / 60.0;
    }

    // Month closing

    /**
     * Closes the month: writes per person the key figures, the hours account and the compensatory rest balance
     * after the month into the history (source "plan"; imported actual values of the same month still win) and
     * makes the month read-only until it is reopened.
     */
    public List<HistoryEntry> closeMonth(YearMonth month, String expectedVersion) {
        // with the previous month locked too, so that it cannot be reopened between the check and the save
        return withMonths(List.of(month.minusMonths(1), month), () -> {
            requireOpen(month);
            requireNotSolving(month);
            requireVersion(month, expectedVersion);
            Plan p = plan(month);
            if (p.assignments().isEmpty()) {
                throw ApiErrors.error(Status.CONFLICT, "plan.empty", params("month", month.toString()),
                        "Für diesen Monat gibt es keinen Plan");
            }
            // The balances carry from month to month: a planned previous month must be closed first.
            Plan previous = previousPlan(month);
            if (previous != null && previous.status() != PlanStatus.CLOSED) {
                throw ApiErrors.error(Status.CONFLICT, "plan.previousOpen",
                        params("month", month.toString(), "previous", month.minusMonths(1).toString()),
                        "Zuerst den Vormonat abschließen");
            }
            // evaluated as the closed month it becomes
            PlanningInput in = input(period(month), p.assignments(), true);
            PlanAnalysis analysis = facade().analyze(in);
            Map<String, Double> weekly = new HashMap<>();
            in.dataset().people().forEach(person -> weekly.put(person.id(), person.weeklyHours()));
            List<HistoryEntry> entries = analysis.people().stream()
                    .map(s -> new HistoryEntry(s.personId(), month.toString(), HistoryEntry.PLAN, s.nights(),
                            s.weekendsWorked(), s.holidays(), s.unpopular(), s.wishes(), s.wishesMet(),
                            s.plannedHours(), s.accountAfter(), s.compRestBalanceAfter(), s.compRestPlanned(),
                            s.compRestEarned(), weekly.get(s.personId()), s.freeDaysOpenAfter()))
                    .toList();
            StoredPlan stored = store.plan(month).orElseThrow();
            String before = inputHash(month);
            String after = inputHash(in);
            if (before.equals(after) || !before.equals(stored.inputHash())) {
                store.saveHistoryAndPlan(entries, with(p, PlanStatus.CLOSED, p.score(), p.assignments()),
                        stored.hardViolations(), stored.elapsedMillis());
                return entries;
            }
            // planned while a shift rested, which counts for nothing from now on: score, count and fingerprint too
            return store.transaction(() -> {
                store.saveHistoryAndPlan(entries, with(p, PlanStatus.CLOSED, analysis.score(), p.assignments()),
                        analysis.hardViolations(), stored.elapsedMillis());
                store.savePlanInputs(month, after, stored.previousHash());
                return entries;
            });
        });
    }

    /** Reopens a closed month; its closing entries leave the history until it is closed again. */
    public PlanState reopen(YearMonth month) {
        // with the next month locked too, so that it cannot be closed between the check and the save
        return withMonths(List.of(month, month.plusMonths(1)), () -> {
            Plan p = plan(month);
            if (p.status() != PlanStatus.CLOSED) {
                throw ApiErrors.error(Status.CONFLICT, "plan.notClosed", params("month", month.toString()),
                        "Der Monat ist nicht abgeschlossen");
            }
            // A closed next month was built on this month's balances: it must be reopened first.
            if (isClosed(month.plusMonths(1))) {
                throw ApiErrors.error(Status.CONFLICT, "plan.nextClosed",
                        params("month", month.toString(), "next", month.plusMonths(1).toString()),
                        "Zuerst den Folgemonat wieder öffnen");
            }
            StoredPlan stored = store.plan(month).orElseThrow();
            store.saveHistoryAndPlan(List.of(), stopped(p, StopReason.REOPEN), stored.hardViolations(),
                    stored.elapsedMillis());
            return state(month);
        });
    }

    /**
     * Runs the action while holding the locks of all given months (in month order, so that two callers cannot
     * deadlock); used by the import, which checks and saves several months as a whole, and by closing and reopening,
     * which check the neighbouring month.
     */
    public <T> T withMonths(List<YearMonth> months, java.util.function.Supplier<T> action) {
        List<YearMonth> sorted = months.stream().distinct().sorted().toList();
        return withMonths(sorted, 0, action);
    }

    private <T> T withMonths(List<YearMonth> months, int i, java.util.function.Supplier<T> action) {
        if (i == months.size()) {
            return action.get();
        }
        synchronized (lock(months.get(i))) {
            return withMonths(months, i + 1, action);
        }
    }

    // Helpers

    private Plan saveRescored(YearMonth month, Plan plan) {
        List<PlanAssignment> cells = followFixed(period(month), plan.assignments());
        PlanAnalysis analysis = facade().analyze(input(month, cells));
        Plan scored = with(plan, plan.status(), analysis.score(), cells);
        store.savePlan(scored, analysis.hardViolations(),
                store.plan(month).map(StoredPlan::elapsedMillis).orElse(0L));
        return scored;
    }

    void requireNotSolving(YearMonth month) {
        if (isSolving(month)) {
            throw ApiErrors.error(Status.CONFLICT, "plan.solving", params("month", month.toString()),
                    "Für diesen Monat läuft gerade eine Planung");
        }
    }

    void requireOpen(YearMonth month) {
        if (isClosed(month)) {
            throw ApiErrors.error(Status.CONFLICT, "plan.closed", params("month", month.toString()),
                    "Der Monat ist abgeschlossen; zum Ändern erst wieder öffnen");
        }
    }

    /** Parameters for an error; null values are left out. */
    static Map<String, Object> params(Object... keysAndValues) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            if (keysAndValues[i + 1] != null) {
                params.put((String) keysAndValues[i], keysAndValues[i + 1]);
            }
        }
        return params;
    }

    /** The plan with this status, score and cells; a STOPPED plan keeps its reason (see {@link Plan}). */
    private static Plan with(Plan p, PlanStatus status, String score, List<PlanAssignment> cells) {
        return new Plan(Plan.FORMAT, 1, p.month(), status, score, p.seed(), Instant.now(), sorted(cells), p.stopReason());
    }

    /** The plan as it is, STOPPED for this reason. */
    private static Plan stopped(Plan p, StopReason reason) {
        return new Plan(Plan.FORMAT, 1, p.month(), PlanStatus.STOPPED, p.score(), p.seed(), Instant.now(),
                sorted(p.assignments()), reason);
    }

    private static List<PlanAssignment> sorted(List<PlanAssignment> cells) {
        return cells.stream().filter(Objects::nonNull)
                .sorted(Comparator.comparing(PlanAssignment::personId).thenComparing(PlanAssignment::date))
                .toList();
    }
}
