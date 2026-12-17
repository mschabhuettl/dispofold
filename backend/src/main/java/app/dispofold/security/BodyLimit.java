package app.dispofold.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import java.util.Set;

import app.dispofold.backup.BackupResource;
import io.quarkus.runtime.configuration.ConfigUtils;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;
import io.vertx.ext.web.Router;

/**
 * Request bodies may be up to 1 GiB ({@code quarkus.http.limits.max-body-size}) for the uploads of a full backup (to
 * check or restore it) and, in the desktop build, of an update. Every other path gets 50 MB (the request for a backup
 * 16 KiB): a larger {@code Content-Length} is answered with 413, a body without {@code Content-Length} (chunked, or
 * HTTP/2) with 411 before it is read.
 */
@ApplicationScoped
public class BodyLimit {

    public static final String UPDATE_FILE = "/api/desktop/update/file";
    public static final long SMALL = 50L << 20;
    /** The request for a full backup holds a password of at most 1024 bytes: read before the turn is taken. */
    public static final long BACKUP_REQUEST = 16L << 10;
    /**
     * The methods whose bodies are refused over HTTP/2 without a length. Quarkus pauses a request before the end of
     * its stream is seen, so a GET without body looks open here too; no endpoint of the other methods reads a body
     * (BodyLimitTest checks that).
     */
    static final Set<HttpMethod> BODY_METHODS = Set.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH);

    /** The uploads up to 1 GiB: the backup's, and the update's in the desktop build only. */
    final Set<String> large = ConfigUtils.isProfileActive("desktop")
            ? Set.of(UPDATE_FILE, BackupResource.CHECK, BackupResource.RESTORE)
            : Set.of(BackupResource.CHECK, BackupResource.RESTORE);

    static final java.util.regex.Pattern MATRIX = java.util.regex.Pattern.compile(";[^/]*");

    void install(@Observes Router router) {
        // Right after Quarkus' own check of the global limit (order -2).
        router.route().order(-1).handler(ctx -> {
            // without the matrix part of each segment (";x=1"), which the routing of Quarkus REST drops
            String path = MATRIX.matcher(ctx.normalizedPath()).replaceAll("");
            boolean upload = large.contains(path) && ctx.request().method() == HttpMethod.POST;
            if (upload) {
                ctx.next();
                return;
            }
            long limit = path.equals(BackupResource.BACKUP) || path.equals(BackupResource.BACKUP + "/") ? BACKUP_REQUEST
                    : SMALL;
            // Also caps bodies that are read as a stream (VertxInputStream honours this key).
            ctx.put("io.quarkus.max-request-size", limit);
            String length = ctx.request().getHeader("Content-Length");
            String chunked = ctx.request().getHeader("Transfer-Encoding");
            int status = 0;
            if (length != null) {
                try {
                    status = Long.parseLong(length.trim()) > limit ? 413 : 0;
                } catch (NumberFormatException e) {
                    status = 400;
                }
            } else if (chunked != null || (ctx.request().version() == HttpVersion.HTTP_2
                    && !ctx.request().isEnded() && BODY_METHODS.contains(ctx.request().method()))) {
                // HTTP/1.1 chunked, or HTTP/2 without content-length: the size is unknown before reading.
                status = 411;
            }
            if (status != 0) {
                if (ctx.request().version() == HttpVersion.HTTP_2) {
                    // no Connection header in HTTP/2 (a client refuses such an answer); after the answer the stream
                    // is reset with NO_ERROR, so the client stops sending the body (RFC 9113, 8.1)
                    ctx.response().setStatusCode(status).end().onSuccess(v -> ctx.response().reset(0));
                } else {
                    ctx.response().putHeader("Connection", "close").setStatusCode(status).end();
                }
                return;
            }
            ctx.next();
        });
    }
}
