package app.dispofold.security;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.security.Authenticated;
import io.quarkus.security.identity.SecurityIdentity;

import app.dispofold.desktop.DesktopAuth;

@Path("/api")
@Authenticated
public class AuthResource {

    /** {@code desktop}: the desktop build (only it has the {@link DesktopAuth} bean). */
    public record Me(String username, String role, boolean desktop) {
    }

    @Inject
    SecurityIdentity identity;

    @Inject
    Instance<DesktopAuth> desktopAuth;

    @Inject
    AppUsers users;

    @Inject
    SessionEpochs epochs;

    @ConfigProperty(name = "quarkus.http.auth.form.cookie-name", defaultValue = "quarkus-credential")
    String cookieName;

    @GET
    @Path("me")
    public Me me() {
        String role = identity.hasRole("planner") ? "planner" : "viewer";
        return new Me(AppUsers.userName(identity.getPrincipal().getName()), role, desktopAuth.isResolvable());
    }

    @POST
    @Path("logout")
    public Response logout() {
        // Every session of this user made so far ends, also a copy of this cookie (not the desktop's: no such user)
        String user = AppUsers.userName(identity.getPrincipal().getName());
        Response.ResponseBuilder answer;
        try {
            if (users.role(user).isPresent()) {
                epochs.end(user);
            }
            answer = Response.noContent();
        } catch (RuntimeException e) {
            // the database did not take it (or a restore runs): the cookie goes in this browser all the same, and the answer says so
            answer = Response.serverError();
        }
        return answer
                .cookie(new NewCookie.Builder(cookieName).value("").path("/").maxAge(0).httpOnly(true).build())
                .build();
    }
}
