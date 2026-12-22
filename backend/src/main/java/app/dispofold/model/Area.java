package app.dispofold.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A planning area such as emergency call taking.
 *
 * @param priorityMode how the order of the area's people counts ({@link Person#areaPriority}), null: SOFT. Set in
 *        Dispofold, kept by an import; written only when HARD
 */
public record Area(String id, String name, String color,
        @JsonInclude(JsonInclude.Include.NON_NULL) PriorityMode priorityMode) {

    public Area {
        priorityMode = priorityMode == PriorityMode.SOFT ? null : priorityMode;
    }

    /** An area whose order, if any, is a preference. */
    public Area(String id, String name, String color) {
        this(id, name, color, null);
    }

    /** The same area with another {@link #priorityMode}. */
    public Area withPriorityMode(PriorityMode mode) {
        return new Area(id, name, color, mode);
    }
}
