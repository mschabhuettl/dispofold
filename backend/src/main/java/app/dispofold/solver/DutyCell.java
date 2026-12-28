package app.dispofold.solver;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.dispofold.model.Wish;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.entity.PlanningPin;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;

/**
 * One person on one day. The planning variable is the shift (null: no duty). Cells before the month hold the
 * previous duties and are pinned; they only matter for rest, weekly and block rules.
 */
@PlanningEntity
public class DutyCell {

    public static final int DAY_MINUTES = 24 * 60;

    @PlanningId
    private String id;
    private Staff staff;
    private LocalDate date;
    private boolean inMonth;
    private boolean monthEnd;
    private boolean holiday;
    /** Monday to Friday and not a public holiday: absences credit the target only on these days. */
    private boolean workday;
    /** Epoch day of the Saturday if this is a Saturday or Sunday of a weekend that lies in the month, else -1. */
    private long weekend;
    private String absenceCode;
    private boolean outsideEmployment;
    private boolean insideAbsence;
    /** The next day is protected as a whole calendar day: an absence of such a type, or after the exit. */
    private boolean nextDayProtected;
    /** Compensatory rest planned on this day protects it as a whole calendar day. */
    private boolean compRestProtects;
    private String missingShiftId;
    private boolean absenceCredits;
    /** The credit of the absence when it is the replaced duty's (any day); null: weekly hours / 5 on workdays. */
    private Integer absenceMinutes;
    /** The type credits the planned duty, but the data does not say which: weekly hours / 5 instead. */
    private boolean creditFallback;
    private Set<String> onRequest;
    /** The part of onRequest that is only there because the shift is almost never worked (not a restriction). */
    private Set<String> rareByHand;
    private Set<String> never;
    private List<Wish> wishes;
    /** Family rule for this weekday: latest end and earliest start as minutes after this day's 00:00, or -1. */
    private int familyLatestEnd;
    private int familyEarliestStart;
    private boolean familyNoNights;
    private List<ShiftOption> options;

    /** Real minute of this day's local midnight (see {@link TimeLine}). */
    private long midnight;
    private long nextMidnight;
    /** Real start and end per shift on days with a change of the clock, else null. */
    private Map<ShiftOption, long[]> irregular;

    @PlanningPin
    private boolean pinned;
    /** Fixed by planners (period or roster); absence days are pinned without this flag. */
    private boolean plannerPinned;

    @PlanningVariable(allowsUnassigned = true, valueRangeProviderRefs = "options")
    private ShiftOption shift;

    public DutyCell() {
    }

    public DutyCell(Staff staff, LocalDate date, boolean inMonth, List<ShiftOption> options) {
        this.id = staff.getId() + "/" + date;
        this.staff = staff;
        this.date = date;
        this.inMonth = inMonth;
        this.options = options;
        this.weekend = -1;
        this.onRequest = Set.of();
        this.rareByHand = Set.of();
        this.never = Set.of();
        this.wishes = List.of();
        this.familyLatestEnd = -1;
        this.familyEarliestStart = -1;
        this.midnight = TimeLine.UTC.midnight(date);
        this.nextMidnight = TimeLine.UTC.midnight(date.plusDays(1));
    }

    /** Places the cell on the time line; call after the options are final. */
    public void setTimes(TimeLine timeLine) {
        midnight = timeLine.midnight(date);
        nextMidnight = timeLine.midnight(date.plusDays(1));
        irregular = null;
        if (!timeLine.regular(date)) {
            irregular = new java.util.IdentityHashMap<>();
            for (ShiftOption o : options) {
                long start = timeLine.at(date, o.getStartMinute());
                // a start in the skipped hour moves behind it: a duty that ended before would end before it starts
                irregular.put(o, new long[] { start,
                        Math.max(start, timeLine.at(date, o.getStartMinute() + o.getDurationMinutes())) });
            }
        }
    }

    /** Real start of the given shift on this day. */
    public long startOf(ShiftOption o) {
        long[] times = irregular == null ? null : irregular.get(o);
        return times != null ? times[0] : midnight + o.getStartMinute();
    }

    /** Real end of the given shift on this day. */
    public long endOf(ShiftOption o) {
        long[] times = irregular == null ? null : irregular.get(o);
        return times != null ? times[1] : midnight + o.getStartMinute() + o.getDurationMinutes();
    }

    @ValueRangeProvider(id = "options")
    public List<ShiftOption> getOptions() {
        return options;
    }

