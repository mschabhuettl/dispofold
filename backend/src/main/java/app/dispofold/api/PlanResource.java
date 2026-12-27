package app.dispofold.api;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.exc.InputCoercionException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.api.PlanService.PlanState;
import app.dispofold.api.PlanService.SolveRequest;
import app.dispofold.export.PlanExporter;
import app.dispofold.model.Candidate;
import app.dispofold.model.ConstraintHit;
import app.dispofold.model.ConstraintInfo;
import app.dispofold.model.CoverageSegment;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.PersonExplanation;
import app.dispofold.model.PersonHit;
import app.dispofold.model.PersonStats;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanAnalysis;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.ShorterShifts;
import app.dispofold.planning.PlanningInput;
import app.dispofold.store.Writes;
import io.quarkus.security.identity.SecurityIdentity;

@Writes
@Path("/api/plans/{month}")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed({ "planner", "viewer" })
public class PlanResource {

    /** 2^53 - 1: the largest whole number a browser holds exactly. */
    private static final long MAX_EXACT = 9_007_199_254_740_991L;

    @Inject
    PlanService plans;

    @Inject
    PlanExporter exporter;

    @Inject
    ObjectMapper mapper;

    @Inject
    SecurityIdentity identity;

    @GET
    public PlanState get(@PathParam("month") String month) {
        return plans.state(ApiErrors.month(month));
    }

    @POST
    @Path("solve")
    @RolesAllowed("planner")
    public Response solve(@PathParam("month") String month, @HeaderParam("If-Match") String ifMatch, String body) {
        // The body is optional, so the request may come without a content type.
        SolveRequest request = null;
        if (body != null && !body.isBlank()) {
            try {
                request = mapper.readValue(body, SolveRequest.class);
            } catch (JsonProcessingException e) {
                // a number its field cannot hold (an int time limit over 2^31-1) is named like one out of range
                if (e instanceof JsonMappingException m && m.getCause() instanceof InputCoercionException
                        && !m.getPath().isEmpty() && m.getPath().get(0).getFieldName() != null) {
                    outOfRange(m.getPath().get(0).getFieldName());
                }
                throw ApiErrors.error(Status.BAD_REQUEST, "request.solveOptions", "Ungültige Planungsoptionen");
            }
        }
        if (request != null) {
            inRange("seed", request.seed());
            Integer seconds = request.timeLimitSeconds();
            inRange("timeLimitSeconds", seconds == null ? null : seconds.longValue());
            inRange("moveLimit", request.moveLimit());
        }
        return Response.accepted(plans.solve(ApiErrors.month(month), request, version(ifMatch))).build();
    }

    /** The bounds of the solve options: a time limit of at most a day, numbers the browser still holds exactly. */
    private static final Map<String, long[]> SOLVE_RANGES = Map.of("seed", new long[] {0, MAX_EXACT},
            "timeLimitSeconds", new long[] {1, 86_400}, "moveLimit", new long[] {1, MAX_EXACT});

    private static void inRange(String option, Long value) {
        long[] range = SOLVE_RANGES.get(option);
        if (value != null && (value < range[0] || value > range[1])) {
            outOfRange(option);
        }
    }

    /** 400 request.solveOptionRange with the option and its bounds, for a known option; nothing for another. */
    private static void outOfRange(String option) {
        long[] range = SOLVE_RANGES.get(option);
        if (range != null) {
            throw ApiErrors.error(Status.BAD_REQUEST, "request.solveOptionRange",
                    Map.of("option", option, "min", range[0], "max", range[1]),
                    "Planungswert " + option + " außerhalb von " + range[0] + " bis " + range[1]);
        }
    }

    @POST
    @Path("stop")
    @RolesAllowed("planner")
    public PlanState stop(@PathParam("month") String month) {
        return plans.stop(ApiErrors.month(month));
    }

    @PUT
    @Path("cells")
    @RolesAllowed("planner")
    public Plan setCell(@PathParam("month") String month, PlanService.CellEdit edit) {
        if (edit == null) {
            throw ApiErrors.error(Status.BAD_REQUEST, "request.noCell", "Zelle fehlt");
        }
        return plans.setCell(ApiErrors.month(month), edit.cell(), edit.expected());
    }

