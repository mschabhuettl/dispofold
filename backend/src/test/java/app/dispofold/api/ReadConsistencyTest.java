package app.dispofold.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.model.Absence;
import app.dispofold.model.Period;
import app.dispofold.model.PlanAssignment;
import app.dispofold.store.HookedStore;
import app.dispofold.store.Store;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.security.TestSecurity;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;

/** What one request reads stays one state when someone saves the planning month in between two of its reads. */
@QuarkusTest
@TestProfile(HookedStoreProfile.class)
@TestSecurity(user = "planer", roles = "planner")
class ReadConsistencyTest {

    static final YearMonth MONTH = YearMonth.of(2031, 3);

    @Inject
    ObjectMapper mapper;

    @Inject
    FakePlanningFacade facade;

    @Inject
    Store store;

    @Inject
    javax.sql.DataSource dataSource;

    @BeforeEach
    void importData() throws Exception {
        HookedStore.afterPeriodRead = null;
        FakePlanningFacade.solveMillis = 100;
        FakePlanningFacade.fail = false;
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(MONTH)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
    }

    @Inject
    PlanService plans;

    @AfterEach
    void cleanUp() throws Exception {
        HookedStore.afterPeriodRead = null;
        HookedStore.afterPlanRead = null;
        // a cell set in the month before stored a plan of it: the next class has no plan there
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            s.executeUpdate("delete from plan where ym = '" + MONTH.minusMonths(1) + "'");
        }
        await().atMost(Duration.ofSeconds(10)).until(() -> !facade.isSolving(MONTH)
                && !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
    }

    /** Another planner's save of the month, with one more absence. */
    void saveAbsenceInBetween() {
        HookedStore.afterPeriodRead = () -> {
            Period p = store.period(MONTH).orElseThrow();
            List<Absence> absences = new ArrayList<>(p.absences());
            absences.add(new Absence("P0002", MONTH.atDay(20), "U"));
            store.savePeriod(new Period(MONTH, absences, p.wishes(), p.fixed(), p.previousDuties()));
        };
    }

    @Test
    void thePeriodComesWithTheRevisionOfItsContent() {
        JsonPath before = given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath();
        long revision = before.getLong("revision");
        int absences = before.getList("absences").size();
        saveAbsenceInBetween();
        JsonPath read = given().get("/api/periods/" + MONTH).then().statusCode(200).extract().jsonPath();
        // either the state before the other save or the one after it, never the old content with the new revision
        if (read.getLong("revision") == revision) {
            assertThat(read.getList("absences")).hasSize(absences);
        } else {
            assertThat(read.getLong("revision")).isEqualTo(revision + 1);
            assertThat(read.getList("absences")).hasSize(absences + 1);
        }
    }

    @Test
    void aNewMonthSavedInBetweenComesWithItsRevision() {
        YearMonth empty = YearMonth.of(2041, 7);
        HookedStore.afterPeriodRead = () -> store.savePeriod(new Period(empty,
                List.of(new Absence("P0002", empty.atDay(3), "U")), List.of(), List.of(), List.of()));
        JsonPath read = given().get("/api/periods/" + empty).then().statusCode(200).extract().jsonPath();
        // the empty month before the save or the saved one, never the saved content with revision 0
        assertThat(read.getList("absences")).hasSize(read.getLong("revision") == 0 ? 0 : 1);
    }

