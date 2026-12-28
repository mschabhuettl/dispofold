package app.dispofold.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import app.dispofold.model.Dataset;
import app.dispofold.model.Period;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanStatus;
import app.dispofold.model.Rules;

/**
 * The lock a restore takes (docs/betrieb.md): every write of the store waits while a restore holds it, and a restore
 * does not start while a write runs. Without the application, on a database of its own (H2 in memory).
 */
class StoreLockTest {

    static final YearMonth MONTH = YearMonth.of(2031, 1);

    static Store store;
    static JdbcDataSource dataSource;
    static Dataset dataset;
    static ExecutorService pool = Executors.newCachedThreadPool();

    @BeforeAll
    static void start() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:storelock;DB_CLOSE_DELAY=-1");
        Flyway.configure().dataSource(dataSource).locations("filesystem:src/main/resources/db/migration").load()
                .migrate();
        store = new Store();
        store.dataSource = dataSource;
        store.mapper = new ObjectMapper().findAndRegisterModules()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);
        dataset = store.mapper.readValue(Path.of("../tests/fixtures/synthetic/small-dataset-2027-01.synthetic.json")
                .toFile(), Dataset.class);
    }

    @AfterAll
    static void stop() {
        pool.shutdownNow();
    }

    static Period period() {
        return new Period(MONTH, List.of(), List.of(), List.of(), List.of());
    }

    static Plan plan() {
        return new Plan(Plan.FORMAT, 1, MONTH, PlanStatus.SOLVED, "0hard/0soft", 1, Instant.now(), List.of());
    }

    /** The public reads of the store: they take no lock, a running restore is invisible to them until it commits. */
    static final Set<String> READS = Set.of("dataset()", "datasetState()", "baseline()", "appliedCorrections()",
            "loadedCorrections()", "period(YearMonth)", "storedPeriod(YearMonth)", "periodMonths()",
            "plan(YearMonth)", "planMonths()", "plans()", "history()", "mergedHistory(List)", "rules()",
            "storedRules()", "plugin(String)", "pickedRoots()", "generation()", "exclusive()", "holdsWriting()");

    /** One call of every public write of the store. A new write method fails the test until it is listed here. */
    static Map<String, Runnable> writes() {
        Map<String, Runnable> w = new LinkedHashMap<>();
        w.put("saveDataset(Dataset,Ids,boolean)", () -> store.saveDataset(dataset, Store.Ids.empty(), false));
        w.put("saveImport(Dataset,Ids,Dataset,JsonNode,boolean)",
                () -> store.saveImport(dataset, Store.Ids.empty(), dataset, null, true));
        w.put("saveLoadedCorrections(String)", () -> store.saveLoadedCorrections("{}"));
        w.put("clearLoadedCorrections()", () -> store.clearLoadedCorrections());
        w.put("savePeriod(Period)", () -> store.savePeriod(period()));
        w.put("savePeriod(Period,Long)", () -> store.savePeriod(period(), null));
        w.put("savePeriod(Period,Long,Plan,int,long)", () -> store.savePeriod(period(), null, plan(), 0, 0));
        w.put("markIssued(YearMonth)", () -> store.markIssued(MONTH));
        w.put("markTimeLimitReached(YearMonth,boolean)", () -> store.markTimeLimitReached(MONTH, true));
        w.put("savePlanInputs(YearMonth,String,String)", () -> store.savePlanInputs(MONTH, "a", "b"));
        w.put("savePlan(Plan,int,long)", () -> store.savePlan(plan(), 0, 0));
        w.put("saveHistoryAndPlan(List,Plan,int,long)", () -> store.saveHistoryAndPlan(List.of(), plan(), 0, 0));
        w.put("saveRules(Rules,long)", () -> store.saveRules(Rules.defaults(), store.storedRules().revision()));
        w.put("saveRules(Rules)", () -> store.saveRules(Rules.defaults()));
        w.put("setPluginEnabled(String,boolean)", () -> store.setPluginEnabled("p", true));
        w.put("savePluginSettings(String,int,String)", () -> store.savePluginSettings("p", 1, "{}"));
        w.put("addPickedRoot(String)", () -> store.addPickedRoot("/tmp/x"));
        w.put("raiseSessionEpoch(String)", () -> store.raiseSessionEpoch("lock-test"));
        w.put("transaction(Supplier)", () -> store.transaction(() -> null));
        w.put("writing(Supplier)", () -> store.writing(() -> null));
        w.put("writingIn(long,Runnable)", () -> store.writingIn(store.generation(), () -> { }));
        return w;
    }

    static String signature(Method m) {
        return m.getName() + "(" + Arrays.stream(m.getParameterTypes()).map(Class::getSimpleName)
                .collect(Collectors.joining(",")) + ")";
    }

    @Test
    void everyPublicMethodIsAReadOrAListedWrite() {
        Set<String> methods = Arrays.stream(Store.class.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()) && !Modifier.isStatic(m.getModifiers())
                        && !m.isSynthetic())
                .map(StoreLockTest::signature).collect(Collectors.toCollection(TreeSet::new));
        Set<String> known = new TreeSet<>(READS);
        known.addAll(writes().keySet());
        assertThat(methods).as("a new public method of Store: list it as a read or as a write (with its lock)")
                .isEqualTo(known);
    }

    @Test
    void everyWriteWaitsWhileARestoreHoldsTheLock() throws Exception {
        for (Map.Entry<String, Runnable> write : writes().entrySet()) {
            Future<?> call;
            try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
                call = pool.submit(write.getValue());
                Thread.sleep(150);
                assertThat(call.isDone()).as(write.getKey() + " waits for the restore").isFalse();
            }
            finish(call);
        }
    }

    @Test
    void upgradingOldRuleWeightsIsAWriteToo() throws Exception {
        store.saveRules(Rules.defaults());
        for (Runnable read : List.<Runnable> of(() -> store.rules(), () -> store.storedRules())) {
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.executeUpdate("update rules set weights_version = 0");
            }
            Future<?> call;
            try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
                call = pool.submit(read);
                Thread.sleep(150);
                assertThat(call.isDone()).isFalse();
            }
            finish(call);
        }
    }

    @Test
    void aRestoreDoesNotStartWhileAWriteRuns() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> write = pool.submit(() -> store.writing(() -> {
            inside.countDown();
            await(release);
            return null;
        }));
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(store.exclusive()).isEmpty();
        release.countDown();
        finish(write);
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            assertThat(restore).isNotNull();
        }
    }

    @Test
    void aRestoreWaitsAFewSecondsForAWriteThatRuns() throws Exception {
        CountDownLatch inside = new CountDownLatch(1);
        AtomicBoolean ended = new AtomicBoolean();
        Future<?> write = pool.submit(() -> store.writing(() -> {
            inside.countDown();
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ended.set(true);
            return null;
        }));
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            assertThat(ended).isTrue();
        }
        finish(write);
    }

    @Test
    void aWriteWaitsForARestoreOnlySoLong() throws Exception {
        Store.writerWait = java.time.Duration.ofMillis(300);
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            Future<?> write = pool.submit(() -> store.saveRules(Rules.defaults()));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> write.get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(Store.RestoringException.class);
        } finally {
            Store.writerWait = Store.WRITER_WAIT;
        }
    }

    @Test
    void aRestoreCannotStartInsideAWriteOfItsOwnThread() {
        store.writing(() -> {
            assertThat(store.exclusive()).isEmpty();
            return null;
        });
    }

    @Test
    void theRestoringThreadWritesWhileItHoldsTheLock() throws Exception {
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            // e.g. the plans a backup has as still being solved become stopped
            assertThat(pool.submit(() -> store.exclusive().isPresent()).get(15, TimeUnit.SECONDS)).isFalse();
            store.savePlan(plan(), 0, 0);
            store.transaction(() -> store.savePeriod(period()));
        }
    }

    @Test
    void aWriteOfAnOlderGenerationIsDroppedAfterARestore() throws Exception {
        long generation = store.generation();
        AtomicBoolean ran = new AtomicBoolean();
        assertThat(store.writingIn(generation, () -> ran.set(true))).isTrue();
        assertThat(ran).isTrue();
        try (Store.Exclusive restore = store.exclusive().orElseThrow()) {
            restore.restored();
        }
        assertThat(store.generation()).isEqualTo(generation + 1);
        ran.set(false);
        assertThat(store.writingIn(generation, () -> ran.set(true))).isFalse();
        assertThat(ran).isFalse();
        assertThat(store.writingIn(generation + 1, () -> ran.set(true))).isTrue();
    }

    @Test
    void anExclusiveLockIsGivenOnlyOnceAndThenAgain() throws Exception {
        Optional<Store.Exclusive> first = store.exclusive();
        assertThat(first).isPresent();
        // the second waits its few seconds for the first, then gives up
        assertThat(pool.submit(() -> store.exclusive().isPresent()).get(15, TimeUnit.SECONDS)).isFalse();
        first.get().close();
        assertThat(pool.submit(() -> {
            try (Store.Exclusive again = store.exclusive().orElseThrow()) {
                return true;
            }
        }).get(5, TimeUnit.SECONDS)).isTrue();
    }

    static void finish(Future<?> call) throws Exception {
        try {
            call.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            // the write ran (a revision conflict and the like are its own business)
        }
    }

    static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
