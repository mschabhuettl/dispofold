package app.dispofold.solver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** "Nur Lücken füllen": a gap-filling solve keeps no duty beyond what closes gaps. */
final class GapFill {

    private GapFill() {
    }

    /**
     * Removes the new duties that close no gap: in order of day and person id, the duty of every cell that is not
     * pinned (in a gap-filling roster only the cells that were free) whose removal leaves each demand segment it
     * covers at least at its required staffing. Removing a duty never adds a hard violation.
     */
    static void trim(Roster roster) {
        Map<DemandSegment, Integer> planned = new IdentityHashMap<>();
        for (DemandSegment s : roster.getSegments()) {
            planned.put(s, 0);
        }
        for (DutyCell c : roster.getCells()) {
            if (c.isWork()) {
                for (DemandSegment s : covered(roster, c)) {
                    planned.merge(s, 1, Integer::sum);
                }
            }
        }
        List<DutyCell> added = new ArrayList<>(roster.getCells().stream()
                .filter(c -> c.isInMonth() && !c.isPinned() && c.isWork()).toList());
        added.sort(Comparator.comparing(DutyCell::getDate).thenComparing(c -> c.getStaff().getId()));
        for (DutyCell c : added) {
            List<DemandSegment> segments = covered(roster, c);
            if (segments.stream().noneMatch(s -> planned.get(s) <= s.required())) {
                segments.forEach(s -> planned.merge(s, -1, Integer::sum));
                c.setShift(null);
            }
        }
    }

    /** The demand segments of the duty's area that the duty covers (a segment is covered as a whole or not). */
    private static List<DemandSegment> covered(Roster roster, DutyCell c) {
        List<DemandSegment> result = new ArrayList<>();
        for (DemandSegment s : roster.getSegments()) {
            if (s.areaId().equals(c.getAreaId()) && c.getStart() < s.end() && c.getEnd() > s.start()) {
                result.add(s);
            }
        }
        return result;
    }
}