    /** Two people swap duties in one step; see {@link PlanService#swap}. */
    @POST
    @Path("swap")
    @RolesAllowed("planner")
    public PlanService.SwapResult swap(@PathParam("month") String month, PlanService.SwapRequest body) {
        return plans.swap(ApiErrors.month(month), body);
    }

    /** What a swap would change, nothing stored; see {@link PlanService#previewSwap}. */
    @POST
    @Path("swap/preview")
    @RolesAllowed("planner")
    public PlanService.SwapPreview previewSwap(@PathParam("month") String month, PlanService.SwapRequest body) {
        return plans.previewSwap(ApiErrors.month(month), body);
    }

    /** Takes a swap back; see {@link PlanService#undoSwap}. */
    @POST
    @Path("swap/undo")
    @RolesAllowed("planner")
    public Plan undoSwap(@PathParam("month") String month, PlanService.SwapUndo body) {
        return plans.undoSwap(ApiErrors.month(month), body);
    }

    /** An absence from a plan cell; see {@link PlanService#enterAbsence}. */
    @POST
    @Path("absence")
    @RolesAllowed("planner")
    public PlanService.AbsenceChange enterAbsence(@PathParam("month") String month, PlanService.AbsenceRequest body) {
        if (body == null) {
            throw ApiErrors.error(Status.BAD_REQUEST, "request.noCell", "Zelle fehlt");
        }
        return plans.enterAbsence(ApiErrors.month(month), body);
    }

    /** Undoes an absence from a plan cell; see {@link PlanService#undoAbsence}. */
    @POST
    @Path("absence/undo")
    @RolesAllowed("planner")
    public PlanService.AbsenceChange undoAbsence(@PathParam("month") String month, PlanService.AbsenceUndo body) {
        if (body == null) {
            throw ApiErrors.error(Status.BAD_REQUEST, "request.noCell", "Zelle fehlt");
        }
        return plans.undoAbsence(ApiErrors.month(month), body);
    }

    @POST
    @Path("pin")
    @RolesAllowed("planner")
    public Plan pin(@PathParam("month") String month, @HeaderParam("If-Match") String ifMatch) {
        return plans.pin(ApiErrors.month(month), version(ifMatch));
    }

    @POST
    @Path("unpin")
    @RolesAllowed("planner")
    public Plan unpin(@PathParam("month") String month, @HeaderParam("If-Match") String ifMatch) {
        return plans.unpin(ApiErrors.month(month), version(ifMatch));
    }

    /** The version of the plan the change is based on (header If-Match, the plan's {@code updated}); 428 without it. */
    private static String version(String ifMatch) {
        String value = ifMatch == null ? "" : ifMatch.replace("\"", "").trim();
        if (value.isEmpty()) {
            throw ApiErrors.error(Status.PRECONDITION_REQUIRED, "plan.versionMissing", "Stand des Plans fehlt");
        }
        return value;
    }

    @GET
    @Path("analysis")
    public PlanAnalysis analysis(@PathParam("month") String month) {
        PlanAnalysis analysis = plans.facade().analyze(plans.input(ApiErrors.month(month)));
        if (identity.hasRole("planner")) {
            return analysis;
        }
        return new PlanAnalysis(analysis.score(), analysis.hardViolations(), analysis.constraints(), analysis.gaps(),
                analysis.people().stream().map(PlanResource::forViewer).toList(), analysis.uncoveredHours(),
                analysis.overstaffedHours(), analysis.singleDaysOff(), analysis.blockDays());
    }

    /**
     * Key figures without wishes, hours account and time off in lieu (which would reveal the absence type); the
     * goals are corrected by the hours account, so they are left out too. The night comparison is left out: who is
     * outside it, and why, would tell the usual mix, restrictions or family rules; the other fairness loads are left
     * out with it.
     */
    static PersonStats forViewer(PersonStats s) {
        return new PersonStats(s.personId(), s.targetHours(), s.creditedHours(), s.plannedHours(), 0, 0,
                s.duties(), s.nights(), s.weekendsWorked(), s.weekendsOff(), s.holidays(), s.unpopular(), 0, 0,
                s.compRestPlanned(), s.compRestEarned(), s.compRestBalanceAfter(), s.singleDays(), s.historyNights(),
                s.historyWeekends(), s.historyHolidays(), s.historyUnpopular(), 0, 0, s.availableDays(), 0,
                s.averageWeekHours(), s.averageComplete(), s.averageLimitHours(), 0, 0, s.plannedMix(), null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null);
    }

