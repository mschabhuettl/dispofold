package app.dispofold.model;

/**
 * Why a plan is {@link PlanStatus#STOPPED}: STOP a run stopped with "Stopp", RESTART a run cut off by a restart of the
 * server, REOPEN a closed month opened again, PLAN_IMPORT a plan loaded from a file without a usable status, BY_HAND an
 * empty plan begun by setting cells.
 */
public enum StopReason {
    STOP, RESTART, REOPEN, PLAN_IMPORT, BY_HAND
}
