package app.dispofold.backup;

import java.io.InputStream;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import io.smallrye.common.annotation.Blocking;

/**
 * Full backup (docs/api.md): {@code POST /api/backup} with {@code {"password"}} answers the file
 * ({@code Dispofold-Sicherung-<JJJJ-MM-TT-HHMM>.dfsicherung}); {@code POST /api/backup/check} with the file as the
 * body and optionally the password (header {@value #PASSWORD}, Base64 of its UTF-8 bytes) checks it and changes
 * nothing. Planners only; the role is checked before the body is read.
 */
@Path("/api/backup")
@RolesAllowed("planner")
@Blocking
public class BackupResource {

    /** The header with the password of an upload: Base64 of its UTF-8 bytes. */
    public static final String PASSWORD = "Dispofold-Password";

    public record Request(String password) {
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    public Response backup(Request request) {
        throw new UnsupportedOperationException("not built yet");
    }

    @POST
    @Path("check")
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    @Produces(MediaType.APPLICATION_JSON)
    public Response check(@HeaderParam(PASSWORD) String password, InputStream body) {
        throw new UnsupportedOperationException("not built yet");
    }
}
