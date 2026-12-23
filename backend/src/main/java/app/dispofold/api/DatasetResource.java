package app.dispofold.api;

import java.time.LocalDate;
import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.api.MasterDataService.MasterChange;
import app.dispofold.api.MasterDataService.Removal;
import app.dispofold.model.AreaStates;
import app.dispofold.model.Dataset;
import app.dispofold.model.Restriction;
import app.dispofold.store.Store;
import app.dispofold.store.Store.DatasetState;
import app.dispofold.store.Writes;

/** The master data: read, edit per object (planners), and export with all planning months (planners). */
@Writes
@Path("/api/dataset")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed({ "planner", "viewer" })
public class DatasetResource {

    @Inject
    Store store;

    @Inject
    MasterDataService master;

    @Inject
    ObjectMapper mapper;

    /** The master data with their revision, or an empty dataset (revision 0) before the first import. */
    @GET
    public ObjectNode get() {
        Dataset d;
        DatasetState state;
        // Read together: a change saved in between would otherwise pair old data with the new revision.
        synchronized (Store.DATASET_LOCK) {
            d = store.dataset().orElseGet(() -> new Dataset(Dataset.FORMAT, 1, null, List.of(), List.of(),
                    List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
            state = master.state();
        }
        // as the pages read it: per person the states of the areas and only the other restrictions (stored as rows)
        ObjectNode node = mapper.valueToTree(AreaStates.fold(d));
        node.put("revision", state.revision());
        node.put("changedSinceImport", state.changedSinceImport());
        return node;
    }

    /** Master data and all planning months as a dataset file to import again. */
    @GET
    @Path("export")
    @RolesAllowed("planner")
    @Produces(MediaType.APPLICATION_JSON)
    public Response export() {
        return Response.ok(master.export(), MediaType.APPLICATION_JSON)
                .header("Content-Disposition",
                        "attachment; filename=\"dispofold-datensatz-" + LocalDate.now() + ".json\"")
                .build();
    }

    @POST
    @Path("{kind}")
    @RolesAllowed("planner")
    public MasterChange create(@PathParam("kind") String kind, @HeaderParam("If-Match") String ifMatch,
            JsonNode body) {
        return master.create(kind, body, revision(ifMatch));
    }

    @PUT
    @Path("{kind}/{key}")
    @RolesAllowed("planner")
    public MasterChange update(@PathParam("kind") String kind, @PathParam("key") String key,
            @HeaderParam("If-Match") String ifMatch, JsonNode body) {
        return master.update(kind, key, body, revision(ifMatch));
    }

    @DELETE
    @Path("{kind}/{key}")
    @RolesAllowed("planner")
    public Removal remove(@PathParam("kind") String kind, @PathParam("key") String key,
            @QueryParam("confirm") boolean confirm, @HeaderParam("If-Match") String ifMatch) {
        return master.remove(kind, key, confirm, revision(ifMatch));
    }

    /** The matrix "Bereiche": areas and their states of several people in one change. */
    @PUT
    @Path("area-states")
    @RolesAllowed("planner")
    public MasterChange areaStates(@HeaderParam("If-Match") String ifMatch, List<MasterDataService.AreaRow> rows) {
        return master.areaStates(rows, revision(ifMatch));
    }

    /** The usual lengths of several people in one change (the list "Personen"); empty: from the history again. */
    @PUT
    @Path("usual-lengths")
    @RolesAllowed("planner")
    public MasterChange usualLengths(@HeaderParam("If-Match") String ifMatch,
            List<MasterDataService.UsualLengthsRow> rows) {
        return master.usualLengths(rows, revision(ifMatch));
    }

    /** The order of an area's people and how it counts, as a whole; no groups: no order. */
    @PUT
    @Path("areas/{areaId}/priority")
    @RolesAllowed("planner")
    public MasterChange areaPriority(@PathParam("areaId") String areaId, @HeaderParam("If-Match") String ifMatch,
            MasterDataService.AreaOrder order) {
        return master.areaPriority(areaId, order, revision(ifMatch));
    }

    @PUT
    @Path("people/{personId}/restrictions")
    @RolesAllowed("planner")
    public MasterChange restrictions(@PathParam("personId") String personId,
            @HeaderParam("If-Match") String ifMatch, List<Restriction> restrictions) {
        return master.restrictions(personId, restrictions, revision(ifMatch));
    }

    /** Body {@code true}: the person is no longer taken over from the source; {@code false} takes it back. */
    @PUT
    @Path("people/{personId}/excluded")
    @RolesAllowed("planner")
    public MasterChange excluded(@PathParam("personId") String personId, @HeaderParam("If-Match") String ifMatch,
            Boolean excluded) {
        if (excluded == null) {
            throw ApiErrors.error(Response.Status.BAD_REQUEST, "masterdata.format",
                    PlanService.params("kind", "excluded"), "Erwartet true oder false");
        }
        return master.exclude(personId, excluded, revision(ifMatch));
    }

    /** The revision from {@code If-Match}; null when missing or not a number (the service answers 428). */
    private static Long revision(String ifMatch) {
        try {
            return ifMatch == null ? null : Long.valueOf(ifMatch.replace("\"", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
