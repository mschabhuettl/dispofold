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

    /** The version follows the shifts; a version this program does not know stays, for the validator to refuse. */
    public Dataset {
        if (version == VERSION || version == VERSION_RESTING) {
            version = shifts != null && shifts.stream().anyMatch(s -> s != null && s.resting()) ? VERSION_RESTING
                    : VERSION;
        }
    }

    /** The same dataset with these shifts. */
    public Dataset withShifts(List<ShiftType> newShifts) {
        return new Dataset(format, version, source, areas, newShifts, demand, holidays, absenceTypes, people,
                restrictions, history, periods);
    }

    /** The same dataset with every shift awake, as a closed month sees it. */
    public Dataset withoutResting() {
        return shifts == null || version != VERSION_RESTING ? this
                : withShifts(shifts.stream().map(s -> s == null ? null : s.withResting(false)).toList());
    }
}
