package app.dispofold.solver;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.FixedAssignment;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAssignment;
import app.dispofold.planning.PlanningInput;

/**
 * Counts of a month's plan against a rule and rule candidates, without names, to judge how many plans a rule change
 * would touch. Only duties of the month count; weeks only when they lie wholly inside the month.
 */
public final class RuleCounts {

    private static final int DAY = 24 * 60;

    /**
     * @param intoProtectedAbsence duties that reach into a day with an absence of a type that protects the whole day
     * @param intoOtherAbsence duties that reach into a day with an absence of another type
     * @param intoExit duties that reach into the day after the exit
     * @param againstFixedDuty stored cells, not pinned, on a day with another fixed duty of the month
     * @param weeksWithoutFreeDay weeks of a person with enough weekly rest but no calendar day (0 to 24) without duty
     * @param over24Hours duties after whose start a person works more than the longest duty within 24 hours
     * @param previousIntoProtectedDay duties of the previous month that reach into a protected first day of the month
     *        (counted in the previous month when it has a plan, not hard here)
     */
    public record MonthCounts(YearMonth month, int intoProtectedAbsence, int intoOtherAbsence, int intoExit,
            int againstFixedDuty, int weeksWithoutFreeDay, int over24Hours, int previousIntoProtectedDay) {
    }

    /** The duties of the previous month that reach into the first day of the month protected as a whole day. */
    public static List<app.dispofold.model.PreviousDuty> previousIntoProtectedDay(PlanningInput in) {
        return new RosterBuilder(in, true).build().getCells().stream()
                .filter(c -> !c.isInMonth() && c.reachesIntoProtectedDay())
                .map(c -> new app.dispofold.model.PreviousDuty(c.getStaff().getId(), c.getDate(),
                        c.getShift().getId()))
                .toList();
    }

    private RuleCounts() {
    }

    public static MonthCounts count(PlanningInput in) {
        Roster roster = new RosterBuilder(in, true).build();
        TimeLine timeLine = roster.getTimeLine();
        YearMonth month = in.period().month();
        Map<String, Person> people = new HashMap<>();
        in.dataset().people().forEach(p -> people.put(p.id(), p));
        Map<String, AbsenceType> types = new HashMap<>();
        in.dataset().absenceTypes().forEach(t -> types.put(t.code(), t));
        Map<String, Absence> absences = new HashMap<>();
        List<Period> periods = new ArrayList<>(in.dataset().periods() == null ? List.of() : in.dataset().periods());
        periods.add(in.period());
        periods.forEach(p -> p.absences().forEach(a -> absences.put(a.personId() + "|" + a.date(), a)));

        int protectedAbsence = 0, otherAbsence = 0, exit = 0, weeks = 0, over = 0, previous = 0;
        Map<Staff, List<DutyCell>> work = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (!c.isWork() || c.isCompRest()) {
                continue;
            }
            // duties of the previous month count for the weeks and the 24 hours, but are not counted themselves
            work.computeIfAbsent(c.getStaff(), s -> new ArrayList<>()).add(c);
            if (!c.isInMonth() && c.reachesIntoProtectedDay()) {
                previous++;
            }
            if (!c.isInMonth() || !c.reachesIntoNextDay()) {
                continue;
            }
            Person p = people.get(c.getStaff().getId());
            LocalDate next = c.getDate().plusDays(1);
            Absence a = absences.get(p.id() + "|" + next);
            if (p.employedOn(c.getDate()) && !p.employedOn(next)) {
                exit++;
            } else if (a != null) {
                AbsenceType type = types.get(a.typeCode());
                if (type != null && type.protectsWholeDay()) {
                    protectedAbsence++;
                } else {
                    otherAbsence++;
                }
            }
        }
        long first = timeLine.midnight(month.atDay(1));
        long last = timeLine.midnight(month.atEndOfMonth().plusDays(1));
        for (Map.Entry<Staff, List<DutyCell>> e : work.entrySet()) {
            List<DutyCell> cells = e.getValue();
            cells.sort(Comparator.comparingLong(DutyCell::getStart));
            Staff.Limits limits = e.getKey().getLimits();
            for (Week w : roster.getWeeks()) {
                if (w.start() >= first && w.end() <= last && longestRest(w, cells) >= limits.weeklyRest()
                        && !hasFreeDay(w, cells, timeLine)) {
                    weeks++;
                }
            }
            for (DutyCell a : cells) {
                if (!a.isInMonth()) {
                    continue;
                }
                long end = a.getStart() + DAY;
                long minutes = 0;
                for (DutyCell b : cells) {
                    minutes += Math.max(0, Math.min(b.getEnd(), end) - Math.max(b.getStart(), a.getStart()));
                }
                if (minutes > limits.maxDuty()) {
                    over++;
                }
            }
        }
        return new MonthCounts(month, protectedAbsence, otherAbsence, exit, againstFixed(in), weeks, over, previous);
    }

    /** Stored cells, not pinned, whose day has a fixed duty of the month with another shift. */
    private static int againstFixed(PlanningInput in) {
        Map<String, FixedAssignment> fixed = new HashMap<>();
        in.period().fixed().forEach(f -> fixed.put(f.personId() + "|" + f.date(), f));
        int count = 0;
        for (PlanAssignment a : in.assignments()) {
            FixedAssignment f = fixed.get(a.personId() + "|" + a.date());
            if (!a.pinned() && f != null && (a.shiftId() != null || a.compRest())
                    && (a.compRest() || !Objects.equals(f.shiftId(), a.shiftId()))) {
                count++;
            }
        }
        return count;
    }

    /** The longest stretch without duty inside the week, the duties sorted by start. */
    private static long longestRest(Week w, List<DutyCell> cells) {
        long free = w.start();
        long longest = 0;
        for (DutyCell c : cells) {
            if (c.getEnd() <= w.start() || c.getStart() >= w.end()) {
                continue;
            }
            longest = Math.max(longest, c.getStart() - free);
            free = Math.max(free, c.getEnd());
        }
        return Math.max(longest, w.end() - free);
    }

    private static boolean hasFreeDay(Week w, List<DutyCell> cells, TimeLine timeLine) {
        for (LocalDate d = timeLine.local(w.start()).toLocalDate(); timeLine.midnight(d) < w.end(); d = d.plusDays(1)) {
            long from = timeLine.midnight(d);
            long to = timeLine.midnight(d.plusDays(1));
            if (cells.stream().noneMatch(c -> c.getStart() < to && c.getEnd() > from)) {
                return true;
            }
        }
        return false;
    }
}
