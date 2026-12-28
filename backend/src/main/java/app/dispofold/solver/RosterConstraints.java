package app.dispofold.solver;

import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.count;
import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.countDistinct;
import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.countBi;
import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.loadBalance;
import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.sum;
import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.toConnectedRanges;
import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.toConsecutiveSequences;
import static ai.timefold.solver.core.api.score.stream.ConstraintCollectors.toList;
import static ai.timefold.solver.core.api.score.stream.Joiners.equal;
import static ai.timefold.solver.core.api.score.stream.Joiners.filtering;
import static ai.timefold.solver.core.api.score.stream.Joiners.lessThan;
import static ai.timefold.solver.core.api.score.stream.Joiners.overlapping;

import java.time.LocalDate;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.common.ConnectedRange;
import ai.timefold.solver.core.api.score.stream.common.ConnectedRangeChain;
import ai.timefold.solver.core.api.score.stream.common.Sequence;
import ai.timefold.solver.core.api.score.stream.common.SequenceChain;
import ai.timefold.solver.core.api.score.stream.bi.BiConstraintStream;
import ai.timefold.solver.core.api.score.stream.uni.UniConstraintStream;

/**
 * All planning rules. Weights come from {@link Roster#getConstraintWeightOverrides()}; the score levels are
 * hard (law and qualification), medium (uncovered demand in person minutes) and soft (preferences).
 */
public class RosterConstraints implements ConstraintProvider {

    private static final HardMediumSoftScore HARD = HardMediumSoftScore.ONE_HARD;
    private static final HardMediumSoftScore MEDIUM = HardMediumSoftScore.ONE_MEDIUM;
    private static final HardMediumSoftScore SOFT = HardMediumSoftScore.ONE_SOFT;

    @Override
    public Constraint[] defineConstraints(ConstraintFactory f) {
        return new Constraint[] {
                dailyRest(f), weeklyRest(f), maxDutyLength(f), maxWeekHours(f), maxMonthHours(f), freeSundays(f), averageWeekHours(f),
                qualification(f), absence(f), freeInsideAbsence(f), employment(f), neverRestriction(f), compRestBalance(f), missingShift(f),
                dutyIntoProtectedDay(f),
                demand(f), overstaffing(f), uselessDuty(f),
                targetHours(f), overMinimum(f), fairNights(f), fairWeekends(f), fairHolidays(f), fairUnpopular(f), wishes(f),
                blockLength(f), isolatedDayOff(f), forwardRotation(f), dayNightSwitch(f), dayNightSwitches(f),
                nightBlock(f), splitWeekend(f), compRestUse(f),
                shiftVariety(f), areaVariety(f), shiftMix(f), usualShifts(f), personShifts(f), personLengths(f),
                areaPriority(f), areaPriorityFirst(f), family(f), onRequest(f)
        };
    }

    private static UniConstraintStream<DutyCell> work(ConstraintFactory f) {
        return f.forEach(DutyCell.class).filter(DutyCell::isWork);
    }

    private static UniConstraintStream<DutyCell> monthWork(ConstraintFactory f) {
        return f.forEach(DutyCell.class).filter(c -> c.isInMonth() && c.isWork());
    }

    // Hard

    Constraint dailyRest(ConstraintFactory f) {
        return work(f)
                .join(work(f), equal(DutyCell::getStaff), lessThan(DutyCell::getDay),
                        // b starts before a's rest is over (also inside a, e.g. after a long night).
                        overlapping(DutyCell::getStart, a -> a.getEnd() + a.getStaff().getLimits().dailyRest(),
                                DutyCell::getStart, b -> b.getStart() + 1))
                .filter((a, b) -> a.isInMonth() || b.isInMonth())
                .penalize(HARD, (a, b) -> a.getEnd() + a.getStaff().getLimits().dailyRest() - b.getStart())
                .justifyWith((a, b, s) -> hit(b, "restMinutes", Math.max(0, b.getStart() - a.getEnd()), "previousShiftId",
                        a.getShift().getId(), "previousDate", a.getDate().toString()))
                .asConstraint(ConstraintCatalog.DAILY_REST);
    }

    Constraint weeklyRest(ConstraintFactory f) {
        return work(f)
                .join(Week.class, overlapping(DutyCell::getStart, DutyCell::getEnd, Week::start, Week::end))
                .groupBy((c, w) -> c.getStaff(), (c, w) -> w,
                        toConnectedRanges((c, w) -> c, DutyCell::getStart, DutyCell::getEnd))
                .filter((s, w, chain) -> longestRest(w, chain) < s.getLimits().weeklyRest())
                .penalize(HARD, (s, w, chain) -> s.getLimits().weeklyRest() - longestRest(w, chain))
                .justifyWith((s, w, chain, score) -> Hit.of(s.getId(), weekStart(w), "restMinutes",
                        longestRest(w, chain), "weekStart", weekStart(w).toString()))
                .asConstraint(ConstraintCatalog.WEEKLY_REST);
    }

