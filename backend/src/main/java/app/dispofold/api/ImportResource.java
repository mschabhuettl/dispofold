package app.dispofold.api;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.export.Corrections;
import app.dispofold.export.Corrections.Changes;
import app.dispofold.export.Corrections.Conflict;
import app.dispofold.importclient.DatasetValidator;
import app.dispofold.importclient.Issue;
import app.dispofold.model.AbsenceCredit;
import app.dispofold.model.AbsenceType;
import app.dispofold.model.Area;
import app.dispofold.model.AreaStates;
import app.dispofold.model.Dataset;
import app.dispofold.model.DemandRule;
import app.dispofold.model.HistoryEntry;
import app.dispofold.model.Period;
import app.dispofold.model.Person;
import app.dispofold.model.Plan;
import app.dispofold.model.PlanAssignment;
import app.dispofold.model.PriorityMode;
import app.dispofold.model.PlanStatus;
import app.dispofold.model.Restriction;
import app.dispofold.model.RestrictionKind;
import app.dispofold.model.ShiftMix;
import app.dispofold.model.ShiftType;
import app.dispofold.store.Store;
import app.dispofold.store.Store.StoredPlan;
import app.dispofold.store.Writes;

/**
 * Imports a dataset in the documented format (docs/datenformat.md) or the bundled synthetic demo data. Every import
 * stores the raw imported master data as the baseline, together with the dataset's section {@code appliedCorrections}
 * (the corrections its source applied) if it has one; with {@code keep} the master data changed in Dispofold since
 * the last import are carried over to the new dataset (see {@link Corrections}). People excluded from the source
 * whom an uploaded dataset leaves out stay, see {@link #withExcluded}.
 */
@Writes
@Path("/api/import")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed("planner")
public class ImportResource {

    /** Synthetic demo dataset (150 invented people, January 2027), bundled at build time. */
    static final String DEMO_RESOURCE = "/demo/demo-dataset-2027-01.synthetic.json";
    /** The source of the demo data (frontend/src/lib/demo.js). */
    static final String DEMO_SOURCE = "synthetic";

    /**
     * @param kept fields, exclusions and demand areas carried over from Dispofold
     * @param notes changes from Dispofold that could not be carried over
     */
    public record ImportSummary(String source, int people, int areas, int shifts, List<String> months,
            List<Issue> warnings, int kept, List<Issue> notes) {
    }

    /** Body of a rejected import: the error scheme of {@link ApiErrors} plus the list of findings. */
    public record ImportRejected(String code, Map<String, Object> params, String error, List<Issue> errors,
            List<Issue> warnings) {
    }

    /**
     * What an import with {@code keep} would carry over.
     *
     * @param changed the master data were changed in Dispofold since the last import
     * @param kept fields, exclusions and demand areas that would be carried over
     * @param conflicts carried-over fields that the new import changes as well; the value from Dispofold wins
     * @param notes changes that could not be carried over
     */
    public record ImportPreview(boolean changed, int kept, List<Conflict> conflicts, List<Issue> notes, Lost lost,
            List<String> demandAreas) {
    }

    /**
     * What an import replaces that was entered by hand: people and areas whose name or short name was changed in
     * Dispofold and differs in the import, and the inputs of the imported months that the import does not bring, by
     * kind. {@code months} are the months with such inputs.
     */
    public record Lost(int people, int areas, int absences, int wishes, int fixed, int previousDuties,
            List<String> months) {
        @com.fasterxml.jackson.annotation.JsonProperty("empty")
        public boolean isEmpty() {
            return people + areas + absences + wishes + fixed + previousDuties == 0;
        }

        static final Lost NONE = new Lost(0, 0, 0, 0, 0, 0, List.of());
    }

    /** The changes from Dispofold checked against the new import, and their conflicts. */
    private record Kept(Changes changes, List<Conflict> conflicts) {
    }

    /** The section of an uploaded dataset that is not part of {@link Dataset}. */
    private record Applied(JsonNode appliedCorrections) {
    }

    @Inject
    Store store;

    @Inject
    PlanService plans;

    @Inject
    ObjectMapper mapper;

    @POST
    @Path("demo")
    public ImportSummary demo(@QueryParam("replace") boolean replace) throws IOException {
        try (InputStream in = ImportResource.class.getResourceAsStream(DEMO_RESOURCE)) {
            if (in == null) {
                throw ApiErrors.error(Status.INTERNAL_SERVER_ERROR, "import.demoMissing",
                        "Demodaten fehlen im Programm");
            }
            Dataset demo = mapper.readValue(in, Dataset.class);
            // Only over no data or the demo data: over real data it would drop their plans and inputs, which no
            // dataset file brings back. Checked under the lock of the save, so no import of real data comes between.
            synchronized (Store.DATASET_LOCK) {
                if (store.dataset().filter(d -> !DEMO_SOURCE.equals(d.source()) && !d.people().isEmpty()).isPresent()) {
                    throw ApiErrors.error(Status.CONFLICT, "import.demoRealData",
                            "Die Demodaten ersetzen keine echten Daten");
                }
                return save(demo, null, replace, false, false, Set.of());
            }
        }
    }

    /**
     * @param replace replace master data changed in Dispofold since the last import
     * @param keep carry the changes made in Dispofold since the last import over to the new dataset
     */
    @POST
    @Path("dataset")
    @Consumes(MediaType.APPLICATION_JSON)
    public ImportSummary dataset(@QueryParam("replace") boolean replace, @QueryParam("keep") boolean keep,
            @QueryParam("askLoss") boolean askLoss, String body) {
        Dataset dataset = parse(body);
        if (askLoss) {
            askLoss(dataset);
        }
        return save(dataset, appliedCorrections(body), replace, keep, true, Set.of());
    }

