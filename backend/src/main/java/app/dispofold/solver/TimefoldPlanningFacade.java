package app.dispofold.solver;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;

import app.dispofold.model.Candidate;
import app.dispofold.model.ConstraintHit;
import app.dispofold.model.ConstraintInfo;
import app.dispofold.model.CoverageSegment;
import app.dispofold.model.PersonExplanation;
import app.dispofold.model.PersonHit;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.ShorterShifts;
import app.dispofold.planning.PlanningFacade;
import app.dispofold.planning.PlanningInput;
import app.dispofold.planning.SolveOptions;
import app.dispofold.planning.SolveProgress;

import org.jboss.logging.Logger;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.solver.Solver;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.impl.solver.DefaultSolver;

/** Solves and evaluates rosters with Timefold. One solve per month at a time, each on its own thread. */
@ApplicationScoped
public class TimefoldPlanningFacade implements PlanningFacade {

    private static final Logger LOG = Logger.getLogger(TimefoldPlanningFacade.class);
    /** Progress events are throttled to this interval; the final one always goes out. */
    private static final long PROGRESS_INTERVAL_MILLIS = 1000;
    /**
     * When the search ended at its time limit: how long after the first duties for the target the shorter shifts and
     * the duties after them may take (see TargetFill); without a limit they can take longer than a short search.
     */
    static final long SHORTER_AFTER_TIME_LIMIT_MILLIS = 30_000;

