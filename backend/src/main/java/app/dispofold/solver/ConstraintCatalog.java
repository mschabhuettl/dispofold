package app.dispofold.solver;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.dispofold.model.ConstraintInfo;
import app.dispofold.model.Rules;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.score.HardMediumSoftScore;

/** Ids, levels and default weights of all constraints, in display order. */
public final class ConstraintCatalog {

    public static final String HARD = "HARD";
    public static final String MEDIUM = "MEDIUM";
    public static final String SOFT = "SOFT";

    public static final String DAILY_REST = "dailyRest";
    public static final String WEEKLY_REST = "weeklyRest";
    public static final String MAX_DUTY = "maxDutyLength";
    public static final String MAX_WEEK = "maxWeekHours";
    public static final String MAX_MONTH = "maxMonthHours";
    public static final String FREE_SUNDAYS = "freeSundays";
    public static final String QUALIFICATION = "qualification";
    public static final String ABSENCE = "absence";
    public static final String FREE_INSIDE_ABSENCE = "freeInsideAbsence";
    public static final String NEVER = "neverRestriction";
    public static final String COMP_REST_BALANCE = "compRestBalance";
    public static final String AVERAGE_WEEK = "averageWeekHours";
    public static final String EMPLOYMENT = "employment";
    public static final String DUTY_INTO_PROTECTED_DAY = "dutyIntoProtectedDay";
    public static final String MISSING_SHIFT = "missingShift";
    public static final String DEMAND = "demand";
    public static final String TARGET_HOURS = "targetHours";
    public static final String OVER_MINIMUM = "overMinimum";
    public static final String FAIR_NIGHTS = "fairNights";
    public static final String FAIR_WEEKENDS = "fairWeekends";
    public static final String FAIR_HOLIDAYS = "fairHolidays";
    public static final String FAIR_UNPOPULAR = "fairUnpopular";
    public static final String WISHES = "wishes";
    public static final String BLOCK_LENGTH = "blockLength";
    public static final String ISOLATED_DAY_OFF = "isolatedDayOff";
    public static final String FORWARD_ROTATION = "forwardRotation";
    public static final String DAY_NIGHT_SWITCH = "dayNightSwitch";
    public static final String DAY_NIGHT_SWITCHES = "dayNightSwitches";
    public static final String NIGHT_BLOCK = "nightBlock";
    public static final String SPLIT_WEEKEND = "splitWeekend";
    public static final String COMP_REST_USE = "compRestUse";
    public static final String SHIFT_VARIETY = "shiftVariety";
    public static final String AREA_VARIETY = "areaVariety";
    public static final String SHIFT_MIX = "shiftMix";
    public static final String USUAL_SHIFTS = "usualShifts";
    public static final String PERSON_SHIFTS = "personShifts";
    public static final String PERSON_LENGTHS = "personLengths";
    public static final String AREA_PRIORITY = "areaPriority";
    public static final String AREA_PRIORITY_FIRST = "areaPriorityFirst";
    public static final String FAMILY = "family";
    public static final String ON_REQUEST = "onRequest";
    public static final String OVERSTAFFING = "overstaffing";
    public static final String USELESS_DUTY = "uselessDuty";

    /**
     * Weight of an uncovered person minute against one minute above the demand (weight 1): more than all duties of
     * a month can ever overstaff (20 000 people x 31 days x a duty of at most 1499 real minutes is below it), so
     * covering demand comes first for the whole plan, not only per duty. Because overstaffing stays below this
     * weight, both parts can be read exactly from the medium score: uncovered minutes = -medium / weight,
     * overstaffed minutes = -medium % weight.
     */
    public static final long DEMAND_WEIGHT = 1_000_000_000L;

