package app.dispofold.api;

import java.util.Map;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.jboss.resteasy.reactive.server.ServerExceptionMapper;

import app.dispofold.store.Store;

/** A value longer than the store writes: 422 data.tooLarge, whichever request it comes from; nothing was stored. */
public class DataLimitMapper {

    @ServerExceptionMapper
    public Response tooLarge(Store.TooLargeException e) {
        return Response.status(422).type(MediaType.APPLICATION_JSON)
                .entity(new ApiErrors.Error("data.tooLarge",
                        Map.of("table", e.table(), "length", e.length(), "maxValue", Store.maxValue()),
                        "Die Daten wären zu groß zum Speichern. Es wurde nichts gespeichert."))
                .build();
    }

    @ServerExceptionMapper
    public Response outcomeUnknown(Store.OutcomeUnknownException e) {
        return Response.status(500).type(MediaType.APPLICATION_JSON)
                .entity(new ApiErrors.Error("data.outcomeUnknown", Map.of(),
                        "Ob die letzte Änderung gespeichert wurde, ist unklar. Bitte Dispofold neu starten und die"
                                + " Daten prüfen."))
                .build();
    }

    @ServerExceptionMapper
    public Response revisionLimit(Store.RevisionLimitException e) {
        return Response.status(409).type(MediaType.APPLICATION_JSON)
                .entity(new ApiErrors.Error("data.revisionLimit", Map.of("max", Store.MAX_REVISION),
                        "Die Revisionen der Daten haben ihre Höchstgrenze erreicht. Es wurde nichts gespeichert."))
                .build();
    }

    @ServerExceptionMapper
    public Response restoring(Store.RestoringException e) {
        return Response.status(409).type(MediaType.APPLICATION_JSON)
                .entity(new ApiErrors.Error("data.restoring", Map.of("seconds", Store.writerWait.toSeconds()),
                        "Gerade werden Daten wiederhergestellt. Es wurde nichts gespeichert; bitte neu laden."))
                .build();
    }
}
