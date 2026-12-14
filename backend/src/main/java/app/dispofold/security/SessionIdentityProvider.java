package app.dispofold.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.TrustedAuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

/**
 * Restores the identity from the form login cookie. Its name holds the user and a digest of the password hash
 * ({@link AppUsers#sessionName}): users removed from APP_USERS or given a new hash lose their session. The restored
 * identity keeps that name, as the renewed cookie is written from it. A refused cookie is deleted with the answer,
 * or the login page would send its holder round in circles.
 */
@ApplicationScoped
public class SessionIdentityProvider implements IdentityProvider<TrustedAuthenticationRequest> {

    @Inject
    AppUsers users;

    @ConfigProperty(name = "quarkus.http.auth.form.cookie-name", defaultValue = "quarkus-credential")
    String cookieName = "quarkus-credential";

    @Override
    public Class<TrustedAuthenticationRequest> getRequestType() {
        return TrustedAuthenticationRequest.class;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(TrustedAuthenticationRequest request,
            AuthenticationRequestContext context) {
        String name = request.getPrincipal();
        return users.sessionRole(name)
                .map(role -> Uni.createFrom().item(AppUserIdentityProvider.identity(name, role)))
                .orElseGet(() -> {
                    RoutingContext http = HttpSecurityUtils.getRoutingContextAttribute(request);
                    if (http != null) {
                        http.response().addCookie(Cookie.cookie(cookieName, "").setPath("/").setMaxAge(0));
                    }
                    return Uni.createFrom().failure(new AuthenticationFailedException());
                });
    }
}