    public void setOptions(List<ShiftOption> options) {
        this.options = options;
    }

    public String getId() {
        return id;
    }

    public Staff getStaff() {
        return staff;
    }

    public LocalDate getDate() {
        return date;
    }

    /**
     * The Sunday of the month whose calendar day (00:00 to 24:00) this duty touches, as epoch day, or -1: a duty on
     * a Sunday of the month, or a duty on the Saturday before that runs past midnight (a night into Sunday morning).
     */
    public long getSundayTouched() {
        if (!isWork()) {
            return -1;
        }
        java.time.DayOfWeek d = date.getDayOfWeek();
        if (d == java.time.DayOfWeek.SUNDAY) {
            return inMonth ? getDay() : -1;
        }
        boolean nextDayInMonth = inMonth ? !monthEnd : date.plusDays(1).getDayOfMonth() == 1;
        if (d == java.time.DayOfWeek.SATURDAY && nextDayInMonth && getEnd() > nextMidnight) {
            return getDay() + 1;
        }
        return -1;
    }

    public long getDay() {
        return date.toEpochDay();
    }

    public int getWeekday() {
        return date.getDayOfWeek().getValue();
    }

    public boolean isInMonth() {
        return inMonth;
    }

    /** The last day of the month: a block ending here may continue next month. */
    public boolean isMonthEnd() {
        return monthEnd;
    }

    public void setMonthEnd(boolean monthEnd) {
        this.monthEnd = monthEnd;
    }

    public boolean isHoliday() {
        return holiday;
    }

    public void setHoliday(boolean holiday) {
        this.holiday = holiday;
    }

    public boolean isWorkday() {
        return workday;
    }

    public void setWorkday(boolean workday) {
        this.workday = workday;
    }

    public boolean isWeekendDay() {
        DayOfWeek d = date.getDayOfWeek();
        return d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY;
    }

    public long getWeekend() {
        return weekend;
    }

    public void setWeekend(long weekend) {
        this.weekend = weekend;
    }

    public String getAbsenceCode() {
        return absenceCode;
    }

    public boolean isAbsenceCredits() {
        return absenceCredits;
    }

    public void setAbsence(String code, boolean credits) {
        this.absenceCode = code;
        this.absenceCredits = credits;
    }

    public Integer getAbsenceMinutes() {
        return absenceMinutes;
    }

    /** Credits the absence with the minutes of the duty it replaced, on any day. */
    public void setAbsenceMinutes(Integer minutes) {
        this.absenceMinutes = minutes;
    }

    public boolean isCreditFallback() {
        return creditFallback;
    }

    public void setCreditFallback(boolean fallback) {
        this.creditFallback = fallback;
    }

    public boolean isNextDayProtected() {
        return nextDayProtected;
    }

    public void setNextDayProtected(boolean nextDayProtected) {
        this.nextDayProtected = nextDayProtected;
    }

    public boolean isCompRestProtects() {
        return compRestProtects;
    }

    public void setCompRestProtects(boolean compRestProtects) {
        this.compRestProtects = compRestProtects;
    }

    /** A duty that reaches into the next day while that day is protected as a whole calendar day. */
    public boolean reachesIntoProtectedDay() {
        return nextDayProtected && reachesIntoNextDay();
    }

    /** Minutes of this duty within the calendar day (00:00 to 24:00), its own or the next; 0 without a duty. */
    public int minutesWithin(LocalDate day) {
        if (!isWork()) {
            return 0;
        }
        if (day.equals(date)) {
            return (int) (Math.min(getEnd(), nextMidnight) - getStart());
        }
        return day.equals(date.plusDays(1)) ? (int) Math.max(0, getEnd() - nextMidnight) : 0;
    }

    /** A duty that ends after the midnight that starts the next day. */
    public boolean reachesIntoNextDay() {
        return isWork() && getEnd() > nextMidnight;
    }

    /** The day is before the entry or after the exit of the person. */
    public boolean isOutsideEmployment() {
        return outsideEmployment;
    }

    public void setOutsideEmployment(boolean outsideEmployment) {
        this.outsideEmployment = outsideEmployment;
    }

    /**
     * A holiday, Saturday or Sunday without an absence between two workdays with an absence that lowers the target:
     * no duty may start on it. It is not an absence and credits nothing.
     */
    public boolean isInsideAbsence() {
        return insideAbsence;
    }

    public void setInsideAbsence(boolean insideAbsence) {
        this.insideAbsence = insideAbsence;
    }