    /** Display order: hard, medium, soft. Texts are in the user interface under constraint.<id>. */
    public static final List<ConstraintInfo> ALL = List.of(
            hard(DAILY_REST), hard(WEEKLY_REST), hard(MAX_DUTY), hard(MAX_WEEK), hard(MAX_MONTH), hard(FREE_SUNDAYS), hard(AVERAGE_WEEK),
            hard(QUALIFICATION), hard(ABSENCE), hard(FREE_INSIDE_ABSENCE), hard(EMPLOYMENT), hard(NEVER), hard(COMP_REST_BALANCE),
            hard(MISSING_SHIFT), hard(DUTY_INTO_PROTECTED_DAY),
            // Medium: staffing against demand, in person minutes. One missing minute weighs more than any staffing
            // above the demand in the whole plan (DEMAND_WEIGHT), so a gap is never left open to avoid it; and
            // staffing above the demand always weighs more than any soft rule, so it never serves target hours.
            new ConstraintInfo(DEMAND, MEDIUM, DEMAND_WEIGHT, false), new ConstraintInfo(OVERSTAFFING, MEDIUM, 1, false),
            new ConstraintInfo(USELESS_DUTY, MEDIUM, 1, false),
            soft(TARGET_HOURS, 20), soft(OVER_MINIMUM, 8000), soft(FAIR_NIGHTS, 3), soft(FAIR_WEEKENDS, 3), soft(FAIR_HOLIDAYS, 3),
            soft(FAIR_UNPOPULAR, 2), soft(WISHES, 300), soft(BLOCK_LENGTH, 36000), soft(ISOLATED_DAY_OFF, 60000),
            soft(FORWARD_ROTATION, 500), soft(DAY_NIGHT_SWITCH, 20000), soft(DAY_NIGHT_SWITCHES, 60000),
            soft(NIGHT_BLOCK, 12000), soft(SPLIT_WEEKEND, 300), soft(COMP_REST_USE, 500),
            soft(SHIFT_VARIETY, 5), soft(AREA_VARIETY, 1), soft(SHIFT_MIX, 25), soft(USUAL_SHIFTS, 300),
            soft(PERSON_SHIFTS, 30000), soft(PERSON_LENGTHS, 50000),
            // The order of an area's people as a preference; and in an area where it is strict (Area#priorityMode) for
            // each minute and group further back, more than any other soft rule gains on a duty, so no setting.
            soft(AREA_PRIORITY, 100), new ConstraintInfo(AREA_PRIORITY_FIRST, SOFT, 20_000, false),
            soft(FAMILY, 800),
            // On-request duties are never chosen by the solver (see RosterBuilder); the constraint only marks
            // duties set by planners, so its weight is not a setting.
            new ConstraintInfo(ON_REQUEST, SOFT, 1000, false));

    /**
     * Default weights before version 0.28 that have changed since. Stored rules saved before then hold every tunable
     * weight (the rules page saves them all), so a stored weight that is the old default, or the old default at a
     * Wichtigkeit level of the goal, was never set by hand: {@link #upgradeWeights} moves it to the new default.
     */
    static final Map<String, Long> DEFAULTS_BEFORE_0_28 = Map.of(BLOCK_LENGTH, 6000L, ISOLATED_DAY_OFF, 10000L);
    /** Default weights before version 0.29 that have changed since (see {@link #DEFAULTS_BEFORE_0_28}). */
    static final Map<String, Long> DEFAULTS_BEFORE_0_29 = Map.of(DAY_NIGHT_SWITCHES, 3000L);
    /** Default weights before version 0.30 that have changed since (see {@link #DEFAULTS_BEFORE_0_28}). */
    static final Map<String, Long> DEFAULTS_BEFORE_0_30 = Map.of(SHIFT_MIX, 100L);
    /** Default weights before version 0.31 that have changed since (see {@link #DEFAULTS_BEFORE_0_28}). */
    static final Map<String, Long> DEFAULTS_BEFORE_0_31 = Map.of(BLOCK_LENGTH, 18000L, ISOLATED_DAY_OFF, 30000L,
            DAY_NIGHT_SWITCH, 10000L, DAY_NIGHT_SWITCHES, 30000L, NIGHT_BLOCK, 6000L);
    /** Default weights before version 0.33 that have changed since (see {@link #DEFAULTS_BEFORE_0_28}). */
    static final Map<String, Long> DEFAULTS_BEFORE_0_33 = Map.of(OVER_MINIMUM, 2000L);
    /**
     * The version of how the rules count with the same weights (PlanningFacade#rulesVersion): raise it when a rule
     * counts differently or the default of a rule parameter changes (those are stored as null), so that planned months
     * show stale. 1: 0.34, after the short-history length rule of 0.33. 2: 0.59, a length is usual only with a share
     * of the recent duties (Rules#usualLengthPercent), and one the recent months had rarely costs half of one they did
     * not have; also the hours of a duty outside every demand window count above the minimum, and a shift almost never
     * worked is left to planners where a usual one covers its demand (same release, one step).
     */
    public static final int RULES_VERSION = 2;
    /** The version of the stored weights that the current defaults belong to (8: 0.59, personLengths halved). */
    public static final int WEIGHTS_VERSION = 8;
    /** The planning goals with a Wichtigkeit (frontend lib/rule-groups.js) whose weights changed in a version. */
    private static final List<List<String>> GOALS = List.of(List.of(BLOCK_LENGTH, ISOLATED_DAY_OFF),
            List.of(DAY_NIGHT_SWITCH, DAY_NIGHT_SWITCHES, NIGHT_BLOCK), List.of(OVER_MINIMUM));
    /** The Wichtigkeit factors of those goals. */
    private static final double[] LEVEL_FACTORS = { 1, 0.5, 2 };

    private ConstraintCatalog() {
    }

