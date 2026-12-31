package app.dispofold.solver;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import app.dispofold.model.Absence;
import app.dispofold.model.AbsenceCredit;
import app.dispofold.model.Area;
import app.dispofold.model.AveragingPeriod;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Dataset;
import app.dispofold.model.DutyHistory;
import app.dispofold.model.DemandRule;
import app.dispofold.model.FamilyRule;
import app.dispofold.model.FixedAssignment;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.FreeDayHours;
import app.dispofold.model.Holiday;
import app.dispofold.model.NightDistribution;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PreviousDuty;
import app.dispofold.model.PriorityMode;
import app.dispofold.model.Restriction;
import app.dispofold.model.RestrictionKind;
import app.dispofold.model.Rules;
import app.dispofold.model.ShiftCategory;
import app.dispofold.model.ShiftMix;
import app.dispofold.model.ShiftType;
import app.dispofold.model.Wish;
import app.dispofold.planning.PlanningInput;

/** Turns a {@link PlanningInput} into a {@link Roster}. All lists are built in a stable order. */
public final class RosterBuilder {

    private final PlanningInput input;
    private final boolean exact;
    private final boolean gapsOnly;
    private final Dataset dataset;
    private final Period period;
    private final Rules rules;
    private final YearMonth month;
    private final Set<LocalDate> holidays = new HashSet<>();
    /**
     * Shifts below this share of their area's duties in the history are only planned by hand (as on request) where a
     * usual shift of their area covers their demand.
     */
    static final double BY_HAND_SHARE = 0.01;
    /** For each day of the month the shifts only planned by hand; see {@link #BY_HAND_SHARE}. */
    private Map<LocalDate, Set<String>> byHand = Map.of();
    private final Set<LocalDate> withoutTarget;
    private final Map<String, ShiftOption> options = new LinkedHashMap<>();
    private final ShiftOption compRest = ShiftOption.compRest();
    private final TimeLine timeLine;

    /** A roster to solve: assignments that break the value ranges are dropped unless pinned. */
    public RosterBuilder(PlanningInput input) {
        this(input, false);
    }

    /**
     * @param exact keep every given assignment as it is, also where it breaks a rule, so that an analysis
     *        shows exactly the roster the planners see
     */
    public RosterBuilder(PlanningInput input, boolean exact) {
        this(input, exact, false);
    }

    /**
     * @param gapsOnly a roster to fill gaps only: every given duty and compensatory rest day is pinned for this
     *        roster (not as fixed by planners), the free cells cannot take compensatory rest
     */
    public RosterBuilder(PlanningInput input, boolean exact, boolean gapsOnly) {
        this.input = input;
        this.exact = exact;
        this.gapsOnly = gapsOnly;
        this.dataset = input.dataset();
        this.period = input.period();
        this.rules = input.rules() != null ? input.rules() : Rules.defaults();
        this.month = period.month();
        this.timeLine = new TimeLine(
                ZoneId.of(rules.timeZone() != null ? rules.timeZone() : Rules.DEFAULT_TIME_ZONE));
        for (Holiday h : list(dataset.holidays())) {
            holidays.add(h.date());
        }
        this.withoutTarget = withoutTarget(holidays, rules, month);
        for (ShiftType s : list(dataset.shifts())) {
            options.put(s.id(), option(s, rules));
        }
    }

