package app.dispofold.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Map;
import java.util.Optional;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import io.quarkus.arc.profile.IfBuildProfile;
import io.smallrye.common.annotation.Blocking;

import app.dispofold.api.ApiErrors;
import app.dispofold.desktop.UpdateService.Available;
import app.dispofold.desktop.UpdateService.Settings;
import app.dispofold.desktop.UpdateService.UpdateException;
import app.dispofold.store.Writes;

/** Desktop only: quit, edition and data folder, updates (see docs/desktop.md). */
@IfBuildProfile("desktop")
@Writes
@Path("/api/desktop")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed("planner")
@Blocking
public class DesktopResource {

    /**
     * {@code error} (German) with {@code errorCode} and {@code errorParams} as in the error bodies, or all null.
     * {@code ask}: no settings saved yet, so the interface asks once whether to check automatically; {@code releases}
     * is the source it saves on "Ja". {@code flatpak}: installed as a Flatpak, which brings the updates itself; then
     * nothing is checked or asked and every update action is refused ({@code desktop.update.flatpak}).
     * {@code packageManager}: null, or installed from a package whose package manager brings the updates, then the
     * update command (may be empty) and the same as with {@code flatpak}, refused with
     * {@code desktop.update.packageManager}.
     */
    public record UpdateInfo(String current, String source, boolean checkOnStart, Available available, String error,
            String errorCode, Map<String, Object> errorParams, boolean ask, String releases, boolean flatpak,
            String packageManager) {
    }

    public record Staged(String version) {
    }

    /**
     * {@code edition}: see {@link Edition#of}; {@code dataDir}: the folder the data really are in;
     * {@code packageCopy}: that folder is the store package's own copy, which Windows deletes with the package.
     */
    public record Info(String edition, String dataDir, boolean packageCopy) {
    }

    @Inject
    UpdateService updates;

    @Inject
    DesktopExit exit;

    @POST
    @Path("quit")
    public Response quit() {
        exit.exitSoon(0);
        return Response.noContent().build();
    }

    @GET
    @Path("info")
    public Info info() {
        java.nio.file.Path program = updates.programDir();
        String edition = Edition.of(updates.flatpak(), updates.packageManager(),
                System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win"),
                Files.isRegularFile(program.resolve("PORTABLE")), System.getenv("APPIMAGE") != null);
        java.nio.file.Path data = updates.dataDir().toAbsolutePath();
        return new Info(edition, Edition.dataDir(edition, data, program, System.getenv()).toString(),
                Edition.packageCopy(edition, data, program, System.getenv()));
    }

    @GET
    @Path("update")
    public UpdateInfo update(@QueryParam("check") boolean check) {
        Settings s = updates.settings();
        if (updates.flatpak()) {
            return new UpdateInfo(updates.current().toString(), "", false, null, null, null, null, false, null, true,
                    null);
        }
        Optional<String> packageManager = updates.packageManager();
        if (packageManager.isPresent()) {
            return new UpdateInfo(updates.current().toString(), "", false, null, null, null, null, false, null, false,
                    packageManager.get());
        }
        Available available = null;
        UpdateException error = null;
        if (check) {
            try {
                available = updates.find(s.source())
                        .map(f -> new Available(f.version().toString(), f.notes(), f.title(), f.page())).orElse(null);
            } catch (UpdateException e) {
                error = e;
            }
        }
        return new UpdateInfo(updates.current().toString(), s.source(), s.checkOnStart(), available,
                error == null ? null : error.getMessage(), error == null ? null : "desktop." + error.code(),
                error == null ? null : error.params(), updates.stored().isEmpty(), updates.releasesApi(), false, null);
    }

    @PUT
    @Path("update/settings")
    @Consumes(MediaType.APPLICATION_JSON)
    public Settings settings(Settings settings) throws IOException {
        if (settings == null) {
            throw ApiErrors.error(Status.BAD_REQUEST, "desktop.update.settingsMissing", "Einstellungen fehlen");
        }
        updates.managedRefusal().ifPresent(e -> {
            throw error(e);
        });
        UpdateService.invalidSource(settings.source()).ifPresent(e -> {
            throw error(e);
        });
        Settings clean = new Settings(settings.source().trim(), settings.checkOnStart());
        updates.save(clean);
        return clean;
    }

    @POST
    @Path("update/install")
    public Response install() {
        try {
            return staged(updates.install());
        } catch (UpdateException e) {
            throw error(e);
        }
    }

    @POST
    @Path("update/file")
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    public Response file(InputStream body) {
        try {
            return staged(updates.installFile(body));
        } catch (UpdateException e) {
            throw error(e);
        }
    }

    private static WebApplicationException error(UpdateException e) {
        return ApiErrors.error(Status.BAD_REQUEST, "desktop." + e.code(), e.params(), e.getMessage());
    }

    private Response staged(app.dispofold.desktop.update.Version v) {
        exit.exitSoon(DesktopExit.RESTART);
        return Response.accepted(new Staged(v.toString())).build();
    }
}
