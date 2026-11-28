package app.dispofold.planning;

/**
 * @param seed random seed; the same seed, input and {@code moveLimit} give the same plan
 * @param timeLimitSeconds wall clock limit
 * @param unimprovedSeconds stop early when the score has not improved for this long, counted from the first move, so
 *        that building the model and starting the search do not count (0: off)
 * @param moveLimit stop after this many evaluated moves (0: off); use it for reproducible runs, since a
 *        time limit depends on the speed of the machine
 * @param gapsOnly "Nur Lücken füllen": every cell of the given assignments that holds a duty or compensatory rest
 *        stays as it is (pinned for this solve only), except on a day with an absence, outside the employment or
 *        free inside an absence (the cell becomes free and its demand a gap to fill); free cells may get a duty but
 *        no compensatory rest, and in the end every new duty whose removal opens no gap is removed again
 */
public record SolveOptions(long seed, int timeLimitSeconds, int unimprovedSeconds, long moveLimit, boolean gapsOnly) {

    /** Options of an ordinary solve. */
    public SolveOptions(long seed, int timeLimitSeconds, int unimprovedSeconds, long moveLimit) {
        this(seed, timeLimitSeconds, unimprovedSeconds, moveLimit, false);
    }
}
