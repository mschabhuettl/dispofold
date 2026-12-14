package app.dispofold.solver;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.dispofold.model.AbsenceCredit;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.FreeDayHours;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;

/** The open days off for duty on 24 and 31 December and the absences of a month that take them, oldest first. */
final class FreeDays {

    /**
     * @param byDay the open day off each absence takes
     * @param withoutHours the days of absences that found none open
     * @param left the open days off that are left, oldest first
     */
    record Taken(Map<LocalDate, FreeDayHours> byDay, List<LocalDate> withoutHours, List<FreeDayHours> left) {
    }

    private FreeDays() {
    }

    /** The open days off after the previous month; null when unknown. */
    static List<FreeDayHours> before(YearMonth month, String personId, List<HistoryEntry> history) {
        String previous = month.minusMonths(1).toString();
        return history.stream().filter(e -> personId.equals(e.personId()) && previous.equals(e.month())
                && e.freeDaysOpenAfter() != null).map(HistoryEntry::freeDaysOpenAfter).findFirst().orElse(null);
    }

    /** The days of the person's absences whose type takes an open day off, in date order. */
    static List<LocalDate> days(String personId, Period period, Map<String, AbsenceType> types) {
        return (period.absences() == null ? List.<app.dispofold.model.Absence>of() : period.absences()).stream()
                .filter(a -> a.personId().equals(personId)).filter(a -> {
                    AbsenceType t = types.get(a.typeCode());
                    return t != null && t.reducesTarget() && t.creditKind() == AbsenceCredit.FREE_DAY_HOURS;
                }).map(a -> a.date()).distinct().sorted().toList();
    }

    /** Each day, in date order, takes the oldest open day off. */
    static Taken take(List<FreeDayHours> open, List<LocalDate> days) {
        List<FreeDayHours> left = new ArrayList<>(open == null ? List.of() : open);
        left.sort(Comparator.comparing(FreeDayHours::date));
        Map<LocalDate, FreeDayHours> byDay = new HashMap<>();
        List<LocalDate> without = new ArrayList<>();
        for (LocalDate d : days) {
            if (left.isEmpty()) {
                without.add(d);
            } else {
                byDay.put(d, left.remove(0));
            }
        }
        return new Taken(byDay, without, left);
    }
}
