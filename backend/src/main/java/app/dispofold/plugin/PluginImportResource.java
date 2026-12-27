package app.dispofold.plugin;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response.Status;

import com.fasterxml.jackson.databind.JsonNode;

import app.dispofold.api.ApiErrors;
import app.dispofold.api.ImportResource;
import app.dispofold.api.ImportResource.ImportPreview;
import app.dispofold.api.ImportResource.ImportSummary;
import app.dispofold.plugin.api.ImportSource;
import app.dispofold.store.Store;
import app.dispofold.store.Writes;

/**
 * The import from a plugin's import source: the same as an uploaded dataset ({@link ImportResource}), with the
 * plugin's request (its own JSON) as body. 404 while the plugin is off ({@link PluginGate}) or has no import source.
 */
@Writes
@Path("/api/import/plugin/{id}")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed("planner")
public class PluginImportResource {

    @Inject
    Plugins plugins;

    @Inject
    ImportResource imports;

    @Inject
    Store store;

    @POST
    public ImportSummary run(@PathParam("id") String id, @QueryParam("replace") boolean replace,
            @QueryParam("keep") boolean keep, @QueryParam("askLoss") boolean askLoss, JsonNode request) {
        // the loaded corrections file as the source can see it: only that one counts as applied by this import
        String loaded = store.loadedCorrections().map(Store.LoadedCorrections::doc).orElse(null);
        Set<String> fromSource = demandFromSource(request);
        ImportSource.Data data = load(id, request);
        knownAreas(fromSource, data);
        if (askLoss) {
            imports.askLoss(data.dataset());
        }
        return imports.importDataset(data.dataset(), data.appliedCorrections(), replace, keep, loaded, fromSource);
    }

    @POST
    @Path("preview")
    public ImportPreview preview(@PathParam("id") String id, JsonNode request) {
        Set<String> fromSource = demandFromSource(request);
        ImportSource.Data data = load(id, request);
        knownAreas(fromSource, data);
        return imports.preview(data.dataset(), data.appliedCorrections(), fromSource);
    }

    /** 400 {@code import.demandArea} for an area of the choice that the source does not bring. */
    private static void knownAreas(Set<String> fromSource, ImportSource.Data data) {
        Set<String> areas = new HashSet<>();
        if (data.dataset().areas() != null) {
            data.dataset().areas().forEach(a -> areas.add(a.id()));
        }
        for (String area : new java.util.TreeSet<>(fromSource)) {
            if (!areas.contains(area)) {
                throw ApiErrors.error(Status.BAD_REQUEST, "import.demandArea", Map.of("areaId", area),
                        "demandFromSource nennt einen Bereich, den die Quelle nicht kennt: " + area);
            }
        }
    }

    /**
     * The areas whose demand comes from the source again ({@code "demandFromSource": [areaId, …]} in the request):
     * keeping the changes made in Dispofold leaves out their demand. The source takes it from the same request (see
     * {@link ImportSource#load}). 400 unless a list of area ids.
     */
    private static Set<String> demandFromSource(JsonNode request) {
        JsonNode list = request == null ? null : request.get("demandFromSource");
        Set<String> areas = new HashSet<>();
        if (list == null || list.isNull()) {
            return areas;
        }
        boolean ids = list.isArray();
        for (JsonNode a : list) {
            ids &= a.isTextual();
            areas.add(a.asText());
        }
        if (!ids) {
            throw ApiErrors.error(Status.BAD_REQUEST, "import.parse",
                    "demandFromSource muss eine Liste von Bereichs-IDs sein");
        }
        return areas;
    }

    private ImportSource.Data load(String id, JsonNode request) {
        ImportSource source = plugins.active(id).flatMap(p -> p.importSource()).orElseThrow(
                () -> ApiErrors.error(Status.NOT_FOUND, "plugin.unknown", "Diese Erweiterung hat keinen Import"));
        ImportSource.Data data = source.load(request);
        if (data == null || data.dataset() == null) {
            throw ApiErrors.error(Status.BAD_REQUEST, "import.parse", "Die Erweiterung lieferte keinen Datensatz");
        }
        return data;
    }
}
