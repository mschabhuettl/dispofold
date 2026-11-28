package app.dispofold.model;

import java.time.LocalDate;

/**
 * A person who could take an uncovered duty: the shift is allowed for the person on that day (or only on request),
 * the day is free and setting the duty adds no hard violation.
 *
 * @param plannedHours hours of the month so far that count towards the target (duties and credited days)
 * @param onRequest the shift is only on request for the person that day (the person has to be asked)
 */
public record Candidate(String personId, LocalDate date, String shiftId, double plannedHours, double targetHours,
        boolean onRequest) {

    /** A person to be asked on request. */
    public Candidate(String personId, LocalDate date, String shiftId, double plannedHours, double targetHours) {
        this(personId, date, shiftId, plannedHours, targetHours, true);
    }
}