    @Test
    void aMonthClosedDuringAnImportKeepsThePeopleItHas() throws Exception {
        YearMonth june = YearMonth.of(2044, 6);
        YearMonth july = june.plusMonths(1);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(june)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        for (YearMonth m : List.of(june, july)) {
            given().contentType(ContentType.JSON)
                    .body(mapper.writeValueAsString(new PlanAssignment("P0006", m.atDay(5), "AN-T", false, true)))
                    .put("/api/plans/" + m + "/cells").then().statusCode(200);
        }
        plans.closeMonth(june, version(plans, june));
        // while the import of a dataset without P0006 runs, another planner closes July
        CompletableFuture<Void>[] closing = new CompletableFuture[1];
        HookedStore.periodMonthsCall.set(2);
        HookedStore.atPeriodMonthsCall = () -> {
            closing[0] = CompletableFuture.runAsync(() -> {
                try {
                    plans.closeMonth(july, version(plans, july));
                } catch (RuntimeException refused) {
                    // refused after the import (July lost the person's duty and is empty): the order holds
                }
            });
            try {
                closing[0].get(2, TimeUnit.SECONDS);
            } catch (TimeoutException waiting) {
                // the closing waits for the import
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        try {
            app.dispofold.model.Dataset d = TestData.dataset(july.plusMonths(1));
            given().contentType(ContentType.JSON).body(mapper.writeValueAsString(new app.dispofold.model.Dataset(
                    d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(),
                    d.absenceTypes(), d.people().subList(0, 5), d.restrictions(), d.history(), d.periods())))
                    .post("/api/import/dataset?replace=true").then().statusCode(200);
            closing[0].get(10, TimeUnit.SECONDS);
            String from = given().get("/api/dataset").then().extract().jsonPath()
                    .getString("people.find { it.id == 'P0006' }.excludedFrom");
            boolean julyHasDuty = plans.plan(july).assignments().stream()
                    .anyMatch(a -> a.personId().equals("P0006") && a.shiftId() != null);
            // a closed July with the person's duty needs the person in July
            if (plans.isClosed(july) && julyHasDuty) {
                assertThat(java.time.LocalDate.parse(from)).isAfter(july.atEndOfMonth());
            }
        } finally {
            HookedStore.atPeriodMonthsCall = null;
            for (YearMonth m : List.of(july, june)) {
                if (plans.isClosed(m)) {
                    plans.reopen(m);
                }
            }
        }
    }

    @Test
    void aMonthSavedRightBeforeAnImportLocksItsMonthsIsLockedToo() throws Exception {
        YearMonth month = YearMonth.of(2046, 3);
        YearMonth added = YearMonth.of(2046, 9);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(month)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        // right after the import listed the months to lock, another planner saves a new month with an absence of
        // P0006 (whom the import removes) and starts editing its plan, which takes a while
        CompletableFuture<?>[] editing = new CompletableFuture<?>[1];
        HookedStore.periodMonthsCall.set(1);
        HookedStore.atPeriodMonthsCall = () -> {
            store.savePeriod(new Period(added, List.of(new Absence("P0006", added.atDay(3), "U")), List.of(),
                    List.of(), List.of()));
            FakePlanningFacade.analyzeMillis = 1500;
            editing[0] = CompletableFuture.runAsync(() -> plans.setCell(added,
                    new PlanAssignment("P0001", added.atDay(4), "AN-T", false, true)));
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            app.dispofold.model.Dataset d = TestData.dataset(month);
            String body = mapper.writeValueAsString(new app.dispofold.model.Dataset(d.format(), d.version(),
                    d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(), d.absenceTypes(),
                    d.people().subList(0, 5), d.restrictions(), d.history(), d.periods()));
            CompletableFuture<Integer> imported = CompletableFuture.supplyAsync(() -> given()
                    .contentType(ContentType.JSON).body(body).post("/api/import/dataset?replace=true").statusCode());
            // both finish: neither waits for the other forever
            assertThat(imported.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            editing[0].get(20, TimeUnit.SECONDS);
            assertThat(store.period(added).orElseThrow().absences()).isEmpty();
        } finally {
            HookedStore.atPeriodMonthsCall = null;
            FakePlanningFacade.analyzeMillis = 0;
        }
    }

    @Test
    void aMonthSavedRightAfterAnImportCheckedItsMonthsDoesNotStopIt() throws Exception {
        YearMonth month = YearMonth.of(2047, 3);
        YearMonth added = YearMonth.of(2047, 9);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(month)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        // right after the import checked under its locks that no month was added, another planner saves a new month
        // with an absence of P0006 (whom the import removes) and starts editing its plan, which takes a while
        CompletableFuture<?>[] editing = new CompletableFuture<?>[1];
        HookedStore.periodMonthsCall.set(2);
        HookedStore.atPeriodMonthsCall = () -> {
            editing[0] = CompletableFuture.runAsync(() -> {
                store.savePeriod(new Period(added, List.of(new Absence("P0006", added.atDay(3), "U")), List.of(),
                        List.of(), List.of()));
                plans.setCell(added, new PlanAssignment("P0001", added.atDay(4), "AN-T", false, true));
            });
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        FakePlanningFacade.analyzeMillis = 1500;
        try {
            app.dispofold.model.Dataset d = TestData.dataset(month);
            String body = mapper.writeValueAsString(new app.dispofold.model.Dataset(d.format(), d.version(),
                    d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(), d.absenceTypes(),
                    d.people().subList(0, 5), d.restrictions(), d.history(), d.periods()));
            CompletableFuture<Integer> imported = CompletableFuture.supplyAsync(() -> given()
                    .contentType(ContentType.JSON).body(body).post("/api/import/dataset?replace=true").statusCode());
            // both finish: neither waits for the other forever
            assertThat(imported.get(20, TimeUnit.SECONDS)).isEqualTo(200);
            editing[0].get(20, TimeUnit.SECONDS);
        } finally {
            HookedStore.atPeriodMonthsCall = null;
            FakePlanningFacade.analyzeMillis = 0;
        }
    }

    @Test
    void rulesOfAnOlderVersionAreUpgradedWithoutLosingASaveInBetween() throws Exception {
        store.saveRules(app.dispofold.model.Rules.defaults());
        try (java.sql.Connection c = dataSource.getConnection(); java.sql.Statement s = c.createStatement()) {
            s.execute("update rules set weights_version = "
                    + (app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION - 1));
        }
        // while a reader upgrades the old rules it read, another reader upgrades them too and a planner then saves a
        // change based on the stored revision
        CompletableFuture<?>[] saving = new CompletableFuture<?>[1];
        HookedStore.beforeSaveRules = () -> {
            saving[0] = CompletableFuture.runAsync(() -> {
                store.rules();
                store.saveRules(app.dispofold.model.Rules.defaults().withHabitMonths(7),
                        store.storedRules().revision());
            });
            try {
                saving[0].get(500, TimeUnit.MILLISECONDS);
            } catch (TimeoutException waiting) {
                // the save waits for the upgrade
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        try {
            store.rules();
            boolean refused;
            try {
                saving[0].get(5, TimeUnit.SECONDS);
                refused = false;
            } catch (java.util.concurrent.ExecutionException e) {
                refused = e.getCause() instanceof Store.ConflictException;
            }
            // the planner's change is either kept or refused as a conflict, never lost silently
            assertThat(refused || Integer.valueOf(7).equals(store.rules().habitMonths())).isTrue();
        } finally {
            HookedStore.beforeSaveRules = null;
            store.saveRules(app.dispofold.model.Rules.defaults());
        }
    }

    @Test
    void aPrintMarkDuringALongImportWaitsAndIsStored() throws Exception {
        YearMonth month = YearMonth.of(2050, 2);
        given().contentType(ContentType.JSON).body(mapper.writeValueAsString(TestData.dataset(month)))
                .post("/api/import/dataset?replace=true").then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0001", month.atDay(5), "AN-T", false, true)))
                .put("/api/plans/" + month + "/cells").then().statusCode(200);
        // a long import writes the month's plan inside its transaction and takes 4 seconds more (H2 gives up waiting
        // for a row's lock after 2)
        java.util.concurrent.CountDownLatch written = new java.util.concurrent.CountDownLatch(1);
        CompletableFuture<Void> importing = CompletableFuture.runAsync(() -> store.transaction(() -> {
            store.savePlan(store.plan(month).orElseThrow().plan(), 0, 0);
            written.countDown();
            try {
                Thread.sleep(4_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));
        written.await(5, TimeUnit.SECONDS);
        // printing meanwhile: a clean answer once the import is done, and the mark is stored
        given().post("/api/plans/" + month + "/issued").then().statusCode(org.hamcrest.Matchers.lessThan(300));
        importing.get(30, TimeUnit.SECONDS);
        assertThat(store.plan(month).orElseThrow().issued()).isNotNull();
    }

    @Test
    void thePlanStateNeedsNoMasterData() {
        HookedStore.noDataset = true;
        try {
            given().get("/api/plans/2042-01").then().statusCode(200).body("previousUnknownShifts", equalTo(0));
        } finally {
            HookedStore.noDataset = false;
        }
    }

    @Test
    void aPlanSolvedOnTheInputBeforeAChangeIsStale() {
        // the version before the hook is set: asking for it later would run the hook
        String shown = shownVersion();
        saveAbsenceInBetween();
        given().contentType(ContentType.JSON).header("If-Match", shown).body("{}").post("/api/plans/" + MONTH + "/solve")
                .then().statusCode(202);
        await().atMost(Duration.ofSeconds(10))
                .until(() -> !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
        assertThat(HookedStore.afterPeriodRead).isNull();
        // the run planned without the absence saved during its start: its plan is not current
        given().get("/api/plans/" + MONTH).then().body("stale", equalTo(true));
    }

    @Test
    void aChangeOfThePreviousMonthDuringTheSolveStartShowsAsChanged() throws Exception {
        YearMonth previous = MONTH.minusMonths(1);
        given().contentType(ContentType.JSON)
                .body(mapper.writeValueAsString(new PlanAssignment("P0002", previous.atDay(10), "DR-N", false, true)))
                .put("/api/plans/" + previous + "/cells").then().statusCode(200);
        String shown = shownVersion();
        // right after the solve start read the previous month's plan, another planner changes its last day
        CompletableFuture<Void>[] change = new CompletableFuture[1];
        HookedStore.planReadMonth = previous;
        HookedStore.afterPlanRead = () -> {
            change[0] = CompletableFuture.runAsync(() -> plans.setCell(previous,
                    new PlanAssignment("P0003", previous.atEndOfMonth(), "DR-N", false, true)));
            try {
                change[0].get(2, TimeUnit.SECONDS);
            } catch (TimeoutException waiting) {
                // the change waits for the solve start
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        given().contentType(ContentType.JSON).header("If-Match", shown).body("{}").post("/api/plans/" + MONTH + "/solve")
                .then().statusCode(202);
        change[0].get(10, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(10))
                .until(() -> !given().get("/api/plans/" + MONTH).then().extract().<Boolean> path("solving"));
        // the run planned on the previous month before the change
        given().get("/api/plans/" + MONTH).then().body("previousMonthChanged", equalTo(true));
    }

    private static String shownVersion() {
        String updated = given().get("/api/plans/" + MONTH).then().statusCode(200).extract().path("plan.updated");
        return updated == null ? "none" : updated;
    }

    private static String version(PlanService plans, java.time.YearMonth month) {
        java.time.Instant updated = plans.plan(month).updated();
        return updated == null ? "none" : updated.toString();
    }
}
