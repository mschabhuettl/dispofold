package app.dispofold.solver;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import app.dispofold.model.PlanAssignment;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;

/**
 * Key figures of the blocks of a plan, as the dispatch centre counts them: single duties (a block of one day), single
 * free days (one day without duty and without absence between two duties), the mean block length, switches between
 * night and non-night duties (consecutive duties of a person, free days between them skipped) and the people with
 * one, and single nights (a night between two days without night). Duties of the previous month count as the start
 * of a block or a switch; only blocks, free days and switches that end in the month are counted.
 */
record PlanMetrics(int singleDuties, int singleFreeDays, double meanBlock, int switches, int peopleSwitching,
        int singleNights) {

    static PlanMetrics of(PlanningInput input, List<PlanAssignment> assignments) {
        YearMonth month = input.period().month();
        Map<String, ShiftCategory> category = new HashMap<>();
        for (ShiftType s : input.dataset().shifts()) {
            category.put(s.id(), s.category());
        }
        Map<String, TreeMap<LocalDate, Boolean>> duties = new HashMap<>();
        input.period().previousDuties().forEach(d -> {
            if (category.containsKey(d.shiftId())) {
                duties.computeIfAbsent(d.personId(), k -> new TreeMap<>()).put(d.date(),
                        category.get(d.shiftId()) == ShiftCategory.NIGHT);
            }
        });
        for (PlanAssignment a : assignments) {
            if (a.shiftId() != null && !a.compRest() && category.containsKey(a.shiftId())) {
                duties.computeIfAbsent(a.personId(), k -> new TreeMap<>()).put(a.date(),
                        category.get(a.shiftId()) == ShiftCategory.NIGHT);
            }
        }
        Set<String> absent = new HashSet<>();
        input.period().absences().forEach(a -> absent.add(a.personId() + a.date()));
        int singles = 0, freeDays = 0, blocks = 0, blockDays = 0, switches = 0, people = 0, singleNights = 0;
        for (Map.Entry<String, TreeMap<LocalDate, Boolean>> e : duties.entrySet()) {
            TreeMap<LocalDate, Boolean> days = e.getValue();
            int own = 0;
            LocalDate prev = null;
            for (Map.Entry<LocalDate, Boolean> d : days.entrySet()) {
                LocalDate date = d.getKey();
                boolean night = d.getValue();
                if (YearMonth.from(date).equals(month)) {
                    boolean before = days.containsKey(date.minusDays(1));
                    boolean after = days.containsKey(date.plusDays(1));
                    singles += !before && !after ? 1 : 0;
                    if (!after) {
                        int n = 1;
                        while (days.containsKey(date.minusDays(n))) {
                            n++;
                        }
                        blocks++;
                        blockDays += n;
                    }
                    if (night && !Boolean.TRUE.equals(days.get(date.minusDays(1)))
                            && !Boolean.TRUE.equals(days.get(date.plusDays(1)))) {
                        singleNights++;
                    }
                    if (prev != null && prev.plusDays(2).equals(date)
                            && !absent.contains(e.getKey() + prev.plusDays(1))) {
                        freeDays++;
                    }
                    if (prev != null && days.get(prev) != night) {
                        switches++;
                        own++;
                    }
                }
                prev = date;
            }
            people += own > 0 ? 1 : 0;
        }
        return new PlanMetrics(singles, freeDays, blocks == 0 ? 0 : (double) blockDays / blocks, switches, people,
                singleNights);
    }

    /**
     * Staffing against the minimum demand of the solved input (exact roster): planned duty hours of the month over the
     * minimum demand in person hours, person hours above the minimum inside the demand, the targets (scaled, work part)
     * over the minimum demand, the people ending more than 8 h below their real target (and below their scaled target,
     * and the people whose scaled target alone is more than 8 h below the real one), the real targets less the
     * counted hours per person, the people more than 16 and 24 h below their real target and the largest shortfall,
     * the people ending more than 8 h above their real and their scaled target.
     */
    static String staffing(PlanningInput solved) {
        Roster roster = new RosterBuilder(solved, true).build();
        long required = 0, above = 0, overUpper = 0, room = 0, planned = 0, targets = 0;
        for (DemandSegment s : roster.getSegments()) {
            required += s.required() * s.minutes();
            long n = roster.getCells().stream().filter(c -> c.isWork() && c.getAreaId().equals(s.areaId())
                    && c.getStart() < s.end() && c.getEnd() > s.start()).count();
            above += Math.max(0, n - s.required()) * s.minutes();
            overUpper += Math.max(0, n - s.upper()) * s.minutes();
            room += (s.upper() - s.required()) * s.minutes();
        }
        // the excess of each segment shared out over the duties in it, by kind of shift: the base shifts (an id
        // without a digit) and their variants
        Map<String, Double> byKind = new TreeMap<>();
        for (DemandSegment s : roster.getSegments()) {
            List<DutyCell> in = roster.getCells().stream().filter(c -> c.isWork() && c.getAreaId().equals(s.areaId())
                    && c.getStart() < s.end() && c.getEnd() > s.start()).toList();
            if (in.size() > s.required()) {
                double each = (double) (in.size() - s.required()) * s.minutes() / in.size() / 60;
                for (DutyCell c : in) {
                    byKind.merge(c.getShift().getId().matches(".*\\d.*") ? "variant" : "base", each, Double::sum);
                }
            }
        }
        Map<String, Double> dutyHours = new TreeMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth() && c.isWork()) {
                dutyHours.merge(c.getShift().getId().matches(".*\\d.*") ? "variant" : "base",
                        c.getDurationMinutes() / 60.0, Double::sum);
            }
        }
        long duties = roster.getCells().stream().filter(c -> c.isInMonth() && c.isWork()).count();
        long shortDuties = roster.getCells().stream().filter(c -> c.isInMonth() && c.isWork()
                && c.getDurationMinutes() < 600).count();
        int[] lengths = new int[4];
        java.util.Set<String> distinct = new java.util.HashSet<>();
        long rare = 0;
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth() && c.isWork()) {
                int m = c.getDurationMinutes();
                lengths[m < 480 ? 0 : m < 600 ? 1 : m < 720 ? 2 : 3]++;
                distinct.add(c.getShift().getId());
                rare += c.getShift().getRarity() > 0 ? 1 : 0;
            }
        }
        String byArea = String.format(java.util.Locale.ROOT, "duties %d, under 10 h %d, distinct shifts %d, "
                + "by length <8 %d, 8-10 %d, 10-12 %d, 12+ %d, on rare shifts %d, between minimum and maximum %.0f h; ",
                duties, shortDuties, distinct.size(), lengths[0], lengths[1], lengths[2], lengths[3], rare,
                (above - overUpper) / 60.0)
                + String.format(java.util.Locale.ROOT, "excess hours base %.0f of %.0f duty hours, variants %.0f of %.0f",
                byKind.getOrDefault("base", 0.0), dutyHours.getOrDefault("base", 0.0),
                byKind.getOrDefault("variant", 0.0), dutyHours.getOrDefault("variant", 0.0));
        // per person against the duty history: duties on a shift the person did not work (and of these the ones on a
        // shift that is not rare), duties in a length class the person never worked; of the duties of the people with
        // a telling history
        Map<String, app.dispofold.model.DutyHistory> histories = new HashMap<>();
        solved.dataset().people().forEach(p -> {
            if (p.dutyHistory() != null && p.dutyHistory().telling()) {
                histories.put(p.id(), p.dutyHistory());
            }
        });
        long withHistory = 0, newShift = 0, newShiftUsual = 0, newLength = 0;
        for (DutyCell c : roster.getCells()) {
            app.dispofold.model.DutyHistory h = histories.get(c.getStaff().getId());
            if (c.isInMonth() && c.isWork() && h != null) {
                withHistory++;
                if (h.shiftsOrEmpty().getOrDefault(c.getShift().getId(), 0) == 0) {
                    newShift++;
                    newShiftUsual += c.getShift().getRarity() == 0 ? 1 : 0;
                }
                newLength += h.lengthClasses().contains(app.dispofold.model.DutyHistory.lengthClass(
                        c.getDurationMinutes())) ? 0 : 1;
            }
        }
        String personal = String.format(java.util.Locale.ROOT, "; per person: new shift %.0f %%, new and not rare "
                + "%.0f %%, new length class %.0f %% of %d duties, people with a new length class %d",
                100.0 * newShift / Math.max(1, withHistory), 100.0 * newShiftUsual / Math.max(1, withHistory),
                100.0 * newLength / Math.max(1, withHistory), withHistory, roster.getCells().stream()
                        .filter(c -> c.isInMonth() && c.isWork() && histories.containsKey(c.getStaff().getId())
                                && !histories.get(c.getStaff().getId()).lengthClasses().contains(
                                        app.dispofold.model.DutyHistory.lengthClass(c.getDurationMinutes())))
                        .map(c -> c.getStaff().getId()).distinct().count());
        Map<Staff, Long> counted = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth()) {
                counted.merge(c.getStaff(), (long) c.getCountedMinutes(), Long::sum);
                if (c.isWork()) {
                    planned += c.getDurationMinutes();
                }
            }
        }
        int below = 0;
        int belowScaled = 0;
        int scaledBelow = 0;
        int below16 = 0;
        int below24 = 0;
        long largest = 0;
        int over = 0;
        int overScaled = 0;
        long realTargets = 0;
        long counts = 0;
        for (Staff s : roster.getStaff()) {
            targets += s.getScaledTargetMinutes();
            realTargets += s.getTargetMinutes();
            counts += counted.getOrDefault(s, 0L);
            below += counted.getOrDefault(s, 0L) < s.getTargetMinutes() - 8 * 60 ? 1 : 0;
            belowScaled += counted.getOrDefault(s, 0L) < s.getScaledTargetMinutes() - 8 * 60 ? 1 : 0;
            scaledBelow += s.getScaledTargetMinutes() < s.getTargetMinutes() - 8 * 60 ? 1 : 0;
            long shortfall = s.getTargetMinutes() - counted.getOrDefault(s, 0L);
            below16 += shortfall > 16 * 60 ? 1 : 0;
            below24 += shortfall > 24 * 60 ? 1 : 0;
            largest = Math.max(largest, shortfall);
            over += counted.getOrDefault(s, 0L) > s.getTargetMinutes() + 8 * 60 ? 1 : 0;
            overScaled += counted.getOrDefault(s, 0L) > s.getScaledTargetMinutes() + 8 * 60 ? 1 : 0;
        }
        return String.format(java.util.Locale.ROOT,
                "planned over minimum %+.1f %%, above minimum inside demand %+.1f %%, scaled targets %.0f h"
                        + " (minimum demand %.0f h), people more than 8 h below target %d (below the scaled target %d,"
                        + " with a scaled target more than 8 h below the target %d, targets less counted hours %.1f h"
                        + " per person; more than 16 h below %d, more than 24 h %d, at most %.1f h), people more"
                        + " than 8 h above target %d (above the scaled target %d), planned %.0f h, above maximum"
                        + " %.0f h, maximum over minimum %.0f h",
                100.0 * (planned - required) / required, 100.0 * above / required, targets / 60.0, required / 60.0,
                below, belowScaled, scaledBelow, (realTargets - counts) / 60.0 / Math.max(1, roster.getStaff().size()),
                below16, below24, largest / 60.0, over, overScaled, planned / 60.0,
                overUpper / 60.0, room / 60.0) + " " + byArea + personal;
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT,
                "single duties %d, single free days %d, mean block %.2f, switches %d, people switching %d,"
                        + " single nights %d", singleDuties, singleFreeDays, meanBlock, switches, peopleSwitching,
                singleNights);
    }
}