    /**
     * Weights stored with an older version (1: before 0.28, 2: before 0.29, 3: before 0.30, 4: before 0.31, 5: before 0.33) with the new defaults, one
     * version after the other. Per planning goal: when the goal's weights all stand at the old default times one Wichtigkeit factor
     * (a weight not stored counts as such), its changed weights get the new default times that factor; a changed
     * weight of no goal only at its old default. Weights set by hand otherwise, and all other weights, stay.
     */
    public static Map<String, Long> upgradeWeights(Map<String, Long> stored, int version) {
        Map<String, Long> weights = stored;
        for (int step = Math.max(0, version - 1); step < STEPS.size(); step++) {
            weights = upgrade(weights, STEPS.get(step), step + 1);
        }
        return weights;
    }

    /** The defaults that changed in each version of the weights, from version 1 on. */
    private static final List<Map<String, Long>> STEPS = List.of(DEFAULTS_BEFORE_0_28, DEFAULTS_BEFORE_0_29,
            DEFAULTS_BEFORE_0_30, DEFAULTS_BEFORE_0_31, DEFAULTS_BEFORE_0_33);

    /** The default of a weight after the step: the old default of a later step that changes it, else the current. */
    private static long defaultAfter(String id, int step) {
        for (int later = step; later < STEPS.size(); later++) {
            Long old = STEPS.get(later).get(id);
            if (old != null) {
                return old;
            }
        }
        return get(id).defaultWeight();
    }

    /**
     * Rules stored with an older version of the weights with the new defaults: the weights as {@link #upgradeWeights},
     * and before 0.30 a tolerance around the target at the old default 0 (the rules page saves every value) becomes
     * the new default; before 0.57 a weekly rest at the old default 36 h becomes the new 42 h; before 0.59 the weight
     * of personLengths is halved, whoever set it: a length not worked costs twice the weight since then, so it costs
     * as before (a positive weight stays at least 1).
     */
    public static Rules upgradeRules(Rules stored, int version) {
        Rules rules = stored.withWeights(upgradeWeights(stored.weights(), version));
        if (version < 4 && Integer.valueOf(Rules.TARGET_TOLERANCE_HOURS_BEFORE_0_30).equals(rules.targetToleranceHours())) {
            rules = rules.withTargetToleranceHours(null);
        }
        if (version < 7 && rules.minWeeklyRestHours() == Rules.WEEKLY_REST_HOURS_BEFORE_0_57) {
            rules = rules.withMinWeeklyRestHours(Rules.defaults().minWeeklyRestHours());
        }
        Long lengths = rules.weights() == null ? null : rules.weights().get(PERSON_LENGTHS);
        if (version < 8 && lengths != null) {
            Map<String, Long> halved = new java.util.LinkedHashMap<>(rules.weights());
            halved.put(PERSON_LENGTHS, lengths > 0 ? Math.max(1, Math.round(lengths / 2.0)) : lengths);
            rules = rules.withWeights(halved);
        }
        return rules;
    }

    private static Map<String, Long> upgrade(Map<String, Long> stored, Map<String, Long> before, int step) {
        if (stored == null || stored.isEmpty()) {
            return stored;
        }
        Map<String, Long> upgraded = new java.util.LinkedHashMap<>(stored);
        for (String changed : before.keySet()) {
            List<String> group = GOALS.stream().filter(g -> g.contains(changed)).findFirst().orElse(List.of(changed));
            double[] factors = GOALS.contains(group) ? LEVEL_FACTORS : new double[] { 1 };
            for (double factor : factors) {
                boolean level = group.stream().noneMatch(id -> {
                    Long w = stored.get(id);
                    return w != null && w != Math.round(before.getOrDefault(id, defaultAfter(id, step - 1)) * factor);
                });
                if (level) {
                    if (stored.containsKey(changed)) {
                        upgraded.put(changed, Math.round(defaultAfter(changed, step) * factor));
                    }
                    break;
                }
            }
        }
        return upgraded;
    }

    private static ConstraintInfo hard(String id) {
        return new ConstraintInfo(id, HARD, 1, false);
    }

    private static ConstraintInfo soft(String id, long weight) {
        return new ConstraintInfo(id, SOFT, weight, true);
    }

    public static ConstraintInfo get(String id) {
        return ALL.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    /** Effective weight: the configured one for tunable constraints, else the default. */
    public static long weight(ConstraintInfo info, Map<String, Long> weights) {
        Long configured = weights == null ? null : weights.get(info.id());
        return info.tunable() && configured != null ? configured : info.defaultWeight();
    }

    public static ConstraintWeightOverrides<HardMediumSoftScore> overrides(Map<String, Long> weights) {
        Map<String, HardMediumSoftScore> map = new HashMap<>();
        for (ConstraintInfo info : ALL) {
            long w = weight(info, weights);
            map.put(info.id(), switch (info.level()) {
                case HARD -> HardMediumSoftScore.ofHard(w);
                case MEDIUM -> HardMediumSoftScore.ofMedium(w);
                default -> HardMediumSoftScore.ofSoft(w);
            });
        }
        return ConstraintWeightOverrides.of(map);
    }
}