    /** A pinned shift id that is not in the shift catalogue (any more). */
    public String getMissingShiftId() {
        return missingShiftId;
    }

    public void setMissingShiftId(String missingShiftId) {
        this.missingShiftId = missingShiftId;
    }

    public Set<String> getOnRequest() {
        return onRequest;
    }

    public Set<String> getRareByHand() {
        return rareByHand;
    }

    public void setRareByHand(Set<String> rareByHand) {
        this.rareByHand = rareByHand;
    }

    public void setOnRequest(Set<String> onRequest) {
        this.onRequest = onRequest;
    }

    public Set<String> getNever() {
        return never;
    }

    public void setNever(Set<String> never) {
        this.never = never;
    }

    public List<Wish> getWishes() {
        return wishes;
    }

    public void setWishes(List<Wish> wishes) {
        this.wishes = wishes;
    }

    public void setFamily(int latestEnd, int earliestStart, boolean noNights) {
        this.familyLatestEnd = latestEnd;
        this.familyEarliestStart = earliestStart;
        this.familyNoNights = noNights;
    }

    public boolean hasFamilyRule() {
        return familyLatestEnd >= 0 || familyEarliestStart >= 0 || familyNoNights;
    }

    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }

    public boolean isPlannerPinned() {
        return plannerPinned;
    }

    public void setPlannerPinned(boolean plannerPinned) {
        this.plannerPinned = plannerPinned;
    }

    public ShiftOption getShift() {
        return shift;
    }

    public void setShift(ShiftOption shift) {
        this.shift = shift;
    }

    // Derived values used by the constraints.

    /** A real duty (not empty and not compensatory rest). */
    public boolean isWork() {
        return shift != null && !shift.isCompRest();
    }

    /** A duty of category NIGHT. */
    public boolean isNightDuty() {
        return isWork() && shift.getCategory() == app.dispofold.model.ShiftCategory.NIGHT;
    }

    public boolean isCompRest() {
        return shift != null && shift.isCompRest();
    }

    public String getAreaId() {
        return shift == null ? null : shift.getAreaId();
    }

    /** Real duty start in minutes since the epoch (see {@link TimeLine}); only for work cells. */
    public long getStart() {
        return startOf(shift);
    }

    public long getEnd() {
        return endOf(shift);
    }

    /** Real minutes of the duty; one hour more or less in the nights the clock changes. */
    public int getDurationMinutes() {
        return isWork() ? (int) (getEnd() - getStart()) : 0;
    }

    /** Real minutes of the duty outside every demand window of its area. */
    public int getOutsideMinutes() {
        return isWork() ? shift.getOutsideMinutes(date) : 0;
    }

    /** Minutes that count towards the target hours: duties, credited absences and compensatory rest. */
    public int getCountedMinutes() {
        return countedMinutes(shift);
    }

    /** The minutes that would count towards the target hours with the shift {@code o} (or none) in this cell. */
    public int countedMinutes(ShiftOption o) {
        if (o != null && !o.isCompRest()) {
            return (int) (endOf(o) - startOf(o));
        }
        if (o != null) {
            return staff.getCreditMinutes();
        }
        if (absenceCode != null && absenceCredits && absenceMinutes != null) {
            return absenceMinutes;
        }
        return absenceCode != null && absenceCredits && workday ? staff.getCreditMinutes() : 0;
    }

    public long overlap(long from, long to) {
        return Math.max(0, Math.min(getEnd(), to) - Math.max(getStart(), from));
    }

    public int unmetWishes() {
        int unmet = 0;
        for (Wish wish : wishes) {
            if (!isMet(wish)) {
                unmet++;
            }
        }
        return unmet;
    }

    public boolean isMet(Wish wish) {
        return switch (wish.kind()) {
            case OFF -> !isWork();
            case DUTY -> isWork();
            case SHIFT -> isWork() && shift.getId().equals(wish.shiftId());
            case NOT_SHIFT -> !isWork() || !shift.getId().equals(wish.shiftId());
        };
    }

    public boolean violatesFamilyRule() {
        if (!isWork()) {
            return false;
        }
        int start = shift.getStartMinute();
        int end = start + shift.getDurationMinutes();
        return (familyLatestEnd >= 0 && end > familyLatestEnd)
                || (familyEarliestStart >= 0 && start < familyEarliestStart)
                || (familyNoNights && shift.isNight());
    }

    @Override
    public String toString() {
        return id + "=" + shift;
    }
}
