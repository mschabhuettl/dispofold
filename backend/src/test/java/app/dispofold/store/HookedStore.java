package app.dispofold.store;

import java.time.YearMonth;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

/**
 * The store with a hook that runs once right after the next read of a stored period: another writer saving in
 * between two reads of one request.
 */
@Alternative
@ApplicationScoped
public class HookedStore extends Store {

    /** Runs once after the next read of a stored period, then is cleared; null: none. */
    public static volatile Runnable afterPeriodRead;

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
