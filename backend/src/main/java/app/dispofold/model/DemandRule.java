package app.dispofold.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Minimum (and optional maximum) number of people working in an area during a time window.
 * Applies on the listed day types ({@code MON..SUN}, {@code HOL} for public holidays) or, when {@code date}
 * is set, only on that date. If {@code to} is not after {@code from} the window ends on the next day.
 * On a public holiday the {@code HOL} rules of an area replace its weekday rules (if the area has any);
 * date rules replace both for the area on that date.
 *
 * @param nextDay the window belongs to the day type or date of its start day but lies on the calendar day after it, for
 *        the hours after midnight of a night that started on the start day; {@code from} is before {@code to} then.
 *        Written only when set, and then the dataset has version {@link Dataset#VERSION_NEXT_DAY}
 */
public record DemandRule(String areaId, List<String> days, LocalDate date, LocalTime from, LocalTime to, int min,
        Integer max, @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean nextDay) {

    /** A rule whose window starts on its own day. */
    public DemandRule(String areaId, List<String> days, LocalDate date, LocalTime from, LocalTime to, int min,
            Integer max) {
        this(areaId, days, date, from, to, min, max, false);
    }

    /** The same rule with another {@link #nextDay}. */
    public DemandRule withNextDay(boolean newNextDay) {
        return new DemandRule(areaId, days, date, from, to, min, max, newNextDay);
    }
}
