package app.dispofold.solver;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.dispofold.model.AbsenceType;
import app.dispofold.model.ConstraintHit;
import app.dispofold.model.ConstraintInfo;
import app.dispofold.model.ConstraintSummary;
import app.dispofold.model.CoverageGap;
import app.dispofold.model.CoverageSegment;
import app.dispofold.model.FreeDayHours;
import app.dispofold.model.Holiday;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Person;
import app.dispofold.model.PersonHit;
import app.dispofold.model.PersonStats;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.Rules;
import app.dispofold.planning.PlanningInput;

import ai.timefold.solver.core.api.score.HardMediumSoftScore;

/** Key figures, coverage and constraint matches of a roster. */
public final class RosterAnalyzer {

    private RosterAnalyzer() {
    }

    public static PlanAnalysis analysis(PlanningInput input, Roster roster, ScoreExplainer.Explanation score) {
        Map<String, Long> weights = rules(input).weights();
        List<ConstraintSummary> constraints = new ArrayList<>();
        for (ConstraintInfo info : ConstraintCatalog.ALL) {
            ScoreExplainer.Total c = score.total(info.id());
            constraints.add(new ConstraintSummary(info.id(), info.level(),
                    ConstraintCatalog.weight(info, weights), level(c.score(), info.level()), c.matches().size()));
        }
        List<PersonStats> people = new ArrayList<>();
        for (Staff s : roster.getStaff()) {
            people.add(stats(input, roster, s.getId()));
        }
        int[] blocks = blocks(roster);
        return new PlanAnalysis(score.score().toString(), hardViolations(score), constraints, gaps(roster), people,
                personHours(score, ConstraintCatalog.DEMAND),
                personHours(score, ConstraintCatalog.OVERSTAFFING) + personHours(score, ConstraintCatalog.USELESS_DUTY),
                blocks[0], blocks[1], demandHours(roster, roster.getMonth()));
    }

    /** Person hours of the minimum demand of the windows of the month's days. */
    static double demandHours(Roster roster, YearMonth month) {
        long minutes = 0;
        for (DemandSegment s : roster.getSegments()) {
            if (YearMonth.from(s.day()).equals(month)) {
                minutes += (long) s.required() * s.minutes();
            }
        }
        return round(minutes / 60.0);
    }

    /**
     * Single real days off (no absence, no comp rest) between two duties and days by which blocks are too short or too long, counted from the
     * roster like the rules {@code isolatedDayOff} and {@code blockLength} count them, whatever their weights.
     */
    static int[] blocks(Roster roster) {
        Map<Staff, List<DutyCell>> work = new java.util.HashMap<>();
        java.util.Set<String> fixed = new java.util.HashSet<>();
        for (DutyCell c : roster.getCells()) {
            if (c.getAbsenceCode() != null || c.isCompRest()) {
                fixed.add(c.getStaff().getId() + "/" + c.getDay());
            }
            if (c.isWork()) {
                work.computeIfAbsent(c.getStaff(), k -> new ArrayList<>()).add(c);
            }
        }
        int single = 0;
        long blockDays = 0;
        for (Map.Entry<Staff, List<DutyCell>> e : work.entrySet()) {
            List<DutyCell> cells = e.getValue();
            cells.sort(java.util.Comparator.comparingLong(DutyCell::getDay));
            int start = 0;
            for (int i = 1; i <= cells.size(); i++) {
                if (i < cells.size() && cells.get(i).getDay() == cells.get(i - 1).getDay() + 1) {
                    continue;
                }
                DutyCell last = cells.get(i - 1);
                if (last.isInMonth()) {
                    blockDays += RosterConstraints.blockExcess(e.getKey(), i - start, last.isMonthEnd());
                }
                if (i < cells.size() && cells.get(i).getDay() - last.getDay() == 2 && cells.get(i).isInMonth()
                        && !fixed.contains(e.getKey().getId() + "/" + (last.getDay() + 1))) {
                    single++;
                }
                start = i;
            }
        }
        return new int[] { single, (int) blockDays };
    }

