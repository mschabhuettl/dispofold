package app.dispofold.solver;

import java.time.LocalDate;
import java.util.Map;

import app.dispofold.model.ShiftCategory;

/**
 * A value of {@link DutyCell#getShift()}: a shift variant of an area, or the compensatory rest marker.
 * Times are minutes; {@code startMinute} is the minute of the day, the duty may end on the next day.
 */
public final class ShiftOption {

    public static final String COMP_REST_ID = "ER";

    private final String id;
    private final String areaId;
    private final int startMinute;
    private final int durationMinutes;
    private final ShiftCategory category;
    private final boolean night;
    private final boolean unpopular;
    private final boolean compRest;
    private final int rarity;
    private boolean resting;
    private Map<LocalDate, Integer> outsideMinutes = Map.of();

    public ShiftOption(String id, String areaId, int startMinute, int durationMinutes, ShiftCategory category,
            boolean night, boolean unpopular, boolean compRest) {
        this(id, areaId, startMinute, durationMinutes, category, night, unpopular, compRest, 0);
    }

    /** @param rarity how rare the shift was in the history, 0 (usual) to 100 (never worked); see RosterBuilder */
    public ShiftOption(String id, String areaId, int startMinute, int durationMinutes, ShiftCategory category,
            boolean night, boolean unpopular, boolean compRest, int rarity) {
        this.id = id;
        this.areaId = areaId;
        this.startMinute = startMinute;
        this.durationMinutes = durationMinutes;
        this.category = category;
        this.night = night;
        this.unpopular = unpopular;
        this.compRest = compRest;
        this.rarity = rarity;
    }

    public static ShiftOption compRest() {
        return new ShiftOption(COMP_REST_ID, null, 0, 0, null, false, false, true);
    }

    public String getId() {
        return id;
    }

    public String getAreaId() {
        return areaId;
    }

    public int getStartMinute() {
        return startMinute;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public ShiftCategory getCategory() {
        return category;
    }

    public boolean isNight() {
        return night;
    }

    public boolean isUnpopular() {
        return unpopular;
    }

    public boolean isCompRest() {
        return compRest;
    }

    public int getRarity() {
        return rarity;
    }

    /** The shift rests: a duty on it stays, nothing chooses it any more (see ShiftType#resting). */
    public boolean isResting() {
        return resting;
    }

    public void setResting(boolean resting) {
        this.resting = resting;
    }

    /** Real minutes of a duty on this shift on the given day outside every demand window of its area. */
    public int getOutsideMinutes(LocalDate date) {
        return outsideMinutes.getOrDefault(date, 0);
    }

    /** @param outsideMinutes by day, only the days with minutes outside; see RosterBuilder */
    public void setOutsideMinutes(Map<LocalDate, Integer> outsideMinutes) {
        this.outsideMinutes = outsideMinutes;
    }

    @Override
    public String toString() {
        return id;
    }
}
