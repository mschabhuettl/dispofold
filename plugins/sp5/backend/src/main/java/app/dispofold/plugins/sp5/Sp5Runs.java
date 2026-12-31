package app.dispofold.plugins.sp5;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response.Status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.model.Area;
import app.dispofold.model.Dataset;
import app.dispofold.model.Period;
import app.dispofold.plugin.api.PluginErrors;
import app.dispofold.plugins.sp5.port.Py;
import app.dispofold.plugins.sp5.port.Sp5Export;

/**
 * The last run of the export without an import (one per server, replaced by the next, gone after a restart): its
 * summary, its report and, for the comparison, its dataset with and without the corrections file.
 */
@ApplicationScoped
public class Sp5Runs {

    @Inject
    Sp5Plugin plugin;

    @Inject
    ObjectMapper mapper;

    private Run last;

    /** How long GET lauf waits for the folder to say whether the last run is still current. */
    Duration deadline = Duration.ofSeconds(3);

    /** How long that answer holds for the same run and the same settings: the requests of one page read once. */
    Duration fresh = Duration.ofSeconds(3);

    /** The last such check: its run and settings, when it started, its answer (maybe still being read). */
    private record Probe(String key, Instant at, Future<Boolean> answer) {
    }

    private Probe probe;

    /** The last reading of the folder's months: its key, its answer (maybe still being read). */
    private record MonthsProbe(String key, Future<Map<String, Object>> answer) {
    }

    private MonthsProbe monthsProbe;

    /** How long GET monate waits: a whole reading of both duty tables, longer than the check of the last run. */
    Duration monthsDeadline = Duration.ofSeconds(10);

    /** Reads the months of a folder ({@link Sp5Codes#monthsOf(Path, YearMonth)} unless a test hangs it). */
    java.util.function.BiFunction<Path, YearMonth, Map<String, Object>> readMonths;