    /** Person minutes of a medium constraint (its score divided by its fixed weight), in hours. */
    static double personHours(ScoreExplainer.Explanation score, String constraintId) {
        ConstraintInfo info = ConstraintCatalog.get(constraintId);
        return round(-score.total(constraintId).score().mediumScore() / (double) info.defaultWeight() / 60);
    }

    public static int hardViolations(ScoreExplainer.Explanation score) {
        int n = 0;
        for (ConstraintInfo info : ConstraintCatalog.ALL) {
            if (ConstraintCatalog.HARD.equals(info.level())) {
                n += score.total(info.id()).matches().size();
            }
        }
        return n;
    }

    /** All matches whose justification names the person, in catalogue order. */
    public static List<ConstraintHit> hits(ScoreExplainer.Explanation score, Roster roster, String personId) {
        List<ConstraintHit> hits = new ArrayList<>(fairnessHits(score, roster, personId));
        for (ConstraintInfo info : ConstraintCatalog.ALL) {
            for (ScoreExplainer.Match m : score.total(info.id()).matches()) {
                if (personId.equals(m.hit().personId())) {
                    hits.add(new ConstraintHit(info.id(), info.level(), m.hit().date(),
                            level(m.score(), info.level()), "hit." + info.id(), m.hit().params()));
                }
            }
        }
        hits.sort(java.util.Comparator.comparing(ConstraintHit::date,
                java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())));
        return hits;
    }

    /**
     * What one fairness comparison counts for a person in this month; {@code compared} leaves people out like the
     * rule does (people outside the night pool are not compared for nights).
     */
    private record Counter(String id, java.util.function.Predicate<Staff> compared,
            java.util.function.Predicate<Staff> eligible,
            java.util.function.ToIntFunction<Staff.History> history,
            java.util.function.Function<List<DutyCell>, Integer> count) {
    }

    private static final List<Counter> COUNTERS = List.of(
            new Counter(ConstraintCatalog.FAIR_NIGHTS, Staff::isInNightPool, s -> s.getFairness().nights(),
                    Staff.History::nights,
                    cells -> (int) cells.stream().filter(c -> c.getShift().isNight()).count()),
            new Counter(ConstraintCatalog.FAIR_WEEKENDS, s -> true, s -> true, Staff.History::weekends,
                    cells -> (int) cells.stream()
                            .filter(c -> c.isWeekendDay() && !RosterConstraints.startsBeforeMonth(c))
                            .map(c -> c.getWeekday() == 7 ? c.getDay() - 1 : c.getDay()).distinct().count()),
            new Counter(ConstraintCatalog.FAIR_HOLIDAYS, s -> true, s -> true, Staff.History::holidays,
                    cells -> (int) cells.stream().filter(DutyCell::isHoliday).count()),
            new Counter(ConstraintCatalog.FAIR_UNPOPULAR, s -> true, s -> s.getFairness().unpopular(),
                    Staff.History::unpopular,
                    cells -> (int) cells.stream().filter(c -> c.getShift().isUnpopular()).count()));

    /**
     * The fairness comparisons have one match for everybody. For a person they are explained by the deviation of the
     * person's load from the mean: a hit only where the person carries more than the mean, with the person's share
     * of the penalty (by squared deviation).
     */
    static List<ConstraintHit> fairnessHits(ScoreExplainer.Explanation score, Roster roster, String personId) {
        Map<Staff, List<DutyCell>> work = monthWork(roster);
        List<ConstraintHit> hits = new ArrayList<>();
        for (Counter counter : COUNTERS) {
            Map<Staff, Long> loads = loads(counter, roster, work);
            Staff person = loads.keySet().stream().filter(s -> s.getId().equals(personId)).findFirst().orElse(null);
            if (person == null) {
                continue;
            }
            double mean = loads.values().stream().mapToLong(Long::longValue).average().orElse(0);
            double squares = loads.values().stream().mapToDouble(l -> (l - mean) * (l - mean)).sum();
            long load = loads.get(person);
            if (load <= mean || squares == 0) {
                continue;
            }
            long total = level(score.total(counter.id()).score(), ConstraintCatalog.SOFT);
            Map<String, Object> params = new java.util.LinkedHashMap<>();
            params.put("count", counter.count().apply(work.getOrDefault(person, List.of())));
            params.put("history", counter.history().applyAsInt(person.getHistory()));
            params.put("load", load);
            params.put("mean", Math.round(mean));
            hits.add(new ConstraintHit(counter.id(), ConstraintCatalog.SOFT, null,
                    Math.round(total * (load - mean) * (load - mean) / squares), "hit." + counter.id(),
                    java.util.Collections.unmodifiableMap(params)));
        }
        return hits;
    }

    private static Map<Staff, List<DutyCell>> monthWork(Roster roster) {
        Map<Staff, List<DutyCell>> work = new HashMap<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth() && c.isWork()) {
                work.computeIfAbsent(c.getStaff(), k -> new ArrayList<>()).add(c);
            }
        }
        return work;
    }

    /** The loads of everybody in one fairness comparison, as the rule compares them. */
    private static Map<Staff, Long> loads(Counter counter, Roster roster, Map<Staff, List<DutyCell>> work) {
        Map<Staff, Long> loads = new java.util.LinkedHashMap<>();
        for (Staff s : roster.getStaff()) {
            int count = counter.count().apply(work.getOrDefault(s, List.of()));
            if (s.getFairness().weight() > 0 && counter.compared().test(s)
                    && (counter.eligible().test(s) || count > 0)) {
                loads.put(s, (count + (long) counter.history().applyAsInt(s.getHistory()))
                        * s.getFairness().weight());
            }
        }
        return loads;
    }

    /**
     * Loads of the people in one fairness comparison (index in {@link #COUNTERS}: nights, weekends, holidays,
     * unpopular), by person id: duties of this and the history months per 30 available days at 40 h.
     */
    static Map<String, Double> comparisonLoads(Roster roster, int counter) {
        Map<String, Double> loads = new HashMap<>();
        loads(COUNTERS.get(counter), roster, monthWork(roster)).forEach((s, l) -> loads.put(s.getId(), l / 1000.0));
        return loads;
    }

    /**
     * Matches of no person on the medium level except uncovered demand (that is in the gaps): overstaffing; and the
     * staffing above the minimum (soft).
     */
    public static List<PersonHit> personlessHits(ScoreExplainer.Explanation score) {
        List<PersonHit> hits = new ArrayList<>();
        for (ConstraintInfo info : ConstraintCatalog.ALL) {
            if (!ConstraintCatalog.MEDIUM.equals(info.level()) && !info.id().equals(ConstraintCatalog.OVER_MINIMUM)
                    || info.id().equals(ConstraintCatalog.DEMAND)) {
                continue;
            }
            for (ScoreExplainer.Match m : score.total(info.id()).matches()) {
                if (m.hit().personId() == null) {
                    hits.add(new PersonHit(null, info.id(), info.level(), m.hit().date(),
                            level(m.score(), info.level()), "hit." + info.id(), m.hit().params()));
                }
            }
        }
        return hits;
    }

    static long level(HardMediumSoftScore score, String level) {
        return switch (level) {
            case ConstraintCatalog.HARD -> score.hardScore();
            case ConstraintCatalog.MEDIUM -> score.mediumScore();
            default -> score.softScore();
        };
    }

    // Coverage

    public static List<CoverageSegment> coverage(Roster roster, String areaId) {
        List<DutyCell> duties = roster.getCells().stream()
                .filter(c -> c.isWork() && areaId.equals(c.getAreaId())).toList();
        List<CoverageSegment> result = new ArrayList<>();
        for (DemandSegment s : roster.getSegments()) {
            if (!s.areaId().equals(areaId)) {
                continue;
            }
            int planned = 0;
            for (DutyCell c : duties) {
                if (c.getStart() < s.end() && c.getEnd() > s.start()) {
                    planned++;
                }
            }
            result.add(new CoverageSegment(areaId, s.from(), s.to(), s.required(),
                    s.max(), planned));
        }
        return result;
    }

    /** Uncovered segments; touching segments with the same staffing are merged. */
    public static List<CoverageGap> gaps(Roster roster) {
        Set<String> areas = new java.util.LinkedHashSet<>();
        for (DemandSegment s : roster.getSegments()) {
            areas.add(s.areaId());
        }
        List<CoverageGap> gaps = new ArrayList<>();
        for (String area : areas) {
            CoverageGap open = null;
            for (CoverageSegment s : coverage(roster, area)) {
                if (s.planned() >= s.required()) {
                    continue;
                }
                if (open != null && open.to().equals(s.from()) && open.required() == s.required()
                        && open.planned() == s.planned()) {
                    open = new CoverageGap(area, open.from(), s.to(), s.required(), s.planned());
                    gaps.set(gaps.size() - 1, open);
                } else {
                    open = new CoverageGap(area, s.from(), s.to(), s.required(), s.planned());
                    gaps.add(open);
                }
            }
        }
        return gaps;
    }

    // Person figures

    public static PersonStats stats(PlanningInput input, Roster roster, String personId) {
        Rules rules = rules(input);
        YearMonth month = roster.getMonth();
        Staff staff = roster.getStaff().stream().filter(s -> s.getId().equals(personId)).findFirst().orElseThrow();
        Set<LocalDate> holidays = new HashSet<>();
        for (Holiday h : input.dataset().holidays() == null ? List.<Holiday>of() : input.dataset().holidays()) {
            holidays.add(h.date());
        }
        Set<LocalDate> withoutTarget = RosterBuilder.withoutTarget(holidays, rules, month);
        boolean freeDays = withoutTarget != holidays;
        Map<String, AbsenceType> types = new HashMap<>();
        if (input.dataset().absenceTypes() != null) {
            input.dataset().absenceTypes().forEach(t -> types.put(t.code(), t));
        }
        Person person = input.dataset().people().stream().filter(p -> p.id().equals(personId)).findFirst()
                .orElseThrow();
        List<HistoryEntry> history = input.dataset().history() == null ? List.of() : input.dataset().history();
        AccountGoal goal = AccountGoal.of(rules, month, person, history,
                staff.getCreditMinutes() * RosterBuilder.workdays(month, withoutTarget, person));
        double accountBefore = goal.accountBefore();
        Double closed = AccountGoal.closedBalance(rules, month, person, history);

        List<DutyCell> cells = roster.getCells().stream()
                .filter(c -> c.isInMonth() && c.getStaff().getId().equals(personId)).toList();
        long plannedMinutes = 0;
        long creditedMinutes = 0;
        long absenceMinutes = 0;
        long chargedMinutes = 0;
        int available = 0;
        int duties = 0, nights = 0, holidayDuties = 0, unpopular = 0, wishes = 0, wishesMet = 0;
        Map<app.dispofold.model.ShiftCategory, Double> byCategory = new java.util.EnumMap<>(
                app.dispofold.model.ShiftCategory.class);
        Map<String, Double> byArea = new java.util.TreeMap<>();
        int compRestPlanned = 0, compRestEarned = 0, singleDays = 0, fallback = 0;
        long christmasEveMinutes = 0, newYearsEveMinutes = 0;
        Set<Long> weekendsWorked = new HashSet<>();
        Set<Long> fullWeekends = new HashSet<>();
        boolean[] worked = new boolean[cells.size()];
        for (int i = 0; i < cells.size(); i++) {
            DutyCell c = cells.get(i);
            if (c.getWeekend() >= 0 && !(c.getWeekday() == 7 && c.getDate().getDayOfMonth() == 1)) {
                fullWeekends.add(c.getWeekend());
            }
            if (!c.isOutsideEmployment() && c.getAbsenceCode() == null) {
                available++;
            }
            AbsenceType type = c.getAbsenceCode() == null ? null : types.get(c.getAbsenceCode());
            if (type != null && type.chargesAccount() && !c.isWork()) {
                chargedMinutes += c.getCountedMinutes();
            }
            if (c.isCreditFallback()) {
                fallback++;
            }
            if (c.isWork()) {
                if (freeDays) {
                    christmasEveMinutes += c.minutesWithin(month.atDay(24));
                    newYearsEveMinutes += c.minutesWithin(month.atDay(31));
                }
                worked[i] = true;
                duties++;
                byCategory.merge(c.getShift().getCategory(), 1.0, Double::sum);
                byArea.merge(c.getAreaId(), 1.0, Double::sum);
                plannedMinutes += c.getDurationMinutes();
                nights += c.getShift().isNight() ? 1 : 0;
                unpopular += c.getShift().isUnpopular() ? 1 : 0;
                if (c.isHoliday()) {
                    holidayDuties++;
                    if (rules.holidayWorkEarnsCompRest() && c.getWeekday() != 7) {
                        compRestEarned++;
                    }
                }
                if (c.isWeekendDay() && !RosterConstraints.startsBeforeMonth(c)) {
                    weekendsWorked.add(c.getWeekday() == 7 ? c.getDay() - 1 : c.getDay());
                }
            } else {
                creditedMinutes += c.getCountedMinutes();
                if (c.getAbsenceCode() != null) {
                    absenceMinutes += c.getCountedMinutes();
                }
            }
            if (c.isCompRest() || (c.getAbsenceCode() != null && types.containsKey(c.getAbsenceCode())
                    && types.get(c.getAbsenceCode()).compensatoryRest())) {
                compRestPlanned++;
            }
            wishes += c.getWishes().size();
            wishesMet += c.getWishes().size() - c.unmetWishes();
        }
        for (int i = 0; i < cells.size(); i++) {
            boolean before = i == 0 ? previousWorked(roster, personId, month) : worked[i - 1];
            boolean after = i < cells.size() - 1 && worked[i + 1];
            if (worked[i] && !before && !after && i < cells.size() - 1) {
                singleDays++;
            }
        }
        int weekendsOff = 0;
        for (long saturday : fullWeekends) {
            if (!weekendsWorked.contains(saturday)) {
                weekendsOff++;
            }
        }
        // open days off for 24 and 31 December: those left after the absences that take them, and this December's
        List<FreeDayHours> openBefore = FreeDays.before(month, personId, history);
        List<LocalDate> takingDays = FreeDays.days(personId, input.period(), types);
        FreeDays.Taken taken = FreeDays.take(openBefore, takingDays);
        List<FreeDayHours> openAfter = null;
        if (freeDays || openBefore != null || !takingDays.isEmpty()) {
            openAfter = new ArrayList<>(taken.left());
            if (christmasEveMinutes > 0) {
                openAfter.add(new FreeDayHours(month.atDay(24), round(christmasEveMinutes / 60.0)));
            }
            if (newYearsEveMinutes > 0) {
                openAfter.add(new FreeDayHours(month.atDay(31), round(newYearsEveMinutes / 60.0)));
            }
            openAfter.sort(java.util.Comparator.comparing(FreeDayHours::date));
        }
        // a day off on or after a day earned in this December finds it open only from the next month
        LocalDate earned = christmasEveMinutes > 0 ? month.atDay(24) : newYearsEveMinutes > 0 ? month.atDay(31) : null;
        int earnedInMonth = earned == null ? 0 : (int) taken.withoutHours().stream().filter(x -> !x.isBefore(earned)).count();
        int without = taken.withoutHours().size() - earnedInMonth;
        double target = staff.getCreditMinutes() * RosterBuilder.workdays(month, withoutTarget, person) / 60.0;
        double planned = plannedMinutes / 60.0;
        double credited = creditedMinutes / 60.0;
        double charged = chargedMinutes / 60.0;
        int balance = RosterBuilder.compRestBefore(month, person, history);
        Staff.History h = staff.getHistory();
        Staff.Average a = staff.getAverage();
        double average = a.weeks() <= 0 ? 0 : (a.minutes() + plannedMinutes) / 60.0 / a.weeks();
        Map<String, Double> nightLoads = comparisonLoads(roster, 0);
        Double nightLoad = nightLoads.get(personId);
        String nightReason = nightLoad != null ? null
                : staff.getNightExclusion() != null ? staff.getNightExclusion()
                : staff.getFairness().weight() > 0 && !staff.getFairness().nights() ? Staff.NIGHTS_NEVER : null;
        Double nightMean = nightLoads.isEmpty() ? null
                : round(nightLoads.values().stream().mapToDouble(Double::doubleValue).average().orElse(0));
        return new PersonStats(personId, round(target), round(credited), round(planned), accountBefore,
                round(accountBefore + planned + credited - target - charged), duties, nights, weekendsWorked.size(),
                weekendsOff, holidayDuties, unpopular, wishes, wishesMet, compRestPlanned, compRestEarned,
                balance - compRestPlanned + compRestEarned, singleDays, h.nights(), h.weekends(), h.holidays(),
                h.unpopular(), h.wishes(), h.wishesMet(), available, round(charged), round(average), a.complete(),
                round(a.maxWeekMinutes() / 60),
                round(staff.getTargetMinutes() / 60.0), round(staff.getScaledTargetMinutes() / 60.0),
                shares(byCategory, byArea, duties), nightLoad != null, nightReason,
                nightLoad == null ? null : round(nightLoad), nightMean, load(roster, 1, personId),
                load(roster, 2, personId), load(roster, 3, personId), closed == null ? null : round(closed),
                goal.restMinutes() == 0 ? null : round(goal.restMinutes() / 60.0),
                goal.restMinutes() == 0 ? null : round(goal.capMinutes() / 60.0), fallback == 0 ? null : fallback,
                freeDays ? round((christmasEveMinutes + newYearsEveMinutes) / 60.0) : null, openAfter,
                without == 0 ? null : without, earnedInMonth == 0 ? null : earnedInMonth,
                round(absenceMinutes / 60.0), expectedAbsence(history, personId, month, absenceMinutes / 60.0));
    }

    /** The person's load in one comparison (see {@link #comparisonLoads}), null when not compared. */
    private static Double load(Roster roster, int counter, String personId) {
        Double load = comparisonLoads(roster, counter).get(personId);
        return load == null ? null : round(load);
    }

    private static boolean previousWorked(Roster roster, String personId, YearMonth month) {
        LocalDate last = month.atDay(1).minusDays(1);
        return roster.getCells().stream().anyMatch(c -> !c.isInMonth() && c.getDate().equals(last)
                && c.getStaff().getId().equals(personId) && c.isWork());
    }

    /** The plan's shares of the person's duties per category and area (like a stored mix), or null without duties. */
    static app.dispofold.model.ShiftMix shares(Map<app.dispofold.model.ShiftCategory, Double> byCategory,
            Map<String, Double> byArea, int duties) {
        if (duties == 0) {
            return null;
        }
        byCategory.replaceAll((k, n) -> Math.round(n / duties * 1000) / 1000.0);
        byArea.replaceAll((k, n) -> Math.round(n / duties * 1000) / 1000.0);
        return new app.dispofold.model.ShiftMix(byCategory, byArea);
    }

    private static double round(double hours) {
        return Math.round(hours * 100) / 100.0;
    }

    /** The months before the planning month whose credited absence hours give the absences to expect. */
    static final int EXPECTED_ABSENCE_MONTHS = 12;

    /**
     * The absence hours to expect in the month beyond those already entered: the mean of the hours credited by absences
     * in the person's history months that have them (up to {@link #EXPECTED_ABSENCE_MONTHS} before the month; written
     * by an import or a month closing) minus the hours credited by the absences entered for the month, at least 0. Only
     * shown, the planning does not use it. Null without such a month.
     */
    static Double expectedAbsence(List<HistoryEntry> history, String personId, YearMonth month, double absent) {
        double sum = 0;
        int months = 0;
        for (HistoryEntry e : history) {
            if (e.personId().equals(personId) && e.absenceHours() != null) {
                YearMonth at = YearMonth.parse(e.month());
                if (at.isBefore(month) && !at.isBefore(month.minusMonths(EXPECTED_ABSENCE_MONTHS))) {
                    sum += e.absenceHours();
                    months++;
                }
            }
        }
        return months == 0 ? null : round(Math.max(0, sum / months - absent));
    }

    private static Rules rules(PlanningInput input) {
        return input.rules() != null ? input.rules() : Rules.defaults();
    }

    // Conversion

    public static List<PlanAssignment> assignments(Roster roster) {
        List<PlanAssignment> result = new ArrayList<>();
        for (DutyCell c : roster.getCells()) {
            if (c.isInMonth()) {
                result.add(new PlanAssignment(c.getStaff().getId(), c.getDate(),
                        c.isWork() ? c.getShift().getId() : null, c.isCompRest(), c.isPlannerPinned()));
            }
        }
        return result;
    }
}
