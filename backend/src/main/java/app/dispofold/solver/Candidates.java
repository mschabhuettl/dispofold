package app.dispofold.solver;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.dispofold.model.Candidate;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;

/**
 * People who could take an uncovered duty: everybody of the area for whom an overlapping shift of the area is
 * allowed that day (in the cell's value range, or only on request, which the solver never assigns), whose day is
 * free (no duty, no absence, employed, not fixed by planners) and for whom the duty adds no hard violation. People
 * for whom the shift is not on request come first, then those to be asked on request; each fewest counted hours
 * against the target first.
 */
final class Candidates {

    private Candidates() {
    }

    static List<Candidate> find(Roster roster, String areaId, LocalDateTime from, LocalDateTime to,
            ScoreExplainer scorer) {
        TimeLine timeLine = roster.getTimeLine();
        long start = timeLine.at(from.toLocalDate(), from.getHour() * 60 + from.getMinute());
        long end = timeLine.at(to.toLocalDate(), to.getHour() * 60 + to.getMinute());
        Map<Staff, List<DutyCell>> cellsByStaff = new LinkedHashMap<>();
        for (DutyCell c : roster.getCells()) {
            cellsByStaff.computeIfAbsent(c.getStaff(), s -> new ArrayList<>()).add(c);
        }
        List<Candidate> result = new ArrayList<>();
        for (Staff staff : roster.getStaff()) {
            if (!staff.getAreaIds().contains(areaId)) {
                continue;
            }
            List<DutyCell> own = cellsByStaff.getOrDefault(staff, List.of());
            // Hard rules only depend on the person's own cells, so the check scores a roster of this person alone.
            Roster single = null;
            long hardBefore = 0;
            for (DutyCell c : own) {
                if (!c.isInMonth() || c.isPinned() || c.getShift() != null || c.getAbsenceCode() != null
                        || c.isOutsideEmployment() || c.isInsideAbsence()) {
                    continue;
                }
                List<ShiftOption> requested = roster.getShiftOptions().stream()
                        .filter(o -> !o.isCompRest() && areaId.equals(o.getAreaId())
                                && c.getOnRequest().contains(o.getId()))
                        .toList();
                List<ShiftOption> allowed = new ArrayList<>(c.getOptions().stream()
                        .filter(o -> !o.isCompRest() && areaId.equals(o.getAreaId())).toList());
                // a volunteer's value range is empty (never planned automatically): every shift of the area that is
                // not forbidden for the person on this day can be set by hand
                List<ShiftOption> byHand = !staff.isVolunteer() || !staff.getAreaIds().contains(areaId) ? List.of()
                        : roster.getShiftOptions().stream().filter(o -> !o.isCompRest() && areaId.equals(o.getAreaId())
                                && !c.getNever().contains(o.getId()) && !requested.contains(o)).toList();
                if (requested.isEmpty() && allowed.isEmpty() && byHand.isEmpty()) {
                    continue;
                }
                allowed.addAll(requested);
                allowed.addAll(byHand);
                // The shifts on request are not in the cell's value range (the solver must not choose them): add
                // them for the check, with their real times on days with a change of the clock.
                List<ShiftOption> range = c.getOptions();
                List<ShiftOption> widened = new ArrayList<>(range);
                widened.addAll(requested);
                widened.addAll(byHand);
                c.setOptions(widened);
                c.setTimes(timeLine);
                try {
                    for (ShiftOption o : allowed) {
                        if (c.startOf(o) >= end || c.endOf(o) <= start) {
                            continue;
                        }
                        if (single == null) {
                            single = new Roster(roster.getMonth(), timeLine, List.of(staff),
                                    roster.getShiftOptions(), List.of(), roster.getWeeks(), own,
                                    roster.getConstraintWeightOverrides());
                            hardBefore = scorer.score(single).hardScore();
                        }
                        HardMediumSoftScore after;
                        c.setShift(o);
                        try {
                            after = scorer.score(single);
                        } finally {
                            c.setShift(null);
                        }
                        if (after.hardScore() >= hardBefore) {
                            result.add(new Candidate(staff.getId(), c.getDate(), o.getId(), hours(counted(own)),
                                    hours(staff.getTargetMinutes()), requested.contains(o)));
                        }
                    }
                } finally {
                    c.setOptions(range);
                    c.setTimes(timeLine);
                }
            }
        }
        result.sort(Comparator.comparing(Candidate::onRequest)
                .thenComparingDouble((Candidate k) -> k.plannedHours() - k.targetHours())
                .thenComparing(Candidate::personId).thenComparing(Candidate::shiftId));
        return result;
    }

    private static long counted(List<DutyCell> cells) {
        return cells.stream().filter(DutyCell::isInMonth).mapToLong(DutyCell::getCountedMinutes).sum();
    }

    private static double hours(long minutes) {
        return Math.round(minutes / 6.0) / 10.0;
    }
}
