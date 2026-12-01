package app.dispofold.planning;

import app.dispofold.model.Thoroughness;

/**
 * The search budget of a thoroughness: a number of evaluated moves, so that the same seed, data and thoroughness
 * give the same plan on any machine, and a time limit as a safety net well above the time the moves take: about eight
 * to ten times the time measured with 150 people (about 2, 7 and 21 minutes), so that a much slower machine still
 * ends at the move limit. VERY_THOROUGH, for the final plan of a month, has the narrowest margin: its 10 000 000
 * moves took about 35 minutes on the demo month (150 people) on a machine where NORMAL takes 3 minutes, not 7, so
 * about 80 minutes on a machine like the one of the figures above; its two hours stay above that. The final pass after
 * the moves (FinalPass) adds about a tenth to a NORMAL search, more from THOROUGH on. When a time limit
 * ends a search before its moves, the plan says so (PlanState.timeLimitReached): it then depends on the machine.
 *
 * @param moves evaluated moves
 * @param seconds time limit
 */
public record SolveBudget(long moves, int seconds) {

    public static SolveBudget of(Thoroughness thoroughness) {
        return switch (thoroughness) {
            case FAST -> new SolveBudget(250_000, 1800);
            case NORMAL -> new SolveBudget(1_000_000, 3600);
            case THOROUGH -> new SolveBudget(3_000_000, 10800);
            case VERY_THOROUGH -> new SolveBudget(10_000_000, 7200);
        };
    }
}
