package app.dispofold.backup;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;

import app.dispofold.api.ApiErrors;
import app.dispofold.store.Writes;
import io.smallrye.common.annotation.Blocking;
import io.vertx.ext.web.RoutingContext;

/**
 * Full backup (docs/api.md): {@code POST /api/backup} with {@code {"password"}} answers the file
 * ({@code Dispofold-Sicherung-<JJJJ-MM-TT-HHMM>.dfsicherung}); {@code POST /api/backup/check} with the file as the
 * body and optionally the password (header {@value #PASSWORD}, Base64 of its UTF-8 bytes) checks it and changes
 * nothing; {@code POST /api/backup/restore} likewise, with the password, replaces all data with those of the file.
 * Planners only; the role is checked before the body is read, which goes into a temporary file. One backup, check
 * or restore at a time (409 backup.busy).
 */
@jakarta.ws.rs.Path("/api/backup")
@RolesAllowed("planner")
@Blocking
public class BackupResource {

    /** The header with the password of an upload: Base64 of its UTF-8 bytes. */
    public static final String PASSWORD = "Dispofold-Password";
    /** The path of the upload to check; {@code BodyLimit} lets it through up to {@link BackupFile#MAX_FILE}. */
    public static final String CHECK = "/api/backup/check";
    /** The path of the upload to restore; like {@link #CHECK} up to {@link BackupFile#MAX_FILE}. */
    public static final String RESTORE = "/api/backup/restore";

    @Inject
    BackupService service;

    @Inject
    RestoreService restorer;

    @Inject
    RoutingContext context;

    public record Request(String password) {
    }

    @POST
    @Writes
    @Consumes(MediaType.APPLICATION_JSON)
    @jakarta.ws.rs.Produces(MediaType.APPLICATION_OCTET_STREAM)
    public Response backup(Request request) throws IOException, SQLException {
        // the file goes and the turn is free when the response ends, also if it never reaches the writer and if the
        // client left while the backup was written (the handler comes first: an end before it is not told again)
        AtomicReference<BackupService.Download> written = new AtomicReference<>();
        AtomicBoolean ended = new AtomicBoolean();
        context.addEndHandler(done -> {
            ended.set(true);
            BackupService.Download d = written.get();
            if (d != null) {
                d.close();
            }
        });
        BackupService.Download download;
        try {
            download = service.backup(request == null ? null : request.password());
        } catch (BackupException e) {
            throw error(e);
        }
        written.set(download);
        if (ended.get()) {
            download.close();
        }
        StreamingOutput body = out -> {
            try (download) {
                Files.copy(download.file(), out);
            }
        };
        return Response.ok(body, MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition",
                        "attachment; filename=\"" + BackupService.fileName(download.created()) + "\"")
                .header("Cache-Control", "no-store").build();
    }

    @POST
    @jakarta.ws.rs.Path("check")
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    @jakarta.ws.rs.Produces(MediaType.APPLICATION_JSON)
    public Object check(@HeaderParam(PASSWORD) String password, InputStream body) throws IOException, SQLException {
        try {
            return service.check(password, body);
        } catch (BackupException e) {
            throw error(e);
        }
    }

    @POST
    @jakarta.ws.rs.Path("restore")
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    @jakarta.ws.rs.Produces(MediaType.APPLICATION_JSON)
    public Object restore(@HeaderParam(PASSWORD) String password, InputStream body) throws IOException, SQLException {
        try {
            return restorer.restore(password, body);
        } catch (BackupException e) {
            throw error(e);
        }
    }

    static WebApplicationException error(BackupException e) {
        Status status = switch (e.code()) {
            case "backup.tooLarge" -> Status.REQUEST_ENTITY_TOO_LARGE;
            case "backup.busy", "backup.solving" -> Status.CONFLICT;
            case "backup.autoFailed", "backup.valueTooLarge" -> Status.INTERNAL_SERVER_ERROR;
            case "backup.noTempDir", "backup.noCreateRight" -> Status.SERVICE_UNAVAILABLE;
            default -> Status.BAD_REQUEST;
        };
        return ApiErrors.error(status, e.code(), e.params(), e.getMessage());
    }
}
