package app.dispofold.solver;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.dispofold.model.Area;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.DutyHistory;
import app.dispofold.model.Person;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftType;
import app.dispofold.planning.PlanningInput;

/**
 * A synthetic month (invented) with people bound to one area whose targets the area's minimum cannot give: one more
 * area with a maximum two above its minimum in every window, shifts of mostly 10 hours and {@link #PEOPLE} part-time
 * people who may work only there, without absences, wishes or fixed duties. Their weekly hours are set so that their
 * scaled targets add up to {@link #RATIO} times the minimum demand of the area: the targets of the whole month shrink
 * by one share (RosterBuilder#scaleTargets), which the demand of the other areas sets, so these people reach their
 * target only with staffing between the minimum and the maximum, about one duty of 10 hours each.
 */
final class BoundArea {

    static final String AREA = "BA";
    static final int PEOPLE = 12;
    static final double RATIO = 1.2;

    /** Weekly hours of the people before they are scaled to the ratio, in turn. */
    private static final double[] HOURS = { 16, 18, 20, 22, 24, 20 };

    private BoundArea() {
    }

    /** The input with the area, its shifts and demand and the people bound to it. */
    static PlanningInput add(PlanningInput input) {
        // more weekly hours give larger scaled targets: the factor that gives the ratio, by bisection
        double low = 0.25;
        double high = 2;
        for (int i = 0; i < 12; i++) {
            double mid = (low + high) / 2;
            if (ratio(new RosterBuilder(with(input, mid)).build()) < RATIO) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return with(input, (low + high) / 2);
    }

    private static PlanningInput with(PlanningInput input, double factor) {
        Dataset d = input.dataset();
        List<Area> areas = new ArrayList<>(d.areas());
        areas.add(new Area(AREA, "Bereich mit Spielraum", "#64748B"));
        List<ShiftType> shifts = new ArrayList<>(d.shifts());
        shifts.add(shift("BA-F", "B1", "06:00", "16:00", ShiftCategory.EARLY));
        shifts.add(shift("BA-M", "B2", "08:00", "18:00", ShiftCategory.DAY));
        shifts.add(shift("BA-S", "B3", "10:00", "20:00", ShiftCategory.LATE));
        shifts.add(shift("BA-K", "B4", "10:00", "16:00", ShiftCategory.DAY));
        List<String> days = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");
        List<DemandRule> demand = new ArrayList<>(d.demand());
        // an early and a late duty of 10 hours cover the minimum exactly
        demand.add(new DemandRule(AREA, days, null, LocalTime.parse("06:00"), LocalTime.parse("10:00"), 1, 3));
        demand.add(new DemandRule(AREA, days, null, LocalTime.parse("10:00"), LocalTime.parse("16:00"), 2, 4));
        demand.add(new DemandRule(AREA, days, null, LocalTime.parse("16:00"), LocalTime.parse("20:00"), 1, 3));
        List<Person> people = new ArrayList<>(d.people());
        for (int i = 1; i <= PEOPLE; i++) {
            String n = String.format(Locale.ROOT, "%02d", i);
            double weekly = Math.round(HOURS[i % HOURS.length] * factor * 4) / 4.0;
            people.add(new Person("PB" + n, "Person", "Bereich " + n, "B" + n, weekly, List.of(AREA), 0, 0, List.of(),
                    "B" + n, null, null, null).withDutyHistory(new DutyHistory(
                            // the short shift often enough (12 of 44 duties, above the share of a usual length) that
                            // its length is usual, as every shift of the area
                            Map.of("BA-F", 12, "BA-S", 12, "BA-M", 8, "BA-K", 12), Map.of("10", 32, "6", 12))));
        }
        return new PlanningInput(new Dataset(d.format(), d.version(), d.source(), areas, shifts, demand, d.holidays(),
                d.absenceTypes(), people, d.restrictions(), d.history(), d.periods()), input.period(), input.rules(),
                input.assignments());
    }

    private static ShiftType shift(String id, String code, String start, String end, ShiftCategory category) {
        return new ShiftType(id, AREA, code, "Spielraum " + start, LocalTime.parse(start), LocalTime.parse(end),
                category, "#E2E8F0", false);
    }

    static boolean bound(Staff s) {
        return s.getAreaIds().equals(java.util.Set.of(AREA));
    }

    /** The scaled targets of the bound people over the minimum demand of their area. */
    static double ratio(Roster roster) {
        long targets = roster.getStaff().stream().filter(BoundArea::bound).mapToLong(Staff::getScaledTargetMinutes)
                .sum();
        return (double) targets / minimum(roster);
    }

    /** The minimum demand of the area in person minutes. */
    static long minimum(Roster roster) {
        return roster.getSegments().stream().filter(s -> s.areaId().equals(AREA))
                .mapToLong(s -> s.required() * s.minutes()).sum();
    }

    /** The bound people more than the tolerance under their scaled target. */
    static long belowTolerance(Roster roster) {
        Map<Staff, Long> counted = counted(roster);
        return roster.getStaff().stream().filter(BoundArea::bound).filter(s -> counted.getOrDefault(s, 0L)
                < s.getScaledTargetMinutes() - s.getTargetToleranceMinutes()).count();
    }

    private static Map<Staff, Long> counted(Roster roster) {
        Map<Staff, Long> counted = new java.util.HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth()) {
                counted.merge(c.getStaff(), (long) c.getCountedMinutes(), Long::sum);
            }
        }
        return counted;
    }

    /**
     * The bound people of a solved input (exact roster): how many end more than the tolerance under their scaled
     * target, each one's counted hours less the scaled target in order, and the area's duty hours over its minimum.
     */
    static String report(PlanningInput solved) {
        Roster roster = new RosterBuilder(solved, true).build();
        Map<Staff, Long> counted = counted(roster);
        List<Double> deviations = roster.getStaff().stream().filter(BoundArea::bound)
                .map(s -> (counted.getOrDefault(s, 0L) - s.getScaledTargetMinutes()) / 60.0).sorted().toList();
        long planned = roster.getCells().stream().filter(c -> c.isInMonth() && c.isWork()
                && AREA.equals(c.getAreaId())).mapToLong(DutyCell::getDurationMinutes).sum();
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "bound people more than the tolerance under"
                + " the scaled target %d of %d, scaled targets over the area minimum %.2f, area duty hours %.0f"
                + " (minimum %.0f), hours against the scaled target:", belowTolerance(roster), deviations.size(),
                ratio(roster), planned / 60.0, minimum(roster) / 60.0));
        deviations.forEach(x -> b.append(String.format(Locale.ROOT, " %+.1f", x)));
        return b.toString();
    }
}