    /**
     * Hits that would show wishes, family rules, restrictions, the kind of absence, the goals, the usual mix, the
     * fairness loads or the compensatory rest balance (planned days minus the penalty) are planners only.
     */
    static final Set<String> PRIVATE_HITS = Set.of("hit.wishes", "hit.family", "hit.onRequest",
            "hit.neverRestriction", "hit.targetHours", "hit.maxMonthHours", "hit.shiftMix", "hit.freeInsideAbsence",
            "hit.fairNights", "hit.fairWeekends", "hit.fairHolidays", "hit.fairUnpopular", "hit.compRestBalance",
            "hit.areaPriority", "hit.areaPriorityFirst");

    @GET
    @Path("people/{personId}")
    public PersonExplanation explain(@PathParam("month") String month, @PathParam("personId") String personId) {
        PlanningInput input = plans.input(ApiErrors.month(month));
        if (input.dataset().people().stream().noneMatch(p -> p.id().equals(personId))) {
            throw ApiErrors.error(Status.NOT_FOUND, "person.unknown", Map.of("personId", personId),
                    "Unbekannte Person");
        }
        PersonExplanation explanation = plans.facade().explain(input, personId);
        if (identity.hasRole("planner")) {
            return explanation;
        }
        return new PersonExplanation(forViewer(explanation.stats()), viewerHits(explanation.hits()));
    }

    static List<ConstraintHit> viewerHits(List<ConstraintHit> hits) {
        return hits.stream().filter(h -> !PRIVATE_HITS.contains(h.code()))
                .map(h -> "hit.absence".equals(h.code())
                        ? new ConstraintHit(h.constraintId(), h.level(), h.date(), h.score(), h.code(),
                                Map.of("typeCode", "ABW"))
                        : h)
                .toList();
    }

    /**
     * The hits of every person by constraint id (in catalogue order, only constraints with hits) from one analysis,
     * as {@link #explain} gives them; {@code constraint} keeps only that constraint.
     */
    @GET
    @Path("hits")
    public Map<String, List<PersonHit>> hits(@PathParam("month") String month,
            @QueryParam("constraint") String constraint) {
        PlanningInput input = plans.input(ApiErrors.month(month));
        Map<String, List<PersonHit>> groups = new LinkedHashMap<>();
        for (ConstraintInfo c : plans.facade().constraintCatalog()) {
            if (constraint == null || c.id().equals(constraint)) {
                groups.put(c.id(), new ArrayList<>());
            }
        }
        boolean planner = identity.hasRole("planner");
        plans.facade().hits(input).forEach((personId, hits) -> {
            for (ConstraintHit h : planner ? hits : viewerHits(hits)) {
                List<PersonHit> group = groups.get(h.constraintId());
                if (group != null) {
                    group.add(new PersonHit(personId, h));
                }
            }
        });
        groups.values().removeIf(List::isEmpty);
        return groups;
    }

    /**
     * Planners only: every penalty of the plan for the problem list (rule violations, overstaffing, quality); see
     * {@link app.dispofold.planning.PlanningFacade#problems}.
     */
    @GET
    @Path("problems")
    @RolesAllowed("planner")
    public List<PersonHit> problems(@PathParam("month") String month) {
        return plans.facade().problems(plans.input(ApiErrors.month(month)));
    }

    @GET
    @Path("coverage/{areaId}")
    public List<CoverageSegment> coverage(@PathParam("month") String month, @PathParam("areaId") String areaId) {
        PlanningInput input = plans.input(ApiErrors.month(month));
        if (input.dataset().areas().stream().noneMatch(a -> a.id().equals(areaId))) {
            throw ApiErrors.error(Status.NOT_FOUND, "area.unknown", Map.of("areaId", areaId),
                    "Unbekannter Bereich");
        }
        return plans.facade().coverage(input, areaId);
    }

