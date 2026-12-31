package app.dispofold.model;

import java.time.LocalTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One shift variant of an area. If {@code end} is not after {@code start} the shift ends on the next day.
 * Paid minutes equal the duration (paid breaks are part of the duty under the collective agreement).
 *
 * @param category optional; derived from the times when null
 * @param unpopular counted separately in the fairness overview
 * @param usage share of the area's duties on this shift in the history months (0 to 1), as an import computes it;
 *        null when unknown (the shift counts as usual); written only when set
 * @param resting the shift is kept for the closed months that use it, open months cannot plan it any more; set in
 *        Dispofold or by an import that no longer has the shift; written only when set, and then the dataset has
 *        version {@link Dataset#VERSION_RESTING}
 */
public record ShiftType(String id, String areaId, String code, String name, LocalTime start, LocalTime end,
        ShiftCategory category, String color, boolean unpopular,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double usage,
        @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean resting) {

    /** A shift that does not rest. */
    public ShiftType(String id, String areaId, String code, String name, LocalTime start, LocalTime end,
            ShiftCategory category, String color, boolean unpopular, Double usage) {
        this(id, areaId, code, name, start, end, category, color, unpopular, usage, false);
    }

    /** A shift without a share in the history. */
    public ShiftType(String id, String areaId, String code, String name, LocalTime start, LocalTime end,
            ShiftCategory category, String color, boolean unpopular) {
        this(id, areaId, code, name, start, end, category, color, unpopular, null);
    }

    /** The same shift with another {@link #usage}. */
    public ShiftType withUsage(Double newUsage) {
        return new ShiftType(id, areaId, code, name, start, end, category, color, unpopular, newUsage, resting);
    }

    /** The same shift with another {@link #resting}. */
    public ShiftType withResting(boolean newResting) {
        return newResting == resting ? this
                : new ShiftType(id, areaId, code, name, start, end, category, color, unpopular, usage, newResting);
    }
}
