package app.dispofold.model;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A full-time staff member who is planned.
 *
 * @param id internal id, the only identifier that may appear in logs
 * @param weeklyHours contract weekly hours, e.g. 40.0
 * @param areaIds areas this person is qualified for
 * @param hoursAccount hours balance carried over from earlier months (positive: worked more than the target)
 * @param compRestBalance open compensatory rest days ("Ersatzruhe")
 * @param familyRules optional family preferences
 * @param externalId id in the source system (e.g. the personnel number)
 * @param entryDate first day of employment, null when employed before the planning month
 * @param exitDate last day of employment, null when open; days outside are not planned and the target is pro rata
 * @param shiftMix usual shares of duties per category and area (for example from the history), or null
 * @param excludedFrom no longer taken over from the source: the first day the person is not planned (the first day
 *        after the last closed month when it was set), or null; written only when set
 * @param areaSources where each area of the person comes from, as text per area id (an import writes it, for
 *        example "Gruppe Team Annahme; Historie: 14 Dienste"), or null; only shown, written only when set
 * @param areaStates per area of the person that is not freely plannable: ON_REQUEST ("nur von Hand": never planned
 *        automatically, a planner may set a duty) or NEVER ("nie"), for every shift of the area on every day; or null.
 *        Only in what the pages read and send: stored as restrictions ({@link AreaStates})
 * @param dutyHistory the person's duties per shift and length in the history months, as an import counts them, or
 *        null; with at least {@link DutyHistory#MIN_DUTIES} duties the rules personShifts and personLengths use it
 *        (with fewer personLengths only for lengths above the longest worked);
 *        written only when set
 * @param usualLengths the length classes usual for the person, set in Dispofold, each by its lower bound in hours (0:
 *        under 8, 8, 10, 12: 12 and more; see DutyHistory#LENGTH_BOUNDS); set, they replace for the rule personLengths
 *        what the history says, every other class is new to the person. Empty or null: from the history. No source
 *        delivers it: an import takes it over from the stored person (ImportResource#withUsualLengths); written only
 *        when set
 * @param areaPriority the person's place in the order of an area ({@link Area#priorityMode}), per area id from 1 on:
 *        1 is planned first, people with the same number are one group; a person of an area with an order but without
 *        a number is in its last group. Only for areas the person has (others are dropped here), or null. Set in
 *        Dispofold, kept by an import like the usual lengths; written only when set
 * @param volunteer a volunteer: stays in the data (history), is never planned automatically and has no target
 *        (no hours target, no limits derived from it, no fairness, no carry-over of the hours account at a closing);
 *        duties set by hand or fixed stay possible and count to the staffing, rest times and the longest duty are
 *        still checked. Set in Dispofold or by an import's mapping, kept by an import like the usual lengths when it
 *        differs from the one of the last import; written only when set
 */
public record Person(String id, String firstName, String lastName, String shortName, double weeklyHours,
        List<String> areaIds, double hoursAccount, int compRestBalance, List<FamilyRule> familyRules,
        String externalId, LocalDate entryDate, LocalDate exitDate, ShiftMix shiftMix,
        @JsonInclude(JsonInclude.Include.NON_NULL) LocalDate excludedFrom,
        @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, String> areaSources,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, RestrictionKind> areaStates,
        @JsonInclude(JsonInclude.Include.NON_NULL) DutyHistory dutyHistory,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Integer> usualLengths,
        @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Integer> areaPriority,
        @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean volunteer) {

    /** The priorities in the order of the area ids (the input fingerprint has them), without areas the person lacks. */
    public Person {
        if (areaPriority != null) {
            Map<String, Integer> own = new TreeMap<>(areaPriority);
            own.keySet().removeIf(a -> areaIds == null || !areaIds.contains(a));
            areaPriority = own.isEmpty() ? null : Collections.unmodifiableMap(own);
        }
    }

    /** A person who is no volunteer. */
    public Person(String id, String firstName, String lastName, String shortName, double weeklyHours,
            List<String> areaIds, double hoursAccount, int compRestBalance, List<FamilyRule> familyRules,
            String externalId, LocalDate entryDate, LocalDate exitDate, ShiftMix shiftMix, LocalDate excludedFrom,
            Map<String, String> areaSources, Map<String, RestrictionKind> areaStates, DutyHistory dutyHistory,
            List<Integer> usualLengths, Map<String, Integer> areaPriority) {
        this(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance, familyRules,
                externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates, dutyHistory,
                usualLengths, areaPriority, false);
    }

    /** A person without a place in the order of an area. */
    public Person(String id, String firstName, String lastName, String shortName, double weeklyHours,
            List<String> areaIds, double hoursAccount, int compRestBalance, List<FamilyRule> familyRules,
            String externalId, LocalDate entryDate, LocalDate exitDate, ShiftMix shiftMix, LocalDate excludedFrom,
            Map<String, String> areaSources, Map<String, RestrictionKind> areaStates, DutyHistory dutyHistory,
            List<Integer> usualLengths) {
        this(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance, familyRules,
                externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates, dutyHistory,
                usualLengths, null);
    }

    /** A person without usual lengths set in Dispofold. */
    public Person(String id, String firstName, String lastName, String shortName, double weeklyHours,
            List<String> areaIds, double hoursAccount, int compRestBalance, List<FamilyRule> familyRules,
            String externalId, LocalDate entryDate, LocalDate exitDate, ShiftMix shiftMix, LocalDate excludedFrom,
            Map<String, String> areaSources, Map<String, RestrictionKind> areaStates, DutyHistory dutyHistory) {
        this(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance, familyRules,
                externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates, dutyHistory, null);
    }

    /** A person without a duty history. */
    public Person(String id, String firstName, String lastName, String shortName, double weeklyHours,
            List<String> areaIds, double hoursAccount, int compRestBalance, List<FamilyRule> familyRules,
            String externalId, LocalDate entryDate, LocalDate exitDate, ShiftMix shiftMix, LocalDate excludedFrom,
            Map<String, String> areaSources, Map<String, RestrictionKind> areaStates) {
        this(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance, familyRules,
                externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates, null);
    }

    /** A person taken over from the source. */
    public Person(String id, String firstName, String lastName, String shortName, double weeklyHours,
            List<String> areaIds, double hoursAccount, int compRestBalance, List<FamilyRule> familyRules,
            String externalId, LocalDate entryDate, LocalDate exitDate, ShiftMix shiftMix) {
        this(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance, familyRules,
                externalId, entryDate, exitDate, shiftMix, null, null, null);
    }

    /** Employed on this day, and not yet excluded from it on. */
    public boolean employedOn(LocalDate date) {
        return (entryDate == null || !date.isBefore(entryDate)) && (exitDate == null || !date.isAfter(exitDate))
                && (excludedFrom == null || date.isBefore(excludedFrom));
    }

    /** The same person with another {@link #excludedFrom}. */
    public Person withExcludedFrom(LocalDate from) {
        return new Person(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance,
                familyRules, externalId, entryDate, exitDate, shiftMix, from, areaSources, areaStates, dutyHistory,
                usualLengths, areaPriority, volunteer);
    }

    /** The same person with other {@link #areaSources}. */
    public Person withAreaSources(Map<String, String> sources) {
        return new Person(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance,
                familyRules, externalId, entryDate, exitDate, shiftMix, excludedFrom, sources, areaStates, dutyHistory,
                usualLengths, areaPriority, volunteer);
    }

    /** The same person with other {@link #areaStates}. */
    public Person withAreaStates(Map<String, RestrictionKind> states) {
        return new Person(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance,
                familyRules, externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, states, dutyHistory,
                usualLengths, areaPriority, volunteer);
    }


    /** The same person with another {@link #dutyHistory}. */
    public Person withDutyHistory(DutyHistory history) {
        return new Person(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance,
                familyRules, externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates, history,
                usualLengths, areaPriority, volunteer);
    }

    /** The same person with other {@link #usualLengths}. */
    public Person withUsualLengths(List<Integer> lengths) {
        return new Person(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance,
                familyRules, externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates, dutyHistory,
                lengths, areaPriority, volunteer);
    }

    /** The same person with other {@link #areaPriority}. */
    public Person withAreaPriority(Map<String, Integer> priority) {
        return new Person(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance,
                familyRules, externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates, dutyHistory,
                usualLengths, priority, volunteer);
    }

    /** The same person with another {@link #volunteer}. */
    public Person withVolunteer(boolean volunteer) {
        return new Person(id, firstName, lastName, shortName, weeklyHours, areaIds, hoursAccount, compRestBalance,
                familyRules, externalId, entryDate, exitDate, shiftMix, excludedFrom, areaSources, areaStates,
                dutyHistory, usualLengths, areaPriority, volunteer);
    }

    public String displayName() {
        return lastName + " " + firstName;
    }

    @Override
    public String toString() {
        return "Person[" + id + "]";
    }
}
