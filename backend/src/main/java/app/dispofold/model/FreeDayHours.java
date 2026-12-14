package app.dispofold.model;

import java.time.LocalDate;

/**
 * An open paid day off for duty on 24 or 31 December (collective agreement, free days): owed in the hours of the duty
 * within that calendar day.
 *
 * @param date the day the duty was on
 * @param hours the hours of the duty within that day
 */
public record FreeDayHours(LocalDate date, double hours) {
}