    public Roster build() {
        List<Staff> staff = new ArrayList<>();
        List<DutyCell> cells = new ArrayList<>();
        Map<String, AbsenceType> absenceTypes = new HashMap<>();
        for (AbsenceType t : list(dataset.absenceTypes())) {
            absenceTypes.put(t.code(), t);
        }
        Map<String, Absence> absences = new HashMap<>();
        for (Absence a : list(period.absences())) {
            absences.putIfAbsent(key(a.personId(), a.date()), a);
        }
        // With the absences of the neighbouring months, for the free days inside an absence at the month boundary.
        Map<String, Absence> around = new HashMap<>(absences);
        for (Period q : list(dataset.periods())) {
            for (Absence a : list(q.absences())) {
                if (!YearMonth.from(a.date()).equals(month)) {
                    around.putIfAbsent(key(a.personId(), a.date()), a);
                }
            }
        }
        Map<String, FixedAssignment> fixed = new HashMap<>();
        for (FixedAssignment a : list(period.fixed())) {
            fixed.putIfAbsent(key(a.personId(), a.date()), a);
        }
        Map<String, PlanAssignment> assignments = new HashMap<>();
        for (PlanAssignment a : list(input.assignments())) {
            assignments.putIfAbsent(key(a.personId(), a.date()), a);
        }
        Map<String, List<PreviousDuty>> previous = groupByPerson(list(period.previousDuties()), PreviousDuty::personId);
        Map<String, List<Restriction>> restrictions = groupByPerson(list(dataset.restrictions()),
                Restriction::personId);
        Map<String, List<Wish>> wishes = groupByPerson(list(period.wishes()), Wish::personId);
        Map<String, List<HistoryEntry>> history = groupByPerson(list(dataset.history()), HistoryEntry::personId);

        List<DemandSegment> segments = segments();
        byHand = byHand(segments);
        List<Person> people = new ArrayList<>(list(dataset.people()));
        people.sort(Comparator.comparing(Person::id));
        Map<String, List<Integer>> places = places(people);
        for (Person p : people) {
            List<Wish> counted = countedWishes(wishes.getOrDefault(p.id(), List.of()), rules.maxWishesPerPerson());
            int preEnteredCompRest = 0;
            for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
                Absence a = absences.get(key(p.id(), d));
                if (a != null && absenceTypes.containsKey(a.typeCode())
                        && absenceTypes.get(a.typeCode()).compensatoryRest()) {
                    preEnteredCompRest++;
                }
            }
            List<HistoryEntry> own = history.getOrDefault(p.id(), List.of());
            int balance = compRestBefore(month, p, own);
            List<PreviousDuty> before = previous.getOrDefault(p.id(), List.of());
            List<Restriction> ownRestrictions = restrictions.getOrDefault(p.id(), List.of());
            Staff s = staff(p, own, counted.size(), Math.max(0, balance - preEnteredCompRest),
                    available(p, absences), previousCounts(before));
            nights(s, p, ownRestrictions);
            unusual(s, p);
            order(s, p, places);
            s.setNightWindow(nightWindow(own, month, rules.nightMixWindow()));
            s.setNightMixTolerance(rules.nightMixSlack());
            s.setNightMixFloor(rules.nightMixMakesUp());
            s.setTargetToleranceMinutes(rules.targetTolerance() * 60);
            staff.add(s);
            List<DutyCell> previousCells = previousCells(s, before);
            // a previous duty that reaches into the first day of the month
            previousCells.forEach(c -> c.setNextDayProtected(c.getDate().plusDays(1).equals(month.atDay(1))
                    && nextDayProtected(p, c.getDate(), around, absenceTypes)));
            cells.addAll(previousCells);
            cells.addAll(monthCells(p, s, ownRestrictions, counted, absences, around,
                    absenceTypes, fixed, assignments));
        }
        cells.forEach(c -> c.setTimes(timeLine));
        outsideMinutes();
        scaleTargets(staff, cells, segments);
        sortForConstruction(cells, staff.size());
        List<ShiftOption> all = new ArrayList<>(options.values());
        all.add(compRest);
        return new Roster(month, timeLine, staff, all, segments, weeks(), cells,
                ConstraintCatalog.overrides(rules.weights()));
    }

    /**
     * When the demand needs less work than the people's targets add up to, each person's scored target shrinks by
     * the same share: credited days (absences) stay, the rest of the target (the work part) is multiplied by
     * demand / sum of work parts. The demand is the minimum staffing of all segments in person minutes, fixed
     * before solving. Without this, the solver could not reach the targets anyway (overstaffing is medium) and
     * would spend the soft score on evening out who stays how far below target instead of on blocks and rest.
     * People who cannot work their share (restrictions, few allowed shifts) are not modelled: the squared target
     * rule spreads the rest evenly over the others, and the hard cap on the real target bounds it.
     */
    static void scaleTargets(List<Staff> staff, List<DutyCell> cells, List<DemandSegment> segments) {
        long demand = 0;
        for (DemandSegment s : segments) {
            demand += s.required() * s.minutes();
        }
        // Duties of volunteers cover seats: the regular people need that much less work. Only what lies in a segment of
        // the duty's area counts, and per minute no more than the seats still open after the regular people who are
        // set there. A volunteer's range is empty, so every duty of one in the plan stays as it is, pinned or not.
        List<DutyCell> volunteered = cells.stream()
                .filter(c -> c.isInMonth() && c.isWork() && c.getStaff().isVolunteer()).toList();
        List<DutyCell> regular = cells.stream()
                .filter(c -> c.isInMonth() && c.isPinned() && c.isWork() && !c.getStaff().isVolunteer()).toList();
        for (DemandSegment s : segments) {
            List<long[]> inside = new ArrayList<>();
            TreeSet<Long> points = new TreeSet<>();
            for (DutyCell c : volunteered) {
                inside.add(overlap(s, c, 1));
            }
            for (DutyCell c : regular) {
                inside.add(overlap(s, c, 0));
            }
            inside.removeIf(i -> i == null);
            inside.forEach(i -> { points.add(i[0]); points.add(i[1]); });
            Long previous = null;
            for (long p : points) {
                if (previous != null) {
                    long from = previous;
                    long volunteers = inside.stream().filter(i -> i[2] == 1 && i[0] <= from && i[1] >= p).count();
                    long regulars = inside.stream().filter(i -> i[2] == 0 && i[0] <= from && i[1] >= p).count();
                    demand -= Math.min(volunteers, Math.max(0, s.required() - regulars)) * (p - from);
                }
                previous = p;
            }
        }
        demand = Math.max(0, demand);
        // Credited: absences of the month and the open compensatory rest days the plan is expected to give.
        Map<Staff, Long> credited = new HashMap<>();
        for (DutyCell c : cells) {
            if (c.isInMonth() && c.isPinned() && !c.isWork()) {
                credited.merge(c.getStaff(), (long) c.getCountedMinutes(), Long::sum);
            }
        }
        for (Staff s : staff) {
            credited.merge(s, (long) s.getCompRestBalance() * s.getCreditMinutes(), Long::sum);
        }
        long work = 0;
        for (Staff s : staff) {
            work += Math.max(0, s.getTargetMinutes() - credited.getOrDefault(s, 0L));
        }
        if (work <= demand) {
            return;
        }
        double share = (double) demand / work;
        for (Staff s : staff) {
            long credit = credited.getOrDefault(s, 0L);
            long part = Math.max(0, s.getTargetMinutes() - credit);
            s.setScaledTargetMinutes((int) Math.min(s.getTargetMinutes(), credit + Math.round(part * share)));
        }
    }

    /** The part of a duty inside a demand segment of its area as {from, to, kind}; null when there is none. */
    private static long[] overlap(DemandSegment s, DutyCell c, long kind) {
        long from = Math.max(s.start(), c.getStart());
        long to = Math.min(s.end(), c.getEnd());
        return s.areaId().equals(c.getAreaId()) && to > from ? new long[] { from, to, kind } : null;
    }

    /**
     * The construction heuristic fills cells in list order. Day by day, with the order of people rotated every
     * day, so that the first people in the list do not take all duties of the month.
     */
    private static void sortForConstruction(List<DutyCell> cells, int people) {
        Map<Staff, Integer> index = new HashMap<>();
        for (DutyCell c : cells) {
            index.putIfAbsent(c.getStaff(), index.size());
        }
        int step = Math.max(1, people / 3);
        cells.sort(Comparator.comparing(DutyCell::getDate)
                .thenComparingInt(c -> Math.floorMod(index.get(c.getStaff()) - (int) c.getDay() * step, people)));
    }

    // Staff

    /** Hours of a limit as minutes, at most {@link Rules#MAX_HOURS} (rules saved before that bound held any number). */
    private static int minutes(double hours) {
        return (int) Math.round(Math.min(hours, Rules.MAX_HOURS) * 60);
    }

    /** The month limit of a volunteer: none (no target to derive it from). */
    private static final int NO_MONTH_LIMIT = 10_000_000;

    private Staff staff(Person p, List<HistoryEntry> history, int wishCount, int compRestBalance, int available,
            Map<String, Integer> previousCounts) {
        // a volunteer has no target: no credit of absences, no goal, no limit of the month derived from it
        int credit = p.volunteer() ? 0 : (int) Math.round(p.weeklyHours() / 5 * 60);
        AccountGoal goal = p.volunteer() ? new AccountGoal(RosterBuilder.accountBefore(month, p, history), 0,
                NO_MONTH_LIMIT, 0, 0) : AccountGoal.of(rules, month, p, history, credit * workdays(p));
        int target = goal.goalMinutes();
        Staff.Limits limits = new Staff.Limits(
                minutes(rules.minDailyRestHours() >= Rules.MIN_DAILY_REST_HOURS ? rules.minDailyRestHours()
                        : Rules.MIN_DAILY_REST_HOURS),
                minutes(rules.minWeeklyRestHours()), minutes(rules.maxDutyHours()),
                minutes(rules.maxWeekHours()), rules.minBlock(), rules.maxBlock(),
                goal.limitMinutes(),
                rules.freeSundays() == 0 ? Integer.MAX_VALUE : Math.max(0, sundays() - rules.freeSundays()),
                rules.nightRest(), rules.dayToNight(), rules.nightMin(), rules.nightMax());
        Staff.History h = history(history, month, rules.historyMonths());
        boolean nights = false;
        boolean unpopular = false;
        for (ShiftOption o : options.values()) {
            // a resting shift is none to share: nobody gets a new duty on it
            if (!o.isResting() && list(p.areaIds()).contains(o.getAreaId())) {
                nights |= o.isNight();
                unpopular |= o.isUnpopular();
            }
        }
        Staff.Fairness fairness = p.volunteer() ? Staff.Fairness.NONE : Staff.Fairness.of(p.weeklyHours(),
                available == 0 ? 0 : available + h.months() * MONTH_DAYS, nights, unpopular);
        Staff staff = new Staff(p.id(), p.volunteer() ? 0 : p.weeklyHours(), Set.copyOf(list(p.areaIds())), credit,
                target, compRestBalance, limits, h, wishCount, fairness, average(p, history),
                previousCounts);
        staff.setVolunteer(p.volunteer());
        return staff;
    }

    /**
     * The shifts of the person's areas that are unusual for the person (rules personShifts and personLengths): not
     * worked in the recent months of the history (Rules#habitMonths, see DutyHistory#recent; only shifts with a share
     * in the history, see ShiftType#usage), or in a length class with less than Rules#usualLengthPercent of the
     * person's duties in them (a single substitution does not make a length usual); such a rare length costs half of
     * one not worked in those months (Staff#lengthCost). A whole history too
     * short to tell (below DutyHistory#MIN_DUTIES, for example after an entry) gives only the lengths in a class
     * above the longest the person worked in it: nobody gets a longer duty than so far unless needed. Only with a
     * weight above 0, so without a history or a weight nothing changes for the solver. Lengths set for the person
     * (Person#usualLengths) replace what the history says about lengths, with or without a history: every other class
     * is new, none rare; the shifts stay from the history.
     */
    void unusual(Staff s, Person p) {
        if (p.usualLengths() != null && !p.usualLengths().isEmpty()) {
            usualSet(s, p);
            return;
        }
        if (p.dutyHistory() == null) {
            return;
        }
        DutyHistory whole = p.dutyHistory();
        if (whole.duties() == 0) {
            return;
        }
        // the whole history decides whether it tells, the recent months what is usual
        boolean telling = whole.telling();
        DutyHistory h = telling ? whole.recent(month, rules.habitWindow()) : whole;
        boolean byShift = ConstraintCatalog.weight(ConstraintCatalog.get(ConstraintCatalog.PERSON_SHIFTS),
                rules.weights()) > 0;
        boolean byLength = ConstraintCatalog.weight(ConstraintCatalog.get(ConstraintCatalog.PERSON_LENGTHS),
                rules.weights()) > 0;
        // a telling history: only a length with a share of the recent duties is usual; a short one: every length
        Set<Integer> classes = h.lengthClasses(telling ? rules.usualLengthShare() : 0);
        Set<Integer> worked = h.lengthClasses(0);
        int longest = classes.stream().mapToInt(Integer::intValue).max().orElse(-1);
        // a shift without a share in the history (made by hand after the import) is new to everybody: not unusual
        Set<String> usage = new HashSet<>();
        for (ShiftType t : list(dataset.shifts())) {
            if (t.usage() != null) {
                usage.add(t.id());
            }
        }
        Set<String> shifts = new HashSet<>();
        Set<String> lengths = new HashSet<>();
        Set<String> rare = new HashSet<>();
        for (ShiftOption o : options.values()) {
            if (list(p.areaIds()).contains(o.getAreaId())) {
                if (byShift && telling && h.shiftsOrEmpty().getOrDefault(o.getId(), 0) == 0
                        && usage.contains(o.getId())) {
                    shifts.add(o.getId());
                }
                int length = DutyHistory.lengthClass(o.getDurationMinutes());
                if (byLength && (telling ? !classes.contains(length) : length > longest)) {
                    lengths.add(o.getId());
                    if (telling && worked.contains(length)) {
                        rare.add(o.getId());
                    }
                }
            }
        }
        s.setUnusual(Set.copyOf(shifts), Set.copyOf(lengths), Set.copyOf(rare));
    }

    /**
     * The places in the order of each area (Person#areaPriority) that people employed in the month have, ascending;
     * people without one are the last ({@link Integer#MAX_VALUE}). Only areas with an order of at least two groups.
     */
    private Map<String, List<Integer>> places(List<Person> people) {
        Map<String, TreeSet<Integer>> places = new HashMap<>();
        for (Person p : people) {
            if (month.atDay(1).datesUntil(month.plusMonths(1).atDay(1)).anyMatch(p::employedOn)) {
                for (String area : list(p.areaIds())) {
                    places.computeIfAbsent(area, a -> new TreeSet<>()).add(place(p, area));
                }
            }
        }
        Map<String, List<Integer>> orders = new HashMap<>();
        places.forEach((area, groups) -> {
            if (groups.size() > 1) {
                orders.put(area, List.copyOf(groups));
            }
        });
        return orders;
    }

    private static int place(Person p, String area) {
        return p.areaPriority() == null ? Integer.MAX_VALUE : p.areaPriority().getOrDefault(area, Integer.MAX_VALUE);
    }

    /** The person's place in the orders of their areas, by how each counts (rules areaPriority, areaPriorityFirst). */
    private void order(Staff s, Person p, Map<String, List<Integer>> places) {
        Map<String, Integer> shares = new HashMap<>();
        Map<String, Integer> strict = new HashMap<>();
        for (Area a : list(dataset.areas())) {
            List<Integer> groups = places.get(a.id());
            int group = groups == null ? -1 : groups.indexOf(place(p, a.id()));
            if (group > 0 && list(p.areaIds()).contains(a.id())) {
                if (a.priorityMode() == PriorityMode.HARD) {
                    strict.put(a.id(), group);
                } else {
                    shares.put(a.id(), Staff.LAST_GROUP * group / (groups.size() - 1));
                }
            }
        }
        s.setOrder(Map.copyOf(shares), Map.copyOf(strict));
    }

    /** {@link #unusual} with the lengths set for the person: the shifts as the history says, the lengths as set. */
    private void usualSet(Staff s, Person p) {
        Set<String> shifts = Set.of();
        if (p.dutyHistory() != null && p.dutyHistory().duties() > 0) {
            unusual(s, p.withUsualLengths(null));
            shifts = s.getUnusualShifts();
        }
        Set<String> lengths = new HashSet<>();
        if (ConstraintCatalog.weight(ConstraintCatalog.get(ConstraintCatalog.PERSON_LENGTHS), rules.weights()) > 0) {
            for (ShiftOption o : options.values()) {
                int length = DutyHistory.lengthClass(o.getDurationMinutes());
                if (list(p.areaIds()).contains(o.getAreaId())
                        && !p.usualLengths().contains(DutyHistory.LENGTH_BOUNDS.get(length))) {
                    lengths.add(o.getId());
                }
            }
        }
        s.setUnusual(shifts, Set.copyOf(lengths), Set.of());
        s.setLengthsSet(true);
    }

    /**
     * The usual mix the rules see and the night pool. In EVEN, and in both modes for a person who never does nights,
     * the night share of the category mix is left out and the other shares are scaled to sum to 1; they then apply to
     * the duties that are not nights. A person who never does nights is out of the night comparison in both modes; in
     * HABIT so is a person with a category mix.
     */
    void nights(Staff s, Person p, List<Restriction> restrictions) {
        ShiftMix mix = p.shiftMix();
        boolean even = rules.nightMode() == NightDistribution.EVEN;
        boolean never = neverNights(p, restrictions);
        boolean outside = even || never;
        if (outside && mix != null && mix.categoriesOrEmpty().containsKey(ShiftCategory.NIGHT)) {
            Map<ShiftCategory, Double> rest = new LinkedHashMap<>(mix.categoriesOrEmpty());
            rest.remove(ShiftCategory.NIGHT);
            double sum = rest.values().stream().mapToDouble(Double::doubleValue).sum();
            if (sum > 0) {
                rest.replaceAll((k, v) -> v / sum);
            } else {
                rest.clear();
            }
            mix = new ShiftMix(rest, mix.areas());
        }
        s.setMix(mix);
        s.setNightsOutsideMix(outside);
        if (never) {
            s.setNightExclusion(Staff.NIGHTS_NEVER);
        } else if (!even && s.hasCategoryMix()) {
            s.setNightExclusion(Staff.NIGHTS_MIX);
        }
    }

    /**
     * The person never does nights: a NEVER restriction for every day of the week and the whole month covers each
     * night shift of the person's areas that does not rest (by category or shift by shift), or a family rule "keine
     * Nacht" covers all weekdays 1 to 7 (as the rule family, a rule without weekdays applies on no day).
     */
    boolean neverNights(Person p, List<Restriction> restrictions) {
        for (FamilyRule r : list(p.familyRules())) {
            if (r.noNights() && r.weekdays() != null && r.weekdays().containsAll(List.of(1, 2, 3, 4, 5, 6, 7))) {
                return true;
            }
        }
        Set<String> never = new HashSet<>();
        for (Restriction r : restrictions) {
            if (r.kind() == RestrictionKind.NEVER && r.weekday() == 0 && r.appliesOn(month.atDay(1))
                    && r.appliesOn(month.atEndOfMonth())) {
                for (ShiftOption o : options.values()) {
                    if (o.getId().equals(r.shiftId()) || (r.shiftId() == null && o.getCategory() == r.category())) {
                        never.add(o.getId());
                    }
                }
            }
        }
        return options.values().stream()
                .filter(o -> o.isNight() && !o.isResting() && list(p.areaIds()).contains(o.getAreaId()))
                .noneMatch(o -> !never.contains(o.getId()));
    }

    /** Sundays of the month. */
    int sundays() {
        int n = 0;
        for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
            n += d.getDayOfWeek() == DayOfWeek.SUNDAY ? 1 : 0;
        }
        return n;
    }

    /** Average length of a month in days. */
    static final double MONTH_DAYS = 365.25 / 12;

    /**
     * Hours account at the start of the month: the account after the previous month from the history (an imported
     * actual value wins over a closed plan, see the store), else the person's account of the import.
     */
    static double accountBefore(YearMonth month, Person p, List<HistoryEntry> history) {
        String previous = month.minusMonths(1).toString();
        return history.stream().filter(e -> p.id().equals(e.personId()) && previous.equals(e.month())
                && e.hoursAccountAfter() != null).map(HistoryEntry::hoursAccountAfter).findFirst()
                .orElse(p.hoursAccount());
    }

    /** Open compensatory rest days at the start of the month, like {@link #accountBefore}. */
    static int compRestBefore(YearMonth month, Person p, List<HistoryEntry> history) {
        String previous = month.minusMonths(1).toString();
        return history.stream().filter(e -> p.id().equals(e.personId()) && previous.equals(e.month())
                && e.compRestBalanceAfter() != null).map(HistoryEntry::compRestBalanceAfter).findFirst()
                .orElse(p.compRestBalance());
    }

    /** Days of the month the person is employed and not absent. */
    private int available(Person p, Map<String, Absence> absences) {
        int n = 0;
        for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
            if (p.employedOn(d) && !absences.containsKey(key(p.id(), d))) {
                n++;
            }
        }
        return n;
    }

    /** Duties of the previous month per area and per area and category, for variety across months. */
    private Map<String, Integer> previousCounts(List<PreviousDuty> duties) {
        Map<String, Integer> counts = new HashMap<>();
        for (PreviousDuty d : duties) {
            ShiftOption o = options.get(d.shiftId());
            if (o != null && YearMonth.from(d.date()).equals(month.minusMonths(1))) {
                counts.merge(o.getAreaId(), 1, Integer::sum);
                counts.merge(Staff.varietyKey(o), 1, Integer::sum);
            }
        }
        return counts;
    }

    /**
     * Worked hours of the history months inside the averaging period. The rule is hard when the history covers
     * the whole period before this month, otherwise the average is only shown. The person's own limit per week is
     * the weekly hours plus the tolerance, at most the rules' maximum; a history month with its own weekly hours
     * counts with them, the others and this month with the person's weekly hours; the months are weighted by their
     * weeks. A person without weekly hours has the maximum.
     *
     * <p>Calendar half-year: the months of the half-year before this month, each with its days / 7 weeks; complete
     * when all of them are in the history (in January and July always). Rolling: the months of the last
     * {@code averagingWeeks} weeks, each history month with 365.25 / 12 / 7 weeks.
     */
    private Staff.Average average(Person p, List<HistoryEntry> history) {
        boolean halfYear = rules.averaging() == AveragingPeriod.HALF_YEAR;
        YearMonth first = halfYear ? YearMonth.of(month.getYear(), month.getMonthValue() <= 6 ? 1 : 7)
                : month.minusMonths((int) Math.round(rules.averagingWeeks() * 7 / MONTH_DAYS) - 1);
        int months = (int) first.until(month, java.time.temporal.ChronoUnit.MONTHS);
        long minutes = 0;
        int found = 0;
        double weeks = month.lengthOfMonth() / 7.0;
        double allowed = ownLimit(p.volunteer() ? 0 : p.weeklyHours()) * weeks;
        for (HistoryEntry e : history) {
            YearMonth m = YearMonth.parse(e.month());
            if (m.isBefore(month) && !m.isBefore(first)) {
                double w = halfYear ? m.lengthOfMonth() / 7.0 : MONTH_DAYS / 7;
                minutes += Math.round(e.hours() * 60);
                found++;
                weeks += w;
                allowed += ownLimit(p.volunteer() ? 0 : e.weeklyHours() != null ? e.weeklyHours() : p.weeklyHours()) * w;
            }
        }
        boolean complete = halfYear ? found >= months : months > 0 && found >= months;
        return new Staff.Average(minutes, weeks, complete, allowed / weeks);
    }

    /** The average limit in minutes per week for these weekly hours. */
    double ownLimit(double weeklyHours) {
        double max = Math.round(rules.maxAverageWeekHours() * 60);
        return weeklyHours > 0 ? Math.min(max, weeklyHours * 60 * (1 + rules.averageTolerance() / 100)) : max;
    }

    static Staff.History history(List<HistoryEntry> entries, YearMonth month, int months) {
        int nights = 0, weekends = 0, hol = 0, unpopular = 0, wishes = 0, met = 0, counted = 0;
        for (HistoryEntry e : entries) {
            YearMonth m = YearMonth.parse(e.month());
            if (m.isBefore(month) && !m.isBefore(month.minusMonths(months))) {
                nights += e.nights();
                weekends += e.weekendsWorked();
                hol += e.holidays();
                unpopular += e.unpopular();
                wishes += e.wishes();
                met += e.wishesMet();
                counted++;
            }
        }
        return new Staff.History(nights, weekends, hol, unpopular, wishes, met, counted);
    }

    /** Nights and worked minutes of the history months in the window of the usual night share before this month. */
    static Staff.NightWindow nightWindow(List<HistoryEntry> entries, YearMonth month, int months) {
        int found = 0, nights = 0;
        long minutes = 0;
        for (HistoryEntry e : entries) {
            YearMonth m = YearMonth.parse(e.month());
            if (m.isBefore(month) && !m.isBefore(month.minusMonths(months - 1L))) {
                found++;
                nights += e.nights();
                minutes += Math.round(e.hours() * 60);
            }
        }
        return found == 0 ? Staff.NightWindow.NONE : new Staff.NightWindow(found, nights, minutes);
    }

    /** The first {@code max} wishes by date. */
    static List<Wish> countedWishes(List<Wish> wishes, int max) {
        List<Wish> sorted = new ArrayList<>(wishes);
        sorted.sort(Comparator.comparing(Wish::date));
        return sorted.subList(0, Math.min(Math.max(0, max), sorted.size()));
    }

    /**
     * The days that have no target from Monday to Friday: the public holidays and, where the rules make them free days
     * in the month, 24 and 31 December.
     */
    static Set<LocalDate> withoutTarget(Set<LocalDate> holidays, Rules rules, YearMonth month) {
        if (month.getMonthValue() != 12 || !rules.christmasEveNewYearsEveFree(month)) {
            return holidays;
        }
        Set<LocalDate> days = new HashSet<>(holidays);
        days.add(month.atDay(24));
        days.add(month.atDay(31));
        return days;
    }

    /** Monday to Friday that are not public holidays. */
    static int workdays(YearMonth month, Set<LocalDate> holidays) {
        return workdays(month, holidays, null);
    }

    /** Workdays of the person's employment in this month (the target is pro rata). */
    int workdays(Person p) {
        return workdays(month, withoutTarget, p);
    }

    static int workdays(YearMonth month, Set<LocalDate> holidays, Person p) {
        int n = 0;
        for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
            if (d.getDayOfWeek().getValue() <= 5 && !holidays.contains(d) && (p == null || p.employedOn(d))) {
                n++;
            }
        }
        return n;
    }

    // Cells

    private List<DutyCell> previousCells(Staff s, List<PreviousDuty> duties) {
        Map<LocalDate, DutyCell> byDate = new java.util.TreeMap<>();
        // Rest, weekly rules, blocks and rotation look back at most to the Monday of the first week or a week.
        LocalDate first = month.atDay(1);
        LocalDate from = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        from = from.isBefore(first.minusDays(7)) ? from : first.minusDays(7);
        for (PreviousDuty d : duties) {
            ShiftOption o = options.get(d.shiftId());
            if (o == null || !d.date().isBefore(first) || d.date().isBefore(from) || byDate.containsKey(d.date())) {
                continue;
            }
            DutyCell c = new DutyCell(s, d.date(), false, List.of(o));
            c.setShift(o);
            c.setPinned(true);
            if (d.date().equals(first.minusDays(1)) && d.date().getDayOfWeek() == DayOfWeek.SATURDAY) {
                c.setWeekend(d.date().toEpochDay());
            }
            byDate.put(d.date(), c);
        }
        return new ArrayList<>(byDate.values());
    }

    private List<DutyCell> monthCells(Person p, Staff s, List<Restriction> restrictions, List<Wish> wishes,
            Map<String, Absence> absences, Map<String, Absence> around, Map<String, AbsenceType> absenceTypes,
            Map<String, FixedAssignment> fixed, Map<String, PlanAssignment> assignments) {
        List<DutyCell> result = new ArrayList<>();
        FreeDays.Taken freeDays = FreeDays.take(FreeDays.before(month, p.id(), list(dataset.history())),
                FreeDays.days(p.id(), period, absenceTypes));
        for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
            int weekday = d.getDayOfWeek().getValue();
            Set<String> never = new HashSet<>();
            Set<String> onRequest = new HashSet<>();
            for (Restriction r : restrictions) {
                if (r.appliesOn(d)) {
                    Set<String> target = r.kind() == RestrictionKind.NEVER ? never : onRequest;
                    if (r.shiftId() != null) {
                        target.add(r.shiftId());
                    } else {
                        options.values().stream().filter(o -> o.getCategory() == r.category())
                                .forEach(o -> target.add(o.getId()));
                    }
                }
            }
            // a shift almost never worked in the history is on request for everybody where a usual one covers its
            // demand
            Set<String> rare = new HashSet<>(byHand.getOrDefault(d, Set.of()));
            rare.removeAll(onRequest);
            onRequest.addAll(rare);
            // The solver never chooses a duty that is restricted or only on request; planners may set the latter.
            // Nor one on a resting shift, which nobody may set any more.
            List<ShiftOption> range = new ArrayList<>();
            for (ShiftOption o : options.values()) {
                if (s.getAreaIds().contains(o.getAreaId()) && !never.contains(o.getId())
                        && !onRequest.contains(o.getId()) && !o.isResting()) {
                    range.add(o);
                }
            }
            // a volunteer is never planned automatically: duties come only by hand or fixed
            if (p.volunteer()) {
                range.clear();
            }
            // nor one that reaches into a day protected as a whole calendar day
            boolean nextDayProtected = nextDayProtected(p, d, around, absenceTypes);
            if (nextDayProtected) {
                range.removeIf(o -> o.getStartMinute() + o.getDurationMinutes() > 24 * 60);
            }
            // (not for a volunteer: the solver chooses nothing for one; a rest day set by hand is checked against
            // the real balance)
            if (s.getCompRestBalance() > 0 && !p.volunteer()) {
                range.add(compRest);
            }
            DutyCell c = new DutyCell(s, d, true, range);
            c.setNextDayProtected(nextDayProtected);
            // as the types of compensatory rest protect the whole day (no such type: as by the default)
            c.setCompRestProtects(absenceTypes.values().stream().filter(AbsenceType::compensatoryRest)
                    .noneMatch(t -> !t.protectsWholeDay()));
            c.setOutsideEmployment(!p.employedOn(d));
            c.setNever(Set.copyOf(never));
            c.setOnRequest(Set.copyOf(onRequest));
            c.setRareByHand(Set.copyOf(rare));
            c.setHoliday(holidays.contains(d));
            c.setWorkday(weekday <= 5 && !withoutTarget.contains(d));
            c.setMonthEnd(d.equals(month.atEndOfMonth()));
            // A weekend that starts in the previous month counts with the previous duties; one that ends in the
            // next month is not known yet.
            if (weekday == 6 && d.plusDays(1).getMonth() == d.getMonth()) {
                c.setWeekend(d.toEpochDay());
            } else if (weekday == 7) {
                c.setWeekend(d.toEpochDay() - 1);
            }
            LocalDate date = d;
            c.setWishes(wishes.stream().filter(w -> w.date().equals(date)).toList());
            family(c, list(p.familyRules()), weekday);

            Absence absence = absences.get(key(p.id(), d));
            if (absence != null) {
                AbsenceType type = absenceTypes.get(absence.typeCode());
                c.setAbsence(absence.typeCode(), type != null && type.reducesTarget());
                // the planned duty's hours where the data has the duty the absence replaced, else weekly hours / 5
                if (type != null && type.reducesTarget() && type.creditKind() == AbsenceCredit.PLANNED_DUTY) {
                    if (absence.replacedHours() != null) {
                        c.setAbsenceMinutes((int) Math.round(absence.replacedHours() * 60));
                    } else {
                        c.setCreditFallback(true);
                    }
                }
                // the oldest open day off for 24 or 31 December, in its hours; nothing when none is open
                if (type != null && type.reducesTarget() && type.creditKind() == AbsenceCredit.FREE_DAY_HOURS) {
                    FreeDayHours open = freeDays.byDay().get(d);
                    c.setAbsenceMinutes(open == null ? 0 : (int) Math.round(open.hours() * 60));
                }
            }
            c.setInsideAbsence(insideAbsence(p, d, around, absenceTypes));
            FixedAssignment fix = fixed.get(key(p.id(), d));
            PlanAssignment assignment = assignments.get(key(p.id(), d));
            ShiftOption given = assignment == null ? null
                    : assignment.compRest() ? compRest
                    : assignment.shiftId() == null ? null : options.get(assignment.shiftId());
            if (assignment != null && assignment.pinned()) {
                // A cell pinned by planners wins over the period's fixed duty.
                pin(c, given);
                c.setPlannerPinned(true);
                missing(c, assignment.compRest() ? null : assignment.shiftId());
            } else if (fix != null) {
                pin(c, fix.shiftId() == null ? null : options.get(fix.shiftId()));
                c.setPlannerPinned(true);
                missing(c, fix.shiftId());
            } else if (exact && given != null) {
                if (!range.contains(given)) {
                    range.add(given);
                }
                c.setShift(given);
            } else if (absence != null || !p.employedOn(d) || c.isInsideAbsence()) {
                // also when filling gaps: a duty on a day that got an absence since leaves, its demand is a gap
                pin(c, null);
            } else if (given != null && (gapsOnly || p.volunteer() || given.isResting())) {
                // a volunteer's range is empty: a duty of one in the plan stays, whether or not it was pinned; so does
                // a duty on a resting shift, which is in no range
                pin(c, given);
            } else if (given != null && range.contains(given)) {
                c.setShift(given);
            }
            if (gapsOnly && !c.isPinned()) {
                range.remove(compRest);
            }
            result.add(c);
        }
        return result;
    }

    /**
     * The day after this one is protected as a whole calendar day: it has an absence of a type that protects the whole
     * day (also in the next month when the data has it), or the person is employed on this day but not on the next.
     */
    private static boolean nextDayProtected(Person p, LocalDate d, Map<String, Absence> around,
            Map<String, AbsenceType> types) {
        LocalDate next = d.plusDays(1);
        if (p.employedOn(d) && !p.employedOn(next)) {
            return true;
        }
        Absence a = around.get(key(p.id(), next));
        AbsenceType type = a == null ? null : types.get(a.typeCode());
        return type != null && type.protectsWholeDay();
    }

    /**
     * A holiday, Saturday or Sunday without an absence is free when the nearest workday before it and the nearest
     * workday after it both have an absence that lowers the target (any such types). A holiday from Monday to
     * Friday is also free when every other workday of its calendar week inside the employment (at least one) has
     * such an absence. Absences of the neighbouring months count when the data has them; without them the day is
     * not free. Where the rules make 24 and 31 December free days, they count as holidays here.
     */
    boolean insideAbsence(Person p, LocalDate d, Map<String, Absence> around, Map<String, AbsenceType> types) {
        if (!rules.freeDaysInsideAbsence() || isWorkday(d) || around.containsKey(key(p.id(), d))) {
            return false;
        }
        if (lowersTarget(p, nearestWorkday(d, -1), around, types)
                && lowersTarget(p, nearestWorkday(d, 1), around, types)) {
            return true;
        }
        if (d.getDayOfWeek().getValue() > 5) {
            return false;
        }
        int covered = 0;
        for (LocalDate w = d.with(DayOfWeek.MONDAY); w.getDayOfWeek().getValue() <= 5; w = w.plusDays(1)) {
            if (isWorkday(w) && p.employedOn(w)) {
                if (!lowersTarget(p, w, around, types)) {
                    return false;
                }
                covered++;
            }
        }
        return covered > 0;
    }

    /** Monday to Friday, no public holiday, and not 24 or 31 December where the rules make them free days. */
    private boolean isWorkday(LocalDate d) {
        return d.getDayOfWeek().getValue() <= 5 && !holidays.contains(d)
                && !(d.getMonthValue() == 12 && (d.getDayOfMonth() == 24 || d.getDayOfMonth() == 31)
                        && rules.christmasEveNewYearsEveFree(YearMonth.from(d)));
    }

    /** The nearest workday in this direction, or null after two weeks without one. */
    private LocalDate nearestWorkday(LocalDate d, int step) {
        for (int i = 0; i < 14; i++) {
            d = d.plusDays(step);
            if (isWorkday(d)) {
                return d;
            }
        }
        return null;
    }

    private static boolean lowersTarget(Person p, LocalDate d, Map<String, Absence> around,
            Map<String, AbsenceType> types) {
        Absence a = d == null ? null : around.get(key(p.id(), d));
        AbsenceType type = a == null ? null : types.get(a.typeCode());
        return type != null && type.reducesTarget();
    }

    /** A fixed shift that no longer exists (e.g. after a new import) is reported, not turned into a day off. */
    private void missing(DutyCell c, String shiftId) {
        if (shiftId != null && !options.containsKey(shiftId)) {
            c.setMissingShiftId(shiftId);
        }
    }

    private static void pin(DutyCell c, ShiftOption value) {
        c.setShift(value);
        c.setPinned(true);
        c.setOptions(value == null ? List.of() : List.of(value));
    }

    private static void family(DutyCell c, List<FamilyRule> rules, int weekday) {
        int latestEnd = -1;
        int earliestStart = -1;
        boolean noNights = false;
        for (FamilyRule r : rules) {
            if (r.weekdays() == null || !r.weekdays().contains(weekday)) {
                continue;
            }
            if (r.latestEnd() != null) {
                int m = Times.minuteOfDay(r.latestEnd());
                latestEnd = latestEnd < 0 ? m : Math.min(latestEnd, m);
            }
            if (r.earliestStart() != null) {
                earliestStart = Math.max(earliestStart, Times.minuteOfDay(r.earliestStart()));
            }
            noNights |= r.noNights();
        }
        c.setFamily(latestEnd, earliestStart, noNights);
    }

    // Shifts

    static ShiftOption option(ShiftType s, Rules rules) {
        int start = Times.minuteOfDay(s.start());
        int end = Times.minuteOfDay(s.end());
        int duration = end > start ? end - start : end + DutyCell.DAY_MINUTES - start;
        boolean night = nightMinutes(start, duration, rules.nightStart(), rules.nightEnd())
                >= Math.round(rules.nightMinHours() * 60);
        ShiftCategory category = s.category() != null ? s.category() : category(start, duration, night);
        ShiftOption option = new ShiftOption(s.id(), s.areaId(), start, duration, category, night, s.unpopular(),
                false, rarity(s.usage(), rules.usualShiftShare()));
        option.setResting(s.resting());
        return option;
    }

    /**
     * How rare a shift was in the history, for the rule usualShifts: 0 when its share of the area's duties is unknown
     * or at least the rules' share of a rare shift, else the part of that share it lacks, from 1 to 100 (never worked).
     */
    static int rarity(Double usage, int percent) {
        double share = percent / 100.0;
        if (usage == null || percent <= 0 || usage >= share) {
            return 0;
        }
        return (int) Math.max(1, Math.round(100 * (share - usage) / share));
    }

    /** Minutes of the duty inside the night window (which may cross midnight). */
    static int nightMinutes(int start, int duration, LocalTime nightStart, LocalTime nightEnd) {
        int from = Times.minuteOfDay(nightStart);
        int to = Times.minuteOfDay(nightEnd);
        int length = to > from ? to - from : to + DutyCell.DAY_MINUTES - from;
        int total = 0;
        for (int day = -1; day <= 1; day++) {
            int windowStart = day * DutyCell.DAY_MINUTES + from;
            total += Math.max(0, Math.min(start + duration, windowStart + length) - Math.max(start, windowStart));
        }
        return total;
    }

    /** Category when the catalogue does not give one: night, early (start before 7:00), day (end by 19:00), late. */
    static ShiftCategory category(int start, int duration, boolean night) {
        if (night) {
            return ShiftCategory.NIGHT;
        }
        if (start < 7 * 60) {
            return ShiftCategory.EARLY;
        }
        return start + duration <= 19 * 60 ? ShiftCategory.DAY : ShiftCategory.LATE;
    }

    // Weeks and demand

    private List<Week> weeks() {
        List<Week> weeks = new ArrayList<>();
        LocalDate monday = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        for (; !monday.isAfter(month.atEndOfMonth()); monday = monday.plusWeeks(1)) {
            weeks.add(new Week(monday.toString(), timeLine.midnight(monday), timeLine.midnight(monday.plusWeeks(1))));
        }
        return weeks;
    }

    /**
     * For each day of the month the shifts below {@link #BY_HAND_SHARE} whose every segment with a minimum is covered
     * by a usual shift (not below the share, or without a share) of their area on that day or the days around it.
     * A rare shift that alone covers part of a minimum stays plannable, so that it leaves no gap.
     */
    private Map<LocalDate, Set<String>> byHand(List<DemandSegment> segments) {
        Set<String> rare = new HashSet<>();
        for (ShiftType t : list(dataset.shifts())) {
            if (t.usage() != null && t.usage() < BY_HAND_SHARE && options.containsKey(t.id())) {
                rare.add(t.id());
            }
        }
        Map<LocalDate, Set<String>> result = new HashMap<>();
        for (LocalDate d = month.atDay(1); !rare.isEmpty() && !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
            Set<String> day = new HashSet<>();
            for (String id : rare) {
                ShiftOption r = options.get(id);
                long start = timeLine.at(d, r.getStartMinute());
                long end = timeLine.at(d, r.getStartMinute() + r.getDurationMinutes());
                LocalDate date = d;
                if (segments.stream().filter(g -> g.areaId().equals(r.getAreaId()) && g.required() > 0
                        && g.start() < end && g.end() > start)
                        .noneMatch(g -> !usualCovers(rare, r.getAreaId(), date, g))) {
                    day.add(id);
                }
            }
            result.put(d, day);
        }
        return result;
    }

    /**
     * Whether a shift of the area that is neither rare nor resting covers the segment, starting on the day or the days around it
     * within the month (the plan sets no duty before or after it).
     */
    private boolean usualCovers(Set<String> rare, String area, LocalDate day, DemandSegment g) {
        for (ShiftOption o : options.values()) {
            if (!area.equals(o.getAreaId()) || rare.contains(o.getId()) || o.isResting()) {
                continue;
            }
            for (int k = -1; k <= 1; k++) {
                if (YearMonth.from(day.plusDays(k)).equals(month)
                        && timeLine.at(day.plusDays(k), o.getStartMinute()) <= g.start()
                        && g.end() <= timeLine.at(day.plusDays(k), o.getStartMinute() + o.getDurationMinutes())) {
                    return true;
                }
            }
        }
        return false;
    }

    private record Window(LocalDate day, long start, long end, int min, Integer max) {
    }

    private List<DemandSegment> segments() {
        Map<String, List<DemandRule>> rulesByArea = groupByPerson(list(dataset.demand()), DemandRule::areaId);
        Map<String, List<ShiftOption>> shiftsByArea = new LinkedHashMap<>();
        for (ShiftOption o : options.values()) {
            shiftsByArea.computeIfAbsent(o.getAreaId(), k -> new ArrayList<>()).add(o);
        }
        List<DemandSegment> result = new ArrayList<>();
        for (Map.Entry<String, List<DemandRule>> e : rulesByArea.entrySet()) {
            String area = e.getKey();
            List<Window> windows = windows(e.getValue(), month.atDay(1), month.atEndOfMonth());
            TreeSet<Long> points = new TreeSet<>();
            for (Window w : windows) {
                points.add(w.start());
                points.add(w.end());
            }
            for (LocalDate d = month.atDay(1).minusDays(1); !d.isAfter(month.atEndOfMonth().plusDays(1));
                    d = d.plusDays(1)) {
                for (ShiftOption o : shiftsByArea.getOrDefault(area, List.of())) {
                    points.add(timeLine.at(d, o.getStartMinute()));
                    points.add(timeLine.at(d, o.getStartMinute() + o.getDurationMinutes()));
                }
            }
            Long previous = null;
            for (long p : points) {
                if (previous != null) {
                    addSegment(result, area, windows, previous, p);
                }
                previous = p;
            }
        }
        return result;
    }

    /**
     * The demand windows of an area's rules on the days from first to last. The window of a rule for the day after
     * belongs to its start day (the day type, the date and the month are that day's) and lies on the day after it.
     */
    private List<Window> windows(List<DemandRule> areaRules, LocalDate first, LocalDate last) {
        List<Window> windows = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            for (DemandRule r : rulesFor(areaRules, d, holidays.contains(d))) {
                int from = Times.minuteOfDay(r.from());
                int to = Times.minuteOfDay(r.to());
                int later = r.nextDay() ? DutyCell.DAY_MINUTES : 0;
                long start = timeLine.at(d, from + later);
                long end = timeLine.at(d, (to > from ? to : to + DutyCell.DAY_MINUTES) + later);
                windows.add(new Window(d, start, end, r.min(), r.max()));
            }
        }
        return windows;
    }

    /**
     * Sets on each shift its minutes outside every demand window of its area on each day of the month (as a duty's
     * start and end, see {@link DutyCell#setTimes}). The windows of the days before and after the month count too, so
     * that a night on the last day is not outside where the next day's demand goes on.
     */
    private void outsideMinutes() {
        Map<String, List<DemandRule>> rulesByArea = groupByPerson(list(dataset.demand()), DemandRule::areaId);
        Map<String, List<Window>> byArea = new HashMap<>();
        for (ShiftOption o : options.values()) {
            List<Window> windows = byArea.computeIfAbsent(o.getAreaId(), a -> windows(
                    rulesByArea.getOrDefault(a, List.of()), month.atDay(1).minusDays(1),
                    month.atEndOfMonth().plusDays(1)));
            Map<LocalDate, Integer> outside = new HashMap<>();
            for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
                long start = timeLine.at(d, o.getStartMinute());
                long end = Math.max(start, timeLine.at(d, o.getStartMinute() + o.getDurationMinutes()));
                // the parts of the duty that windows make a segment of, overlapping windows once
                TreeSet<Long> points = new TreeSet<>(List.of(start, end));
                for (Window w : windows) {
                    if (w.start() > start && w.start() < end) {
                        points.add(w.start());
                    }
                    if (w.end() > start && w.end() < end) {
                        points.add(w.end());
                    }
                }
                long minutes = 0;
                Long previous = null;
                for (long p : points) {
                    if (previous != null) {
                        long from = previous;
                        List<Window> over = windows.stream().filter(w -> w.start() <= from && w.end() >= p).toList();
                        if (!demanded(over)) {
                            minutes += p - from;
                        }
                    }
                    previous = p;
                }
                if (minutes > 0) {
                    outside.put(d, (int) minutes);
                }
            }
            o.setOutsideMinutes(outside);
        }
    }

    /** Whether windows over the same span make it a segment, as {@link #addSegment} does. */
    private static boolean demanded(List<Window> over) {
        return over.stream().mapToInt(Window::min).sum() > 0
                || !over.isEmpty() && over.stream().noneMatch(w -> w.max() == null);
    }

    /** Overlapping windows add up. A segment without any window is not demanded. */
    private void addSegment(List<DemandSegment> result, String area, List<Window> windows, long from, long to) {
        int min = 0;
        Integer max = 0;
        LocalDate day = null;
        for (Window w : windows) {
            if (w.start() <= from && w.end() >= to) {
                min += w.min();
                max = max == null || w.max() == null ? null : max + w.max();
                day = day == null ? w.day() : day;
            }
        }
        if (day != null && (min > 0 || max != null)) {
            result.add(new DemandSegment(area + "@" + from, area, day, from, to, min, max, timeLine.local(from),
                    timeLine.local(to)));
        }
    }

    /** Date rules replace everything; on public holidays HOL rules replace the weekday rules if the area has any. */
    static List<DemandRule> rulesFor(List<DemandRule> areaRules, LocalDate date, boolean holiday) {
        List<DemandRule> dated = areaRules.stream().filter(r -> date.equals(r.date())).toList();
        if (!dated.isEmpty()) {
            return dated;
        }
        boolean hasHolidayRules = areaRules.stream().anyMatch(r -> r.date() == null && hasDay(r, "HOL"));
        String dayType = holiday && hasHolidayRules ? "HOL" : WEEKDAYS[date.getDayOfWeek().getValue() - 1];
        return areaRules.stream().filter(r -> r.date() == null && hasDay(r, dayType)).toList();
    }

    private static final String[] WEEKDAYS = {"MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"};

    private static boolean hasDay(DemandRule r, String day) {
        return r.days() != null && r.days().contains(day);
    }

    // Helpers

    private static <T> List<T> list(List<T> l) {
        return l == null ? List.of() : l;
    }

    private static String key(String personId, LocalDate date) {
        return personId + "/" + date;
    }

    private static <T> Map<String, List<T>> groupByPerson(List<T> items, java.util.function.Function<T, String> key) {
        Map<String, List<T>> map = new LinkedHashMap<>();
        for (T item : items) {
            map.computeIfAbsent(key.apply(item), k -> new ArrayList<>()).add(item);
        }
        return map;
    }
}