    /** Longest stretch without duty inside the week; duties reaching outside the week are cut at its edges. */
    static long longestRest(Week week, ConnectedRangeChain<DutyCell, Long, Long> chain) {
        long free = week.start();
        long longest = 0;
        for (ConnectedRange<DutyCell, Long, Long> range : chain.getConnectedRanges()) {
            longest = Math.max(longest, range.getStart() - free);
            free = Math.max(free, range.getEnd());
        }
        return Math.max(longest, week.end() - free);
    }

    /**
     * The nominal length of the shift counts, not the real minutes: a regular 12 h night shift lasts 13 real hours
     * in the night the clock goes back, which is not a violation.
     */
    Constraint maxDutyLength(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getShift().getDurationMinutes() > c.getStaff().getLimits().maxDuty())
                .penalize(HARD, c -> c.getShift().getDurationMinutes() - c.getStaff().getLimits().maxDuty())
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId(), "minutes",
                        c.getShift().getDurationMinutes()))
                .asConstraint(ConstraintCatalog.MAX_DUTY);
    }

    Constraint maxWeekHours(ConstraintFactory f) {
        return work(f)
                .join(Week.class, overlapping(DutyCell::getStart, DutyCell::getEnd, Week::start, Week::end))
                .groupBy((c, w) -> c.getStaff(), (c, w) -> w, sum((c, w) -> c.overlap(w.start(), w.end())))
                .filter((s, w, minutes) -> minutes > s.getLimits().maxWeek())
                .penalize(HARD, (s, w, minutes) -> minutes - s.getLimits().maxWeek())
                .justifyWith((s, w, minutes, score) -> Hit.of(s.getId(), weekStart(w), "minutes", minutes,
                        "weekStart", weekStart(w).toString()))
                .asConstraint(ConstraintCatalog.MAX_WEEK);
    }

    /**
     * Each person keeps at least the required number of Sundays of the month free (a default value, adjustable):
     * no duty touches the Sunday from 00:00 to 24:00. Sundays with an absence or outside the employment have no
     * duty, so they count as free. Penalty: Sundays worked above the allowed number.
     */
    Constraint freeSundays(ConstraintFactory f) {
        return work(f)
                .filter(c -> c.getSundayTouched() >= 0)
                .groupBy(DutyCell::getStaff, countDistinct(DutyCell::getSundayTouched))
                .filter((s, n) -> n > s.getLimits().maxSundaysWorked())
                .penalize(HARD, (s, n) -> n - s.getLimits().maxSundaysWorked())
                .justifyWith((s, n, score) -> Hit.of(s.getId(), null, "sundays", n, "maxSundays",
                        s.getLimits().maxSundaysWorked()))
                .asConstraint(ConstraintCatalog.FREE_SUNDAYS);
    }

    /**
     * Counted minutes of the month (duties, credited absences, compensatory rest) above the target plus the
     * tolerance. Without it, demand (medium) would always win over the target hours (soft) and fill part-timers up
     * to the legal weekly limit.
     */
    Constraint maxMonthHours(ConstraintFactory f) {
        return f.forEachIncludingUnassigned(DutyCell.class)
                .filter(DutyCell::isInMonth)
                .groupBy(DutyCell::getStaff, sum(DutyCell::getCountedMinutes))
                .filter((s, minutes) -> minutes > s.getLimits().maxMonth())
                .penalize(HARD, (s, minutes) -> minutes - s.getLimits().maxMonth())
                .justifyWith((s, minutes, score) -> Hit.of(s.getId(), null, "minutes", minutes,
                        "maxMinutes", s.getLimits().maxMonth(), "targetMinutes", s.getTargetMinutes()))
                .asConstraint(ConstraintCatalog.MAX_MONTH);
    }

    /**
     * Average weekly hours over the averaging period (history months plus this month), where the history covers the
     * whole period. Penalty: minutes above the allowed total.
     */
    Constraint averageWeekHours(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getStaff().getAverage().complete())
                .groupBy(DutyCell::getStaff, sum(DutyCell::getDurationMinutes))
                // a person without duties this month counts with 0 minutes: the history alone can be above the limit
                .concat(f.forEach(Staff.class).filter(s -> s.getAverage().complete()))
                .groupBy((s, minutes) -> s, sum((s, minutes) -> minutes == null ? 0 : minutes))
                .filter((s, minutes) -> averageExcess(s, minutes) > 0)
                .penalize(HARD, RosterConstraints::averageExcess)
                .justifyWith((s, minutes, score) -> Hit.of(s.getId(), null, "minutes",
                        s.getAverage().minutes() + minutes, "weeks", s.getAverage().weeks(),
                        "maxWeekMinutes", s.getAverage().maxWeekMinutes()))
                .asConstraint(ConstraintCatalog.AVERAGE_WEEK);
    }

    static long averageExcess(Staff s, long monthMinutes) {
        Staff.Average a = s.getAverage();
        return a.minutes() + monthMinutes - Math.round(a.maxWeekMinutes() * a.weeks());
    }

    Constraint employment(ConstraintFactory f) {
        return f.forEach(DutyCell.class)
                .filter(c -> c.isInMonth() && c.isOutsideEmployment())
                .penalize(HARD)
                .justifyWith((c, s) -> hit(c))
                .asConstraint(ConstraintCatalog.EMPLOYMENT);
    }

    Constraint missingShift(ConstraintFactory f) {
        return f.forEachIncludingUnassigned(DutyCell.class)
                .filter(c -> c.isInMonth() && c.getMissingShiftId() != null)
                .penalize(HARD)
                .justifyWith((c, s) -> hit(c, "shiftId", c.getMissingShiftId()))
                .asConstraint(ConstraintCatalog.MISSING_SHIFT);
    }

    Constraint qualification(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> !c.getStaff().getAreaIds().contains(c.getAreaId()))
                .penalize(HARD)
                .justifyWith((c, s) -> hit(c, "areaId", c.getAreaId()))
                .asConstraint(ConstraintCatalog.QUALIFICATION);
    }

    Constraint absence(ConstraintFactory f) {
        return f.forEach(DutyCell.class)
                .filter(c -> c.isInMonth() && c.getAbsenceCode() != null)
                .penalize(HARD)
                .justifyWith((c, s) -> hit(c, "typeCode", c.getAbsenceCode()))
                .asConstraint(ConstraintCatalog.ABSENCE);
    }

    /**
     * A duty that reaches into a day protected as a whole calendar day: an absence of a type that protects the whole
     * day, the day after the exit, or compensatory rest planned in the month (when its types protect the whole day).
     * Shown on the duty's day, or on the first
     * of the month for a previous duty.
     */
    Constraint dutyIntoProtectedDay(ConstraintFactory f) {
        // a duty of the previous month into the first day is hit in its own month, where it can be changed; the plan
        // state of this month names it (RuleCounts.previousIntoProtectedDay). Compensatory rest planned on the first
        // is changed here, so a previous duty into it is hit here.
        return monthWork(f)
                .filter(DutyCell::reachesIntoProtectedDay)
                .concat(work(f)
                        .filter(DutyCell::reachesIntoNextDay)
                        .ifExists(DutyCell.class, equal(DutyCell::getStaff), equal(c -> c.getDay() + 1,
                                DutyCell::getDay), filtering((c, n) -> n.isInMonth() && n.isCompRest()
                                && n.isCompRestProtects())))
                .penalize(HARD)
                .justifyWith((c, s) -> Hit.of(c.getStaff().getId(), c.isInMonth() ? c.getDate() : c.getDate()
                        .plusDays(1), "shiftId", c.getShift().getId(), "dutyDate", c.getDate().toString()))
                .asConstraint(ConstraintCatalog.DUTY_INTO_PROTECTED_DAY);
    }

    /** A duty on a holiday or weekend day that lies inside an absence (fixed or set by planners). */
    Constraint freeInsideAbsence(ConstraintFactory f) {
        return monthWork(f)
                .filter(DutyCell::isInsideAbsence)
                .penalize(HARD)
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.FREE_INSIDE_ABSENCE);
    }

    Constraint neverRestriction(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getNever().contains(c.getShift().getId()))
                .penalize(HARD)
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.NEVER);
    }

    Constraint compRestBalance(ConstraintFactory f) {
        return f.forEach(DutyCell.class)
                .filter(c -> c.isInMonth() && c.isCompRest())
                .groupBy(DutyCell::getStaff, count())
                .filter((s, n) -> n > s.getCompRestBalance())
                .penalize(HARD, (s, n) -> n - s.getCompRestBalance())
                .justifyWith((s, n, score) -> Hit.of(s.getId(), null, "planned", n,
                        "balance", s.getCompRestBalance()))
                .asConstraint(ConstraintCatalog.COMP_REST_BALANCE);
    }

    // Medium

    Constraint demand(ConstraintFactory f) {
        return f.forEach(DemandSegment.class)
                .join(work(f), equal(DemandSegment::areaId, DutyCell::getAreaId),
                        overlapping(DemandSegment::start, DemandSegment::end, DutyCell::getStart, DutyCell::getEnd))
                .groupBy((s, c) -> s, countBi())
                .complement(DemandSegment.class, s -> 0L)
                .filter((s, n) -> n < s.required())
                .penalize(MEDIUM, (s, n) -> (s.required() - n) * s.minutes())
                .justifyWith((s, n, score) -> Hit.of(null, s.day(), "areaId", s.areaId(), "planned", n,
                        "required", s.required(), "from", s.from().toString(),
                        "to", s.to().toString()))
                .asConstraint(ConstraintCatalog.DEMAND);
    }

    // Soft

    Constraint targetHours(ConstraintFactory f) {
        return f.forEachIncludingUnassigned(DutyCell.class)
                .filter(DutyCell::isInMonth)
                .groupBy(DutyCell::getStaff, sum(DutyCell::getCountedMinutes))
                .filter((s, minutes) -> deviationBuckets(s, minutes) != 0)
                .penalize(SOFT, (s, minutes) -> square(deviationBuckets(s, minutes)))
                .justifyWith((s, minutes, score) -> Hit.of(s.getId(), null, "minutes", minutes,
                        "targetMinutes", s.getTargetMinutes(), "scaledMinutes", s.getScaledTargetMinutes()))
                .asConstraint(ConstraintCatalog.TARGET_HOURS);
    }

    /** Deviation from the scaled target beyond the tolerance, in quarter hours. */
    static long deviationBuckets(Staff s, long minutes) {
        // a volunteer has no target to meet
        if (s.isVolunteer()) {
            return 0;
        }
        return Math.max(0, Math.abs(minutes - s.getScaledTargetMinutes()) - s.getTargetToleranceMinutes()) / 15;
    }

    /**
     * Person hours of an area's demand window day staffed above the minimum and at most at the maximum (above the
     * maximum is overstaffing on the medium level), and the hours of the day's duties in the area outside every demand
     * window of it (a duty wholly outside is uselessDuty's). Summed over the day before rounding to whole hours, so
     * one person hour costs the weight. A longer shift over the same demand is never free.
     */
    Constraint overMinimum(ConstraintFactory f) {
        return f.forEach(DemandSegment.class)
                .filter(s -> s.upper() > s.required())
                .join(work(f), equal(DemandSegment::areaId, DutyCell::getAreaId),
                        overlapping(DemandSegment::start, DemandSegment::end, DutyCell::getStart, DutyCell::getEnd))
                .groupBy((s, c) -> s, countBi())
                .filter((s, n) -> n > s.required())
                .map((s, n) -> s.areaId(), (s, n) -> s.day(), RosterConstraints::minutesAboveMinimum)
                .concat(monthWork(f)
                        .filter(c -> c.getOutsideMinutes() > 0 && c.getOutsideMinutes() < c.getDurationMinutes())
                        .map(DutyCell::getAreaId, DutyCell::getDate, c -> (long) c.getOutsideMinutes()))
                .groupBy((area, day, minutes) -> area, (area, day, minutes) -> day,
                        sum((area, day, minutes) -> minutes))
                .filter((area, day, minutes) -> personHours(minutes) > 0)
                .penalize(SOFT, (area, day, minutes) -> personHours(minutes))
                .justifyWith((area, day, minutes, score) -> Hit.of(null, day, "areaId", area, "hours",
                        personHours(minutes)))
                .asConstraint(ConstraintCatalog.OVER_MINIMUM);
    }

    static long minutesAboveMinimum(DemandSegment s, long planned) {
        return (Math.min(planned, s.upper()) - s.required()) * s.minutes();
    }

    /** Person minutes as whole person hours, half an hour rounded up. */
    static int personHours(long minutes) {
        return (int) ((minutes + 30) / 60);
    }

    /** One counted duty (load = the person's weight) or the person itself (load 0) in a fairness comparison. */
    record Load(Staff staff, long load) {
    }

    /**
     * People outside the night pool are left out: in HABIT those with usual shares per category, whose nights follow
     * their mix (see shiftMix), and in both modes those who never do nights (see RosterBuilder).
     */
    Constraint fairNights(ConstraintFactory f) {
        return fairness(monthWork(f).filter(c -> c.getShift().isNight() && c.getStaff().isInNightPool())
                .map(RosterConstraints::load), f, s -> s.getFairness().nights() && s.isInNightPool(),
                s -> s.getHistory().nights(), ConstraintCatalog.FAIR_NIGHTS);
    }

    Constraint fairWeekends(ConstraintFactory f) {
        // A weekend that started in the previous month is counted there (its Saturday is in the history).
        return fairness(monthWork(f).filter(c -> c.isWeekendDay() && !startsBeforeMonth(c))
                .groupBy(DutyCell::getStaff, c -> c.getWeekday() == 7 ? c.getDay() - 1 : c.getDay())
                .map((s, saturday) -> new Load(s, s.getFairness().weight())),
                f, s -> true, s -> s.getHistory().weekends(), ConstraintCatalog.FAIR_WEEKENDS);
    }

    Constraint fairHolidays(ConstraintFactory f) {
        return fairness(monthWork(f).filter(DutyCell::isHoliday).map(RosterConstraints::load),
                f, s -> true, s -> s.getHistory().holidays(), ConstraintCatalog.FAIR_HOLIDAYS);
    }

    Constraint fairUnpopular(ConstraintFactory f) {
        return fairness(monthWork(f).filter(c -> c.getShift().isUnpopular()).map(RosterConstraints::load),
                f, s -> s.getFairness().unpopular(), s -> s.getHistory().unpopular(),
                ConstraintCatalog.FAIR_UNPOPULAR);
    }

    /** Sunday the 1st: its weekend began in the previous month. */
    static boolean startsBeforeMonth(DutyCell c) {
        return c.getWeekday() == 7 && c.getDate().getDayOfMonth() == 1;
    }

    private static Load load(DutyCell c) {
        return new Load(c.getStaff(), c.getStaff().getFairness().weight());
    }

    /**
     * Compares the loads (this month's and the history months' duties, weighted per available day and weekly
     * hours) of everybody who can take such duties. The penalty is the root of the summed squared deviations from
     * the mean, so it is 0 when all loads are equal. One match for the whole comparison; the explanation per person
     * is the deviation from the mean (see RosterAnalyzer).
     */
    private static Constraint fairness(UniConstraintStream<Load> duties, ConstraintFactory f,
            java.util.function.Predicate<Staff> eligible, java.util.function.ToLongFunction<Staff> history,
            String id) {
        return duties.filter(l -> l.load() > 0)
                .concat(f.forEach(Staff.class).filter(s -> s.getFairness().weight() > 0 && eligible.test(s))
                        .map(s -> new Load(s, 0)))
                .groupBy(loadBalance(Load::staff, Load::load,
                        l -> history.applyAsLong(l.staff()) * l.staff().getFairness().weight()))
                .filter(b -> b.unfairness().signum() > 0)
                .penalize(SOFT, b -> b.unfairness().setScale(0, java.math.RoundingMode.HALF_UP).longValue())
                .justifyWith((b, score) -> Hit.of(null, null, "people", b.loads().size()))
                .asConstraint(id);
    }

    Constraint wishes(ConstraintFactory f) {
        return f.forEachIncludingUnassigned(DutyCell.class)
                .filter(c -> !c.getWishes().isEmpty())
                .groupBy(DutyCell::getStaff, sum(DutyCell::unmetWishes))
                .filter((s, unmet) -> unmet > 0)
                .penalize(SOFT, (s, unmet) -> wishPenalty(s, unmet))
                .justifyWith((s, unmet, score) -> Hit.of(s.getId(), null, "unmet", unmet,
                        "wishes", s.getWishes(), "historyWishes", s.getHistory().wishes(),
                        "historyWishesMet", s.getHistory().wishesMet()))
                .asConstraint(ConstraintCatalog.WISHES);
    }

    /**
     * Unmet wishes squared over the number of wishes (this and earlier months): the extra cost of one more
     * unmet wish grows with the share already unmet, so the solver evens out the rate between people.
     */
    static long wishPenalty(Staff s, long unmet) {
        long total = s.getWishes() + s.getHistory().wishes();
        long before = s.getHistory().wishes() - s.getHistory().wishesMet();
        long after = before + unmet;
        return 100 * (after * after - before * before) / Math.max(1, total);
    }

    Constraint blockLength(ConstraintFactory f) {
        return work(f)
                .groupBy(DutyCell::getStaff, toConsecutiveSequences(c -> (int) c.getDay()))
                .flattenLast(SequenceChain::getConsecutiveSequences)
                .filter((s, seq) -> seq.getLastItem().isInMonth() && blockExcess(s, seq) > 0)
                .penalize(SOFT, RosterConstraints::blockExcess)
                .justifyWith((s, seq, score) -> Hit.of(s.getId(), seq.getFirstItem().getDate(),
                        "duties", seq.getCount()))
                .asConstraint(ConstraintCatalog.BLOCK_LENGTH);
    }

    /** Days a block is shorter than minBlock (not for a block running into the next month) or longer than maxBlock. */
    static long blockExcess(Staff s, Sequence<DutyCell, Integer> seq) {
        return blockExcess(s, seq.getCount(), seq.getLastItem().isMonthEnd());
    }

    static long blockExcess(Staff s, int n, boolean endsAtMonthEnd) {
        if (n > s.getLimits().maxBlock()) {
            return n - s.getLimits().maxBlock();
        }
        if (n < s.getLimits().minBlock() && !endsAtMonthEnd) {
            return s.getLimits().minBlock() - n;
        }
        return 0;
    }

    Constraint isolatedDayOff(ConstraintFactory f) {
        return work(f)
                .groupBy(DutyCell::getStaff, toConsecutiveSequences(c -> (int) c.getDay()))
                .flattenLast(SequenceChain::getBreaks)
                .filter((s, gap) -> gap.getLength() == 2 && gap.getNextSequenceStart().isInMonth())
                // Only a real free day counts: an absence or comp rest on it is input the planning cannot move.
                .ifNotExistsIncludingUnassigned(DutyCell.class, equal((s, gap) -> s, DutyCell::getStaff),
                        equal((s, gap) -> gap.getPreviousSequenceEnd().getDay() + 1, DutyCell::getDay),
                        filtering((s, gap, c) -> c.getAbsenceCode() != null || c.isCompRest()))
                .penalize(SOFT)
                .justifyWith((s, gap, score) -> Hit.of(s.getId(), gap.getPreviousSequenceEnd().getDate().plusDays(1)))
                .asConstraint(ConstraintCatalog.ISOLATED_DAY_OFF);
    }

    Constraint forwardRotation(ConstraintFactory f) {
        return work(f)
                .join(work(f), equal(DutyCell::getStaff), equal(c -> c.getDay() + 1, DutyCell::getDay))
                .filter((a, b) -> b.isInMonth()
                        && b.getShift().getCategory().ordinal() < a.getShift().getCategory().ordinal())
                .penalize(SOFT)
                .justifyWith((a, b, s) -> hit(b, "fromShiftId", a.getShift().getId(), "toShiftId",
                        b.getShift().getId()))
                .asConstraint(ConstraintCatalog.FORWARD_ROTATION);
    }

    /**
     * Two duties of a person that follow each other (days without duty between them skipped; absences and
     * compensatory rest count as such days), one of them a night and the other not; duties of the previous month
     * count, the second duty is in the month.
     */
    private static BiConstraintStream<DutyCell, DutyCell> switches(ConstraintFactory f) {
        BiConstraintStream<DutyCell, DutyCell> nextDay = work(f)
                .join(work(f), equal(DutyCell::getStaff), equal(c -> c.getDay() + 1, DutyCell::getDay));
        BiConstraintStream<DutyCell, DutyCell> afterFreeDays = work(f)
                .groupBy(DutyCell::getStaff, toConsecutiveSequences(c -> (int) c.getDay()))
                .flattenLast(SequenceChain::getBreaks)
                .map((s, gap) -> gap.getPreviousSequenceEnd(), (s, gap) -> gap.getNextSequenceStart());
        return nextDay.concat(afterFreeDays)
                .filter((a, b) -> b.isInMonth() && a.isNightDuty() != b.isNightDuty());
    }

    /**
     * Free days between a night block and a duty that is no night (wished: nightRest), and between a duty that is no
     * night and the first night (wished: dayToNight). Penalty: each day missing.
     */
    Constraint dayNightSwitch(ConstraintFactory f) {
        return switches(f)
                .filter((a, b) -> missingFreeDays(a, b) > 0)
                .penalize(SOFT, RosterConstraints::missingFreeDays)
                .justifyWith((a, b, s) -> hit(b, "fromShiftId", a.getShift().getId(), "toShiftId",
                        b.getShift().getId(), "previousDate", a.getDate().toString(), "freeDays",
                        b.getDay() - a.getDay() - 1, "wantedDays", wantedFreeDays(a)))
                .asConstraint(ConstraintCatalog.DAY_NIGHT_SWITCH);
    }

    static long missingFreeDays(DutyCell a, DutyCell b) {
        return Math.max(0, wantedFreeDays(a) - (b.getDay() - a.getDay() - 1));
    }

    /** Free days wished after duty a when the next duty is of the other kind (night or not). */
    static int wantedFreeDays(DutyCell a) {
        Staff.Limits l = a.getStaff().getLimits();
        return a.isNightDuty() ? l.nightRest() : l.dayToNight();
    }

    /** Each change between nights and duties that are no night, so that there are few of them. */
    Constraint dayNightSwitches(ConstraintFactory f) {
        return switches(f)
                .penalize(SOFT)
                .justifyWith((a, b, s) -> hit(b, "fromShiftId", a.getShift().getId(), "toShiftId",
                        b.getShift().getId(), "previousDate", a.getDate().toString()))
                .asConstraint(ConstraintCatalog.DAY_NIGHT_SWITCHES);
    }

    /**
     * Consecutive nights (category NIGHT) between nightMin and nightMax; a block that ends on the last day of the
     * month may continue and is not too short. Penalty: each night below or above.
     */
    Constraint nightBlock(ConstraintFactory f) {
        return work(f)
                .filter(DutyCell::isNightDuty)
                .groupBy(DutyCell::getStaff, toConsecutiveSequences(c -> (int) c.getDay()))
                .flattenLast(SequenceChain::getConsecutiveSequences)
                .filter((s, seq) -> seq.getLastItem().isInMonth() && nightBlockExcess(s, seq) > 0)
                .penalize(SOFT, RosterConstraints::nightBlockExcess)
                .justifyWith((s, seq, score) -> Hit.of(s.getId(), seq.getFirstItem().getDate(),
                        "nights", seq.getCount()))
                .asConstraint(ConstraintCatalog.NIGHT_BLOCK);
    }

    static long nightBlockExcess(Staff s, Sequence<DutyCell, Integer> seq) {
        return nightBlockExcess(s, seq.getCount(), seq.getLastItem().isMonthEnd());
    }

    static long nightBlockExcess(Staff s, int n, boolean endsAtMonthEnd) {
        if (n > s.getLimits().nightMax()) {
            return n - s.getLimits().nightMax();
        }
        if (n < s.getLimits().nightMin() && !endsAtMonthEnd) {
            return s.getLimits().nightMin() - n;
        }
        return 0;
    }

    Constraint splitWeekend(ConstraintFactory f) {
        return f.forEachIncludingUnassigned(DutyCell.class)
                .filter(c -> c.getWeekend() >= 0)
                .groupBy(DutyCell::getStaff, DutyCell::getWeekend, sum(c -> c.isWork() ? 1 : 0),
                        sum(c -> c.getAbsenceCode() != null ? 1 : 0))
                .filter((s, saturday, worked, absent) -> worked == 1 && absent == 0)
                .penalize(SOFT)
                .justifyWith((s, saturday, worked, absent, score) -> Hit.of(s.getId(),
                        LocalDate.ofEpochDay(saturday)))
                .asConstraint(ConstraintCatalog.SPLIT_WEEKEND);
    }

    Constraint compRestUse(ConstraintFactory f) {
        return f.forEach(DutyCell.class)
                .filter(c -> c.isInMonth() && c.isCompRest())
                .reward(SOFT)
                .justifyWith((c, s) -> hit(c))
                .asConstraint(ConstraintCatalog.COMP_REST_USE);
    }

    /** Same area and category again and again, counting the previous month too. */
    /**
     * Not for people with usual shares per category: their mix decides the categories. In EVEN, and for a person who
     * never does nights, that is the mix without the night share (see RosterBuilder), so a person whose mix was only
     * nights is in it.
     */
    Constraint shiftVariety(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> !c.getStaff().hasCategoryMix())
                .groupBy(DutyCell::getStaff, c -> Staff.varietyKey(c.getShift()), count())
                .filter((s, key, n) -> pairs(n + s.previous(key)) > pairs(s.previous(key)))
                .penalize(SOFT, (s, key, n) -> pairs(n + s.previous(key)) - pairs(s.previous(key)))
                .justifyWith((s, key, n, score) -> Hit.of(s.getId(), null, "count", n, "previous", s.previous(key),
                        "areaId", key.substring(0, key.indexOf('/')), "category", key.substring(key.indexOf('/') + 1)))
                .asConstraint(ConstraintCatalog.SHIFT_VARIETY);
    }

    /**
     * People qualified for several areas work in all of them, counting the previous month too; not for people with
     * usual shares per area, whose mix decides the areas.
     */
    Constraint areaVariety(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getStaff().isMultiArea() && !c.getStaff().hasAreaMix())
                .groupBy(DutyCell::getStaff, DutyCell::getAreaId, count())
                .filter((s, area, n) -> pairs(n + s.previous(area)) > pairs(s.previous(area)))
                .penalize(SOFT, (s, area, n) -> pairs(n + s.previous(area)) - pairs(s.previous(area)))
                .justifyWith((s, area, n, score) -> Hit.of(s.getId(), null, "count", n, "previous", s.previous(area),
                        "areaId", area))
                .asConstraint(ConstraintCatalog.AREA_VARIETY);
    }

    /**
     * People with a usual mix: per category and per area the planned duties follow the shares (expected = share x
     * the person's duties of the month). Penalty: the squared deviation in tenths of a duty, summed over categories
     * and areas, so a few duties off cost little and a 50:50 month for a 90:10 person costs a lot. Over several
     * months (when the rules say so and the history has some of them) the night share is a ceiling: nights missed
     * before are not made up, unless the floor is on (see mixDeviation).
     */
    Constraint shiftMix(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getStaff().getMix() != null)
                .groupBy(DutyCell::getStaff, toList())
                .filter((s, cells) -> mixDeviation(s, cells) > 0)
                .penalize(SOFT, RosterConstraints::mixDeviation)
                .justifyWith((s, cells, score) -> Hit.of(s.getId(), null, "duties", cells.size()))
                .asConstraint(ConstraintCatalog.SHIFT_MIX);
    }

    /**
     * The category part compares with all duties of the person, or in EVEN and for a person who never does nights
     * (night share left out, the other shares scaled to sum to 1) with the duties that are not of category NIGHT; the
     * area part always with all duties.
     */
    static long mixDeviation(Staff s, java.util.List<DutyCell> cells) {
        java.util.Map<Object, Integer> planned = new java.util.HashMap<>();
        long minutes = 0;
        for (DutyCell c : cells) {
            planned.merge(c.getShift().getCategory(), 1, Integer::sum);
            planned.merge("area:" + c.getAreaId(), 1, Integer::sum);
            minutes += c.getDurationMinutes();
        }
        int n = cells.size();
        long sum = 0;
        if (s.hasCategoryMix()) {
            int counted = n;
            if (s.isNightsOutsideMix()) {
                counted -= planned.getOrDefault(app.dispofold.model.ShiftCategory.NIGHT, 0);
            }
            java.util.Map<app.dispofold.model.ShiftCategory, Double> shares = s.getMix().categoriesOrEmpty();
            double nightShare = s.isNightsOutsideMix() ? 0
                    : shares.getOrDefault(app.dispofold.model.ShiftCategory.NIGHT, 0.0);
            Staff.NightWindow window = s.getNightWindow();
            boolean overMonths = window.months() > 0 && nightShare > 0 && nightShare < 1 && minutes > 0;
            int nights = planned.getOrDefault(app.dispofold.model.ShiftCategory.NIGHT, 0);
            if (overMonths) {
                // Over the window: the share of all its duties (those of the months before estimated from their
                // minutes and this month's mean duty length) minus the nights already done is the ceiling of this
                // month's nights (plus the tolerance); below it only counts with the floor, so missed nights are not
                // made up and a month without nights is fine.
                double before = (double) window.minutes() * n / minutes;
                double share = nightShare * (n + before) - window.nights();
                double ceiling = Math.max(0, share) + s.getNightMixTolerance();
                double floor = s.isNightMixFloor() ? Math.min(n, share - s.getNightMixTolerance()) : 0;
                if (nights > ceiling) {
                    sum += square(Math.round(10 * (nights - ceiling)));
                } else if (nights < floor) {
                    sum += square(Math.round(10 * (floor - nights)));
                }
                counted = n - nights;
            }
            for (app.dispofold.model.ShiftCategory category : app.dispofold.model.ShiftCategory.values()) {
                if (category == app.dispofold.model.ShiftCategory.NIGHT && (s.isNightsOutsideMix() || overMonths)) {
                    continue;
                }
                double share = shares.getOrDefault(category, 0.0) / (overMonths ? 1 - nightShare : 1);
                sum += square(Math.round(10 * (planned.getOrDefault(category, 0) - share * counted)));
            }
        }
        if (s.hasAreaMix()) {
            for (String area : s.getAreaIds()) {
                double share = s.getMix().areasOrEmpty().getOrDefault(area, 0.0);
                sum += square(Math.round(10 * (planned.getOrDefault("area:" + area, 0) - share * n)));
            }
        }
        return sum;
    }

    /**
     * A duty on a shift that was rare in the history (below the rules' share of its area's duties): the part of that
     * share the shift lacks, 1 to 100 per duty (see RosterBuilder#rarity). A shift without a share counts as usual.
     */
    Constraint usualShifts(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getShift().getRarity() > 0)
                .penalize(SOFT, c -> c.getShift().getRarity())
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.USUAL_SHIFTS);
    }

    /** A duty on a shift the person did not work in the history (see RosterBuilder#unusual). */
    Constraint personShifts(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getStaff().getUnusualShifts().contains(c.getShift().getId()))
                .penalize(SOFT)
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.PERSON_SHIFTS);
    }

    /**
     * A duty in a length class unusual for the person (see RosterBuilder#unusual): twice the weight for a length the
     * recent months did not have, once for one they had rarely (Staff#lengthCost).
     */
    Constraint personLengths(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getStaff().getUnusualLengths().contains(c.getShift().getId()))
                .penalize(SOFT, c -> c.getStaff().lengthCost(c.getShift().getId()))
                .justifyWith((c, s) -> c.getStaff().isLengthsSet()
                        ? hit(c, "shiftId", c.getShift().getId(), "fixed", true)
                        : c.getStaff().getRareLengths().contains(c.getShift().getId())
                                ? hit(c, "shiftId", c.getShift().getId(), "rare", true)
                                : hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.PERSON_LENGTHS);
    }

    /**
     * A duty in an area with an order of its people (Person#areaPriority) that counts as a preference: for each hour
     * 0 for the first group to 100 for the last (see RosterBuilder#order).
     */
    Constraint areaPriority(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getStaff().orderShare(c.getAreaId()) > 0)
                .penalize(SOFT, c -> (long) c.getStaff().orderShare(c.getAreaId()) * c.getDurationMinutes()
                        / (60 * Staff.LAST_GROUP / 100))
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId(), "areaId", c.getAreaId()))
                .asConstraint(ConstraintCatalog.AREA_PRIORITY);
    }

    /** The same where the order is strict (Area#priorityMode): each minute counts the groups before the person's. */
    Constraint areaPriorityFirst(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getStaff().strictPlace(c.getAreaId()) > 0)
                .penalize(SOFT, c -> (long) c.getStaff().strictPlace(c.getAreaId()) * c.getDurationMinutes())
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId(), "areaId", c.getAreaId()))
                .asConstraint(ConstraintCatalog.AREA_PRIORITY_FIRST);
    }

    /** Pairs of equal duties: n (n - 1) / 2. */
    static long pairs(long n) {
        return n * (n - 1) / 2;
    }

    Constraint family(ConstraintFactory f) {
        return monthWork(f)
                .filter(DutyCell::violatesFamilyRule)
                .penalize(SOFT)
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.FAMILY);
    }

    Constraint onRequest(ConstraintFactory f) {
        return monthWork(f)
                .filter(c -> c.getOnRequest().contains(c.getShift().getId())
                        // a duty fixed or set by hand on a shift left to planners only for being rare is by hand
                        && !(c.isPinned() && c.getRareByHand().contains(c.getShift().getId())))
                .penalize(SOFT)
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.ON_REQUEST);
    }

    /**
     * Medium: person minutes above the maximum of a segment, or above the minimum where there is none. Staffing
     * above the demand is never a way to reach target hours.
     */
    Constraint overstaffing(ConstraintFactory f) {
        return f.forEach(DemandSegment.class)
                .join(work(f), equal(DemandSegment::areaId, DutyCell::getAreaId),
                        overlapping(DemandSegment::start, DemandSegment::end, DutyCell::getStart, DutyCell::getEnd))
                .groupBy((s, c) -> s, countBi())
                .filter((s, n) -> n > s.upper())
                .penalize(MEDIUM, (s, n) -> (n - s.upper()) * s.minutes())
                .justifyWith((s, n, score) -> Hit.of(null, s.day(), "areaId", s.areaId(),
                        "planned", n, "upper", s.upper(), "from", s.from().toString(),
                        "to", s.to().toString()))
                .asConstraint(ConstraintCatalog.OVERSTAFFING);
    }

    /** Medium: the minutes of a duty that touches no demand of its area at all (overstaffing without a segment). */
    Constraint uselessDuty(ConstraintFactory f) {
        return monthWork(f)
                .ifNotExists(DemandSegment.class, equal(DutyCell::getAreaId, DemandSegment::areaId),
                        overlapping(DutyCell::getStart, DutyCell::getEnd, DemandSegment::start, DemandSegment::end))
                .penalize(MEDIUM, DutyCell::getDurationMinutes)
                .justifyWith((c, s) -> hit(c, "shiftId", c.getShift().getId()))
                .asConstraint(ConstraintCatalog.USELESS_DUTY);
    }

    // Helpers

    /** A hit on one cell. */
    private static Hit hit(DutyCell c, Object... params) {
        return Hit.of(c.getStaff().getId(), c.getDate(), params);
    }

    private static long square(long x) {
        return x * x;
    }

    private static LocalDate weekStart(Week w) {
        return LocalDate.parse(w.id());
    }

}
