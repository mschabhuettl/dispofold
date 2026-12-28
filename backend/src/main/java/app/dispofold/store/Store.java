package app.dispofold.store;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.Dataset;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;
import app.dispofold.model.Plan;
import app.dispofold.model.Rules;

/** JSONB document storage for master data, periods, plans, history and rules (plain JDBC). */
@ApplicationScoped
public class Store {

    /**
     * A stored plan with the figures of its last solve.
     *
     * @param inputHash fingerprint of the planning input when the plan was last solved or changed, may be null
     * @param previousHash fingerprint of the previous month's plan at that time, may be null
     * @param issued when the plan was last printed or exported, null: never
     * @param timeLimitReached the last solve ended at its time limit before its move limit
     */
    public record StoredPlan(Plan plan, int hardViolations, long elapsedMillis, String inputHash,
            String previousHash, java.time.Instant issued, boolean timeLimitReached) {
    }

    /** A planning month with its revision; every save increments the revision. */
    public record StoredPeriod(Period period, long revision) {
    }

    /** The rules with their revision (0 before the first save); every save increments the revision. */
    public record StoredRules(Rules rules, long revision) {
    }

    /** The period or the rules were saved by someone else since they were read. */
    public static final class ConflictException extends RuntimeException {
        public ConflictException() {
            super("revision conflict");
        }
    }

    /** Held while master data is read, changed and written back (edits, imports). */
    public static final Object DATASET_LOCK = new Object();

    /** Key of the dataset section that lists the corrections its source applied, kept in the stored baseline. */
    public static final String APPLIED_CORRECTIONS = "appliedCorrections";

    /**
     * Counters of generated ids per kind and the short codes that may not be used again per kind.
     */
    public record Ids(Map<String, Long> counters, Map<String, List<String>> retired) {
        public static Ids empty() {
            return new Ids(Map.of(), Map.of());
        }
    }

    /**
     * The revision of the master data (0 before the first import), the revision of the last import and the id
     * state. {@code revision != importedRevision} means the master data were changed in Dispofold since.
     */
    public record DatasetState(long revision, long importedRevision, Ids ids) {
        public boolean changedSinceImport() {
            return revision != importedRevision;
        }
    }

    /**
     * Shared by every write (the store's own write methods and every request that changes data, {@link Writes}),
     * exclusive for a restore. It comes first: a write takes it before {@link #DATASET_LOCK}, the lock of a month and
     * the store's monitor. A restore waits for it a few seconds at most ({@link #exclusive()}); writes that arrive
     * meanwhile wait behind it, also one that holds another of these locks (it then holds up the writes waiting for
     * that one, until the restore gives up). The restore takes none of the other locks.
     */
    private final ReentrantReadWriteLock restoreLock = new ReentrantReadWriteLock();

    /** Grows with every restore; a write that started on older data checks it ({@link #writingIn}). */
    private final AtomicLong generation = new AtomicLong();

    /** A restore holding the store alone (see {@link #exclusive()}); closing it lets the writes go on. */
    public final class Exclusive implements AutoCloseable {

        private boolean closed;

        private Exclusive() {
        }

