package app.dispofold.store;

import java.time.YearMonth;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

/**
 * The store with hooks that run once right after the next read of a stored period or plan: another writer in
 * between a read and the save of one request.
 */
@Alternative
@ApplicationScoped
public class HookedStore extends Store {

    /** Runs once after the next read of a stored period, then is cleared; null: none. */
    public static volatile Runnable afterPeriodRead;

    /** Runs once after the next read of the plan of {@link #planReadMonth}, then is cleared; null: none. */
    public static volatile Runnable afterPlanRead;

    /** The month whose plan read runs {@link #afterPlanRead}. */
    public static volatile YearMonth planReadMonth;

    /** Runs once after the call of {@link #periodMonths} with this number (1: the next call), then is cleared. */
    public static volatile Runnable atPeriodMonthsCall;

    /** Counts down the calls of {@link #periodMonths} until {@link #atPeriodMonthsCall} runs. */
    public static final java.util.concurrent.atomic.AtomicInteger periodMonthsCall =
            new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public java.util.List<YearMonth> periodMonths() {
        java.util.List<YearMonth> months = super.periodMonths();
        Runnable hook = atPeriodMonthsCall;
        if (hook != null && periodMonthsCall.decrementAndGet() == 0) {
            atPeriodMonthsCall = null;
            hook.run();
        }
        return months;
    }

    /** Runs once before the next {@link #saveRules(app.dispofold.model.Rules)}, then is cleared. */
    public static volatile Runnable beforeSaveRules;

    @Override
    public void saveRules(app.dispofold.model.Rules rules) {
        Runnable hook = beforeSaveRules;
        if (hook != null) {
            beforeSaveRules = null;
            hook.run();
        }
        super.saveRules(rules);
    }

    /** While true, there are no master data (an installation before its first import). */
    public static volatile boolean noDataset;

    @Override
    public Optional<app.dispofold.model.Dataset> dataset() {
        return noDataset ? Optional.empty() : super.dataset();
    }

    @Override
    public Optional<StoredPlan> plan(YearMonth month) {
        Optional<StoredPlan> read = super.plan(month);
        Runnable hook = afterPlanRead;
        if (hook != null && month.equals(planReadMonth)) {
            afterPlanRead = null;
            hook.run();
        }
        return read;
    }

    @Override
    public Optional<StoredPeriod> storedPeriod(YearMonth month) {
        Optional<StoredPeriod> read = super.storedPeriod(month);
        Runnable hook = afterPeriodRead;
        afterPeriodRead = null;
        if (hook != null) {
            hook.run();
        }
        return read;
    }
}
