package app.dispofold.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.TrustedAuthenticationRequest;
import io.quarkus.security.identity.request.UsernamePasswordAuthenticationRequest;
import io.quarkus.security.credential.PasswordCredential;
import io.smallrye.mutiny.Uni;

/** The login cookie holds what the session identity provider gets back; a new password hash ends the session. */
class SessionBindingTest {

    // both "geheim": the same password hashed again, as a password change with the old password would
    static final String OLD = "a:$2b" + AppUsersTest.HASH + ":planner";
    static final String NEW = "a:" + AppUsersTest.HASH10 + ":planner";

    static final AuthenticationRequestContext CONTEXT = new AuthenticationRequestContext() {
        @Override
        public Uni<SecurityIdentity> runBlocking(Supplier<SecurityIdentity> function) {
            return Uni.createFrom().item(function);
        }
    };

    /** No logout so far (the numbers of logouts are in the database). */
    static final SessionEpochs NO_LOGOUTS = new SessionEpochs() {
        @Override
        public long epoch(String username) {
            return 0;
        }
    };

    /** The principal name the form login stores in the cookie. */
    static String login(String spec) {
        AppUserIdentityProvider login = new AppUserIdentityProvider();
        login.users = new AppUsers(spec);
        login.epochs = NO_LOGOUTS;
        return login.authenticate(new UsernamePasswordAuthenticationRequest("a",
                new PasswordCredential("geheim".toCharArray())), CONTEXT).await().indefinitely().getPrincipal()
                .getName();
    }

    static SecurityIdentity restore(String spec, String principal) {
        SessionIdentityProvider session = new SessionIdentityProvider();
        session.users = new AppUsers(spec);
        session.epochs = NO_LOGOUTS;
        return session.authenticate(new TrustedAuthenticationRequest(principal), CONTEXT).await().indefinitely();
    }

    @Test
    void theSessionLastsWhileTheHashStays() {
        String cookie = login(OLD);
        SecurityIdentity identity = restore(OLD, cookie);
        assertThat(identity.hasRole("planner")).isTrue();
        // a renewed cookie holds the restored principal: it must stay valid as well
        assertThat(restore(OLD, identity.getPrincipal().getName()).hasRole("planner")).isTrue();
    }

    @Test
    void aNewPasswordHashEndsTheSession() {
        String cookie = login(OLD);
        assertThatThrownBy(() -> restore(NEW, cookie)).isInstanceOf(AuthenticationFailedException.class);
    }

    @Test
    void aBareUserNameIsNoSession() {
        assertThatThrownBy(() -> restore(OLD, "a")).isInstanceOf(AuthenticationFailedException.class);
    }
}
