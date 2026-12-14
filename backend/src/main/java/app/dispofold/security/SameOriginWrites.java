package app.dispofold.security;

import java.net.URI;
import java.util.Set;

import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.ext.Provider;

import app.dispofold.api.ApiErrors;
import app.dispofold.desktop.DesktopAuth;

/**
 * Server build: a browser writes (every method but GET, HEAD and OPTIONS) only from the app's own pages, also where
 * no body is sent. The login cookie is SameSite=Strict, which still goes along from another host of the same site.
 * Where the browser says where a request comes from ({@code Sec-Fetch-Site}), it must be {@code same-origin}; else a
 * present {@code Origin} must name this host and port. The scheme is left out: behind a TLS proxy the app may see
 * http. Under {@code Referrer-Policy: no-referrer} browsers send {@code Origin: null} on their own writes, so
 * {@code Sec-Fetch-Site} comes first. A request with neither header comes from no browser. The desktop build checks
 * Host, Origin and Sec-Fetch-Site itself ({@link DesktopAuth}).
 */
@Provider
@PreMatching
public class SameOriginWrites implements ContainerRequestFilter {

    static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");

    @Inject
    Instance<DesktopAuth> desktopAuth;

    @Override
    public void filter(ContainerRequestContext ctx) {
        if (READS.contains(ctx.getMethod()) || desktopAuth.isResolvable()) {
            return;
        }
        if (!allowed(ctx.getHeaderString("Sec-Fetch-Site"), ctx.getHeaderString("Origin"),
                ctx.getUriInfo().getRequestUri().getRawAuthority())) {
            ctx.abortWith(ApiErrors.error(Status.FORBIDDEN, "security.foreignOrigin",
                    "Änderungen nur über die Seiten von Dispofold").getResponse());
        }
    }

    static boolean allowed(String fetchSite, String origin, String authority) {
        if (fetchSite != null) {
            return fetchSite.equals("same-origin");
        }
        if (origin == null) {
            return true;
        }
        try {
            String from = URI.create(origin).getRawAuthority();
            return from != null && from.equalsIgnoreCase(authority);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
