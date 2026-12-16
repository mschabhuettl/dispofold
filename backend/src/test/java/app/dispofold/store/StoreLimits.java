package app.dispofold.store;

/** For tests in other packages: the limit of the store's values in force (package-private in {@link Store}). */
public final class StoreLimits {

    private StoreLimits() {
    }

    public static void set(int maxValue) {
        Store.maxValue = maxValue;
    }

    public static void reset() {
        Store.maxValue = Store.MAX_VALUE;
    }
}
