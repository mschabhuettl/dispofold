package app.dispofold.model;

import java.util.List;

/**
 * The import and master data format (see docs/datenformat.md). Every source of data (an export from the
 * current planning system, the synthetic demo data, other systems) delivers exactly this document.
 */
public record Dataset(String format, int version, String source, List<Area> areas, List<ShiftType> shifts,
        List<DemandRule> demand, List<Holiday> holidays, List<AbsenceType> absenceTypes, List<Person> people,
        List<Restriction> restrictions, List<HistoryEntry> history, List<Period> periods) {

    public static final String FORMAT = "dispofold/dataset";
    public static final int VERSION = 2;
    /**
     * The version of a dataset with a resting shift ({@link ShiftType#resting}): a program from before there were any
     * ignores unknown keys and would plan the shift, so it must refuse the file by its version.
     */
    public static final int VERSION_RESTING = 3;
    /**
     * The version of a dataset with a demand rule for the day after its start day ({@link DemandRule#nextDay}), with or
     * without a resting shift: a program from before there were any reads version 3 but would put the window on the
     * start day, so it must refuse the file by its version.
     */
    public static final int VERSION_NEXT_DAY = 4;
    /** The highest version this program reads; stored data with a higher one stop its start (StoredVersionCheck). */
    public static final int MAX_VERSION = VERSION_NEXT_DAY;

    /** Whether this program reads a dataset of the version. */
    public static boolean readable(int version) {
        return version >= VERSION && version <= MAX_VERSION;
    }

    /** The version follows the content; a version this program does not know stays, for the validator to refuse. */
    public Dataset {
        if (readable(version)) {
            version = demand != null && demand.stream().anyMatch(r -> r != null && r.nextDay()) ? VERSION_NEXT_DAY
                    : anyResting(shifts) ? VERSION_RESTING : VERSION;
        }
    }

    private static boolean anyResting(List<ShiftType> shifts) {
        return shifts != null && shifts.stream().anyMatch(s -> s != null && s.resting());
    }

    /** The same dataset with these shifts. */
    public Dataset withShifts(List<ShiftType> newShifts) {
        return new Dataset(format, version, source, areas, newShifts, demand, holidays, absenceTypes, people,
                restrictions, history, periods);
    }

    /** The same dataset with every shift awake, as a closed month sees it. */
    public Dataset withoutResting() {
        return !anyResting(shifts) ? this
                : withShifts(shifts.stream().map(s -> s == null ? null : s.withResting(false)).toList());
    }
}