    /**
     * The folder's months within the deadline, read off the request's thread, folder lookup included, on a thread of
     * their own (the check of the last run keeps its two): a share that does not answer holds that one thread, not a
     * request; a request meanwhile for the same folder and month joins that reading (503 {@code plugin.sp5.folderSlow}
     * when it is not done in time). {@code which} names the folder (the settings' root and path), {@code folder} finds it.
     */
    Map<String, Object> months(String which, Callable<Path> folder, YearMonth today) {
        String key = which + "\n" + today;
        Future<Map<String, Object>> answer;
        synchronized (this) {
            MonthsProbe p = monthsProbe;
            if (p == null || !p.key().equals(key) || p.answer().isDone()) {
                Callable<Map<String, Object>> read = () -> {
                    Path path = folder.call();
                    return readMonths != null ? readMonths.apply(path, today) : Sp5Codes.monthsOf(path, today);
                };
                p = new MonthsProbe(key, monthReaders.submit(read));
                monthsProbe = p;
            }
            answer = p.answer();
        }
        try {
            return answer.get(monthsDeadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw PluginErrors.error(Status.SERVICE_UNAVAILABLE, "plugin.sp5.folderSlow", Map.of(),
                    "Der Ordner antwortet nicht rechtzeitig");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    /** One daemon thread for the months: a hanging share costs the check of the last run none of its two. */
    private final ExecutorService monthReaders = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sp5-months");
        t.setDaemon(true);
        return t;
    });

    /**
     * Reads the folder off the requests' threads, on at most two daemon threads of their own (a virtual thread would
     * pin its carrier while a share hangs): a share that hangs keeps only those, later checks wait and time out.
     */
    private final ExecutorService probes = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "sp5-folder-probe");
        t.setDaemon(true);
        return t;
    });

    // the JDK's logger: plugins use only the plugin API, the model and the platform (PluginArchitectureTest)
    private static final System.Logger LOG = System.getLogger(Sp5Runs.class.getName());

    /** Reads the inputs of a request now, the folder included ({@link Sp5Plugin#inputs} unless a test hangs it). */
    Function<JsonNode, Sp5Plugin.Inputs> readNow;

    /**
     * What a run was made from: its request, the mapping, the options and the folder's files (name, size, time of
     * change) in {@code base}, the corrections file in {@code corrections}.
     */
    record Fingerprint(byte[] base, byte[] corrections) {
    }

    /** One run: what it was asked, made with and gave. */
    final class Run {
        final String id = UUID.randomUUID().toString();
        final ObjectNode request;
        final Sp5Plugin.Inputs inputs;
        final Fingerprint fingerprint;
        final Sp5Export.Result result;
        final Dataset dataset;
        final Instant ranAt;
        /** The folder's months as the run read it (Sp5Codes#monthsOf(Path)), for the month before and empty history. */
        final Map<String, Object> folderMonths;
        private Dataset withoutCorrections;
        /** Without the run's lock: withoutCorrections holds that one while it reads from a share that may hang. */
        private final AtomicReference<String> lastReason = new AtomicReference<>();

        Run(ObjectNode request, Sp5Plugin.Inputs inputs, Fingerprint fingerprint, Sp5Export.Result result,
                Dataset dataset, Instant ranAt) {
            this.request = request;
            this.inputs = inputs;
            this.fingerprint = fingerprint;
            this.result = result;
            this.dataset = dataset;
            this.ranAt = ranAt;
            this.folderMonths = Sp5Codes.monthsOf(inputs.request().folder());
        }

        List<YearMonth> months() {
            return dataset.periods().stream().map(Period::month).toList();
        }

        /** The same request run without the corrections file, made once when first asked for. */
        synchronized Dataset withoutCorrections() {
            if (withoutCorrections == null) {
                // made later from the folder and the mapping as they are then: only if those are still the run's
                if (!Arrays.equals(fingerprint(plugin.inputs(request)).base(), fingerprint.base())) {
                    throw stale();
                }
                Sp5Export.Request r = inputs.request();
                withoutCorrections = r.corrections() == null ? dataset
                        : plugin.data(plugin.export(new Sp5Export.Request(r.folder(), r.month(), r.to(),
                                r.historyMonths(), r.areasFromHistory(), r.shiftsFromHistory(), r.demand(),
                                r.mixMinDuties(), r.hiddenShiftsMonths(), r.recentMonths(), r.mapping(), null,
                                r.nightsFair(), r.areaSource(), r.historyAreaDuties(), r.demandMax(),
                                r.shiftUsage(), r.dutyHistory(), r.newAreaMonths(), r.newAreaDemand(),
                                r.skipTimeSpans(), r.wholeMinimum(), r.nightMinima())))
                                .dataset();
            }
            return withoutCorrections;
        }

        /**
         * Whether the stored settings (with their options), the folder and the corrections still read what the run
         * showed: else Daten übernehmen asks to read again. Null when the folder does not answer within the deadline
         * (a share out of reach): Daten übernehmen then says so. One reading for the same run and settings for a few
         * seconds; a reading that hangs is not started again while it hangs.
         */
        Boolean current() {
            String key = id + "\n" + plugin.state();
            Future<Boolean> answer;
            synchronized (Sp5Runs.this) {
                Probe p = probe;
                if (p == null || !p.key().equals(key)
                        || (p.answer().isDone() && p.at().plus(fresh).isBefore(Instant.now()))) {
                    Callable<Boolean> read = this::readsAsShown;
                    p = new Probe(key, Instant.now(), probes.submit(read));
                    probe = p;
                }
                answer = p.answer();
            }
            try {
                return answer.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                unchecked("deadline");
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            } catch (ExecutionException e) {
                unchecked(e.getCause() == null ? "unknown" : e.getCause().getClass().getSimpleName());
                return false;
            }
        }

        /** Logs once per run and reason why its check gave no answer: a code or a class, never a path or a name. */
        private void unchecked(String reason) {
            if (reason.equals(lastReason.getAndSet(reason))) {
                return;
            }
            LOG.log(System.Logger.Level.INFO, "Last run {0}: not checked as current ({1})", id, reason);
        }

        /** Whether the settings, the folder and the corrections read now give the run's fingerprint. */
        private Boolean readsAsShown() {
            ObjectNode asked = mapper.createObjectNode();
            asked.set("month", request.get("month"));
            asked.set("to", request.get("to"));
            try {
                Fingerprint now = fingerprint(readNow != null ? readNow.apply(asked) : plugin.inputs(asked));
                return Arrays.equals(fingerprint.base(), now.base())
                        && Arrays.equals(fingerprint.corrections(), now.corrections());
            } catch (RuntimeException e) {
                // a code of the error the settings or the folder gave (plugin.sp5.noFolder, files.notFound, ...)
                String code = e instanceof WebApplicationException w && w.getResponse().getEntity() != null
                        ? mapper.valueToTree(w.getResponse().getEntity()).path("code").asText("") : "";
                unchecked(code.isEmpty() ? e.getClass().getSimpleName() : code);
                return false;
            }
        }

        Map<String, Object> summary() {
            Map<String, Object> counts = new LinkedHashMap<>();
            counts.put("people", size(dataset.people()));
            counts.put("areas", size(dataset.areas()));
            counts.put("shifts", size(dataset.shifts()));
            counts.put("demandRules", size(dataset.demand()));
            counts.put("areasWithoutDemand", withoutDemand().size());
            // of those, the new areas that keep the demand of the whole history (the report names them as new)
            counts.put("newAreasWithoutDemand", (int) result.newAreas().stream().filter(a -> !a.taken()
                    && dataset.demand().stream().noneMatch(d -> a.areaId().equals(d.areaId()) && d.min() > 0)).count());
            counts.put("duties", dataset.periods().stream().mapToInt(p -> size(p.fixed())).sum());
            counts.put("previousDuties", dataset.periods().stream().mapToInt(p -> size(p.previousDuties())).sum());
            counts.put("absences", dataset.periods().stream().mapToInt(p -> size(p.absences())).sum());
            counts.put("warnings", result.warnings().size());
            counts.put("reportRows", result.reportRows().size());
            counts.put("corrections", result.reportRows().stream().filter(r -> "korrektur".equals(r.get(0)))
                    .count());
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("id", id);
            s.put("request", request);
            s.put("months", months().stream().map(YearMonth::toString).toList());
            s.put("ranAt", ranAt.toString());
            s.put("counts", counts);
            s.put("corrections", inputs.correctionsFile() != null);
            s.put("previousMonth", previousMonth());
            s.put("emptyHistory", emptyHistory());
            s.put("current", current());
            return s;
        }

        /**
         * The month before the first planning month when it is not planned in the folder, by the folder's months
         * when the run read it, as the step Monat einlesen counts them (see {@link Sp5Runs#previousMonth(Map, YearMonth)}), whatever the
         * months of history.
         */
        private Map<String, Object> previousMonth() {
            return Sp5Runs.previousMonth(folderMonths, months().get(0));
        }

        /**
         * The months of the history without any duty in the folder (before its first month with duties, or a gap):
         * they count as days nobody was on duty, so they press the demand of the history down. None when the folder
         * gives no months.
         */
        @SuppressWarnings("unchecked")
        private List<String> emptyHistory() {
            Map<String, Integer> folder = (Map<String, Integer>) folderMonths.get("months");
            int history = request.path("options").path("historyMonths").asInt();
            YearMonth first = months().get(0);
            if (folder.isEmpty()) {
                return List.of();
            }
            List<String> empty = new java.util.ArrayList<>();
            for (int i = history; i >= 1; i--) {
                String m = first.minusMonths(i).toString();
                if (folder.getOrDefault(m, 0) == 0) {
                    empty.add(m);
                }
            }
            return empty;
        }

        /** The areas no demand rule asks anyone for: nobody would be planned there. */
        private List<Area> withoutDemand() {
            // a minimum for single dates only (rules with a date) leaves every other day without one
            return dataset.areas().stream().filter(a -> dataset.demand().stream()
                    .noneMatch(d -> a.id().equals(d.areaId()) && d.date() == null && d.min() > 0)).toList();
        }

        /** The dates on which an area has a minimum above 0 by a rule for that date, in order. */
        private List<String> minimumDates(Area area) {
            return dataset.demand().stream().filter(d -> area.id().equals(d.areaId()) && d.date() != null && d.min() > 0)
                    .map(d -> d.date().toString()).distinct().sorted().toList();
        }

        /** The report's rows as objects of their non-empty columns, as the CSV writes them, and the warnings. */
        Map<String, Object> report() {
            List<Map<String, String>> rows = result.reportRows().stream().map(r -> {
                Map<String, String> row = new LinkedHashMap<>();
                for (int i = 0; i < r.size(); i++) {
                    String text = r.get(i) == null ? "" : Py.str(r.get(i));
                    if (!text.isEmpty()) {
                        row.put(Sp5Export.REPORT_HEADER.get(i), text);
                    }
                }
                return row;
            }).toList();
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("columns", Sp5Export.REPORT_HEADER);
            report.put("rows", rows);
            report.put("warnings", result.warnings());
            // not in the files: the name of every area of the dataset, for the ids the table of the information shows
            report.put("areas", dataset.areas().stream().map(a -> {
                Map<String, Object> area = new LinkedHashMap<>();
                area.put("id", a.id());
                area.put("name", a.name());
                return area;
            }).toList());
            // not in the files: the areas for which only the last months of the history give a minimum demand
            report.put("newAreas", result.newAreas().stream().map(a -> {
                Map<String, Object> area = new LinkedHashMap<>();
                area.put("areaId", a.areaId());
                area.put("name", dataset.areas().stream().filter(x -> x.id().equals(a.areaId()))
                        .map(x -> x.name()).findFirst().orElse(a.areaId()));
                area.put("days", a.days());
                area.put("months", a.months());
                area.put("taken", a.taken());
                return area;
            }).toList());
            // not in the files either: the areas without minimum demand by name, with their duties in the history
            // (the sum of their rows Bedarf; null without a history read, which gives no such rows), to see whether
            // an area was seldom or never staffed
            report.put("areasWithoutDemand", withoutDemand().stream().map(a -> {
                List<Map<String, String>> own = rows.stream().filter(r -> "bedarf".equals(r.get("pruefung"))
                        && a.id().equals(r.get("bereich"))).toList();
                Map<String, Object> area = new LinkedHashMap<>();
                area.put("areaId", a.id());
                area.put("name", a.name());
                List<String> dates = minimumDates(a);
                if (!dates.isEmpty()) {
                    area.put("onlyOn", dates);
                }
                area.put("duties", own.isEmpty() ? null
                        : own.stream().mapToLong(r -> Long.parseLong(r.getOrDefault("dienste_historie", "0"))).sum());
                return area;
            }).toList());
            // not in the files either: the minimum of the demand from the history per area both ways (per segment and
            // per post), with where a minimum of the segments falls to 0 per post
            report.put("demandMinimum", result.demandMinimum().stream().map(m -> {
                Map<String, Object> area = new LinkedHashMap<>();
                area.put("areaId", m.areaId());
                area.put("name", areaName(m.areaId()));
                area.put("minutesSegment", m.minutesSegment());
                area.put("minutesPost", m.minutesPost());
                area.put("dayTypes", m.dayTypes());
                area.put("fellToZero", m.fellToZero());
                return area;
            }).toList());
            // the areas whose demand was changed in Dispofold (the corrections' demand, also of those chosen to take
            // it from the source again), and whether the run took theirs from the source
            List<String> chosen = Sp5Plugin.demandFromSource(request);
            List<Map<String, Object>> changed = new java.util.ArrayList<>();
            if (inputs.correctionsFile() != null) {
                try {
                    mapper.readTree(inputs.correctionsFile()).path("demand").fieldNames().forEachRemaining(id -> {
                        // an area this dataset does not have cannot be taken from the source (the import refuses it)
                        if (dataset.areas().stream().noneMatch(x -> x.id().equals(id))) {
                            return;
                        }
                        Map<String, Object> area = new LinkedHashMap<>();
                        area.put("areaId", id);
                        area.put("name", areaName(id));
                        area.put("fromSource", chosen.contains(id));
                        changed.add(area);
                    });
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
            report.put("demandChanged", changed);
            return report;
        }

        private String areaName(String id) {
            return dataset.areas().stream().filter(x -> x.id().equals(id)).map(Area::name).findFirst().orElse(id);
        }
    }

    /**
     * The month before the first planning month when it is not planned in the folder ({@code folder} as
     * {@link Sp5Codes#monthsOf(Path)} gives it) while an earlier month is: with its duties there, the median the
     * months are measured by and the month to choose, the one after the last planned month before it. Null
     * otherwise.
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> previousMonth(Map<String, Object> folder, YearMonth first) {
        String before = first.minusMonths(1).toString();
        List<String> planned = (List<String>) folder.get("planned");
        String last = planned.stream().filter(x -> x.compareTo(before) < 0).reduce((a, b) -> b).orElse(null);
        if (last == null || planned.contains(before)) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("month", before);
        m.put("duties", ((Map<String, Integer>) folder.get("months")).getOrDefault(before, 0));
        m.put("median", folder.get("median"));
        m.put("suggested", YearMonth.parse(last).plusMonths(1).toString());
        return m;
    }

    private static int size(List<?> items) {
        return items == null ? 0 : items.size();
    }

    /** Runs the export of the request (with the corrections, as the import would load it) and keeps it. */
    Run run(JsonNode body) {
        Sp5Plugin.Inputs inputs = plugin.inputs(body);
        Sp5Export.Result result = plugin.export(inputs.request());
        ObjectNode request = mapper.createObjectNode();
        request.put("month", inputs.request().month());
        request.put("to", inputs.request().to());
        ObjectNode options = request.putObject("options");
        Sp5Settings.defaults(mapper).get("options").fieldNames()
                .forEachRemaining(k -> options.set(k, inputs.options().get(k)));
        // the areas whose demand comes from the source again (Sp5Plugin#withoutDemandOf); the import names them too
        SortedSet<String> fromSource = new TreeSet<>(Sp5Plugin.demandFromSource(body));
        if (!fromSource.isEmpty()) {
            request.set("demandFromSource", mapper.valueToTree(fromSource));
        }
        Run run = new Run(request, inputs, fingerprint(inputs), result, plugin.data(result).dataset(),
                Instant.now().truncatedTo(ChronoUnit.SECONDS));
        synchronized (this) {
            last = run;
        }
        return run;
    }

    /**
     * An import of the run {@code id} (the Übersicht's): only while it is the last run and the import reads what it
     * was made from, so that it loads the very dataset the run showed; else 409 {@code plugin.sp5.staleRun}.
     */
    Run check(String id, Sp5Plugin.Inputs inputs, List<String> demandFromSource) {
        Run run;
        synchronized (this) {
            run = last;
        }
        Fingerprint now = fingerprint(inputs);
        if (run == null || !run.id.equals(id) || !Arrays.equals(run.fingerprint.base(), now.base())
                || !Arrays.equals(run.fingerprint.corrections(), now.corrections())
                || !new TreeSet<>(Sp5Plugin.demandFromSource(run.request)).equals(new TreeSet<>(demandFromSource))) {
            throw stale();
        }
        return run;
    }

    private static jakarta.ws.rs.WebApplicationException stale() {
        // href: the step to read again, linked by the message of Daten übernehmen
        return PluginErrors.error(Status.CONFLICT, "plugin.sp5.staleRun", Map.of("href", "#/uebernehmen/sp5/monat"),
                "Seit dem Einlesen hat sich etwas geändert (ein neues Einlesen, Ordner, Zuordnung, Optionen oder"
                        + " Korrekturdatei): bitte im Schritt Monat einlesen neu einlesen");
    }

    /** The fingerprint of an export's inputs (SHA-256). */
    Fingerprint fingerprint(Sp5Plugin.Inputs inputs) {
        Sp5Export.Request r = inputs.request();
        MessageDigest base = sha256();
        update(base, r.month() + "\n" + r.to() + "\n" + inputs.options() + "\n");
        base.update(inputs.mappingFile());
        try (Stream<Path> files = Files.list(r.folder())) {
            for (Path f : files.sorted().toList()) {
                update(base, "\n" + f.getFileName() + "\t" + Files.size(f) + "\t" + Files.getLastModifiedTime(f));
            }
        } catch (IOException e) {
            throw PluginErrors.error(Status.BAD_REQUEST, "plugin.sp5.noFolder", Map.of(), "Der Ordner ist nicht lesbar");
        }
        MessageDigest corrections = sha256();
        if (inputs.correctionsFile() != null) {
            corrections.update(inputs.correctionsFile());
        }
        return new Fingerprint(base.digest(), corrections.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void update(MessageDigest digest, String text) {
        digest.update(text.getBytes(StandardCharsets.UTF_8));
    }

    /** The last run, or 404 {@code plugin.sp5.noRun}. */
    synchronized Run last() {
        if (last == null) {
            throw PluginErrors.error(Status.NOT_FOUND, "plugin.sp5.noRun", Map.of(),
                    "Noch kein Lauf seit dem Start des Servers");
        }
        return last;
    }

    /** Forgets the last run (as a restart does). */
    synchronized void forget() {
        last = null;
    }
}
