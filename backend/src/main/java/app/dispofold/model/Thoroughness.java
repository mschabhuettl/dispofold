package app.dispofold.model;

/**
 * How long a planning searches for a better plan: a fixed number of evaluated moves, so that the same seed, data and
 * thoroughness give the same plan on any machine (see SolveBudget), as long as the moves end the search before its time
 * limit (VERY_THOROUGH may reach its hour first on a slow machine).
 */
public enum Thoroughness {
    /** The budget before version 0.28: 250 000 moves, about 2 minutes with 150 people. */
    FAST,
    /** The default. */
    NORMAL,
    /** About three times as long as NORMAL. */
    THOROUGH,
    /**
     * For the final plan of a month: ten times the moves of NORMAL, at most an hour; on a machine that is not fast
     * the hour ends the search before the moves (see SolveBudget).
     */
    VERY_THOROUGH
}