    /**
     * The question before an import (askLoss): 409 {@code import.lossAsk} naming what it would replace of what was
     * entered by hand, without changing anything. The program's pages ask it first and confirm by leaving it out.
     */
    public void askLoss(Dataset incoming) {
        Lost lost;
        synchronized (Store.DATASET_LOCK) {
            lost = lost(incoming);
        }
        if (!lost.isEmpty()) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("people", lost.people());
            params.put("areas", lost.areas());
            params.put("absences", lost.absences());
            params.put("wishes", lost.wishes());
            params.put("fixed", lost.fixed());
            params.put("previousDuties", lost.previousDuties());
            params.put("months", lost.months());
            throw ApiErrors.error(Status.CONFLICT, "import.lossAsk", params,
                    "Die Übernahme würde von Hand Eingetragenes ersetzen");
        }
    }

    /** What importing {@code incoming} now would replace of what was entered by hand ({@link Lost}). */
    Lost lost(Dataset incoming) {
        // no stored master data yet (before the first import): nothing entered by hand
        Dataset current = store.dataset().orElse(null);
        int people = 0;
        int areas = 0;
        Dataset base = store.baseline().orElse(null);
        if (base != null && current != null) {
            Map<String, Person> before = list(base.people()).stream().collect(Collectors.toMap(Person::id, p -> p, (a, b) -> a));
            Map<String, Person> coming = list(incoming.people()).stream().collect(Collectors.toMap(Person::id, p -> p, (a, b) -> a));
            for (Person now : list(current.people())) {
                Person b = before.get(now.id());
                Person in = coming.get(now.id());
                if (b != null && in != null && !sameName(now, b) && !sameName(now, in)) {
                    people++;
                }
            }
            Map<String, Area> baseAreas = list(base.areas()).stream().collect(Collectors.toMap(Area::id, a -> a, (a, b) -> a));
            Map<String, Area> inAreas = list(incoming.areas()).stream().collect(Collectors.toMap(Area::id, a -> a, (a, b) -> a));
            for (Area now : list(current.areas())) {
                Area b = baseAreas.get(now.id());
                Area in = inAreas.get(now.id());
                if (b != null && in != null && !now.name().equals(b.name()) && !now.name().equals(in.name())) {
                    areas++;
                }
            }
        }
        int absences = 0;
        int wishes = 0;
        int fixed = 0;
        int previous = 0;
        List<String> months = new ArrayList<>();
        for (Period p : list(incoming.periods())) {
            Period stored = plans.isClosed(p.month()) ? null : store.period(p.month()).orElse(null);
            if (stored == null) {
                continue;
            }
            int a = missing(stored.absences(), p.absences());
            int w = missing(stored.wishes(), p.wishes());
            int f = missing(stored.fixed(), p.fixed());
            int d = missing(stored.previousDuties(), p.previousDuties());
            if (a + w + f + d > 0) {
                months.add(p.month().toString());
            }
            absences += a;
            wishes += w;
            fixed += f;
            previous += d;
        }
        Collections.sort(months);
        return new Lost(people, areas, absences, wishes, fixed, previous, months);
    }

    private static boolean sameName(Person a, Person b) {
        return Objects.equals(a.firstName(), b.firstName()) && Objects.equals(a.lastName(), b.lastName())
                && Objects.equals(a.shortName(), b.shortName());
    }

    /** The entries of {@code stored} that {@code incoming} does not have. */
    private static <T> int missing(List<T> stored, List<T> incoming) {
        Set<T> in = new HashSet<>(list(incoming));
        return (int) list(stored).stream().filter(x -> !in.contains(x)).count();
    }

    /** Dry run of an import with {@code keep}: what would be carried over and where the new import differs. */
    @POST
    @Path("preview")
    @Consumes(MediaType.APPLICATION_JSON)
    public ImportPreview preview(String body) {
        return preview(parse(body), appliedCorrections(body));
    }

    /**
     * The import of a dataset a plugin made (an import source, see docs/plugins.md), the same as an uploaded one.
     *
     * @param applied the corrections the source applied, in the form of a corrections file; ignored otherwise
     */
    public ImportSummary importDataset(Dataset dataset, JsonNode applied, boolean replace, boolean keep) {
        return importDataset(dataset, applied, replace, keep, null, Set.of());
    }

    /**
     * The same, with the loaded corrections file as it was before the source made the dataset ({@code loaded}, null
     * if none): when the source lists the corrections it applied, that file is now part of the import and no longer
     * waits; one loaded or removed in the meantime stays as it is.
     */
    public ImportSummary importDataset(Dataset dataset, JsonNode applied, boolean replace, boolean keep,
            String loaded) {
        return importDataset(dataset, applied, replace, keep, loaded, Set.of());
    }

    /**
     * The same; with {@code keep}, the demand changed in Dispofold of the areas in {@code demandFromSource} is not
     * carried over: theirs is the dataset's.
     */
    public ImportSummary importDataset(Dataset dataset, JsonNode applied, boolean replace, boolean keep,
            String loaded, Set<String> demandFromSource) {
        JsonNode checked = checkedApplied(applied);
        synchronized (Store.DATASET_LOCK) {
            ImportSummary summary = save(dataset, checked, replace, keep, true, demandFromSource);
            if (checked != null && loaded != null
                    && store.loadedCorrections().map(Store.LoadedCorrections::doc).filter(loaded::equals).isPresent()) {
                store.clearLoadedCorrections();
            }
            return summary;
        }
    }

    /** The dry run of {@link #importDataset} with {@code keep}. */
    public ImportPreview preview(Dataset dataset, JsonNode applied) {
        return preview(dataset, applied, Set.of());
    }

    /** The same, the demand of the areas in {@code demandFromSource} not carried over. */
    public ImportPreview preview(Dataset dataset, JsonNode applied, Set<String> demandFromSource) {
        JsonNode corrections = checkedApplied(applied);
        synchronized (Store.DATASET_LOCK) {
            Dataset file = validated(dataset).dataset();
            Dataset checked = withResting(file, restingForClosed(file));
            Dataset raw = withUsualLengths(withCredits(withOrders(withExcluded(checked, corrections,
                    leftForClosed(checked)), checked)));
            if (raw != file) {
                validated(raw);
            }
            Kept kept = kept(raw, demandFromSource);
            if (kept != null && !kept.changes().isEmpty()) {
                // rejected like the import would be
                validated(Corrections.apply(kept.changes(), raw));
            }
            Lost lost = lost(raw);
            List<String> demandAreas = demandAreas(raw, kept);
            return kept == null ? new ImportPreview(false, 0, List.of(), List.of(), lost, demandAreas)
                    : new ImportPreview(true, kept.changes().count(), kept.conflicts(), kept.changes().notes(), lost,
                            demandAreas);
        }
    }

    /**
     * The areas, in the order of the data, whose demand differs after the import from the demand now: those whose
     * demand comes from the import (not the ones whose changes are kept) and differs from the stored one.
     */
    private List<String> demandAreas(Dataset incoming, Kept kept) {
        Dataset current = store.dataset().orElse(null);
        if (current == null || incoming.areas() == null) {
            return List.of();
        }
        Set<String> keptAreas = kept == null ? Set.of() : kept.changes().demand().keySet();
        Map<String, Set<DemandRule>> now = new HashMap<>();
        Map<String, Set<DemandRule>> next = new HashMap<>();
        if (current.demand() != null) {
            current.demand().forEach(r -> now.computeIfAbsent(r.areaId(), k -> new HashSet<>()).add(r));
        }
        if (incoming.demand() != null) {
            incoming.demand().forEach(r -> next.computeIfAbsent(r.areaId(), k -> new HashSet<>()).add(r));
        }
        return incoming.areas().stream().map(Area::id).filter(a -> !keptAreas.contains(a)
                && !now.getOrDefault(a, Set.of()).equals(next.getOrDefault(a, Set.of()))).toList();
    }

    /** No baseline: installs upgraded from a version without one, until the next import. */
    static WebApplicationException noBaseline() {
        return ApiErrors.error(Status.CONFLICT, "corrections.noBaseline",
                "Der Stand des letzten Imports ist nicht gespeichert (Installation aus einer älteren Version). "
                        + "Änderungen lassen sich erst nach dem nächsten Import ermitteln.");
    }

    private Dataset parse(String body) {
        try {
            return mapper.readValue(body, Dataset.class);
        } catch (JsonProcessingException e) {
            // Name the position only, never the content: it may contain names.
            JsonLocation at = e.getLocation();
            Map<String, Object> params = at == null || at.getLineNr() < 1 ? Map.of()
                    : Map.of("line", at.getLineNr(), "column", at.getColumnNr());
            throw ApiErrors.error(Status.BAD_REQUEST, "import.parse", params,
                    "Die Datei passt nicht zum Datenformat");
        }
    }

    /** The section {@code appliedCorrections} of a parsed upload if it has the form of a corrections file, else null. */
    private JsonNode appliedCorrections(String body) {
        JsonNode section;
        try {
            section = mapper.readValue(body, Applied.class).appliedCorrections();
        } catch (JsonProcessingException e) {
            return null;
        }
        return checkedApplied(section);
    }

    private static JsonNode checkedApplied(JsonNode section) {
        return section != null && Corrections.FORMAT.equals(section.path("format").asText())
                && section.path("people").isObject() ? section : null;
    }

    /**
     * Replaces the master data and the months contained in the dataset. Plans of open months lose the cells of people
     * and shifts the new master data no longer have and are rescored; closed months stay as they are. Master data
     * changed in Dispofold
     * since the last import are only replaced with {@code replace}, or carried over with {@code keep}.
     */
    private ImportSummary save(Dataset dataset, JsonNode applied, boolean replace, boolean keep, boolean upload,
            Set<String> demandFromSource) {
        synchronized (Store.DATASET_LOCK) {
            return replace(dataset, applied, replace, keep, upload, demandFromSource);
        }
    }

    private DatasetValidator.Result validated(Dataset given) {
        // a file with area states (as the pages read the data): stored as their restrictions
        Dataset dataset = AreaStates.expand(given);
        DatasetValidator.Result result = DatasetValidator.validate(dataset, store.rules());
        if (!result.ok()) {
            throw new WebApplicationException(Response.status(Status.BAD_REQUEST).type(MediaType.APPLICATION_JSON)
                    .entity(new ImportRejected("import.invalid", Map.of("count", result.errors().size()),
                            "Der Datensatz enthält Fehler und wurde nicht importiert", result.errors(),
                            result.warnings()))
                    .build());
        }
        return result;
    }

    /**
     * The changes made in Dispofold since the last import, checked against the new import, without the demand of the
     * areas in {@code demandFromSource}; null if unchanged.
     */
    private Kept kept(Dataset incoming, Set<String> demandFromSource) {
        if (!store.datasetState().changedSinceImport()) {
            return null;
        }
        Dataset base = store.baseline().orElseThrow(ImportResource::noBaseline);
        Dataset current = plans.dataset();
        Changes all = Corrections.diff(base, current);
        Map<String, List<DemandRule>> demand = new LinkedHashMap<>(all.demand());
        demand.keySet().removeAll(demandFromSource);
        Changes changes = Corrections.check(new Changes(all.people(), all.excluded(), demand, all.notes()), incoming);
        return new Kept(changes, Corrections.conflicts(changes, base, incoming));
    }

    private ImportSummary replace(Dataset dataset, JsonNode applied, boolean replace, boolean keep, boolean upload,
            Set<String> demandFromSource) {
        DatasetValidator.Result checked = validated(dataset);
        while (true) {
            // the locks of every month with a plan or inputs too: their cells and inputs may go with the old master
            // data, and which months are closed decides who is kept. One transaction inside the locks: a failure
            // leaves master data, months and plans as they were. A month added before it began (it holds the store,
            // so none can be added after) means trying again with its lock: the transaction never waits for one.
            List<YearMonth> months = monthsToLock(checked.dataset());
            ImportSummary s = plans.withMonths(months, () -> store.transaction(
                    () -> months.containsAll(monthsToLock(checked.dataset()))
                            ? replaceLocked(checked, applied, replace, keep, upload, demandFromSource) : null));
            if (s != null) {
                return s;
            }
        }
    }

    /** The imported months and every month with a plan or inputs. */
    private List<YearMonth> monthsToLock(Dataset d) {
        return Stream.of(d.periods().stream().map(Period::month), store.plans().stream().map(p -> p.plan().month()),
                store.periodMonths().stream()).flatMap(m -> m).distinct().toList();
    }

    /** {@link #replace} with the locks of all months held. */
    private ImportSummary replaceLocked(DatasetValidator.Result checked, JsonNode applied, boolean replace,
            boolean keep, boolean upload, Set<String> demandFromSource) {
        Set<String> forClosed = upload ? leftForClosed(checked.dataset()) : Set.of();
        Set<String> resting = upload ? restingForClosed(checked.dataset()) : Set.of();
        Set<String> awake = store.dataset().map(ImportResource::awake).orElse(Set.of());
        Dataset file = withResting(checked.dataset(), resting);
        Dataset retained = withUsualLengths(withCredits(
                withOrders(upload ? withExcluded(file, applied, forClosed) : file, file)));
        DatasetValidator.Result result = retained == checked.dataset() ? checked : validated(retained);
        Kept kept = keep ? kept(result.dataset(), demandFromSource) : null;
        // Asked only for a valid file: an invalid one is rejected anyway.
        if (kept == null && !replace && store.datasetState().changedSinceImport()) {
            throw ApiErrors.error(Status.CONFLICT, "import.masterChanged",
                    "Die Stammdaten wurden seit dem letzten Import in Dispofold geändert");
        }
        Dataset raw = result.dataset();
        // the orders again: a kept area of a person the file does not have brings the place in it back
        DatasetValidator.Result merged = kept == null || kept.changes().isEmpty() ? result
                : validated(withOrders(carryStates(store.dataset().orElse(null),
                        Corrections.apply(kept.changes(), raw), resting), file));
        // the flag volunteer set in Dispofold: on the master data only, the baseline keeps what the source brought
        // and so is a shift set to rest there
        Dataset held = withRestingHeld(withVolunteerHeld(merged.dataset()), resting);
        if (held != merged.dataset()) {
            merged = validated(held);
        }
        // new wishes and fixed duties of open months on a resting shift are left out, and the answer names them
        List<Issue> restingInputs = new ArrayList<>();
        List<Period> periods = held.periods().stream().map(p -> plans.withoutNewResting(held, p, restingInputs))
                .toList();
        if (!restingInputs.isEmpty()) {
            merged = validated(new Dataset(held.format(), held.version(), held.source(), held.areas(), held.shifts(),
                    held.demand(), held.holidays(), held.absenceTypes(), held.people(), held.restrictions(),
                    held.history(), periods));
        }
        ImportSummary s = saveChecked(raw, merged, kept, applied, forClosed);
        List<Issue> warnings = new ArrayList<>(s.warnings());
        warnings.addAll(restingInputs);
        // the shifts kept for closed months that rest from now on
        resting.stream().filter(awake::contains).sorted()
                .forEach(id -> warnings.add(new Issue("import.restingForClosedMonth", Map.of("shiftId", id))));
        // the people kept for closed months, with the day their exclusion starts
        list(raw.people()).stream().filter(p -> forClosed.contains(p.id())).sorted(Comparator.comparing(Person::id))
                .forEach(p -> warnings.add(new Issue("import.keptForClosedMonth",
                        Map.of("personId", p.id(), "from", String.valueOf(p.excludedFrom())))));
        return new ImportSummary(s.source(), s.people(), s.areas(), s.shifts(), s.months(), warnings, s.kept(),
                s.notes());
    }

    /**
     * The people of the stored master data the import leaves out who are in a closed month (its cells or its
     * history) and are not excluded yet: a closed month stays as it is, so they stay, excluded after it.
     */
    private Set<String> leftForClosed(Dataset raw) {
        Dataset current = store.dataset().orElse(null);
        if (current == null) {
            return Set.of();
        }
        Set<String> months = new HashSet<>();
        Set<String> inClosed = new HashSet<>();
        store.plans().stream().map(StoredPlan::plan).filter(p -> p.status() == PlanStatus.CLOSED).forEach(p -> {
            months.add(p.month().toString());
            list(p.assignments()).forEach(a -> inClosed.add(a.personId()));
        });
        store.history().stream().filter(h -> months.contains(h.month())).forEach(h -> inClosed.add(h.personId()));
        Set<String> present = list(raw.people()).stream().map(Person::id).collect(Collectors.toSet());
        return list(current.people()).stream().filter(p -> p.excludedFrom() == null && !present.contains(p.id())
                && inClosed.contains(p.id())).map(Person::id).collect(Collectors.toSet());
    }

    /** The ids of the shifts that do not rest. */
    private static Set<String> awake(Dataset d) {
        return list(d.shifts()).stream().filter(s -> !s.resting()).map(ShiftType::id).collect(Collectors.toSet());
    }

    /**
     * The shifts of the stored master data the import leaves out that a closed month uses, in its cells or its inputs:
     * a closed month stays as it is, so they stay, resting.
     */
    private Set<String> restingForClosed(Dataset raw) {
        Set<String> used = new HashSet<>();
        store.plans().stream().map(StoredPlan::plan).filter(p -> p.status() == PlanStatus.CLOSED).forEach(p -> {
            list(p.assignments()).forEach(a -> used.add(a.shiftId()));
            store.period(p.month()).ifPresent(q -> {
                list(q.wishes()).forEach(w -> used.add(w.shiftId()));
                list(q.fixed()).forEach(f -> used.add(f.shiftId()));
                list(q.previousDuties()).forEach(d -> used.add(d.shiftId()));
            });
        });
        Set<String> present = list(raw.shifts()).stream().map(ShiftType::id).collect(Collectors.toSet());
        return store.dataset().map(d -> list(d.shifts())).orElse(List.of()).stream().map(ShiftType::id)
                .filter(id -> used.contains(id) && !present.contains(id)).collect(Collectors.toSet());
    }

    /**
     * The import with the shifts {@code resting} ({@link #restingForClosed}), resting, with their areas and the
     * restrictions of them the import's people have. A state the import gives the whole area ("nur von Hand", "nie")
     * covers the kept shift too, so that it stays a state.
     */
    private Dataset withResting(Dataset raw, Set<String> resting) {
        if (resting.isEmpty()) {
            return raw;
        }
        Dataset current = plans.dataset();
        List<ShiftType> kept = current.shifts().stream().filter(s -> resting.contains(s.id()))
                .map(s -> s.withResting(true)).toList();
        List<Area> areas = new ArrayList<>(list(raw.areas()));
        Set<String> known = areas.stream().map(Area::id).collect(Collectors.toSet());
        // without the mode of its order: withOrders sets it
        list(current.areas()).stream().filter(a -> !known.contains(a.id())
                && kept.stream().anyMatch(s -> a.id().equals(s.areaId())))
                .forEach(a -> areas.add(a.withPriorityMode(null)));
        List<ShiftType> shifts = new ArrayList<>(list(raw.shifts()));
        Set<String> people = list(raw.people()).stream().map(Person::id)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Restriction> rows = new LinkedHashSet<>(list(raw.restrictions()));
        list(current.restrictions()).stream().filter(r -> resting.contains(r.shiftId())
                && people.contains(r.personId())).forEach(rows::add);
        for (ShiftType s : kept) {
            List<String> area = list(raw.shifts()).stream().filter(x -> s.areaId().equals(x.areaId()))
                    .map(ShiftType::id).toList();
            for (String person : area.isEmpty() ? Set.<String>of() : people) {
                for (RestrictionKind kind : RestrictionKind.values()) {
                    if (area.stream().noneMatch(
                            id -> !rows.contains(new Restriction(person, id, null, 0, kind, null, null)))) {
                        rows.add(new Restriction(person, s.id(), null, 0, kind, null, null));
                    }
                }
            }
        }
        shifts.addAll(kept);
        return new Dataset(raw.format(), raw.version(), raw.source(), areas, shifts, raw.demand(), raw.holidays(),
                raw.absenceTypes(), raw.people(), List.copyOf(rows), raw.history(), raw.periods());
    }

    /**
     * Changes kept from Dispofold carry a person's restrictions as rows; a state of an area ("nur von Hand", "nie") that
     * still covers every shift the area had here gets the rows of the area's new shifts too, so that it stays a state.
     * The shifts {@code kept} for closed months say nothing here: their rows are always the ones of before.
     */
    static Dataset carryStates(Dataset before, Dataset merged, Set<String> kept) {
        if (before == null) {
            return merged;
        }
        Dataset view = AreaStates.fold(before);
        Map<String, List<String>> oldShifts = new HashMap<>();
        list(before.shifts()).stream().filter(s -> !kept.contains(s.id()))
                .forEach(s -> oldShifts.computeIfAbsent(s.areaId(), k -> new ArrayList<>()).add(s.id()));
        Set<String> onlyKept = list(before.shifts()).stream().map(ShiftType::areaId)
                .filter(a -> !oldShifts.containsKey(a)).collect(Collectors.toSet());
        Map<String, Person> now = new HashMap<>();
        list(merged.people()).forEach(p -> now.put(p.id(), p));
        List<Restriction> rows = new ArrayList<>(list(merged.restrictions()));
        Set<Restriction> present = new HashSet<>(rows);
        for (Person p : list(view.people())) {
            Person q = now.get(p.id());
            if (p.areaStates() == null || q == null) {
                continue;
            }
            p.areaStates().forEach((area, kind) -> {
                boolean carried = list(q.areaIds()).contains(area) && !onlyKept.contains(area) && oldShifts.getOrDefault(area, List.of()).stream()
                        .noneMatch(s -> !present.contains(new Restriction(p.id(), s, null, 0, kind, null, null)));
                if (!carried) {
                    return;
                }
                for (ShiftType s : list(merged.shifts())) {
                    Restriction r = new Restriction(p.id(), s.id(), null, 0, kind, null, null);
                    if (area.equals(s.areaId()) && present.add(r)) {
                        rows.add(r);
                    }
                }
            });
        }
        return rows.size() == list(merged.restrictions()).size() ? merged
                : new Dataset(merged.format(), merged.version(), merged.source(), merged.areas(), merged.shifts(),
                        merged.demand(), merged.holidays(), merged.absenceTypes(), merged.people(), rows,
                        merged.history(), merged.periods());
    }

    /** Called with the locks of all months held, so no solve or closing can start in between. */
    private ImportSummary saveChecked(Dataset raw, DatasetValidator.Result result, Kept kept, JsonNode applied,
            Set<String> forClosed) {
        Dataset d = result.dataset();
        // people kept for closed months lose their cells and inputs in open months from their exclusion on, as they
        // would have lost them all without being kept
        Map<String, LocalDate> goneFrom = new HashMap<>();
        d.people().stream().filter(p -> forClosed.contains(p.id()) && p.excludedFrom() != null)
                .forEach(p -> goneFrom.put(p.id(), p.excludedFrom()));
        // any month being planned, not only the imported ones: a run stores its plan on the master data it started with
        for (YearMonth m : Stream.of(d.periods().stream().map(Period::month), store.periodMonths().stream(),
                store.plans().stream().map(p -> p.plan().month())).flatMap(s -> s).distinct().sorted().toList()) {
            if (plans.isSolving(m)) {
                throw ApiErrors.error(Status.CONFLICT, "import.solving", Map.of("month", m.toString()),
                        "Für einen Monat läuft gerade eine Planung");
            }
        }
        for (Period p : d.periods()) {
            // A closed month may come back unchanged (a dataset exported from here); it then stays as it is.
            if (plans.isClosed(p.month()) && !store.period(p.month()).map(p::equals).orElse(false)) {
                throw ApiErrors.error(Status.CONFLICT, "import.closed", Map.of("month", p.month().toString()),
                        "Ein importierter Monat ist abgeschlossen");
            }
        }
        Dataset master = master(d);
        Dataset baseline = master(raw);
        // a flag volunteer or a resting shift kept from Dispofold is no change since the import: the next import asks
        // nothing for it
        store.saveImport(master, MasterDataService.track(store.datasetState().ids(), master), baseline, applied,
                master.equals(baseline) || withoutHeld(master).equals(withoutHeld(baseline)));
        for (Period p : d.periods()) {
            if (!plans.isClosed(p.month())) {
                plans.savePeriod(p, null);
            }
        }
        // the inputs of the other open months without people and shifts that are gone
        leftInputs(d, goneFrom).forEach(p -> plans.savePeriod(p, null));
        // after the months: saving one writes its new Vorgaben into its plan
        leftCells(d, goneFrom).forEach((m, cells) -> {
            plans.saveCells(m, cells);
            plans.rescore(m);
        });
        return new ImportSummary(d.source(), d.people().size(), d.areas().size(), d.shifts().size(),
                d.periods().stream().map(p -> p.month().toString()).toList(), result.warnings(),
                kept == null ? 0 : kept.changes().count(), kept == null ? List.of() : kept.changes().notes());
    }

    /**
     * The cells that stay in each plan of an open month that has cells of people or shifts the new master data do not
     * have (the plan of an earlier dataset, e.g. the demo data before a real import); plans without such cells are
     * left out, and so are months being planned (the run stores its own plan at its end).
     */
    private Map<YearMonth, List<PlanAssignment>> leftCells(Dataset d, Map<String, LocalDate> goneFrom) {
        Set<String> people = d.people().stream().map(Person::id).collect(Collectors.toSet());
        Set<String> shifts = d.shifts().stream().map(ShiftType::id).collect(Collectors.toSet());
        Map<YearMonth, List<PlanAssignment>> left = new HashMap<>();
        for (StoredPlan stored : store.plans()) {
            Plan p = stored.plan();
            if (p.status() == PlanStatus.CLOSED || plans.isSolving(p.month())) {
                continue;
            }
            List<PlanAssignment> cells = p.assignments().stream().filter(a -> people.contains(a.personId())
                    && !gone(goneFrom, a.personId(), a.date())
                    && (a.shiftId() == null || shifts.contains(a.shiftId()))).toList();
            if (cells.size() < p.assignments().size()) {
                left.put(p.month(), cells);
            }
        }
        return left;
    }

    /**
     * The inputs of each open month that the import does not bring, without the absences, wishes, Vorgaben and duties
     * of the previous month of people or shifts the new master data do not have; months without such entries are left
     * out, and so are months being planned.
     */
    private List<Period> leftInputs(Dataset d, Map<String, LocalDate> goneFrom) {
        Set<String> people = d.people().stream().map(Person::id).collect(Collectors.toSet());
        Set<String> shifts = d.shifts().stream().map(ShiftType::id).collect(Collectors.toSet());
        Set<YearMonth> imported = d.periods().stream().map(Period::month).collect(Collectors.toSet());
        List<Period> left = new ArrayList<>();
        for (YearMonth m : store.periodMonths()) {
            if (imported.contains(m) || plans.isClosed(m) || plans.isSolving(m)) {
                continue;
            }
            Period p = store.period(m).orElseThrow();
            Period kept = new Period(m, list(p.absences()).stream().filter(a -> people.contains(a.personId())
                    && !gone(goneFrom, a.personId(), a.date())).toList(),
                    list(p.wishes()).stream().filter(w -> people.contains(w.personId())
                            && !gone(goneFrom, w.personId(), w.date())
                            && (w.shiftId() == null || shifts.contains(w.shiftId()))).toList(),
                    list(p.fixed()).stream().filter(f -> people.contains(f.personId())
                            && !gone(goneFrom, f.personId(), f.date())
                            && (f.shiftId() == null || shifts.contains(f.shiftId()))).toList(),
                    list(p.previousDuties()).stream().filter(x -> people.contains(x.personId())
                            && !gone(goneFrom, x.personId(), x.date())
                            && (x.shiftId() == null || shifts.contains(x.shiftId()))).toList());
            if (!kept.equals(new Period(m, list(p.absences()), list(p.wishes()), list(p.fixed()),
                    list(p.previousDuties())))) {
                left.add(kept);
            }
        }
        return left;
    }

    /** Whether the person's entry on this day goes with the person's exclusion (see {@link #saveChecked}). */
    private static boolean gone(Map<String, LocalDate> goneFrom, String personId, LocalDate date) {
        LocalDate from = goneFrom.get(personId);
        return from != null && date != null && !date.isBefore(from);
    }

    /**
     * The import with the people it leaves out who are excluded in Dispofold or were at the last import, or whom its
     * section {@code appliedCorrections} lists as excluded (the source left them out for that): they stay excluded,
     * with their history, their restrictions of known shifts, and their known areas, so that the closed months keep
     * them.
     * The exclusion keeps its day from the last import, else from Dispofold, else the first day after the last
     * closed month. Part of the import (and its baseline), so they are no change since it.
     */
    private Dataset withExcluded(Dataset raw, JsonNode applied, Set<String> forClosed) {
        Dataset current = store.dataset().orElse(null);
        if (current == null) {
            return raw;
        }
        Set<String> listed = new HashSet<>();
        if (applied != null) {
            applied.path("people").fields().forEachRemaining(e -> {
                if (e.getValue().path(Corrections.EXCLUDE).booleanValue()) {
                    listed.add(e.getKey());
                }
            });
        }
        Map<String, LocalDate> before = new HashMap<>();
        store.baseline().ifPresent(b -> list(b.people()).stream().filter(p -> p.excludedFrom() != null)
                .forEach(p -> before.put(p.id(), p.excludedFrom())));
        // also excluded at the last import and taken back since: keeping the changes takes it back again
        Set<String> present = list(raw.people()).stream().map(Person::id).collect(Collectors.toSet());
        List<Person> left = list(current.people()).stream().filter(p -> !present.contains(p.id())
                && (p.excludedFrom() != null || listed.contains(p.id()) || before.containsKey(p.id())
                        || forClosed.contains(p.id()))).toList();
        if (left.isEmpty()) {
            return raw;
        }
        List<YearMonth> closed = store.plans().stream().map(StoredPlan::plan)
                .filter(p -> p.status() == PlanStatus.CLOSED).map(Plan::month).toList();
        List<YearMonth> months = Stream.of(store.periodMonths().stream(),
                store.plans().stream().map(p -> p.plan().month()), list(raw.periods()).stream().map(Period::month))
                .flatMap(m -> m).toList();
        LocalDate start = MasterDataService.exclusionStart(closed, months);
        Set<String> areas = list(raw.areas()).stream().map(Area::id).collect(Collectors.toSet());
        Set<String> shifts = list(raw.shifts()).stream().map(ShiftType::id).collect(Collectors.toSet());
        YearMonth firstPlanned = list(raw.periods()).stream().map(Period::month).min(YearMonth::compareTo)
                .orElse(null);
        Map<String, Boolean> sourceVolunteer = new HashMap<>();
        store.baseline().ifPresent(b -> list(b.people()).forEach(p -> sourceVolunteer.put(p.id(), p.volunteer())));
        List<Person> people = new ArrayList<>(list(raw.people()));
        List<Restriction> restrictions = new ArrayList<>(list(raw.restrictions()));
        List<HistoryEntry> history = new ArrayList<>(list(raw.history()));
        Set<String> ids = left.stream().map(Person::id).collect(Collectors.toSet());
        for (Person p : left) {
            ShiftMix mix = p.shiftMix();
            for (String a : list(p.areaIds())) {
                mix = mix == null || areas.contains(a) ? mix : mix.withoutArea(a);
            }
            people.add(new Person(p.id(), p.firstName(), p.lastName(), p.shortName(), p.weeklyHours(),
                    list(p.areaIds()).stream().filter(areas::contains).toList(), p.hoursAccount(),
                    p.compRestBalance(), p.familyRules(), p.externalId(), p.entryDate(), p.exitDate(), mix,
                    before.getOrDefault(p.id(), p.excludedFrom() != null ? p.excludedFrom() : start), p.areaSources(),
                    p.areaStates(), p.dutyHistory(), p.usualLengths(), p.areaPriority(),
                    // the baseline keeps what the source brought last, so that a hand change stays one (withVolunteerHeld)
                    sourceVolunteer.getOrDefault(p.id(), false)));
        }
        list(current.restrictions()).stream().filter(r -> ids.contains(r.personId())
                && (r.shiftId() == null || shifts.contains(r.shiftId()))).forEach(restrictions::add);
        list(current.history()).stream().filter(h -> ids.contains(h.personId()) && (firstPlanned == null
                || h.month() != null && h.month().compareTo(firstPlanned.toString()) < 0)).forEach(history::add);
        return new Dataset(raw.format(), raw.version(), raw.source(), raw.areas(), raw.shifts(), raw.demand(),
                raw.holidays(), raw.absenceTypes(), people, restrictions, history, raw.periods());
    }

    /**
     * The credit of an absence type, whether it protects the whole day and the sick note's type are set in
     * Dispofold: a type of the import without a credit or a whole day setting keeps the stored one, and an import that
     * marks no type as the sick note's keeps the stored mark.
     */
    private Dataset withCredits(Dataset raw) {
        Dataset current = store.dataset().orElse(null);
        if (current == null || raw.absenceTypes() == null) {
            return raw;
        }
        Map<String, AbsenceCredit> credits = new HashMap<>();
        list(current.absenceTypes()).stream().filter(t -> t.credit() != null)
                .forEach(t -> credits.put(t.code(), t.credit()));
        Map<String, Boolean> wholeDays = new HashMap<>();
        list(current.absenceTypes()).stream().filter(t -> t.wholeDay() != null)
                .forEach(t -> wholeDays.put(t.code(), t.wholeDay()));
        String sick = raw.absenceTypes().stream().anyMatch(AbsenceType::sick) ? null
                : list(current.absenceTypes()).stream().filter(AbsenceType::sick).map(AbsenceType::code).findFirst()
                        .orElse(null);
        List<AbsenceType> types = raw.absenceTypes().stream().map(t -> {
            boolean keepSick = sick != null && sick.equals(t.code());
            if ((t.credit() != null || !credits.containsKey(t.code())) && !keepSick
                    && (t.wholeDay() != null || !wholeDays.containsKey(t.code()))) {
                return t;
            }
            return new AbsenceType(t.code(), t.name(), t.reducesTarget(), t.chargesAccount(), t.compensatoryRest(),
                    t.color(), t.credit() != null ? t.credit() : credits.get(t.code()), t.sick() || keepSick,
                    t.wholeDay() != null ? t.wholeDay() : wholeDays.get(t.code()));
        }).toList();
        return new Dataset(raw.format(), raw.version(), raw.source(), raw.areas(), raw.shifts(), raw.demand(),
                raw.holidays(), types, raw.people(), raw.restrictions(), raw.history(), raw.periods());
    }

    /**
     * The usual lengths set in Dispofold (Person#usualLengths): no source delivers them, so every import takes them
     * over from the stored person with the same id, with or without keeping the changes, unless the import brings its
     * own. A person the import drops loses them; one it keeps without the file (excluded in Dispofold, or for a closed
     * month) keeps them. Part of what was taken over (the baseline), so no change since.
     */
    private Dataset withUsualLengths(Dataset raw) {
        Dataset current = store.dataset().orElse(null);
        if (current == null || raw.people() == null) {
            return raw;
        }
        Map<String, List<Integer>> set = new HashMap<>();
        list(current.people()).stream().filter(p -> p.usualLengths() != null && !p.usualLengths().isEmpty())
                .forEach(p -> set.put(p.id(), p.usualLengths()));
        if (set.isEmpty()) {
            return raw;
        }
        List<Person> people = raw.people().stream().map(p -> p == null || !set.containsKey(p.id())
                || (p.usualLengths() != null && !p.usualLengths().isEmpty()) ? p : p.withUsualLengths(set.get(p.id())))
                .toList();
        return new Dataset(raw.format(), raw.version(), raw.source(), raw.areas(), raw.shifts(), raw.demand(),
                raw.holidays(), raw.absenceTypes(), people, raw.restrictions(), raw.history(), raw.periods());
    }

    /**
     * The flag volunteer (Person#volunteer) set in Dispofold: a value that differs from the one the last import brought
     * (the baseline) stays through every import, with or without keeping the changes, as long as the person stays;
     * otherwise the value of this import counts. Only the master data get it: the baseline keeps what the source
     * brought, so that the hand change stays one for the next import. Without a baseline every flag set counts as a
     * change.
     */
    private Dataset withVolunteerHeld(Dataset merged) {
        Dataset current = store.dataset().orElse(null);
        if (current == null || merged.people() == null) {
            return merged;
        }
        Dataset base = store.baseline().orElse(null);
        Map<String, Boolean> was = new HashMap<>();
        if (base != null) {
            list(base.people()).forEach(p -> was.put(p.id(), p.volunteer()));
        }
        Map<String, Boolean> hand = new HashMap<>();
        list(current.people()).forEach(p -> {
            if (p.volunteer() != was.getOrDefault(p.id(), false)) {
                hand.put(p.id(), p.volunteer());
            }
        });
        if (hand.isEmpty()) {
            return merged;
        }
        boolean[] changed = {false};
        List<Person> people = merged.people().stream().map(p -> {
            Boolean value = p == null ? null : hand.get(p.id());
            if (value == null || value == p.volunteer()) {
                return p;
            }
            changed[0] = true;
            return p.withVolunteer(value);
        }).toList();
        return !changed[0] ? merged : new Dataset(merged.format(), merged.version(), merged.source(), merged.areas(),
                merged.shifts(), merged.demand(), merged.holidays(), merged.absenceTypes(), people,
                merged.restrictions(), merged.history(), merged.periods());
    }

    /**
     * Whether a shift rests (ShiftType#resting), set in Dispofold: held through every import like the flag volunteer,
     * as long as the import has the shift; the shifts {@code kept} for closed months rest in any case.
     */
    private Dataset withRestingHeld(Dataset merged, Set<String> kept) {
        Dataset current = store.dataset().orElse(null);
        if (current == null || merged.shifts() == null) {
            return merged;
        }
        Set<String> was = store.baseline().map(ImportResource::resting).orElse(Set.of());
        Map<String, Boolean> hand = new HashMap<>();
        list(current.shifts()).stream().filter(s -> !kept.contains(s.id()) && s.resting() != was.contains(s.id()))
                .forEach(s -> hand.put(s.id(), s.resting()));
        List<ShiftType> shifts = merged.shifts().stream()
                .map(s -> s.withResting(hand.getOrDefault(s.id(), s.resting()))).toList();
        return shifts.equals(merged.shifts()) ? merged : merged.withShifts(shifts);
    }

    private static Set<String> resting(Dataset d) {
        return list(d.shifts()).stream().filter(ShiftType::resting).map(ShiftType::id).collect(Collectors.toSet());
    }

    /** Without what an import holds from Dispofold although the baseline does not have it. */
    private static Dataset withoutHeld(Dataset given) {
        Dataset d = given.withoutResting();
        return new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(),
                d.absenceTypes(), list(d.people()).stream().map(p -> p.withVolunteer(false)).toList(),
                d.restrictions(), d.history(), d.periods());
    }

    /**
     * The orders of the areas set in Dispofold (Person#areaPriority, Area#priorityMode), taken over like the usual
     * lengths, unless the file brings an order of its own (a dataset exported from Dispofold): then only that one,
     * without the places of people kept without the file.
     */
    private Dataset withOrders(Dataset raw, Dataset file) {
        Dataset current = store.dataset().orElse(null);
        if (current == null || raw.people() == null || raw.areas() == null || !ordered(current)) {
            return raw;
        }
        if (ordered(file)) {
            Set<String> own = list(file.people()).stream().map(Person::id).collect(Collectors.toSet());
            return new Dataset(raw.format(), raw.version(), raw.source(), raw.areas(), raw.shifts(), raw.demand(),
                    raw.holidays(), raw.absenceTypes(), raw.people().stream()
                            .map(p -> own.contains(p.id()) ? p : p.withAreaPriority(null)).toList(),
                    raw.restrictions(), raw.history(), raw.periods());
        }
        Map<String, Map<String, Integer>> places = new HashMap<>();
        list(current.people()).stream().filter(p -> p.areaPriority() != null)
                .forEach(p -> places.put(p.id(), p.areaPriority()));
        Map<String, PriorityMode> modes = new HashMap<>();
        list(current.areas()).stream().filter(a -> a.priorityMode() != null)
                .forEach(a -> modes.put(a.id(), a.priorityMode()));
        return new Dataset(raw.format(), raw.version(), raw.source(),
                raw.areas().stream().map(a -> a.withPriorityMode(modes.get(a.id()))).toList(), raw.shifts(),
                raw.demand(), raw.holidays(), raw.absenceTypes(),
                raw.people().stream().map(p -> p.withAreaPriority(places.get(p.id()))).toList(), raw.restrictions(),
                raw.history(), raw.periods());
    }

    private static boolean ordered(Dataset d) {
        return list(d.people()).stream().anyMatch(p -> p.areaPriority() != null)
                || list(d.areas()).stream().anyMatch(a -> a.priorityMode() != null);
    }

    /** The master data of a dataset: without periods. */
    private static Dataset master(Dataset d) {
        return new Dataset(d.format(), d.version(), d.source(), d.areas(), d.shifts(), d.demand(), d.holidays(),
                d.absenceTypes(), d.people(), d.restrictions(), d.history(), List.of());
    }

    private static <T> List<T> list(List<T> items) {
        return items == null ? List.of() : items;
    }
}
