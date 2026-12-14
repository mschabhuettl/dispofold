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