    private final Map<YearMonth, Job> running = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "roster-solver");
        t.setDaemon(true);
        return t;
    });
    private final EnvironmentMode environmentMode;
    private volatile ScoreExplainer explainer;

    public TimefoldPlanningFacade() {
        this(EnvironmentMode.PHASE_ASSERT);
    }

    TimefoldPlanningFacade(EnvironmentMode environmentMode) {
        this.environmentMode = environmentMode;
    }

    @PreDestroy
    void shutdown() {
        running.values().forEach(job -> {
            job.stopRequested = true;
            if (job.solver != null) {
                job.solver.terminateEarly();
            }
        });
        executor.shutdownNow();
    }

    @Override
    public List<ConstraintInfo> constraintCatalog() {
        return ConstraintCatalog.ALL;
    }

    @Override
    public int rulesVersion() {
        return ConstraintCatalog.RULES_VERSION;
    }

    /** Test hook: the solver thread waits here before it builds the model. */
    static volatile CountDownLatch beforeModel;

    /** A solve of one month; the solver exists once the model is built. */
    private static final class Job {
        volatile Solver<Roster> solver;
        volatile boolean stopRequested;
    }

    /**
     * Returns at once. Building the model, the starting roster and the solver happens on the solver thread, so a
     * large month does not hold up the request or other users.
     */
    @Override
    public void solve(PlanningInput input, SolveOptions options, Consumer<SolveProgress> onProgress,
            Consumer<Throwable> onError) {
        YearMonth month = input.period().month();
        Job job = new Job();
        if (running.putIfAbsent(month, job) != null) {
            throw new IllegalStateException("A solve for " + month + " is already running");
        }
        long started = System.currentTimeMillis();
        executor.submit(() -> {
            try {
                CountDownLatch gate = beforeModel;
                if (gate != null) {
                    gate.await();
                }
                Roster roster = new RosterBuilder(input, false, options.gapsOnly()).build();
                InitialRoster.fill(roster);
                LOG.infof("Solving %s: %d people, %d segments, seed %d, model built in %d ms", month,
                        roster.getStaff().size(), roster.getSegments().size(), options.seed(),
                        System.currentTimeMillis() - started);
                Roster best = roster;
                boolean timeLimitReached = false;
                TargetFill.Result filled = new TargetFill.Result(0, false);
                int handed = 0;
                if (!job.stopRequested) {
                    Solver<Roster> solver = SolverFactory
                            .<Roster>create(SolverSetup.config(options, environmentMode,
                                    SolverSetup.swapsFindPartners(roster), RestaffMoves.applies(roster))).buildSolver();
                    MoveCounts counts = new MoveCounts();
                    roster.setMoveCounts(counts);
                    ((DefaultSolver<Roster>) solver).addPhaseLifecycleListener(counts);
                    long[] lastSent = {0};
                    solver.addEventListener(event -> {
                        long now = System.currentTimeMillis();
                        if (now - lastSent[0] >= PROGRESS_INTERVAL_MILLIS) {
                            lastSent[0] = now;
                            onProgress.accept(progress(event.getNewBestSolution(), now - started, false));
                        }
                    });
                    job.solver = solver;
                    if (!job.stopRequested) {
                        best = solver.solve(roster);
                        timeLimitReached = !job.stopRequested
                                && timeLimitReached(options, (DefaultSolver<Roster>) solver, counts);
                        boolean atTimeLimit = !job.stopRequested
                                && endedAtTimeLimit(options, (DefaultSolver<Roster>) solver, counts);
                        // Filling gaps only keeps the plan as it is but for the gaps (see GapFill).
                        if (!options.gapsOnly()) {
                            handed = StrictOrder.apply(best, explainer(), false, late(job, atTimeLimit));
                            // after a search that ended at its time limit the shorter shifts get a budget of their own
                            filled = TargetFill.fill(best, explainer(),
                                    atTimeLimit ? SHORTER_AFTER_TIME_LIMIT_MILLIS : Long.MAX_VALUE,
                                    System::currentTimeMillis);
                            handed += StrictOrder.apply(best, explainer(), true, late(job, atTimeLimit));
                        }
                    }
                }
                if (options.gapsOnly()) {
                    GapFill.trim(best);
                    handed = StrictOrder.apply(best, explainer(), true, late(job, timeLimitReached));
                }
                if (best.getScore() == null || options.gapsOnly()) {
                    best.setScore(explainer().explain(best).score());
                }
                long elapsed = System.currentTimeMillis() - started;
                LOG.infof("Solved %s in %d ms: %s", month, elapsed, best.getScore());
                if (roster.getMoveCounts() != null) {
                    // selected/steps/steps improving medium per kind of move; counts only
                    LOG.infof("Moves of %s: %s; duties given for the target %d%s, handed on in strict orders %d", month,
                            roster.getMoveCounts(), filled.given(),
                            filled.cut() ? ", shorter shifts after them cut after 30 s" : "", handed);
                }
                running.remove(month);
                SolveProgress last = progress(best, elapsed, true);
                onProgress.accept(new SolveProgress(last.score(), last.hardViolations(), last.elapsedMillis(), true,
                        last.assignments(), timeLimitReached));
            } catch (Throwable e) {
                running.remove(month);
                // Messages may contain data, so only the exception class is logged.
                LOG.errorf("Solving %s failed: %s", month, e.getClass().getName());
                onError.accept(e);
            }
        });
    }

    /** The end of a step after a search that was stopped or ended at its time limit: a time of its own from now on. */
    private static BooleanSupplier late(Job job, boolean atTimeLimit) {
        long deadline = System.currentTimeMillis() + SHORTER_AFTER_TIME_LIMIT_MILLIS;
        return () -> (atTimeLimit || job.stopRequested) && System.currentTimeMillis() >= deadline;
    }

    /**
     * The time limit, not the move limit, ended the search: fewer moves than the limit and the time used up, or the
     * final pass after them did not run to its end (filling gaps has none). Without a move limit the time limit is
     * the planned end, not a sign that the plan depends on the machine.
     */
    static boolean timeLimitReached(SolveOptions options, DefaultSolver<Roster> solver, MoveCounts counts) {
        return options.moveLimit() > 0 && options.timeLimitSeconds() > 0
                && (solver.getMoveEvaluationCount() < options.moveLimit()
                        && solver.getTimeMillisSpent() >= options.timeLimitSeconds() * 1000L
                        || !options.gapsOnly() && !counts.passDone());
    }

    /**
     * The search ended at its time limit, also without a move limit: the time used up, or the final pass after it
     * did not run to its end (filling gaps has none).
     */
    static boolean endedAtTimeLimit(SolveOptions options, DefaultSolver<Roster> solver, MoveCounts counts) {
        return options.timeLimitSeconds() > 0 && (solver.getTimeMillisSpent() >= options.timeLimitSeconds() * 1000L
                || !options.gapsOnly() && !counts.passDone());
    }

    private SolveProgress progress(Roster roster, long elapsed, boolean finished) {
        HardMediumSoftScore score = roster.getScore();
        int hardViolations = score.hardScore() == 0 ? 0
                : RosterAnalyzer.hardViolations(explainer().explain(roster));
        return new SolveProgress(score.toString(), hardViolations, elapsed, finished,
                RosterAnalyzer.assignments(roster));
    }

    @Override
    public void stop(YearMonth month) {
        Job job = running.get(month);
        if (job == null) {
            return;
        }
        job.stopRequested = true;
        // Timefold clears an early termination request when solve() starts, so a stop that comes before the
        // solver thread is running would be lost. Repeat it until the solve has ended.
        executor.submit(() -> {
            while (running.get(month) == job) {
                Solver<Roster> solver = job.solver;
                if (solver != null) {
                    solver.terminateEarly();
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        });
    }

    @Override
    public boolean isSolving(YearMonth month) {
        return running.containsKey(month);
    }

    @Override
    public PlanAnalysis analyze(PlanningInput input) {
        Roster roster = new RosterBuilder(input, true).build();
        return RosterAnalyzer.analysis(input, roster, analyzeScore(roster));
    }

    @Override
    public PersonExplanation explain(PlanningInput input, String personId) {
        Roster roster = new RosterBuilder(input, true).build();
        return new PersonExplanation(RosterAnalyzer.stats(input, roster, personId),
                RosterAnalyzer.hits(analyzeScore(roster), roster, personId));
    }

    @Override
    public Map<String, List<ConstraintHit>> hits(PlanningInput input) {
        Roster roster = new RosterBuilder(input, true).build();
        ScoreExplainer.Explanation score = analyzeScore(roster);
        Map<String, List<ConstraintHit>> hits = new LinkedHashMap<>();
        for (Staff s : roster.getStaff()) {
            hits.put(s.getId(), RosterAnalyzer.hits(score, roster, s.getId()));
        }
        return hits;
    }

    @Override
    public List<PersonHit> problems(PlanningInput input) {
        Roster roster = new RosterBuilder(input, true).build();
        ScoreExplainer.Explanation score = analyzeScore(roster);
        List<PersonHit> problems = new ArrayList<>();
        for (Staff s : roster.getStaff()) {
            for (ConstraintHit h : RosterAnalyzer.hits(score, roster, s.getId())) {
                if (h.score() < 0) {
                    problems.add(new PersonHit(s.getId(), h));
                }
            }
        }
        problems.addAll(RosterAnalyzer.personlessHits(score));
        return problems;
    }

    @Override
    public List<CoverageSegment> coverage(PlanningInput input, String areaId) {
        return RosterAnalyzer.coverage(new RosterBuilder(input, true).build(), areaId);
    }

    @Override
    public List<Candidate> candidates(PlanningInput input, String areaId, LocalDateTime from, LocalDateTime to) {
        return Candidates.find(new RosterBuilder(input, true).build(), areaId, from, to, explainer());
    }

    @Override
    public ShorterShifts shorter(PlanningInput input) {
        return ShorterShiftProbe.analyse(new RosterBuilder(input, true).build(), explainer());
    }

    private ScoreExplainer.Explanation analyzeScore(Roster roster) {
        return explainer().explain(roster);
    }

    private ScoreExplainer explainer() {
        if (explainer == null) {
            synchronized (this) {
                if (explainer == null) {
                    explainer = new ScoreExplainer();
                }
            }
        }
        return explainer;
    }
}
