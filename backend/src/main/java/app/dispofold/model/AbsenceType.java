package app.dispofold.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * @param reducesTarget "senkt das Soll": on workdays (Monday to Friday, no public holiday) the day reduces the
 *        target by weekly hours / 5
 * @param chargesAccount "belastet das Stundenkonto": the hours the day reduces the target by are booked against
 *        the hours account (time off in lieu)
 * @param compensatoryRest this type is compensatory rest ("Ersatzruhe") and reduces the balance
 * @param credit what a day of a type that lowers the target is credited with; null means
 *        {@link AbsenceCredit#WEEKLY_HOURS}
 * @param sick the type of a sick note: "Abwesenheit eintragen" in a plan cell offers it first; at most one type
 *        is marked. Not written when false, so that documents without it keep their shape
 * @param wholeDay "ganzer Kalendertag geschützt": no duty may reach into a day of this type; null means the default,
 *        {@link #protectsWholeDay()}
 */
public record AbsenceType(String code, String name, boolean reducesTarget, boolean chargesAccount,
        boolean compensatoryRest, String color, @JsonInclude(JsonInclude.Include.NON_NULL) AbsenceCredit credit,
        @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean sick,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean wholeDay) {

    /** A type with the default protection of the day. */
    public AbsenceType(String code, String name, boolean reducesTarget, boolean chargesAccount,
            boolean compensatoryRest, String color, AbsenceCredit credit, boolean sick) {
        this(code, name, reducesTarget, chargesAccount, compensatoryRest, color, credit, sick, null);
    }

    /** A type that is not the sick note's. */
    public AbsenceType(String code, String name, boolean reducesTarget, boolean chargesAccount,
            boolean compensatoryRest, String color, AbsenceCredit credit) {
        this(code, name, reducesTarget, chargesAccount, compensatoryRest, color, credit, false);
    }

    /** A type with the default credit. */
    public AbsenceType(String code, String name, boolean reducesTarget, boolean chargesAccount,
            boolean compensatoryRest, String color) {
        this(code, name, reducesTarget, chargesAccount, compensatoryRest, color, null, false);
    }

    /**
     * {@link #wholeDay()} with the default: a type that lowers the target protects the whole day, unless it is the
     * sick note's; compensatory rest too (a night before a compensatory rest day does not occur in the practice of the
     * operation).
     */
    public boolean protectsWholeDay() {
        return wholeDay != null ? wholeDay : reducesTarget && !sick;
    }

    /** {@link #credit()} with the default. */
    public AbsenceCredit creditKind() {
        return credit != null ? credit : AbsenceCredit.WEEKLY_HOURS;
    }
}
