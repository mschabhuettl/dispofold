package app.dispofold.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Per-person key figures of a plan. History counters are the sums over {@link Rules#historyMonths()} earlier
 * months.
 *
 * @param targetHours monthly target from contract hours and calendar, before the account correction
 * @param creditedHours hours credited by absences and compensatory rest
 * @param plannedHours duty hours in the plan
 * @param accountAfter hours account after this month (account + planned + credited - target)
 * @param compRestBalanceAfter open compensatory rest days after this month
 * @param availableDays days of the month the person is employed and not absent
 * @param chargedHours hours of absences that are booked against the hours account (time off in lieu)
 * @param averageWeekHours average weekly duty hours over the averaging period (history months plus this month)
 * @param averageComplete the history covers the whole averaging period, so the average is checked as a hard rule
 * @param averageLimitHours the person's own limit of the average: weekly hours plus the tolerance, at most the
 *        rules' maximum (see {@link Rules#averageTolerancePercent()})
 * @param goalHours the goal of the month: target corrected by a share of the hours account (the hard cap is based
 *        on it)
 * @param scaledGoalHours the goal scaled to the work the demand needs, which the soft target rule aims at; equal to
 *        {@code goalHours} when the demand needs all the work
 * @param plannedMix the plan's shares of the person's duties per category and area, to compare with the stored
 *        mix; null without duties
 * @param nightPool the person is in the night comparison ({@code fairNights}); null for viewers
 * @param nightReason why not: {@code MIX} (the usual category mix decides the nights, night distribution HABIT),
 *        {@code NEVER} (no night shift in the person's areas, restrictions or family rules exclude all nights), null
 *        when in the comparison, without available days or for viewers
 * @param nightLoad the person's night load as the rule compares it: nights of this and the history months per 30
 *        available days of a 40 h person; null when not compared and for viewers
 * @param nightMean the mean night load of everybody in the comparison; null for viewers
 * @param weekendLoad the person's weekend load as {@code fairWeekends} compares it (weekends of this and the history
 *        months per 30 available days of a 40 h person); null when not compared and for viewers
 * @param holidayLoad the same for holiday duties ({@code fairHolidays})
 * @param unpopularLoad the same for unpopular duties ({@code fairUnpopular})
 * @param periodBalance with the balancing by the end of the period: the account at the end of the previous
 *        half-year (settled outside the plan, or carried when a minus balance carries); null when unknown, with the
 *        fixed share and for viewers
 * @param accountRest with the balancing by the end of the period: hours of the correction the goal could not take
 *        within {@code accountCap} (positive: hours missing, negative: plus hours left); null when everything fits
 *        and for viewers
 * @param accountCap the most the goal may be (target plus {@code maxOverTargetPercent}); null with {@code accountRest}
 * @param creditFallbackDays days of absences whose type credits the replaced duty while the data does not say which
 *        duty that was: credited with weekly hours / 5 on workdays instead; null when there are none and for viewers
 * @param freeDayHoursEarned hours of duties on 24 and 31 December (each calendar day 00:00 to 24:00) that are owed
 *        as paid days off ({@link Rules#christmasEveNewYearsEveFrom()}); null when the setting is off for the month
 *        and for viewers
 * @param freeDaysOpenAfter open days off for 24 and 31 December after the month, oldest first; null where the month
 *        has none of them (the setting off, none open before, no absence that takes one) and for viewers
 * @param freeDaysWithoutHours days of an absence whose type credits an open day off ({@link
 *        AbsenceCredit#FREE_DAY_HOURS}) while none was open: credited with nothing; null when there are none
 * @param freeDaysEarnedInMonth such days on or after a day off earned in the same month (24 or 31 December): that one
 *        can be taken from the next month on, the day is credited with nothing; null when there are none
 * @param absenceHours the part of {@code creditedHours} credited by the absences entered for the month (without
 *        planned compensatory rest); a month closing keeps it in the history; null for viewers
 * @param expectedAbsenceHours absence hours to expect in the month beyond those entered, from the history months
 *        (only shown, the planning does not use it); null without history months that have absence hours and for
 *        viewers
 */
public record PersonStats(String personId, double targetHours, double creditedHours, double plannedHours,
        double accountBefore, double accountAfter, int duties, int nights, int weekendsWorked, int weekendsOff,
        int holidays, int unpopular, int wishes, int wishesMet, int compRestPlanned, int compRestEarned,
        int compRestBalanceAfter, int singleDays, int historyNights, int historyWeekends, int historyHolidays,
        int historyUnpopular, int historyWishes, int historyWishesMet, int availableDays, double chargedHours,
        double averageWeekHours, boolean averageComplete, double averageLimitHours, double goalHours, double scaledGoalHours,
        ShiftMix plannedMix, Boolean nightPool, String nightReason, Double nightLoad, Double nightMean,
        Double weekendLoad, Double holidayLoad, Double unpopularLoad,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double periodBalance,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double accountRest,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double accountCap,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer creditFallbackDays,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double freeDayHoursEarned,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<FreeDayHours> freeDaysOpenAfter,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer freeDaysWithoutHours,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer freeDaysEarnedInMonth,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double absenceHours,
        @JsonInclude(JsonInclude.Include.NON_NULL) Double expectedAbsenceHours) {
}