        /** The data were replaced: writes of an older generation are dropped from now on. */
        public void restored() {
            generation.incrementAndGet();
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                restoreLock.writeLock().unlock();
            }
        }
    }

    /** How long a write waits for a restore to end. */
    public static final java.time.Duration WRITER_WAIT = java.time.Duration.ofSeconds(30);

    /** The wait of a write for a restore: {@link #WRITER_WAIT}, shorter in tests. */
    public static volatile java.time.Duration writerWait = WRITER_WAIT;

    /** How long a restore waits for the writes that run (they hold the store only briefly). */
    static final java.time.Duration RESTORE_WAIT = java.time.Duration.ofSeconds(5);

    /** A write that waited {@link #writerWait} for a restore to end; nothing of it ran (409 data.restoring). */
    public static final class RestoringException extends RuntimeException {
        public RestoringException() {
            super("a restore holds the store");
        }
    }

    /**
     * Runs a write under the shared lock that a restore takes exclusively; waits while a restore runs, at most
     * {@link #writerWait}, else {@link RestoringException}.
     */
    public <T> T writing(Supplier<T> action) {
        if (!acquire(restoreLock.readLock(), writerWait)) {
            throw new RestoringException();
        }
        try {
            return action.get();
        } finally {
            restoreLock.readLock().unlock();
        }
    }

    /** Whether this thread holds the shared lock: in a request that may change data, or in {@link #writing}. */
    public boolean holdsWriting() {
        return restoreLock.getReadHoldCount() > 0;
    }

    /** Runs the write unless a restore replaced the data since {@code generation}; false if it was dropped. */
    public boolean writingIn(long generation, Runnable action) {
        return writing(() -> {
            if (this.generation.get() != generation) {
                return false;
            }
            action.run();
            return true;
        });
    }

    /** The generation of the data: it grows with every restore. */
    public long generation() {
        return generation.get();
    }

    /**
     * The store for a restore alone, or empty while a write runs (also one of the calling thread: a restore never
     * runs inside a write). Waits {@link #RESTORE_WAIT} for running writes to end; writes that arrive meanwhile wait
     * behind it.
     */
    public Optional<Exclusive> exclusive() {
        if (restoreLock.getReadHoldCount() > 0) {
            return Optional.empty();
        }
        return acquire(restoreLock.writeLock(), RESTORE_WAIT) ? Optional.of(new Exclusive()) : Optional.empty();
    }

    private static boolean acquire(java.util.concurrent.locks.Lock lock, java.time.Duration wait) {
        try {
            return lock.tryLock(wait.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Inject
    DataSource dataSource;

    /** The connection of the transaction running on this thread (see {@link #transaction}), else null. */
    private final ThreadLocal<Connection> transaction = new ThreadLocal<>();

    @Inject
    ObjectMapper mapper;

    /**
     * The longest value (UTF-16 units) the store writes: a longer one is refused before anything of its write is
     * stored ({@link TooLargeException}, 422 data.tooLarge), so that every stored value fits into a backup.
     */
    public static final int MAX_VALUE = 64 << 20;

    /** Tests only: the limit in force. */
    static volatile int maxValue = MAX_VALUE;

    /** The limit in force: {@link #MAX_VALUE} but in tests. */
    public static int maxValue() {
        return maxValue;
    }

    /** A value longer than the store writes; nothing of the write is stored. */
    public static final class TooLargeException extends RuntimeException {
        private final String table;
        private final int length;

        public TooLargeException(String table, int length) {
            super("a value of " + table + " is too long");
            this.table = table;
            this.length = length;
        }

        public String table() {
            return table;
        }

        public int length() {
            return length;
        }
    }

    /**
     * Runs the action in one database transaction: every call of this store on this thread uses its connection, so
     * the action reads its own writes, other threads read the last committed state, and an exception rolls back all
     * of it. A transaction inside another one joins it. The store's lock is held throughout, so that no other writer
     * holding it waits for a row the transaction has written while the transaction waits for the lock. Callers open
     * it after their own locks.
     */
    public <T> T transaction(Supplier<T> action) {
        return writing(() -> {
            if (transaction.get() != null) {
                return action.get();
            }
            synchronized (this) {
                // the pool turns auto-commit on again when the connection goes back, as for the other writes here
                try (Connection c = dataSource.getConnection()) {
                    c.setAutoCommit(false);
                    transaction.set(c);
                    boolean committing = false;
                    try {
                        T result = action.get();
                        committing = true;
                        c.commit();
                        return result;
                    } catch (SQLException | RuntimeException | Error e) {
                        rollbackOrDiscard(c, e, committing);
                        throw e;
                    } finally {
                        transaction.remove();
                    }
                } catch (SQLException e) {
                    throw new IllegalStateException("transaction failed", e);
                }
            }
        });
    }

    /** A connection of its own, or inside a {@link #transaction} the transaction's. */
    private Connection connection() throws SQLException {
        Connection c = transaction.get();
        return c == null ? dataSource.getConnection() : joined(c);
    }

    /** The transaction's connection for one call: closing, committing and rolling back are the transaction's. */
    private static Connection joined(Connection c) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] { Connection.class }, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "close", "commit", "rollback", "setAutoCommit":
                            return null;
                        default:
                            try {
                                return method.invoke(c, args);
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                    }
                });
    }

    public Optional<Dataset> dataset() {
        return queryOne("select doc from dataset where id = 1", Dataset.class);
    }

    public DatasetState datasetState() {
        List<DatasetState> states = new ArrayList<>();
        query("select revision, imported_revision, ids from dataset where id = 1",
                rs -> states.add(new DatasetState(rs.getLong(1), rs.getLong(2),
                        rs.getString(3) == null ? Ids.empty() : read(rs.getString(3), Ids.class))));
        return states.stream().findFirst().orElse(new DatasetState(0, 0, Ids.empty()));
    }

    /**
     * Stores the master data (periods are stored separately with {@link #savePeriod}) and increments the revision.
     * The caller holds {@link #DATASET_LOCK} and has checked the revision.
     *
     * @param imported the save is an import: the master data count as unchanged since the import
     * @return the new revision
     */
    public long saveDataset(Dataset dataset, Ids ids, boolean imported) {
        return writing(() -> {
            if (imported) {
                return saveImport(dataset, ids, dataset, null, true);
            }
            String doc = json(dataset);
            String idState = json(ids);
            DatasetState before = datasetState();
            long next = next(before.revision() == 0 ? revisionFloor() : before.revision());
            long importedRevision = imported ? next : before.importedRevision();
            upsert2("update dataset set doc = ?, revision = ?, imported_revision = ?, ids = ?,"
                    + " updated = current_timestamp where id = 1",
                    new Object[] { doc, next, importedRevision, idState },
                    "insert into dataset (id, doc, revision, imported_revision, ids) values (1, ?, ?, ?, ?)",
                    new Object[] { doc, next, importedRevision, idState });
            return next;
        });
    }

    /**
     * Stores imported master data with the raw import as the new baseline. The caller holds {@link #DATASET_LOCK}.
     *
     * @param dataset the master data to store: the import, or the import with changes kept from Dispofold
     * @param baseline the raw imported master data
     * @param applied the import's section {@code appliedCorrections} (the corrections its source applied), stored
     *        with the baseline; null if it has none
     * @param unchanged the master data equal the import and count as unchanged since it; false (changes kept)
     *        leaves the revision of the import behind, so that {@link DatasetState#changedSinceImport()} stays true
     * @return the new revision
     */
    public long saveImport(Dataset dataset, Ids ids, Dataset baseline, JsonNode applied, boolean unchanged) {
        return writing(() -> {
            String doc = json(dataset);
            String base = applied == null ? json(baseline)
                    : json(((ObjectNode) mapper.valueToTree(baseline)).set(APPLIED_CORRECTIONS, applied));
            String idState = json(ids);
            DatasetState before = datasetState();
            long next = next(before.revision() == 0 ? revisionFloor() : before.revision());
            long importedRevision = unchanged ? next : before.importedRevision();
            upsert2("update dataset set doc = ?, revision = ?, imported_revision = ?, ids = ?, baseline = ?,"
                    + " updated = current_timestamp where id = 1",
                    new Object[] { doc, next, importedRevision, idState, base },
                    "insert into dataset (id, doc, revision, imported_revision, ids, baseline)"
                            + " values (1, ?, ?, ?, ?, ?)",
                    new Object[] { doc, next, importedRevision, idState, base });
            return next;
        });
    }

    /** The master data as last imported; empty before the first import and after an upgrade until the next one. */
    public Optional<Dataset> baseline() {
        return queryOne("select baseline from dataset where id = 1 and baseline is not null", Dataset.class);
    }

    /** The section {@code appliedCorrections} of the last import; empty when it had none. */
    public Optional<JsonNode> appliedCorrections() {
        return queryOne("select baseline from dataset where id = 1 and baseline is not null", JsonNode.class)
                .map(base -> base.get(APPLIED_CORRECTIONS));
    }

    /** A corrections file loaded in Dispofold: the file as uploaded and when. */
    public record LoadedCorrections(String doc, java.time.Instant loaded) {
    }

    /** The corrections file loaded in Dispofold and not yet applied by an import; empty if none. */
    public Optional<LoadedCorrections> loadedCorrections() {
        List<LoadedCorrections> rows = new ArrayList<>();
        query("select doc, loaded from loaded_corrections where id = 1",
                rs -> rows.add(new LoadedCorrections(rs.getString(1), rs.getTimestamp(2).toInstant())));
        return rows.stream().findFirst();
    }

    /** Stores a loaded corrections file, replacing the one loaded before. The caller holds {@link #DATASET_LOCK}. */
    public void saveLoadedCorrections(String doc) {
        writing(() -> {
            java.sql.Timestamp now = java.sql.Timestamp.from(java.time.Instant.now());
            upsert2("update loaded_corrections set doc = ?, loaded = ? where id = 1", new Object[] { doc, now },
                    "insert into loaded_corrections (id, doc, loaded) values (1, ?, ?)", new Object[] { doc, now });
            return null;
        });
    }

    /** Removes the loaded corrections file. The caller holds {@link #DATASET_LOCK}. */
    public void clearLoadedCorrections() {
        writing(() -> {
            try (Connection c = connection();
                    PreparedStatement ps = c.prepareStatement("delete from loaded_corrections where id = 1")) {
                ps.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("removing the loaded corrections failed", e);
            }
            return null;
        });
    }

    public Optional<Period> period(YearMonth month) {
        return storedPeriod(month).map(StoredPeriod::period);
    }

    public Optional<StoredPeriod> storedPeriod(YearMonth month) {
        List<StoredPeriod> periods = new ArrayList<>();
        query("select doc, revision from period where ym = ?",
                rs -> periods.add(new StoredPeriod(read(rs.getString(1), Period.class), rs.getLong(2))),
                month.toString());
        return periods.stream().findFirst();
    }

    /** Saves without a revision check (imports). @return the new revision */
    public long savePeriod(Period period) {
        return savePeriod(period, null);
    }

    /**
     * @param expectedRevision the revision the change is based on, or null for no check (a new month has 0)
     * @return the new revision
     * @throws ConflictException if the stored revision differs
     */
    public long savePeriod(Period period, Long expectedRevision) {
        return savePeriod(period, expectedRevision, null, 0, 0);
    }

    /**
     * {@link #savePeriod(Period, Long)} and, unless {@code plan} is null, {@link #savePlan} in the same transaction:
     * when one of them fails, neither is stored.
     */
    public long savePeriod(Period period, Long expectedRevision, Plan plan, int hardViolations,
            long elapsedMillis) {
        return writing(() -> {
            synchronized (this) {
                String month = period.month().toString();
                String doc = json(period);
                Object[][] planParams = plan == null ? null : planParams(plan, hardViolations, elapsedMillis);
                limit("period", doc);
                if (planParams != null) {
                    limit("plan", planParams[0]);
                }
                try (Connection c = connection()) {
                    c.setAutoCommit(false);
                    boolean committing = false;
                    try {
                        long current = -1;
                        try (PreparedStatement ps = c.prepareStatement("select revision from period where ym = ?")) {
                            ps.setString(1, month);
                            try (ResultSet rs = ps.executeQuery()) {
                                if (rs.next()) {
                                    current = rs.getLong(1);
                                }
                            }
                        }
                        if (expectedRevision != null && expectedRevision != Math.max(0, current)) {
                            c.rollback();
                            throw new ConflictException();
                        }
                        long next;
                        try (PreparedStatement ps = c.prepareStatement(current < 0
                                ? "insert into period (doc, revision, ym) values (?, ?, ?)"
                                : "update period set doc = ?, revision = ? where ym = ?")) {
                            // A new month starts above the floor (at least 1), so that two saves based on "no month
                            // yet" (0) conflict and a page from before a restore never matches it.
                            next = next(current < 0 ? revisionFloor(c) : current);
                            bind(ps, doc, next, month);
                            ps.executeUpdate();
                            if (planParams != null) {
                                upsert(c, PLAN_UPDATE, planParams[0], PLAN_INSERT, planParams[1]);
                            }
                        }
                        // after the statement is closed: a failing close then takes the month back, not after saving
                        committing = true;
                        c.commit();
                        return next;
                    } catch (SQLException | RuntimeException | Error e) {
                        rollbackOrDiscard(c, e, committing);
                        throw e;
                    }
                } catch (SQLException e) {
                    throw new IllegalStateException("saving period failed", e);
                }
            }
        });
    }

    public List<YearMonth> periodMonths() {
        List<YearMonth> months = new ArrayList<>();
        query("select ym from period order by ym", rs -> months.add(YearMonth.parse(rs.getString(1))));
        return months;
    }

    public Optional<StoredPlan> plan(YearMonth month) {
        List<StoredPlan> plans = new ArrayList<>();
        query("select doc, hard_violations, elapsed_millis, input_hash, previous_hash, issued, time_limit_reached from plan where ym = ?",
                rs -> plans.add(storedPlan(rs)), month.toString());
        return plans.stream().findFirst();
    }

    /** The months that have a plan, in order. */
    public List<YearMonth> planMonths() {
        List<YearMonth> months = new ArrayList<>();
        query("select ym from plan order by ym", rs -> months.add(YearMonth.parse(rs.getString(1))));
        return months;
    }

    public List<StoredPlan> plans() {
        List<StoredPlan> plans = new ArrayList<>();
        query("select doc, hard_violations, elapsed_millis, input_hash, previous_hash, issued, time_limit_reached from plan order by ym",
                rs -> plans.add(storedPlan(rs)));
        return plans;
    }

    private StoredPlan storedPlan(ResultSet rs) throws SQLException {
        java.sql.Timestamp issued = rs.getTimestamp(6);
        return new StoredPlan(read(rs.getString(1), Plan.class), rs.getInt(2), rs.getLong(3), rs.getString(4),
                rs.getString(5), issued == null ? null : issued.toInstant(), rs.getBoolean(7));
    }

    /**
     * Notes that the stored plan of the month was printed or exported now; without a stored plan nothing. Like the
     * other writes of the plan's row under the store's lock, so that it waits for a running transaction instead of
     * timing out on the row's lock.
     */
    public void markIssued(YearMonth month) {
        writing(() -> {
            synchronized (this) {
                try (Connection c = connection();
                        PreparedStatement ps = c.prepareStatement("update plan set issued = ? where ym = ?")) {
                    bind(ps, java.sql.Timestamp.from(java.time.Instant.now()), month.toString());
                    ps.executeUpdate();
                } catch (SQLException e) {
                    throw new IllegalStateException("saving the print mark failed", e);
                }
            }
            return null;
        });
    }

    /** Notes whether the last solve of the month ended at its time limit before its move limit. */
    public void markTimeLimitReached(YearMonth month, boolean reached) {
        writing(() -> {
            synchronized (this) {
                try (Connection c = connection();
                        PreparedStatement ps = c.prepareStatement(
                                "update plan set time_limit_reached = ? where ym = ?")) {
                    bind(ps, reached, month.toString());
                    ps.executeUpdate();
                } catch (SQLException e) {
                    throw new IllegalStateException("saving the time limit mark failed", e);
                }
            }
            return null;
        });
    }

    /** Records the fingerprints of the inputs the plan is based on. */
    public void savePlanInputs(YearMonth month, String inputHash, String previousHash) {
        writing(() -> {
            synchronized (this) {
                limit("plan", inputHash, previousHash);
                try (Connection c = connection();
                        PreparedStatement ps = c.prepareStatement(
                                "update plan set input_hash = ?, previous_hash = ? where ym = ?")) {
                    bind(ps, inputHash, previousHash, month.toString());
                    ps.executeUpdate();
                } catch (SQLException e) {
                    throw new IllegalStateException("saving plan inputs failed", e);
                }
            }
            return null;
        });
    }

    public void savePlan(Plan plan, int hardViolations, long elapsedMillis) {
        writing(() -> {
            Object[][] params = planParams(plan, hardViolations, elapsedMillis);
            upsert2(PLAN_UPDATE, params[0], PLAN_INSERT, params[1]);
            return null;
        });
    }

    private static final String PLAN_UPDATE = "update plan set doc = ?, hard_violations = ?, elapsed_millis = ?"
            + " where ym = ?";
    private static final String PLAN_INSERT = "insert into plan (ym, doc, hard_violations, elapsed_millis)"
            + " values (?, ?, ?, ?)";

    /** The parameters of {@link #PLAN_UPDATE} and {@link #PLAN_INSERT}. */
    private Object[][] planParams(Plan plan, int hardViolations, long elapsedMillis) {
        String month = plan.month().toString();
        String doc = json(plan);
        return new Object[][] { { doc, hardViolations, elapsedMillis, month },
                { month, doc, hardViolations, elapsedMillis } };
    }

    /** Finalized history entries of all months. */
    public List<HistoryEntry> history() {
        List<HistoryEntry> entries = new ArrayList<>();
        query("select doc from history order by ym, person_id",
                rs -> entries.add(read(rs.getString(1), HistoryEntry.class)));
        return entries;
    }

    /**
     * Replaces the finalized history of the plan's month and stores the plan in one transaction: closing and reopening
     * a month leave both as they were when one write fails.
     */
    public void saveHistoryAndPlan(List<HistoryEntry> entries, Plan plan, int hardViolations,
            long elapsedMillis) {
        writing(() -> {
            synchronized (this) {
                Object[][] params = planParams(plan, hardViolations, elapsedMillis);
                limit("plan", params[0]);
                try (Connection c = connection()) {
                    c.setAutoCommit(false);
                    boolean committing = false;
                    try {
                        writeHistory(c, plan.month().toString(), entries);
                        upsert(c, PLAN_UPDATE, params[0], PLAN_INSERT, params[1]);
                        committing = true;
                        c.commit();
                    } catch (SQLException | RuntimeException | Error e) {
                        rollbackOrDiscard(c, e, committing);
                        throw e;
                    }
                } catch (SQLException e) {
                    throw new IllegalStateException("saving history and plan failed", e);
                }
            }
            return null;
        });
    }

    /** Replaces the finalized history of one month in the caller's transaction. */
    private void writeHistory(Connection c, String month, List<HistoryEntry> entries) throws SQLException {
        List<String> docs = entries.stream().map(this::json).toList();
        limit("history", docs.toArray());
        try (PreparedStatement delete = c.prepareStatement("delete from history where ym = ?");
                PreparedStatement insert = c.prepareStatement(
                        "insert into history (person_id, ym, doc) values (?, ?, ?)")) {
            delete.setString(1, month);
            delete.executeUpdate();
            for (int i = 0; i < entries.size(); i++) {
                insert.setString(1, entries.get(i).personId());
                insert.setString(2, month);
                insert.setString(3, docs.get(i));
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    /**
     * History of closed months merged with the imported history. Imported entries are actual values from the
     * source system and win over the closed plan of the same person and month.
     */
    public List<HistoryEntry> mergedHistory(List<HistoryEntry> imported) {
        return merge(history(), imported);
    }

    /**
     * An imported entry wins over the closed plan's entry of the same person and month for every value it has; a
     * balance or weekly hours it leaves empty (unknown) is taken from the closed plan.
     */
    static List<HistoryEntry> merge(List<HistoryEntry> closed, List<HistoryEntry> imported) {
        Map<String, HistoryEntry> merged = new LinkedHashMap<>();
        for (HistoryEntry e : closed) {
            merged.put(e.personId() + "/" + e.month(), e);
        }
        for (HistoryEntry e : imported == null ? List.<HistoryEntry> of() : imported) {
            HistoryEntry plan = merged.get(e.personId() + "/" + e.month());
            if (plan != null && (e.hoursAccountAfter() == null || e.compRestBalanceAfter() == null
                    || e.weeklyHours() == null || e.freeDaysOpenAfter() == null)) {
                e = new HistoryEntry(e.personId(), e.month(), e.source(), e.nights(), e.weekendsWorked(),
                        e.holidays(), e.unpopular(), e.wishes(), e.wishesMet(), e.hours(),
                        e.hoursAccountAfter() != null ? e.hoursAccountAfter() : plan.hoursAccountAfter(),
                        e.compRestBalanceAfter() != null ? e.compRestBalanceAfter() : plan.compRestBalanceAfter(),
                        e.compRestUsed(), e.compRestEarned(),
                        e.weeklyHours() != null ? e.weeklyHours() : plan.weeklyHours(),
                        e.freeDaysOpenAfter() != null ? e.freeDaysOpenAfter() : plan.freeDaysOpenAfter());
            }
            merged.put(e.personId() + "/" + e.month(), e);
        }
        return List.copyOf(merged.values());
    }

    /** The rules; rules saved with older default weights get the new defaults once (see V7 and upgradeRules). */
    public Rules rules() {
        return rules(false);
    }

    /**
     * The rules; rules of an older version are upgraded under the store's lock and read again there, so that a save
     * in between keeps its change.
     */
    private Rules rules(boolean locked) {
        List<Rules> found = new ArrayList<>();
        int[] version = { app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION };
        query("select doc, weights_version from rules where id = 1", rs -> {
            found.add(read(rs.getString(1), Rules.class));
            version[0] = rs.getInt(2);
        });
        if (found.isEmpty()) {
            return Rules.defaults();
        }
        Rules rules = found.get(0);
        if (version[0] < app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION) {
            if (!locked) {
                return writing(() -> {
                    synchronized (this) {
                        return rules(true);
                    }
                });
            }
            rules = app.dispofold.solver.ConstraintCatalog.upgradeRules(rules, version[0]);
            saveRules(rules);
        }
        return rules;
    }

    /**
     * The rules and their revision, read in one row without the store's lock, so that reading does not wait for a
     * running import; rules with older default weights are upgraded under the lock first (see {@link #rules}).
     */
    public StoredRules storedRules() {
        StoredRules[] found = { new StoredRules(Rules.defaults(), 0) };
        int[] version = { app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION };
        query("select doc, weights_version, revision from rules where id = 1", rs -> {
            found[0] = new StoredRules(read(rs.getString(1), Rules.class), rs.getLong(3));
            version[0] = rs.getInt(2);
        });
        if (version[0] < app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION) {
            return writing(() -> {
                synchronized (this) {
                    rules();
                    return storedRules();
                }
            });
        }
        return found[0];
    }

    /**
     * Saves the rules if they are based on the stored revision.
     *
     * @return the new revision
     * @throws ConflictException if the stored revision differs
     */
    public long saveRules(Rules rules, long expectedRevision) {
        return writing(() -> {
            synchronized (this) {
                long current = storedRules().revision();
                if (current != expectedRevision) {
                    throw new ConflictException();
                }
                saveRules(rules);
                return storedRules().revision();
            }
        });
    }

    /** Saves without a revision check (the upgrade of old weights); the revision still increments. */
    public void saveRules(Rules rules) {
        writing(() -> {
            synchronized (this) {
                String doc = json(rules);
                // new rules start above the floor of the revisions (read here: storedRules() may save the rules)
                long[] current = { 0 };
                query("select revision from rules where id = 1", rs -> current[0] = rs.getLong(1));
                long next = next(current[0] == 0 ? revisionFloor() : current[0]);
                upsert2("update rules set doc = ?, revision = ?, weights_version = "
                        + app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION + " where id = 1",
                        new Object[] { doc, next }, "insert into rules (id, doc, revision, weights_version)"
                        + " values (1, ?, ?, " + app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION + ")",
                        new Object[] { doc, next });
            }
            return null;
        });
    }

    /** A plugin's state: switched on, and its own settings (JSON) with the version of their form. */
    public record PluginRow(boolean enabled, int settingsVersion, String settings) {
    }

    public Optional<PluginRow> plugin(String id) {
        List<PluginRow> rows = new ArrayList<>();
        query("select enabled, settings_version, settings from plugin_state where id = ?",
                rs -> rows.add(new PluginRow(rs.getBoolean(1), rs.getInt(2), rs.getString(3))), id);
        return rows.stream().findFirst();
    }

    public void setPluginEnabled(String id, boolean enabled) {
        writing(() -> {
            upsert2("update plugin_state set enabled = ? where id = ?", new Object[] { enabled, id },
                    "insert into plugin_state (id, enabled, settings_version, settings) values (?, ?, 0, '{}')",
                    new Object[] { id, enabled });
            return null;
        });
    }

    public void savePluginSettings(String id, int version, String settings) {
        writing(() -> {
            upsert2("update plugin_state set settings_version = ?, settings = ? where id = ?",
                    new Object[] { version, settings, id },
                    "insert into plugin_state (id, enabled, settings_version, settings) values (?, false, ?, ?)",
                    new Object[] { id, version, settings });
            return null;
        });
    }

    public List<String> pickedRoots() {
        List<String> paths = new ArrayList<>();
        query("select path from picked_root order by path", rs -> paths.add(rs.getString(1)));
        return paths;
    }

    public void addPickedRoot(String path) {
        writing(() -> {
            upsert2("update picked_root set path = ? where path = ?", new Object[] { path, path },
                    "insert into picked_root (path) values (?)", new Object[] { path });
            return null;
        });
    }

    private interface RowHandler {
        void row(ResultSet rs) throws SQLException;
    }

    private void query(String sql, RowHandler handler, Object... params) {
        try (Connection c = connection(); PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    handler.row(rs);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("query failed", e);
        }
    }

    private <T> Optional<T> queryOne(String sql, Class<T> type, Object... params) {
        List<T> result = new ArrayList<>();
        query(sql, rs -> result.add(read(rs.getString(1), type)), params);
        return result.stream().findFirst();
    }


    private static final org.jboss.logging.Logger LOG = org.jboss.logging.Logger.getLogger(Store.class);

    /** A transaction failed and neither rolled back nor was its connection dropped (500 data.outcomeUnknown). */
    public static final class OutcomeUnknownException extends RuntimeException {
        public OutcomeUnknownException(Throwable cause) {
            super("whether the transaction was committed is unknown", cause);
        }
    }

    /**
     * {@link #rollbackOrClose}; when that leaves the transaction open, or the failure was the commit and it did not roll
     * back (PostgreSQL closes the connection when the commit's answer is lost), nobody knows whether it was committed:
     * {@link OutcomeUnknownException}, unless an error is involved, which is passed on (an error from cleaning up is
     * thrown here, an error as the cause by the caller).
     *
     * @param commitFailed {@code cause} came from the commit
     */
    public static void rollbackOrDiscard(Connection c, Throwable cause, boolean commitFailed) {
        Cleanup done = cleanUp(c);
        if (done == Cleanup.ROLLED_BACK) {
            return;
        }
        boolean unknown = done.close() != null || commitFailed;
        finish(cause, done, unknown ? "whether it was committed is unknown (H2 after a full disk keeps the database"
                + " closed); restart Dispofold and check the data" : "its connection is closed");
        if (unknown && !(cause instanceof Error)) {
            throw new OutcomeUnknownException(cause);
        }
    }

    /**
     * Takes back the open transaction of {@code c} after {@code cause}; when that fails, closes the driver's own
     * connection, which takes back what is open (or the database does, as the session ends), unless it is closed
     * already. Given back as it was, its open writes were committed (RestoreTest, StoreRollbackTest); aborting it
     * instead did not keep them on H2. Without the pool's check before handing out a connection
     * ({@code validate-on-borrow}) the closed one was handed out again on H2 (CI run 49912086916); on PostgreSQL the
     * check does no harm. Only after that each failure is logged and they are put together: {@code cause} stays the
     * failure and the others hang on it, unless cleaning up threw an error, which is then thrown with the others on
     * it.
     *
     * @return false when the connection did not close either: the transaction may still be open
     */
    public static boolean rollbackOrClose(Connection c, Throwable cause) {
        Cleanup done = cleanUp(c);
        if (done == Cleanup.ROLLED_BACK) {
            return true;
        }
        finish(cause, done, done.close() == null ? "its connection is closed" : "its connection did not close");
        return done.close() == null;
    }

    /** What cleaning up failed at: nothing when rolled back, else the rollback, and the close if that failed too. */
    private record Cleanup(Throwable rollback, Throwable close) {
        static final Cleanup ROLLED_BACK = new Cleanup(null, null);
    }

    private static Cleanup cleanUp(Connection c) {
        Throwable rollback;
        try {
            c.rollback();
            return Cleanup.ROLLED_BACK;
        } catch (SQLException | RuntimeException | Error e) {
            rollback = e;
        }
        // first the connection, nothing before it that could fail
        Throwable close = null;
        try {
            // PostgreSQL's unwrap fails on a closed connection
            if (!c.isClosed()) {
                c.unwrap(Connection.class).close();
            }
        } catch (SQLException | RuntimeException | Error e) {
            close = e;
        }
        return new Cleanup(rollback, close);
    }

    /**
     * After the cleaning up: logs each failure on its own (the JVM's own OutOfMemoryErrors take nothing that hangs on
     * them), then hangs them on what is thrown, and throws an error of the cleaning up.
     */
    private static void finish(Throwable cause, Cleanup done, String outcome) {
        LOG.error("a transaction failed and its rollback too; " + outcome, cause);
        LOG.error("the rollback that failed", done.rollback());
        if (done.close() != null) {
            LOG.error("closing the connection failed too", done.close());
        }
        Throwable thrown = done.rollback() instanceof Error ? done.rollback()
                : done.close() instanceof Error ? done.close() : cause;
        hang(thrown, cause);
        hang(thrown, done.rollback());
        hang(thrown, done.close());
        if (thrown != cause) {
            throw (Error) thrown;
        }
    }

    /** {@code other} on {@code on}, unless it is none or the same: the JVM throws one OutOfMemoryError again. */
    private static void hang(Throwable on, Throwable other) {
        if (other != null && other != on) {
            on.addSuppressed(other);
        }
    }

    /** The highest revision: the largest integer a page (JavaScript) keeps exactly, 2^53 - 1. */
    public static final long MAX_REVISION = (1L << 53) - 1;

    /** A revision would pass {@link #MAX_REVISION}; nothing was stored (409 data.revisionLimit). */
    public static final class RevisionLimitException extends RuntimeException {
        public RevisionLimitException() {
            super("a revision would pass " + MAX_REVISION);
        }
    }

    /** The revision after {@code revision}, or {@link RevisionLimitException} beyond {@link #MAX_REVISION}. */
    public static long next(long revision) {
        if (revision >= MAX_REVISION) {
            throw new RevisionLimitException();
        }
        return revision + 1;
    }

    /** The floor of the revisions: a row created now starts above it (see V11__revision_floor.sql). */
    private long revisionFloor() {
        try (Connection c = connection()) {
            return revisionFloor(c);
        } catch (SQLException e) {
            throw new IllegalStateException("reading the floor of the revisions failed", e);
        }
    }

    private static long revisionFloor(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select revision from revision_floor where id = 1");
                ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    /**
     * Raises the number of logouts of the user (table {@code session_epochs}) by one and returns it. Two first logouts of
     * a user at once: the one that finds the row inserted already raises it.
     */
    public long raiseSessionEpoch(String username) {
        return writing(() -> raiseSessionEpochNow(username));
    }

    private synchronized long raiseSessionEpochNow(String username) {
        try (Connection c = connection()) {
            c.setAutoCommit(false);
            boolean committing = false;
            try {
                if (raiseEpoch(c, username) == 0) {
                    try (PreparedStatement insert = c
                            .prepareStatement("insert into session_epochs (username, epoch) values (?, 1)")) {
                        insert.setString(1, username);
                        insert.executeUpdate();
                    } catch (SQLException duplicate) {
                        // another server of the same database inserted the row first
                        c.rollback();
                        if (raiseEpoch(c, username) == 0) {
                            throw duplicate;
                        }
                    }
                }
                long epoch;
                try (PreparedStatement read = c.prepareStatement("select epoch from session_epochs where username = ?")) {
                    read.setString(1, username);
                    try (ResultSet rs = read.executeQuery()) {
                        rs.next();
                        epoch = rs.getLong(1);
                    }
                }
                committing = true;
                c.commit();
                return epoch;
            } catch (SQLException | RuntimeException | Error e) {
                rollbackOrDiscard(c, e, committing);
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("the sessions of " + username + " could not be ended", e);
        }
    }

    private static int raiseEpoch(Connection c, String username) throws SQLException {
        try (PreparedStatement update = c.prepareStatement("update session_epochs set epoch = epoch + 1 where username = ?")) {
            update.setString(1, username);
            return update.executeUpdate();
        }
    }

    /** Portable upsert (PostgreSQL and H2): update, and insert when nothing was updated, in one transaction. */
    private synchronized void upsert2(String updateSql, Object[] updateParams, String insertSql,
            Object[] insertParams) {
        try (Connection c = connection()) {
            c.setAutoCommit(false);
            boolean committing = false;
            try {
                upsert(c, updateSql, updateParams, insertSql, insertParams);
                committing = true;
                c.commit();
            } catch (SQLException | RuntimeException | Error e) {
                rollbackOrDiscard(c, e, committing);
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("update failed", e);
        }
    }

    /** Update, and insert when nothing was updated, in the caller's transaction. */
    private static void upsert(Connection c, String updateSql, Object[] updateParams, String insertSql,
            Object[] insertParams) throws SQLException {
        limit(table(updateSql), updateParams);
        limit(table(insertSql), insertParams);
        try (PreparedStatement update = c.prepareStatement(updateSql)) {
            bind(update, updateParams);
            if (update.executeUpdate() == 0) {
                try (PreparedStatement insert = c.prepareStatement(insertSql)) {
                    bind(insert, insertParams);
                    insert.executeUpdate();
                }
            }
        }
    }

    private static final java.util.regex.Pattern TABLE = java.util.regex.Pattern
            .compile("(?:update|insert into) (\\w+)");

    /** The table a write of {@code sql} (an update or an insert) goes to. */
    private static String table(String sql) {
        java.util.regex.Matcher m = TABLE.matcher(sql);
        m.lookingAt();
        return m.group(1);
    }

    /** Refuses a value of {@code values} longer than the store writes, before anything of the write is sent. */
    private static void limit(String table, Object... values) {
        for (Object v : values) {
            if (v instanceof String s && s.length() > maxValue) {
                throw new TooLargeException(table, s.length());
            }
        }
    }

    private static void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            // no cause: Jackson messages may quote stored values
            throw new IllegalStateException("cannot serialise " + value.getClass().getSimpleName());
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return mapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            // no cause: Jackson messages may quote stored values
            throw new IllegalStateException("stored " + type.getSimpleName() + " is unreadable");
        }
    }
}