    /**
     * Planners only: who could take a duty in a gap of the area, also on request (the list shows
     * restrictions). {@code from} and {@code to} are local date-times as in the gaps of the analysis.
     */
    @GET
    @Path("candidates")
    @RolesAllowed("planner")
    public List<Candidate> candidates(@PathParam("month") String month, @QueryParam("areaId") String areaId,
            @QueryParam("from") String from, @QueryParam("to") String to) {
        LocalDateTime start;
        LocalDateTime end;
        try {
            start = LocalDateTime.parse(from);
            end = LocalDateTime.parse(to);
        } catch (RuntimeException e) {
            throw ApiErrors.error(Status.BAD_REQUEST, "candidates.span", "Zeitraum von bis erwartet");
        }
        if (!end.isAfter(start)) {
            throw ApiErrors.error(Status.BAD_REQUEST, "candidates.span", "Zeitraum von bis erwartet");
        }
        PlanningInput input = plans.input(ApiErrors.month(month));
        if (areaId == null || input.dataset().areas().stream().noneMatch(a -> a.id().equals(areaId))) {
            throw ApiErrors.error(Status.NOT_FOUND, "area.unknown", Map.of("areaId", String.valueOf(areaId)),
                    "Unbekannter Bereich");
        }
        return plans.facade().candidates(input, areaId, start, end);
    }

    /**
     * Planners only: what keeps each duty of the stored plan from a shorter shift of its area or from no duty
     * ({@link ShorterShifts}). Scores the plan as it is, without planning; counts and constraint ids only.
     */
    @GET
    @Path("shorter")
    @RolesAllowed("planner")
    public ShorterShifts shorter(@PathParam("month") String month) {
        return plans.facade().shorter(plans.input(ApiErrors.month(month)));
    }

    /**
     * Notes that the plan was printed (the print view calls it); the export notes it itself. See
     * {@link PlanService#markIssued}.
     */
    @POST
    @Path("issued")
    @RolesAllowed("planner")
    public Response issued(@PathParam("month") String month) {
        plans.markIssued(ApiErrors.month(month));
        return Response.noContent().build();
    }

    /** Closes the month (balances into the history, read-only); see {@link PlanService#closeMonth}. */
    @POST
    @Path("finalize")
    @RolesAllowed("planner")
    public List<HistoryEntry> finalizeMonth(@PathParam("month") String month, @HeaderParam("If-Match") String ifMatch) {
        return plans.closeMonth(ApiErrors.month(month), version(ifMatch));
    }

    @POST
    @Path("reopen")
    @RolesAllowed("planner")
    public PlanState reopen(@PathParam("month") String month) {
        return plans.reopen(ApiErrors.month(month));
    }

    /**
     * Planners only (the export contains absences and names). Not while the month is being planned; a plan with
     * hard violations is marked in the file and its name, counted on the inputs as they are now (the count saved
     * with the plan is that of its inputs then). Notes that the plan was exported (see {@link #issued}).
     */
    @GET
    @Path("export")
    @RolesAllowed("planner")
    @Writes
    @Produces({ MediaType.APPLICATION_JSON, "text/csv", PlanExporter.XLSX })
    public Response export(@PathParam("month") String month, @QueryParam("format") String format) {
        var ym = ApiErrors.month(month);
        plans.requireNotSolving(ym);
        Plan plan = plans.plan(ym);
        PlanningInput input = plans.input(ym);
        PlanAnalysis analysis = plans.facade().analyze(input);
        int violations = analysis.hardViolations();
        String base = "dienstplan-" + ym + (violations > 0 ? "-mit-verstoessen" : "");
        Response file = switch (format == null ? "json" : format) {
            case "json" -> download(exporter.json(plan), MediaType.APPLICATION_JSON, base + ".json");
            case "csv" -> download(exporter.csv(plans.dataset(), plans.period(ym), plan, violations),
                    "text/csv; charset=UTF-8", base + ".csv");
            case "xlsx" -> download(exporter.xlsx(input.dataset(), input.period(), plan, analysis.people(), violations),
                    PlanExporter.XLSX, base + ".xlsx");
            default -> throw ApiErrors.error(Status.BAD_REQUEST, "export.format", "Format xlsx, csv oder json erwartet");
        };
        plans.markIssued(ym);
        return file;
    }

    @POST
    @Path("import")
    @RolesAllowed("planner")
    public Plan importPlan(@PathParam("month") String month, Plan plan) {
        return plans.importPlan(ApiErrors.month(month), plan);
    }

    private static Response download(byte[] body, String type, String fileName) {
        return Response.ok(body, type).header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
                .build();
    }
}
