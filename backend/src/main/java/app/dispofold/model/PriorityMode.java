package app.dispofold.model;

/** How the order of an area counts ({@link Area#priorityMode}, {@link Person#areaPriority}). */
public enum PriorityMode {
    /** A preference: weighed against the other quality rules (rule areaPriority). */
    SOFT,
    /** Before every other quality rule, after demand and the rules on working time (rule areaPriorityFirst). */
    HARD
}
